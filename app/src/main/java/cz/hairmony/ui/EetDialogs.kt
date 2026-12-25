package cz.hairmony.ui

import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cz.hairmony.HairmonyApp
import cz.hairmony.core.EetEnvironment
import cz.hairmony.core.EetSale
import cz.hairmony.core.EetSales
import cz.hairmony.core.Money
import cz.hairmony.core.Receipt
import cz.hairmony.data.Appointment
import cz.hairmony.eet.EetNotice
import cz.hairmony.print.ReceiptImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Zaplacení termínu v jeho detailu: tlačítko na [PaymentScreen], nebo stav už zapsané tržby. */
@Composable
internal fun AppointmentPayment(a: Appointment, onPay: () -> Unit) {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val profile by container.eetStore.flow.collectAsState()
    val environment = profile.environment
    val sales by remember(a.uid, environment) {
        container.db.eet().watchAppointment(a.uid, environment.id).map { rows -> rows.map { it.toSale() } }
    }.collectAsState(initial = null)
    var shown by rememberSaveable(a.id) { mutableStateOf<String?>(null) }

    val list = sales ?: return
    val paid = EetSales.paidFor(a.uid, environment, list)
    // Po stornu celé částky jde termín zaplatit znovu.
    if (paid == 0L) {
        Button(onClick = onPay, modifier = Modifier.fillMaxWidth()) { Text("Zaevidovat tržbu") }
    } else {
        val waiting = list.any { !it.sent }
        Text(
            "Zaplaceno ${Money.format(paid)}" + if (waiting) " · čeká na odeslání" else " · zaevidováno",
            color = if (waiting) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        )
        TextButton(onClick = { shown = list.last { it.stornoOf == null }.uid }) { Text("Účtenka a storno") }
    }
    shown?.let { SaleDetailDialog(it) { shown = null } }
}

@Composable
internal fun AmountField(text: String, error: String?, enabled: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = text,
        onValueChange = onChange,
        label = { Text("Částka v Kč") },
        singleLine = true,
        enabled = enabled,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun TestModeNote(environment: EetEnvironment) {
    if (environment == EetEnvironment.TEST) {
        Text(
            "Testovací provoz: tržba se neeviduje doopravdy a účtenka neplatí.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

/** Tržba bez termínu, například prodaný šampon. Termín se platí na [PaymentScreen]. */
@Composable
internal fun SaleDialog(
    onDismiss: () -> Unit,
    onSaved: (EetSale) -> Unit,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as HairmonyApp).container
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("Kadeřnické služby") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // null = ještě se zjišťuje, prázdné = jde zapisovat
    val blocked by produceState<String?>(null) { value = withContext(Dispatchers.IO) { container.eet.notReady().orEmpty() } }
    val value = Money.parse(text)

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Tržba bez termínu") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val reason = blocked
                if (reason == null) {
                    Text("Moment…")
                } else {
                    // QR kód jde ukázat i z telefonu, který tržby neeviduje.
                    if (reason.isNotEmpty()) Text(reason, color = MaterialTheme.colorScheme.error)
                    AmountField(text, if (value == null && text.isNotBlank()) "Zadejte částku, např. 660 nebo 81,60" else null, !busy) { text = it }
                    QrPaymentButton(value, Modifier.fillMaxWidth())
                }
                if (reason?.isEmpty() == true) {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it.take(100) },
                        label = { Text("Co na účtenku") },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Finanční správě se posílá jen částka a čas, ne popis ani jméno.", style = MaterialTheme.typography.bodySmall)
                    TestModeNote(container.eet.environment)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                if (blocked?.isEmpty() == true) {
                    HoldButton(
                        if (busy) "Odesílám…" else if (value == null) "Zaevidovat" else "Zaevidovat ${Money.format(value)}",
                        enabled = !busy && value != null && note.isNotBlank(),
                        onHeld = {
                            if (value != null && !busy) {
                                busy = true
                                scope.launch {
                                    runCatching { container.eet.sell(value, note) }
                                        .onSuccess(onSaved)
                                        .onFailure { error = it.message }
                                    busy = false
                                }
                            }
                        },
                    )
                }
                TextButton(enabled = !busy, onClick = onDismiss) { Text("Zavřít") }
            }
        },
    )
}

