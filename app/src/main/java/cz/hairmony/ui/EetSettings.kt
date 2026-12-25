package cz.hairmony.ui

import android.Manifest
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import cz.hairmony.HairmonyApp
import cz.hairmony.core.EetCertificateInfo
import cz.hairmony.core.EetEnvironment
import cz.hairmony.core.EetRules
import cz.hairmony.core.EetSigner
import cz.hairmony.eet.EetNotice
import cz.hairmony.eet.EetProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant

val NOTIFICATION_PERMISSIONS = arrayOf(Manifest.permission.POST_NOTIFICATIONS)
const val NOTIFICATION_SETTINGS_HINT = "Povolte v nastavení aplikace Oznámení → Povolit oznámení."

/** Pokladní certifikát má pár kB, větší soubor je omyl. */
private const val MAX_P12 = 200_000

/** Nastavení → Tržby (EET). */
@Composable
internal fun EetSettings() {
    val context = LocalContext.current
    val container = (context.applicationContext as HairmonyApp).container
    val store = container.eetStore
    val profile by store.flow.collectAsState()
    val registering by container.device.eetDeviceFlow.collectAsState()
    val here = registering == container.device.id
    val notices = rememberPermissionRequest(NOTIFICATION_PERMISSIONS, NOTIFICATION_SETTINGS_HINT)
    val job = rememberDataJob()
    var reload by remember { mutableIntStateOf(0) }
    // Dvojice: už se zjistilo, a certifikát (null = v telefonu není).
    val certificate by produceState<Pair<Boolean, EetCertificateInfo?>>(false to null, reload, profile.environment) {
        value = true to withContext(Dispatchers.IO) { container.eetKeys.info(profile.environment) }
    }
    var file by remember { mutableStateOf<Uri?>(null) }
    var confirmHere by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file = it }

    EetSettingsContent(
        profile = profile,
        certificateKnown = certificate.first,
        certificate = certificate.second,
        now = Instant.now(),
        here = here,
        registeringName = if (registering.isEmpty()) null else container.device.eetDeviceName,
        noticesGranted = notices.granted,
        busy = job.busy,
        onProfile = { store.profile = it },
        onLoad = { picker.launch(arrayOf("*/*")) },
        onRemove = { confirmRemove = true },
        onHere = { if (registering.isEmpty()) job.run { container.sync.takeEet(); "Tržby teď eviduje tento telefon." } else confirmHere = true },
        onCheck = { job.run { container.eet.verifyConnection() } },
        onNotices = notices.request,
    )

    file?.let { uri ->
        PasswordDialog(onDismiss = { file = null }) { password ->
            file = null
            job.run {
                val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                    input.readNBytesCompat(MAX_P12 + 1)
                } ?: error("Soubor nejde otevřít")
                if (bytes.size > MAX_P12) error("Tohle není soubor s certifikátem")
                val chars = password.toCharArray()
                val info = try {
                    container.eetKeys.import(bytes, chars, store.profile.environment)
                } finally {
                    chars.fill('\u0000')
                    bytes.fill(0)
                }
                // První telefon s certifikátem tržby rovnou eviduje, další se musí přepnout ručně.
                if (container.device.eetDevice.isEmpty()) container.sync.takeEet()
                container.eet.sendPending(force = true)
                EetNotice.update(context)
                reload++
                "Certifikát pro ${info.eic} je načtený, platí do ${info.validTo.date()}. " +
                    "Soubor .p12 z telefonu smažte a uschovejte ho na bezpečném místě."
            }
        }
    }
    if (confirmHere) {
        ConfirmDialog(
            title = "Evidovat tržby z tohoto telefonu?",
            text = "Telefon ${container.device.eetDeviceName} přestane tržby zapisovat i odesílat. " +
                "Nejdřív v něm zkontrolujte, že nečeká žádná neodeslaná tržba, a na obou telefonech synchronizujte data.",
            confirm = "Evidovat tady",
            onDismiss = { confirmHere = false },
        ) {
            job.run {
                container.sync.takeEet()
                "Tržby teď eviduje tento telefon."
            }
        }
    }
    if (confirmRemove) {
        ConfirmDialog(
            title = "Odebrat certifikát?",
            text = "Bez certifikátu nejde tržby zapisovat ani odeslat ty, které ještě čekají. Zapsané tržby zůstanou.",
            confirm = "Odebrat",
            onDismiss = { confirmRemove = false },
        ) {
            job.run {
                container.eetKeys.remove(store.profile.environment)
                reload++
                "Certifikát je odebraný."
            }
        }
    }
}

private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (out.size() < limit) {
        val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}

private fun Instant.date(): String = atZone(EetSigner.ZONE).toLocalDate().let { "${it.shortDate()} ${it.year}" }

