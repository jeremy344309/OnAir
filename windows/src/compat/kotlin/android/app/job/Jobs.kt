package android.app.job

/** Work Android does by itself while the phone charges; the computer's app looks after that itself. */
class JobInfo { class Builder(id: Int, c: android.content.ComponentName) { fun setRequiresCharging(b: Boolean) = this; fun setMinimumLatency(ms: Long) = this; fun build() = JobInfo() } }
class JobParameters
class JobScheduler { fun cancel(id: Int) {}; fun getPendingJob(id: Int): JobInfo? = null; fun schedule(j: JobInfo) = 1 }
abstract class JobService : android.content.ContextWrapper(null) { abstract fun onStartJob(params: JobParameters): Boolean; abstract fun onStopJob(params: JobParameters): Boolean; fun jobFinished(p: JobParameters, again: Boolean) {}; open fun onDestroy() {} }
