package cz.hairmony.ui

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cz.hairmony.HairmonyApp
import cz.hairmony.core.HistoryBuilder
import cz.hairmony.core.PhoneType
import cz.hairmony.core.formatPrice
import cz.hairmony.data.Appointment
import cz.hairmony.data.toKey
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/** Předvyplní nového klienta údaji z hovoru. */
@Composable
private fun TakeFromCall(vm: BookingViewModel, name: String, number: String) {
    if (vm.phone == number && (name.isBlank() || vm.clientName == name)) {
        Text("Převzato ✓", modifier = Modifier.padding(vertical = 12.dp), fontWeight = FontWeight.Medium)
    } else {
        Button(onClick = { vm.setFromCall(name, number) }) { Text(if (name.isBlank()) "Převzít číslo" else "Převzít jméno a číslo") }
    }
}

/** Třetí krok nového termínu: klientka z kartotéky, z kontaktů telefonu, nebo nová. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClientPickScreen(vm: BookingViewModel, onBack: () -> Unit, onBooked: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as HairmonyApp).container
    val scope = rememberCoroutineScope()
    val slot = vm.pickedSlot
    val nowKey = remember { LocalDateTime.now().toKey() }
    val clients by remember { container.clientCards.summaries(nowKey) }.collectAsState(initial = emptyList())
    // Neznámé číslo z hovoru: rovnou nová klientka s předvyplněným telefonem.
    var tab by rememberSaveable { mutableIntStateOf(if (vm.chosenCaller?.name?.isBlank() == true) 1 else 0) }
    var query by rememberSaveable { mutableStateOf("") }
    // Klientka vybraná podle hovoru se už nehledá, rovnou se potvrdí termín.
    var confirm by remember { mutableStateOf(vm.chosenCaller?.name?.isNotBlank() == true) }
    var booked by remember { mutableStateOf<Appointment?>(null) }
    val contactsPerm = rememberPermissionRequest(CONTACTS_PERMISSIONS, CONTACTS_SETTINGS_HINT)
    val pickContact = rememberLauncherForActivityResult(PickPhoneContact()) { picked ->
        if (picked != null) {
            vm.setContact(picked)
            vm.saveToContacts = false
            confirm = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Klientka") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zpět") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            slot?.let {
                Text(
                    "${it.start.toLocalDate().dayLabel()} ${it.start.time()}–${it.end.time()} · ${vm.servicesLabel}",
                    modifier = Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            TabRow(selectedTabIndex = tab, modifier = Modifier.padding(top = 8.dp)) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Kartotéka") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Nová klientka") })
            }
            if (tab == 0) {
                val q = HistoryBuilder.norm(query.trim())
                val digits = query.filter(Char::isDigit)
                val filtered = clients.filter {
                    q.isEmpty() || HistoryBuilder.norm(it.name).contains(q) || (digits.length >= 3 && it.phone.filter(Char::isDigit).contains(digits))
                }
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            label = { Text("Hledat jméno nebo telefon") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedButton(onClick = {
                            try {
                                pickContact.launch(Unit)
                            } catch (e: ActivityNotFoundException) {
                                Toast.makeText(context, "Kontakty nejdou otevřít", Toast.LENGTH_SHORT).show()
                            }
                        }, modifier = Modifier.padding(top = 8.dp)) {
                            Icon(Icons.Default.Person, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Vybrat z kontaktů telefonu")
                        }
                    }
                    items(filtered.take(100), key = { it.id }) { c ->
                        Card(Modifier.fillMaxWidth().clickable {
                            vm.setClient(c.name, c.phone)
                            vm.saveToContacts = false
                            confirm = true
                        }) {
                            Column(Modifier.padding(12.dp)) {
                                Text(c.name, fontWeight = FontWeight.SemiBold)
                                Text(
                                    listOfNotNull(c.phone.ifBlank { "bez telefonu" }, c.lastLabel).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RecentCallsSection(
                        permissionText = "Převzít číslo z posledního hovoru",
                        clientAction = { call, c -> TakeFromCall(vm, c.name, call.number) },
                        unknownAction = { call -> TakeFromCall(vm, call.contactName, call.number) },
                    )
                    OutlinedTextField(
                        value = vm.clientName,
                        onValueChange = { vm.clientName = it },
                        label = { Text("Jméno a příjmení") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = vm.phone,
                        onValueChange = { vm.phone = it },
                        label = { Text("Telefon") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        supportingText = {
                            Text(
                                when (vm.phoneType) {
                                    PhoneType.MOBILE -> "Mobil, SMS připomínka půjde"
                                    PhoneType.LANDLINE -> "Pevná linka, SMS se neposílá"
                                    PhoneType.INVALID -> if (vm.phone.isBlank()) "Bez telefonu se SMS neposílá" else "Neplatné číslo"
                                },
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = vm.saveToContacts, onCheckedChange = { vm.saveToContacts = it })
                        Text("Uložit do Google kontaktů")
                    }
                    if (vm.saveToContacts && !contactsPerm.granted) {
                        TextButton(onClick = contactsPerm.request) { Text("Povolit zápis do kontaktů") }
                    }
                    Button(
                        onClick = { confirm = true },
                        enabled = vm.clientName.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Pokračovat") }
                }
            }
        }
    }

    if (confirm && slot != null) {
        val canSms = !vm.noSms && vm.phoneType == PhoneType.MOBILE
        var sendConfirmation by remember { mutableStateOf(canSms) }
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Zapsat termín?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(vm.clientName, fontWeight = FontWeight.Bold)
                    if (vm.phone.isNotBlank()) Text(vm.phone)
                    Text("${slot.start.toLocalDate().dayLabel()} ${slot.start.time()}–${slot.end.time()}")
                    Text(vm.servicesLabel)
                    vm.plan.getOrNull()?.let { Text(formatPrice(it.totalPrice)) }
                    if (slot.usesWaitGap) Text("◐ během působení jiné klientky", style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = vm.noSms, onCheckedChange = { vm.noSms = it })
                        Text("Neposílat této klientce SMS")
                    }
                    if (canSms) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = sendConfirmation, onCheckedChange = { sendConfirmation = it })
                            Text("Poslat potvrzující SMS")
                        }
                    }
                    if (vm.saveToContacts) {
                        HorizontalDivider()
                        Text("Klientka se uloží do Google kontaktů.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            if (vm.saveToContacts) {
                                vm.saveNewContact()?.let { err ->
                                    Toast.makeText(context, "Kontakt se neuložil: $err", Toast.LENGTH_LONG).show()
                                }
                            }
                            val a = vm.book(slot)
                            confirm = false
                            if (sendConfirmation && canSms) {
                                booked = a
                            } else {
                                Toast.makeText(context, "Termín zapsán", Toast.LENGTH_SHORT).show()
                                onBooked()
                            }
                        } catch (e: Exception) {
                            Toast.makeText(context, "Chyba: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("Zapsat") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Zpět") } },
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
