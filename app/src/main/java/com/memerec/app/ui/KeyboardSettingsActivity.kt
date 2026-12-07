package com.memerec.app.ui

import android.content.Context
import android.os.Bundle
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Slider
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import com.memerec.app.data.Db
import com.memerec.app.ime.Key
import com.memerec.app.ime.KeyKind
import com.memerec.app.ime.KeyLayouts
import com.memerec.app.ime.KeyRows
import com.memerec.app.ime.KeyboardColors
import com.memerec.app.ime.KeyboardView
import com.memerec.app.ime.MemeKeyboardService
import com.memerec.app.ime.SpaceRow
import kotlin.math.roundToInt
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.memerec.app.App
import com.memerec.app.data.KeyboardSettings
import com.memerec.app.data.Pref
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The keyboard's settings. Its groups and names follow the Samsung Keyboard settings screen.
 * The keyboard reads the stored values each time it appears.
 */
class KeyboardSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as App
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                KeyboardSettingsScreen(app, intent.getStringExtra(EXTRA_SCREEN) ?: "home", onClose = ::finish)
            }
        }
    }

    companion object {
        /** Names the screen to open first; without it the first screen of the settings opens. */
        const val EXTRA_SCREEN = "screen"
    }
}

/** Reads and changes the options of the screen being shown. */
private class Options(val values: KeyboardSettings, val set: (Pref, String) -> Unit)

