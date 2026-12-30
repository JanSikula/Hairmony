package cz.hairmony.core

import java.time.LocalDateTime
import java.time.YearMonth

/** Návštěva pro statistiky, z termínu v aplikaci nebo z kartotéky. */
data class StatVisit(
    /** Stálé označení klienta, stejné pro všechny jeho návštěvy. */
    val client: String,
    val start: LocalDateTime,
    val durationMin: Int,
    /** Práce bez působení, null = neví se (starý kalendář znal jen celou délku). */
    val workMin: Int?,
    /** ID úkonů, opakovaný úkon tolikrát, kolikrát se dělal. */
    val serviceIds: List<String>,
) {
    val end: LocalDateTime get() = start.plusMinutes(durationMin.toLong())
}

/** Součty za jedno období. */
data class StatTotals(
    val visits: Int,
    /** Kolik různých klientů přišlo. */
    val clients: Int,
    /** Čas s klienty v salonu. Když byli dva naráz (jeden v působení), počítá se ten čas jednou. */
    val minutes: Int,
    /** Práce bez působení, null = u některé návštěvy se neví. */
    val workMinutes: Int?,
    /** Počty podle současného ID úkonu. */
    val services: Map<String, Int>,
)

/** Druhy úkonů. Starý kalendář rozlišoval jen je, proto se dají porovnávat i přes roky. */
enum class ServiceGroup(val label: String, private val ids: Set<String>) {
    CUT("Střih", setOf("strih", "zastrih")),
    COLOR("Barvení", setOf("barveni", "dobarveni_odrostu")),
    HIGHLIGHTS("Melír", setOf("melir_blond", "dobarveni_meliru", "melir_barevny", "balayage")),
    PERM("Trvalá", setOf("trvala")),
    BLOW_DRY("Foukaná a sušení", setOf("foukana", "vodova", "difuzer", "prsty")),
    UPDO("Účes", setOf("spolecensky_uces", "zkouska_ucesu")),
    WASH("Mytí a regenerace", setOf("myti", RMS)),
    OTHER("Ostatní", emptySet());

    companion object {
        fun of(serviceId: String): ServiceGroup = entries.firstOrNull { serviceId in it.ids } ?: OTHER
    }
}

data class ServiceCount(val id: String, val name: String, val count: Int)

data class GroupCount(val group: ServiceGroup, val services: List<ServiceCount>) {
    val count: Int get() = services.sumOf { it.count }
}

/** Statistiky z návštěv, které už začaly ([done]), a zvlášť z objednaných ([planned]). */
class Statistics(visits: Collection<StatVisit>, private val catalog: Catalog, val now: LocalDateTime) {
    private val done = visits.filter { it.start <= now }.groupBy { YearMonth.from(it.start) }
    private val planned = visits.filter { it.start > now }.groupBy { YearMonth.from(it.start) }

    val currentMonth: YearMonth = YearMonth.from(now)

    /** Měsíc první návštěvy, bez dat současný. */
    val firstMonth: YearMonth = done.keys.minOrNull() ?: currentMonth

    val isEmpty: Boolean get() = done.isEmpty()

    fun month(m: YearMonth): StatTotals = totals(done[m].orEmpty())

    fun year(y: Int): StatTotals = totals(done.filterKeys { it.year == y }.values.flatten())

    fun plannedMonth(m: YearMonth): StatTotals = totals(planned[m].orEmpty())

    fun plannedYear(y: Int): StatTotals = totals(planned.filterKeys { it.year == y }.values.flatten())

    /** Měsíce roku, za které můžou být data: od první návštěvy do současného měsíce. */
    fun months(y: Int): List<YearMonth> = (1..12).map { YearMonth.of(y, it) }.filter { it in firstMonth..currentMonth }

    val years: List<Int> get() = (firstMonth.year..currentMonth.year).toList()

    /** Druhy úkonů od nejčastějšího, uvnitř druhu jednotlivé úkony z ceníku. */
    fun groups(t: StatTotals): List<GroupCount> = t.services.entries
        .groupBy({ ServiceGroup.of(it.key) }) { (id, n) -> ServiceCount(id, catalog.findService(id)?.name ?: id, n) }
        .map { (g, list) -> GroupCount(g, list.sortedWith(compareBy({ -it.count }, { it.name }))) }
        .sortedWith(compareBy({ -it.count }, { it.group }))

    private fun totals(list: List<StatVisit>) = StatTotals(
        visits = list.size,
        clients = list.distinctBy { it.client }.size,
        minutes = coveredMinutes(list),
        workMinutes = if (list.any { it.workMin == null }) null else list.sumOf { it.workMin ?: 0 },
        services = list.flatMap { it.serviceIds }.groupingBy(catalog::canonicalId).eachCount(),
    )

    companion object {
        /** Délka sjednocení návštěv v minutách, překrývající se čas jen jednou. */
        fun coveredMinutes(visits: Collection<StatVisit>): Int {
            var total = 0L
            var until = LocalDateTime.MIN
            for (v in visits.sortedBy { it.start }) {
                val from = maxOf(v.start, until)
                if (v.end > from) {
                    total += java.time.Duration.between(from, v.end).toMinutes()
                    until = v.end
                }
            }
            return total.toInt()
        }

        /**
         * Práce u návštěvy ze starého kalendáře. Bez úkonu s působením je to celá délka. S ním se neví: v jednom
         * záznamu působení je a v jiném ne, odhad pak vychází i delší než čas v salonu.
         */
        fun workOfOldVisit(durationMin: Int, serviceIds: List<String>, catalog: Catalog): Int? =
            durationMin.takeIf { serviceIds.none { id -> (catalog.findService(id)?.waitAfterMin ?: 0) > 0 } }
    }
}
