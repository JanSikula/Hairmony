package cz.hairmony.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import cz.hairmony.core.Interval
import cz.hairmony.core.Lanes
import cz.hairmony.core.ShortLabel
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.hairmony.core.Phase
import cz.hairmony.core.PhaseKind
import cz.hairmony.data.Appointment
import cz.hairmony.data.CalendarEntry
import cz.hairmony.data.ExtraEntry
import java.time.Duration
import java.time.LocalDateTime

/** Výška jedné minuty na časové ose. */
private val MINUTE = 1.6.dp

private data class TimelineItem(
    val start: LocalDateTime,
    val phases: List<Phase>,
    val title: String,
    val subtitle: String,
    val fromCalendar: Boolean,
    val extra: Boolean = false,
    val onClick: () -> Unit,
) {
    val end: LocalDateTime get() = start.plusMinutes(phases.sumOf { it.minutes }.toLong())

    /** Intervaly působení (kadeřnice je volná). */
    fun waits(): List<Pair<LocalDateTime, LocalDateTime>> {
        var t = start
        val out = mutableListOf<Pair<LocalDateTime, LocalDateTime>>()
        phases.forEach { p ->
            val e = t.plusMinutes(p.minutes.toLong())
            if (p.kind == PhaseKind.WAIT) out += t to e
            t = e
        }
        return out
    }
}

/**
 * Den jako časová osa: práce plným blokem, působení světlým blokem (mezera), klientka zapsaná
 * do působení jiné klientky je odsazená vpravo a označená „v působení“.
 * Události z kalendáře navíc mají vlastní sloupec úplně vpravo, aby termíny nepřekryly.
 */
@Composable
fun DayTimeline(
    appointments: List<Appointment>,
    entries: List<CalendarEntry>,
    extras: List<ExtraEntry>,
    onAppointment: (Appointment) -> Unit,
    onEntry: (CalendarEntry) -> Unit,
    onExtra: (ExtraEntry) -> Unit,
) {
    val items = (
        appointments.map { a ->
            TimelineItem(
                a.start,
                a.toBooking().phases,
                a.clientName,
                ShortLabel.of(cz.hairmony.data.decodeItems(a.items).map { it.serviceId }),
                false,
            ) { onAppointment(a) }
        } + entries.map { e ->
            val min = Duration.between(e.start, e.end).toMinutes().toInt().coerceAtLeast(15)
            TimelineItem(e.start, listOf(Phase(PhaseKind.WORK, min)), e.title, "z kalendáře · bez SMS", true) { onEntry(e) }
        }
        ).sortedBy { it.start }
    val extraItems = extras.sortedBy { it.piece.start }.map { e ->
        val min = Duration.between(e.piece.start, e.piece.end).toMinutes().toInt().coerceAtLeast(20)
        TimelineItem(e.piece.start, listOf(Phase(PhaseKind.WORK, min)), e.title, "", false, extra = true) { onExtra(e) }
    }
    if (items.isEmpty() && extraItems.isEmpty()) return

    // Druhá dráha pro klientku, která se překrývá s jinou (je v jejím působení).
    val lane = IntArray(items.size)
    items.forEachIndexed { i, it ->
        val overlaps = (0 until i).any { j -> lane[j] == 0 && items[j].start < it.end && it.start < items[j].end }
        lane[i] = if (overlaps) 1 else 0
    }
    val hasSecondLane = lane.any { it == 1 }
    val dayStart = (items + extraItems).minOf { it.start }.withMinute(0)
    val dayEnd = (items + extraItems).maxOf { it.end }
    val totalMin = Duration.between(dayStart, dayEnd).toMinutes().toInt() + 10

    Row(Modifier.fillMaxWidth()) {
        // Hodiny vlevo
        Box(Modifier.width(40.dp).height(MINUTE * totalMin)) {
            var h = dayStart
            while (h <= dayEnd) {
                val y = Duration.between(dayStart, h).toMinutes().toInt()
                Text(
                    "${h.hour}:00",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.offset(y = MINUTE * y),
                )
                h = h.plusHours(1)
            }
        }
        BoxWithConstraints(Modifier.weight(1f).height(MINUTE * totalMin)) {
            val full = when {
                extraItems.isEmpty() -> maxWidth
                items.isEmpty() -> 0.dp
                else -> maxWidth * 0.66f
            }
            val extraWidth = maxWidth - full
            var h = dayStart
            while (h <= dayEnd) {
                val y = Duration.between(dayStart, h).toMinutes().toInt()
                HorizontalDivider(Modifier.offset(y = MINUTE * y), color = MaterialTheme.colorScheme.outlineVariant)
                h = h.plusHours(1)
            }
            items.forEachIndexed { i, item ->
                val y = Duration.between(dayStart, item.start).toMinutes().toInt()
                val width = if (hasSecondLane) full * 0.62f else full
                val x = if (lane[i] == 1) full * 0.38f else 0.dp
                val inGap = lane[i] == 1 && items.indices.any { j ->
                    lane[j] == 0 && items[j].waits().any { (ws, we) -> item.start >= ws && item.start < we }
                }
                TimelineBlock(item, inGap, Modifier.offset(x = x, y = MINUTE * y).width(width))
            }
            val extraLanes = Lanes.assign(extraItems.map { Interval(it.start, it.end) })
            val laneWidth = extraWidth / ((extraLanes.maxOrNull() ?: 0) + 1)
            extraItems.forEachIndexed { i, item ->
                val y = Duration.between(dayStart, item.start).toMinutes().toInt()
                TimelineBlock(
                    item,
                    false,
                    Modifier.offset(x = full + laneWidth * extraLanes[i], y = MINUTE * y).width(laneWidth).padding(start = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun TimelineBlock(item: TimelineItem, inGap: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(6.dp)
    val workColor = if (item.extra) MaterialTheme.colorScheme.secondaryContainer
    else if (item.fromCalendar) MaterialTheme.colorScheme.surfaceVariant
    else if (inGap) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer
    Column(
        modifier
            .clip(shape)
            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), shape)
            .clickable(onClick = item.onClick),
    ) {
        var first = true
        var t = item.start
        item.phases.forEach { p ->
            val h = MINUTE * p.minutes
            if (p.kind == PhaseKind.WORK) {
                Box(Modifier.fillMaxWidth().height(h).background(workColor).padding(horizontal = 6.dp, vertical = 2.dp)) {
                    if (first) {
                        val small = MaterialTheme.typography.labelSmall
                        Text(
                            buildAnnotatedString {
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                                    // Úzký sloupec kalendáře navíc: stačí začátek, celý čas je v okně po klepnutí.
                                    val time = if (item.extra) item.start.time() else "${item.start.time()}–${item.end.time()}"
                                    append((if (inGap) "◐ " else "") + "$time ${item.title}")
                                }
                                if (item.subtitle.isNotBlank()) {
                                    withStyle(SpanStyle(fontSize = small.fontSize, fontWeight = FontWeight.Normal)) {
                                        append("  " + item.subtitle)
                                    }
                                }
                            },
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = if (item.extra) (p.minutes / 11).coerceIn(1, 6) else if (p.minutes >= 25) 2 else 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                Box(
                    Modifier.fillMaxWidth().height(h).background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    if (p.minutes >= 15) {
                        Text(
                            "působení ${p.minutes} min (${t.time()}–${t.plusMinutes(p.minutes.toLong()).time()})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
            first = false
            t = t.plusMinutes(p.minutes.toLong())
        }
    }
}
