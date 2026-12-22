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
import androidx.compose.material.icons.filled.Person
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
import cz.hairmony.core.Combo
import cz.hairmony.core.formatPrice

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NewBookingScreen(vm: BookingViewModel, onBack: () -> Unit, onFindSlot: () -> Unit) {
    val context = LocalContext.current
    val plan = vm.plan

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (vm.editing != null) "Upravit termín" else "Nový termín – úkony") },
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
            vm.editing?.let { e ->
                Text("Úprava termínu", style = MaterialTheme.typography.titleMedium)
                Text("${e.clientName} · ${e.start.toLocalDate().dayLabel()} ${e.start.time()}", fontWeight = FontWeight.Medium)
                Text(
                    "Změňte úkony a pak vyberte nový čas, nebo ponechte původní.",
                    style = MaterialTheme.typography.bodySmall,
                )
                HorizontalDivider()
            }

            if (vm.editing == null) CallerSection(vm)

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

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = vm.lowDemand, onCheckedChange = { vm.lowDemand = it })
                Column {
                    Text("Nízká náročnost")
                    Text("Kratší čas u úkonů, cena se nemění", style = MaterialTheme.typography.bodySmall)
                }
            }

            HorizontalDivider()

            // --- Úkony ---
            Text("Co se bude dělat", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Combo.BARVENI, Combo.MELIR, Combo.STRIH, Combo.FOUKANA, Combo.TRVALA).forEach { c ->
                    FilterChip(selected = c in vm.choice.combos, onClick = { vm.toggle(c) }, label = { Text(c.label) })
                }
            }
            FilterChip(
                selected = Combo.KOMPLET in vm.choice.combos,
                onClick = { vm.toggle(Combo.KOMPLET) },
                label = { Text(Combo.KOMPLET.label + " (mytí, foukaná, regenerace / maska / styling)") },
            )

            Text("Úkony v pořadí, jak jdou za sebou", style = MaterialTheme.typography.titleMedium)
            val items = vm.items
            if (items.isEmpty()) {
                Text("Vyberte, co se bude dělat, nebo přidejte úkon.", style = MaterialTheme.typography.bodyMedium)
            }
            if (vm.hasUnknownService) {
                Text(
                    "Termín má i úkon, který už v ceníku není. Do ceny a délky se nepočítá.",
                    color = MaterialTheme.colorScheme.error,
                )
            }
            items.forEach { item ->
                val s = vm.catalog.service(item.serviceId)
                val available = s.isAvailableFor(vm.length)
                val fromCombo = vm.isFromCombo(item.serviceId)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, fontWeight = FontWeight.Medium)
                        val detail = when (s.priceType) {
                            PriceType.HOURLY -> "${s.hourlyRate} Kč/h"
                            else -> if (!available) "pro tuto délku vlasů se nedělá" else buildString {
                                append(formatPrice(s.priceByLength[vm.length]!!))
                                if (s.priceType == PriceType.PER_UNIT) append(" / ${s.unit ?: "ks"}")
                                append(" · ${s.workMin(vm.length, vm.lowDemand)} min")
                                if (s.waitAfterMin > 0) append(" + ${s.waitAfterMin} min působení")
                            }
                        }
                        Text(
                            detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (available) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                        )
                        vm.variantOf(item.serviceId)?.let { other ->
                            TextButton(onClick = { vm.switchVariant(item.serviceId) }) {
                                Text("Změnit na: ${vm.catalog.service(other).name}")
                            }
                        }
                    }
                    when (s.priceType) {
                        PriceType.PER_UNIT -> {
                            TextButton(onClick = { vm.setQuantity(item.serviceId, item.quantity - 1) }) { Text("−") }
                            Text("${item.quantity}")
                            TextButton(onClick = { vm.setQuantity(item.serviceId, item.quantity + 1) }) { Text("+") }
                        }
                        PriceType.HOURLY -> {
                            OutlinedTextField(
                                value = item.minutes?.toString() ?: "",
                                onValueChange = { t -> vm.setMinutes(item.serviceId, t.filter { it.isDigit() }.take(3).toIntOrNull()) },
                                label = { Text("min") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.width(80.dp),
                                enabled = !fromCombo,
                            )
                        }
                        PriceType.FIXED -> {}
                    }
                    if (!fromCombo) {
                        IconButton(onClick = { vm.removeExtra(item.serviceId) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Odebrat")
                        }
                    } else if (vm.canRemoveFromCombo(item.serviceId)) {
                        IconButton(onClick = { vm.removeFromCombo(item.serviceId) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Smazat")
                        }
                    }
                }
            }

            var menuOpen by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { menuOpen = true }) { Text("+ Přidat další úkon") }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    vm.catalog.services.filter { !it.hidden && it.isAvailableFor(vm.length) && items.none { i -> i.serviceId == it.id } }.forEach { s ->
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
                enabled = plan.isSuccess,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(if (vm.editing != null) "Vybrat čas" else "Najít termín") }
        }
    }
}
