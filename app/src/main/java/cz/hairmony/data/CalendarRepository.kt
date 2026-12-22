package cz.hairmony.data

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import cz.hairmony.core.DayPiece
import cz.hairmony.core.DayPieces
import cz.hairmony.core.GoogleHolidays
import cz.hairmony.core.Interval
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

data class CalendarInfo(val id: Long, val name: String, val account: String) {
    /** Označení stejné ve všech telefonech, na rozdíl od [id]. */
    val ref: String get() = "$account|$name"
}

/** Událost zapsaná v kalendáři mimo aplikaci (ručně nebo importem). */
data class CalendarEntry(
    val id: Long,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val title: String,
    val description: String,
)

/** Událost z kalendáře navíc (jen k zobrazení), rozdělená po dnech. */
data class ExtraEntry(val title: String, val description: String, val piece: DayPiece)

/**
 * Práce s kalendářem v telefonu. Google Kalendář se s ním synchronizuje sám,
 * takže aplikace nepotřebuje žádné přihlášení ke Googlu.
 */
open class CalendarRepository(private val context: Context) {

    private val zone: ZoneId get() = ZoneId.systemDefault()

    open fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Kalendáře, do kterých jde zapisovat. */
    fun writableCalendars(): List<CalendarInfo> = calendars(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR)

    /** Všechny kalendáře, ze kterých jde číst, i sdílené jen pro čtení. */
    fun readableCalendars(): List<CalendarInfo> = calendars(CalendarContract.Calendars.CAL_ACCESS_READ)

