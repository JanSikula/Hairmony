package cz.hairmony.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cz.hairmony.HairmonyApp
import cz.hairmony.core.CatalogEdits
import cz.hairmony.core.HairLength
import cz.hairmony.core.PriceType
import cz.hairmony.core.Service
import cz.hairmony.core.ServiceForm
import cz.hairmony.data.Recalculation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Nastavení → Ceník a časy úkonů: seznam úkonů, klepnutím se úkon upraví. */
@Composable
internal fun PriceListSettings(onBack: () -> Unit) {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val store = container.catalog
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<Recalculation?>(null) }
    var recalculating by remember { mutableStateOf(false) }

    /** Přepočítá naplánované termíny. Doběhne, i když člověk mezitím odejde. [always] = výsledek ukázat i beze změny. */
    fun recalculate(always: Boolean) {
        recalculating = true
        scope.launch {
            val r = runCatching { withContext(NonCancellable + Dispatchers.IO) { container.priceUpdate.recalculate() } }
            recalculating = false
            r.onSuccess { if (always || it.changed > 0) result = it }
                .onFailure { result = Recalculation(-1, emptyList()) }
        }
    }
    val catalog by store.flow.collectAsState()
    var editedId by rememberSaveable { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    editedId?.let { id ->
        val base = store.base.findService(id)
        ServiceEditor(
            service = catalog.findService(id) ?: CatalogEdits.blank(id),
            isNew = catalog.findService(id) == null,
            canReset = base != null && store.isEdited(CatalogEdits.serviceKey(id)),
            onSave = { s ->
                // Stejné hodnoty jako v ceníku aplikace nejsou úprava.
                store.set(CatalogEdits.serviceKey(id), CatalogEdits.encode(s).takeIf { s != base })
                editedId = null
                recalculate(always = false)
            },
            onReset = {
                store.set(CatalogEdits.serviceKey(id), null)
                editedId = null
                recalculate(always = false)
            },
            onBack = { editedId = null },
        )
        return
    }

    SettingsScaffold(
        title = SettingsSection.PRICES.title,
        onBack = onBack,
        floatingButton = {
            ExtendedFloatingActionButton(
                onClick = { editedId = CatalogEdits.CUSTOM_PREFIX + UUID.randomUUID().toString().take(8) },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Přidat úkon") },
            )
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Hodnoty jsou pro krátké / polodlouhé / dlouhé vlasy. Klepnutím úkon upravíte. " +
                            "Změna ceny nebo času se hned promítne i do naplánovaných termínů. Proběhlé a zaplacené se nemění.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(onClick = { recalculate(always = true) }, enabled = !recalculating) {
                        Text(if (recalculating) "Přepočítávám…" else "Přepočítat naplánované termíny")
                    }
                }
            }
            items(catalog.services, key = { it.id }) { s -> ServiceCard(s) { editedId = s.id } }
        }
    }

    result?.let { r ->
        AlertDialog(
            onDismissRequest = { result = null },
            title = { Text("Naplánované termíny") },
            text = { Text(recalculationText(r), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { result = null }) { Text("OK") } },
        )
    }
}

internal fun recalculationText(r: Recalculation): String = when {
    r.changed < 0 -> "Přepočet se nepovedl. Zkuste ho znovu tlačítkem Přepočítat naplánované termíny."
    r.changed == 0 -> "Všechny naplánované termíny už ceníku odpovídají."
    else -> buildString {
        append("Přepočítané podle ceníku: ${r.changed}.")
        if (r.conflicts.isNotEmpty()) {
            append("\n\nTyto termíny jsou teď delší a zasahují do jiného termínu nebo mimo pracovní dobu, zkontrolujte je:")
            r.conflicts.forEach { append("\n• ${it.start.toLocalDate().dayLabel()} ${it.start.time()}–${it.end.time()} ${it.clientName}") }
        }
    }
}

