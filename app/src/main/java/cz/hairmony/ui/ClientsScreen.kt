package cz.hairmony.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.hairmony.HairmonyApp
import cz.hairmony.core.ChemKeys
import cz.hairmony.core.ChemRow
import cz.hairmony.core.HistoryBuilder
import cz.hairmony.core.formatMinutes
import cz.hairmony.data.Appointment
import cz.hairmony.data.Client
import cz.hairmony.data.ClientDeletePlan
import cz.hairmony.data.ClientNote
import cz.hairmony.data.ClientSummary
import cz.hairmony.data.HistoryVisit
import cz.hairmony.data.decodeItems
import cz.hairmony.data.keyToDateTime
import cz.hairmony.data.toKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** „7. 12. 2026“ */
fun LocalDate.fullDate(): String = "$dayOfMonth. $monthValue. $year"

/** Seznam klientek z kartotéky, s hledáním. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClientsScreen(onBack: () -> Unit, onOpen: (Long) -> Unit, onSettings: () -> Unit) {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val nowKey = remember { LocalDateTime.now().toKey() }
    val all by remember { container.history.dao.summaries(nowKey) }.collectAsState(initial = null)
    val deleted by remember { container.history.dao.deletedSummaries(nowKey) }.collectAsState(initial = emptyList())
    var query by rememberSaveable { mutableStateOf("") }
    var showDeleted by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Klienti") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zpět") }
                },
            )
        },
    ) { padding ->
        val list = all
        val q = HistoryBuilder.norm(query.trim())
        fun matches(c: ClientSummary) =
            q.isEmpty() || HistoryBuilder.norm(c.name).contains(q) || c.phone.filter(Char::isDigit).contains(q.filter(Char::isDigit).ifEmpty { "-" })
        val filtered = list.orEmpty().filter(::matches)
        val filteredDeleted = deleted.filter(::matches)
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Hledat jméno nebo telefon") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            // Při psaní do hledání se karta s hovory schová, ať je místo na výsledky.
            if (query.isBlank()) {
                item(key = "hovory") { ClientCalls(onOpen) }
            }
            if (list != null && list.isEmpty()) {
                item {
                    Column {
                        Text("Kartotéka je zatím prázdná.", modifier = Modifier.padding(top = 16.dp))
                        Text(
                            "Historii načtete v Nastavení → Historie klientek ze souborů exportovaných " +
                                "z Google Kalendáře a Google Kontaktů.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = onSettings) { Text("Otevřít nastavení") }
                    }
                }
            } else if (list != null) {
                item {
                    Text(
                        "${filtered.size} z ${list.size} klientů",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            items(filtered.take(300), key = { it.id }) { c ->
                ClientRow(c) { onOpen(c.id) }
            }
            if (filtered.size > 300) {
                item { Text("Zobrazeno prvních 300, upřesněte hledání.", style = MaterialTheme.typography.bodySmall) }
            }
            if (filteredDeleted.isNotEmpty()) {
                item(key = "smazani") {
                    TextButton(onClick = { showDeleted = !showDeleted }) {
                        Text(if (showDeleted) "Skrýt smazané klienty" else "Smazaní klienti (${filteredDeleted.size})")
                    }
                }
                if (showDeleted) items(filteredDeleted, key = { it.id }) { c -> ClientRow(c) { onOpen(c.id) } }
            }
        }
    }
}

@Composable
private fun ClientRow(c: ClientSummary, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(12.dp)) {
            Text(c.name, fontWeight = FontWeight.SemiBold)
            val last = c.lastKey?.let { keyToDateTime(it).toLocalDate().fullDate() }
            Text(
                listOfNotNull(
                    c.phone.ifBlank { null },
                    if (c.visits > 0) "${c.visits}× návštěva" else "bez návštěvy v kalendáři",
                    last?.let { "naposledy $it" + (c.lastLabel?.let { l -> " ($l)" } ?: "") },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
            )
            if (!c.fromContact) {
                Text("jen z kalendáře, bez kontaktu", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

private data class ClientDetail(
    val client: Client,
    val visits: List<HistoryVisit>,
    val notes: List<ClientNote>,
    val appointments: List<Appointment>,
    /** Chemie podle začátku návštěvy ([toKey]). */
    val chemistry: Map<Long, List<ChemRow>>,
) {
    fun chemistryAt(start: LocalDateTime): List<ChemRow> = chemistry[start.toKey()].orEmpty()

    fun target(a: Appointment) =
        ChemTarget.of(a.phone, client.name, a.start, a.servicesLabel, decodeItems(a.items).map { it.serviceId }, null)

    fun target(v: HistoryVisit) = ChemTarget.of(
        client.phone, client.name, v.start, v.servicesLabel, v.serviceIds.split(',').filter { it.isNotBlank() }, v.recipe,
    )
}

