package com.memerec.app

import android.app.Application
import com.memerec.app.data.Db
import com.memerec.app.data.Importer
import com.memerec.app.data.UsageLog
import com.memerec.app.tagging.Tagger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class TaggingProgress(val done: Int = 0, val total: Int = 0, val running: Boolean = false)

/** Created in both the app process and the keyboard process, so everything here is lazy. */
class App : Application() {

    val db: Db by lazy { Db(this) }
    val importer: Importer by lazy { Importer(this, db) }
    private val tagger: Tagger by lazy { Tagger(this, db) }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Bumped whenever stored data changes, so screens know to reload. */
    private val _dataVersion = MutableStateFlow(0)
    val dataVersion: StateFlow<Int> = _dataVersion

    private val _tagging = MutableStateFlow(TaggingProgress())
    val tagging: StateFlow<TaggingProgress> = _tagging

    private var taggingJob: Job? = null

    fun notifyChanged() {
        _dataVersion.value++
    }

    fun mergeKeyboardUsage() {
        scope.launch(Dispatchers.IO) {
            UsageLog.merge(this@App, db)
            notifyChanged()
        }
    }

    /**
     * Tags images that have not been tagged yet, one at a time. Each image's state is saved as it
     * finishes, so if the app is closed the rest simply continue next time.
     */
    @Synchronized
    fun startTagging() {
        if (taggingJob?.isActive == true) return
        taggingJob = scope.launch {
            while (true) {
                val batch = db.pendingTagging(20)
                val (done, total) = db.taggingCounts()
                if (batch.isEmpty()) {
                    _tagging.value = TaggingProgress(done, total, running = false)
                    break
                }
                var finished = done
                for (image in batch) {
                    _tagging.value = TaggingProgress(finished, total, running = true)
                    tagger.tag(image)
                    finished++
                }
                notifyChanged()
            }
            notifyChanged()
        }
    }
}
