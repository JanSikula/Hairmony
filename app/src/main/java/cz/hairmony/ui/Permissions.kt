package cz.hairmony.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import cz.hairmony.calls.CallMonitor

val SMS_PERMISSIONS = arrayOf(Manifest.permission.SEND_SMS)
val CALENDAR_PERMISSIONS = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
val CONTACTS_PERMISSIONS = arrayOf(Manifest.permission.WRITE_CONTACTS)
val CALL_PERMISSIONS = CallMonitor.PERMISSIONS
const val CALL_SETTINGS_HINT =
    "Android se už neptá, nebo povolení blokuje jako omezené nastavení.\n\n" +
        "1. Klepněte na „Otevřít nastavení“.\n" +
        "2. Otevřete Oprávnění a povolte Telefon a Seznamy hovorů.\n" +
        "3. Když povolit nejdou, vraťte se o krok zpět, vpravo nahoře klepněte na ⋮, zvolte " +
        "„Povolit omezená nastavení“ a zkuste to znovu."
const val CONTACTS_SETTINGS_HINT = "Povolte v nastavení aplikace Oprávnění → Kontakty → Povolit."

const val SMS_SETTINGS_HINT =
    "Android povolení SMS nepustil. U aplikací instalovaných mimo Obchod Play je to tzv. omezené nastavení.\n\n" +
        "1. Klepněte na „Otevřít nastavení“.\n" +
        "2. Vpravo nahoře klepněte na ⋮ a zvolte „Povolit omezená nastavení“ (potvrďte otiskem nebo PINem).\n" +
        "3. Otevřete Oprávnění → SMS → Povolit.\n\n" +
        "Pokud položka ⋮ chybí, zkuste nejdřív v Oprávnění klepnout na SMS, pak se v menu objeví."

const val CALENDAR_SETTINGS_HINT =
    "Android už se znovu neptá. V nastavení aplikace otevřete Oprávnění → Kalendář → Povolit."

/** Stav jedné skupiny oprávnění (SMS, nebo kalendář) a funkce, která o ni požádá. */
class PermissionRequest(val granted: Boolean, val request: () -> Unit)

fun Context.hasPermissions(permissions: Array<String>): Boolean =
    permissions.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

internal fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

fun Context.openAppSettings() {
    startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

/**
 * Žádost o jednu skupinu oprávnění. Když Android už systémový dotaz neukáže
 * (zamítnuto natrvalo nebo „omezené nastavení“), ukáže návod a tlačítko do nastavení aplikace.
 * Stav se znovu načte po návratu do aplikace.
 */
@Composable
fun rememberPermissionRequest(permissions: Array<String>, settingsHint: String): PermissionRequest {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(context.hasPermissions(permissions)) }
    var showSettings by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        granted = context.hasPermissions(permissions)
        onPauseOrDispose { }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = context.hasPermissions(permissions)
        if (!granted) {
            val activity = context.findActivity()
            val canAskAgain = activity != null && permissions.any {
                ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED &&
                    ActivityCompat.shouldShowRequestPermissionRationale(activity, it)
            }
            if (!canAskAgain) showSettings = true
        }
    }

    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("Povolení v nastavení") },
            text = { Text(settingsHint) },
            confirmButton = {
                TextButton(onClick = {
                    showSettings = false
                    context.openAppSettings()
                }) { Text("Otevřít nastavení") }
            },
            dismissButton = { TextButton(onClick = { showSettings = false }) { Text("Teď ne") } },
        )
    }

    return PermissionRequest(granted) { launcher.launch(permissions) }
}