@Composable
private fun KeyboardSettingsScreen(app: App, start: String, onClose: () -> Unit) {
    // Screen is "home", "language", "input", "shortcuts", "voice", "reset", "about", "toolbar", "contrast", "theme", "mode", "size", "font", "symbols", "layout", "numbers", "space" or "gesture".
    var screen by rememberSaveable { mutableStateOf(start) }
    var stored by remember { mutableStateOf<Map<String, String>?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { stored = withContext(Dispatchers.IO) { app.db.settings() } }
    val loaded = stored ?: return
    val options = Options(KeyboardSettings(loaded)) { pref, value ->
        stored = loaded + (pref.key to value)
        scope.launch(Dispatchers.IO) { app.db.putSetting(pref.key, value) }
    }
    val parent = when (screen) {
        "numbers", "space" -> "layout"
        // Opened straight from the keyboard: back returns to it.
        start -> ""
        else -> "home"
    }
    BackHandler(enabled = screen != "home" && parent.isNotEmpty()) { screen = parent }
    val back = { if (screen == "home" || parent.isEmpty()) onClose() else screen = parent }

    when (screen) {
        "language" -> Page("언어 및 키보드 형식", back) {
            ChoiceRow(options, Pref.KOREAN_LAYOUT, "한국어", KOREAN_CHOICES)
            ChoiceRow(options, Pref.ENGLISH_LAYOUT, "English", ENGLISH_CHOICES)
            ChoiceRow(options, Pref.LANGUAGE_SWIPE, "언어 변경 방법", LANGUAGE_CHOICES)
        }
        "input" -> Page("기타 입력 옵션", back) {
            SwitchRow(options, Pref.AUTO_CAPITAL, "자동 대문자 전환", "영어 문장의 첫 글자를 대문자로 입력합니다.")
            SwitchRow(options, Pref.DOUBLE_SPACE_PERIOD, "스페이스 키를 두 번 눌러 마침표 입력")
        }
        "toolbar" -> Page("키보드 툴바", back) {
            Text(
                "짤 버튼은 항상 맨 앞에 있습니다. 앞의 네 개가 툴바에 보이고 나머지는 ⋯ 안에 있습니다.",
                Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
            val order = toolbarOrder(options.values)
            order.forEachIndexed { index, id ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(TOOL_NAMES.getValue(id), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    fun move(to: Int) {
                        val next = order.toMutableList().apply { add(to, removeAt(index)) }
                        options.set(Pref.TOOLBAR_ORDER, next.joinToString(","))
                    }
                    TextButton(onClick = { move(index - 1) }, enabled = index > 0) { Text("위로") }
                    TextButton(onClick = { move(index + 1) }, enabled = index < order.lastIndex) { Text("아래로") }
                }
            }
        }
        "contrast" -> Page("고대비 키보드", back) {
            ChoiceRow(options, Pref.HIGH_CONTRAST, "고대비 키보드", CONTRAST_CHOICES)
            KeyboardPreview(options.values, Modifier.padding(top = 24.dp))
        }
        "theme" -> Page("테마", back) {
            if (options.values.int(Pref.HIGH_CONTRAST) != 0) {
                Text("고대비 키보드를 쓰는 동안에는 테마가 적용되지 않습니다.", Modifier.padding(20.dp))
            }
            ChoiceRow(options, Pref.THEME, "테마", THEME_CHOICES)
            KeyboardPreview(options.values, Modifier.padding(top = 24.dp))
        }
        "mode" -> Page("모드", back) {
            Group("세로 화면")
            ChoiceRow(options, Pref.MODE_PORTRAIT, "키보드", MODE_CHOICES)
            ChoiceRow(options, Pref.ONE_HAND_SIDE, "한 손 키보드 위치", SIDE_CHOICES)
            Group("가로 화면")
            RowText("일반 키보드", null, Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
        }
        "size" -> SizePage(options, back)
        "font" -> Page("글자 크기", back) {
            val step = options.values.int(Pref.FONT_SIZE).coerceIn(0, 6)
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { options.set(Pref.FONT_SIZE, "${step - 1}") }, enabled = step > 0) { Text("−") }
                Slider(
                    value = step.toFloat(),
                    onValueChange = { options.set(Pref.FONT_SIZE, "${it.roundToInt()}") },
                    valueRange = 0f..6f,
                    steps = 5,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { options.set(Pref.FONT_SIZE, "${step + 1}") }, enabled = step < 6) { Text("+") }
            }
            KeyboardPreview(options.values)
        }
        "symbols" -> SymbolsPage(app, options.values, back)
        "shortcuts" -> ShortcutsPage(app, back)
        "voice" -> Page("음성 입력", back) {
            val context = LocalContext.current
            val voices = remember {
                val manager = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                manager.enabledInputMethodList
                    .filter { m -> m.packageName != context.packageName && (0 until m.subtypeCount).any { m.getSubtypeAt(it).mode == "voice" } }
                    .map { it.id to it.loadLabel(context.packageManager).toString() }
            }
            ChoiceRow(options, Pref.VOICE_IME, "음성 입력기", listOf("" to "자동으로 고르기") + voices + listOf("none" to "설정 안 함"))
            if (voices.isEmpty()) {
                Text("켜져 있는 음성 입력기가 없습니다. 시스템 설정의 키보드 목록에서 음성 입력을 켜 주세요.", Modifier.padding(20.dp))
            }
        }
        "reset" -> Page("설정 초기화", back) {
            ConfirmRow("키보드 설정 초기화", "모든 옵션을 처음 값으로 되돌립니다. 최근 사용 이모지, 고정한 클립보드 항목, 단축어, 기호 즐겨찾기는 남습니다.") {
                stored = emptyMap()
                scope.launch(Dispatchers.IO) { app.db.clearSettings() }
            }
            ConfirmRow("최근 사용 이모지 지우기", "최근에 쓴 이모지 목록을 지웁니다.") {
                scope.launch(Dispatchers.IO) { app.db.clearKept(Db.KEPT_EMOJI) }
            }
            ConfirmRow("고정한 클립보드 항목 지우기", "고정해 둔 글을 지웁니다. 고정하지 않은 항목은 키보드의 클립보드에서 지웁니다.") {
                scope.launch(Dispatchers.IO) { app.db.clearKept(Db.KEPT_CLIP) }
            }
            ConfirmRow("단축어 지우기", "등록한 단축어를 모두 지웁니다.") {
                scope.launch(Dispatchers.IO) { app.db.clearKept(Db.KEPT_SHORTCUT) }
            }
            ConfirmRow("기호 즐겨찾기 초기화", "마침표 키의 기호 모음을 처음 값으로 되돌립니다.") {
                scope.launch(Dispatchers.IO) { app.db.clearKept(Db.KEPT_SYMBOLS) }
            }
        }
        "about" -> Page("짤추천 키보드 정보", back) {
            val context = LocalContext.current
            val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            RowText("버전", version, Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
            Group("오픈소스 고지")
            Text(NOTICES, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
        }
        "layout" -> Page("레이아웃", back) {
            LinkRow("숫자키", numberRowSummary(options.values)) { screen = "numbers" }
            SwitchRow(options, Pref.ALT_HINTS, "보조 문자", "길게 눌러 입력할 수 있는 문자를 키에 표시합니다.")
            LinkRow("스페이스 키 스타일") { screen = "space" }
            SwitchRow(
                options, Pref.BOTTOM_BUTTONS, "하단 버튼 줄",
                "키 아래에 음성 입력과 키보드 닫기 버튼을 둡니다. 끄면 키보드가 낮아지고, 음성 입력은 툴바의 ⋯ 안에 있습니다.",
            )
        }
        "numbers" -> Page("숫자키", back) {
            SwitchRow(options, Pref.NUMBER_ROW_KO, "한국어")
            SwitchRow(options, Pref.NUMBER_ROW_EN, "English")
        }
        "space" -> Page("스페이스 키 스타일", back) {
            Group("일반")
            SwitchRow(options, Pref.SPACE_COMMA, ",")
            SwitchRow(options, Pref.SPACE_PERIOD, ".")
            Group("이메일")
            SwitchRow(options, Pref.EMAIL_PERIOD, ".")
            SwitchRow(options, Pref.EMAIL_COM, ".com")
            Group("웹 주소")
            SwitchRow(options, Pref.URL_PERIOD, ".")
            SwitchRow(options, Pref.URL_WWW_COM, "www. / .com")
        }
        "gesture" -> Page("제스처 및 피드백", back) {
            ChoiceRow(options, Pref.GESTURES, "키보드 화면에서 제스처 사용", GESTURE_CHOICES)
            ChoiceRow(options, Pref.HOLD_MS, "키보드 길게 누르기 반응 시간", HOLD_CHOICES)
            ChoiceRow(options, Pref.BACKSPACE_SPEED, "백스페이스 속도", SPEED_CHOICES)
            ChoiceRow(options, Pref.SPACE_HOLD, "스페이스 키 길게 누르기", SPACE_HOLD_CHOICES)
            Group("터치 피드백")
            SwitchRow(options, Pref.SOUND, "소리")
            SwitchRow(options, Pref.VIBRATE, "진동")
            ChoiceRow(options, Pref.VIBRATE_STRENGTH, "진동 세기", STRENGTH_CHOICES)
            SwitchRow(options, Pref.PREVIEW, "문자 미리보기")
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SwitchRow(
                options, Pref.READ_ALOUD, "키보드 입력 읽어주기",
                "누른 키를 소리로 읽습니다. 기기에 인터넷 없이 쓰는 한국어 음성이 있어야 합니다. 비밀번호 입력창에서는 읽지 않습니다.",
            )
            SwitchRow(options, Pref.SYMBOLS_STAY, "기호 즐겨찾기 열어두기", "마침표 키를 길게 눌러 연 기호 모음을 손을 떼도 열어 둡니다.")
        }
        else -> Page("짤추천 키보드 설정", back) {
            LinkRow("언어 및 키보드 형식") { screen = "language" }
            Group("스마트 입력")
            SwitchRow(options, Pref.MEME_SUGGEST, "짤 추천", "입력한 글에 맞는 짤을 키보드 위에 보여 줍니다.")
            LinkRow("단축어") { screen = "shortcuts" }
            LinkRow("기타 입력 옵션") { screen = "input" }
            Group("스타일 및 레이아웃")
            LinkRow("키보드 툴바") { screen = "toolbar" }
            LinkRow("고대비 키보드", choiceLabel(options.values, Pref.HIGH_CONTRAST, CONTRAST_CHOICES)) { screen = "contrast" }
            LinkRow("테마", choiceLabel(options.values, Pref.THEME, THEME_CHOICES)) { screen = "theme" }
            LinkRow("모드", choiceLabel(options.values, Pref.MODE_PORTRAIT, MODE_CHOICES)) { screen = "mode" }
            LinkRow("크기") { screen = "size" }
            LinkRow("레이아웃") { screen = "layout" }
            LinkRow("글자 크기") { screen = "font" }
            LinkRow("기호 즐겨찾기") { screen = "symbols" }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            LinkRow("제스처 및 피드백") { screen = "gesture" }
            LinkRow("음성 입력") { screen = "voice" }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            LinkRow("설정 초기화") { screen = "reset" }
            LinkRow("짤추천 키보드 정보") { screen = "about" }
        }
    }
}

private val KOREAN_CHOICES = listOf(
    "qwerty" to "Qwerty", "danmoeum" to "단모음", "cheonjiin" to "천지인", "cheonjiin_plus" to "천지인 플러스",
    "naratgeul" to "나랏글", "naratgeul_center" to "나랏글(중앙)", "vega" to "베가", "vega_center" to "베가(중앙)",
    "moakey_one" to "한손 모아키", "moakey_two" to "양손 모아키",
)
private val ENGLISH_CHOICES = listOf("qwerty" to "Qwerty", "qwertz" to "Qwertz", "azerty" to "Azerty", "keypad" to "3x4")

private const val NOTICES = """이 앱은 다음 오픈소스를 사용합니다.

· AndroidX (Core, Activity, Lifecycle, RecyclerView), Jetpack Compose — Apache License 2.0
· Kotlin, kotlinx.coroutines — Apache License 2.0
· Coil — Apache License 2.0
· ML Kit Text Recognition — Google APIs Terms of Service / ML Kit Terms

Apache License 2.0 전문: https://www.apache.org/licenses/LICENSE-2.0

이모지 목록과 검색 낱말은 이 앱에서 직접 적은 것이며, 이모지 그림은 기기의 글꼴이 그립니다."""

/** A row that asks before it acts. */
@Composable
private fun ConfirmRow(title: String, message: String, onConfirm: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    LinkRow(title) { open = true }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = {
                onConfirm()
                open = false
            }) { Text("확인") }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text("취소") } },
    )
}

