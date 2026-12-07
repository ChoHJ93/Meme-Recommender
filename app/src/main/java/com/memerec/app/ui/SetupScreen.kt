package com.memerec.app.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.memerec.app.App
import com.memerec.app.data.SourceRow
import com.memerec.app.data.Suggestions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun keyboardIsDefault(context: Context): Boolean =
    Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        ?.startsWith(context.packageName + "/") == true

private fun keyboardEnabled(context: Context): Boolean {
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    return imm.enabledInputMethodList.any { it.packageName == context.packageName }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(app: App, onDone: () -> Unit) {
    val context = LocalContext.current
    val version by app.dataVersion.collectAsStateWithLifecycle()
    var enabled by remember { mutableStateOf(keyboardEnabled(context)) }
    var isDefault by remember { mutableStateOf(keyboardIsDefault(context)) }
    var sources by remember { mutableStateOf<List<SourceRow>>(emptyList()) }
    var access by remember { mutableStateOf<Map<Long, Boolean>>(emptyMap()) }
    var tryText by remember { mutableStateOf("") }
    var tryResult by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(version) {
        enabled = keyboardEnabled(context)
        isDefault = keyboardIsDefault(context)
        val (rows, ok) = withContext(Dispatchers.IO) {
            val rows = app.db.sources()
            rows to rows.associate { it.id to app.importer.hasAccess(it) }
        }
        sources = rows
        access = ok
    }
    LaunchedEffect(tryText, version) {
        tryResult = withContext(Dispatchers.IO) {
            val s = Suggestions(context, app.db).forText(tryText)
            when {
                tryText.isBlank() -> ""
                s.images.isEmpty() -> "맞는 태그가 없습니다. 키보드의 '짤' 화면에서는 최근에 쓴 짤이 대신 보입니다."
                else -> "'${s.matchedTags.joinToString(", ")}' 태그로 짤 ${s.images.size}장을 추천합니다."
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("설정과 사용법") },
                navigationIcon = { TextButton(onClick = onDone) { Text("목록") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("1. 짤 키보드 켜기", style = MaterialTheme.typography.titleMedium)
            Text(
                if (enabled) "짤추천 키보드가 켜져 있습니다."
                else "설정에서 '짤추천 키보드'를 켜 주세요. 켠 뒤 이 화면으로 돌아오면 됩니다."
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }) { Text("키보드 설정 열기") }
                OutlinedButton(onClick = {
                    enabled = keyboardEnabled(context)
                    isDefault = keyboardIsDefault(context)
                }) { Text("다시 확인") }
            }

            HorizontalDivider()
            Text("2. 기본 키보드로 고르기", style = MaterialTheme.typography.titleMedium)
            Text(
                if (isDefault) "짤추천 키보드가 기본 키보드입니다."
                else "켜기만 해서는 쓰이지 않습니다. 아래 버튼으로 선택 창을 열고 '짤추천 키보드'의 '한국어'를 고르세요. " +
                    "고른 뒤 '다시 확인'을 누르면 여기에 반영됩니다."
            )
            OutlinedButton(enabled = enabled, onClick = {
                (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            }) { Text("키보드 선택 창 열기") }

            HorizontalDivider()
            Text("3. 쓰는 방법", style = MaterialTheme.typography.titleMedium)
            Text(
                "짤추천 키보드를 기본 키보드로 고르고 평소처럼 글을 입력하면, 방금 쓴 글에 맞는 짤이 " +
                    "키 위쪽 줄에 나옵니다. 짤을 누르면 바로 보냅니다. " +
                    "키 위쪽 줄의 그림 아이콘을 누르면 추천·최근·즐겨찾기 짤을 크게 볼 수 있습니다."
            )

            HorizontalDivider()
            Text("4. 여기서 먼저 해 보기", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = tryText,
                onValueChange = { tryText = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("예: 아 퇴근하고 싶다") },
            )
            if (tryResult.isNotEmpty()) Text(tryResult, style = MaterialTheme.typography.bodySmall)

            HorizontalDivider()
            Text("등록한 폴더", style = MaterialTheme.typography.titleMedium)
            if (sources.isEmpty()) {
                Text("등록한 폴더가 없습니다. 목록 화면의 '폴더 추가'로 등록합니다.", style = MaterialTheme.typography.bodySmall)
            }
            sources.forEach { source ->
                val ok = access[source.id] != false
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(source.name)
                        if (!ok) Text(
                            "접근 권한이 사라졌습니다. 폴더를 지우고 다시 추가해 주세요.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    TextButton(enabled = ok && status == null, onClick = {
                        scope.launch {
                            status = "'${source.name}' 폴더를 다시 읽는 중…"
                            val result = withContext(Dispatchers.IO) { app.importer.scanFolder(source) }
                            status = "새로 추가 ${result.added}장"
                            app.notifyChanged()
                            app.startTagging()
                            kotlinx.coroutines.delay(2500)
                            status = null
                        }
                    }) { Text("새로고침") }
                    TextButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { app.importer.removeFolder(source) }
                            app.notifyChanged()
                        }
                    }) { Text("지우기") }
                }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Text(
                "Download 폴더 자체는 Android 정책상 고를 수 없습니다. 그 안에 폴더를 만들어 짤을 옮긴 뒤 그 폴더를 골라 주세요.",
                style = MaterialTheme.typography.bodySmall,
            )

            HorizontalDivider()
            Text("개인정보", style = MaterialTheme.typography.titleMedium)
            Text(
                "키보드는 추천을 위해 커서 앞 약 50자를 기기 안에서만 읽습니다. 읽은 글은 저장하거나 전송하지 않습니다. " +
                    "비밀번호 칸에서는 읽지 않습니다. 이 앱은 인터넷 권한이 없어 글과 이미지를 기기 밖으로 보낼 수 없습니다. " +
                    "자동 태깅도 기기 안에서만 이루어집니다."
            )
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("짤 목록으로") }
        }
    }
}
