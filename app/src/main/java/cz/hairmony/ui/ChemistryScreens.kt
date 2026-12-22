package cz.hairmony.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cz.hairmony.AppContainer
import cz.hairmony.HairmonyApp
import cz.hairmony.core.ChemKeys
import cz.hairmony.core.ChemPaging
import cz.hairmony.core.ChemPeriod
import cz.hairmony.core.ChemPlan
import cz.hairmony.core.ChemRow
import cz.hairmony.core.ChemType
import cz.hairmony.core.ChemistryPlanner
import cz.hairmony.core.PlannedVisit
import cz.hairmony.core.Weeks
import cz.hairmony.data.decodeItems
import cz.hairmony.data.keyToDateTime
import cz.hairmony.data.toKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime

/** Návštěva, ke které se zapisuje chemie. */
data class ChemTarget(
    val clientKey: String,
    val startKey: Long,
    val clientName: String,
    val servicesLabel: String,
    /** Druh chemie podle úkonů (pro nový řádek). */
    val defaultType: String,
    /** Receptura z poznámky kontaktu ke stejnému dni, pro opsání. */
    val recipe: String?,
) {
    val start: LocalDateTime get() = keyToDateTime(startKey)

    companion object {
        fun of(phone: String, name: String, start: LocalDateTime, servicesLabel: String, serviceIds: List<String>, recipe: String?) =
            ChemTarget(
                clientKey = ChemKeys.clientKey(phone, name),
                startKey = start.toKey(),
                clientName = name,
                servicesLabel = servicesLabel,
                defaultType = (ChemType.forServices(serviceIds).firstOrNull() ?: ChemType.BARVA).id,
                recipe = recipe,
            )

        val Saver = listSaver<ChemTarget?, Any?>(
            save = { t -> if (t == null) emptyList() else listOf(t.clientKey, t.startKey, t.clientName, t.servicesLabel, t.defaultType, t.recipe) },
            restore = { l ->
                if (l.isEmpty()) null
                else ChemTarget(l[0] as String, l[1] as Long, l[2] as String, l[3] as String, l[4] as String, l[5] as String?)
            },
        )
    }
}

/** Rozepsaný řádek ve formuláři (texty tak, jak je kadeřnice píše). */
private class RowState(
    code: String = "",
    amount: String = "",
    minutes: String = "",
    type: ChemType,
    oxPct: String = "",
    oxG: String = "",
    note: String = "",
) {
    var code by mutableStateOf(code)
    var amount by mutableStateOf(amount)
    var minutes by mutableStateOf(minutes)
    var type by mutableStateOf(type)
    var oxPct by mutableStateOf(oxPct)
    var oxG by mutableStateOf(oxG)
    var note by mutableStateOf(note)
    var showErrors by mutableStateOf(false)

    val isBlank get() = listOf(code, amount, minutes, oxPct, oxG, note).all { it.isBlank() }
    val codeError get() = code.isBlank()
    val amountError get() = parseNum(amount)?.let { it < 0 } ?: true
    val minutesError get() = minutes.isNotBlank() && parseNum(minutes) == null
    val oxPctError get() = oxPct.isNotBlank() && parseNum(oxPct) == null
    val oxGError get() = oxG.isNotBlank() && parseNum(oxG) == null
    val hasError get() = codeError || amountError || minutesError || oxPctError || oxGError

    fun toRow() = ChemRow(
        code = code.trim(),
        amountG = parseNum(amount)!!,
        type = type,
        minutes = parseNum(minutes)?.toInt(),
        oxidantPct = parseNum(oxPct),
        oxidantG = parseNum(oxG),
        note = note.trim(),
    )

    companion object {
        fun of(r: ChemRow) = RowState(
            r.code, fmt(r.amountG), r.minutes?.toString().orEmpty(), r.type,
            r.oxidantPct?.let(::fmt).orEmpty(), r.oxidantG?.let(::fmt).orEmpty(), r.note,
        )
    }
}

private fun parseNum(s: String): Double? = s.trim().replace(',', '.').takeIf { it.isNotEmpty() }?.toDoubleOrNull()

/** „20“, „7,5“ */
fun fmt(d: Double): String = if (d == Math.floor(d)) d.toLong().toString() else "%.1f".format(d).replace('.', ',')

