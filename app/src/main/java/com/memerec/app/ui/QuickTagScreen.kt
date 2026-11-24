package com.memerec.app.ui

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.memerec.app.App
import com.memerec.app.data.ImageRow
import com.memerec.app.data.TagLink
import com.memerec.app.data.TagSource
import com.memerec.matching.TextNormalizer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Goes through the memes the user has not tagged by hand, one at a time.
 * Tags are added with one tap from a list of choices the user can edit.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QuickTagScreen(app: App, onBack: () -> Unit) {
    val version by app.dataVersion.collectAsStateWithLifecycle()
    // The queue is fixed when the screen opens, so a meme does not jump away the moment it gets a tag.
    var queue by remember { mutableStateOf<List<ImageRow>?>(null) }
    var index by remember { mutableIntStateOf(0) }
    var tags by remember { mutableStateOf<List<TagLink>>(emptyList()) }
    var choices by remember { mutableStateOf<List<String>>(emptyList()) }
    var newTag by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        queue = withContext(Dispatchers.IO) { app.db.imagesWithoutUserTag() }
    }
    val current = queue?.getOrNull(index)

    LaunchedEffect(version) {
        choices = withContext(Dispatchers.IO) { app.db.quickTags() }
    }
    LaunchedEffect(version, current?.id) {
        val id = current?.id ?: return@LaunchedEffect
        tags = withContext(Dispatchers.IO) { app.db.tagsFor(id) }
    }

    fun change(block: () -> Unit) {
        scope.launch {
            withContext(Dispatchers.IO) { block() }
            app.notifyChanged()
        }
    }

    fun userTag(name: String): TagLink? {
        val surface = TextNormalizer.surface(name)
        return tags.firstOrNull { it.source == TagSource.USER && TextNormalizer.surface(it.name) == surface }
    }

    fun toggle(name: String) {
        val id = current?.id ?: return
        val existing = userTag(name)
        change {
            if (existing != null) app.db.removeTag(id, existing.tagId) else app.db.addTag(id, name, TagSource.USER)
        }
    }

    /** A typed tag joins the choices. Outside edit mode it is also put on the meme being shown. */
    fun addTyped() {
        val name = newTag.trim()
        if (name.isEmpty()) return
        newTag = ""
        val id = current?.id
        val tagImage = !editing && id != null
        change {
            if (tagImage) app.db.addTag(id!!, name, TagSource.USER)
            app.db.addQuickTag(name)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when {
                            editing -> "후보 편집"
                            queue.isNullOrEmpty() -> "빠른 태깅"
                            else -> "빠른 태깅 ${minOf(index + 1, queue!!.size)}/${queue!!.size}"
                        }
                    )
                },
                navigationIcon = { TextButton(onClick = onBack) { Text("목록") } },
                actions = {
                    TextButton(onClick = { editing = !editing; newTag = "" }) { Text(if (editing) "완료" else "후보 편집") }
                },
            )
        },
    ) { padding ->
        if (editing) {
            Column(
                Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "빠른 태깅에 버튼으로 나오는 후보입니다. 누르면 후보에서 뺍니다. " +
                        "이미 짤에 단 태그는 그대로 남습니다.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                TagInput(newTag, { newTag = it }, "새 후보 입력", ::addTyped)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    choices.forEach { name ->
                        InputChip(
                            selected = false,
                            onClick = { change { app.db.removeQuickTag(name) } },
                            label = { Text(name) },
                            trailingIcon = { Text("×") },
                        )
                    }
                }
            }
            return@Scaffold
        }
        if (current == null) {
            Box(Modifier.padding(padding).fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    when {
                        queue == null -> ""
                        queue!!.isEmpty() -> "직접 태그를 달지 않은 짤이 없습니다."
                        else -> "끝까지 봤습니다."
                    },
                    textAlign = TextAlign.Center,
                )
            }
            return@Scaffold
        }
        Column(Modifier.padding(padding).fillMaxSize()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AsyncImage(
                    model = current.localPath?.let { File(it) } ?: Uri.parse(current.uri),
                    contentDescription = current.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                )
                val mine = tags.filter { it.source == TagSource.USER }
                Text(
                    if (mine.isEmpty()) "이 짤을 보낼 때 쓰는 말을 골라 주세요."
                    else "단 태그: " + mine.joinToString(", ") { it.name },
                    style = MaterialTheme.typography.bodyMedium,
                )
                TagInput(newTag, { newTag = it }, "직접 입력 (예: 퇴근, ?)", ::addTyped)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // A tag on this meme that is no longer among the choices still shows, so it can be removed.
                    val extra = mine.map { it.name }.filter { name ->
                        choices.none { TextNormalizer.surface(it) == TextNormalizer.surface(name) }
                    }
                    (extra + choices).forEach { name ->
                        FilterChip(selected = userTag(name) != null, onClick = { toggle(name) }, label = { Text(name) })
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = { index-- }, enabled = index > 0) { Text("이전") }
                Button(onClick = { newTag = ""; index++ }, modifier = Modifier.weight(1f)) {
                    Text(if (index + 1 < (queue?.size ?: 0)) "다음" else "마치기")
                }
            }
        }
    }
}

@Composable
private fun TagInput(value: String, onValueChange: (String) -> Unit, hint: String, onAdd: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f),
            singleLine = true,
            placeholder = { Text(hint) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onAdd() }),
        )
        Button(onClick = onAdd) { Text("추가") }
    }
}