@Composable
private fun ServiceCard(s: Service, onClick: () -> Unit) {
    fun values(m: Map<HairLength, Int?>): String {
        val v = HairLength.entries.map { m[it] }
        return if (v.distinct().size == 1) "${v.first()}" else v.joinToString(" / ") { it?.toString() ?: "–" }
    }
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(s.name, fontWeight = FontWeight.SemiBold)
            Text(if (s.priceType == PriceType.HOURLY) "${s.hourlyRate} Kč za hodinu" else "${values(s.priceByLength)} Kč")
            val time = when {
                s.priceType == PriceType.HOURLY -> "délka se zadává při objednání"
                s.workMinByLength.values.all { it == 0 } -> "bez času navíc"
                else -> "${values(s.workMinByLength)} min"
            }
            Text(
                time + if (s.waitAfterMin > 0) " + ${s.waitAfterMin} min působení" else "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (s.hidden) {
                Text("Nenabízí se", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun ServiceEditor(
    service: Service,
    isNew: Boolean,
    canReset: Boolean,
    onSave: (Service) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
) {
    val original = remember { ServiceForm.of(service) }
    var form by remember { mutableStateOf(original) }
    var showError by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val error = form.error()

    fun back() {
        if (form == original) onBack() else confirmLeave = true
    }
    BackHandler(onBack = ::back)

    SettingsScaffold(
        title = if (isNew) "Nový úkon" else "Upravit úkon",
        onBack = ::back,
        actions = {
            TextButton(onClick = { if (error == null) onSave(form.toService(service)) else showError = true }) { Text("Uložit") }
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (showError && error != null) Text(error, color = MaterialTheme.colorScheme.error)
            OutlinedTextField(
                value = form.name,
                onValueChange = { form = form.copy(name = it) },
                label = { Text("Název") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (form.hourly) {
                NumberField(form.hourlyRate, { form = form.copy(hourlyRate = it) }, Modifier.fillMaxWidth(), "Cena za hodinu (Kč)")
                Text("Délku zadáte při objednání.", style = MaterialTheme.typography.bodySmall)
            } else {
                val per = if (service.priceType == PriceType.PER_UNIT) " za 1 ${service.unit ?: "kus"}" else ""
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HairLength.entries.forEach {
                        Text(it.label, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
                    }
                }
                LengthRow("Cena$per (Kč)", form.price) { form = form.copy(price = it) }
                LengthRow("Čas práce$per (min)", form.work) { form = form.copy(work = it) }
                LengthRow("Čas práce při nízké náročnosti (min), prázdné = stejný", form.workLow) { form = form.copy(workLow = it) }
                Text(
                    "Když se úkon pro některou délku vlasů nedělá, nechte u ní cenu i čas prázdné.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            NumberField(form.wait, { form = form.copy(wait = it) }, Modifier.fillMaxWidth(), "Působení po úkonu (min)")
            Text(
                "Během působení jde objednat další klientku. Bez působení nechte 0.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (CatalogEdits.isCustom(service.id)) {
                SwitchRow("Nabízet v novém termínu (Přidat další úkon)", !form.hidden) { form = form.copy(hidden = !it) }
            }
            service.note?.let { Text("Poznámka v ceníku: $it", style = MaterialTheme.typography.bodySmall) }
            if (canReset) OutlinedButton(onClick = { confirmReset = true }) { Text("Vrátit původní hodnoty") }
        }
    }

    if (confirmLeave) {
        ConfirmDialog("Zahodit změny?", "Úprava úkonu není uložená.", "Zahodit", { confirmLeave = false }, onBack)
    }
    if (confirmReset) {
        ConfirmDialog(
            "Vrátit původní hodnoty?",
            "Cena, časy i název úkonu budou zase takové, jaké jsou v aplikaci od začátku.",
            "Vrátit",
            { confirmReset = false },
            onReset,
        )
    }
}

/** Popisek a tři políčka: krátké, polodlouhé, dlouhé vlasy. */
@Composable
private fun LengthRow(label: String, values: Map<HairLength, String>, onChange: (Map<HairLength, String>) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HairLength.entries.forEach { len ->
                NumberField(values[len].orEmpty(), { onChange(values + (len to it)) }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun NumberField(value: String, onChange: (String) -> Unit, modifier: Modifier, label: String? = null) {
    OutlinedTextField(
        value = value,
        onValueChange = { t -> onChange(t.filter { it.isDigit() }.take(5)) },
        label = label?.let { { Text(it) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}
