package cz.hairmony.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cz.hairmony.HairmonyApp
import cz.hairmony.core.GroupCount
import cz.hairmony.core.StatTotals
import cz.hairmony.core.Statistics
import cz.hairmony.core.StatisticsExport
import cz.hairmony.core.formatMinutes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.YearMonth

private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

/** Statistiky za měsíc nebo rok a jejich export do tabulky. */
@Composable
fun StatisticsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as HairmonyApp).container
    val stats by produceState<Statistics?>(null) { value = withContext(Dispatchers.IO) { container.statistics.load() } }
    var yearly by rememberSaveable { mutableStateOf(false) }
    var month by rememberSaveable { mutableStateOf(YearMonth.now()) }
    val job = rememberDataJob()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(XLSX)) { uri ->
        val year = month.year
        if (uri != null) job.run {
            // Znovu z databáze: výběr souboru mohl aplikaci na chvíli ukončit.
            val bytes = StatisticsExport.write(container.statistics.load(), year)
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("Soubor nejde zapsat")
            out.use { it.write(bytes) }
            "Tabulka za rok $year je uložená. Otevřete ji v Excelu nebo v Google Tabulkách."
        }
    }
    StatisticsContent(
        stats = stats,
        yearly = yearly,
        month = month,
        exporting = job.busy,
        onYearly = { yearly = it },
        onMonth = { month = it },
        onExport = { export.launch(StatisticsExport.fileName(month.year)) },
        onBack = onBack,
    )
}

/** Vzhled statistik, bez vazby na data. */
@Composable
internal fun StatisticsContent(
    /** null = ještě se načítá. */
    stats: Statistics?,
    yearly: Boolean,
    month: YearMonth,
    exporting: Boolean,
    onYearly: (Boolean) -> Unit,
    onMonth: (YearMonth) -> Unit,
    onExport: () -> Unit,
    onBack: () -> Unit,
) {
    SettingsScaffold(
        "Statistiky",
        onBack,
        actions = {
            TextButton(enabled = stats != null && !stats.isEmpty && !exporting, onClick = onExport) { Text("Export ${month.year}") }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!yearly, { onYearly(false) }, { Text("Měsíc") }, colors = blueChipColors())
                FilterChip(yearly, { onYearly(true) }, { Text("Rok") }, colors = blueChipColors())
            }
            if (stats == null) {
                Text("Načítám…", Modifier.padding(16.dp))
                return@Column
            }
            // Rok na kraji nemusí mít všechny měsíce, proto se posun zarovná do rozsahu dat.
            fun move(step: Long) = onMonth(
                (if (yearly) month.plusYears(step) else month.plusMonths(step)).coerceIn(stats.firstMonth, stats.currentMonth),
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                IconButton(
                    onClick = { move(-1) },
                    enabled = if (yearly) month.year > stats.firstMonth.year else month > stats.firstMonth,
                ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, if (yearly) "Předchozí rok" else "Předchozí měsíc") }
                Text(
                    if (yearly) "${month.year}" else month.monthLabel(),
                    Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium,
                )
                IconButton(
                    onClick = { move(1) },
                    enabled = if (yearly) month.year < stats.currentMonth.year else month < stats.currentMonth,
                ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, if (yearly) "Další rok" else "Další měsíc") }
            }
            val total = remember(stats, yearly, month) { if (yearly) stats.year(month.year) else stats.month(month) }
            val planned = remember(stats, yearly, month) { if (yearly) stats.plannedYear(month.year) else stats.plannedMonth(month) }
            val groups = remember(stats, total) { stats.groups(total) }
            val months = remember(stats, yearly, month) {
                if (yearly) stats.months(month.year).reversed().map { it to stats.month(it) } else emptyList()
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
                item { Summary(total, planned) }
                if (groups.isNotEmpty()) {
                    item { Heading("Druhy úkonů") }
                    items(groups, key = { it.group.name }) { GroupRows(it) }
                }
                if (months.isNotEmpty()) {
                    item { Heading("Po měsících") }
                    items(months, key = { it.first.toString() }) { (m, t) ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                onMonth(m)
                                onYearly(false)
                            }.padding(vertical = 12.dp),
                        ) {
                            Text(m.monthLabel(), Modifier.weight(1f))
                            Text(
                                visitsLabel(t.visits),
                                Modifier.padding(end = 16.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(formatMinutes(t.minutes))
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

private fun visitsLabel(n: Int) = when (n) {
    1 -> "1 návštěva"
    in 2..4 -> "$n návštěvy"
    else -> "$n návštěv"
}

@Composable
private fun Summary(t: StatTotals, planned: StatTotals) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(formatMinutes(t.minutes), style = MaterialTheme.typography.headlineMedium)
        Text("na klientech, i s působením", color = quiet)
        if (t.visits > 0) {
            // U starého kalendáře se neví, pak řádek chybí.
            t.workMinutes?.let { Text("Práce bez působení: ${formatMinutes(it)}") }
            Text("Návštěv: ${t.visits} · různých klientů: ${t.clients}")
        }
        if (planned.visits > 0) {
            Text("Ještě objednáno: ${visitsLabel(planned.visits)}, ${formatMinutes(planned.minutes)}", color = quiet)
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, Modifier.padding(top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

/** Druh s počtem a pod ním jednotlivé úkony, když nejde jen o jeden stejného jména. */
@Composable
private fun GroupRows(g: GroupCount) {
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(g.group.label, Modifier.weight(1f))
            Text("${g.count}×")
        }
        if (g.services.size > 1 || g.services.single().name != g.group.label) {
            g.services.forEach { s ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp)) {
                    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
                    Text(s.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = quiet)
                    Text("${s.count}×", style = MaterialTheme.typography.bodyMedium, color = quiet)
                }
            }
        }
    }
    HorizontalDivider()
}
