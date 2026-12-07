package com.memerec.app.ime

import android.content.ClipDescription
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.memerec.app.data.Db
import com.memerec.app.data.Pref
import java.io.File

// The panels that take the place of the keys. Each keeps its own data for as long as the keyboard service
// lives and builds a new view whenever the service builds its input view. Colours and sizes come from the service.

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

private fun MemeKeyboardService.label(text: String, sp: Float = 14f) = TextView(this).apply {
    this.text = text
    setTextColor(fgColor)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    gravity = Gravity.CENTER
}

/** Emoji by category, the ones used recently, kaomoji and extra symbols. */
class EmojiPanel(private val service: MemeKeyboardService) {

    private val paint = Paint()
    private val drawable = HashMap<Int, List<String>>()
    private val toneable = HashMap<String, Boolean>()
    private var recents: List<String> = emptyList()
    private var shown: List<String> = emptyList()
    private var tab = 0
    private val tabViews = ArrayList<TextView>()
    private val adapter = Adapter()
    private lateinit var grid: RecyclerView
    private lateinit var layout: GridLayoutManager
    private lateinit var variants: LinearLayout
    private lateinit var empty: TextView

    /** The skin tone put on every emoji that takes one; empty for none. */
    private val tone get() = service.settings[Pref.SKIN_TONE]

    fun createView(): View {
        tabViews.clear()
        val root = LinearLayout(service).apply { orientation = LinearLayout.VERTICAL }
        variants = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        root.addView(variants, LinearLayout.LayoutParams(MATCH, service.dp(44)))
        layout = GridLayoutManager(service, 8)
        grid = RecyclerView(service).apply {
            layoutManager = layout
            adapter = this@EmojiPanel.adapter
        }
        root.addView(grid, LinearLayout.LayoutParams(MATCH, 0, 1f))
        empty = service.label("최근에 쓴 이모지가 없습니다.").apply { visibility = View.GONE }
        root.addView(empty, LinearLayout.LayoutParams(MATCH, 0, 1f))

        val tabs = LinearLayout(service).apply { orientation = LinearLayout.HORIZONTAL }
        tabs.addView(tabButton("🔍", "이모지 검색") { service.startEmojiSearch() })
        (listOf("🕘" to "최근 사용") + EmojiData.CATEGORIES.map { it.icon to it.name }).forEachIndexed { index, (icon, name) ->
            val view = tabButton(icon, name) { select(index) }
            tabViews.add(view)
            tabs.addView(view)
        }
        root.addView(
            HorizontalScrollView(service).apply {
                isHorizontalScrollBarEnabled = false
                addView(tabs)
            },
            LinearLayout.LayoutParams(MATCH, service.dp(40)),
        )
        return root
    }

    private fun tabButton(icon: String, name: String, onClick: () -> Unit) = service.label(icon, 16f).apply {
        contentDescription = name
        minWidth = service.dp(46)
        setPadding(service.dp(8), 0, service.dp(8), 0)
        layoutParams = LinearLayout.LayoutParams(WRAP, MATCH)
        setOnClickListener { onClick() }
    }

    /** Shows the panel: recently used emoji when there are any, the first category otherwise. */
    fun open() {
        if (service.locked) {
            recents = emptyList()
            select(1)
            return
        }
        service.worker.execute {
            val read = runCatching { service.db.kept(Db.KEPT_EMOJI).map { it.first } }.getOrDefault(emptyList())
            service.main.post {
                recents = read
                select(if (read.isEmpty()) 1 else 0)
            }
        }
    }

    private fun select(index: Int) {
        tab = index
        variants.visibility = View.GONE
        tabViews.forEachIndexed { i, view -> view.alpha = if (i == index) 1f else 0.45f }
        val category = EmojiData.CATEGORIES.getOrNull(index - 1)
        layout.spanCount = category?.columns ?: 8
        // What the device's font cannot draw would show as an empty box, so it is left out.
        shown = if (category == null) recents else drawable.getOrPut(index) {
            if (category.columns == 8) category.items.filter { paint.hasGlyph(it) } else category.items
        }
        adapter.notifyDataSetChanged()
        grid.scrollToPosition(0)
        empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        grid.visibility = if (shown.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun takesTone(emoji: String) = toneable.getOrPut(emoji) {
        emoji.codePointCount(0, emoji.length) == 1 && paint.hasGlyph(emoji + TONES[0])
    }

    /** [emoji] with the user's skin tone, when it takes one. */
    fun toned(emoji: String) = if (tone.isNotEmpty() && takesTone(emoji)) emoji + tone else emoji

    /** Types [emoji] and remembers it as recently used, unless the field is private. */
    fun use(emoji: String) {
        service.commitToField(emoji)
        if (!service.mayRecordUse || service.locked) return
        recents = (listOf(emoji) + recents.filter { it != emoji }).take(MAX_RECENT)
        service.worker.execute {
            // A write can fail while the app is writing; the recent list is not worth retrying for.
            runCatching { service.db.keep(Db.KEPT_EMOJI, emoji, limit = MAX_RECENT) }
                .onFailure { Log.w("MemeKeyboard", "could not save a recent emoji", it) }
        }
    }

    private fun showTones(base: String) {
        variants.removeAllViews()
        (listOf("") + TONES).forEach { modifier ->
            val view = service.label(base + modifier, 24f)
            view.setOnClickListener {
                service.changeSetting(Pref.SKIN_TONE, modifier)
                variants.visibility = View.GONE
                use(base + modifier)
                adapter.notifyDataSetChanged()
            }
            variants.addView(view, LinearLayout.LayoutParams(0, MATCH, 1f))
        }
        variants.visibility = View.VISIBLE
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = shown.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view = service.label("", 24f).apply {
                layoutParams = ViewGroup.LayoutParams(MATCH, service.dp(44))
                maxLines = 1
            }
            return object : RecyclerView.ViewHolder(view) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val base = shown[position]
            val wide = layout.spanCount != 8
            // Recently used emoji are shown as they were typed.
            val text = if (tab == 0 || wide) base else toned(base)
            val view = holder.itemView as TextView
            view.text = text
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (wide) 14f else 24f)
            view.setOnClickListener { use(text) }
            view.setOnLongClickListener {
                val canTone = tab != 0 && !wide && takesTone(base)
                if (canTone) showTones(base)
                canTone
            }
        }
    }

