package cz.hairmony.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.hairmony.HairmonyApp
import cz.hairmony.core.Money
import cz.hairmony.core.formatMinutes
import cz.hairmony.core.formatPrice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Zaplacení termínu. Úkony jdou naklikat podle toho, co se opravdu dělalo: spočítá se z nich cena a termín se
 * na stejném čase opraví, aby kalendář, historie i tržba souhlasily.
 */
@Composable
fun PaymentScreen(vm: BookingViewModel, onDone: () -> Unit) {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val a = vm.editing
    if (a == null) {
        // Systém mezitím aplikaci ukončil a rozdělané placení se ztratilo.
        LaunchedEffect(Unit) { onDone() }
        return
    }
    // Během zápisu tržby se neodchází, výsledek musí být vidět.
    BackHandler(enabled = vm.paying) {}
    // null = ještě se zjišťuje, prázdné = jde zapisovat
    val blocked by produceState<String?>(null) { value = withContext(Dispatchers.IO) { container.eet.notReady().orEmpty() } }
    val price = vm.payPrice
    val label = vm.payLabel
    // Po změně úkonů se částka i popis doplní znovu, ruční úprava platí do další změny.
    var text by rememberSaveable(price) { mutableStateOf(price?.toString().orEmpty()) }
    var note by rememberSaveable(label) { mutableStateOf(label.take(100)) }
    val value = Money.parse(text)

    SettingsScaffold("Zaevidovat tržbu", onBack = { if (!vm.paying) onDone() }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("${a.clientName} · ${a.start.toLocalDate().dayLabel()} ${a.start.time()}", fontWeight = FontWeight.Medium)
            blocked?.takeIf { it.isNotEmpty() }?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Text(
                "Opravte úkony podle toho, co se opravdu dělalo. Termín se podle nich upraví, čas začátku zůstane.",
                style = MaterialTheme.typography.bodySmall,
            )
            HorizontalDivider()

            ServicesPicker(vm, "Co se dělalo")

            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.padding(16.dp)) {
                    if (vm.servicesChanged) {
                        vm.plan.fold(
                            onSuccess = {
                                Text("${formatPrice(it.totalPrice)} · ${formatMinutes(it.totalMinutes)}", style = MaterialTheme.typography.titleLarge)
                                Text("Objednáno bylo ${formatPrice(a.price)} · ${formatMinutes(a.durationMin)}")
                            },
                            onFailure = { Text(it.message ?: "Chyba ve výběru úkonů") },
                        )
                    } else {
                        Text("${formatPrice(a.price)} · ${formatMinutes(a.durationMin)}", style = MaterialTheme.typography.titleLarge)
                        Text("Podle termínu, beze změny")
                    }
                }
            }

            AmountField(text, if (value == null && text.isNotBlank()) "Zadejte částku, např. 660 nebo 81,60" else null, !vm.paying) { text = it }
            QrPaymentButton(value, Modifier.fillMaxWidth())
            OutlinedTextField(
                value = note,
                onValueChange = { note = it.take(100) },
                label = { Text("Co na účtenku") },
                enabled = !vm.paying,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Finanční správě se posílá jen částka a čas, ne popis ani jméno.", style = MaterialTheme.typography.bodySmall)
            TestModeNote(container.eet.environment)
            vm.payError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(
                onClick = { value?.let { vm.pay(it, note) } },
                enabled = blocked?.isEmpty() == true && !vm.paying && vm.paidSale == null && value != null && note.isNotBlank() && price != null,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(if (vm.paying) "Odesílám…" else if (value == null) "Zaevidovat" else "Zaevidovat ${Money.format(value)}") }
        }
    }

    vm.paidSale?.let { SaleDetailDialog(it, onDismiss = onDone) }
}
