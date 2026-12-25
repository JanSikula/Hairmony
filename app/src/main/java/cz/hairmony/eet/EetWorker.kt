package cz.hairmony.eet

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import cz.hairmony.HairmonyApp
import cz.hairmony.R
import cz.hairmony.core.EetDeadline
import cz.hairmony.ui.MainActivity
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Odesílání tržeb na pozadí: jakmile je po neúspěchu zase internet, a pojistně každou hodinu. Hodinový běh na internet
 * nečeká, aby upozornil na blížící se limit i v telefonu bez připojení.
 */
class EetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as HairmonyApp).container
        val done = container.eet.sendPending()
        EetNotice.update(applicationContext)
        return if (done || tags.contains(HOURLY) || runAttemptCount >= 8) Result.success() else Result.retry()
    }

    companion object {
        private const val NOW = "eet-now"
        private const val HOURLY = "eet-hourly"

        fun ensureScheduled(context: Context) {
            val request = PeriodicWorkRequestBuilder<EetWorker>(1, TimeUnit.HOURS).addTag(HOURLY).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(HOURLY, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun whenOnline(context: Context) {
            val request = OneTimeWorkRequestBuilder<EetWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(30, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 2, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

/** Upozornění telefonu na neodeslané tržby. */
object EetNotice {
    private const val CHANNEL = "trzby"
    private const val ID = 4801

    /** Ukáže, změní nebo skryje upozornění. Zazní jen tehdy, když se naléhavost zvýší. */
    suspend fun update(context: Context) {
        val container = (context.applicationContext as HairmonyApp).container
        val manager = NotificationManagerCompat.from(context)
        val unsent = if (container.device.registersSales) container.db.eet().unsent().map { it.toSale() } else emptyList()
        val (level, text) = EetDeadline.warning(unsent, Instant.now()) ?: run {
            manager.cancel(ID)
            container.eetStore.notified = 0
            return
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Neodeslané tržby", NotificationManager.IMPORTANCE_HIGH))
        if (level.ordinal > container.eetStore.notified) manager.cancel(ID)
        container.eetStore.notified = level.ordinal
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val overdue = level == EetDeadline.Level.OVERDUE
        manager.notify(
            ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_receipt)
                .setContentTitle(if (overdue) "Tržby nejsou odeslané včas" else "Tržby čekají na odeslání")
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .build(),
        )
    }
}
