package cz.hairmony.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.hairmony.HairmonyApp
import cz.hairmony.core.CatalogEdits
import cz.hairmony.core.TimeRange
import cz.hairmony.core.WorkHours
import cz.hairmony.data.Appointment
import cz.hairmony.data.toKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDateTime

/** Nastavení → Výchozí pracovní doba: běžný týden, klepnutím se den upraví. */
@Composable
internal fun WeekHoursSettings() {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val catalog by container.catalog.flow.collectAsState()
    val base = container.catalog.base.schedule
    val exceptions by container.workHours.exceptions.collectAsState()
    val future by produceState(emptyList<Appointment>()) {
        value = withContext(Dispatchers.IO) { container.db.appointments().inRange(LocalDateTime.now().toKey(), Long.MAX_VALUE) }
    }
    var edited by remember { mutableStateOf<DayOfWeek?>(null) }

    fun save(day: DayOfWeek, hours: List<TimeRange>) =
        container.catalog.set(CatalogEdits.hoursKey(day), WorkHours.encode(hours).takeIf { hours != base.hoursFor(day) })

    Text(
        "Platí každý týden. Jinou dobu pro konkrétní den nastavíte na hlavní obrazovce ikonou hodin, ta má přednost. " +
            "O státních svátcích se nepracuje.",
        style = MaterialTheme.typography.bodyMedium,
    )
    DayOfWeek.entries.forEach { day ->
        val hours = catalog.schedule.hoursFor(day)
        Card(onClick = { edited = day }, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(day.longCz, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text(hours.hoursLabel(), color = if (hours.isEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                Icon(Icons.Default.Edit, contentDescription = "Upravit", modifier = Modifier.padding(start = 12.dp))
            }
        }
    }

    edited?.let { day ->
        val current = catalog.schedule.hoursFor(day)
        val original = base.hoursFor(day)
        // Dny s vlastní dobou se změnou běžného týdne nemění.
        val booked = future.filter { it.start.dayOfWeek == day && it.start.toLocalDate() !in exceptions }
        HoursDialog(
            title = day.longCz,
            subtitle = "Každý týden",
            initial = current,
            offered = current.ifEmpty { original },
            outside = { hours -> if (hours == current) emptyList() else booked.outside(hours) },
            resetLabel = "Vrátit původní: ${original.hoursLabel()}".takeIf { current != original },
            onReset = {
                save(day, original)
                edited = null
            },
            onSave = {
                save(day, it)
                edited = null
            },
            onDismiss = { edited = null },
        )
    }
}
