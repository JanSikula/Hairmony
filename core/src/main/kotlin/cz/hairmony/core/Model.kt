package cz.hairmony.core

import java.time.DayOfWeek
import java.time.LocalTime

/** Délka vlasů, podle které se liší cena a čas úkonu. */
enum class HairLength(val id: String, val label: String) {
    SHORT("kratke", "Krátké"),
    MEDIUM("polodlouhe", "Polodlouhé"),
    LONG("dlouhe", "Dlouhé");

    companion object {
        fun fromId(id: String): HairLength =
            entries.firstOrNull { it.id == id } ?: throw IllegalArgumentException("Neznámá délka vlasů: $id")
    }
}

/** Jak se úkon účtuje. */
enum class PriceType {
    /** Pevná cena podle délky vlasů. */
    FIXED,
    /** Cena i čas krát počet kusů (např. alobaly u barevného melíru). */
    PER_UNIT,
    /** Hodinová sazba, délku zadá kadeřnice. */
    HOURLY,
}

/**
 * Jeden úkon z ceníku.
 *
 * [priceByLength] a [workMinByLength] obsahují null tam, kde se úkon pro danou délku vlasů nedělá.
 * U [PriceType.HOURLY] je [hourlyRate] sazba za hodinu a čas se zadává při objednání.
 */
data class Service(
    val id: String,
    val name: String,
    val priceType: PriceType,
    val priceByLength: Map<HairLength, Int?>,
    val workMinByLength: Map<HairLength, Int?>,
    val waitAfterMin: Int,
    val hourlyRate: Int? = null,
    val unit: String? = null,
    val note: String? = null,
    /** Čas práce při nízké náročnosti; null = platí [workMinByLength]. */
    val workMinLowByLength: Map<HairLength, Int?> = emptyMap(),
    /** Dřívější ID úkonů, které se na tento úkon převádějí (např. regenerace, maska, styling). */
    val formerIds: List<String> = emptyList(),
    /** Úkon se už v nových termínech nenabízí, zůstává jen kvůli dřívějším. */
    val hidden: Boolean = false,
) {
    /** Čas práce pro délku vlasů, při nízké náročnosti zkrácený (kde je uvedený). */
    fun workMin(length: HairLength, lowDemand: Boolean): Int? =
        (if (lowDemand) workMinLowByLength[length] else null) ?: workMinByLength[length]

    fun isAvailableFor(length: HairLength): Boolean = when (priceType) {
        PriceType.HOURLY -> true
        else -> priceByLength[length] != null && workMinByLength[length] != null
    }
}

/** Balíček = pojmenovaná řada úkonů v daném pořadí. */
data class ServicePackage(val id: String, val name: String, val serviceIds: List<String>)

/** Časový úsek v rámci dne, např. 7:00–12:00. Konec je výlučný. */
data class TimeRange(val from: LocalTime, val to: LocalTime) {
    init {
        require(from < to) { "Začátek $from musí být před koncem $to" }
    }

    operator fun contains(time: LocalTime): Boolean = time >= from && time < to
}

/** Část dne, podle které se nabízejí termíny (Dopoledne, Odpoledne, Večer). */
data class DayPart(val name: String, val range: TimeRange)

/** Pracovní doba a části dne pro každý den v týdnu. */
data class WeekSchedule(
    val workingHours: Map<DayOfWeek, List<TimeRange>>,
    val dayParts: Map<DayOfWeek, List<DayPart>>,
) {
    fun hoursFor(day: DayOfWeek): List<TimeRange> = workingHours[day].orEmpty()
    fun partsFor(day: DayOfWeek): List<DayPart> = dayParts[day].orEmpty()
    fun isWorkingDay(day: DayOfWeek): Boolean = hoursFor(day).isNotEmpty()
}

/** Pravidla salonu. */
data class Rules(
    val maxConcurrentClients: Int,
    val slotStepMin: Int,
    val reminderTime: LocalTime,
    val onlyMobileNumbers: Boolean,
    /** Barvení a melír za sebou: zkrácená práce a jedno působení. */
    val colorMelir: ColorMelirRule? = null,
    /** Pořadí úkonů u termínu, který neodpovídá balíčku. */
    val serviceOrder: List<String> = emptyList(),
    /**
     * Termín začínající v působení jiné klientky smí svou prací zasahovat do její práce
     * nejvýš o tolik procent vlastní práce (0 = žádný překryv).
     */
    val waitOverlapPct: Int = 0,
)

/**
 * Když jdou úkony z [withFactor] a [withoutFactor] v termínu za sebou (aspoň dva), práce úkonů z [withFactor]
 * se sečte a vynásobí [factor] (jen když jsou aspoň dva), práce z [withoutFactor] se přičte celá
 * a působení je jedno, nejdelší z nich.
 */
data class ColorMelirRule(
    val factor: Double,
    val withFactor: Set<String>,
    val withoutFactor: Set<String>,
)

/** Celý ceník načtený ze `sluzby.json`, případně s úpravami z Nastavení ([CatalogEdits]). */
data class Catalog(
    val version: Int,
    val services: List<Service>,
    val packages: List<ServicePackage>,
    val schedule: WeekSchedule,
    val rules: Rules,
) {
    private val byId = services.associateBy { it.id }
    private val formerToId = services.flatMap { s -> s.formerIds.map { it to s.id } }.toMap()

    /** Současné ID úkonu (dřívější ID se převede). */
    fun canonicalId(id: String): String = if (id in byId) id else formerToId[id] ?: id

    fun service(id: String): Service = byId[canonicalId(id)] ?: throw IllegalArgumentException("Neznámý úkon: $id")
    fun findService(id: String): Service? = byId[canonicalId(id)]

    /**
     * Převede dřívější ID úkonů na současná. Když se víc dřívějších úkonů sloučilo do jednoho
     * (maska + styling → regenerace / maska / styling), zůstane jen jednou.
     */
    fun normalize(items: List<VisitItem>): List<VisitItem> {
        val out = mutableListOf<VisitItem>()
        val present = items.filter { it.serviceId in byId }.map { it.serviceId }.toMutableSet()
        for (item in items) {
            val target = formerToId[item.serviceId]
            if (target == null || item.serviceId in byId) {
                out += item
            } else if (present.add(target)) {
                out += item.copy(serviceId = target)
            }
        }
        return out
    }
    fun packageById(id: String): ServicePackage? = packages.firstOrNull { it.id == id }
}
