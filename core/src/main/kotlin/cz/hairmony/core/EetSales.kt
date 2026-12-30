package cz.hairmony.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

/** Uložená tržba. Nikdy se nemaže ani neupravuje, opravuje se stornem ([stornoOf]). */
data class EetSale(
    /** Stálé označení v aplikaci, stejné ve všech telefonech. */
    val uid: String,
    val environment: EetEnvironment,
    val data: EetData,
    /** Popis na účtenku a do přehledu, úřadu se neposílá. */
    val label: String,
    /** Termín, ke kterému tržba patří. */
    val appointmentUid: String? = null,
    /** U storna [uid] původní tržby. */
    val stornoOf: String? = null,
    /** Telefon, který tržbu zapsal. */
    val device: String = "",
    val attempts: Int = 0,
    val lastAttemptAt: Instant? = null,
    /** Potvrzovací kód. Null = tržba ještě není zaevidovaná. */
    val pok: String? = null,
    val acceptedAt: Instant? = null,
    /** Kód, se kterým úřad zprávu odmítl, nebo null při výpadku spojení. */
    val errorCode: Int? = null,
    val error: String? = null,
    val warnings: String? = null,
) {
    val sent: Boolean get() = pok != null

    /** Úřad zprávu odmítl kvůli obsahu nebo podpisu; samo se to nespraví. */
    val rejected: Boolean get() = !sent && errorCode != null
    val time: LocalDateTime get() = LocalDateTime.ofInstant(data.soldAt, EetSigner.ZONE)
    val date: LocalDate get() = time.toLocalDate()
}

/** Kdy se má tržba poslat znovu a kdy na ni upozornit. */
object EetDeadline {
    /** Nejpozději do 48 hodin od uskutečnění tržby (§ 20 zákona o evidenci tržeb). Povinnost trvá i potom. */
    val LIMIT: Duration = Duration.ofHours(48)
    private val SOON: Duration = Duration.ofHours(24)
    private val URGENT: Duration = Duration.ofHours(42)

    /** Odmítnutá zpráva se sama zkouší jen občas, stejná chyba by se jen opakovala. */
    private val REJECTED_PAUSE: Duration = Duration.ofHours(6)

    enum class Level { NONE, SOON, URGENT, OVERDUE }

    fun level(sale: EetSale, now: Instant): Level {
        if (sale.sent) return Level.NONE
        val age = Duration.between(sale.data.soldAt, now)
        return when {
            age >= LIMIT -> Level.OVERDUE
            age >= URGENT -> Level.URGENT
            age >= SOON || sale.rejected -> Level.SOON
            else -> Level.NONE
        }
    }

    fun isDue(sale: EetSale, now: Instant): Boolean {
        if (sale.sent) return false
        val last = sale.lastAttemptAt ?: return true
        return !sale.rejected || Duration.between(last, now) >= REJECTED_PAUSE || last > now
    }

    /** Text upozornění, nebo null, když není na co upozornit. */
    fun warning(sales: List<EetSale>, now: Instant): Pair<Level, String>? {
        val waiting = sales.filter { level(it, now) != Level.NONE }
        if (waiting.isEmpty()) return null
        val worst = waiting.maxOf { level(it, now) }
        val oldest = waiting.minOf { it.data.soldAt }
        val left = Duration.between(now, oldest.plus(LIMIT))
        val count = "Neodeslané tržby: ${waiting.size}."
        val text = when {
            worst == Level.OVERDUE -> "$count Limit 48 hodin už uplynul, odeslat je ale pořád musíte."
            waiting.any { it.rejected } -> "$count Finanční správa zprávu odmítla. Do limitu zbývá ${left.toHours()} h."
            else -> "$count Do limitu 48 hodin zbývá ${left.toHours()} h. Připojte telefon k internetu."
        }
        return worst to text
    }
}

object EetSales {
    /** Kolik z tržby po stornech zbývá (v haléřích). */
    fun remaining(original: EetSale, all: List<EetSale>): Long =
        original.data.amount + all.filter { it.stornoOf == original.uid }.sumOf { it.data.amount }

