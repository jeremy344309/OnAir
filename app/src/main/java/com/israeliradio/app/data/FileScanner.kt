package com.israeliradio.app.data

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.israeliradio.app.Diag
import com.israeliradio.app.analysis.MusicAnalyzer
import com.israeliradio.app.analysis.MusicSummary
import com.israeliradio.app.analysis.MusicText
import com.israeliradio.app.container
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/**
 * Listens to short parts of your files, one after another, so that "Sounds like this" and the
 * mood, tempo and key filters know them. By itself only while the phone is charging (Android
 * decides when); from the page it can also be started by hand.
 */
class FileScanner(private val context: Context, private val files: LocalFiles, private val prints: SoundPrints, private val enabled: suspend () -> Boolean, private val music: () -> MusicAnalyzer) {
    data class Progress(val done: Int = 0, val total: Int = 0, val running: Boolean = false)
    private val _progress = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = _progress.asStateFlow()
    private val one = Mutex()
    @Volatile private var running: Job? = null
    /** True after "Stop": the charging job doesn't start again by itself until the app is opened again. */
    @Volatile var stoppedByHand = false
        private set

    /** Stops listening, whoever started it. */
    fun stop() { stoppedByHand = true; running?.cancel() }
    fun startedByHand() { stoppedByHand = false }

    /** Files played from start to end were listened to anyway: their description is kept too. */
    suspend fun fromPlayer(link: String, s: MusicSummary, vector: FloatArray) {
        val f = files.files.value.firstOrNull { it.uri == link } ?: return
        prints.put(print(f, s, vector)); prints.save(emptySet())
    }

    private fun print(f: LocalFile, s: MusicSummary?, vector: FloatArray): SoundPrint {
        val k = s?.key?.takeIf { it.confidence >= .35f }
        return SoundPrint(
            f.id, SoundPrints.stampOf(f), SoundPrints.pack(vector), s?.valence ?: 0f, s?.energy ?: .5f,
            s?.bpm?.takeIf { (s.bpmConfidence ?: 0f) >= .15f } ?: 0f, k?.tonic ?: -1, k?.minor ?: false,
            s?.styles?.firstOrNull { !it.label.startsWith("Non-Music") }?.let { MusicText.styleName(it.label) }.orEmpty(),
        )
    }

    /** Your files without the ones known not to open. */
    private fun readable() = files.lost.value.let { lost -> files.files.value.filter { it.id !in lost } }

    suspend fun refreshCounts(): Progress {
        files.load()
        val all = readable()
        return Progress(all.size - prints.missing(all).size, all.size, _progress.value.running).also { _progress.value = it }
    }

    /** Listens to everything still missing; stops when cancelled. Returns true when all is done. */
    suspend fun run(): Boolean {
        if (!enabled() || !one.tryLock()) return false
        running = kotlin.coroutines.coroutineContext[Job]
        try {
            files.load()
            val all = readable()
            val todo = prints.missing(all)
            var done = all.size - todo.size
            _progress.value = Progress(done, all.size, todo.isNotEmpty())
            var fresh = 0; var failed = 0; val lost = HashSet<String>()
            for (f in todo) {
                val r = try { music().sample(f.uri) } catch (e: CancellationException) { throw e } catch (e: Throwable) { null }
                if (r == null && music().unavailable) return false
                // Can't be opened (its folder's access was lost, or it was moved): shown so in My files, not tried again.
                if (r == null && !opens(f.uri)) { lost += f.id; continue }
                // A file that can't be read is noted (with an empty description) so it isn't tried forever.
                prints.put(if (r != null) print(f, r.first, r.second) else SoundPrint(f.id, SoundPrints.stampOf(f), ByteArray(0), 0f, .5f, 0f, -1, false, "").also { failed++ })
                done++; fresh++
                _progress.value = Progress(done, all.size, true)
                if (fresh % 10 == 0) prints.save(emptySet())
            }
            files.markLost(lost)
            if (fresh > 0 || lost.isNotEmpty()) Diag.log("music", "listened to $fresh of your files ($failed unreadable, ${lost.size} can't be opened)")
            return true
        } finally {
            running = null
            withContext(NonCancellable) { prints.save(files.files.value.map { it.id }.toSet()); music().releaseIfIdle() }
            _progress.value = _progress.value.copy(running = false)
            one.unlock()
        }
    }

    private suspend fun opens(uri: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { context.contentResolver.openFileDescriptor(android.net.Uri.parse(uri), "r")?.use { it.statSize != 0L } == true }.getOrDefault(false)
    }

    /** Asks Android to run this while the phone charges, if there is anything to listen to. */
    suspend fun schedule() {
        files.load()
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (!enabled() || prints.missing(readable()).isEmpty()) { js.cancel(JOB); return }
        if (js.getPendingJob(JOB) != null) return
        js.schedule(JobInfo.Builder(JOB, ComponentName(context, FileScanService::class.java)).setRequiresCharging(true).setMinimumLatency(5 * 60_000L).build())
    }

    companion object { private const val JOB = 4101 }
}

/** Runs the [FileScanner] while the phone is charging. */
class FileScanService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        job = scope.launch {
            val finished = runCatching { applicationContext.container.fileScanner.run() }.getOrDefault(false)
            // Again later when something is left, unless the listener stopped it or switched it off.
            val c = applicationContext.container
            jobFinished(params, !finished && !c.fileScanner.stoppedByHand && c.user.musicInsightsSaved.first())
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { job?.cancel(); return true }
}