/** Karta klientky: návštěvy z kalendáře, receptury z kontaktu a termíny z aplikace. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClientDetailScreen(
    clientId: Long,
    onBack: () -> Unit,
    onChemistry: (ChemTarget) -> Unit,
    onEdit: (Appointment) -> Unit,
    onPay: (Appointment) -> Unit,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as HairmonyApp).container
    var detail by remember { mutableStateOf<ClientDetail?>(null) }
    var selected by remember { mutableStateOf<Appointment?>(null) }
    var selectedVisit by remember { mutableStateOf<HistoryVisit?>(null) }
    var deletePlan by remember { mutableStateOf<ClientDeletePlan?>(null) }
    val scope = rememberCoroutineScope()
    // Po zrušení termínu se karta načte znovu.
    var reloads by remember { mutableIntStateOf(0) }
    LaunchedEffect(clientId, reloads) {
        detail = withContext(Dispatchers.IO) {
            val dao = container.history.dao
            val c = dao.byId(clientId) ?: return@withContext null
            ClientDetail(
                client = c,
                visits = dao.visits(clientId),
                notes = dao.notes(clientId),
                appointments = container.clientCards.appointmentsOf(c),
                chemistry = container.db.chemistry().all()
                    .filter { it.clientKey == ChemKeys.clientKey(c.phone, c.name) }
                    .groupBy { it.startKey }
                    .mapValues { (_, rows) -> rows.map { it.toCore() } },
            )
        }
    }
    val today = remember { LocalDate.now() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(detail?.client?.name ?: "Klientka") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zpět") }
                },
                actions = {
                    detail?.client?.takeIf { it.deletedAt == null }?.let { c ->
                        IconButton(onClick = {
                            scope.launch { deletePlan = withContext(Dispatchers.IO) { container.clientCards.deletePlan(c) } }
                        }) { Icon(Icons.Default.Delete, contentDescription = "Smazat klienta") }
                    }
                },
            )
        },
    ) { padding ->
        val d = detail ?: return@Scaffold
        val past = d.visits.filter { it.start.toLocalDate() <= today }
        val future = d.visits.filter { it.start.toLocalDate() > today }
        // Receptury, které už jsou u návštěvy, se v poznámkách znovu neukazují.
        val shownRecipes = d.visits.mapNotNull { it.recipe }.toSet()
        val otherNotes = d.notes.filter { it.text.isNotBlank() && it.text !in shownRecipes }

        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    d.client.deletedAt?.let { at ->
                        val day = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
                        Text("Klient je od ${day.fullDate()} smazaný z kartotéky, historie zůstává.", color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = {
                            scope.launch {
                                withContext(NonCancellable + Dispatchers.IO) { container.clientCards.restore(d.client.id) }
                                reloads++
                            }
                        }) { Text("Vrátit do kartotéky") }
                    }
                    if (d.client.phone.isNotBlank()) {
                        TextButton(onClick = {
                            runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${d.client.phone}"))) }
                        }) { Text(d.client.phone) }
                    }
                    if (past.isNotEmpty()) {
                        val counts = past.groupingBy { it.servicesLabel }.eachCount().entries.sortedByDescending { it.value }.take(3)
                        Text(
                            "${past.size}× v salonu od ${past.last().start.toLocalDate().fullDate()}. " +
                                "Nejčastěji: " + counts.joinToString(", ") { "${it.key.lowercase()} (${it.value}×)" },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        intervalText(past)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                    if (!d.client.fromContact) {
                        Text(
                            "Jméno je jen z kalendáře, k návštěvám se nenašel jednoznačný kontakt.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                }
            }
            if (d.appointments.isNotEmpty() || future.isNotEmpty()) {
                item { Section("Naplánováno") }
                items(d.appointments.filter { it.start.toLocalDate() >= today }, key = { "a${it.id}" }) { a ->
                    VisitCard(a.start, a.durationMin, a.servicesLabel, a.note.ifBlank { null }, null, d.chemistryAt(a.start), planned = true) {
                        selected = a
                    }
                }
                items(future, key = { "f${it.id}" }) { v ->
                    VisitCard(v.start, v.durationMin, v.servicesLabel, null, v.title.ifBlank { null }, d.chemistryAt(v.start), planned = true) { selectedVisit = v }
                }
            }
            val pastAppointments = d.appointments.filter { it.start.toLocalDate() < today }
            if (past.isNotEmpty() || pastAppointments.isNotEmpty()) {
                item { Section("Historie návštěv") }
                items(pastAppointments, key = { "p${it.id}" }) { a ->
                    VisitCard(a.start, a.durationMin, a.servicesLabel, a.note.ifBlank { null }, null, d.chemistryAt(a.start)) {
                        onChemistry(d.target(a))
                    }
                }
                items(past, key = { "v${it.id}" }) { v ->
                    VisitCard(v.start, v.durationMin, v.servicesLabel, v.recipe, v.title.ifBlank { null }, d.chemistryAt(v.start)) { onChemistry(d.target(v)) }
                }
            }
            if (otherNotes.isNotEmpty()) {
                item { Section("Další poznámky z kontaktu") }
                items(otherNotes, key = { "n${it.id}" }) { n ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            n.date?.let { Text(it.fullDate(), fontWeight = FontWeight.SemiBold) }
                            Text(n.text, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }

    // Stejné okno jako po klepnutí na termín v přehledu.
    selected?.let { a ->
        AppointmentDialog(
            a,
            onChemistry = onChemistry,
            onEdit = onEdit,
            onPay = onPay,
            onDismiss = { selected = null },
            onCancelled = { reloads++ },
        )
    }

    val client = detail?.client
    val plan = deletePlan
    if (client != null && plan != null) {
        ConfirmDialog(
            title = "Smazat klienta ${client.name}?",
            text = deleteText(plan),
            confirm = "Smazat",
            onDismiss = { deletePlan = null },
        ) {
            scope.launch {
                // I když se obrazovka mezitím zavře, smazání i zrušení termínů musí proběhnout celé.
                val error = withContext(NonCancellable + Dispatchers.IO) { runCatching { container.clientCards.delete(client.id) }.exceptionOrNull() }
                Toast.makeText(context, if (error == null) "Klient smazaný" else "Smazání se nepovedlo: ${error.message}", Toast.LENGTH_LONG).show()
                if (error == null) onBack()
            }
        }
    }

    // Naplánovaná návštěva z importu, která ještě není termínem aplikace: SMS, úprava ani zrušení u ní nejdou.
    selectedVisit?.let { v ->
        AlertDialog(
            onDismissRequest = { selectedVisit = null },
            title = { Text(detail?.client?.name ?: "") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${v.start.toLocalDate().dayLabel()} ${v.start.time()} · ${formatMinutes(v.durationMin)}")
                    Text(v.servicesLabel)
                    Text(
                        "Termín je jen v načtené historii ze starého kalendáře. SMS, úprava a zrušení půjdou, " +
                            "až ho převezmete v Nastavení → Historie klientek.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    selectedVisit = null
                    detail?.let { onChemistry(it.target(v)) }
                }) { Text("Chemie") }
                TextButton(onClick = { selectedVisit = null }) { Text("Zavřít") }
            },
        )
    }
}

/** Co smazání udělá, vypsané před potvrzením. */
private fun deleteText(p: ClientDeletePlan): String = buildString {
    appendLine("Karta zmizí ze seznamu a nebude se nabízet u nových termínů. Provedené návštěvy, chemie a tržby zůstanou uložené.")
    val cancelled = p.cancelled.map { it.start to it.servicesLabel } + p.cancelledVisits.map { it.start to it.servicesLabel }
    fun row(start: LocalDateTime, label: String) = "• ${start.toLocalDate().fullDate()} ${start.time()} $label"
    if (cancelled.isNotEmpty()) {
        appendLine()
        appendLine("Zruší se i budoucí termíny a jejich SMS připomínky:")
        cancelled.sortedBy { it.first }.forEach { (start, label) -> appendLine(row(start, label)) }
    }
    if (p.kept.isNotEmpty()) {
        appendLine()
        appendLine("Na stejné číslo zůstanou objednané:")
        p.kept.forEach { appendLine(row(it.start, "${it.clientName}, ${it.servicesLabel}")) }
    }
    appendLine()
    append("Kontakt v Google kontaktech zůstane, případně ho smažte tam. Klienta jde vrátit dole v seznamu klientů, zrušené termíny ne.")
}

