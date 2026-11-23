package com.memerec.app.ime

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.inputmethodservice.InputMethodService
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.memerec.app.data.Db
import com.memerec.app.data.ImageFiles
import com.memerec.app.data.ImageRow
import com.memerec.app.data.Suggestions
import com.memerec.app.data.UsageLog
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * A meme-only keyboard. The user types with their normal keyboard, switches to this one, and it shows
 * memes whose tags appear in the text just typed. Tapping one sends it and switches back.
 *
 * Privacy rules for this file: the text read from the input field lives only in local variables.
 * It is never stored, logged or passed to anything that leaves the process.
 */
class MemeKeyboardService : InputMethodService() {

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val thumbLoader = Executors.newFixedThreadPool(2)
    private val thumbs = object : LruCache<Long, Bitmap>(12 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount / 1024
    }

    private val db by lazy { Db(this) }
    private val suggestions by lazy { Suggestions(this, db) }

    private lateinit var status: TextView
    private lateinit var grid: RecyclerView
    private lateinit var empty: TextView
    private val tabViews = ArrayList<TextView>()
    private val adapter = MemeAdapter()

    private var tab = TAB_SUGGEST
    private var suggested: List<ImageRow> = emptyList()
    private var suggestedLabel = ""
    private var mayRecordUse = true
    private var shown = false
    private var leaving = false
    private var generation = 0

    private val dark get() =
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private val bgColor get() = if (dark) Color.rgb(32, 33, 36) else Color.rgb(236, 239, 241)
    private val fgColor get() = if (dark) Color.rgb(232, 234, 237) else Color.rgb(32, 33, 36)
    private val accentColor get() = if (dark) Color.rgb(138, 180, 248) else Color.rgb(26, 86, 219)

    private fun dp(value: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    // ---- view ----

    override fun onCreateInputView(): View {
        tabViews.clear()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        bar.addView(barButton("← 원래 키보드") { leave() })
        listOf("추천" to TAB_SUGGEST, "최근" to TAB_RECENT, "즐겨찾기" to TAB_FAVORITE).forEach { (label, id) ->
            val view = barButton(label) { selectTab(id) }
            tabViews.add(view)
            bar.addView(view)
        }
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))

        status = TextView(this).apply {
            setTextColor(fgColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(12), 0, dp(12), dp(4))
            maxLines = 1
        }
        root.addView(status)

