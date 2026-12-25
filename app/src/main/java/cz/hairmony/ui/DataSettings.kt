package cz.hairmony.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cz.hairmony.HairmonyApp
import cz.hairmony.core.ImportReport
import cz.hairmony.data.MigrationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Nastavení → Historie klientek: načtení kartotéky a převzetí naplánovaných termínů. */
@Composable
internal fun HistorySettings() {
    val context = LocalContext.current
    val container = (context.applicationContext as HairmonyApp).container
    val job = rememberDataJob()
    var uris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var pendingFuture by remember { mutableIntStateOf(0) }
    var confirmMigration by remember { mutableStateOf(false) }
    val calendarChosen = container.settings.calendarId >= 0
    LaunchedEffect(job.busy) {
        if (!job.busy) pendingFuture = withContext(Dispatchers.IO) { runCatching { container.migration.pending().size }.getOrDefault(0) }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris = it }

    Text(
        "Načte klientky, návštěvy a receptury. Vyberte buď připravený soubor kartotéky (.json, " +
            "už spárované klientky a návštěvy), nebo najednou dva soubory: kalendář (.ics, " +
            "calendar.google.com → Nastavení → Import a export → Exportovat) a kontakty (.csv, " +
            "contacts.google.com → Exportovat → Google CSV). " +
            "Kartotéka se při každém načtení nahradí, termíny z aplikace zůstanou. Smazaní klienti se nevrátí.",
        style = MaterialTheme.typography.bodySmall,
    )
    OutlinedButton(enabled = !job.busy, onClick = { launcher.launch(arrayOf("*/*")) }) {
        Text(if (job.busy) "Načítám…" else "Načíst historii ze souborů")
    }
    if (pendingFuture > 0) {
        HorizontalDivider()
        Text(
            "V importované historii je $pendingFuture naplánovaných termínů ze starého kalendáře. " +
                "Převzetím se z nich stanou běžné termíny aplikace: zůstane začátek a úkony, konec a cena " +
                "se spočítají z ceníku podle úkonů a náročnosti ze souboru (jinak polodlouhé vlasy), klientky dostanou SMS připomínku a aplikace " +
                "termíny zapíše do vybraného kalendáře.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (!calendarChosen) {
            Text("Nejdřív v Nastavení → Kalendáře vyberte kalendář pro termíny.", color = MaterialTheme.colorScheme.error)
        }
        OutlinedButton(enabled = !job.busy && calendarChosen, onClick = { confirmMigration = true }) {
            Text("Převzít $pendingFuture naplánovaných termínů")
        }
    }

    if (uris.isNotEmpty()) {
        val chosen = uris
        ConfirmDialog(
            title = "Načíst historii?",
            text = "Vybráno souborů: ${chosen.size}. Dosavadní kartotéka se nahradí novou. Termíny z aplikace zůstanou.",
            confirm = "Načíst",
            onDismiss = { uris = emptyList() },
        ) {
            job.run {
                val texts = chosen.map { u ->
                    context.contentResolver.openInputStream(u)?.use { it.readBytes().decodeToString() }
                        ?: error("Soubor nejde otevřít")
                }
                historyReportText(container.history.import(texts))
            }
        }
    }
    if (confirmMigration) {
        ConfirmDialog(
            title = "Převzít naplánované termíny?",
            text = "Do aplikace a do vybraného kalendáře se zapíše $pendingFuture termínů. " +
                "Ve starém kalendáři zůstanou, smažte je tam až po kontrole. " +
                "Pokud jste do nového kalendáře už naimportovali soubor .ics, smažte tyto události z něj, " +
                "jinak tam budou dvakrát.",
            confirm = "Převzít",
            onDismiss = { confirmMigration = false },
        ) { job.run { migrationText(container.migration.migrate()) } }
    }
}

