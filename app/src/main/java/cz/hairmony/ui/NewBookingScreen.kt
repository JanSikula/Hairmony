package cz.hairmony.ui

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cz.hairmony.core.HairLength
import cz.hairmony.core.PhoneType
import cz.hairmony.core.PriceType
import cz.hairmony.core.formatMinutes
import cz.hairmony.core.formatPrice

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NewBookingScreen(vm: BookingViewModel, onBack: () -> Unit, onFindSlot: () -> Unit) {
    val context = LocalContext.current
    val pickContact = rememberLauncherForActivityResult(PickPhoneContact()) { picked ->
        if (picked != null) vm.setContact(picked)
    }
    val plan = vm.plan

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Nový termín") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zpět") }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // --- Klientka ---
            Text("Klientka", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = {
                try {
                    pickContact.launch(Unit)
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(context, "Kontakty nejdou otevřít", Toast.LENGTH_SHORT).show()
                }
            }) {
                Icon(Icons.Default.Person, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Vybrat z kontaktů")
            }
            OutlinedTextField(
                value = vm.clientName,
                onValueChange = { vm.clientName = it },
                label = { Text("Jméno") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = vm.phone,
                onValueChange = {
                    vm.phone = it
                    vm.lookupKey = null
                },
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
                Checkbox(checked = vm.noSms, onCheckedChange = { vm.noSms = it })
                Text("Neposílat této klientce SMS")
            }
            if (vm.lookupKey == null && vm.clientName.isNotBlank() && vm.phone.isNotBlank()) {
                TextButton(onClick = {
                    try {
                        context.startActivity(newContactIntent(vm.clientName, vm.phone))
                    } catch (e: ActivityNotFoundException) {
                        Toast.makeText(context, "Kontakty nejdou otevřít", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Uložit novou klientku do Kontaktů") }
            }

            HorizontalDivider()

            // --- Délka vlasů ---
            Text("Délka vlasů", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HairLength.entries.forEach { len ->
                    FilterChip(
                        selected = vm.length == len,
                        onClick = { vm.length = len },
                        label = { Text(len.label) },
                    )
                }
            }

            HorizontalDivider()

            // --- Úkony ---
            Text("Balíček", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                vm.catalog.packages.forEach { p ->
                    AssistChip(onClick = { vm.applyPackage(p.id) }, label = { Text(p.name) })
                }
            }

            Text("Úkony v pořadí, jak jdou za sebou", style = MaterialTheme.typography.titleMedium)
            if (vm.items.isEmpty()) {
                Text("Vyberte balíček nebo přidejte úkony.", style = MaterialTheme.typography.bodyMedium)
            }
            vm.items.forEachIndexed { index, item ->
                val s = vm.catalog.service(item.serviceId)
                val available = s.isAvailableFor(vm.length)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, fontWeight = FontWeight.Medium)
                        val detail = when (s.priceType) {
                            PriceType.HOURLY -> "${s.hourlyRate} Kč/h"
                            else -> if (!available) "pro tuto délku vlasů se nedělá" else buildString {
                                append(formatPrice(s.priceByLength[vm.length]!!))
                                if (s.priceType == PriceType.PER_UNIT) append(" / ${s.unit ?: "ks"}")
                                append(" · ${s.workMinByLength[vm.length]} min")
                                if (s.waitAfterMin > 0) append(" + ${s.waitAfterMin} min působení")
                            }
                        }
                        Text(
                            detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (available) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                        )
                    }
                    when (s.priceType) {
                        PriceType.PER_UNIT -> {
                            TextButton(onClick = { vm.setQuantity(index, item.quantity - 1) }) { Text("−") }
                            Text("${item.quantity}")
                            TextButton(onClick = { vm.setQuantity(index, item.quantity + 1) }) { Text("+") }
                        }
                        PriceType.HOURLY -> {
                            OutlinedTextField(
                                value = item.minutes?.toString() ?: "",
                                onValueChange = { t -> vm.setMinutes(index, t.filter { it.isDigit() }.take(3).toIntOrNull()) },
                                label = { Text("min") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.width(80.dp),
                            )
                        }
                        PriceType.FIXED -> {}
                    }
                    if (index > 0) {
                        IconButton(onClick = { vm.moveUp(index) }) {
                            Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Posunout výš")
                        }
                    }
                    IconButton(onClick = { vm.removeAt(index) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Odebrat")
                    }
                }
            }

            var menuOpen by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { menuOpen = true }) { Text("+ Přidat úkon") }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    vm.catalog.services.filter { it.isAvailableFor(vm.length) }.forEach { s ->
                        DropdownMenuItem(
                            text = { Text(s.name) },
                            onClick = {
                                vm.addService(s.id)
                                menuOpen = false
                            },
                        )
                    }
                }
            }

            OutlinedTextField(
                value = vm.note,
                onValueChange = { vm.note = it },
                label = { Text("Poznámka (nepovinné)") },
                modifier = Modifier.fillMaxWidth(),
            )

            // --- Shrnutí ---
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            ) {
                Column(Modifier.padding(16.dp)) {
                    plan.fold(
                        onSuccess = { p ->
                            Text(
                                "${formatPrice(p.totalPrice)} · ${formatMinutes(p.totalMinutes)}",
                                style = MaterialTheme.typography.titleLarge,
                            )
                            if (p.waitMinutes > 0) Text("z toho ${formatMinutes(p.waitMinutes)} působení")
                        },
                        onFailure = { e -> Text(e.message ?: "Chyba ve výběru úkonů") },
                    )
                }
            }

            Button(
                onClick = onFindSlot,
                enabled = vm.clientName.isNotBlank() && plan.isSuccess,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Najít termín") }
        }
    }
}
