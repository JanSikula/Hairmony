package cz.hairmony.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.hairmony.HairmonyApp
import cz.hairmony.core.DaySchedule
import cz.hairmony.core.Interval
import cz.hairmony.core.TimeRange
import cz.hairmony.core.WorkHours
import cz.hairmony.data.Appointment
import cz.hairmony.data.toKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

/** Kolik měsíců dopředu jde pracovní dobu měnit. */
private const val WORK_HOURS_MONTHS = 24

/** Kolik termínů mimo pracovní dobu se v upozornění vypíše. */
private const val MAX_OUTSIDE = 8

/** Pracovní doba po dnech: měsíční přehled s označenými změněnými dny, klepnutím se den upraví. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkHoursScreen(onBack: () -> Unit) {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val exceptions by container.workHours.exceptions.collectAsState()
    val holidays by container.holidays.days.collectAsState()
    val catalog by container.catalog.flow.collectAsState()
    val schedule = remember(catalog, exceptions, holidays) { DaySchedule(catalog.schedule, exceptions, holidays) }
    val today = remember { LocalDate.now() }
    val firstMonth = remember { YearMonth.from(today) }
    val pager = rememberPagerState(pageCount = { WORK_HOURS_MONTHS })
    val scope = rememberCoroutineScope()
    var editedDay by remember { mutableStateOf<LocalDate?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Pracovní doba") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zpět") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            // Měsíc: šipky nebo přetažení prstem doleva / doprava, stejně jako při hledání termínu.
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                IconButton(
                    onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                    enabled = pager.currentPage > 0,
                ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Předchozí měsíc") }
                Text(
                    firstMonth.plusMonths(pager.currentPage.toLong()).monthLabel(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
                IconButton(
                    onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                    enabled = pager.currentPage < WORK_HOURS_MONTHS - 1,
                ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Další měsíc") }
            }
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.Top) { page ->
                MonthPage(firstMonth.plusMonths(page.toLong()), schedule, today, onDay = { editedDay = it })
            }
        }
    }

    editedDay?.let { date ->
        DayHoursDialog(
            date = date,
            schedule = schedule,
            onSave = { hours ->
                // Stejná doba jako obvykle není výjimka, den se přestane označovat.
                if (hours == schedule.usualHours(date)) container.workHours.clear(date) else container.workHours.set(date, hours)
                editedDay = null
            },
            onDismiss = { editedDay = null },
        )
    }
}

@Composable
private fun MonthPage(month: YearMonth, schedule: DaySchedule, today: LocalDate, onDay: (LocalDate) -> Unit) {
    val days = (1..month.lengthOfMonth()).map { month.atDay(it) }
    // Prázdná políčka před prvním a za posledním dnem, aby týden začínal pondělím.
    val cells = List<LocalDate?>(month.atDay(1).dayOfWeek.value - 1) { null } + days
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DayOfWeek.entries.forEach {
                Text(
                    it.shortCz,
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        cells.chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (0 until 7).forEach { i ->
                    val date = week.getOrNull(i)
                    if (date == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        DayCell(date, schedule, today, Modifier.weight(1f)) { onDay(date) }
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 4.dp)) {
            LegendItem("otevřeno", openColors())
            LegendItem("jiná doba", changedColors())
            LegendItem("zavřeno", closedColors())
        }

        val holidays = days.filter { schedule.holiday(it) != null }
        if (holidays.isNotEmpty()) {
            Text(
                "Svátky (nepracuje se, klepnutím na den jde otevřít): " +
                    holidays.joinToString(", ") { "${it.dayLabel()} ${schedule.holiday(it)}" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        val changed = days.filter { schedule.isChanged(it) }
        Text("Změněné dny", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
        if (changed.isEmpty()) {
            Text(
                "V tomto měsíci platí obvyklá pracovní doba. Klepnutím na den ji změníte.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        changed.forEach { date ->
            val (container, content) = if (schedule.isWorkingDay(date)) changedColors() else closedColors()
            Card(
                onClick = { onDay(date) },
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("${date.dayLabel()} · ${schedule.hoursFor(date).hoursLabel()}", fontWeight = FontWeight.Bold)
                    Text("Obvykle ${schedule.usualHours(date).hoursLabel()}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/** Barva podkladu a textu dne. */
