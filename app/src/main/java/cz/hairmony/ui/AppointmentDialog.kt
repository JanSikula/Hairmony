package cz.hairmony.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import cz.hairmony.HairmonyApp
import cz.hairmony.core.formatMinutes
import cz.hairmony.core.formatPrice
import cz.hairmony.data.Appointment
import cz.hairmony.data.ReminderStatus
import cz.hairmony.data.decodeItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Detail naplánovaného termínu: chemie, SMS, úprava, zrušení.
 * Stejné okno se otevírá z přehledu i z karty klientky.
 */
@Composable
fun AppointmentDialog(
    a: Appointment,
    onChemistry: (ChemTarget) -> Unit,
    onEdit: (Appointment) -> Unit,
    onPay: (Appointment) -> Unit,
    onDismiss: () -> Unit,
    /** Termín byl zrušený (okno se pak zavře samo). */
    onCancelled: () -> Unit = {},
) {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val scope = rememberCoroutineScope()
    var confirmCancel by remember(a.id) { mutableStateOf(false) }
    var sms by remember(a.id) { mutableStateOf(false) }

    if (sms) {
        SmsDialog(
            title = "SMS pro ${a.clientName}",
            initialText = container.reminders.confirmationText(a),
            onSend = { text -> runCatching { container.reminders.sendManual(a.phone, text) }.exceptionOrNull()?.message },
            onDismiss = onDismiss,
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(a.clientName) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${a.start.toLocalDate().dayLabel()} ${a.start.time()}–${a.end.time()}")
                Text(a.servicesLabel)
                Text("${formatPrice(a.price)} · ${formatMinutes(a.durationMin)} · ${a.length.label.lowercase()} vlasy")
                if (a.phone.isNotBlank()) Text("Tel.: ${a.phone}")
                if (a.note.isNotBlank()) Text(a.note)
                Text(smsStatusText(a), style = MaterialTheme.typography.bodySmall)
                AppointmentPayment(a) {
                    onDismiss()
                    onPay(a)
                }
                if (confirmCancel) {
                    Text("Opravdu zrušit? Termín se smaže i z kalendáře. Zapsaná tržba zůstane, vrácené peníze zapište jako storno.", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        // Širší okno, aby se všech pět tlačítek vešlo na telefonu do jedné řady.
        modifier = Modifier.padding(horizontal = 8.dp),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        confirmButton = {
            if (confirmCancel) {
                // Na celou šířku, aby okno po klepnutí na „Zrušit termín“ nezměnilo velikost.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Zavřít") }
                    TextButton(onClick = {
                        scope.launch {
                            // I když se okno mezitím zavře, smazání z kalendáře a z aplikace musí proběhnout celé.
                            withContext(NonCancellable + Dispatchers.IO) { container.appointments.cancel(a) }
                            onCancelled()
                            onDismiss()
                        }
                    }) { Text("Ano, zrušit") }
                }
            } else {
                AppointmentActions(
                    onChemistry = {
                        onDismiss()
                        onChemistry(
                            ChemTarget.of(a.phone, a.clientName, a.start, a.servicesLabel, decodeItems(a.items).map { it.serviceId }, null),
                        )
                    },
                    onSms = { sms = true },
                    onEdit = {
                        onDismiss()
                        onEdit(a)
                    },
                    onCancel = { confirmCancel = true },
                    onClose = onDismiss,
                )
            }
        },
    )
}

/** Tlačítka v detailu termínu, zleva doprava. Při velkém písmu se zalomí na další řádek ve stejném pořadí. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppointmentActions(
    onChemistry: () -> Unit,
    onSms: () -> Unit,
    onEdit: () -> Unit,
    onCancel: () -> Unit,
    onClose: () -> Unit,
) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        ActionButton("Chemie", onChemistry)
        ActionButton("SMS", onSms)
        ActionButton("Upravit", onEdit)
        ActionButton("Zrušit termín", onCancel)
        ActionButton("Zavřít", onClose)
    }
}

@Composable
private fun ActionButton(text: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.widthIn(min = 44.dp),
        contentPadding = PaddingValues(horizontal = 3.dp, vertical = 8.dp),
    ) { Text(text, maxLines = 1) }
}

fun smsStatusText(a: Appointment): String = when (a.reminderStatus) {
    ReminderStatus.PENDING -> "SMS připomínka den předem"
    ReminderStatus.SENT -> "SMS připomínka odeslána"
    ReminderStatus.FAILED -> "SMS se nepodařilo odeslat: ${a.reminderError ?: ""}"
    ReminderStatus.NO_MOBILE -> "bez SMS (není mobilní číslo)"
    ReminderStatus.DISABLED -> "bez SMS (vypnuto)"
    else -> a.reminderStatus
}