/** Words that offer a phrase above the keys when typed. */
@Composable
private fun ShortcutsPage(app: App, onBack: () -> Unit) {
    var items by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var adding by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun reload() {
        scope.launch { items = withContext(Dispatchers.IO) { app.db.kept(Db.KEPT_SHORTCUT).sortedBy { it.first } } }
    }
    LaunchedEffect(Unit) { reload() }
    val list = items ?: return
    Page("단축어", onBack, action = "추가" to { adding = true }) {
        Text("단축어를 입력하면 키보드 위에 등록한 문구가 나타납니다. 누르면 단축어가 문구로 바뀝니다.", Modifier.padding(20.dp))
        if (list.isEmpty()) Text("등록한 단축어가 없습니다.", Modifier.padding(horizontal = 20.dp))
        list.forEach { (word, phrase) ->
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                RowText(word, phrase, Modifier.weight(1f).padding(vertical = 10.dp))
                TextButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { app.db.dropKept(Db.KEPT_SHORTCUT, word) }
                        reload()
                    }
                }) { Text("삭제") }
            }
        }
    }
    if (!adding) return
    var word by remember { mutableStateOf("") }
    var phrase by remember { mutableStateOf("") }
    // A shortcut is one word: the keyboard looks at the text after the last space.
    val valid = word.isNotBlank() && word.none { it.isWhitespace() } && phrase.isNotBlank()
    AlertDialog(
        onDismissRequest = { adding = false },
        title = { Text("단축어 추가") },
        text = {
            Column {
                OutlinedTextField(word, { word = it }, label = { Text("단축어") }, singleLine = true)
                OutlinedTextField(phrase, { phrase = it }, label = { Text("전체 문구") }, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                adding = false
                scope.launch {
                    withContext(Dispatchers.IO) { app.db.keep(Db.KEPT_SHORTCUT, word, phrase) }
                    reload()
                }
            }) { Text("추가") }
        },
        dismissButton = { TextButton(onClick = { adding = false }) { Text("취소") } },
    )
}

