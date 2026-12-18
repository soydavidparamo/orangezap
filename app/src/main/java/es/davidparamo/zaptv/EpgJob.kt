package es.davidparamo.zaptv

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context

/** Refresco periódico del EPG público (cada 6 h, con red) mediante JobScheduler; sin servicios en primer plano. */
class EpgJob : JobService() {
    @Volatile private var worker: Thread? = null

    override fun onStartJob(params: JobParameters): Boolean {
        worker = Thread {
            val ok = try { EpgDetails.refreshEpg(applicationContext) } catch (_: Exception) { false }
            try { CacheJanitor.run(applicationContext, "trabajo EPG") } catch (_: Exception) {}
            jobFinished(params, !ok)
        }.apply { name = "zaptv-epg"; priority = Thread.MIN_PRIORITY; start() }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean { worker?.interrupt(); return true }

    companion object {
        private const val ID = 8401
        fun schedule(c: Context) {
            val js = c.getSystemService(JobScheduler::class.java) ?: return
            if (js.getPendingJob(ID) != null) return
            js.schedule(JobInfo.Builder(ID, ComponentName(c, EpgJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(6 * 3600_000L, 30 * 60_000L)
                .build())
        }
    }
}