/** „6/00 20 g · ox. 6 % 30 g · 35 min“ */
fun ChemRow.describe(): String = buildString {
    append(code)
    if (amountG > 0) append(" ${fmt(amountG)} g")
    if (oxidantPct != null || oxidantG != null) {
        append(" · ox.")
        oxidantPct?.let { append(" ${fmt(it)} %") }
        oxidantG?.let { append(" ${fmt(it)} g") }
    }
    minutes?.let { append(" · $it min") }
    if (note.isNotBlank()) append(" · $note")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChemistryEditScreen(target: ChemTarget, onBack: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as HairmonyApp).container
    val dao = container.db.chemistry()
    val scope = rememberCoroutineScope()
    val defaultType = ChemType.fromId(target.defaultType) ?: ChemType.BARVA
    val rows = remember { mutableStateListOf<RowState>() }
    var loaded by remember { mutableStateOf(false) }
    // Chemie z minulé návštěvy, aby šla převzít jedním klepnutím.
    var previous by remember { mutableStateOf<Pair<LocalDate, List<ChemRow>>?>(null) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(target) {
        val (current, prev) = withContext(Dispatchers.IO) {
            val cur = dao.forVisit(target.clientKey, target.startKey).map { it.toCore() }
            val last = dao.all().filter { it.clientKey == target.clientKey && it.startKey < target.startKey }
                .groupBy { it.startKey }.maxByOrNull { it.key }
                ?.let { (k, list) -> keyToDateTime(k).toLocalDate() to list.map { it.toCore() } }
            cur to last
        }
        rows.clear()
        rows += current.map(RowState::of)
        if (rows.isEmpty()) rows += RowState(type = defaultType)
        previous = prev
        loaded = true
    }

    fun save() {
        val filled = rows.filterNot { it.isBlank }
        filled.forEach { it.showErrors = true }
        if (filled.any { it.hasError }) return
        saving = true
        scope.launch {
            withContext(Dispatchers.IO) { dao.replaceVisit(target.clientKey, target.startKey, filled.map { it.toRow() }) }
            saving = false
            onBack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Chemie") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zpět") }
                },
                actions = { TextButton(enabled = loaded && !saving, onClick = ::save) { Text("Uložit") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { rows += RowState(type = rows.lastOrNull()?.type ?: defaultType) },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Řádek") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(target.clientName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${target.start.toLocalDate().dayLabel()} ${target.start.toLocalDate().year} ${target.start.time()} · ${target.servicesLabel}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    target.recipe?.let {
                        Text("Poznámka v kontaktu: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                    }
                }
            }
            previous?.let { (day, list) ->
                item {
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Minule ${day.fullDate()}", style = MaterialTheme.typography.labelMedium)
                                list.forEach { r ->
                                    Text("${r.type.label}: ${r.describe()}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            TextButton(onClick = {
                                rows.clear()
                                rows += list.map(RowState::of)
                            }) { Text("Převzít") }
                        }
                    }
                }
            }
            itemsIndexed(rows, key = { _, r -> System.identityHashCode(r) }) { i, r ->
                ChemRowCard(i + 1, r, onDelete = { rows.remove(r) })
            }
        }
    }
}

@Composable
private fun ChemRowCard(n: Int, r: RowState, onDelete: () -> Unit) {
    val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    val small = MaterialTheme.typography.bodyMedium
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$n.", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 6.dp))
                ChemType.entries.forEach { t ->
                    FilterChip(
                        selected = r.type == t,
                        onClick = { r.type = t },
                        label = { Text(t.label, style = MaterialTheme.typography.labelMedium) },
                        modifier = Modifier.padding(end = 4.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = "Smazat řádek") }
            }
            // Pět polí vedle sebe: barva, množství, čas, oxidant %, oxidant g.
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SmallField(r.code, { r.code = it }, "Barva*", r.showErrors && r.codeError, null, small, Modifier.weight(1.4f))
                SmallField(r.amount, { r.amount = it }, "g*", r.showErrors && r.amountError, decimal, small, Modifier.weight(1f))
                SmallField(
                    r.minutes, { r.minutes = it }, "min", r.showErrors && r.minutesError,
                    KeyboardOptions(keyboardType = KeyboardType.Number), small, Modifier.weight(1f),
                )
                SmallField(r.oxPct, { r.oxPct = it }, "ox %", r.showErrors && r.oxPctError, decimal, small, Modifier.weight(1f))
                SmallField(r.oxG, { r.oxG = it }, "ox g", r.showErrors && r.oxGError, decimal, small, Modifier.weight(1f))
            }
            SmallField(r.note, { r.note = it }, "Poznámka", false, null, small, Modifier.fillMaxWidth())
            if (r.showErrors && r.hasError) {
                Text("Vyplňte barvu a množství (číslo).", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun SmallField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    isError: Boolean,
    keyboard: KeyboardOptions?,
    style: androidx.compose.ui.text.TextStyle,
    modifier: Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        singleLine = true,
        isError = isError,
        textStyle = style,
        keyboardOptions = keyboard ?: KeyboardOptions.Default,
        modifier = modifier,
    )
}