private val CONTRAST_CHOICES = listOf("0" to "사용 안 함", "1" to "노랑", "2" to "검정 1", "3" to "검정 2", "4" to "파랑")
private val THEME_CHOICES = listOf(
    KeyboardColors.THEME_SYSTEM to "시스템 설정에 맞춤", KeyboardColors.THEME_LIGHT to "밝게", KeyboardColors.THEME_DARK to "어둡게",
    KeyboardColors.THEME_SOLID_LIGHT to "단색 밝게", KeyboardColors.THEME_SOLID_DARK to "단색 어둡게",
)
private val MODE_CHOICES = listOf("0" to "일반 키보드", "1" to "한 손 키보드")
private val SIDE_CHOICES = listOf("right" to "오른쪽", "left" to "왼쪽")

private fun choiceLabel(values: KeyboardSettings, pref: Pref, choices: List<Pair<String, String>>) =
    choices.firstOrNull { it.first == values[pref] }?.second

/** The keys as the keyboard would draw them with [values]. It takes key presses only when [onKey] is given. */
@Composable
private fun KeyboardPreview(
    values: KeyboardSettings,
    modifier: Modifier = Modifier,
    rows: KeyRows = KeyLayouts.korean(false, values.on(Pref.NUMBER_ROW_KO), SpaceRow()),
    onKey: ((Key, String) -> Unit)? = null,
) {
    val dark = isSystemInDarkTheme()
    val colors = KeyboardColors.of(values, dark)
    // Colours and letter size are fixed when the view is made.
    key(values[Pref.THEME], values[Pref.HIGH_CONTRAST], values[Pref.FONT_SIZE], dark) {
        AndroidView(
            factory = { context ->
                KeyboardView(context, colors, values.fontScale).apply {
                    vibrate = false
                    preview = false
                }
            },
            update = { view ->
                view.rows = rows
                view.interactive = onKey != null
                view.onKey = { key, text -> onKey?.invoke(key, text) }
            },
            modifier = modifier.fillMaxWidth().height((rows.size * 50).dp).background(Color(colors.background)),
        )
    }
}

