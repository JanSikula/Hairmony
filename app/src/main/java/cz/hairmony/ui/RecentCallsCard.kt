package cz.hairmony.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import cz.hairmony.HairmonyApp
import cz.hairmony.core.CallDirection
import cz.hairmony.core.RecentCall
import cz.hairmony.data.Caller
import cz.hairmony.data.CallerClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Klientka podle posledního hovoru, nahoře v seznamu klientek. Přetažením zprava doleva (nebo šipkou)
 * se listuje na starší hovory, zpátky na novější. Ukáže i čísla, která v kartotéce nejsou.
 */
@Composable
fun RecentCallsSection(onOpen: (Long) -> Unit) {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val perm = rememberPermissionRequest(CALL_PERMISSIONS, CALL_SETTINGS_HINT)
    if (!perm.granted) {
        OutlinedButton(onClick = perm.request, modifier = Modifier.fillMaxWidth()) {
            Text("Najít klientku podle posledního hovoru")
        }
        return
    }

    val session by container.calls.session.collectAsState()
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    var calls by remember { mutableStateOf<List<RecentCall>?>(null) }
    LaunchedEffect(session, resumes) {
        suspend fun load() {
            calls = withContext(Dispatchers.IO) { runCatching { container.callLog.recent() }.getOrDefault(emptyList()) }
        }
        load()
        // Právě skončený hovor zapíše telefon do seznamu až po chvilce.
        delay(2_000)
        load()
    }

    val list = calls ?: return
    if (list.isEmpty()) {
        Text("V seznamu hovorů zatím není žádné číslo.", style = MaterialTheme.typography.bodySmall)
    } else {
        // Klientky se hledají až pro zobrazené číslo; už nalezené si karta pamatuje.
        val found = remember { mutableStateMapOf<String, Caller>() }
        RecentCallsPager(list, found, onOpen) { number ->
            if (number !in found) {
                withContext(Dispatchers.IO) { runCatching { container.callers.find(number) }.getOrNull() }?.let { found[number] = it }
            }
        }
    }
}

@Composable
internal fun RecentCallsPager(
    calls: List<RecentCall>,
    found: Map<String, Caller>,
    onOpen: (Long) -> Unit,
    lookup: suspend (String) -> Unit,
) {
    val pager = rememberPagerState(pageCount = { calls.size })
    val scope = rememberCoroutineScope()
    // Nový hovor vrátí listování na začátek; návrat z karty klientky ne.
    var newest by rememberSaveable { mutableStateOf(calls.first().number) }
    LaunchedEffect(calls.first().number) {
        if (newest != calls.first().number) {
            newest = calls.first().number
            pager.scrollToPage(0)
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        val page = pager.currentPage.coerceAtMost(calls.lastIndex)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { scope.launch { pager.animateScrollToPage(page - 1) } }, enabled = page > 0) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Novější hovor")
            }
            Text(
                when {
                    calls[page].ongoing -> "Probíhá hovor"
                    page == 0 -> "Poslední hovor"
                    else -> "Starší hovor (${page + 1}. z ${calls.size})"
                },
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { scope.launch { pager.animateScrollToPage(page + 1) } }, enabled = page < calls.lastIndex) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Starší hovor")
            }
        }
        HorizontalPager(state = pager, verticalAlignment = Alignment.Top) { p ->
            val call = calls.getOrNull(p) ?: return@HorizontalPager
            LaunchedEffect(call.number) { lookup(call.number) }
            CallPage(call, found[call.number], onOpen)
        }
    }
}

@Composable
private fun CallPage(call: RecentCall, caller: Caller?, onOpen: (Long) -> Unit) {
    Column(
        // Pevná nejmenší výška, aby seznam pod kartou při listování neposkakoval.
        Modifier.fillMaxWidth().heightIn(min = 132.dp).padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(listOf(call.number, callTime(call)).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        if (caller == null) return@Column
        if (caller.clients.isEmpty()) {
            Text(call.contactName.ifBlank { "Neznámé číslo" }, style = MaterialTheme.typography.titleMedium)
            Text("Číslo není v kartotéce.", style = MaterialTheme.typography.bodyMedium)
        }
        caller.clients.forEach { c ->
            Text(c.name, style = MaterialTheme.typography.titleMedium)
            ClientInfo(c)
            c.clientId?.let { id -> Button(onClick = { onOpen(id) }) { Text("Otevřít kartu") } }
        }
    }
}

@Composable
private fun ClientInfo(c: CallerClient) {
    c.lastVisit?.let { Text("Naposledy ${it.toLocalDate().fullDate()}", style = MaterialTheme.typography.bodyMedium) }
    c.nextStart?.let {
        Text("Objednáno: ${it.toLocalDate().dayLabel()} ${it.time()}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
    if (c.lastVisit == null && c.nextStart == null) Text("Zatím bez návštěvy.", style = MaterialTheme.typography.bodyMedium)
}

/** „příchozí dnes 10:32“ */
private fun callTime(call: RecentCall): String {
    if (call.ongoing) return ""
    val direction = when (call.direction) {
        CallDirection.INCOMING -> "příchozí "
        CallDirection.OUTGOING -> "odchozí "
        CallDirection.MISSED -> "zmeškaný "
        null -> ""
    }
    val today = LocalDate.now()
    val day = when (val d = call.at.toLocalDate()) {
        today -> "dnes"
        today.minusDays(1) -> "včera"
        else -> d.dayLabel()
    }
    return "$direction$day ${call.at.time()}"
}
