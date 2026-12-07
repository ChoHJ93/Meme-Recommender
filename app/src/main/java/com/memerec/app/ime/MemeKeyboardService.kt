package com.memerec.app.ime

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.memerec.app.MainActivity
import com.memerec.app.R
import com.memerec.app.data.Db
import com.memerec.app.data.ImageFiles
import com.memerec.app.data.ImageRow
import com.memerec.app.data.Suggestions
import com.memerec.app.data.UsageLog
import com.memerec.hangul.HangulComposer
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * A Korean/English keyboard that suggests memes. While the user types, the strip above the keys shows
 * memes whose tags appear in the text before the cursor. Tapping one sends it.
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

    private lateinit var keyboard: KeyboardView
    private lateinit var panel: View
    private lateinit var emojiGrid: View
    private lateinit var clipScroll: View
    private lateinit var clipList: LinearLayout
    private lateinit var back: View
    private lateinit var tools: View
    private lateinit var stripBox: View
    private lateinit var strip: RecyclerView
    private lateinit var tabBar: View
    private lateinit var title: TextView
    private var screen = SCREEN_KEYS

    /** Text copied while the keyboard is running. Kept in memory only, newest first. */
    private val clips = ArrayDeque<String>()
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { rememberClip() }
    private val clipboard get() = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private lateinit var status: TextView
    private lateinit var grid: RecyclerView
    private lateinit var empty: TextView
    private val tabViews = ArrayList<TextView>()
    private val adapter = MemeAdapter(CELL_DP)
    private val stripAdapter = MemeAdapter(STRIP_DP)

    private val composer = HangulComposer()
    private var mode = MODE_LETTERS
    private var symbolPage = 0
    /** The language the user last chose; [korean] can differ from it in fields that only take Latin text. */
    private var preferKorean = true
    private var korean = true
    private var shift = SHIFT_OFF
    private var shownLayout: List<Any>? = null

    private var tab = TAB_SUGGEST
    private var matched: List<ImageRow> = emptyList()
    private var matchedLabel = ""
    private var mayRead = true
    private var mayRecordUse = true
    private var generation = 0
    private val suggestLater = Runnable { loadSuggestions() }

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
        back = iconButton(R.drawable.ic_kb_keyboard, "키보드로 돌아가기") { showKeys() }
        bar.addView(back)

        // Shown while nothing is suggested, like the Samsung Keyboard toolbar.
        val toolRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            iconButton(R.drawable.ic_kb_meme, "짤") { showPanel() },
            iconButton(R.drawable.ic_kb_emoji, "이모지") { showEmoji() },
            iconButton(R.drawable.ic_kb_clipboard, "클립보드") { showClips() },
            iconButton(R.drawable.ic_kb_settings, "설정") { openSettings() },
        ).forEach { toolRow.addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)) }
        tools = toolRow
        bar.addView(toolRow, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        // Replaces the toolbar while memes are suggested.
        val suggestRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        suggestRow.addView(iconButton(R.drawable.ic_kb_meme, "짤 모두 보기") { showPanel() })
        strip = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MemeKeyboardService, RecyclerView.HORIZONTAL, false)
            adapter = stripAdapter
        }
        suggestRow.addView(strip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        stripBox = suggestRow
        bar.addView(suggestRow, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        title = TextView(this).apply {
            setTextColor(fgColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(10), 0, dp(10), 0)
        }
        bar.addView(title)
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("추천" to TAB_SUGGEST, "최근" to TAB_RECENT, "즐겨찾기" to TAB_FAVORITE).forEach { (label, id) ->
            val view = barButton(label) { selectTab(id) }
            tabViews.add(view)
            tabs.addView(view)
        }
        tabBar = tabs
        bar.addView(tabs)
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))

        val memes = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        status = TextView(this).apply {
            setTextColor(fgColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(12), 0, dp(12), dp(4))
            maxLines = 1
        }
        memes.addView(status)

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
        memes.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        panel = memes

        keyboard = KeyboardView(this, dark).apply { onKey = ::onKey }
        shownLayout = null
        val body = FrameLayout(this)
        body.addView(keyboard)
        body.addView(memes)

        emojiGrid = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@MemeKeyboardService, EMOJI_COLUMNS)
            adapter = EmojiAdapter()
        }
        body.addView(emojiGrid)

        clipList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        clipScroll = ScrollView(this).apply { addView(clipList) }
        body.addView(clipScroll)
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(BODY_DP)))

        // Voice input on the left and "hide keyboard" on the right, as under the Samsung Keyboard.
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(24), 0, dp(24), 0)
        }
        bottom.addView(iconButton(R.drawable.ic_kb_mic, "음성 입력") { startVoiceInput() })
        bottom.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))
        bottom.addView(iconButton(R.drawable.ic_kb_hide, "키보드 숨기기") { requestHideSelf(0) })
        root.addView(bottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))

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

    private fun iconButton(icon: Int, description: String, onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(icon)
        setColorFilter(fgColor)
        contentDescription = description
        scaleType = ImageView.ScaleType.CENTER
        minimumWidth = dp(44)
        setOnClickListener { onClick() }
    }

    override fun onEvaluateFullscreenMode() = false

    override fun onCreate() {
        super.onCreate()
        clipboard.addPrimaryClipChangedListener(clipListener)
    }

    // ---- input lifecycle ----

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        composer.clear()
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        composer.clear()
        val private = info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        // Never read or suggest in a password field.
        mayRead = !private && !isPasswordField(info)
        mayRecordUse = mayRead
        mode = when (info.inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME -> MODE_NUMBERS
            else -> MODE_LETTERS
        }
        korean = preferKorean && !isLatinField(info)
        shift = SHIFT_OFF
        applyAutoCapital()
        showKeys()
        loadSuggestions()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // The cursor left the syllable being built (a tap elsewhere, or the app cleared the field).
        if (composer.composing.isNotEmpty() && (newSelStart != newSelEnd || newSelEnd != candidatesEnd)) {
            composer.clear()
            currentInputConnection?.finishComposingText()
        }
        main.removeCallbacks(suggestLater)
        main.postDelayed(suggestLater, SUGGEST_DELAY_MS)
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

    /** Passwords, e-mail addresses and URLs start on the English keys. */
    private fun isLatinField(info: EditorInfo): Boolean {
        if (isPasswordField(info)) return true
        if (info.inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        return when (info.inputType and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI -> true
            else -> false
        }
    }

    // ---- typing ----

    private fun onKey(key: Key, text: String) {
        val connection = currentInputConnection ?: return
        when (key.kind) {
            KeyKind.TEXT -> {
                if (text.length == 1 && HangulComposer.isJamo(text[0])) compose(text[0]) else commitPlain(text)
                if (shift == SHIFT_ONCE) shift = SHIFT_OFF
                applyAutoCapital()
            }
            KeyKind.SPACE -> {
                commitPlain(" ")
                applyAutoCapital()
            }
            KeyKind.ENTER -> {
                finishComposing()
                // Runs the field's action (send, search, next) or inserts a line break.
                sendKeyChar('\n')
                applyAutoCapital()
            }
            KeyKind.BACKSPACE -> {
                if (composer.backspace()) {
                    val rest = composer.composing
                    if (rest.isEmpty()) connection.commitText("", 1) else connection.setComposingText(rest, 1)
                } else {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                }
                applyAutoCapital()
            }
            // English: tap for one capital, tap again to lock. Korean: one double consonant.
            KeyKind.SHIFT -> shift = when {
                shift == SHIFT_OFF -> SHIFT_ONCE
                shift == SHIFT_ONCE && !korean -> SHIFT_LOCK
                else -> SHIFT_OFF
            }
            KeyKind.SYMBOLS -> {
                mode = MODE_SYMBOLS
                symbolPage = 0
            }
            KeyKind.SYMBOL_PAGE -> symbolPage = 1 - symbolPage
            KeyKind.LETTERS -> mode = MODE_LETTERS
            KeyKind.LANGUAGE -> {
                finishComposing()
                korean = !korean
                preferKorean = korean
                shift = SHIFT_OFF
                applyAutoCapital()
            }
        }
        updateKeys()
    }

    private fun compose(jamo: Char) {
        val connection = currentInputConnection ?: return
        connection.beginBatchEdit()
        val done = composer.input(jamo)
        if (done.isNotEmpty()) connection.commitText(done, 1)
        connection.setComposingText(composer.composing, 1)
        connection.endBatchEdit()
    }

    private fun commitPlain(text: String) {
        val connection = currentInputConnection ?: return
        connection.beginBatchEdit()
        finishComposing()
        connection.commitText(text, 1)
        connection.endBatchEdit()
    }

    private fun finishComposing() {
        composer.clear()
        currentInputConnection?.finishComposingText()
    }

    /** Turns shift on at the start of an English sentence when the field asks for it. */
    private fun applyAutoCapital() {
        if (korean || mode != MODE_LETTERS || shift == SHIFT_LOCK) return
        val info = currentInputEditorInfo ?: return
        val caps = currentInputConnection?.getCursorCapsMode(info.inputType) ?: 0
        shift = if (caps != 0) SHIFT_ONCE else SHIFT_OFF
    }

    private fun updateKeys() {
        val shifted = shift != SHIFT_OFF
        // Most key presses leave the keys as they are; replacing them would cut a held backspace short.
        val layout = listOf(mode, symbolPage, korean, shifted)
        if (layout == shownLayout) return
        shownLayout = layout
        keyboard.rows = when (mode) {
            MODE_NUMBERS -> KeyLayouts.numberPad()
            MODE_SYMBOLS -> KeyLayouts.symbols(symbolPage, if (korean) "가" else "abc")
            else -> if (korean) KeyLayouts.korean(shifted) else KeyLayouts.english(shifted)
        }
        keyboard.shiftOn = shifted
    }

    // ---- keys / meme panel ----

    private fun showScreen(next: Int) {
        if (next != SCREEN_KEYS) finishComposing()
        screen = next
        fun View.showIf(visible: Boolean) {
            visibility = if (visible) View.VISIBLE else View.GONE
        }
        keyboard.showIf(next == SCREEN_KEYS)
        panel.showIf(next == SCREEN_MEMES)
        emojiGrid.showIf(next == SCREEN_EMOJI)
        clipScroll.showIf(next == SCREEN_CLIPS)
        back.showIf(next != SCREEN_KEYS)
        tabBar.showIf(next == SCREEN_MEMES)
        title.showIf(next == SCREEN_EMOJI || next == SCREEN_CLIPS)
        title.text = if (next == SCREEN_EMOJI) "이모지" else "클립보드"
        updateToolbar()
    }

    /** On the keys screen the toolbar gives way to the meme strip while there is something to suggest. */
    private fun updateToolbar() {
        val suggesting = screen == SCREEN_KEYS && matched.isNotEmpty()
        tools.visibility = if (screen == SCREEN_KEYS && !suggesting) View.VISIBLE else View.GONE
        stripBox.visibility = if (suggesting) View.VISIBLE else View.GONE
    }

    private fun showKeys() {
        showScreen(SCREEN_KEYS)
        updateKeys()
    }

    private fun showPanel() {
        showScreen(SCREEN_MEMES)
        selectTab(TAB_SUGGEST)
    }

    private fun showEmoji() = showScreen(SCREEN_EMOJI)

    private fun showClips() {
        rememberClip()
        clipList.removeAllViews()
        if (clips.isEmpty()) clipList.addView(clipRow("복사한 글이 없습니다.", null))
        clips.forEach { text -> clipList.addView(clipRow(text) { commitPlain(text) }) }
        showScreen(SCREEN_CLIPS)
    }

    private fun clipRow(text: String, onClick: (() -> Unit)?) = TextView(this).apply {
        this.text = text
        setTextColor(fgColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        maxLines = 2
        setPadding(dp(16), dp(12), dp(16), dp(12))
        if (onClick != null) setOnClickListener { onClick() }
    }

    /** Adds the text on the clipboard to [clips], unless the app that copied it marked it as sensitive. */
    private fun rememberClip() {
        val clip = runCatching { clipboard.primaryClip }.getOrNull() ?: return
        if (clip.description.extras?.getBoolean(EXTRA_IS_SENSITIVE) == true) return
        val text = clip.getItemAt(0)?.text?.toString()?.takeIf { it.isNotBlank() } ?: return
        clips.remove(text)
        clips.addFirst(text)
        while (clips.size > MAX_CLIPS) clips.removeLast()
    }

    private fun openSettings() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Hands over to an installed voice keyboard, which switches back by itself when it is done. */
    private fun startVoiceInput() {
        val manager = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val voice = manager.enabledInputMethodList.firstOrNull { method ->
            method.packageName != packageName &&
                (0 until method.subtypeCount).any { method.getSubtypeAt(it).mode == "voice" }
        }
        if (voice == null) {
            toast("켜져 있는 음성 입력기가 없습니다. 설정의 키보드 목록에서 음성 입력을 켜 주세요.")
            return
        }
        finishComposing()
        switchInputMethod(voice.id)
    }

    // ---- suggestions ----

    /** Finds memes for the text before the cursor and shows them in the strip above the keys. */
    private fun loadSuggestions() {
        main.removeCallbacks(suggestLater)
        val typed = if (mayRead) currentInputConnection?.getTextBeforeCursor(READ_CHARS, 0)?.toString().orEmpty() else ""
        val token = ++generation
        worker.execute {
            // Log the failure only: the exception comes from the database and carries none of the typed text.
            val result = runCatching { suggestions.forText(typed) }
                .onFailure { Log.w(TAG, "could not look up suggestions", it) }
                .getOrNull()
            main.post {
                if (token != generation) return@post
                matched = result?.images.orEmpty()
                matchedLabel = result?.matchedTags.orEmpty().take(3).joinToString(", ").let { if (it.isEmpty()) "" else "'$it' 추천" }
                stripAdapter.submit(matched)
                strip.scrollToPosition(0)
                updateToolbar()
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
        if (id == TAB_SUGGEST && matched.isNotEmpty()) {
            show(matched, matchedLabel, "")
            return
        }
        val token = ++generation
        worker.execute {
            when (id) {
                TAB_SUGGEST -> {
                    // Nothing matched: fall back to what the user sends most recently, then to the newest memes.
                    val recent = runCatching { suggestions.recents() }.getOrDefault(emptyList())
                    val fallback = recent.ifEmpty { runCatching { suggestions.newest() }.getOrDefault(emptyList()) }
                    val label = when {
                        fallback.isEmpty() -> ""
                        recent.isNotEmpty() -> "맞는 태그가 없어 최근에 쓴 짤을 보여 드려요"
                        else -> "맞는 태그가 없어 최근에 추가한 짤을 보여 드려요"
                    }
                    main.post {
                        if (token == generation && tab == id) show(fallback, label, "앱에서 짤을 먼저 등록해 주세요.")
                    }
                }
                else -> {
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
                showKeys()
            }
        }
    }

    private fun commit(uri: Uri, mime: String): Boolean {
        val connection = currentInputConnection ?: return false
        val editor = currentInputEditorInfo ?: return false
        // Committing while a syllable is still being composed can make the editor lose focus.
        finishComposing()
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

    override fun onDestroy() {
        main.removeCallbacks(suggestLater)
        clipboard.removePrimaryClipChangedListener(clipListener)
        worker.shutdownNow()
        thumbLoader.shutdownNow()
        runCatching { db.close() }
        super.onDestroy()
    }

    // ---- grid ----

    private inner class MemeAdapter(private val cellDp: Int) : RecyclerView.Adapter<MemeHolder>() {
        private var items: List<ImageRow> = emptyList()

        fun submit(next: List<ImageRow>) {
            items = next
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MemeHolder {
            val view = ImageView(parent.context).apply {
                layoutParams = ViewGroup.MarginLayoutParams(dp(cellDp - 4), dp(cellDp - 4)).apply {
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

    private inner class EmojiAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = EMOJI.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view = TextView(parent.context).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44))
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                setTextColor(fgColor)
            }
            return object : RecyclerView.ViewHolder(view) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val emoji = EMOJI[position]
            (holder.itemView as TextView).text = emoji
            holder.itemView.setOnClickListener { commitPlain(emoji) }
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
        private const val STRIP_DP = 44
        private const val BODY_DP = 250
        private const val SUGGEST_DELAY_MS = 150L
        private const val MODE_LETTERS = 0
        private const val MODE_SYMBOLS = 1
        private const val MODE_NUMBERS = 2
        private const val SHIFT_OFF = 0
        private const val SHIFT_ONCE = 1
        private const val SHIFT_LOCK = 2
        private const val SCREEN_KEYS = 0
        private const val SCREEN_MEMES = 1
        private const val SCREEN_EMOJI = 2
        private const val SCREEN_CLIPS = 3
        private const val EMOJI_COLUMNS = 8
        private const val MAX_CLIPS = 20
        // ClipDescription.EXTRA_IS_SENSITIVE, which is only a named constant from API 33.
        private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
        private val EMOJI = (
            "😀 😃 😄 😁 😆 😅 🤣 😂 🙂 🙃 😉 😊 😇 🥰 😍 🤩 😘 😗 😚 😙 😋 😛 😜 🤪 😝 🤑 🤗 🤭 🤫 🤔 🤐 🤨 " +
                "😐 😑 😶 😏 😒 🙄 😬 🤥 😌 😔 😪 🤤 😴 😷 🤒 🤕 🤢 🤮 🤧 🥵 🥶 🥴 😵 🤯 🤠 🥳 😎 🤓 🧐 😕 😟 🙁 " +
                "😮 😯 😲 😳 🥺 😦 😧 😨 😰 😥 😢 😭 😱 😖 😣 😞 😓 😩 😫 🥱 😤 😡 😠 🤬 😈 👿 💀 💩 🤡 👻 👽 🤖 " +
                "👍 👎 👌 🤞 🤟 🤘 🤙 👈 👉 👆 👇 ✋ 👋 👏 🙌 🙏 💪 🤝 👀 💋 💯 💢 💥 💦 💤 🔥 ✨ 🎉 🎁 🏆 " +
                "💛 💚 💙 💜 🖤 🤍 🤎 💔 💕 💖 💗 💘 💝 🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🐔 🐧 🐦 🐤 " +
                "🍎 🍊 🍋 🍌 🍉 🍇 🍓 🍑 🍒 🍍 🍅 🥑 🌽 🥕 🍞 🧀 🍗 🍖 🍔 🍟 🍕 🌭 🍜 🍣 🍙 🍚 🍰 🍩 🍪 🍫 ☕ 🍺"
            ).split(" ")
        private const val TAB_SUGGEST = 0
        private const val TAB_RECENT = 1
        private const val TAB_FAVORITE = 2
    }
}
