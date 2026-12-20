package cz.hairmony.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cz.hairmony.HairmonyApp
import cz.hairmony.core.GridRow
import cz.hairmony.core.HairLength
import cz.hairmony.core.PhoneType
import cz.hairmony.core.Phase
import cz.hairmony.core.Phones
import cz.hairmony.core.PriceCalculator
import cz.hairmony.core.PriceType
import cz.hairmony.core.Slot
import cz.hairmony.core.SlotFinder
import cz.hairmony.core.VisitItem
import cz.hairmony.core.VisitPlan
import cz.hairmony.data.Appointment
import cz.hairmony.data.ReminderStatus
import cz.hairmony.data.encodeItems
import cz.hairmony.data.toKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

sealed interface GridUi {
    data object Loading : GridUi
    data class Error(val message: String) : GridUi
    data class Ready(val rows: List<GridRow>) : GridUi
}

/** Rozpracovaný nový termín: klientka, úkony a hledání volného času. */
class BookingViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as HairmonyApp).container
    val catalog = container.catalog
    private val calculator = PriceCalculator(catalog)

    var clientName by mutableStateOf("")
    var phone by mutableStateOf("")
    var lookupKey by mutableStateOf<String?>(null)
    var noSms by mutableStateOf(false)
    var length by mutableStateOf(HairLength.MEDIUM)
    var packageName by mutableStateOf<String?>(null)
    var note by mutableStateOf("")
    val items = mutableStateListOf<VisitItem>()

    /** Upravovaný termín, nebo null u nového. */
    var editing by mutableStateOf<Appointment?>(null)
        private set

    /** Čas vybraný v mřížce, klientka se vybírá až potom. */
    var pickedSlot by mutableStateOf<Slot?>(null)
    var saveToContacts by mutableStateOf(true)

    // Filtry mřížky termínů
    var hiddenParts by mutableStateOf(setOf<String>())
    var hiddenDays by mutableStateOf(setOf<DayOfWeek>())
    var fromDate by mutableStateOf(LocalDate.now())
    var grid by mutableStateOf<GridUi>(GridUi.Loading)
        private set

    val phoneType: PhoneType get() = Phones.classify(phone).type

    /** Cena a délka, nebo chyba (např. úkon se pro délku vlasů nedělá). */
    val plan: Result<VisitPlan> get() = runCatching { calculator.calculate(items.toList(), length) }

    val servicesLabel: String
        get() = packageName ?: items.joinToString(", ") { item ->
            val s = catalog.service(item.serviceId)
            when (s.priceType) {
                PriceType.PER_UNIT -> "${s.name} ×${item.quantity}"
                PriceType.HOURLY -> "${s.name} (${item.minutes ?: 0} min)"
                PriceType.FIXED -> s.name
            }
        }

    fun reset() {
        editing = null
        pickedSlot = null
        saveToContacts = true
        clientName = ""
        phone = ""
        lookupKey = null
        noSms = false
        length = HairLength.MEDIUM
        packageName = null
        note = ""
        items.clear()
        hiddenParts = emptySet()
        hiddenDays = emptySet()
        fromDate = LocalDate.now()
        grid = GridUi.Loading
    }

    /** Načte termín k úpravě: úkony, délku vlasů, poznámku a klientku. */
    fun startEdit(a: Appointment) {
        reset()
        editing = a
        clientName = a.clientName
        phone = a.phone
        lookupKey = a.contactLookupKey
        noSms = a.reminderStatus == ReminderStatus.DISABLED
        length = a.length
        note = a.note
        items.addAll(cz.hairmony.data.decodeItems(a.items))
        packageName = a.servicesLabel.takeIf { label -> catalog.packages.any { it.name == label } }
        fromDate = maxOf(LocalDate.now(), a.start.toLocalDate().minusDays(3))
    }

    /** Klientka z kartotéky. */
    fun setClient(name: String, phone: String) {
        clientName = name
        this.phone = phone
        lookupKey = null
    }

    fun setContact(c: PickedContact) {
        clientName = c.name
        phone = c.phone
        lookupKey = c.lookupKey
    }

    fun applyPackage(id: String) {
        items.clear()
        items.addAll(calculator.itemsForPackage(id))
        packageName = catalog.packageById(id)?.name
    }

    fun addService(id: String) {
        val s = catalog.service(id)
        items += when (s.priceType) {
            PriceType.HOURLY -> VisitItem(id, minutes = 60)
            PriceType.PER_UNIT -> VisitItem(id, quantity = 10)
            PriceType.FIXED -> VisitItem(id)
        }
        packageName = null
    }

    fun removeAt(index: Int) {
        items.removeAt(index)
        packageName = null
    }

    fun moveUp(index: Int) {
        if (index <= 0) return
        val x = items.removeAt(index)
        items.add(index - 1, x)
        packageName = null
    }

    fun setQuantity(index: Int, q: Int) {
        items[index] = items[index].copy(quantity = q.coerceIn(1, 99))
    }

    fun setMinutes(index: Int, m: Int?) {
        items[index] = items[index].copy(minutes = m)
    }

    fun loadGrid() {
        val p = plan.getOrNull() ?: run { grid = GridUi.Error("Nejdřív vyberte úkony"); return }
        val from = fromDate
        grid = GridUi.Loading
        viewModelScope.launch {
            grid = try {
                val (bookings, blocked) = withContext(Dispatchers.IO) {
                    container.appointments.loadSchedule(from, from.plusDays(70), excludeId = editing?.id)
                }
                val rows = withContext(Dispatchers.Default) {
                    SlotFinder(catalog).grid(from, 40, p.phases, bookings, blocked, notBefore = LocalDateTime.now())
                }
                GridUi.Ready(rows)
            } catch (e: Exception) {
                GridUi.Error(e.message ?: "Nepodařilo se načíst termíny")
            }
        }
    }

    /** Řádky mřížky po použití filtrů (nejvýš 14 dní). */
    fun visibleRows(rows: List<GridRow>): List<GridRow> = rows
        .filter { it.date.dayOfWeek !in hiddenDays }
        .map { row -> row.copy(cells = row.cells.filter { it.part.name !in hiddenParts }) }
        .filter { it.cells.isNotEmpty() }
        .take(14)

    /** Tři nejbližší termíny v různých částech dne (podle filtrů). */
    fun nearest(rows: List<GridRow>): List<Slot> =
        visibleRows(rows).flatMap { row -> row.cells.mapNotNull { it.first } }.take(3)

    /** Uloží nový termín, nebo úpravu termínu. Vrací uložený termín. */
    suspend fun book(slot: Slot): Appointment {
        val p = plan.getOrThrow()
        val normalizedPhone = Phones.classify(phone).normalized.ifEmpty { phone.trim() }
        val status = when {
            noSms -> ReminderStatus.DISABLED
            phoneType != PhoneType.MOBILE -> ReminderStatus.NO_MOBILE
            else -> editing?.reminderStatus?.takeIf { it != ReminderStatus.DISABLED && it != ReminderStatus.NO_MOBILE }
                ?: ReminderStatus.PENDING
        }
        val a = Appointment(
            clientName = clientName.trim(),
            phone = normalizedPhone,
            contactLookupKey = lookupKey,
            startKey = slot.start.toKey(),
            phases = Phase.encode(p.phases),
            durationMin = p.totalMinutes,
            hairLength = length.id,
            items = encodeItems(items.toList()),
            servicesLabel = servicesLabel,
            price = p.totalPrice,
            note = note.trim(),
            reminderStatus = status,
            reminderSentAt = editing?.reminderSentAt,
        )
        val old = editing
        return withContext(Dispatchers.IO) {
            if (old != null) {
                container.appointments.reschedule(old, a)
            } else {
                runCatching { container.history.dao.ensureClient(a.clientName, a.phone) }
                container.appointments.create(a)
            }
        }
    }

    /** Uloží novou klientku do Google Kontaktů (účet vybraného kalendáře). Vrací chybu nebo null. */
    suspend fun saveNewContact(): String? = withContext(Dispatchers.IO) {
        val account = runCatching {
            container.calendar.writableCalendars().firstOrNull { it.id == container.settings.calendarId }?.account
        }.getOrNull()
        container.contacts.insert(clientName.trim(), phone.trim(), account)
    }

    /** Slot pro ponechání původního času při úpravě. */
    fun keepTimeSlot(): Slot? {
        val e = editing ?: return null
        val p = plan.getOrNull() ?: return null
        return Slot(e.start, e.start.plusMinutes(p.totalMinutes.toLong()), catalog.schedule.partsFor(e.start.dayOfWeek)
            .firstOrNull { e.start.toLocalTime() in it.range } ?: catalog.schedule.partsFor(e.start.dayOfWeek).firstOrNull()
            ?: return null, usesWaitGap = false)
    }

    fun confirmationText(a: Appointment): String = container.reminders.confirmationText(a)

    /** Pošle SMS, vrací chybovou hlášku nebo null. */
    fun sendSms(phone: String, text: String): String? =
        runCatching { container.reminders.sendManual(phone, text) }.exceptionOrNull()?.message
}
