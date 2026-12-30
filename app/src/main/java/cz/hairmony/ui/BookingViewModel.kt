package cz.hairmony.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cz.hairmony.HairmonyApp
import cz.hairmony.core.Combo
import cz.hairmony.core.ComboBuilder
import cz.hairmony.core.ComboChoice
import cz.hairmony.core.DayPart
import cz.hairmony.core.DaySchedule
import cz.hairmony.core.GridRow
import cz.hairmony.core.HairLength
import cz.hairmony.core.ItemsLabel
import cz.hairmony.core.ItemsOrder
import cz.hairmony.core.PhoneType
import cz.hairmony.core.Phase
import cz.hairmony.core.Phones
import cz.hairmony.core.PriceCalculator
import cz.hairmony.core.PriceType
import cz.hairmony.core.Slot
import cz.hairmony.core.SlotFinder
import cz.hairmony.core.Takeover
import cz.hairmony.core.TimeRange
import cz.hairmony.core.VisitItem
import cz.hairmony.core.VisitPlan
import cz.hairmony.data.Appointment
import cz.hairmony.data.Caller
import cz.hairmony.data.CallerClient
import cz.hairmony.data.ReminderStatus
import cz.hairmony.data.encodeItems
import cz.hairmony.data.toKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.LocalDateTime
import java.time.LocalTime

sealed interface GridUi {
    data object Loading : GridUi
    data class Error(val message: String) : GridUi
    data class Ready(val rows: List<GridRow>) : GridUi
}

