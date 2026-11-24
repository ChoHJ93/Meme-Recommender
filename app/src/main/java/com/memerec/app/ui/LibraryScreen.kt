package com.memerec.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.memerec.app.App
import com.memerec.app.data.ImageRow
import com.memerec.app.data.ImageState
import com.memerec.app.data.ImportResult
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(app: App, onOpen: (Long) -> Unit, onSetup: () -> Unit, onQuickTag: () -> Unit, onSimilar: () -> Unit) {
    val version by app.dataVersion.collectAsStateWithLifecycle()
    val progress by app.tagging.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var untaggedOnly by rememberSaveable { mutableStateOf(false) }
    var images by remember { mutableStateOf<List<ImageRow>>(emptyList()) }
    var busy by remember { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(version, query, untaggedOnly) {
        images = withContext(Dispatchers.IO) { app.db.images(query, untaggedOnly) }
    }

    fun report(result: ImportResult) {
        app.notifyChanged()
        app.startTagging()
        scope.launch {
            snackbar.showSnackbar(
                "추가 ${result.added}장" +
                    (if (result.duplicates > 0) ", 중복 ${result.duplicates}장" else "") +
                    (if (result.failed > 0) ", 실패 ${result.failed}장" else "")
            )
        }
    }

    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(200)) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            busy = "사진을 가져오는 중…"
            val result = withContext(Dispatchers.IO) { app.importer.importPicked(uris) }
            busy = null
            report(result)
        }
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) scope.launch {
            busy = "폴더를 읽는 중…"
            val result = withContext(Dispatchers.IO) {
                val id = app.importer.addFolder(uri)
                val source = app.db.sources().first { it.id == id }
                app.importer.scanFolder(source)
            }
            busy = null
            report(result)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("짤추천") },
                actions = { TextButton(onClick = onSetup) { Text("설정") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    enabled = busy == null,
                ) { Text("사진 추가") }
                OutlinedButton(onClick = { pickFolder.launch(null) }, enabled = busy == null) { Text("폴더 추가") }
                OutlinedButton(onClick = onQuickTag) { Text("빠른 태깅") }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                singleLine = true,
                placeholder = { Text("태그, 짤 속 글자, 파일 이름으로 검색") },
            )
            Row(
                Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = untaggedOnly, onClick = { untaggedOnly = !untaggedOnly }, label = { Text("태그 없는 짤") })
                FilterChip(selected = false, onClick = onSimilar, label = { Text("비슷한 짤 찾기") })
                Text("${images.size}장", style = MaterialTheme.typography.bodySmall)
            }
            busy?.let {
                Text(it, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 12.dp))
            }
            if (progress.running && progress.total > 0) {
                Text(
                    "자동 태깅 중 ${progress.done}/${progress.total}",
                    Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
                LinearProgressIndicator(
                    progress = { progress.done.toFloat() / progress.total },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                )
            }
            if (images.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (query.isNotBlank() || untaggedOnly) "조건에 맞는 짤이 없습니다."
                        else "아직 등록한 짤이 없습니다.\n위의 '사진 추가' 또는 '폴더 추가'로 시작하세요.\n고른 사진과 폴더만 읽습니다.",
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(108.dp),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(images, key = { it.id }) { image -> Thumb(image) { onOpen(image.id) } }
                }
            }
        }
    }
}

@Composable
private fun Thumb(image: ImageRow, onClick: () -> Unit) {
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = image.thumb?.let { File(it) },
            contentDescription = image.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (image.state == ImageState.MISSING) {
            Text(
                "원본 없음",
                Modifier.align(Alignment.BottomStart).background(MaterialTheme.colorScheme.errorContainer).padding(4.dp),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}