        val content = FrameLayout(this)
        grid = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@MemeKeyboardService, ROWS, RecyclerView.HORIZONTAL, false)
            adapter = this@MemeKeyboardService.adapter
            setPadding(dp(6), 0, dp(6), 0)
            clipToPadding = false
        }
        content.addView(grid, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        empty = TextView(this).apply {
            setTextColor(fgColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(8), dp(24), dp(8))
            visibility = View.GONE
        }
        content.addView(empty, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(CELL_DP * ROWS + 8)))

        // Keep the grid clear of the gesture bar / 3-button navigation bar.
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            view.setPadding(0, 0, 0, bottom)
            insets
        }
        return root
    }

    private fun barButton(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        setTextColor(fgColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(8), dp(10), dp(8))
        isClickable = true
        setOnClickListener { onClick() }
    }

    override fun onEvaluateFullscreenMode() = false

    // ---- input lifecycle ----

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        shown = true
        leaving = false
        if (isPasswordField(info)) {
            // Never read or suggest in a password field; hand it straight back to a real keyboard.
            leave()
            return
        }
        val private = info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        mayRecordUse = !private
        val typed = if (private) "" else currentInputConnection?.getTextBeforeCursor(READ_CHARS, 0)?.toString().orEmpty()
        tab = TAB_SUGGEST
        loadSuggestions(typed)
    }

    private fun isPasswordField(info: EditorInfo): Boolean {
        val type = info.inputType
        val variation = type and InputType.TYPE_MASK_VARIATION
        return when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT ->
                variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    private fun loadSuggestions(typed: String) {
        val token = ++generation
        worker.execute {
            val result = runCatching { suggestions.forText(typed) }.getOrNull()
            val images: List<ImageRow>
            val label: String
            when {
                result != null && result.images.isNotEmpty() -> {
                    images = result.images
                    label = "'${result.matchedTags.take(3).joinToString(", ")}' 추천"
                }
                else -> {
                    // Nothing matched: fall back to what the user sends most recently, then to the newest memes.
                    val recent = runCatching { suggestions.recents() }.getOrDefault(emptyList())
                    val fallback = recent.ifEmpty { runCatching { suggestions.newest() }.getOrDefault(emptyList()) }
                    images = fallback
                    label = when {
                        fallback.isEmpty() -> ""
                        recent.isNotEmpty() -> "맞는 태그가 없어 최근에 쓴 짤을 보여 드려요"
                        else -> "맞는 태그가 없어 최근에 추가한 짤을 보여 드려요"
                    }
                }
            }
            main.post {
                if (token != generation) return@post
                suggested = images
                suggestedLabel = label
                selectTab(TAB_SUGGEST)
            }
        }
    }

    private fun selectTab(id: Int) {
        tab = id
        tabViews.forEachIndexed { index, view ->
            val selected = index == id
            view.setTextColor(if (selected) accentColor else fgColor)
            view.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
        }
        when (id) {
            TAB_SUGGEST -> show(suggested, suggestedLabel, "앱에서 짤을 먼저 등록해 주세요.")
            else -> {
                val token = ++generation
                worker.execute {
                    val images = runCatching {
                        if (id == TAB_RECENT) suggestions.recents() else suggestions.favorites()
                    }.getOrDefault(emptyList())
                    main.post {
                        if (token != generation || tab != id) return@post
                        if (id == TAB_RECENT) show(images, "최근에 쓴 짤", "아직 보낸 짤이 없습니다.")
                        else show(images, "즐겨찾기", "즐겨찾기한 짤이 없습니다. 앱의 짤 정보에서 켤 수 있습니다.")
                    }
                }
            }
        }
    }

    private fun show(images: List<ImageRow>, label: String, emptyText: String) {
        status.text = label
        adapter.submit(images)
        grid.scrollToPosition(0)
        empty.text = emptyText
        empty.visibility = if (images.isEmpty()) View.VISIBLE else View.GONE
    }

    // ---- sending ----

    private fun send(image: ImageRow) {
        val editor = currentInputEditorInfo
        val accepted = editor?.let { EditorInfoCompat.getContentMimeTypes(it) } ?: emptyArray()
        fun accepts(mime: String) = accepted.any { ClipDescription.compareMimeTypes(mime, it) }
        // Send the original when the app takes it; otherwise a still PNG/JPEG the app does take.
        val targetMime = when {
            accepts(image.mime) -> image.mime
            accepts("image/png") -> "image/png"
            accepts("image/jpeg") -> "image/jpeg"
            else -> null
        }
        worker.execute {
            val file = runCatching { prepareFile(image, targetMime ?: image.mime) }
                .onFailure { Log.w(TAG, "could not prepare image ${image.id}", it) }
                .getOrNull()
            main.post {
                if (file == null) {
                    toast("이 짤을 열 수 없습니다. 원본 파일이 있는지 확인해 주세요.")
                    return@post
                }
                val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
                val committed = targetMime != null && commit(uri, targetMime)
                if (!committed) copyToClipboard(uri, image.mime)
                if (mayRecordUse) UsageLog.append(this, image.id)
                leave()
            }
        }
    }

    private fun commit(uri: Uri, mime: String): Boolean {
        val connection = currentInputConnection ?: return false
        val editor = currentInputEditorInfo ?: return false
        // Committing while a syllable is still being composed can make the editor lose focus.
        connection.finishComposingText()
        val content = InputContentInfoCompat(uri, ClipDescription("meme", arrayOf(mime)), null)
        return runCatching {
            InputConnectionCompat.commitContent(
                connection, editor, content, InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null,
            )
        }.getOrDefault(false)
    }

    private fun copyToClipboard(uri: Uri, mime: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData(ClipDescription("meme", arrayOf(mime)), ClipData.Item(uri)))
        toast("이 앱은 바로 넣기를 지원하지 않아 복사했습니다. 입력창을 길게 눌러 붙여넣기 하세요.")
    }

    /** Puts a copy the receiving app can read in the send cache, converting to [mime] when needed. */
    private fun prepareFile(image: ImageRow, mime: String): File {
        val file = File(ImageFiles.sendDir(this), "${image.id}.${ImageFiles.extensionFor(mime)}")
        if (file.exists() && file.length() > 0) return file
        if (mime == image.mime) {
            ImageFiles.open(this, image).use { input -> FileOutputStream(file).use { input.copyTo(it) } }
        } else {
            val bitmap = ImageFiles.decode(this, image, 2048)
            val format = if (mime == "image/png") Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            FileOutputStream(file).use { bitmap.compress(format, 92, it) }
            bitmap.recycle()
        }
        return file
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    // ---- going back to the user's keyboard ----

    /**
     * Goes back to the keyboard the user types with: the one the system remembers as previous,
     * else the one the app last saw as the default, else the next enabled keyboard.
     */
    private fun switchBack(): Boolean {
        if (switchToPreviousInputMethod()) return true
        val home = HomeKeyboard.read(this)
        if (home != null) {
            val enabled = (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .enabledInputMethodList.any { it.id == home }
            if (enabled) {
                switchInputMethod(home)
                return true
            }
        }
        return switchToNextInputMethod(false)
    }

    private fun leave() {
        if (leaving) return
        leaving = true
        if (!switchBack()) {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        }
    }

    /**
     * If the user closes the keyboard without sending, do not stay selected: this keyboard cannot type,
     * so the next text field would open something they cannot write with.
     */
    override fun onWindowHidden() {
        super.onWindowHidden()
        if (shown && !leaving) {
            leaving = true
            switchBack()
        }
        shown = false
    }

    override fun onDestroy() {
        worker.shutdownNow()
        thumbLoader.shutdownNow()
        runCatching { db.close() }
        super.onDestroy()
    }

    // ---- grid ----

    private inner class MemeAdapter : RecyclerView.Adapter<MemeHolder>() {
        private var items: List<ImageRow> = emptyList()

        fun submit(next: List<ImageRow>) {
            items = next
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MemeHolder {
            val view = ImageView(parent.context).apply {
                layoutParams = ViewGroup.MarginLayoutParams(dp(CELL_DP - 4), dp(CELL_DP - 4)).apply {
                    setMargins(dp(2), dp(2), dp(2), dp(2))
                }
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(if (dark) Color.rgb(60, 64, 67) else Color.WHITE)
            }
            return MemeHolder(view)
        }

        override fun onBindViewHolder(holder: MemeHolder, position: Int) {
            val image = items[position]
            holder.bind(image)
        }
    }

    private inner class MemeHolder(private val view: ImageView) : RecyclerView.ViewHolder(view) {
        fun bind(image: ImageRow) {
            view.tag = image.id
            view.contentDescription = image.name
            view.setOnClickListener { send(image) }
            val cached = thumbs.get(image.id)
            if (cached != null) {
                view.setImageBitmap(cached)
                return
            }
            view.setImageDrawable(null)
            val path = image.thumb ?: return
            thumbLoader.execute {
                val bitmap = BitmapFactory.decodeFile(path) ?: return@execute
                thumbs.put(image.id, bitmap)
                main.post { if (view.tag == image.id) view.setImageBitmap(bitmap) }
            }
        }
    }

    companion object {
        private const val TAG = "MemeKeyboard"
        private const val READ_CHARS = 50
        private const val ROWS = 2
        private const val CELL_DP = 104
        private const val TAB_SUGGEST = 0
        private const val TAB_RECENT = 1
        private const val TAB_FAVORITE = 2
    }
}