    companion object {
        private const val MAX_RECENT = 32
        val TONES = listOf("🏻", "🏼", "🏽", "🏾", "🏿")
    }
}

/**
 * What was copied while the keyboard was running. Text and images are kept in memory and in temporary
 * files only; pinned text is stored on the device.
 */
class ClipboardPanel(private val service: MemeKeyboardService) {

    private class Clip(val text: String?, val file: File?, val mime: String?)

    private val clips = ArrayDeque<Clip>()
    private var pins: List<String> = emptyList()
    private var list: LinearLayout? = null
    private var copies = 0
    private val dir get() = File(service.cacheDir, "clipboard").apply { mkdirs() }

    /** Removes the copies of images. Called when the service starts and ends. */
    fun wipeFiles() {
        clips.removeAll { it.file != null }
        dir.listFiles()?.forEach { it.delete() }
    }

    /** Adds what is on the clipboard, unless the app that copied it marked it as sensitive. */
    fun remember() {
        // Nothing is kept from a password field or one that asked not to be learned from.
        if (service.isInputViewShown && !service.mayRead) return
        val clip = runCatching { service.clipboard.primaryClip }.getOrNull() ?: return
        if (clip.description.extras?.getBoolean(EXTRA_IS_SENSITIVE) == true) return
        val item = clip.getItemAt(0) ?: return
        val uri = item.uri
        if (uri != null && clip.description.hasMimeType("image/*")) {
            // What the keyboard itself put there (a meme, or one of these copies) is not a new item.
            if (uri.authority == "${service.packageName}.files") return
            val mime = (0 until clip.description.mimeTypeCount).map { clip.description.getMimeType(it) }
                .firstOrNull { ClipDescription.compareMimeTypes(it, "image/*") } ?: return
            val file = File(dir, "${++copies}")
            // The right to read the image ends with the next copy, so it is copied now.
            service.worker.execute {
                val ok = runCatching {
                    service.contentResolver.openInputStream(uri)!!.use { input ->
                        file.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var total = 0L
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                total += read
                                if (total > MAX_IMAGE_BYTES) error("too large")
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                }.isSuccess
                if (!ok) {
                    file.delete()
                    return@execute
                }
                service.main.post { add(Clip(null, file, mime)) }
            }
            return
        }
        val text = item.text?.toString()?.takeIf { it.isNotBlank() } ?: return
        if (text in pins) return
        clips.removeAll { it.text == text }
        add(Clip(text, null, null))
    }

    private fun add(clip: Clip) {
        clips.addFirst(clip)
        while (clips.size > MAX_CLIPS) clips.removeLast().file?.delete()
        while (clips.count { it.file != null } > MAX_IMAGES) {
            val oldest = clips.last { it.file != null }
            clips.remove(oldest)
            oldest.file?.delete()
        }
        if (list != null) render()
    }

    fun createView(): View {
        val root = LinearLayout(service).apply { orientation = LinearLayout.VERTICAL }
        val clear = service.label("모두 지우기").apply {
            setPadding(service.dp(16), 0, service.dp(16), 0)
            setOnClickListener {
                clips.forEach { it.file?.delete() }
                clips.clear()
                render()
            }
        }
        root.addView(
            LinearLayout(service).apply {
                gravity = Gravity.END
                addView(clear, LinearLayout.LayoutParams(WRAP, MATCH))
            },
            LinearLayout.LayoutParams(MATCH, service.dp(36)),
        )
        val rows = LinearLayout(service).apply { orientation = LinearLayout.VERTICAL }
        list = rows
        root.addView(ScrollView(service).apply { addView(rows) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        return root
    }

    /** Shows the panel with the pinned items read again. */
    fun open() {
        remember()
        service.worker.execute {
            val read = runCatching { service.db.kept(Db.KEPT_CLIP).map { it.first } }.getOrDefault(emptyList())
            service.main.post {
                pins = read
                render()
            }
        }
    }

    private fun render() {
        val rows = list ?: return
        rows.removeAllViews()
        if (pins.isEmpty() && clips.isEmpty()) {
            rows.addView(service.label("복사한 항목이 없습니다.").apply { setPadding(0, service.dp(24), 0, 0) })
            return
        }
        pins.forEach { text -> rows.addView(row(text, null, pinned = true)) }
        clips.forEach { clip -> rows.addView(row(clip.text, clip, pinned = false)) }
    }

    private fun row(text: String?, clip: Clip?, pinned: Boolean): View {
        val row = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(service.dp(16), service.dp(6), service.dp(4), service.dp(6))
        }
        val file = clip?.file
        if (file != null) {
            val image = ImageView(service).apply {
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                contentDescription = "복사한 이미지"
                setOnClickListener { service.sendFile(file, clip.mime!!) }
            }
            service.worker.execute {
                val options = BitmapFactory.Options().apply { inSampleSize = 4 }
                val bitmap = BitmapFactory.decodeFile(file.path, options) ?: return@execute
                service.main.post { image.setImageBitmap(bitmap) }
            }
            row.addView(image, LinearLayout.LayoutParams(service.dp(72), service.dp(72)))
            row.addView(View(service), LinearLayout.LayoutParams(0, 0, 1f))
        } else {
            val view = service.label(text!!, 15f).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                maxLines = 2
                if (pinned) setTypeface(null, Typeface.BOLD)
                setOnClickListener { service.commitToField(text) }
            }
            row.addView(view, LinearLayout.LayoutParams(0, WRAP, 1f))
            row.addView(button(if (pinned) "고정 해제" else "고정") { setPinned(text, !pinned) })
        }
        row.addView(
            button("삭제") {
                if (pinned) setPinned(text!!, false, keep = false) else {
                    clips.remove(clip)
                    file?.delete()
                    render()
                }
            },
        )
        return row
    }

    private fun button(text: String, onClick: () -> Unit) = service.label(text, 13f).apply {
        setTextColor(service.accentColor)
        setPadding(service.dp(10), service.dp(8), service.dp(10), service.dp(8))
        setOnClickListener { onClick() }
    }

    /** Pins or unpins [text]. An unpinned item goes back to the list in memory unless [keep] is false. */
    private fun setPinned(text: String, pinned: Boolean, keep: Boolean = true) {
        if (pinned) {
            clips.removeAll { it.text == text }
            pins = listOf(text) + pins
        } else {
            pins = pins - text
            if (keep) clips.addFirst(Clip(text, null, null))
        }
        render()
        service.worker.execute {
            runCatching { if (pinned) service.db.keep(Db.KEPT_CLIP, text) else service.db.dropKept(Db.KEPT_CLIP, text) }
                .onFailure { Log.w("MemeKeyboard", "could not save a pinned item", it) }
        }
    }

    private companion object {
        const val MAX_CLIPS = 20
        const val MAX_IMAGES = 5
        const val MAX_IMAGE_BYTES = 5L * 1024 * 1024
        // ClipDescription.EXTRA_IS_SENSITIVE, which is only a named constant from API 33.
        const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
    }
}

/** Arrow keys, selection and the clipboard actions of the field. */
class EditPanel(private val service: MemeKeyboardService) {

