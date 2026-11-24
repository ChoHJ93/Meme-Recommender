package com.memerec.app.ui

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.memerec.app.App
import com.memerec.app.data.ImageRow
import com.memerec.app.data.ImageState
import com.memerec.app.data.TagLink
import com.memerec.app.data.TagSource
import com.memerec.app.tagging.TagStatus
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun sourceLabel(source: Int) = when (source) {
    TagSource.USER -> "직접"
    TagSource.AI -> "AI"
    TagSource.DICTIONARY -> "상황"
    TagSource.OCR -> "글자"
    else -> "파일명"
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(app: App, imageId: Long, onBack: () -> Unit) {
    val version by app.dataVersion.collectAsStateWithLifecycle()
    var image by remember { mutableStateOf<ImageRow?>(null) }
    var tags by remember { mutableStateOf<List<TagLink>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var newTag by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<TagLink?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(version, imageId) {
        val (row, links) = withContext(Dispatchers.IO) { app.db.image(imageId) to app.db.tagsFor(imageId) }
        image = row
        tags = links
        loaded = true
    }

    fun change(block: () -> Unit) {
        scope.launch {
            withContext(Dispatchers.IO) { block() }
            app.notifyChanged()
        }
    }

    fun addTag() {
        val name = newTag.trim()
        if (name.isEmpty()) return
        newTag = ""
        change {
            // A tag typed by hand also becomes a one-tap choice on the quick tagging screen.
            if (app.db.addTag(imageId, name, TagSource.USER)) app.db.addQuickTag(name)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("짤 정보") },
                navigationIcon = { TextButton(onClick = onBack) { Text("뒤로") } },
            )
        },
    ) { padding ->
        val current = image
        if (current == null) {
            if (loaded) LaunchedEffect(Unit) { onBack() }
            return@Scaffold
        }
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AsyncImage(
                model = current.localPath?.let { File(it) } ?: Uri.parse(current.uri),
                contentDescription = current.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
            )
            if (current.state == ImageState.MISSING) {
                Text("원본 파일을 찾을 수 없어 추천에서 빠져 있습니다.", color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = current.favorite,
                    onClick = { change { app.db.setFavorite(imageId, !current.favorite) } },
                    label = { Text("즐겨찾기") },
                )
                Text("사용 ${current.useCount}회", style = MaterialTheme.typography.bodySmall)
            }

            Text("태그", style = MaterialTheme.typography.titleMedium)
            if (tags.isEmpty()) {
                Text(
                    when (current.tagStatus) {
                        TagStatus.PENDING -> "자동 태깅을 기다리는 중입니다."
                        else -> "태그가 없습니다. 이 짤을 보낼 때 쓰는 말을 직접 적어 주세요."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tags.forEach { tag ->
                    InputChip(
                        selected = tag.source == TagSource.USER,
                        onClick = { selected = tag },
                        label = { Text(tag.name + if (tag.autoMatch) "" else " (추천 안 함)") },
                        trailingIcon = { Text(sourceLabel(tag.source), style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newTag,
                    onValueChange = { newTag = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("예: 퇴근, 배고파, ?") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { addTag() }),
                )
                Button(onClick = { addTag() }) { Text("추가") }
            }
            Text(
                "'상황' 태그는 짤 속 글자에서 찾은 감정·상황이고, '글자' 태그는 짤 속 낱말입니다. " +
                    "'파일명' 태그는 검색에만 쓰입니다. 태그를 누르면 지우거나 추천에서 뺄 수 있습니다.",
                style = MaterialTheme.typography.bodySmall,
            )

            if (!current.ocr.isNullOrBlank()) {
                Text("짤 속 글자", style = MaterialTheme.typography.titleMedium)
                Text(current.ocr, style = MaterialTheme.typography.bodySmall)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    change { app.db.resetTagging(imageId) }
                    app.startTagging()
                }) { Text("다시 태깅") }
                OutlinedButton(onClick = { confirmDelete = true }) { Text("목록에서 삭제") }
            }
        }
    }

    selected?.let { tag ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(tag.name) },
            text = {
                Text(
                    if (tag.autoMatch) "이 태그를 이 짤에서 지우거나, 모든 짤에서 추천에 쓰지 않게 할 수 있습니다."
                    else "이 태그는 지금 추천에 쓰이지 않습니다."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    selected = null
                    change { app.db.removeTag(imageId, tag.tagId) }
                }) { Text("이 짤에서 지우기") }
            },
            dismissButton = {
                TextButton(onClick = {
                    selected = null
                    change { app.db.setAutoMatch(tag.tagId, !tag.autoMatch) }
                }) { Text(if (tag.autoMatch) "추천에 쓰지 않기" else "추천에 다시 쓰기") }
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("목록에서 삭제") },
            text = { Text("앱의 목록과 태그에서만 지웁니다. 폴더에 있는 원본 파일은 그대로 둡니다.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    val row = image
                    if (row != null) change { app.importer.deleteImage(row) }
                }) { Text("삭제") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("취소") } },
        )
    }
}