/** Changes the height of the keyboard and the space around it by dragging its edges, as on the Samsung Keyboard. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SizePage(options: Options, onBack: () -> Unit) {
    val values = options.values
    val sides = MemeKeyboardService.MAX_SIDE_DP.toFloat()
    var height by remember { mutableStateOf(values.int(Pref.HEIGHT).toFloat()) }
    var left by remember { mutableStateOf(values.int(Pref.SIDE_LEFT).toFloat()) }
    var right by remember { mutableStateOf(values.int(Pref.SIDE_RIGHT).toFloat()) }
    var bottom by remember { mutableStateOf(values.int(Pref.BOTTOM).toFloat()) }
    val density = LocalDensity.current.density
    val rows = KeyLayouts.korean(false, values.on(Pref.NUMBER_ROW_KO), SpaceRow())

    fun taller(dp: Float) {
        height = (height + dp / (rows.size * 0.5f)).coerceIn(MemeKeyboardService.MIN_HEIGHT.toFloat(), MemeKeyboardService.MAX_HEIGHT.toFloat())
    }
    fun wider(leftDp: Float, rightDp: Float) {
        left = (left - leftDp).coerceIn(0f, sides)
        right = (right - rightDp).coerceIn(0f, sides)
    }
    /** A handle that reports how far it was dragged, in dp. */
    // The handles sit at the screen edges, where a sideways drag would otherwise be the system's "back".
    fun Modifier.dragged(onDrag: (x: Float, y: Float) -> Unit) = systemGestureExclusion().pointerInput(Unit) {
        detectDragGestures { change, amount ->
            change.consume()
            onDrag(amount.x / density, amount.y / density)
        }
    }
    val handle = MaterialTheme.colorScheme.primary

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("크기") },
                navigationIcon = { TextButton(onClick = onBack) { Text("←") } },
                actions = {
                    TextButton(onClick = {
                        height = 100f
                        left = 0f
                        right = 0f
                        bottom = 0f
                    }) { Text("초기화") }
                    TextButton(onClick = {
                        options.set(Pref.HEIGHT, "${height.roundToInt()}")
                        options.set(Pref.SIDE_LEFT, "${left.roundToInt()}")
                        options.set(Pref.SIDE_RIGHT, "${right.roundToInt()}")
                        options.set(Pref.BOTTOM, "${bottom.roundToInt()}")
                        onBack()
                    }) { Text("완료") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Text(
                "키보드 가장자리의 손잡이를 끌어 크기를 바꾸고, 가운데 버튼을 끌어 위치를 옮기세요. 세로 화면에 적용됩니다.",
                Modifier.padding(20.dp),
            )
            Spacer(Modifier.weight(1f))
            Box(Modifier.fillMaxWidth().background(Color(KeyboardColors.of(values, isSystemInDarkTheme()).background))) {
                Box(Modifier.padding(start = left.dp, end = right.dp, bottom = bottom.dp)) {
                    KeyboardPreview(values, Modifier.height((rows.size * 50 * height / 100).dp), rows)
                    val bar = Modifier.background(handle, RoundedCornerShape(6.dp))
                    Box(bar.align(Alignment.TopCenter).size(72.dp, 14.dp).dragged { _, y -> taller(-y) })
                    Box(bar.align(Alignment.BottomCenter).size(72.dp, 14.dp).dragged { _, y -> bottom = (bottom - y).coerceIn(0f, sides) })
                    Box(bar.align(Alignment.CenterStart).size(14.dp, 72.dp).dragged { x, _ -> wider(-x, 0f) })
                    Box(bar.align(Alignment.CenterEnd).size(14.dp, 72.dp).dragged { x, _ -> wider(0f, x) })
                    Box(bar.align(Alignment.TopStart).size(24.dp).dragged { x, y -> taller(-y); wider(-x, 0f) })
                    Box(bar.align(Alignment.TopEnd).size(24.dp).dragged { x, y -> taller(-y); wider(0f, x) })
                    Box(
                        bar.align(Alignment.Center).size(56.dp).dragged { x, y ->
                            // Moving keeps the width: what one side gains the other gives up.
                            val shift = x.coerceIn(-left, right)
                            left += shift
                            right -= shift
                            bottom = (bottom - y).coerceIn(0f, sides)
                        },
                        contentAlignment = Alignment.Center,
                    ) { Text("✥", color = MaterialTheme.colorScheme.onPrimary) }
                }
            }
        }
    }
}