    private fun calendars(minAccess: Int): List<CalendarInfo> {
        if (!hasPermission()) return emptyList()
        val out = mutableListOf<CalendarInfo>()
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
        )
        val selection = "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?"
        val args = arrayOf(minAccess.toString())
        context.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, projection, selection, args, null)?.use { c ->
            while (c.moveToNext()) {
                out += CalendarInfo(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "")
            }
        }
        return out
    }

    /** Zapíše událost. Při chybě vyhodí výjimku s českým popisem příčiny. */
    open fun insertEvent(calendarId: Long, title: String, description: String, start: LocalDateTime, end: LocalDateTime): Long {
        check(hasPermission()) { "aplikace nemá povolený přístup ke kalendáři" }
        check(calendarId >= 0) { "v Nastavení není vybraný kalendář" }
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.TITLE, title)
            put(CalendarContract.Events.DESCRIPTION, description)
            put(CalendarContract.Events.DTSTART, start.atZone(zone).toInstant().toEpochMilli())
            put(CalendarContract.Events.DTEND, end.atZone(zone).toInstant().toEpochMilli())
            put(CalendarContract.Events.EVENT_TIMEZONE, zone.id)
        }
        val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
            ?: error("kalendář zápis odmítl")
        return ContentUris.parseId(uri)
    }

    /** Kalendář, ve kterém událost je, nebo null, když už neexistuje (smazaná). */
    open fun calendarOfEvent(eventId: Long): Long? {
        if (!hasPermission()) return null
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        val projection = arrayOf(CalendarContract.Events.CALENDAR_ID, CalendarContract.Events.DELETED)
        context.contentResolver.query(uri, projection, null, null, null)?.use { c ->
            if (c.moveToFirst() && c.getInt(1) == 0) return c.getLong(0)
        }
        return null
    }

    /** Události zapsané aplikací (z kteréhokoliv telefonu) od [from]: číslo události → popis se značkou. */
    open fun appEvents(calendarId: Long, from: LocalDate): Map<Long, String> {
        if (!hasPermission() || calendarId < 0) return emptyMap()
        val out = LinkedHashMap<Long, String>()
        context.contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            arrayOf(CalendarContract.Events._ID, CalendarContract.Events.DESCRIPTION),
            "${CalendarContract.Events.CALENDAR_ID} = ? AND ${CalendarContract.Events.DELETED} = 0 AND " +
                "${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DESCRIPTION} LIKE ?",
            arrayOf(calendarId.toString(), from.atStartOfDay(zone).toInstant().toEpochMilli().toString(), "%$EVENT_MARKER%"),
            null,
        )?.use { c -> while (c.moveToNext()) out[c.getLong(0)] = c.getString(1).orEmpty() }
        return out
    }

    /** Přepíše popis události, ostatní údaje zůstanou. */
    open fun updateDescription(eventId: Long, description: String) {
        if (!hasPermission()) return
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        val values = ContentValues().apply { put(CalendarContract.Events.DESCRIPTION, description) }
        context.contentResolver.update(uri, values, null, null)
    }

    /** Smaže z kalendáře všechny události, které zapsala tato aplikace. Vrací počet. */
    open fun deleteAppEvents(calendarId: Long): Int {
        if (!hasPermission() || calendarId < 0) return 0
        val selection = "${CalendarContract.Events.CALENDAR_ID} = ? AND ${CalendarContract.Events.DESCRIPTION} LIKE ?"
        return context.contentResolver.delete(
            CalendarContract.Events.CONTENT_URI,
            selection,
            arrayOf(calendarId.toString(), "%$EVENT_MARKER%"),
        )
    }

    open fun deleteEvent(eventId: Long) {
        if (!hasPermission()) return
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        context.contentResolver.delete(uri, null, null)
    }

    /**
     * Obsazený čas z kalendáře mezi [from] a [to] (lékař, dovolená, termíny zapsané ručně).
     * Události vytvořené touto aplikací se přeskočí, protože jejich fáze zná databáze.
     * Celodenní události blokují celý den, události označené jako „volno“ se ignorují.
     */
    fun blockedIntervals(calendarId: Long, from: LocalDate, to: LocalDate): List<Interval> {
        if (!hasPermission() || calendarId < 0) return emptyList()
        val begin = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = to.atStartOfDay(zone).toInstant().toEpochMilli()
        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, begin)
        ContentUris.appendId(uriBuilder, end)
        val projection = arrayOf(
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.AVAILABILITY,
            CalendarContract.Instances.STATUS,
            CalendarContract.Instances.DESCRIPTION,
        )
        val selection = "${CalendarContract.Instances.CALENDAR_ID} = ?"
        val out = mutableListOf<Interval>()
        context.contentResolver.query(uriBuilder.build(), projection, selection, arrayOf(calendarId.toString()), null)?.use { c ->
            while (c.moveToNext()) {
                val description = c.getString(5) ?: ""
                if (description.contains(EVENT_MARKER)) continue
                if (c.getInt(3) == CalendarContract.Instances.AVAILABILITY_FREE) continue
                if (!c.isNull(4) && c.getInt(4) == CalendarContract.Instances.STATUS_CANCELED) continue
                val s = c.getLong(0)
                val e = c.getLong(1)
                if (c.getInt(2) == 1) {
                    // Celodenní události jsou uložené v UTC.
                    val d1 = Instant.ofEpochMilli(s).atOffset(ZoneOffset.UTC).toLocalDate()
                    val d2 = Instant.ofEpochMilli(e).atOffset(ZoneOffset.UTC).toLocalDate()
                    out += Interval(d1.atStartOfDay(), maxOf(d2, d1.plusDays(1)).atStartOfDay())
                } else {
                    val ls = LocalDateTime.ofInstant(Instant.ofEpochMilli(s), zone)
                    val le = LocalDateTime.ofInstant(Instant.ofEpochMilli(e), zone)
                    if (le > ls) out += Interval(ls, le)
                }
            }
        }
        return out
    }

    /**
     * Události v kalendáři mezi [from] a [to], které nezapsala tato aplikace (ručně zapsané
     * nebo importované termíny). Celodenní a zrušené události se vynechají.
     */
    fun otherEvents(calendarId: Long, from: LocalDate, to: LocalDate): List<CalendarEntry> {
        if (!hasPermission() || calendarId < 0) return emptyList()
        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, from.atStartOfDay(zone).toInstant().toEpochMilli())
        ContentUris.appendId(uriBuilder, to.atStartOfDay(zone).toInstant().toEpochMilli())
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.STATUS,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.DESCRIPTION,
        )
        val selection = "${CalendarContract.Instances.CALENDAR_ID} = ?"
        val out = mutableListOf<CalendarEntry>()
        context.contentResolver.query(uriBuilder.build(), projection, selection, arrayOf(calendarId.toString()), null)?.use { c ->
            while (c.moveToNext()) {
                val description = c.getString(6) ?: ""
                if (description.contains(EVENT_MARKER)) continue
                if (c.getInt(3) == 1) continue
                if (!c.isNull(4) && c.getInt(4) == CalendarContract.Instances.STATUS_CANCELED) continue
                out += CalendarEntry(
                    id = c.getLong(0),
                    start = LocalDateTime.ofInstant(Instant.ofEpochMilli(c.getLong(1)), zone),
                    end = LocalDateTime.ofInstant(Instant.ofEpochMilli(c.getLong(2)), zone),
                    title = c.getString(5) ?: "",
                    description = description,
                )
            }
        }
        return out.sortedBy { it.start }
    }

    /** Události z kalendáře navíc mezi [from] a [to] včetně celodenních, po dnech. Jen čte. */
    fun extraEntries(calendarId: Long, from: LocalDate, to: LocalDate): List<ExtraEntry> {
        if (!hasPermission() || calendarId < 0) return emptyList()
        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        // Celodenní události jsou v UTC, proto se čte o den víc na obě strany a přebytek se odřízne.
        ContentUris.appendId(uriBuilder, from.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
        ContentUris.appendId(uriBuilder, to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
        val projection = arrayOf(
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.STATUS,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.DESCRIPTION,
        )
        val selection = "${CalendarContract.Instances.CALENDAR_ID} = ?"
        val out = mutableListOf<ExtraEntry>()
        context.contentResolver.query(uriBuilder.build(), projection, selection, arrayOf(calendarId.toString()), null)?.use { c ->
            while (c.moveToNext()) {
                if (!c.isNull(3) && c.getInt(3) == CalendarContract.Instances.STATUS_CANCELED) continue
                val z = if (c.getInt(2) == 1) ZoneOffset.UTC else zone
                val start = LocalDateTime.ofInstant(Instant.ofEpochMilli(c.getLong(0)), z)
                val end = LocalDateTime.ofInstant(Instant.ofEpochMilli(c.getLong(1)), z)
                val title = c.getString(4).orEmpty().ifBlank { "(bez názvu)" }
                DayPieces.split(start, end).filter { it.date >= from && it.date < to }
                    .forEach { out += ExtraEntry(title, c.getString(5).orEmpty(), it) }
            }
        }
        return out.sortedBy { it.piece.start }
    }

    /** Státní svátky z českého Google kalendáře svátků, pokud ho telefon synchronizuje. */
    fun googleHolidays(from: LocalDate, to: LocalDate): Map<LocalDate, String> {
        if (!hasPermission()) return emptyMap()
        val ids = mutableListOf<Long>()
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.OWNER_ACCOUNT),
            null, null, null,
        )?.use { c -> while (c.moveToNext()) if (GoogleHolidays.isCzechCalendar(c.getString(1))) ids += c.getLong(0) }
        return ids.flatMap { extraEntries(it, from, to) }
            .filter { it.piece.allDay && GoogleHolidays.isDayOff(it.description) }
            .associate { it.piece.date to it.title }
    }

    companion object {
        /** Značka v popisu události, podle které aplikace pozná své vlastní termíny. */
        const val EVENT_MARKER = "[Hairmony #"
    }
}