private data class DayColors(val container: Color, val content: Color)

@Composable
private fun openColors() = MaterialTheme.colorScheme.let { DayColors(it.primaryContainer, it.onPrimaryContainer) }

@Composable
private fun closedColors() = MaterialTheme.colorScheme.let { DayColors(it.errorContainer, it.error) }

/** Otevřeno v jinou dobu než obvykle. Pevná žlutá: barvy podle tapety by mohly splynout s modrou nebo červenou. */
@Composable
private fun changedColors() =
    if (isSystemInDarkTheme()) DayColors(Color(0xFF5C4500), Color(0xFFFFE08A)) else DayColors(Color(0xFFFFE08A), Color(0xFF3D2F00))

@Composable
private fun LegendItem(text: String, colors: DayColors) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(color = colors.container, shape = RoundedCornerShape(4.dp), modifier = Modifier.size(16.dp)) { }
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

/** Políčko dne: číslo a pracovní doba. Barva říká, jestli je otevřeno; uplynulé dny jsou šedé, dnešek má rámeček. */
@Composable
private fun DayCell(date: LocalDate, schedule: DaySchedule, today: LocalDate, modifier: Modifier, onClick: () -> Unit) {
    val changed = schedule.isChanged(date)
    val hours = schedule.hoursFor(date)
    val holiday = schedule.holiday(date) != null
    val colors = MaterialTheme.colorScheme
    val dayColors = when {
        date < today -> DayColors(if (hours.isEmpty()) colors.surface else colors.surfaceVariant, colors.outline)
        hours.isEmpty() -> closedColors()
        changed -> changedColors()
        else -> openColors()
    }
    Surface(
        onClick = onClick,
        // Minulé dny jsou jen k nahlédnutí v měsíci, měnit je nemá smysl.
        enabled = date >= today,
        modifier = modifier.height(64.dp),
        shape = RoundedCornerShape(8.dp),
        color = dayColors.container,
        contentColor = dayColors.content,
        border = if (date == today) BorderStroke(2.dp, colors.primary) else null,
    ) {
        Column(Modifier.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "${date.dayOfMonth}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (changed) FontWeight.Bold else FontWeight.Normal,
            )
            val lines = when {
                hours.size > 2 -> listOf(hours.first().from.short() + "–" + hours.last().to.short(), "${hours.size} úseky")
                hours.isNotEmpty() -> hours.map { "${it.from.short()}–${it.to.short()}" }
                changed -> listOf("zavřeno")
                holiday -> listOf("svátek")
                else -> emptyList()
            }
            lines.forEach { Text(it, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1, softWrap = false) }
        }
    }
}

/** „7“ nebo „15:30“, aby se doba vešla do políčka. */
private fun LocalTime.short(): String = if (minute == 0) "$hour" else time()

@Composable
private fun DayHoursDialog(
    date: LocalDate,
    schedule: DaySchedule,
    onSave: (List<TimeRange>) -> Unit,
    onDismiss: () -> Unit,
) {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val usual = schedule.usualHours(date)
    var appointments by remember(date) { mutableStateOf<List<Appointment>>(emptyList()) }
    LaunchedEffect(date) {
        appointments = withContext(Dispatchers.IO) {
            container.db.appointments().inRange(date.atStartOfDay().toKey(), date.plusDays(1).atStartOfDay().toKey())
        }
    }
    HoursDialog(
        title = "${date.dayOfWeek.longCz} ${date.shortDate()} ${date.year}",
        subtitle = schedule.holiday(date)?.let { "Svátek: $it, nepracuje se" } ?: "Obvykle: ${usual.hoursLabel()}",
        initial = schedule.hoursFor(date),
        // O svátku se nabídne běžná doba toho dne v týdnu.
        offered = schedule.week.hoursFor(date.dayOfWeek),
        outside = { hours -> if (hours == usual) emptyList() else appointments.outside(hours) },
        resetLabel = "Vrátit obvyklou dobu".takeIf { schedule.isChanged(date) },
        onReset = { onSave(usual) },
        onSave = onSave,
        onDismiss = onDismiss,
    )
}

