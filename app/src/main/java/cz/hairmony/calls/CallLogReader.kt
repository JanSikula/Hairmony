package cz.hairmony.calls

import android.content.Context
import android.provider.CallLog
import cz.hairmony.core.CallDirection
import cz.hairmony.core.RecentCall
import cz.hairmony.core.RecentCalls
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Poslední hovory ze seznamu hovorů v telefonu. Nic se neukládá, čte se jen při zobrazení kartotéky. */
class CallLogReader(private val context: Context, private val monitor: CallMonitor) {

    fun recent(): List<RecentCall> {
        val session = monitor.current()
        val at = session?.let { toLocal(it.changedAt) } ?: LocalDateTime.now()
        val cursor = context.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.TYPE, CallLog.Calls.CACHED_NAME),
            null,
            null,
            "${CallLog.Calls.DATE} DESC",
        ) ?: return RecentCalls.list(session, at, emptySequence())
        return cursor.use { c ->
            // Řádky se čtou postupně a jen dokud není dost různých čísel.
            val log = generateSequence { if (c.moveToNext()) c else null }.take(MAX_ROWS).map {
                RecentCall(
                    number = it.getString(0).orEmpty(),
                    at = toLocal(it.getLong(1)),
                    direction = when (it.getInt(2)) {
                        CallLog.Calls.OUTGOING_TYPE -> CallDirection.OUTGOING
                        CallLog.Calls.MISSED_TYPE, CallLog.Calls.REJECTED_TYPE -> CallDirection.MISSED
                        else -> CallDirection.INCOMING
                    },
                    contactName = it.getString(3).orEmpty(),
                )
            }
            RecentCalls.list(session, at, log)
        }
    }

    private fun toLocal(ms: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())

    private companion object {
        const val MAX_ROWS = 1000
    }
}