@Composable
private fun Section(title: String) {
    Column(Modifier.padding(top = 12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        HorizontalDivider(Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun VisitCard(
    start: LocalDateTime,
    durationMin: Int,
    label: String,
    recipe: String?,
    title: String?,
    chemistry: List<ChemRow>,
    /** Naplánovaný termín je modrý jako termíny v přehledu. */
    planned: Boolean = false,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = when {
            planned -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            recipe != null -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            else -> CardDefaults.cardColors()
        },
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                // Návštěva jen z poznámky kontaktu nemá čas ani délku.
                if (durationMin == 0 && start.toLocalTime() == java.time.LocalTime.MIDNIGHT) {
                    "${start.toLocalDate().dayOfWeek.shortCz} ${start.toLocalDate().fullDate()}"
                } else {
                    "${start.toLocalDate().dayOfWeek.shortCz} ${start.toLocalDate().fullDate()} ${start.time()} · ${formatMinutes(durationMin)}"
                },
                style = MaterialTheme.typography.bodySmall,
            )
            Text(label, fontWeight = FontWeight.SemiBold)
            recipe?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (chemistry.isNotEmpty()) {
                Text("Chemie", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
                chemistry.forEach { Text("${it.type.label}: ${it.describe()}", style = MaterialTheme.typography.bodyMedium) }
            }
            title?.let {
                Text(
                    "V kalendáři: $it",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (planned) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}

/** „Chodí zhruba každých 6 týdnů“ z posledních návštěv. */
private fun intervalText(past: List<HistoryVisit>): String? {
    val days = past.take(8).map { it.start.toLocalDate().toEpochDay() }.distinct()
    if (days.size < 3) return null
    val gaps = days.zipWithNext { a, b -> a - b }.sorted()
    val median = gaps[gaps.size / 2]
    return if (median < 14) "Chodí zhruba každých $median dní." else "Chodí zhruba každých ${(median + 3) / 7} týdnů."
}