/** Rozpracovaný nový termín: klientka, úkony a hledání volného času. */
class BookingViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as HairmonyApp).container

    /** Platný ceník; změní se hned i při úpravě přijaté z druhého telefonu. */
    var catalog by mutableStateOf(container.catalog.current)
        private set

    init {
        viewModelScope.launch { container.catalog.flow.collect { catalog = it } }
    }

    /** Pracovní doba i s výjimkami pro konkrétní dny. */
    val schedule: DaySchedule get() = DaySchedule(catalog.schedule, container.workHours.exceptions.value, container.holidays.days.value)
    private val calculator get() = PriceCalculator(catalog)

    var clientName by mutableStateOf("")
    var phone by mutableStateOf("")
    var lookupKey by mutableStateOf<String?>(null)
    var noSms by mutableStateOf(false)
    var length by mutableStateOf(HairLength.MEDIUM)
    var lowDemand by mutableStateOf(false)
    var note by mutableStateOf("")

    /** Tlačítka (barvení, melír, stříhání…) a varianty úkonů. */
    var choice by mutableStateOf(ComboChoice())

    /** Úkony přidané ručně navíc (a úkony upravovaného termínu). */
    val extras = mutableStateListOf<VisitItem>()

    /** Úkony z tlačítek, které kadeřnice smazala (mytí, foukaná, regenerace). Nové klepnutí na tlačítko je vrátí. */
    var removedFromCombo by mutableStateOf(setOf<String>())

    /** Úkony z tlačítek */
    val comboItems: List<VisitItem>
        get() = ComboBuilder.items(choice, catalog).filter { it.serviceId !in removedFromCombo }

    /** Úkon z tlačítek, který jde smazat. */
    fun canRemoveFromCombo(serviceId: String): Boolean = serviceId in REMOVABLE_COMBO

    /** Všechny úkony termínu: z tlačítek a navíc, každý úkon jednou, v pořadí podle ceníku. */
    val items: List<VisitItem>
        get() {
            val combo = comboItems
            val ids = combo.map { it.serviceId }.toSet()
            return ItemsOrder.sort(combo + extras.filter { it.serviceId !in ids && catalog.findService(it.serviceId) != null }, catalog)
        }

    /** Termín má úkon, který v ceníku není (ceník obnovený ze starší zálohy). Do ceny a délky se nepočítá. */
    val hasUnknownService: Boolean get() = extras.any { catalog.findService(it.serviceId) == null }

    /** Upravovaný termín, nebo null u nového. */
    var editing by mutableStateOf<Appointment?>(null)
        private set

    /** Čas vybraný v mřížce, klientka se vybírá až potom. */
    var pickedSlot by mutableStateOf<Slot?>(null)
    var saveToContacts by mutableStateOf(true)

    /** Známé klientky podle probíhajícího nebo posledního hovoru. Neznámé číslo se tu nenabízí, zadává se až po výběru času. */
    var callers by mutableStateOf<List<Caller>>(emptyList())
        private set
    private var callersJob: Job? = null
    var callOngoing by mutableStateOf(false)
        private set

    /** Klientka vybraná podle hovoru. */
    var chosenCaller by mutableStateOf<CallerClient?>(null)
        private set

    /** Začátek návštěvy, ze které jsou převzaté úkony. */
    var takenOver by mutableStateOf<LocalDateTime?>(null)
        private set

    /**
     * Číslo hovoru, během kterého se nový termín otevřel: jeho klientka se vybere sama. Hovor, který
     * začne až při zadávání, se jen nabídne, aby termín nedostala jiná klientka.
     */
    private var autoPickNumber: String? = null

    // Filtry mřížky termínů
    var hiddenParts by mutableStateOf(setOf<String>())
    var hiddenDays by mutableStateOf(setOf<DayOfWeek>())
    var fromDate by mutableStateOf(LocalDate.now())

    /** Nejdřívější začátek v každém nabízeném dni, null = kdykoliv. */
    var fromTime by mutableStateOf<LocalTime?>(null)
    var grid by mutableStateOf<GridUi>(GridUi.Loading)
        private set

    val phoneType: PhoneType get() = Phones.classify(phone).type

    /** Cena a délka, nebo chyba (např. úkon se pro délku vlasů nedělá). */
    val plan: Result<VisitPlan> get() = runCatching { calculator.calculate(items, length, lowDemand) }

    val servicesLabel: String get() = ItemsLabel.of(items, catalog)

    fun reset() {
        editing = null
        pickedSlot = null
        saveToContacts = true
        val call = container.calls.current()
        callers = emptyList()
        callOngoing = call?.ongoing == true
        chosenCaller = null
        takenOver = null
        autoPickNumber = call?.takeIf { it.ongoing }?.numbers?.singleOrNull()
        clientName = ""
        phone = ""
        lookupKey = null
        noSms = false
        length = HairLength.MEDIUM
        lowDemand = false
        note = ""
        choice = ComboChoice()
        removedFromCombo = emptySet()
        extras.clear()
        hiddenParts = emptySet()
        hiddenDays = emptySet()
        fromDate = LocalDate.now()
        fromTime = null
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
        lowDemand = a.lowDemand
        note = a.note
        select(cz.hairmony.data.decodeItems(a.items))
        fromDate = maxOf(LocalDate.now(), a.start.toLocalDate().minusDays(3))
    }

    /** Vybere uložené úkony: co odpovídá tlačítkům, je rozsvícené, ostatní je přidané ručně. */
    private fun select(items: List<VisitItem>) {
        val s = ComboBuilder.detect(items, catalog)
        choice = s.choice
        removedFromCombo = s.removed
        extras.clear()
        extras.addAll(s.extras)
    }

    /** Najde klientky podle aktuálního hovoru. */
    fun loadCallers() {
        if (editing != null) return
        // Pomalejší dřívější hledání nesmí přepsat výsledek pro novější hovor.
        callersJob?.cancel()
        callersJob = viewModelScope.launch {
            val call = container.calls.current()
            val found = withContext(Dispatchers.IO) {
                call?.numbers.orEmpty().take(2).mapNotNull { n -> runCatching { container.callers.find(n) }.getOrNull() }
                    .filter { it.clients.isNotEmpty() }
            }
            callers = found
            callOngoing = call?.ongoing == true
            val auto = autoPickNumber ?: return@launch
            val caller = found.firstOrNull { it.number == auto } ?: return@launch
            autoPickNumber = null
            if (chosenCaller == null && clientName.isBlank()) caller.clients.singleOrNull()?.let { chooseCaller(it) }
        }
    }

    fun chooseCaller(c: CallerClient) {
        autoPickNumber = null
        setClient(c.name, c.phone)
        chosenCaller = c
        takenOver = null
        saveToContacts = false
    }

    /** Termín není pro klientku z hovoru, vybere se až po čase jako obvykle. */
    fun clearCaller() {
        takenOver = null
        setClient("", "")
        saveToContacts = true
    }

    /** Převezme úkony, délku vlasů a náročnost z minulé návštěvy místo dosavadního výběru. */
    fun takeOver(t: Takeover) {
        select(t.items)
        t.length?.let { length = it }
        lowDemand = t.lowDemand
        takenOver = t.start
    }

    /** Klientka z kartotéky. */
    fun setClient(name: String, phone: String) {
        clientName = name
        this.phone = phone
        lookupKey = null
        chosenCaller = null
    }

    /** Nový klient z minulého hovoru. Známé jméno už v kontaktech je, znovu se do nich neukládá. */
    fun setFromCall(name: String, phone: String) {
        setClient(name, phone)
        saveToContacts = name.isBlank()
    }

    fun setContact(c: PickedContact) {
        clientName = c.name
        phone = c.phone
        lookupKey = c.lookupKey
        chosenCaller = null
    }

    fun toggle(combo: Combo) {
        if (combo in choice.combos) {
            choice = choice.copy(combos = choice.combos - combo)
        } else {
            choice = choice.copy(combos = choice.combos + combo)
            // Vrátí se jen smazané úkony tohoto tlačítka, ne ty, které termín nemá kvůli jinému.
            removedFromCombo = removedFromCombo - ComboBuilder.items(choice.copy(combos = setOf(combo)), catalog).map { it.serviceId }.toSet()
        }
    }

    /** Smaže úkon z tlačítek (jen mytí, foukaná, regenerace / maska / styling). */
    fun removeFromCombo(serviceId: String) {
        if (canRemoveFromCombo(serviceId)) removedFromCombo = removedFromCombo + serviceId
    }

    /** Je úkon z tlačítek (ne přidaný ručně)? */
    fun isFromCombo(serviceId: String): Boolean = comboItems.any { it.serviceId == serviceId }

    /** Druhá varianta úkonu: dobarvení odrostů ↔ barvení / přeliv, melír blond ↔ dobarvení melíru. */
    fun variantOf(serviceId: String): String? = when (serviceId) {
        ComboChoice.COLOR_DEFAULT -> ComboChoice.COLOR_FULL
        ComboChoice.COLOR_FULL -> ComboChoice.COLOR_DEFAULT
        ComboChoice.MELIR_DEFAULT -> ComboChoice.MELIR_TOUCHUP
        ComboChoice.MELIR_TOUCHUP -> ComboChoice.MELIR_DEFAULT
        else -> null
    }

    fun switchVariant(serviceId: String) {
        val other = variantOf(serviceId) ?: return
        if (isFromCombo(serviceId)) {
            choice = when (serviceId) {
                ComboChoice.COLOR_DEFAULT, ComboChoice.COLOR_FULL -> choice.copy(colorVariant = other)
                else -> choice.withMelir(other)
            }
        } else {
            val i = extras.indexOfFirst { it.serviceId == serviceId }
            if (i >= 0) extras[i] = extras[i].copy(serviceId = other)
        }
    }

    fun addService(id: String) {
        if (id in removedFromCombo) {
            // Když ho pořád dává některé tlačítko, tím se vrátil. Jinak se přidá ručně.
            removedFromCombo = removedFromCombo - id
        }
        if (items.any { it.serviceId == id }) return
        val s = catalog.service(id)
        extras += when (s.priceType) {
            PriceType.HOURLY -> VisitItem(id, minutes = 60)
            PriceType.PER_UNIT -> VisitItem(id, quantity = ComboChoice.DEFAULT_FOILS)
            PriceType.FIXED -> VisitItem(id)
        }
    }

    /** Odebere ručně přidaný úkon (úkony z tlačítek se odeberou vypnutím tlačítka). */
    fun removeExtra(serviceId: String) {
        extras.removeAll { it.serviceId == serviceId }
    }

    fun setQuantity(serviceId: String, q: Int) {
        val v = q.coerceIn(1, 99)
        if (isFromCombo(serviceId)) {
            choice = choice.copy(foils = v)
        } else {
            val i = extras.indexOfFirst { it.serviceId == serviceId }
            if (i >= 0) extras[i] = extras[i].copy(quantity = v)
        }
    }

    fun setMinutes(serviceId: String, m: Int?) {
        val i = extras.indexOfFirst { it.serviceId == serviceId }
        if (i >= 0) extras[i] = extras[i].copy(minutes = m)
    }

    fun loadGrid() {
        val p = plan.getOrNull() ?: run { grid = GridUi.Error("Nejdřív vyberte úkony"); return }
        val from = fromDate
        val exceptions = container.workHours.exceptions.value
        val holidays = container.holidays.days.value
        grid = GridUi.Loading
        viewModelScope.launch {
            grid = try {
                val (bookings, blocked) = withContext(Dispatchers.IO) {
                    container.appointments.loadSchedule(from, from.plusMonths(GRID_MONTHS.toLong()).plusDays(7), excludeId = editing?.id)
                }
                val rows = withContext(Dispatchers.Default) {
                    val last = from.withDayOfMonth(1).plusMonths(GRID_MONTHS.toLong())
                    SlotFinder(catalog, exceptions, holidays).grid(from, GRID_MONTHS * 31, p.phases, bookings, blocked, notBefore = LocalDateTime.now())
                        .filter { it.date < last }
                }
                GridUi.Ready(rows)
            } catch (e: Exception) {
                GridUi.Error(e.message ?: "Nepodařilo se načíst termíny")
            }
        }
    }

    /** Řádky mřížky po použití filtrů. */
    fun visibleRows(rows: List<GridRow>): List<GridRow> = rows
        .filter { it.date.dayOfWeek !in hiddenDays }
        .map { row -> row.startingFrom(fromTime).let { r -> r.copy(cells = r.cells.filter { it.part.name !in hiddenParts }) } }
        .filter { it.cells.isNotEmpty() }

    /** Měsíce mřížky (od měsíce data „od“), každý se svými řádky; mezi měsíci se listuje do stran. */
    fun months(rows: List<GridRow>): List<Pair<YearMonth, List<GridRow>>> {
        val visible = visibleRows(rows)
        val first = YearMonth.from(fromDate)
        return (0 until GRID_MONTHS).map { i ->
            val m = first.plusMonths(i.toLong())
            m to visible.filter { YearMonth.from(it.date) == m }
        }
    }

    /** Tři nejbližší termíny v různých částech dne (podle filtrů). */
    fun nearest(rows: List<GridRow>): List<Slot> =
        visibleRows(rows).flatMap { row -> row.cells.mapNotNull { it.first } }.take(3)

    // --- Zaplacení termínu ---

    /** Úkony, délka vlasů a náročnost, se kterými je termín uložený. Podle nich se pozná, jestli se něco změnilo. */
    private var savedServices: Triple<List<VisitItem>, HairLength, Boolean>? = null
    var paying by mutableStateOf(false)
        private set
    var payError by mutableStateOf<String?>(null)
        private set

    /** Tržba zapsaná na obrazovce zaplacení. */
    var paidSale by mutableStateOf<String?>(null)
        private set

    /** Načte termín k zaplacení. Úkony jdou před zapsáním tržby opravit podle skutečnosti. */
    fun startPay(a: Appointment) {
        startEdit(a)
        savedServices = Triple(items, length, lowDemand)
        payError = null
        paidSale = null
    }

    val servicesChanged: Boolean get() = savedServices != Triple(items, length, lowDemand)

    /** Cena k zaplacení v korunách. Dokud se úkony nezmění, platí cena domluvená v termínu, i když se ceník mezitím změnil. */
    val payPrice: Int? get() = if (servicesChanged) plan.getOrNull()?.totalPrice else editing?.price
    val payLabel: String get() = if (servicesChanged) servicesLabel else editing?.servicesLabel.orEmpty()

    /** Opraví termín podle skutečných úkonů (čas začátku zůstane) a zapíše tržbu. [amount] je v haléřích. */
    fun pay(amount: Long, label: String) {
        val planned = editing ?: return
        if (paying || paidSale != null) return
        val actual = if (servicesChanged) appointment(keepTimeSlot() ?: return) else null
        val services = Triple(items, length, lowDemand)
        paying = true
        payError = null
        viewModelScope.launch {
            val result = runCatching { container.payment.pay(planned, actual, amount, label) }
            result.onSuccess { (saved, sale) ->
                if (saved !== planned) {
                    editing = saved
                    savedServices = services
                }
                paidSale = sale.getOrNull()?.uid
            }
            payError = (result.exceptionOrNull() ?: result.getOrNull()?.second?.exceptionOrNull())?.let { it.message ?: "Tržbu se nepodařilo zapsat" }
            paying = false
        }
    }

    /** Uloží nový termín, nebo úpravu termínu. Vrací uložený termín. */
    suspend fun book(slot: Slot): Appointment {
        val a = appointment(slot)
        val old = editing
        return withContext(Dispatchers.IO) {
            if (old != null) {
                container.appointments.reschedule(old, a)
            } else {
                runCatching { container.clientCards.ensure(a.clientName, a.phone) }
                container.appointments.create(a)
            }
        }
    }

    /** Termín sestavený z výběru na obrazovce. */
    private fun appointment(slot: Slot): Appointment {
        val p = plan.getOrThrow()
        val normalizedPhone = Phones.classify(phone).normalized.ifEmpty { phone.trim() }
        val status = when {
            noSms -> ReminderStatus.DISABLED
            phoneType != PhoneType.MOBILE -> ReminderStatus.NO_MOBILE
            else -> editing?.reminderStatus?.takeIf { it != ReminderStatus.DISABLED && it != ReminderStatus.NO_MOBILE }
                ?: ReminderStatus.PENDING
        }
        return Appointment(
            clientName = clientName.trim(),
            phone = normalizedPhone,
            contactLookupKey = lookupKey,
            startKey = slot.start.toKey(),
            phases = Phase.encode(p.phases),
            durationMin = p.totalMinutes,
            hairLength = length.id,
            items = encodeItems(items),
            lowDemand = lowDemand,
            servicesLabel = servicesLabel,
            price = p.totalPrice,
            note = note.trim(),
            reminderStatus = status,
            reminderSentAt = editing?.reminderSentAt,
        )
    }

    /** Uloží novou klientku do Google Kontaktů (účet vybraného kalendáře). Vrací chybu nebo null. */
    suspend fun saveNewContact(): String? = withContext(Dispatchers.IO) { container.saveContact(clientName, phone) }

    /** Slot pro ponechání původního času při úpravě. */
    fun keepTimeSlot(): Slot? {
        val e = editing ?: return null
        val p = plan.getOrNull() ?: return null
        val parts = schedule.partsFor(e.start.toLocalDate())
        // Den mezitím může být zavřený, ponechat původní čas jde i tak.
        val part = parts.firstOrNull { e.start.toLocalTime() in it.range } ?: parts.firstOrNull()
            ?: DayPart("", TimeRange(LocalTime.MIN, LocalTime.MAX))
        return Slot(e.start, e.start.plusMinutes(p.totalMinutes.toLong()), part, usesWaitGap = false)
    }

    fun confirmationText(a: Appointment): String = container.reminders.confirmationText(a)

    /** Pošle SMS, vrací chybovou hlášku nebo null. */
    fun sendSms(phone: String, text: String): String? =
        runCatching { container.reminders.sendManual(phone, text) }.exceptionOrNull()?.message
}

/** Úkony z tlačítek, které jde v seznamu smazat. */
private val REMOVABLE_COMBO = setOf("myti", "foukana", cz.hairmony.core.RMS)

/** Kolik měsíců dopředu mřížka termínů ukazuje. */
const val GRID_MONTHS = 6
