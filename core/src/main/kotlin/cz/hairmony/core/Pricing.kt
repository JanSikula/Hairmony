package cz.hairmony.core

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.ceil

/** Fáze termínu: kadeřnice pracuje, nebo klientka čeká (působení) a kadeřnice je volná. */
enum class PhaseKind(val code: Char) {
    WORK('W'),
    WAIT('P'),
}

data class Phase(val kind: PhaseKind, val minutes: Int) {
    init {
        require(minutes > 0) { "Fáze musí mít kladnou délku" }
    }

    companion object {
        /** Zakóduje fáze do krátkého textu pro databázi, např. `W20,P30,W25`. */
        fun encode(phases: List<Phase>): String = phases.joinToString(",") { "${it.kind.code}${it.minutes}" }

        fun decode(text: String): List<Phase> = text.split(',').filter { it.isNotBlank() }.map { token ->
            val kind = PhaseKind.entries.firstOrNull { it.code == token[0] }
                ?: throw IllegalArgumentException("Neznámá fáze: $token")
            Phase(kind, token.substring(1).toInt())
        }
    }
}

/**
 * Položka návštěvy: úkon a případně počet kusů (alobaly) nebo délka v minutách (hodinová sazba).
 */
data class VisitItem(
    val serviceId: String,
    val quantity: Int = 1,
    val minutes: Int? = null,
)

/** Řádek rozpisu ceny. */
data class PriceLine(
    val service: Service,
    val quantity: Int,
    val price: Int,
    val workMinutes: Int,
    val waitMinutes: Int,
)

/** Výsledek výpočtu: cena, délka a fáze termínu. */
data class VisitPlan(
    val lines: List<PriceLine>,
    val phases: List<Phase>,
) {
    val totalPrice: Int get() = lines.sumOf { it.price }
    val workMinutes: Int get() = phases.filter { it.kind == PhaseKind.WORK }.sumOf { it.minutes }
    val waitMinutes: Int get() = phases.filter { it.kind == PhaseKind.WAIT }.sumOf { it.minutes }
    val totalMinutes: Int get() = workMinutes + waitMinutes
}

class PricingException(message: String) : IllegalArgumentException(message)

/** Spočítá cenu, délku a fáze termínu z vybraných úkonů. */
class PriceCalculator(private val catalog: Catalog) {

    /** Rozbalí balíček na položky v pořadí fází. */
    fun itemsForPackage(packageId: String): List<VisitItem> {
        val p = catalog.packageById(packageId) ?: throw PricingException("Neznámý balíček: $packageId")
        return p.serviceIds.map { VisitItem(it) }
    }

    /** [lowDemand] = nízká náročnost: kratší práce u úkonů, které ji mají v ceníku (cena stejná). */
    fun calculate(items: List<VisitItem>, length: HairLength, lowDemand: Boolean = false): VisitPlan {
        if (items.isEmpty()) throw PricingException("Není vybraný žádný úkon")
        val items = catalog.normalize(items)
        val lines = mutableListOf<PriceLine>()
        val raw = mutableListOf<Pair<PhaseKind, Int>>()
        // Doba působení u úkonů „za kus“ se počítá jednou za návštěvu.
        val perUnitWaitCounted = mutableSetOf<String>()

        for (item in items) {
            val s = catalog.service(item.serviceId)
            val line = when (s.priceType) {
                PriceType.FIXED -> {
                    val price = s.priceByLength[length]
                    val work = s.workMin(length, lowDemand)
                    if (price == null || work == null) {
                        throw PricingException("${s.name} se pro ${length.label.lowercase()} vlasy nedělá")
                    }
                    PriceLine(s, 1, price, work, s.waitAfterMin)
                }
                PriceType.PER_UNIT -> {
                    if (item.quantity < 1) throw PricingException("${s.name}: počet musí být alespoň 1")
                    val price = s.priceByLength[length]
                    val work = s.workMin(length, lowDemand)
                    if (price == null || work == null) {
                        throw PricingException("${s.name} se pro ${length.label.lowercase()} vlasy nedělá")
                    }
                    val wait = if (perUnitWaitCounted.add(s.id)) s.waitAfterMin else 0
                    PriceLine(s, item.quantity, price * item.quantity, work * item.quantity, wait)
                }
                PriceType.HOURLY -> {
                    val minutes = item.minutes
                    if (minutes == null || minutes <= 0) throw PricingException("${s.name}: zadejte délku v minutách")
                    val rate = s.hourlyRate ?: throw PricingException("${s.name}: chybí hodinová sazba")
                    val price = BigDecimal(rate).multiply(BigDecimal(minutes))
                        .divide(BigDecimal(60), 0, RoundingMode.HALF_UP).toInt()
                    PriceLine(s, 1, price, minutes, s.waitAfterMin)
                }
            }
            lines += line
        }
        // Úkony jdoucí za sebou: barvení + melír se slučují (zkrácená práce, jedno působení).
        val rule = catalog.rules.colorMelir
        var i = 0
        while (i < lines.size) {
            val run = if (rule == null) 1 else lines.drop(i).takeWhile { it.service.id in rule.withFactor || it.service.id in rule.withoutFactor }.size
            if (rule == null || run < 2) {
                raw += PhaseKind.WORK to lines[i].workMinutes
                raw += PhaseKind.WAIT to lines[i].waitMinutes
                i++
                continue
            }
            val group = lines.subList(i, i + run)
            val factored = group.filter { it.service.id in rule.withFactor }
            val factoredWork = factored.sumOf { it.workMinutes }
            val work = (if (factored.size >= 2) ceil(factoredWork * rule.factor).toInt() else factoredWork) +
                group.filter { it.service.id !in rule.withFactor }.sumOf { it.workMinutes }
            raw += PhaseKind.WORK to work
            raw += PhaseKind.WAIT to group.maxOf { it.service.waitAfterMin }
            i += run
        }
        return VisitPlan(lines, mergePhases(raw))
    }

    companion object {
        /** Vynechá nulové fáze a sloučí sousední fáze stejného druhu. */
        fun mergePhases(raw: List<Pair<PhaseKind, Int>>): List<Phase> {
            val out = mutableListOf<Phase>()
            for ((kind, minutes) in raw) {
                if (minutes <= 0) continue
                val last = out.lastOrNull()
                if (last != null && last.kind == kind) {
                    out[out.lastIndex] = Phase(kind, last.minutes + minutes)
                } else {
                    out += Phase(kind, minutes)
                }
            }
            return out
        }
    }
}

/** Formátuje minuty jako „1 h 37 min“. */
fun formatMinutes(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "$m min"
        m == 0 -> "$h h"
        else -> "$h h $m min"
    }
}

/** Formátuje cenu jako „1 280 Kč“. */
fun formatPrice(price: Int): String {
    val digits = price.toString()
    val grouped = digits.reversed().chunked(3).joinToString(" ").reversed()
    return "$grouped Kč"
}