/** Vzhled nastavení tržeb, bez vazby na data. */
@Composable
internal fun EetSettingsContent(
    profile: EetProfile,
    certificateKnown: Boolean,
    certificate: EetCertificateInfo?,
    now: Instant,
    here: Boolean,
    /** Telefon, který tržby eviduje, nebo null, když ještě není určený. */
    registeringName: String?,
    noticesGranted: Boolean,
    busy: Boolean,
    onProfile: (EetProfile) -> Unit,
    onLoad: () -> Unit,
    onRemove: () -> Unit,
    onHere: () -> Unit,
    onCheck: () -> Unit,
    onNotices: () -> Unit,
) {
    val small = MaterialTheme.typography.bodySmall
    val red = MaterialTheme.colorScheme.error

    Text("Provoz", style = MaterialTheme.typography.titleMedium)
    RadioRow("Testovací", "Tržby jdou na zkušební server Finanční správy a neplatí.", profile.environment == EetEnvironment.TEST) {
        onProfile(profile.copy(chosen = EetEnvironment.TEST))
    }
    RadioRow(
        "Ostrý",
        if (EetEnvironment.LIVE_ALLOWED) "Skutečná evidence tržeb." else "Zatím vypnutý, zapne se až v další verzi aplikace.",
        profile.environment == EetEnvironment.LIVE,
        enabled = EetEnvironment.LIVE_ALLOWED,
    ) { onProfile(profile.copy(chosen = EetEnvironment.LIVE)) }

    HorizontalDivider()
    Text("Certifikát", style = MaterialTheme.typography.titleMedium)
    if (certificate != null) {
        Text("EIČ ${certificate.eic}, platí do ${certificate.validTo.date()}")
        if (certificate.expired(now)) {
            Text("Platnost skončila, načtěte nový.", color = red)
        } else if (certificate.expiresSoon(now)) {
            Text("Platnost brzy skončí. Nový si vygenerujte na portálu MOJE daně.", color = red)
        }
        OutlinedButton(enabled = !busy, onClick = onLoad) { Text("Načíst nový certifikát") }
        TextButton(enabled = !busy, onClick = onRemove) { Text("Odebrat certifikát") }
    } else if (certificateKnown) {
        Text(
            if (profile.environment == EetEnvironment.TEST) "Načtěte testovací certifikát (soubor .p12) z webu eet.gov.cz, Pro vývojáře."
            else "Načtěte soubor .p12 vygenerovaný na portálu MOJE daně.",
        )
        OutlinedButton(enabled = !busy, onClick = onLoad) { Text("Načíst certifikát .p12") }
    }
    Text("Certifikát zůstává jen v tomto telefonu, do zálohy ani na Google Disk se neukládá. Heslo si aplikace nepamatuje.", style = small)

    HorizontalDivider()
    Text("Kdo tržby eviduje", style = MaterialTheme.typography.titleMedium)
    if (here) {
        Text("Tržby eviduje tento telefon.")
    } else {
        Text(
            if (registeringName == null) "Zatím žádný telefon."
            else "Tržby eviduje telefon $registeringName. Tento je jen ukazuje, aby neodešly dvakrát.",
        )
        OutlinedButton(enabled = !busy && certificate != null, onClick = onHere) { Text("Evidovat z tohoto telefonu") }
        if (certificateKnown && certificate == null) Text("Nejdřív načtěte certifikát.", style = small)
    }

    HorizontalDivider()
    Text("Provozovna", style = MaterialTheme.typography.titleMedium)
    // Rozepsaný text drží políčko samo, jinak by při rychlém psaní skákal kurzor.
    ProfileField("Číslo evidenční jednotky (provozovny)", profile.unitId, EetRules::unitError, KeyboardType.Number) {
        onProfile(profile.copy(unitId = it.trim()))
    }
    Text("Přidělí ho portál MOJE daně. Pro zkoušení stačí 11.", style = small)
    ProfileField("Označení pokladny", profile.registerId, EetRules::registerError) { onProfile(profile.copy(registerId = it.trim())) }
    ProfileField("Název nebo jméno na účtenku", profile.name, lines = 3) { onProfile(profile.copy(name = it)) }
    ProfileField("Adresa na účtenku", profile.address, lines = 3) { onProfile(profile.copy(address = it)) }
    ProfileField("IČO na účtenku", profile.ico, EetRules::icoError, KeyboardType.Number) { onProfile(profile.copy(ico = it.trim())) }
    Text("Název i adresu jde klávesou Enter rozdělit na víc řádků.", style = small)
    OutlinedButton(enabled = !busy && here && certificate != null, onClick = onCheck) {
        Text(if (busy) "Pracuji…" else "Vyzkoušet spojení")
    }

    HorizontalDivider()
    Text("Upozornění", style = MaterialTheme.typography.titleMedium)
    Text("Tržba se musí odeslat do 48 hodin. Když to nejde, telefon upozorní po 24 a 42 hodinách.")
    if (noticesGranted) {
        Text("Oznámení jsou povolená.", style = small)
    } else {
        Text("Bez povolení oznámení uvidíte upozornění jen v otevřené aplikaci.", color = red)
        OutlinedButton(onClick = onNotices) { Text("Povolit oznámení") }
    }
}

@Composable
private fun ProfileField(
    label: String,
    value: String,
    error: (String) -> String? = { null },
    keyboard: KeyboardType = KeyboardType.Text,
    /** Víc než 1 = Enter udělá nový řádek a políčko roste. */
    lines: Int = 1,
    onChange: (String) -> Unit,
) {
    var text by remember { mutableStateOf(value) }
    val problem = if (text.isBlank()) null else error(text.trim())
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            onChange(it)
        },
        label = { Text(label) },
        singleLine = lines == 1,
        maxLines = lines,
        isError = problem != null,
        supportingText = problem?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PasswordDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    // Schválně ne rememberSaveable: heslo se nesmí dostat do stavu, který systém ukládá.
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Heslo k certifikátu") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Heslo, které patří k souboru .p12. Použije se jen teď a neuloží se.")
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Heslo") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(password) }) { Text("Načíst") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}