/** Changes the symbols the full stop key offers when held. */
@Composable
private fun SymbolsPage(app: App, values: KeyboardSettings, onBack: () -> Unit) {
    var symbols by remember { mutableStateOf<List<String>?>(null) }
    var selected by remember { mutableStateOf(0) }
    var page by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        symbols = withContext(Dispatchers.IO) { KeyLayouts.symbolRows(app.db.kept(Db.KEPT_SYMBOLS).firstOrNull()?.second).flatten() }
    }
    val list = symbols ?: return
    fun store(next: List<String>) {
        symbols = next
        scope.launch(Dispatchers.IO) { app.db.keep(Db.KEPT_SYMBOLS, "list", next.joinToString(" ")) }
    }
    Page("기호 즐겨찾기", onBack, action = "초기화" to { store(KeyLayouts.PERIOD_SYMBOLS.flatten()) }) {
        Text("기호 모음에서 삭제할 기호를 선택하고, 대체할 기호를 키보드에서 선택하세요.", Modifier.padding(20.dp))
        listOf(0 until 5, 5 until 11).forEach { range ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.Center) {
                range.forEach { index ->
                    val chosen = index == selected
                    Box(
                        Modifier.padding(4.dp).size(44.dp)
                            .background(
                                if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(8.dp),
                            )
                            .clickable { selected = index },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            list[index],
                            style = MaterialTheme.typography.titleLarge,
                            color = if (chosen) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        KeyboardPreview(values, Modifier.padding(top = 24.dp), KeyLayouts.symbols(page, "가", SpaceRow())) { key, text ->
            when {
                key.kind == KeyKind.SYMBOL_PAGE -> page = 1 - page
                key.kind == KeyKind.TEXT && text != KeyLayouts.EDIT_SYMBOLS && text.isNotBlank() ->
                    store(list.toMutableList().apply { set(selected, text) })
            }
        }
    }
}

private val TOOL_NAMES = mapOf(
    "emoji" to "이모지", "clipboard" to "클립보드", "edit" to "텍스트 편집", "settings" to "설정", "voice" to "음성 입력",
)

/** The stored order, with anything missing from it added at the end. */
private fun toolbarOrder(values: KeyboardSettings): List<String> {
    val stored = values[Pref.TOOLBAR_ORDER].split(",").filter { it in TOOL_NAMES }.distinct()
    return stored + TOOL_NAMES.keys.filter { it !in stored }
}

private val HOLD_CHOICES = listOf("200" to "짧게(0.2초)", "300" to "보통(0.3초)", "500" to "길게(0.5초)")
private val GESTURE_CHOICES = listOf("0" to "사용 안 함", "1" to "커서 제어")
private val SPACE_HOLD_CHOICES = listOf("0" to "커서 이동", "1" to "음성 입력", "2" to "사용 안 함")
private val LANGUAGE_CHOICES = listOf("0" to "언어 버튼", "1" to "스페이스 키 살짝 밀기")
private val SPEED_CHOICES = listOf("0" to "느리게", "1" to "보통", "2" to "빠르게")
private val STRENGTH_CHOICES = listOf("0" to "약하게", "1" to "보통", "2" to "강하게")

private fun numberRowSummary(values: KeyboardSettings): String {
    val on = listOfNotNull(
        "한국어".takeIf { values.on(Pref.NUMBER_ROW_KO) },
        "English".takeIf { values.on(Pref.NUMBER_ROW_EN) },
    )
    return if (on.isEmpty()) "사용 안 함" else on.joinToString(", ")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Page(
    title: String,
    onBack: () -> Unit,
    action: Pair<String, () -> Unit>? = null,
    content: @Composable () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = { TextButton(onClick = onBack) { Text("←") } },
                actions = { if (action != null) TextButton(onClick = action.second) { Text(action.first) } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) { content() }
    }
}

@Composable
private fun Group(title: String) {
    Text(
        title,
        Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun RowText(title: String, summary: String?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (summary != null) {
            Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SwitchRow(options: Options, pref: Pref, title: String, summary: String? = null) {
    val on = options.values.on(pref)
    Row(
        Modifier.fillMaxWidth().clickable { options.set(pref, if (on) "0" else "1") }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowText(title, summary, Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked = on, onCheckedChange = { options.set(pref, if (it) "1" else "0") })
    }
}

@Composable
private fun LinkRow(title: String, summary: String? = null, onClick: () -> Unit) {
    RowText(title, summary, Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 16.dp))
}

/** A row that opens a list to pick one of [choices], given as stored value to label. */
@Composable
private fun ChoiceRow(options: Options, pref: Pref, title: String, choices: List<Pair<String, String>>) {
    var open by remember { mutableStateOf(false) }
    val current = options.values[pref]
    LinkRow(title, choices.firstOrNull { it.first == current }?.second) { open = true }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = {
            Column {
                choices.forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            options.set(pref, value)
                            open = false
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = value == current, onClick = null, modifier = Modifier.padding(12.dp))
                        Text(label)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("취소") } },
    )
}
