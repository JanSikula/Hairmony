package cz.hairmony.ui

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import cz.hairmony.HairmonyApp
import cz.hairmony.core.GridCell
import cz.hairmony.core.PhoneType
import cz.hairmony.core.Slot
import cz.hairmony.core.formatMinutes
import cz.hairmony.core.formatPrice
import cz.hairmony.core.startHourChoices
import cz.hairmony.data.Appointment
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SlotsScreen(vm: BookingViewModel, onBack: () -> Unit, onBooked: () -> Unit, onPickClient: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as HairmonyApp).container
    val scope = rememberCoroutineScope()
    val schedule = remember { vm.schedule }
    val partNames = remember {
        // I části dne, které přidala jen výjimka; pořadí podle času.
        (DayOfWeek.entries.flatMap { schedule.week.partsFor(it) } + schedule.exceptions.keys.flatMap { schedule.partsFor(it) })
            .sortedBy { it.range.from }.map { it.name }.distinct()
    }
    val workingDays = remember {
        val today = LocalDate.now()
        DayOfWeek.entries.filter { d ->
            schedule.week.isWorkingDay(d) ||
                schedule.exceptions.any { (date, hours) -> date >= today && date.dayOfWeek == d && hours.isNotEmpty() }
        }
    }

    val startHours = remember {
        val today = LocalDate.now()
        startHourChoices(DayOfWeek.entries.flatMap { schedule.week.hoursFor(it) } + schedule.exceptions.filterKeys { it >= today }.values.flatten())
    }

    var openCell by remember { mutableStateOf<Pair<LocalDate, GridCell>?>(null) }
    var picked by remember { mutableStateOf<Slot?>(null) }
    var booked by remember { mutableStateOf<Appointment?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    val plan = vm.plan.getOrNull()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Vyberte termín") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zpět") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    (if (vm.editing != null || vm.chosenCaller != null) "${vm.clientName} · " else "") + vm.servicesLabel +
                        (plan?.let { " · ${formatMinutes(it.totalMinutes)}" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (container.settings.calendarId < 0) {
                    Text(
                        "Kalendář není vybraný, soukromé události se nezohlední.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                // Filtry: části dne
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    partNames.forEach { name ->
                        FilterChip(
                            selected = name !in vm.hiddenParts,
                            onClick = {
                                vm.hiddenParts = if (name in vm.hiddenParts) vm.hiddenParts - name else vm.hiddenParts + name
                            },
                            label = { Text(name) },
                            colors = blueChipColors(),
                        )
                    }
                }
                // Filtry: dny v týdnu
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    workingDays.forEach { d ->
                        FilterChip(
                            selected = d !in vm.hiddenDays,
                            onClick = { vm.hiddenDays = if (d in vm.hiddenDays) vm.hiddenDays - d else vm.hiddenDays + d },
                            label = { Text(d.shortCz) },
                            colors = blueChipColors(),
                        )
                    }
                }
                // Od kterého dne a od kolika hodin (hodina platí pro každý den)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = vm.fromDate != LocalDate.now(),
                        onClick = { showDatePicker = true },
                        label = { Text("Od ${vm.fromDate.dayLabel()}") },
                        colors = blueChipColors(),
                    )
                    Box {
                        var hoursOpen by remember { mutableStateOf(false) }
                        FilterChip(
                            selected = vm.fromTime != null,
                            onClick = { hoursOpen = true },
                            label = { Text(vm.fromTime?.let { "Od ${it.hour}:00" } ?: "Od hodiny") },
                            trailingIcon = { Icon(Icons.Default.ArrowDropDown, contentDescription = null) },
                            colors = blueChipColors(),
                        )
                        DropdownMenu(expanded = hoursOpen, onDismissRequest = { hoursOpen = false }) {
                            (listOf(null) + startHours).forEach { h ->
                                DropdownMenuItem(
                                    text = { Text(h?.let { "Od ${it.hour}:00" } ?: "Kdykoliv") },
                                    onClick = {
                                        vm.fromTime = h
                                        hoursOpen = false
                                    },
                                )
                            }
                        }
                    }
                    if (vm.fromDate != LocalDate.now()) {
                        TextButton(onClick = {
                            vm.fromDate = LocalDate.now()
                            vm.loadGrid()
                        }) { Text("Od dnes") }
                    }
                }
            }

            when (val g = vm.grid) {
                GridUi.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                is GridUi.Error -> Text(g.message, modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
                is GridUi.Ready -> {
                    val months = vm.months(g.rows)
                    val nearest = vm.nearest(g.rows)
                    // Část dne, která celá skončí před zvolenou hodinou, nemá v mřížce sloupec.
                    val shown = vm.visibleRows(g.rows).flatMap { r -> r.cells.map { it.part.name } }.toSet()
                    val columns = partNames.filter { it !in vm.hiddenParts && (vm.fromTime == null || it in shown) }
                    val pager = rememberPagerState(pageCount = { months.size })
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        vm.keepTimeSlot()?.let { keep ->
                            OutlinedButton(onClick = { picked = keep }, modifier = Modifier.fillMaxWidth()) {
                                Text("Ponechat původní čas ${keep.start.toLocalDate().dayLabel()} ${keep.start.time()}")
                            }
                        }
                        Text("Nejbližší volné", style = MaterialTheme.typography.titleSmall)
                        if (nearest.isEmpty()) Text("Žádný volný termín")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            nearest.forEach { s ->
                                Button(
                                    onClick = { picked = s },
                                    colors = ButtonDefaults.buttonColors(containerColor = ActiveBlue, contentColor = Color.White),
                                ) {
                                    Text("${s.start.toLocalDate().dayLabel()} ${s.start.time()}")
                                }
                            }
                        }
                        // Měsíc: šipky nebo přetažení prstem doleva / doprava.
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            IconButton(
                                onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                                enabled = pager.currentPage > 0,
                            ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Předchozí měsíc") }
                            Text(
                                months.getOrNull(pager.currentPage)?.first?.monthLabel() ?: "",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                                textAlign = TextAlign.Center,
                            )
                            IconButton(
                                onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                                enabled = pager.currentPage < months.size - 1,
                            ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Další měsíc") }
                        }
                        Text(
                            "◐ = vejde se do působení jiné klientky",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // Pevné sloupce podle části dne (dopoledne / odpoledne / večer).
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Spacer(Modifier.width(72.dp))
                            columns.forEach { name ->
                                Text(name, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
                        val rows = months[page].second
                        if (rows.isEmpty()) {
                            Text("V tomto měsíci není žádný den podle filtrů.", modifier = Modifier.padding(16.dp))
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                items(rows, key = { it.date.toString() }) { row ->
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Column(Modifier.width(72.dp)) {
                                            Text(row.date.dayLabel(), fontWeight = FontWeight.Medium)
                                            if (schedule.isChanged(row.date)) {
                                                Text(
                                                    "jiná doba",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                        columns.forEach { name ->
                                            val cell = row.cells.firstOrNull { it.part.name == name }
                                            if (cell != null) {
                                                SlotCell(cell, Modifier.weight(1f)) { openCell = row.date to cell }
                                            } else {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = vm.fromDate.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        vm.fromDate = Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate()
                        vm.loadGrid()
                    }
                    showDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Zrušit") } },
        ) {
            DatePicker(state = state)
        }
    }

    openCell?.let { (date, cell) ->
        AlertDialog(
            onDismissRequest = { openCell = null },
            title = { Text("${date.dayLabel()} · ${cell.part.name}") },
            text = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    cell.slots.forEach { s ->
                        OutlinedButton(onClick = {
                            openCell = null
                            picked = s
                        }) { Text(s.start.time() + if (s.usesWaitGap) " ◐" else "") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { openCell = null }) { Text("Zavřít") } },
        )
    }

    // Nový termín: po výběru času se vybírá klientka.
    LaunchedEffect(picked) {
        val s = picked
        if (s != null && vm.editing == null) {
            vm.pickedSlot = s
            picked = null
            onPickClient()
        }
    }

    picked?.takeIf { vm.editing != null }?.let { s ->
        val canSms = !vm.noSms && vm.phoneType == PhoneType.MOBILE
        var sendConfirmation by remember(s) { mutableStateOf(canSms && s.start != vm.editing?.start) }
        AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text("Uložit změnu termínu?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(vm.clientName, fontWeight = FontWeight.Bold)
                    Text("${s.start.toLocalDate().dayLabel()} ${s.start.time()}–${s.end.time()}")
                    Text(vm.servicesLabel)
                    plan?.let { Text(formatPrice(it.totalPrice)) }
                    if (s.usesWaitGap) Text("◐ během působení jiné klientky", style = MaterialTheme.typography.bodySmall)
                    if (canSms) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = sendConfirmation, onCheckedChange = { sendConfirmation = it })
                            Text("Poslat SMS o změně")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            val a = vm.book(s)
                            picked = null
                            if (sendConfirmation && canSms) {
                                booked = a
                            } else {
                                Toast.makeText(context, "Termín uložen", Toast.LENGTH_SHORT).show()
                                onBooked()
                            }
                        } catch (e: Exception) {
                            Toast.makeText(context, "Chyba: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("Uložit") }
            },
            dismissButton = { TextButton(onClick = { picked = null }) { Text("Zpět") } },
        )
    }

    booked?.let { a ->
        SmsDialog(
            title = "Potvrzení pro ${a.clientName}",
            initialText = vm.confirmationText(a),
            onSend = { text -> vm.sendSms(a.phone, text) },
            onDismiss = {
                booked = null
                onBooked()
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SlotCell(cell: GridCell, modifier: Modifier, onClick: () -> Unit) {
    val first = cell.first
    Card(
        onClick = onClick,
        enabled = first != null,
        modifier = modifier.heightIn(min = 56.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (first != null) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(8.dp)) {
            Text(cell.part.name, style = MaterialTheme.typography.labelSmall)
            if (first != null) {
                Text(
                    first.start.time() + if (first.usesWaitGap) " ◐" else "",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (cell.slots.size > 1) Text("+${cell.slots.size - 1} dalších", style = MaterialTheme.typography.labelSmall)
            } else {
                Text("plno", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