/** Uložená tržba: stav odeslání, účtenka, storno. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SaleDetailDialog(uid: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as HairmonyApp).container
    val scope = rememberCoroutineScope()
    val dao = container.db.eet()
    val sale by remember(uid) { dao.watch(uid).map { it?.toSale() } }.collectAsState(initial = null)
    val stornos by remember(uid) { dao.watchStornosOf(uid).map { l -> l.map { it.toSale() } } }.collectAsState(initial = emptyList())
    val original by produceState<EetSale?>(null, sale?.stornoOf) {
        value = sale?.stornoOf?.let { withContext(Dispatchers.IO) { dao.byUid(it)?.toSale() } }
    }
    var busy by remember { mutableStateOf(false) }
    val printer by container.printer.chosen.collectAsState()
    val print = rememberPrintJob()
    var storno by rememberSaveable(uid) { mutableStateOf(false) }

    val s = sale ?: return
    val left = EetSales.remaining(s, stornos)
    if (storno) {
        StornoDialog(s, left, onDismiss = { storno = false })
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (s.stornoOf != null) "Storno ${Money.format(s.data.amount)}" else "Tržba ${Money.format(s.data.amount)}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(s.label)
                Text("${s.date.dayLabel()} ${s.date.year} ${s.time.time()} · č. ${s.data.number}")
                original?.let { Text("Storno k tržbě č. ${it.data.number}") }
                if (s.sent) {
                    Text("Zaevidováno", color = MaterialTheme.colorScheme.primary)
                    Text("POK ${s.pok}", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(
                        "Čeká na odeslání" + s.error?.let { ": $it" }.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        if (s.rejected) "Zkontrolujte certifikát a údaje v Nastavení → Tržby (EET), pak ji pošlete znovu."
                        else "Tržba je uložená a pošle se sama, jakmile to půjde.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                s.warnings?.let { Text("Upozornění úřadu: $it", style = MaterialTheme.typography.bodySmall) }
                stornos.forEach {
                    Text("Storno ${Money.format(it.data.amount)} · ${it.date.dayLabel()}" + if (it.sent) "" else " · čeká na odeslání")
                }
                TestModeNote(s.environment)
                PrintMessage(print)
            }
        },
        confirmButton = {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (printer != null) {
                    TextButton(enabled = !print.busy, onClick = {
                        val content = Receipt.content(s, container.eetStore.profile.receiptHeader, original?.data?.number)
                        print.print { ReceiptImage.receipt(content) }
                    }) { Text(if (print.busy) "Tisknu…" else "Vytisknout účtenku") }
                }
                TextButton(onClick = {
                    printReceipt(context, Receipt.html(s, container.eetStore.profile.receiptHeader, original?.data?.number), s.data.number)
                }) { Text(if (printer != null) "PDF a jiná tiskárna" else "Účtenka") }
                if (!s.sent && container.device.registersSales) {
                    TextButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            container.eet.sendPending(force = true)
                            EetNotice.update(context)
                            busy = false
                        }
                    }) { Text(if (busy) "Odesílám…" else "Poslat znovu") }
                }
                if (s.stornoOf == null && left > 0 && s.environment == container.eet.environment) {
                    TextButton(onClick = { storno = true }) { Text("Storno") }
                }
                TextButton(onClick = onDismiss) { Text("Zavřít") }
            }
        },
    )
}

@Composable
private fun StornoDialog(sale: EetSale, left: Long, onDismiss: () -> Unit) {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf(Money.plain(left).removeSuffix(",00")) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val value = Money.parse(text)?.takeIf { it <= left }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Storno tržby") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Finanční správě se pošle záporná částka. Původní tržba č. ${sale.data.number} v evidenci zůstane. " +
                        "Když vracíte jen část peněz, částku upravte.",
                )
                AmountField(text, if (value == null) "Nejvýš ${Money.format(left)}" else null, !busy) { text = it }
                TestModeNote(sale.environment)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && value != null, onClick = {
                busy = true
                scope.launch {
                    runCatching { container.eet.storno(sale, value!!) }.onSuccess { onDismiss() }.onFailure { error = it.message }
                    busy = false
                }
            }) { Text(if (busy) "Odesílám…" else "Stornovat") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Zpět") } },
    )
}

/** Účtenka se načítá na pozadí, bez odkazu by ji systém mohl zahodit dřív, než se otevře tisk. */
private var printing: WebView? = null

/** Otevře systémový tisk. V něm jde vybrat tiskárna, nebo uložit účtenku jako PDF. */
private fun printReceipt(context: Context, html: String, number: String) {
    val activity = context.findActivity() ?: return
    val web = WebView(activity)
    printing = web
    web.webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String?) {
            val name = "Uctenka $number"
            printing = null
            activity.getSystemService(PrintManager::class.java)
                ?.print(name, view.createPrintDocumentAdapter(name), PrintAttributes.Builder().build())
        }
    }
    web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
}
