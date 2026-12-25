package cz.hairmony.ui

import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import cz.hairmony.HairmonyApp
import cz.hairmony.R
import cz.hairmony.core.CzechAccount
import cz.hairmony.core.Money
import cz.hairmony.core.QrCode
import cz.hairmony.core.QrPayment
import cz.hairmony.print.ReceiptImage
import java.time.LocalDate

/** Tlačítko u částky: ukáže klientovi QR kód. [amount] je v haléřích, null = částka ještě není zadaná. */
@Composable
internal fun QrPaymentButton(amount: Long?, modifier: Modifier = Modifier) {
    val settings = (LocalContext.current.applicationContext as HairmonyApp).container.settings
    var shown by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { shown = true }, enabled = amount != null && QrPayment.fits(amount), modifier = modifier) {
        Icon(painterResource(R.drawable.ic_qr), contentDescription = null, Modifier.size(18.dp))
        Text("QR platba", Modifier.padding(start = 8.dp))
    }
    if (shown && amount != null) {
        QrPaymentDialog(CzechAccount.parse(settings.paymentAccount), amount) { shown = false }
    }
}

@Composable
private fun QrPaymentDialog(account: CzechAccount?, amount: Long, onDismiss: () -> Unit) {
    val printer by (LocalContext.current.applicationContext as HairmonyApp).container.printer.chosen.collectAsState()
    val print = rememberPrintJob()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (account == null) "Chybí číslo účtu" else "K zaplacení ${Money.format(amount)}") },
        text = {
            if (account == null) {
                Text("Zadejte ho v Nastavení → QR platba. Pak tu půjde ukázat kód.")
            } else {
                BrightWindow()
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrintMessage(print)
                    QrPaymentContent(account, amount)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Zavřít") } },
        dismissButton = {
            if (account != null && printer != null) {
                TextButton(enabled = !print.busy, onClick = {
                    val today = LocalDate.now()
                    print.print { ReceiptImage.payment(QrPayment.code(account, amount, today), amount, account.label, today) }
                }) { Text(if (print.busy) "Tisknu…" else "Vytisknout") }
            }
        },
    )
}

/** Kód a co s ním, bez vazby na data. */
@Composable
private fun QrPaymentContent(account: CzechAccount, amount: Long, today: LocalDate = LocalDate.now()) {
    val code = remember(account, amount, today) { QrPayment.code(account, amount, today) }
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        QrImage(code, "QR kód na ${Money.format(amount)}", Modifier.widthIn(max = 320.dp).fillMaxWidth())
        Text("Na účet ${account.label}", textAlign = TextAlign.Center)
        Text(
            "Klient kód načte ve své bankovní aplikaci. Že peníze přišly, poznáte jen ve své bance. " +
                "Do tržeb platbu zapište stejně jako hotovost, hned jak ji klient potvrdí.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Vždy černá na bílé i s okrajem, jinak by kód v tmavém režimu nešel přečíst. */
@Composable
private fun QrImage(code: QrCode, description: String, modifier: Modifier) {
    Canvas(modifier.aspectRatio(1f).background(Color.White).semantics { contentDescription = description }) {
        // Celé pixely, aby mezi políčky nebyly světlé čárky.
        val cell = (size.width / (code.size + 2 * QrCode.QUIET_ZONE)).toInt().coerceAtLeast(1).toFloat()
        val start = ((size.width - code.size * cell) / 2).toInt().toFloat()
        for (y in 0 until code.size) for (x in 0 until code.size) {
            if (code.isDark(x, y)) drawRect(Color.Black, Offset(start + x * cell, start + y * cell), Size(cell, cell))
        }
    }
}

/** Dokud je kód vidět, svítí displej naplno a nezhasne. */
@Composable
private fun BrightWindow() {
    val view = LocalView.current
    DisposableEffect(view) {
        (view.parent as? DialogWindowProvider)?.window?.apply {
            attributes = attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
            addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose { }
    }
}

/** Nastavení → QR platba. */
@Composable
internal fun QrPaymentSettings() {
    val settings = (LocalContext.current.applicationContext as HairmonyApp).container.settings
    QrPaymentSettingsContent(settings.paymentAccount) { settings.paymentAccount = it }
}

@Composable
internal fun QrPaymentSettingsContent(saved: String, onSave: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(saved) }
    val account = CzechAccount.parse(text)
    Text("Účet, na který mají klienti platit. Bez něj QR kód ukázat nejde.")
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            // Neúplné číslo se neukládá, aby kód nikdy neposlal peníze jinam.
            onSave(CzechAccount.parse(it)?.label.orEmpty())
        },
        label = { Text("Číslo účtu") },
        placeholder = { Text("123456789/0800") },
        singleLine = true,
        isError = text.isNotBlank() && account == null,
        supportingText = {
            Text(
                when {
                    text.isBlank() -> "I s kódem banky za lomítkem, nebo IBAN začínající CZ."
                    account == null -> "Číslo není celé nebo je v něm překlep. Zatím se neuložilo."
                    else -> "Uloženo: ${account.label}"
                },
            )
        },
        modifier = Modifier.fillMaxWidth(),
    )
    Text(
        "Kód žádá o okamžitou platbu. Když ji banka klienta neumí, pošle se běžným převodem a peníze dorazí později.",
        style = MaterialTheme.typography.bodySmall,
    )
    Text(
        "QR platba v salonu se do EET eviduje stejně jako hotovost.",
        style = MaterialTheme.typography.bodySmall,
    )
    if (account != null) {
        Text("Vyzkoušejte si ho ve své bankovní aplikaci, účet musí být váš. Platbu nemusíte odeslat.")
        QrPaymentButton(100)
    }
}