    /** Kolik je za termín zaplaceno po odečtení storen. */
    fun paidFor(appointmentUid: String, environment: EetEnvironment, all: List<EetSale>): Long =
        all.filter { it.appointmentUid == appointmentUid && it.environment == environment }.sumOf { it.data.amount }

    /**
     * Spojí dva záznamy téže tržby (druhý telefon, obnovená záloha). Údaje se nemění, stav jde jen dopředu:
     * odeslaná tržba se nikdy nevrátí mezi neodeslané. Na pořadí nezáleží, oba telefony dojdou ke stejnému výsledku.
     */
    fun merge(a: EetSale, b: EetSale): EetSale {
        require(a.uid == b.uid)
        // Zaevidovaná dvakrát (výměna telefonu): platí dřívější potvrzení.
        val state = when {
            a.sent && b.sent -> minOf(a, b, compareBy<EetSale>({ it.acceptedAt }, { it.pok }))
            a.sent != b.sent -> if (a.sent) a else b
            else -> maxOf(a, b, compareBy<EetSale>({ it.attempts }, { it.lastAttemptAt }, { it.errorCode }, { it.error }))
        }
        return state.copy(attempts = maxOf(a.attempts, b.attempts))
    }
}

/** Součet tržeb za den nebo měsíc. */
data class EetTotal(val sales: Int, val stornos: Int, val income: Long, val returned: Long, val unsent: Int) {
    val total: Long get() = income + returned
}

object EetOverview {
    fun total(sales: List<EetSale>): EetTotal {
        val (stornos, normal) = sales.partition { it.data.amount < 0 }
        return EetTotal(
            sales = normal.size,
            stornos = stornos.size,
            income = normal.sumOf { it.data.amount },
            returned = stornos.sumOf { it.data.amount },
            unsent = sales.count { !it.sent },
        )
    }

    fun byDay(sales: List<EetSale>, month: YearMonth): List<Pair<LocalDate, EetTotal>> =
        sales.filter { YearMonth.from(it.date) == month }.groupBy { it.date }.toSortedMap().map { (d, l) -> d to total(l) }

    /**
     * Tabulka pro účetní (CSV pro český Excel: středníky, desetinná čárka, UTF-8 se značkou). Jména klientek v ní nejsou.
     */
    fun csv(sales: List<EetSale>): String = buildString {
        append('\uFEFF')
        row("Pořadové číslo", "Datum", "Čas", "Částka Kč", "Druh", "Storno k", "Popis", "Stav", "POK", "Zaevidováno", "EIČ", "Provozovna", "Pokladna", "Prostředí")
        val numbers = sales.associate { it.uid to it.data.number }
        sales.sortedWith(compareBy({ it.data.soldAt }, { it.data.number })).forEach { s ->
            row(
                s.data.number,
                s.date.cz(),
                s.time.clock(),
                Money.plain(s.data.amount),
                if (s.stornoOf != null) "storno" else "tržba",
                s.stornoOf?.let { numbers[it] }.orEmpty(),
                s.label,
                if (s.sent) "zaevidováno" else "NEODESLÁNO",
                s.pok.orEmpty(),
                s.acceptedAt?.let { LocalDateTime.ofInstant(it, EetSigner.ZONE) }?.let { "${it.toLocalDate().cz()} ${it.clock()}" }.orEmpty(),
                s.data.eic,
                s.data.unitId,
                s.data.registerId,
                if (s.environment == EetEnvironment.TEST) "TEST" else "ostrý provoz",
            )
        }
        val t = total(sales)
        row("Celkem", "", "", Money.plain(t.total))
    }

    private fun StringBuilder.row(vararg cells: String) {
        cells.joinTo(this, ";") { cell(it) }
        append("\r\n")
    }

