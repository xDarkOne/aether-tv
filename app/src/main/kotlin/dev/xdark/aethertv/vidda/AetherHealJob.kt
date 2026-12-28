package dev.xdark.aethertv.vidda

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import dev.xdark.aethertv.platform.DevicePlatform
import dev.xdark.aethertv.platform.JmgoAccessibilityController
import dev.xdark.aethertv.platform.JmgoStrLifecycleGuard
import dev.xdark.aethertv.platform.JmgoVoiceAssistantGuard
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Self-healing AccessibilityService job inspired by Lumbina's HealJob.
 * Hisense VIDAA firmware frequently omits BOOT_COMPLETED or drops third-party
 * accessibility services after cold boots / STR standby. This persisted periodic job
 * checks every 15 minutes and re-enables AetherAccessibilityService over local ADB
 * while strictly preserving all other enabled services (such as ViddaCecFix).
 */
class AetherHealJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val runningJobs = ConcurrentHashMap<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val jobId = params.jobId
        runningJobs.remove(jobId)?.cancel()
        val job = scope.launch {
            try {
                val isVidda = DevicePlatform.isVidda(applicationContext)
                val isJmgo = DevicePlatform.isJmgo(applicationContext)
                if (isVidda && !AccessibilityHealer.isDisabledByUser(applicationContext)) {
                    runCatching {
                        AccessibilityHealer.ensureRunningSuspend(applicationContext)
                    }
                } else if (isJmgo && JmgoAccessibilityController.isLauncherOverrideEnabled(applicationContext)) {
                    runCatching {
                        JmgoAccessibilityController.ensureBoundSuspend(applicationContext)
                        JmgoVoiceAssistantGuard.syncSuppressionSuspend(applicationContext, suppress = true)
                    }
                } else {
                    cancelAll(applicationContext)
                }
            } finally {
                runningJobs.remove(jobId)
                jobFinished(params, false)
            }
        }
        runningJobs[jobId] = job
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        runningJobs.remove(params.jobId)?.cancel()
        return true
    }

    override fun onDestroy() {
        runningJobs.clear()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val PERIODIC_JOB_ID = 4101
        private const val ONESHOT_JOB_ID = 4102
        private const val INTERVAL_MS = 15L * 60L * 1000L

        private fun shouldRunOnThisDevice(context: Context): Boolean = when {
            DevicePlatform.isVidda(context) -> !AccessibilityHealer.isDisabledByUser(context)
            DevicePlatform.isJmgo(context) -> JmgoAccessibilityController.isLauncherOverrideEnabled(context)
            else -> false
        }

        fun schedulePeriodic(context: Context) {
            if (!shouldRunOnThisDevice(context)) {
                cancelAll(context)
                return
            }
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            if (scheduler.getPendingJob(PERIODIC_JOB_ID) != null) return
            val info = JobInfo.Builder(
                PERIODIC_JOB_ID,
                ComponentName(context, AetherHealJob::class.java),
            )
                .setPeriodic(INTERVAL_MS)
                .setPersisted(true)
                .build()
            runCatching { scheduler.schedule(info) }
        }

        fun scheduleCheckSoon(context: Context, delayMs: Long = 2_000L) {
            if (!shouldRunOnThisDevice(context)) {
                cancelAll(context)
                return
            }
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            val info = JobInfo.Builder(
                ONESHOT_JOB_ID,
                ComponentName(context, AetherHealJob::class.java),
            )
                .setMinimumLatency(delayMs)
                .setOverrideDeadline(delayMs + 10_000L)
                .build()
            runCatching { scheduler.schedule(info) }
        }

        fun cancelAll(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            runCatching {
                scheduler.cancel(PERIODIC_JOB_ID)
                scheduler.cancel(ONESHOT_JOB_ID)
            }
        }
    }
}
