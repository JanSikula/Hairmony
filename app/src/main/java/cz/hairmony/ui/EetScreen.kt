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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import cz.hairmony.core.EetEnvironment
import cz.hairmony.core.EetOverview
import cz.hairmony.core.EetSale
import cz.hairmony.core.EetSigner
import cz.hairmony.core.EetTotal
import cz.hairmony.core.Money
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth

/** Přehled tržeb za den nebo měsíc, tržba bez termínu a export pro účetní. */
@Composable
fun EetScreen(onBack: () -> Unit) {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val profile by container.eetStore.flow.collectAsState()
    var monthly by rememberSaveable { mutableStateOf(false) }
    var day by rememberSaveable { mutableStateOf(LocalDate.now()) }
    val month = YearMonth.from(day)
    val from = if (monthly) month.atDay(1) else day
    val to = if (monthly) month.plusMonths(1).atDay(1) else day.plusDays(1)
    val sales by remember(from, to, profile.environment) {
        fun LocalDate.seconds() = atStartOfDay(EetSigner.ZONE).toEpochSecond()
        container.db.eet().between(profile.environment.id, from.seconds(), to.seconds()).map { rows -> rows.map { it.toSale() } }
    }.collectAsState(initial = null)
    val names by produceState(emptyMap<String, String>(), sales) {
        val uids = sales.orEmpty().mapNotNull { it.appointmentUid }.toSet()
        value = withContext(Dispatchers.IO) {
            uids.chunked(500).flatMap { container.db.appointments().names(it) }.associate { it.uid to it.clientName }
        }
    }
    var adding by rememberSaveable { mutableStateOf(false) }
    var shown by rememberSaveable { mutableStateOf<String?>(null) }

    val context = LocalContext.current
    val job = rememberDataJob()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val list = sales.orEmpty()
        if (uri != null) job.run {
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("Soubor nejde zapsat")
            out.use { it.write(EetOverview.csv(list).toByteArray()) }
            "Tabulka je uložená (záznamů: ${list.size}). Otevřete ji v Excelu nebo pošlete účetní."
        }
    }

    EetOverviewContent(
        environment = profile.environment,
        monthly = monthly,
        day = day,
        sales = sales,
        names = names,
        onMonthly = { monthly = it },
        onDay = { day = it },
        onAdd = { adding = true },
        onSale = { shown = it.uid },
        onExport = {
            val test = if (profile.environment == EetEnvironment.TEST) "TEST-" else ""
            export.launch("trzby-$test${if (monthly) month else day}.csv")
        },
        onBack = onBack,
    )
    if (adding) {
        SaleDialog("Tržba bez termínu", amount = null, label = "Kadeřnické služby", appointmentUid = null, onDismiss = { adding = false }) {
            adding = false
            shown = it.uid
        }
    }
    shown?.let { SaleDetailDialog(it) { shown = null } }
}

/** Vzhled přehledu tržeb, bez vazby na data. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EetOverviewContent(
    environment: EetEnvironment,
    monthly: Boolean,
    day: LocalDate,
    /** null = ještě se načítá. */
    sales: List<EetSale>?,
    names: Map<String, String>,
    onMonthly: (Boolean) -> Unit,
    onDay: (LocalDate) -> Unit,
    onAdd: () -> Unit,
    onSale: (EetSale) -> Unit,
    onExport: () -> Unit,
    onBack: () -> Unit,
) {
    val month = YearMonth.from(day)
    fun move(step: Long) = onDay(if (monthly) month.plusMonths(step).atDay(1) else day.plusDays(step))
    SettingsScaffold(
        "Tržby",
        onBack,
        actions = { TextButton(enabled = !sales.isNullOrEmpty(), onClick = onExport) { Text("Export") } },
        floatingButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Tržba bez termínu") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (environment == EetEnvironment.TEST) {
                Text(
                    "TESTOVACÍ PROVOZ – tržby se neevidují doopravdy",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!monthly, { onMonthly(false) }, { Text("Den") }, colors = blueChipColors())
                FilterChip(monthly, { onMonthly(true) }, { Text("Měsíc") }, colors = blueChipColors())
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { move(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Předchozí") }
                Text(
                    if (monthly) month.monthLabel() else "${day.headerLabel()} ${day.year}",
                    Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium,
                )
                IconButton(onClick = { move(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Další") }
            }
            if (sales != null) {
                TotalRow(EetOverview.total(sales))
                HorizontalDivider()
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                    if (monthly) {
                        items(EetOverview.byDay(sales, month).reversed(), key = { it.first.toString() }) { (date, total) ->
                            ListItem(
                                headlineContent = { Text("${date.dayOfWeek.longCz} ${date.shortDate()}") },
                                supportingContent = { Text(total.counts()) },
                                trailingContent = { Text(Money.format(total.total), style = MaterialTheme.typography.titleMedium) },
                                modifier = Modifier.clickable {
                                    onDay(date)
                                    onMonthly(false)
                                },
                            )
                            HorizontalDivider()
                        }
                    } else {
                        items(sales, key = { it.uid }) { s ->
                            SaleRow(s, s.appointmentUid?.let { names[it] }) { onSale(s) }
                            HorizontalDivider()
                        }
                    }
                    if (sales.isEmpty()) item { Text("Žádné tržby", Modifier.padding(16.dp)) }
                }
            }
        }
    }
}

private fun EetTotal.counts(): String = listOfNotNull(
    "tržeb: $sales",
    if (stornos > 0) "storen: $stornos" else null,
    if (unsent > 0) "neodesláno: $unsent" else null,
).joinToString(" · ")

@Composable
private fun TotalRow(t: EetTotal) {
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Text(Money.format(t.total), style = MaterialTheme.typography.headlineMedium)
        Text(t.counts(), color = if (t.unsent > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        if (t.stornos > 0) {
            Text("přijato ${Money.format(t.income)}, vráceno ${Money.format(-t.returned)}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SaleRow(s: EetSale, client: String?, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(client ?: s.label) },
        supportingContent = {
            Column {
                if (client != null) Text(s.label)
                Text(
                    "${s.time.time()} · " + when {
                        s.sent -> "zaevidováno"
                        s.rejected -> "odmítnuto, potřebuje opravit"
                        else -> "čeká na odeslání"
                    },
                    color = if (s.sent) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
            }
        },
        overlineContent = if (s.stornoOf != null) ({ Text("STORNO") }) else null,
        trailingContent = { Text(Money.format(s.data.amount), style = MaterialTheme.typography.titleMedium) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}
