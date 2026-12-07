package com.memerec.app.ime

import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.inputmethodservice.InputMethodService
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.text.TextUtils
import android.text.InputType
import android.util.Log
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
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
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.memerec.app.R
import com.memerec.app.data.Db
import com.memerec.app.data.ImageFiles
import com.memerec.app.data.ImageRow
import com.memerec.app.data.KeyboardSettings
import com.memerec.app.data.Pref
import com.memerec.app.data.Suggestions
import com.memerec.app.data.UsageLog
import com.memerec.app.ui.KeyboardSettingsActivity
import com.memerec.hangul.KeypadComposer
import com.memerec.hangul.KeypadRules
import com.memerec.hangul.Dubeolsik
import com.memerec.hangul.HangulComposer
import com.memerec.typing.MultiTap
import com.memerec.typing.TypingRules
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

    internal val main = Handler(Looper.getMainLooper())
    internal val worker = Executors.newSingleThreadExecutor()
    private val thumbLoader = Executors.newFixedThreadPool(2)
    private val thumbs = object : LruCache<Long, Bitmap>(12 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount / 1024
    }

    internal val db by lazy { Db(this) }
    private val suggestions by lazy { Suggestions(this, db) }

    private lateinit var keyboard: KeyboardView
    private lateinit var body: View
    /** Toolbar buttons that show the user's own content, hidden on the lock screen. */
    private var personalButtons: List<View> = emptyList()
    private lateinit var panel: View
    private val emojiPanel = EmojiPanel(this)
    private val clipPanel = ClipboardPanel(this)
    private val editPanel = EditPanel(this)
    private lateinit var emojiView: View
    private lateinit var clipView: View
    private lateinit var editView: View
    private lateinit var moreView: LinearLayout
    private lateinit var toolRow: LinearLayout
    private lateinit var searchRow: View
    private lateinit var searchText: TextView
    private val searchAdapter = SearchAdapter()
    /** The emoji search words being typed; null when not searching. Kept in memory only. */
    private var searchQuery: StringBuilder? = null
    /** Set by the arrow on the meme strip: the toolbar stays until the next character is typed. */
    private var toolbarPinned = false
    private lateinit var back: View
    private lateinit var tools: View
    private lateinit var stripBox: View
    private lateinit var strip: RecyclerView
    private lateinit var tabBar: View
    private lateinit var title: TextView
    private var screen = SCREEN_KEYS

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { clipPanel.remember() }
    internal val clipboard get() = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private lateinit var status: TextView
    private lateinit var grid: RecyclerView
    private lateinit var empty: TextView
    private val tabViews = ArrayList<TextView>()
    private val adapter = MemeAdapter { gridCellDp }
    private val stripAdapter = MemeAdapter { STRIP_DP }

    /**
     * What is being typed and can still change: Hangul from the two-set keys or from a keypad with
     * [rules], or the character of a key that holds several. Only one of them holds text at a time.
     */
    private class Composer {
        private val twoSet = HangulComposer()
        private var keypad: KeypadComposer? = null
        private val taps = MultiTap()
        var rules: KeypadRules? = null
            set(value) {
                if (field === value) return
                field = value
                keypad = value?.let { KeypadComposer(it) }
            }
        private val hangul get() = keypad?.composing ?: twoSet.composing
        val composing get() = hangul + taps.composing
        /** On some keypads a space first ends the letter being built, so the same consonant can follow. */
        val spaceBreaks get() = rules?.spaceBreaks == true && hangul.isNotEmpty()

        fun input(key: Char): String {
            val done = taps.composing
            taps.clear()
            return done + (keypad?.input(key) ?: twoSet.input(key))
        }

        /** A press of a key that holds [characters]. */
        fun tap(characters: String): String {
            val done = hangul
            twoSet.clear()
            keypad?.clear()
            return done + taps.input(characters)
        }

        fun backspace(): Boolean {
            if (taps.composing.isEmpty()) return keypad?.backspace() ?: twoSet.backspace()
            taps.clear()
            return true
        }

        /** After a wait the same key starts a new letter instead of changing the last one. */
        fun pause() {
            keypad?.pause()
            taps.pause()
        }

        fun clear() {
            twoSet.clear()
            keypad?.clear()
            taps.clear()
        }
    }
    private val composer = Composer()
    private var lastKeyAt = 0L
    /** Words that offer a phrase when typed, as word to phrase. */
    private var shortcuts: Map<String, String> = emptyMap()
    /** The shortcut found before the cursor, as word to phrase. */
    private var shortcut: Pair<String, String>? = null
    private lateinit var shortcutChip: TextView
    private var speech: TextToSpeech? = null
    private var speechReady = false
    /** Physical keys whose press was used here, so their release is not passed on either. */
    private val usedKeys = HashSet<Int>()
    private var mode = MODE_LETTERS
    private var symbolPage = 0
    /** The language the user last chose; [korean] can differ from it in fields that only take Latin text. */
    private var preferKorean = true
    private var korean = true
    private var shift = SHIFT_OFF
    private var shownLayout: List<Any>? = null
    internal var settings = KeyboardSettings()
        private set
    private var field = FieldKind.GENERAL
    /** True while the device is locked: nothing of the user's own (memes, clipboard) is shown. */
    internal var locked = false
        private set
    private var passwordField = false
    private var lastSpaceAt = 0L
    /** Where the cursor is, as the field last reported it. Used where the text itself may not be read. */
    private var selectionStart = 0

    private var tab = TAB_SUGGEST
    private var matched: List<ImageRow> = emptyList()
    private var matchedLabel = ""
    internal var mayRead = true
        private set
    internal var mayRecordUse = true
        private set
    private var generation = 0
    private val suggestLater = Runnable { loadSuggestions() }

    private val dark get() =
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    /** The colours of the input view. Chosen each time the view is built. */
    internal lateinit var colors: KeyboardColors
        private set
    private val bgColor get() = colors.background
    internal val fgColor get() = colors.onBackground
    internal val accentColor get() = colors.accent
    internal val keyColor get() = colors.key
    /** Height of one row of keys and of the panels, which depend on the size option and the orientation. */
    private var rowDp = ROW_DP
    private val panelDp get() = rowDp * 5
    private var gridCellDp = CELL_DP
    private var periodSymbols = KeyLayouts.PERIOD_SYMBOLS

    internal fun dp(value: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    // ---- view ----

    override fun onCreateInputView(): View {
        tabViews.clear()
        colors = KeyboardColors.of(settings, dark)
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        // The size options are for the upright screen. On its side the keyboard is lower, to leave room for the app.
        rowDp = if (landscape) LANDSCAPE_ROW_DP else ROW_DP * settings.int(Pref.HEIGHT).coerceIn(MIN_HEIGHT, MAX_HEIGHT) / 100
        val gridRows = if (panelDp >= 2 * MIN_CELL_DP + STATUS_DP) 2 else 1
        gridCellDp = minOf(CELL_DP, (panelDp - STATUS_DP) / gridRows)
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
        toolRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        moreView = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        buildToolbar()
        tools = toolRow
        bar.addView(toolRow, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        // Replaces the toolbar while memes are suggested.
        val suggestRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        suggestRow.addView(
            barButton("‹") {
                toolbarPinned = true
                updateToolbar()
            }.apply { contentDescription = "툴바 보기" },
        )
        suggestRow.addView(iconButton(R.drawable.ic_kb_meme, "짤 모두 보기") { showPanel() })
        // The phrase of a shortcut typed just before the cursor. Tapping it replaces the word.
        shortcutChip = barButton("") { useShortcut() }.apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(120)
            setTextColor(accentColor)
            visibility = View.GONE
        }
        suggestRow.addView(shortcutChip)
        strip = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MemeKeyboardService, RecyclerView.HORIZONTAL, false)
            adapter = stripAdapter
        }
        suggestRow.addView(strip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        stripBox = suggestRow
        bar.addView(suggestRow, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        // Replaces both while emoji are searched: what is typed goes here, not to the app.
        val search = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        search.addView(
            barButton("✕") {
                stopSearch()
                showEmoji()
            }.apply { contentDescription = "검색 닫기" },
        )
        searchText = TextView(this).apply {
            setTextColor(fgColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            maxLines = 1
        }
        search.addView(searchText, LinearLayout.LayoutParams(dp(110), ViewGroup.LayoutParams.WRAP_CONTENT))
        search.addView(
            RecyclerView(this).apply {
                layoutManager = LinearLayoutManager(this@MemeKeyboardService, RecyclerView.HORIZONTAL, false)
                adapter = searchAdapter
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f),
        )
        searchRow = search
        bar.addView(search, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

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
            layoutManager = GridLayoutManager(this@MemeKeyboardService, gridRows, RecyclerView.HORIZONTAL, false)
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

        keyboard = KeyboardView(this, colors, settings.fontScale).apply {
            onKey = ::onKey
            onShiftUsed = {
                shift = SHIFT_OFF
                applyAutoCapital()
                updateKeys()
            }
            onCursor = ::moveCursor
            onUndo = { sendKey(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON) }
            onRedo = {
                sendKey(
                    KeyEvent.KEYCODE_Z,
                    KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON,
                )
            }
            onLanguageSwipe = {
                switchLanguage()
                updateKeys()
            }
            onVoice = ::startVoiceInput
        }
        shownLayout = null
        applySettingsToKeys()
        val body = FrameLayout(this)
        this.body = body
        body.addView(keyboard)
        body.addView(memes)

        emojiView = emojiPanel.createView()
        clipView = clipPanel.createView()
        editView = editPanel.createView()
        listOf(emojiView, clipView, editView, moreView).forEach { body.addView(it) }
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(panelDp)))

        // Voice input on the left and "hide keyboard" on the right, as under the Samsung Keyboard.
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            // The top padding keeps the two buttons clear of the bottom row of keys.
            setPadding(dp(24), dp(10), dp(24), 0)
        }
        bottom.addView(iconButton(R.drawable.ic_kb_mic, "음성 입력") { startVoiceInput() })
        bottom.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))
        bottom.addView(iconButton(R.drawable.ic_kb_hide, "키보드 숨기기") { requestHideSelf(0) })
        if (!landscape && settings.on(Pref.BOTTOM_BUTTONS)) root.addView(bottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)))

        // Space beside and under the keyboard: what a wide screen has to spare, the size options, and the
        // empty side of the one-handed keyboard.
        val screenWidth = resources.displayMetrics.widthPixels
        val spare = maxOf(0, screenWidth - dp(MAX_WIDTH_DP)) / 2
        var left = spare
        var right = spare
        var lift = 0
        val oneHanded = !landscape && settings[Pref.MODE_PORTRAIT] == "1"
        val onLeft = settings[Pref.ONE_HAND_SIDE] == "left"
        if (!landscape) {
            left += dp(settings.int(Pref.SIDE_LEFT).coerceIn(0, MAX_SIDE_DP))
            right += dp(settings.int(Pref.SIDE_RIGHT).coerceIn(0, MAX_SIDE_DP))
            lift = dp(settings.int(Pref.BOTTOM).coerceIn(0, MAX_SIDE_DP))
        }
        if (oneHanded) {
            val empty = ((screenWidth - left - right) * ONE_HAND_EMPTY).toInt()
            if (onLeft) right += empty else left += empty
        }
        val handBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            if (oneHanded) {
                addView(
                    barButton(if (onLeft) "▶" else "◀") {
                        changeSetting(Pref.ONE_HAND_SIDE, if (onLeft) "right" else "left")
                        rebuildView()
                    }.apply { contentDescription = "반대쪽으로 옮기기" },
                )
                addView(
                    barButton("⤢") {
                        changeSetting(Pref.MODE_PORTRAIT, "0")
                        rebuildView()
                    }.apply { contentDescription = "일반 키보드로" },
                )
            }
        }
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(bgColor)
            val before = if (oneHanded && !onLeft) handBar else View(context)
            val after = if (oneHanded && onLeft) handBar else View(context)
            addView(before, LinearLayout.LayoutParams(left, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(root, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(after, LinearLayout.LayoutParams(right, ViewGroup.LayoutParams.MATCH_PARENT))
        }

        // Keep the grid clear of the gesture bar / 3-button navigation bar.
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            view.setPadding(0, 0, 0, bottom + lift)
            insets
        }
        // The enlarged letter and the long-press pop-up are drawn over the toolbar, above the keys.
        val overlay = KeyOverlay(this, keyboard)
        keyboard.overlay = overlay
        // The overlay follows the height of the keyboard; asking for all the height would fill the screen.
        outer.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            if (overlay.layoutParams.height != bottom - top) {
                overlay.layoutParams.height = bottom - top
                overlay.post { overlay.requestLayout() }
            }
        }
        return FrameLayout(this).apply {
            addView(outer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0))
        }
    }

    private class Tool(val id: String, val icon: Int, val label: String, val personal: Boolean, val run: () -> Unit)

    private val allTools by lazy {
        listOf(
            Tool("emoji", R.drawable.ic_kb_emoji, "이모지", false) { showEmoji() },
            Tool("clipboard", R.drawable.ic_kb_clipboard, "클립보드", true) { showClips() },
            Tool("edit", R.drawable.ic_kb_edit, "텍스트 편집", false) { showScreen(SCREEN_EDIT) },
            Tool("settings", R.drawable.ic_kb_settings, "설정", false) { openSettings() },
            Tool("voice", R.drawable.ic_kb_mic, "음성 입력", false) { startVoiceInput() },
        )
    }

    /** Fills the toolbar and the "more" panel in the order the user chose. The meme button is always first. */
    private fun buildToolbar() {
        val order = settings[Pref.TOOLBAR_ORDER].split(",")
        val tools = listOf(Tool("meme", R.drawable.ic_kb_meme, "짤", true) { showPanel() }) +
            order.mapNotNull { id -> allTools.firstOrNull { it.id == id } } + allTools.filter { it.id !in order }
        val personal = ArrayList<View>()
        fun button(tool: Tool) = iconButton(tool.icon, tool.label, tool.run).also { if (tool.personal) personal.add(it) }

        toolRow.removeAllViews()
        tools.take(TOOLBAR_SHOWN).forEach { toolRow.addView(button(it), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)) }
        toolRow.addView(
            barButton("⋯") { showScreen(SCREEN_MORE) }.apply { contentDescription = "툴바 펼치기" },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f),
        )

        moreView.removeAllViews()
        tools.chunked(MORE_COLUMNS).forEach { chunk ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { tool ->
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setOnClickListener { tool.run() }
                }
                cell.addView(button(tool).apply { isClickable = false })
                cell.addView(barButton(tool.label) {}.apply { isClickable = false; setPadding(0, 0, 0, 0) })
                if (tool.personal) personal.add(cell)
                row.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            }
            repeat(MORE_COLUMNS - chunk.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f)) }
            moreView.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(84)))
        }
        personalButtons = personal
        personalButtons.forEach { it.visibility = if (locked) View.INVISIBLE else View.VISIBLE }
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
        // Copies of images left behind when the process was killed.
        clipPanel.wipeFiles()
        clipboard.addPrimaryClipChangedListener(clipListener)
        loadSettings()
    }

    /** Reads the options the settings screen stored. They are read again each time the keyboard appears. */
    private fun loadSettings() {
        worker.execute {
            val read = runCatching { KeyboardSettings(db.settings()) }
                .onFailure { Log.w(TAG, "could not read settings", it) }
                .getOrNull() ?: return@execute
            val symbols = KeyLayouts.symbolRows(runCatching { db.kept(Db.KEPT_SYMBOLS).firstOrNull()?.second }.getOrNull())
            val words = runCatching { db.kept(Db.KEPT_SHORTCUT).toMap() }.getOrDefault(emptyMap())
            main.post {
                shortcuts = words
                if (read == settings && symbols == periodSymbols) return@post
                // Colours and sizes are fixed when the view is built, so a change in them needs a new view.
                val rebuild = VIEW_PREFS.any { read[it] != settings[it] }
                settings = read
                periodSymbols = symbols
                syncSpeech()
                if (!::keyboard.isInitialized) return@post
                if (rebuild) {
                    rebuildView()
                    return@post
                }
                applySettingsToKeys()
                buildToolbar()
                shownLayout = null
                applyAutoCapital()
                if (screen == SCREEN_KEYS) updateKeys()
                loadSuggestions()
            }
        }
    }

    /** Starts or stops the speech engine to match the "read aloud" option. */
    private fun syncSpeech() {
        if (!settings.on(Pref.READ_ALOUD)) {
            speech?.shutdown()
            speech = null
            speechReady = false
            return
        }
        if (speech != null) return
        speech = TextToSpeech(this) { status ->
            val engine = speech ?: return@TextToSpeech
            if (status != TextToSpeech.SUCCESS) return@TextToSpeech
            // Only a voice that works without the network: what is typed must not leave the device.
            val voice = runCatching { engine.voices }.getOrNull()
                ?.firstOrNull { it.locale.language == "ko" && !it.isNetworkConnectionRequired } ?: return@TextToSpeech
            engine.voice = voice
            speechReady = true
        }
    }

    /** Reads a typed key aloud. Never in a password field. */
    private fun speak(text: String) {
        if (speechReady && !passwordField) speech?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "key")
    }

    /** Builds the input view again with the options as they are now. */
    private fun rebuildView() {
        setInputView(onCreateInputView())
        showKeys()
    }

    private fun applySettingsToKeys() {
        keyboard.holdMs = settings.int(Pref.HOLD_MS).toLong()
        keyboard.backspaceSpeed = settings.int(Pref.BACKSPACE_SPEED)
        keyboard.vibrate = settings.on(Pref.VIBRATE)
        keyboard.vibrateStrength = settings.int(Pref.VIBRATE_STRENGTH)
        keyboard.sound = settings.on(Pref.SOUND)
        // A password must not be readable over someone's shoulder.
        keyboard.preview = settings.on(Pref.PREVIEW) && !passwordField
        keyboard.altHints = settings.on(Pref.ALT_HINTS)
        keyboard.spaceHold = settings.int(Pref.SPACE_HOLD)
        keyboard.gestures = settings.on(Pref.GESTURES)
        keyboard.spaceSwipesLanguage = settings.on(Pref.LANGUAGE_SWIPE)
        keyboard.popupStays = settings.on(Pref.SYMBOLS_STAY)
    }

    // ---- input lifecycle ----

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        composer.clear()
        // A physical keyboard types without the input view, so what its keys need is decided here.
        korean = preferKorean && !isLatinField(attribute)
        passwordField = isPasswordField(attribute)
        shortcut = null
    }

    // ---- physical keyboard ----

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (usePhysicalKey(keyCode, event)) {
            usedKeys.add(keyCode)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent) =
        if (usedKeys.remove(keyCode)) true else super.onKeyUp(keyCode, event)

    /** Types Hangul from a physical keyboard, in the two-set layout. Returns false for keys to pass on. */
    private fun usePhysicalKey(keyCode: Int, event: KeyEvent): Boolean {
        val connection = currentInputConnection ?: return false
        if (searchQuery != null || KeyEvent.isModifierKey(keyCode)) return false
        val switch = keyCode == KeyEvent.KEYCODE_LANGUAGE_SWITCH || keyCode == KeyEvent.KEYCODE_KANA ||
            (keyCode == KeyEvent.KEYCODE_SPACE && event.isShiftPressed)
        if (switch) {
            if (event.repeatCount == 0) {
                switchLanguage()
                if (::keyboard.isInitialized && screen == SCREEN_KEYS) updateKeys()
            }
            return true
        }
        if (!korean) return false
        if (composer.rules != null) {
            finishComposing()
            composer.rules = null
        }
        val plain = !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed
        val jamo = if (plain && keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) {
            Dubeolsik.jamo('a' + (keyCode - KeyEvent.KEYCODE_A), event.isShiftPressed)
        } else {
            null
        }
        if (jamo != null) {
            compose(jamo)
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_DEL && composer.backspace()) {
            val rest = composer.composing
            if (rest.isEmpty()) connection.commitText("", 1) else connection.setComposingText(rest, 1)
            return true
        }
        finishComposing()
        return false
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        composer.clear()
        val private = info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        // Never read or suggest in a password field.
        mayRead = !private && !isPasswordField(info)
        mayRecordUse = mayRead
        passwordField = isPasswordField(info)
        selectionStart = info.initialSelStart
        locked = (getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked
        personalButtons.forEach { it.visibility = if (locked) View.INVISIBLE else View.VISIBLE }
        searchQuery = null
        toolbarPinned = false
        field = fieldKind(info)
        keyboard.enterIcon = enterIcon(info)
        applySettingsToKeys()
        loadSettings()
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
        selectionStart = newSelStart
        // The cursor left the syllable being built (a tap elsewhere, or the app cleared the field).
        if (searchQuery == null && composer.composing.isNotEmpty() && (newSelStart != newSelEnd || newSelEnd != candidatesEnd)) {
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

    private fun fieldKind(info: EditorInfo): FieldKind {
        if (info.inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return FieldKind.GENERAL
        return when (info.inputType and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> FieldKind.EMAIL
            InputType.TYPE_TEXT_VARIATION_URI -> FieldKind.URL
            else -> FieldKind.GENERAL
        }
    }

    /** The enter key shows what it will do in this field. */
    private fun enterIcon(info: EditorInfo): Int {
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return R.drawable.ic_key_enter
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> R.drawable.ic_key_search
            EditorInfo.IME_ACTION_SEND -> R.drawable.ic_key_send
            EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_NEXT -> R.drawable.ic_key_next
            EditorInfo.IME_ACTION_DONE -> R.drawable.ic_key_done
            else -> R.drawable.ic_key_enter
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
        val spaceAt = lastSpaceAt
        lastSpaceAt = 0L
        val rules = keypadRules()
        if (rules !== composer.rules) {
            finishComposing()
            composer.rules = rules
        }
        val now = SystemClock.uptimeMillis()
        if (now - lastKeyAt > SAME_KEY_MS) composer.pause()
        lastKeyAt = now
        when (key.kind) {
            KeyKind.TEXT -> if (text == KeyLayouts.EDIT_SYMBOLS && key.label == ".") {
                openSettings("symbols")
            } else {
                toolbarPinned = false
                speak(text)
                val jamo = if (rules != null) KeyLayouts.keypadKey(text) else text.singleOrNull()?.takeIf { HangulComposer.isJamo(it) }
                when {
                    jamo != null -> compose { composer.input(jamo) }
                    text == key.label && KeyLayouts.swaps(text) -> compose { composer.tap(text) }
                    else -> commitPlain(text)
                }
                // While shift is held it stays on for every key.
                if (shift == SHIFT_ONCE && !keyboard.shiftHeld) shift = SHIFT_OFF
                applyAutoCapital()
            }
            KeyKind.SPACE -> if (composer.spaceBreaks) {
                finishComposing()
            } else {
                // The text before the cursor is only looked at here, never kept.
                val period = settings.on(Pref.DOUBLE_SPACE_PERIOD) && mayRead && searchQuery == null && now - spaceAt < DOUBLE_SPACE_MS &&
                    TypingRules.doubleSpaceMakesPeriod(connection.getTextBeforeCursor(2, 0) ?: "")
                if (period) {
                    connection.beginBatchEdit()
                    finishComposing()
                    connection.deleteSurroundingText(1, 0)
                    connection.commitText(". ", 1)
                    connection.endBatchEdit()
                } else {
                    commitPlain(" ")
                    lastSpaceAt = now
                }
                applyAutoCapital()
            }
            KeyKind.ENTER -> if (searchQuery != null) {
                stopSearch()
                showEmoji()
            } else {
                finishComposing()
                // Runs the field's action (send, search, next) or inserts a line break.
                sendKeyChar('\n')
                applyAutoCapital()
            }
            KeyKind.BACKSPACE -> {
                val query = searchQuery
                if (query != null) {
                    if (!composer.backspace() && query.isNotEmpty()) query.deleteCharAt(query.length - 1)
                    showSearch()
                } else if (keyboard.shiftHeld) {
                    // Shift + backspace deletes the character after the cursor.
                    finishComposing()
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_FORWARD_DEL)
                } else if (composer.backspace()) {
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
            KeyKind.LANGUAGE -> switchLanguage()
            KeyKind.GAP -> {}
        }
        updateKeys()
    }

    /** How the keys on screen make Hangul, or null for the two-set keys and for other languages. */
    private fun keypadRules() = if (korean && mode == MODE_LETTERS) KeyLayouts.rules(settings[Pref.KOREAN_LAYOUT]) else null

    /** Puts the phrase of the shortcut in place of its word. */
    private fun useShortcut() {
        val (word, phrase) = shortcut ?: return
        val connection = currentInputConnection ?: return
        connection.beginBatchEdit()
        finishComposing()
        connection.deleteSurroundingText(word.length, 0)
        connection.commitText(phrase, 1)
        connection.endBatchEdit()
        shortcut = null
        updateToolbar()
    }

    private fun switchLanguage() {
        finishComposing()
        korean = !korean
        preferKorean = korean
        shift = SHIFT_OFF
        applyAutoCapital()
    }

    /** Moves the cursor one step with an arrow key, extending the selection when [select] is set. */
    internal fun moveCursor(dx: Int, dy: Int, select: Boolean) {
        val connection = currentInputConnection ?: return
        if (searchQuery != null) return
        finishComposing()
        val back = dx < 0 || dy < 0
        // At either end of the text the field would not use the key, and focus would jump to another field.
        if (mayRead) {
            val next = if (back) connection.getTextBeforeCursor(1, 0) else connection.getTextAfterCursor(1, 0)
            if (next != null && next.isEmpty()) return
        } else if (back && selectionStart == 0) {
            return
        }
        val code = when {
            dx < 0 -> KeyEvent.KEYCODE_DPAD_LEFT
            dx > 0 -> KeyEvent.KEYCODE_DPAD_RIGHT
            dy < 0 -> KeyEvent.KEYCODE_DPAD_UP
            else -> KeyEvent.KEYCODE_DPAD_DOWN
        }
        sendKey(code, if (select) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0)
    }

    /** Sends a key press with modifiers, flagged like the ones [sendDownUpKeyEvents] sends. */
    private fun sendKey(code: Int, meta: Int) {
        val connection = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        val flags = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            connection.sendKeyEvent(KeyEvent(now, now, action, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags))
        }
    }

    // What is typed goes to the app's field, or to the emoji search words while searching.

    private fun compose(jamo: Char) = compose { composer.input(jamo) }

    /** [input] gives a key to the composer and returns the text that is finished. */
    private fun compose(input: () -> String) {
        searchQuery?.let {
            it.append(input())
            showSearch()
            return
        }
        val connection = currentInputConnection ?: return
        connection.beginBatchEdit()
        val done = input()
        if (done.isNotEmpty()) connection.commitText(done, 1)
        connection.setComposingText(composer.composing, 1)
        connection.endBatchEdit()
    }

    private fun commitPlain(text: String) {
        searchQuery?.let {
            it.append(composer.composing).append(text)
            composer.clear()
            showSearch()
            return
        }
        val connection = currentInputConnection ?: return
        connection.beginBatchEdit()
        finishComposing()
        connection.commitText(text, 1)
        connection.endBatchEdit()
    }

    private fun finishComposing() {
        searchQuery?.let {
            it.append(composer.composing)
            composer.clear()
            return
        }
        composer.clear()
        currentInputConnection?.finishComposingText()
    }

    /** Types into the app's field even while searching: what a panel or a search result inserts. */
    internal fun commitToField(text: String) {
        if (searchQuery != null) currentInputConnection?.commitText(text, 1) else commitPlain(text)
    }

    /** Changes one option from the keyboard itself and stores it. */
    internal fun changeSetting(pref: Pref, value: String) {
        settings = settings.with(pref, value)
        worker.execute {
            // A write can fail while the app is writing. The option then lasts until the keyboard is closed.
            runCatching { db.putSetting(pref.key, value) }.onFailure { Log.w(TAG, "could not store a setting", it) }
        }
    }

    // ---- emoji search ----

    internal fun startEmojiSearch() {
        finishComposing()
        searchQuery = StringBuilder()
        showKeys()
        showSearch()
    }

    private fun stopSearch() {
        if (searchQuery == null) return
        composer.clear()
        searchQuery = null
        updateToolbar()
    }

    private fun showSearch() {
        val typed = searchQuery.toString() + composer.composing
        searchText.text = typed.ifEmpty { "이모지 검색" }
        searchText.alpha = if (typed.isEmpty()) 0.5f else 1f
        searchAdapter.submit(EmojiData.search(typed).map { emojiPanel.toned(it) })
    }

    /** Turns shift on at the start of an English sentence when the field asks for it. */
    private fun applyAutoCapital() {
        if (korean || mode != MODE_LETTERS || shift == SHIFT_LOCK || keyboard.shiftHeld || searchQuery != null) return
        if (!settings.on(Pref.AUTO_CAPITAL)) return
        val info = currentInputEditorInfo ?: return
        val caps = currentInputConnection?.getCursorCapsMode(info.inputType) ?: 0
        shift = if (caps != 0) SHIFT_ONCE else SHIFT_OFF
    }

    private fun updateKeys() {
        val shifted = shift != SHIFT_OFF
        // Most key presses leave the keys as they are; replacing them would cut a held backspace short.
        val numberRow = settings.on(if (korean) Pref.NUMBER_ROW_KO else Pref.NUMBER_ROW_EN)
        val space = when (field) {
            FieldKind.GENERAL -> SpaceRow(field, settings.on(Pref.SPACE_COMMA), settings.on(Pref.SPACE_PERIOD), periodSymbols)
            FieldKind.EMAIL -> SpaceRow(field, settings.on(Pref.EMAIL_PERIOD), settings.on(Pref.EMAIL_COM), periodSymbols)
            FieldKind.URL -> SpaceRow(field, settings.on(Pref.URL_PERIOD), settings.on(Pref.URL_WWW_COM), periodSymbols)
        }
        val koreanKeys = settings[Pref.KOREAN_LAYOUT]
        val englishKeys = settings[Pref.ENGLISH_LAYOUT]
        val layout = listOf(mode, symbolPage, korean, shifted, numberRow, space, koreanKeys, englishKeys)
        keyboard.swipeVowels = korean && mode == MODE_LETTERS && KeyLayouts.swipesVowels(koreanKeys)
        if (layout == shownLayout) return
        shownLayout = layout
        keyboard.rows = when (mode) {
            MODE_NUMBERS -> KeyLayouts.numberPad()
            MODE_SYMBOLS -> KeyLayouts.symbols(symbolPage, if (korean) "가" else "abc", space)
            else -> if (korean) KeyLayouts.korean(shifted, numberRow, space, koreanKeys) else KeyLayouts.english(shifted, numberRow, space, englishKeys)
        }
        keyboard.shiftOn = shifted
        updateBodyHeight()
    }

    /** The keys are as tall as their rows need; the panels keep one height. */
    private fun updateBodyHeight() {
        val height = dp(if (screen == SCREEN_KEYS) keyboard.rows.size * rowDp else panelDp)
        if (body.layoutParams.height == height) return
        body.layoutParams.height = height
        body.requestLayout()
    }

    // ---- keys / meme panel ----

    private fun showScreen(next: Int) {
        if (next != SCREEN_KEYS) {
            finishComposing()
            stopSearch()
        }
        screen = next
        fun View.showIf(visible: Boolean) {
            visibility = if (visible) View.VISIBLE else View.GONE
        }
        keyboard.showIf(next == SCREEN_KEYS)
        panel.showIf(next == SCREEN_MEMES)
        emojiView.showIf(next == SCREEN_EMOJI)
        clipView.showIf(next == SCREEN_CLIPS)
        editView.showIf(next == SCREEN_EDIT)
        moreView.showIf(next == SCREEN_MORE)
        back.showIf(next != SCREEN_KEYS)
        tabBar.showIf(next == SCREEN_MEMES)
        title.showIf(next != SCREEN_KEYS && next != SCREEN_MEMES)
        title.text = when (next) {
            SCREEN_EMOJI -> "이모지"
            SCREEN_CLIPS -> "클립보드"
            SCREEN_EDIT -> "텍스트 편집"
            else -> ""
        }
        updateBodyHeight()
        updateToolbar()
    }

    /** On the keys screen the toolbar gives way to the meme strip while there is something to suggest. */
    private fun updateToolbar() {
        val searching = screen == SCREEN_KEYS && searchQuery != null
        val chip = shortcut.takeIf { !locked }
        val memes = matched.isNotEmpty() && !locked && settings.on(Pref.MEME_SUGGEST)
        val suggesting = screen == SCREEN_KEYS && !searching && !toolbarPinned && (memes || chip != null)
        shortcutChip.text = chip?.second
        shortcutChip.visibility = if (chip != null) View.VISIBLE else View.GONE
        strip.visibility = if (memes) View.VISIBLE else View.INVISIBLE
        searchRow.visibility = if (searching) View.VISIBLE else View.GONE
        tools.visibility = if (screen == SCREEN_KEYS && !searching && !suggesting) View.VISIBLE else View.GONE
        stripBox.visibility = if (suggesting) View.VISIBLE else View.GONE
    }

    private fun showKeys() {
        showScreen(SCREEN_KEYS)
        updateKeys()
    }

    private fun showPanel() {
        if (locked) return
        showScreen(SCREEN_MEMES)
        selectTab(TAB_SUGGEST)
    }

    private fun showEmoji() {
        showScreen(SCREEN_EMOJI)
        emojiPanel.open()
    }

    private fun showClips() {
        if (locked) return
        showScreen(SCREEN_CLIPS)
        clipPanel.open()
    }

    /** Puts an image file into the field, or on the clipboard when the app does not take images. */
    internal fun sendFile(file: File, mime: String) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val accepted = currentInputEditorInfo?.let { EditorInfoCompat.getContentMimeTypes(it) } ?: emptyArray()
        if (!(accepted.any { ClipDescription.compareMimeTypes(mime, it) } && commit(uri, mime))) copyToClipboard(uri, mime)
    }

    private fun openSettings(screen: String? = null) {
        val intent = Intent(this, KeyboardSettingsActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(KeyboardSettingsActivity.EXTRA_SCREEN, screen)
        startActivity(intent)
    }

    /** Hands over to an installed voice keyboard, which switches back by itself when it is done. */
    private fun startVoiceInput() {
        val chosen = settings[Pref.VOICE_IME]
        if (chosen == "none") {
            toast("음성 입력기가 설정되어 있지 않습니다. 키보드 설정의 음성 입력에서 고를 수 있습니다.")
            return
        }
        val manager = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val voices = manager.enabledInputMethodList.filter { method ->
            method.packageName != packageName &&
                (0 until method.subtypeCount).any { method.getSubtypeAt(it).mode == "voice" }
        }
        val voice = voices.firstOrNull { it.id == chosen } ?: voices.firstOrNull()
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
        // The app's field is not read while emoji are searched.
        if (searchQuery != null) return
        val read = mayRead && !locked
        val suggest = read && settings.on(Pref.MEME_SUGGEST)
        val before = if (read && (suggest || shortcuts.isNotEmpty())) {
            currentInputConnection?.getTextBeforeCursor(READ_CHARS, 0)?.toString().orEmpty()
        } else {
            ""
        }
        val word = TypingRules.lastWord(before)
        shortcut = shortcuts[word]?.let { word to it }
        val typed = if (suggest) before else ""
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
        clipPanel.wipeFiles()
        speech?.shutdown()
        worker.shutdownNow()
        thumbLoader.shutdownNow()
        runCatching { db.close() }
        super.onDestroy()
    }

    // ---- grid ----

    private inner class MemeAdapter(private val cellDp: () -> Int) : RecyclerView.Adapter<MemeHolder>() {
        private var items: List<ImageRow> = emptyList()

        fun submit(next: List<ImageRow>) {
            items = next
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MemeHolder {
            val view = ImageView(parent.context).apply {
                layoutParams = ViewGroup.MarginLayoutParams(dp(cellDp() - 4), dp(cellDp() - 4)).apply {
                    setMargins(dp(2), dp(2), dp(2), dp(2))
                }
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(keyColor)
            }
            return MemeHolder(view)
        }

        override fun onBindViewHolder(holder: MemeHolder, position: Int) {
            val image = items[position]
            holder.bind(image)
        }
    }

    /** The emoji found by the search, in a row. */
    private inner class SearchAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var items: List<String> = emptyList()

        fun submit(next: List<String>) {
            items = next
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view = TextView(parent.context).apply {
                layoutParams = ViewGroup.LayoutParams(dp(44), ViewGroup.LayoutParams.MATCH_PARENT)
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                setTextColor(fgColor)
            }
            return object : RecyclerView.ViewHolder(view) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val emoji = items[position]
            (holder.itemView as TextView).text = emoji
            holder.itemView.setOnClickListener { emojiPanel.use(emoji) }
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
        private const val CELL_DP = 104
        private const val MIN_CELL_DP = 88
        /** Height of the line of text above the meme grid. */
        private const val STATUS_DP = 24
        private const val LANDSCAPE_ROW_DP = 38
        const val MIN_HEIGHT = 80
        const val MAX_HEIGHT = 120
        const val MAX_SIDE_DP = 60
        /** On a wider screen the keyboard keeps this width and sits in the middle. */
        private const val MAX_WIDTH_DP = 640
        /** The part of the width the one-handed keyboard leaves empty. */
        private const val ONE_HAND_EMPTY = 0.22f
        private val VIEW_PREFS = listOf(
            Pref.THEME, Pref.HIGH_CONTRAST, Pref.HEIGHT, Pref.SIDE_LEFT, Pref.SIDE_RIGHT, Pref.BOTTOM, Pref.FONT_SIZE,
            Pref.BOTTOM_BUTTONS,
            Pref.MODE_PORTRAIT, Pref.ONE_HAND_SIDE,
        )
        private const val STRIP_DP = 44
        private const val ROW_DP = 50
        private const val DOUBLE_SPACE_MS = 700L
        /** Pressing a key again within this time changes its letter; later it starts a new one. */
        private const val SAME_KEY_MS = 1000L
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
        private const val SCREEN_EDIT = 4
        private const val SCREEN_MORE = 5
        /** Buttons on the toolbar, counting the meme button; the rest are behind "more". */
        private const val TOOLBAR_SHOWN = 5
        private const val MORE_COLUMNS = 4
        private const val TAB_SUGGEST = 0
        private const val TAB_RECENT = 1
        private const val TAB_FAVORITE = 2
    }
}