/** Plán jednoho období a k jeho termínům úkony s recepturou, aby šlo otevřít zápis chemie. */
class ChemPage(val plan: ChemPlan, val targets: Map<Pair<String, LocalDateTime>, ChemTarget>)

/**
 * Stav přehledu chemie. Drží ho hlavní obrazovka aplikace, aby po návratu ze zápisu chemie zůstalo
 * zobrazené období i odscrollování. Stránky období určuje [ChemPaging].
 */
class ChemPlanState(pagingState: MutableState<ChemPaging>, val pager: PagerState) {
    var paging by pagingState
        private set
    val pages = mutableStateMapOf<Int, ChemPage>()
    private val listStates = HashMap<Int, LazyListState>()

    fun listState(page: Int): LazyListState = listStates.getOrPut(page) { LazyListState() }

    /** Změní délku období, začátek zůstane. */
    fun show(period: ChemPeriod) {
        if (period != paging.period) paging = paging.switchTo(period, pager.currentPage)
    }
}

private val pagingSaver = listSaver<ChemPaging, Any>(
    save = { listOf(it.period.name, it.anchor.toEpochDay()) },
    restore = { ChemPaging(ChemPeriod.valueOf(it[0] as String), LocalDate.ofEpochDay(it[1] as Long)) },
)

/** [visit] se změní při každém novém otevření z přehledu: začne se zase příštím týdnem. */
@Composable
fun rememberChemPlanState(visit: Int): ChemPlanState = key(visit) {
    val paging = rememberSaveable(stateSaver = pagingSaver) {
        mutableStateOf(ChemPaging(ChemPeriod.WEEK, LocalDate.now().plusWeeks(1)))
    }
    key(paging.value) {
        val current = paging.value
        val pager = rememberPagerState(initialPage = current.initialPage) { current.count }
        remember(pager) { ChemPlanState(paging, pager) }
    }
}

/** Naplánovaná chemie na týden nebo 1 až 3 měsíce, výchozí je příští týden. Listuje se přetažením nebo šipkami. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChemistryPlanScreen(state: ChemPlanState, onBack: () -> Unit, onOpen: (ChemTarget) -> Unit) {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val scope = rememberCoroutineScope()
    val pager = state.pager
    val page = pager.currentPage
    val paging = state.paging
    val weekly = paging.period == ChemPeriod.WEEK

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Chemie na období") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zpět") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChemPeriod.entries.forEach { p ->
                    FilterChip(
                        selected = p == paging.period,
                        onClick = { state.show(p) },
                        label = { Text(p.label) },
                        colors = blueChipColors(),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                IconButton(onClick = { scope.launch { pager.animateScrollToPage(page - 1) } }, enabled = page > 0) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = if (weekly) "Předchozí týden" else "Předchozí období")
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        when {
                            !weekly -> paging.period.label
                            page - Weeks.pageOf(LocalDate.now()) == 1 -> "Příští týden"
                            page == Weeks.pageOf(LocalDate.now()) -> "Tento týden"
                            else -> "Týden"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(periodLabel(paging.from(page), paging.until(page).minusDays(1)), style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { scope.launch { pager.animateScrollToPage(page + 1) } }, enabled = page < paging.count - 1) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = if (weekly) "Další týden" else "Další období")
                }
            }
            // Sousední období se načtou dopředu, aby byla při přetažení hned vidět.
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.Top,
                beyondViewportPageCount = 1,
            ) { p ->
                // Dřív načtené období se ukáže hned a na pozadí obnoví (po zápisu chemie).
                LaunchedEffect(state, p) {
                    state.pages[p] = withContext(Dispatchers.IO) { loadChemPage(container, paging.from(p), paging.until(p)) }
                }
                ChemPlanPage(state.pages[p], state.listState(p), onOpen)
            }
        }
    }
}

/** Termíny s chemií od [from] do dne před [until]. */
private suspend fun loadChemPage(container: AppContainer, from: LocalDate, until: LocalDate): ChemPage {
    val fromKey = from.atStartOfDay().toKey()
    val toKey = until.atStartOfDay().toKey()
    val planned = mutableListOf<Pair<PlannedVisit, ChemTarget>>()
    container.db.appointments().inRange(fromKey, toKey).forEach { a ->
        val ids = decodeItems(a.items).map { it.serviceId }
        val tg = ChemTarget.of(a.phone, a.clientName, a.start, a.servicesLabel, ids, null)
        planned += PlannedVisit(tg.clientKey, a.clientName, a.start, ids, a.servicesLabel) to tg
    }
    // Termíny z kartotéky, které ještě nejsou převzaté do aplikace.
    val clients = container.history.dao
    clients.futureVisits(fromKey).filter { it.startKey < toKey }.forEach { v ->
        val c = clients.byId(v.clientId) ?: return@forEach
        val ids = v.serviceIds.split(',').filter { it.isNotBlank() }
        val tg = ChemTarget.of(c.phone, c.name, v.start, v.servicesLabel, ids, v.recipe)
        planned += PlannedVisit(tg.clientKey, c.name, v.start, ids, v.servicesLabel) to tg
    }
    val plan = ChemistryPlanner.plan(planned.map { it.first }, container.db.chemistry().allVisits())
    return ChemPage(plan, planned.associate { (pv, tg) -> (pv.clientKey to pv.start) to tg })
}

