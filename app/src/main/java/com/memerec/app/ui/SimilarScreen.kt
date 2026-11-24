package com.memerec.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.memerec.app.App
import com.memerec.app.data.ImageFiles
import com.memerec.app.data.ImageRow
import com.memerec.app.data.TagLink
import com.memerec.matching.ImageHash
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class SimilarItem(val image: ImageRow, val tagCount: Int)

/** What a long press shows: the original's pixel size (null if unreadable) and its tags. */
private class SimilarInfo(val image: ImageRow, val size: Pair<Int, Int>?, val tags: List<TagLink>)

/**
 * Shows memes that look alike in groups. Nothing is removed automatically:
 * the user picks which one to keep, and the tags of the others move onto it.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SimilarScreen(app: App, onBack: () -> Unit) {
    val version by app.dataVersion.collectAsStateWithLifecycle()
    var groups by remember { mutableStateOf<List<List<SimilarItem>>?>(null) }
    var picked by remember { mutableStateOf<Pair<SimilarItem, List<SimilarItem>>?>(null) }
    var info by remember { mutableStateOf<SimilarInfo?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun showInfo(image: ImageRow) {
        scope.launch {
            info = withContext(Dispatchers.IO) {
                SimilarInfo(image, ImageFiles.dimensions(context, image), app.db.tagsFor(image.id))
            }
        }
    }

    LaunchedEffect(version) {
        groups = withContext(Dispatchers.IO) {
            app.importer.fillHashes()
            ImageHash.groups(app.db.phashes()).map { ids ->
                ids.mapNotNull { id -> app.db.image(id)?.let { SimilarItem(it, app.db.tagsFor(id).size) } }
            }.filter { it.size >= 2 }
        }
    }

    fun change(block: () -> Unit) {
        scope.launch {
            withContext(Dispatchers.IO) { block() }
            app.notifyChanged()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("비슷한 짤") },
                navigationIcon = { TextButton(onClick = onBack) { Text("목록") } },
            )
        },
    ) { padding ->
        val found = groups
        if (found.isNullOrEmpty()) {
            Box(Modifier.padding(padding).fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(if (found == null) "찾는 중…" else "비슷한 짤을 찾지 못했습니다.", textAlign = TextAlign.Center)
            }
            return@Scaffold
        }
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Text(
                    "서로 비슷해 보이는 짤을 묶었습니다. 짤을 누르면 그 짤만 남기거나 그 짤만 지울 수 있고, " +
                        "길게 누르면 해상도와 태그를 볼 수 있습니다. " +
                        "자막만 다른 짤도 묶일 수 있으니 확인하고 정리하세요. 폴더의 원본 파일은 건드리지 않습니다.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            itemsIndexed(found) { index, group ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("묶음 ${index + 1} · ${group.size}장", style = MaterialTheme.typography.titleSmall)
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        group.forEach { item ->
                            Column(
                                Modifier.combinedClickable(
                                    onClick = { picked = item to group.filter { it !== item } },
                                    onLongClick = { showInfo(item.image) },
                                ),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                AsyncImage(
                                    model = item.image.thumb?.let { File(it) },
                                    contentDescription = item.image.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(120.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                )
                                Text("태그 ${item.tagCount}개", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }

    info?.let { shown ->
        AlertDialog(
            onDismissRequest = { info = null },
            title = { Text(shown.image.name.ifEmpty { "짤" }) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("해상도: " + (shown.size?.let { "${it.first} × ${it.second}" } ?: "알 수 없음"))
                    Text(
                        if (shown.tags.isEmpty()) "태그: 없음"
                        else "태그: " + shown.tags.joinToString(", ") { "${it.name}(${sourceLabel(it.source)})" }
                    )
                }
            },
            confirmButton = { TextButton(onClick = { info = null }) { Text("닫기") } },
        )
    }

    picked?.let { (item, others) ->
        AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text(item.image.name.ifEmpty { "짤" }) },
            text = {
                Text(
                    "'이 짤만 남기기'는 묶음의 다른 ${others.size}장을 목록에서 지우고, 그 태그를 이 짤로 옮깁니다. " +
                        "'이 짤만 지우기'는 이 짤 하나만 목록에서 지웁니다."
                )
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = {
                        picked = null
                        change { app.importer.keepOnly(item.image, others.map { it.image }) }
                    }) { Text("이 짤만 남기기") }
                    TextButton(onClick = {
                        picked = null
                        change { app.importer.deleteImage(item.image) }
                    }) { Text("이 짤만 지우기") }
                    TextButton(onClick = { picked = null }) { Text("취소") }
                }
            },
        )
    }
}
