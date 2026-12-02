package cz.hairmony.sms

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import cz.hairmony.HairmonyApp
import cz.hairmony.core.Reminders
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/**
 * Kontrola připomínek na pozadí.
 * Hlavní běh je naplánovaný každý den na 16:00, pojistka běží zhruba každou hodinu
 * (kdyby telefon hlavní běh odložil). Odeslání je idempotentní, SMS nikdy neodejde dvakrát.
 */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as HairmonyApp
        app.container.reminders.sendDue(LocalDateTime.now())
        if (tags.contains(TAG_DAILY)) {
            scheduleDaily(applicationContext, app.container.reminders.reminderTime, ExistingWorkPolicy.APPEND_OR_REPLACE)
        }
        return Result.success()
    }

    companion object {
        private const val DAILY = "reminders-daily"
        private const val HOURLY = "reminders-hourly"
        private const val TAG_DAILY = "daily"

        fun ensureScheduled(context: Context, at: LocalTime) {
            scheduleDaily(context, at, ExistingWorkPolicy.REPLACE)
            val hourly = PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(HOURLY, ExistingPeriodicWorkPolicy.KEEP, hourly)
        }

        private fun scheduleDaily(context: Context, at: LocalTime, policy: ExistingWorkPolicy) {
            val now = LocalDateTime.now()
            val delay = Duration.between(now, Reminders.nextRun(now, at)).toMillis()
            val request = OneTimeWorkRequestBuilder<ReminderWorker>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .addTag(TAG_DAILY)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(DAILY, policy, request)
        }

        /** Spustí kontrolu hned (tlačítko v nastavení). */
        fun runNow(context: Context) {
            WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<ReminderWorker>().build())
        }
    }
}