/** Termíny, které se do pracovní doby [hours] nevejdou. */
internal fun List<Appointment>.outside(hours: List<TimeRange>): List<Appointment> =
    filter { !WorkHours.covers(hours, it.start.toLocalDate(), Interval(it.start, it.end)) }

/** Úprava pracovních úseků jednoho dne, konkrétního nebo v běžném týdnu. */
@Composable
internal fun HoursDialog(
    title: String,
    subtitle: String,
    initial: List<TimeRange>,
    /** Doba nabídnutá po zapnutí zavřeného dne. */
    offered: List<TimeRange>,
    /** Objednané termíny, které by byly mimo zadanou dobu. */
    outside: (List<TimeRange>) -> List<Appointment>,
    resetLabel: String?,
    onReset: () -> Unit,
    onSave: (List<TimeRange>) -> Unit,
    onDismiss: () -> Unit,
) {
    val ranges = remember {
        mutableStateListOf<Pair<LocalTime, LocalTime>>().apply { addAll(initial.map { it.from to it.to }) }
    }
    // Index úseku a true = mění se začátek, false = konec.
    var picking by remember { mutableStateOf<Pair<Int, Boolean>?>(null) }
    val error = WorkHours.error(ranges)
    val hours = if (error == null) WorkHours.normalize(ranges.map { TimeRange(it.first, it.second) }) else null

    fun addRange() {
        val last = ranges.maxOfOrNull { it.second }
        ranges += when {
            last == null -> offered.firstOrNull()?.let { it.from to it.to } ?: (LocalTime.of(8, 0) to LocalTime.of(12, 0))
            last < LocalTime.of(21, 0) -> last.plusHours(1) to last.plusHours(2)
            else -> last to LocalTime.of(23, 59)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Pracuje se", modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    Switch(
                        checked = ranges.isNotEmpty(),
                        onCheckedChange = { open ->
                            ranges.clear()
                            if (open) {
                                if (offered.isEmpty()) addRange() else ranges.addAll(offered.map { it.from to it.to })
                            }
                        },
                    )
                }
                ranges.forEachIndexed { i, (from, to) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { picking = i to true }) { Text(from.time()) }
                        Text("–", modifier = Modifier.padding(horizontal = 8.dp))
                        OutlinedButton(onClick = { picking = i to false }) { Text(to.time()) }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { ranges.removeAt(i) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Smazat úsek")
                        }
                    }
                }
                if (ranges.isNotEmpty()) {
                    TextButton(onClick = ::addRange) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text("Přidat úsek")
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

                // Už objednané termíny se změnou nehýbou, jen se na ně upozorní.
                val late = hours?.let(outside).orEmpty()
                if (late.isNotEmpty()) {
                    val several = late.map { it.start.toLocalDate() }.distinct().size > 1
                    Text(
                        "Mimo tuto dobu už jsou objednané termíny (zůstanou, jak jsou):\n" +
                            late.take(MAX_OUTSIDE).joinToString("\n") {
                                (if (several) "${it.start.toLocalDate().shortDate()} " else "") + "${it.start.time()}–${it.end.time()} ${it.clientName}"
                            } + if (late.size > MAX_OUTSIDE) "\na další (${late.size - MAX_OUTSIDE})" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                resetLabel?.let { OutlinedButton(onClick = onReset) { Text(it) } }
            }
        },
        confirmButton = {
            TextButton(onClick = { hours?.let(onSave) }, enabled = hours != null) { Text("Uložit") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )

    picking?.let { (i, isStart) ->
        val current = ranges[i]
        TimeDialog(
            title = if (isStart) "Začátek" else "Konec",
            initial = if (isStart) current.first else current.second,
            onPick = {
                ranges[i] = if (isStart) it to current.second else current.first to it
                picking = null
            },
            onDismiss = { picking = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(title: String, initial: LocalTime, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TimePicker(state = state, modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}