/** Nastavení → Údržba a testování. */
@Composable
internal fun MaintenanceSettings() {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val job = rememberDataJob()
    // true = termíny, false = kartotéka
    var confirmDelete by remember { mutableStateOf<Boolean?>(null) }

    Text("Kalendář", style = MaterialTheme.typography.titleMedium)
    OutlinedButton(enabled = !job.busy, onClick = {
        job.run {
            val (fixed, error) = container.appointments.syncCalendar(force = true)
            when {
                error != null -> "Chyba: zápis do kalendáře se nepovedl ($error). Zapsáno: $fixed"
                fixed == 0 -> "Všechny budoucí termíny už ve vybraném kalendáři jsou."
                else -> "Do kalendáře zapsáno termínů: $fixed"
            }
        }
    }) { Text("Zapsat chybějící termíny do kalendáře") }

    HorizontalDivider()
    Text("Mazání dat", style = MaterialTheme.typography.titleMedium)
    Text(
        "Pro testování. Termíny se smažou z aplikace i z vybraného kalendáře. Zapsané tržby zůstanou.",
        style = MaterialTheme.typography.bodySmall,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = !job.busy, onClick = { confirmDelete = true }) { Text("Smazat všechny termíny") }
        OutlinedButton(enabled = !job.busy, onClick = { confirmDelete = false }) { Text("Smazat kartotéku") }
    }

    confirmDelete?.let { appointmentsToo ->
        val synced = container.device.enabled
        val everywhere = if (synced) ", a to i v druhém telefonu" else ""
        val undo = if (synced) "Předtím se uloží kopie, vrátit se dá přes Obnovit starší stav." else "Nejde to vrátit."
        ConfirmDialog(
            title = if (appointmentsToo) "Smazat všechny termíny?" else "Smazat kartotéku?",
            text = if (appointmentsToo) "Smažou se všechny termíny v aplikaci a jejich události ve vybraném kalendáři$everywhere. $undo"
            else "Smažou se všechny klientky, historie návštěv a receptury, i u dřív smazaných klientů$everywhere. Termíny zůstanou. " +
                if (synced) undo else "Kartotéku jde znovu načíst ze souborů, vrátí se tím ale i dřív smazaní klienti.",
            confirm = "Smazat",
            onDismiss = { confirmDelete = null },
        ) {
            job.run {
                container.sync.copyBeforeDelete()
                if (appointmentsToo) "Smazáno termínů: ${container.appointments.deleteAll()}"
                else {
                    container.history.dao.clearAll()
                    "Kartotéka smazána."
                }
            }
        }
    }
}

private fun migrationText(r: MigrationResult): String = buildString {
    appendLine("Převzato termínů: ${r.created}")
    if (r.skipped > 0) appendLine("Už v aplikaci byly: ${r.skipped}")
    if (r.withoutCalendar > 0) appendLine("Nezapsáno do kalendáře: ${r.withoutCalendar}, důvod: ${r.calendarError ?: "neznámý"}")
    if (r.failed.isNotEmpty()) {
        appendLine("Nepodařilo se převést (zkratka bez úkonu):")
        append(r.failed.joinToString("\n"))
    }
}.trim()

private fun historyReportText(r: ImportReport): String = buildString {
    appendLine("Návštěv: ${r.visits} (z ${r.eventsTotal} událostí v kalendáři)")
    appendLine("Klientek: ${r.clients}, z toho s kontaktem ${r.clientsFromContacts}")
    appendLine("Návštěv přiřazených ke kontaktu: ${r.visitsMatchedToContact}")
    appendLine("Receptur přiřazených k návštěvě: ${r.recipesMatchedToVisit} z ${r.recipesTotal}")
    if (r.skippedDeleted > 0) appendLine("Smazaní klienti, kteří se nevrátili: ${r.skippedDeleted}")
    if (r.ambiguousNames.isNotEmpty()) {
        appendLine()
        appendLine("Jméno sedí na víc kontaktů (zůstává pod jménem z kalendáře):")
        appendLine(r.ambiguousNames.entries.take(15).joinToString(", ") { "${it.key} ${it.value}×" })
    }
    if (r.skippedCodes.isNotEmpty()) {
        appendLine()
        appendLine("Přeskočené zkratky (nejsou úkony):")
        append(r.skippedCodes.entries.take(15).joinToString(", ") { "${it.key} ${it.value}×" })
    }
}.trim()
