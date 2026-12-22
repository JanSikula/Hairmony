package cz.hairmony.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cz.hairmony.HairmonyApp
import cz.hairmony.sync.ConsentNeededException
import cz.hairmony.sync.GoogleAuth
import cz.hairmony.sync.OtherPhone
import cz.hairmony.sync.RestorePoint
import cz.hairmony.sync.SyncException
import cz.hairmony.sync.SyncStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val clockFormat = DateTimeFormatter.ofPattern("H:mm")

/** „dnes 14:05“, „včera 9:30“, „20. 12. 9:30“. */
internal fun timeLabel(millis: Long, today: LocalDate = LocalDate.now()): String {
    val t = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
    val day = when (t.toLocalDate()) {
        today -> "dnes"
        today.minusDays(1) -> "včera"
        else -> "${t.dayOfMonth}. ${t.monthValue}."
    }
    return "$day ${t.format(clockFormat)}"
}

/** Spustí [action]; když Google potřebuje souhlas, ukáže jeho okno a po potvrzení ji zkusí znovu. */
@Composable
fun rememberGoogleAction(onError: (String) -> Unit): (suspend () -> Unit) -> Unit {
    val context = LocalContext.current
    val app = context.applicationContext as HairmonyApp
    val scope = rememberCoroutineScope()
    var waiting by remember { mutableStateOf<(suspend () -> Unit)?>(null) }
    val auth = remember { GoogleAuth(app, app.container.device) }

    fun fail(e: Exception) = onError(if (e is IOException) "Není připojení k internetu nebo ke Googlu" else e.message ?: "Nepovedlo se")

    lateinit var run: (suspend () -> Unit, Boolean) -> Unit
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val action = waiting
        waiting = null
        if (result.resultCode != Activity.RESULT_OK && result.data == null) {
            onError("Přihlášení bylo zrušeno")
        } else {
            try {
                auth.finish(result.data as Intent?)
                action?.let { run(it, false) }
            } catch (e: SyncException) {
                fail(e)
            } catch (e: IOException) {
                fail(e)
            }
        }
    }
    run = { action, mayAsk ->
        scope.launch {
            try {
                // Souhlas se ověří předem, samotná synchronizace ho jen ohlásí ve stavu.
                withContext(Dispatchers.IO) { auth.token() }
                withContext(Dispatchers.IO) { action() }
            } catch (e: ConsentNeededException) {
                val intent = e.intent
                if (mayAsk && intent != null) {
                    waiting = action
                    launcher.launch(IntentSenderRequest.Builder(intent.intentSender).build())
                } else {
                    fail(e)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }
    return { action -> run(action, true) }
}

/** Nastavení → Záloha a synchronizace. */
@Composable
fun SyncSettings(onRestored: () -> Unit) {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val device = container.device
    val enabled by device.enabledFlow.collectAsState()
    val status by container.sync.status.collectAsState()
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var others by remember { mutableStateOf<List<OtherPhone>?>(null) }
    var points by remember { mutableStateOf<List<RestorePoint>?>(null) }
    var restore by remember { mutableStateOf<RestorePoint?>(null) }
    var confirmOff by remember { mutableStateOf(false) }

    val google = rememberGoogleAction { message = it; working = false }
    fun start(action: suspend () -> Unit) {
        working = true
        google {
            action()
            working = false
        }
    }

    SyncSection(
        enabled = enabled,
        status = status,
        working = working,
        account = device.account,
        smsHere = remember(status, enabled) { device.sendsReminders },
        smsPhone = remember(status, enabled) { device.smsDeviceName },
        onEnable = {
            start {
                val found = container.sync.otherPhones()
                val empty = container.db.clients().count() == 0 && container.db.appointments().all().isEmpty()
                if (found.isEmpty() || empty) container.sync.enable(replaceLocal = false) else others = found
            }
        },
        onSync = { start { container.sync.sync() } },
        onTakeSms = { start { container.sync.takeSms() } },
        onRestore = { start { points = container.sync.restorePoints() } },
        onDisable = { confirmOff = true },
    )

    others?.let { list ->
        JoinDialog(list, onDismiss = { others = null }) { replace ->
            others = null
            start {
                container.sync.enable(replaceLocal = replace)
                onRestored()
            }
        }
    }
    points?.let { list ->
        AlertDialog(
            onDismissRequest = { points = null },
            title = { Text("Obnovit starší stav") },
            text = {
                if (list.isEmpty()) {
                    Text("Zatím tu není žádná starší kopie. Ukládá se jednou denně, před první změnou dne.")
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(list, key = { it.fileId }) { p ->
                            Text(
                                p.label,
                                Modifier.fillMaxWidth().clickable {
                                    points = null
                                    restore = p
                                }.padding(vertical = 14.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { points = null }) { Text("Zavřít") } },
        )
    }
    restore?.let { p ->
        AlertDialog(
            onDismissRequest = { restore = null },
            title = { Text("Vrátit data ke kopii?") },
            text = {
                Text(
                    "Termíny, kartotéka, chemie i nastavení se vrátí ke stavu ${p.label}, a to ve všech připojených telefonech. " +
                        "Současný stav se předtím uloží jako další kopie, takže se k němu dá vrátit.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    restore = null
                    start {
                        container.sync.restore(p)
                        message = "Data jsou obnovená."
                        onRestored()
                    }
                }) { Text("Obnovit") }
            },
            dismissButton = { TextButton(onClick = { restore = null }) { Text("Zrušit") } },
        )
    }
    if (confirmOff) {
        val reminders = !device.sendsReminders
        AlertDialog(
            onDismissRequest = { confirmOff = false },
            title = { Text("Odpojit tento telefon?") },
            text = {
                Text(
                    "Data zůstanou v telefonu i na Google Disku, ale změny se přestanou zálohovat a přenášet." +
                        if (reminders) " Automatické SMS připomínky se v tomto telefonu vypnou, aby neodcházely ze dvou telefonů." else "",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmOff = false
                    start {
                        container.sync.disable()
                        if (reminders) container.settings.remindersEnabled = false
                        onRestored()
                    }
                }) { Text("Odpojit") }
            },
            dismissButton = { TextButton(onClick = { confirmOff = false }) { Text("Zrušit") } },
        )
    }
    message?.let { text ->
        AlertDialog(
            onDismissRequest = { message = null },
            title = { Text("Záloha a synchronizace") },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } },
        )
    }
}

@Composable
internal fun JoinDialog(phones: List<OtherPhone>, onDismiss: () -> Unit, onChoose: (replace: Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Na účtu už jsou data") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                phones.take(3).forEach {
                    Text("${it.name}: termínů ${it.appointments}, klientů ${it.clients} (uloženo ${timeLabel(it.savedAt)})")
                }
                Text(
                    "Převzít z účtu: data v tomto telefonu se nahradí. Hodí se, když jsou tu jen zkušební data. " +
                        "Předtím se uloží jejich kopie.",
                )
                Text("Spojit obojí: nic se nesmaže. Co je na obou místech, zůstane jednou, podle účtu.")
                Button(onClick = { onChoose(true) }, Modifier.fillMaxWidth()) { Text("Převzít z účtu") }
                OutlinedButton(onClick = { onChoose(false) }, Modifier.fillMaxWidth()) { Text("Spojit obojí") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}

/** Vzhled části nastavení, bez vazby na data. */
@Composable
internal fun SyncSection(
    enabled: Boolean,
    status: SyncStatus,
    working: Boolean,
    account: String?,
    smsHere: Boolean,
    smsPhone: String,
    onEnable: () -> Unit,
    onSync: () -> Unit,
    onTakeSms: () -> Unit,
    onRestore: () -> Unit,
    onDisable: () -> Unit,
) {
    val busy = working || status.busy
    Text("Záloha a synchronizace", style = MaterialTheme.typography.titleMedium)
    if (!enabled) {
        Text(
            "Po zapnutí se každá změna uloží na Google Disk a objeví se i v druhém telefonu, který zapnete se stejným " +
                "Google účtem. Data jsou ve skryté složce, kterou vidí jen tato aplikace.",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(enabled = !busy, onClick = onEnable) { Text(if (busy) "Připojuji…" else "Zapnout přes Google účet") }
        return
    }
    account?.let { Text(it) }
    Text(
        when {
            busy -> "Synchronizuji…"
            status.lastSync > 0 -> "Naposledy uloženo ${timeLabel(status.lastSync)}"
            else -> "Zatím neuloženo"
        },
    )
    status.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    OutlinedButton(enabled = !busy, onClick = onSync) {
        Text(if (status.consentNeeded) "Potvrdit přihlášení" else "Synchronizovat teď")
    }
    if (smsHere) {
        Text("SMS připomínky posílá tento telefon.")
    } else {
        Text("SMS připomínky posílá telefon $smsPhone. Tento je neposílá, aby klientům nepřišly dvakrát.")
        OutlinedButton(enabled = !busy, onClick = onTakeSms) { Text("Posílat z tohoto telefonu") }
    }
    OutlinedButton(enabled = !busy, onClick = onRestore) { Text("Obnovit starší stav") }
    TextButton(enabled = !busy, onClick = onDisable) { Text("Odpojit tento telefon") }
}