    private fun cell(text: String): String {
        // Text začínající znakem vzorce by Excel spustil. Záporná částka je číslo, ta zůstává.
        val safe = if (text.isNotEmpty() && text[0] in "=+-@\t" && !Regex("-?\\d+,\\d\\d").matches(text)) "'$text" else text
        return if (safe.any { it in ";\"\r\n" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }
}

/** Údaje o podnikateli na účtenku. */
data class ReceiptHeader(val name: String, val address: String, val ico: String)

/** Co na účtence je. Stejný obsah má tisk přes systém i přímý tisk na Bluetooth tiskárně. */
data class ReceiptContent(
    /** Upozornění v rámečku u testovacího provozu, jinak null. */
    val warning: String?,
    val name: String,
    val address: String,
    val ico: String,
    val item: String,
    val amount: String,
    val totalLabel: String,
    val rows: List<Pair<String, String>>,
    val pok: String?,
)

object Receipt {
    fun content(sale: EetSale, header: ReceiptHeader, stornoNumber: String?) = ReceiptContent(
        warning = if (sale.environment == EetEnvironment.TEST) "TEST – NEPLATNÝ DOKLAD" else null,
        name = header.name.trim(),
        address = header.address.trim(),
        ico = header.ico.trim(),
        item = sale.label.trim(),
        amount = Money.format(sale.data.amount),
        totalLabel = if (sale.stornoOf != null) "Vráceno" else "Celkem",
        rows = buildList {
            add("Číslo" to sale.data.number)
            stornoNumber?.let { add("Storno k" to it) }
            add("Datum" to "${sale.date.cz()} ${sale.time.clock()}")
            add("Provozovna" to sale.data.unitId)
            add("Pokladna" to sale.data.registerId)
        },
        pok = sale.pok,
    )

    /**
     * Účtenka jako HTML pro tisk. Obsah má nejvýš 48 mm, tolik potiskne tiskárna s papírem 58 mm. Na širším papíru je uprostřed.
     * POK na ní být nemusí, uvádí se dobrovolně; na jeden řádek se nevejde, proto má vlastní pod popiskem.
     */
    fun html(sale: EetSale, header: ReceiptHeader, stornoNumber: String?): String {
        val c = content(sale, header, stornoNumber)
        return buildString {
            append("<!DOCTYPE html><html lang=\"cs\"><head><meta charset=\"utf-8\">")
            append("<meta name=\"viewport\" content=\"width=device-width\"><style>@page{margin:0}")
            append("body{font-family:sans-serif;font-size:9pt;max-width:48mm;margin:0 auto;padding:2mm 0;overflow-wrap:anywhere}")
            append("h1{font-size:11pt;margin:0}p{margin:1mm 0}table{width:100%;border-collapse:collapse}td{vertical-align:top;padding:0.5mm 0}")
            // Popisky a částky se nikdy nelámou, zalomit se smí jen popis úkonů.
            append("td+td{text-align:right;padding-left:2mm}.fixed td,.price{white-space:nowrap}")
            append(".line{border-top:1px solid #000;margin:1.5mm 0}.total{font-size:12pt;font-weight:bold}")
            append(".test{border:2px solid #000;padding:1mm;text-align:center;font-weight:bold}.pok{font-size:8pt}</style></head><body>")
            c.warning?.let { append("<p class=\"test\">").append(esc(it)).append("</p>") }
            append("<h1>").append(lines(c.name)).append("</h1>")
            if (c.address.isNotEmpty()) append("<p>").append(lines(c.address)).append("</p>")
            if (c.ico.isNotEmpty()) append("<p>IČO: ").append(esc(c.ico)).append("</p>")
            append("<div class=\"line\"></div><table><tr><td>").append(esc(c.item)).append("</td><td class=\"price\">")
            append(c.amount).append("</td></tr></table><div class=\"line\"></div>")
            append("<table class=\"total fixed\"><tr><td>").append(c.totalLabel).append("</td><td>")
            append(c.amount).append("</td></tr></table><div class=\"line\"></div><table class=\"fixed\">")
            c.rows.forEach { (k, v) -> append("<tr><td>").append(k).append("</td><td>").append(esc(v)).append("</td></tr>") }
            append("</table>")
            c.pok?.let { append("<p class=\"pok\">POK<br>").append(esc(it)).append("</p>") }
            append("</body></html>")
        }
    }

    private fun lines(t: String) = esc(t).replace("\n", "<br>")

    private fun esc(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}

private fun LocalDate.cz() = "$dayOfMonth. $monthValue. $year"
private fun LocalDateTime.clock() = "$hour:" + minute.toString().padStart(2, '0')