@Composable
private fun ChemPlanPage(page: ChemPage?, listState: LazyListState, onOpen: (ChemTarget) -> Unit) {
    if (page == null || page.plan.lines.isEmpty()) {
        Text(
            if (page == null) "Načítám…" else "V tomto období nejsou objednané úkony s chemií (barvení, melír, trvalá).",
            modifier = Modifier.fillMaxSize().padding(16.dp),
        )
        return
    }
    val p = page.plan
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { PlanSection("Celkem podle kódu") }
        if (p.totals.isEmpty()) item { Text("Zatím u žádné klientky není zapsaná chemie.", style = MaterialTheme.typography.bodyMedium) }
        ChemType.entries.forEach { type ->
            val list = p.totals.filter { it.type == type }
            if (list.isNotEmpty()) {
                item { Text(type.label.replaceFirstChar { it.uppercase() }, fontWeight = FontWeight.SemiBold) }
                items(list, key = { "t${type.id}${it.code}" }) { t ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(t.code, Modifier.weight(1f))
                        Text("${fmt(t.amountG)} g", fontWeight = FontWeight.SemiBold)
                        Text(" (${t.clients}×)", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 4.dp))
                    }
                }
            }
        }
        if (p.oxidants.isNotEmpty()) {
            item { Text("Oxidant", fontWeight = FontWeight.SemiBold) }
            items(p.oxidants, key = { "o${it.pct}" }) { o ->
                Row(Modifier.fillMaxWidth()) {
                    Text(o.pct?.let { "${fmt(it)} %" } ?: "bez uvedené síly", Modifier.weight(1f))
                    Text(if (o.amountG > 0) "${fmt(o.amountG)} g" else "gramy nezapsané", fontWeight = FontWeight.SemiBold)
                }
            }
        }
        item { PlanSection("Klienti") }
        items(p.lines, key = { "l${it.visit.clientKey}${it.visit.start}${it.type}" }) { l ->
            val tg = page.targets[l.visit.clientKey to l.visit.start]
            Card(
                onClick = { tg?.let(onOpen) },
                modifier = Modifier.fillMaxWidth(),
                colors = if (l.rows.isEmpty()) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                else CardDefaults.cardColors(),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        "${l.visit.start.toLocalDate().dayLabel()} ${l.visit.start.time()} · ${l.visit.servicesLabel}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text("${l.visit.clientName} – ${l.type.label}", fontWeight = FontWeight.SemiBold)
                    if (l.rows.isEmpty()) {
                        Text("Chemie pro ${l.type.label} zatím nezapsaná.", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        l.rows.forEach { Text(it.describe(), style = MaterialTheme.typography.bodyMedium) }
                        l.lastUsed?.let {
                            Text("Naposledy ${it.fullDate()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanSection(title: String) {
    Column(Modifier.padding(top = 12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        HorizontalDivider(Modifier.padding(top = 4.dp))
    }
}
