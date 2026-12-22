package cz.hairmony.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import cz.hairmony.HairmonyApp
import cz.hairmony.core.ItemsLabel
import cz.hairmony.core.Takeover
import cz.hairmony.data.CallerClient
import java.time.LocalDate
import java.time.LocalDateTime

/** Klientka podle probíhajícího hovoru nahoře na obrazovce Nový termín. */
@Composable
fun CallerSection(vm: BookingViewModel) {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val perm = rememberPermissionRequest(CALL_PERMISSIONS, CALL_SETTINGS_HINT)
    var hintHidden by remember { mutableStateOf(container.settings.callHintHidden) }
    val session by container.calls.session.collectAsState()

    // Hovor může začít nebo skončit, když je obrazovka otevřená, i když je aplikace na pozadí.
    LaunchedEffect(session, perm.granted) { vm.loadCallers() }
    LifecycleResumeEffect(Unit) {
        vm.loadCallers()
        onPauseOrDispose { }
    }

    if (!perm.granted && !hintHidden) {
        CallCard {
            Text("Poznat klientku podle hovoru", fontWeight = FontWeight.Medium)
            Text(
                "Když během hovoru otevřete nový termín, aplikace podle čísla najde klientku v kartotéce. " +
                    "Potřebuje povolení Telefon a Seznamy hovorů a funguje od dalšího hovoru.",
                style = MaterialTheme.typography.bodySmall,
            )
            Buttons {
                Button(onClick = perm.request) { Text("Povolit") }
                TextButton(onClick = {
                    hintHidden = true
                    container.settings.callHintHidden = true
                }) { Text("Nezobrazovat") }
            }
        }
    }

    val chosen = vm.chosenCaller
    if (chosen != null) {
        CallCard {
            Text("Termín pro", style = MaterialTheme.typography.bodySmall)
            Text(chosen.name.ifBlank { "Nová klientka" }, style = MaterialTheme.typography.titleLarge)
            ClientDetails(chosen, vm)
            Buttons {
                chosen.takeover?.let { t ->
                    if (vm.takenOver == t.start) {
                        Text("Úkony převzaté ✓", modifier = Modifier.padding(vertical = 12.dp), fontWeight = FontWeight.Medium)
                    } else {
                        Button(onClick = { vm.takeOver(t) }) { Text("Převzít úkony") }
                    }
                }
                TextButton(onClick = { vm.clearCaller() }) { Text("Jiná klientka") }
            }
        }
    }

    vm.callers.filter { it.number != chosen?.phone }.forEach { caller ->
        CallCard {
            Text(if (vm.callOngoing) "Probíhá hovor" else "Poslední hovor", style = MaterialTheme.typography.bodySmall)
            if (caller.clients.isEmpty()) {
                Text(caller.number, fontWeight = FontWeight.SemiBold)
                Text("Číslo není v kartotéce.", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { vm.chooseCaller(CallerClient("", caller.number, null, null)) }) {
                    Text("Nová klientka s tímto číslem")
                }
            }
            caller.clients.forEach { c ->
                Text(c.name, style = MaterialTheme.typography.titleMedium)
                ClientDetails(c, vm)
                Buttons {
                    c.takeover?.let { t ->
                        Button(onClick = {
                            vm.chooseCaller(c)
                            vm.takeOver(t)
                        }) { Text("Vybrat a převzít úkony") }
                    }
                    OutlinedButton(onClick = { vm.chooseCaller(c) }) { Text("Jen vybrat") }
                }
            }
        }
    }
}

@Composable
private fun ClientDetails(c: CallerClient, vm: BookingViewModel) {
    Text(c.phone, style = MaterialTheme.typography.bodyMedium)
    c.takeover?.let { Text(takeoverText(it, vm)) }
    if (c.name.isNotBlank() && c.takeover == null) {
        Text("Zatím bez návštěvy, ze které by šly převzít úkony.", style = MaterialTheme.typography.bodySmall)
    }
    c.nextStart?.let {
        Text("Už má objednáno: ${it.toLocalDate().withYear()} ${it.time()}", fontWeight = FontWeight.Medium)
    }
}

private fun takeoverText(t: Takeover, vm: BookingViewModel): String = buildString {
    append(if (t.start < LocalDateTime.now()) "Naposledy " else "Objednaný termín ")
    append(t.start.toLocalDate().withYear())
    if (t.clientName.isNotBlank()) append(" (${t.clientName})")
    append(": ")
    append(ItemsLabel.of(t.items, vm.catalog))
    append(t.length?.let { " · ${it.label.lowercase()} vlasy" } ?: " · délka vlasů není zapsaná, zkontrolujte ji")
    if (t.lowDemand) append(" · nízká náročnost")
}

/** „Po 7. 12.“, v jiném než letošním roce i s rokem. */
private fun LocalDate.withYear(): String = dayLabel() + if (year != LocalDate.now().year) " $year" else ""

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun CallCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    }
}