    private var selecting = false

    fun createView(): View {
        selecting = false
        val root = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(service.dp(6), service.dp(6), service.dp(6), service.dp(6))
        }
        lateinit var select: TextView
        select = key("선택") {
            selecting = !selecting
            select.setBackgroundColor(if (selecting) service.accentColor else service.keyColor)
            select.setTextColor(if (selecting) service.colors.onAccent else service.colors.text)
        }
        fun arrow(text: String, dx: Int, dy: Int) = key(text) { service.moveCursor(dx, dy, selecting) }
        fun action(text: String, id: Int) = key(text) {
            service.currentInputConnection?.performContextMenuAction(id)
            if (selecting) select.performClick()
        }
        listOf(
            listOf(select, arrow("↑", 0, -1), action("모두 선택", android.R.id.selectAll), action("복사", android.R.id.copy)),
            listOf(arrow("←", -1, 0), arrow("↓", 0, 1), arrow("→", 1, 0), action("잘라내기", android.R.id.cut)),
            listOf(action("붙여넣기", android.R.id.paste)),
        ).forEach { keys ->
            val row = LinearLayout(service).apply { orientation = LinearLayout.HORIZONTAL }
            keys.forEach { row.addView(it, LinearLayout.LayoutParams(0, MATCH, 1f).apply { setMargins(4, 4, 4, 4) }) }
            root.addView(row, LinearLayout.LayoutParams(MATCH, 0, 1f))
        }
        return root
    }

    private fun key(text: String, onClick: () -> Unit) = service.label(text, 16f).apply {
        setTextColor(service.colors.text)
        setBackgroundColor(service.keyColor)
        setOnClickListener { onClick() }
    }
}
