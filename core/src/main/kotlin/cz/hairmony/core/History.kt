package cz.hairmony.core

import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// Převod historie salonu ze dvou exportů Google:
//  - kalendář (.ics): událost „BMS Nováková Jana“ = barvení, melír, střih,
//  - kontakty (.csv): v poznámce datum a receptura („31.7.2019 / barvení / 4.6 50g + 75g 6%“).
// Výsledkem jsou klientky, jejich návštěvy a receptury. Nic se tu nečte z Androidu, proto jde vše testovat.

/** Událost z kalendáře v místním čase salonu. */
data class CalendarEvent(
    val start: LocalDateTime,
    val end: LocalDateTime,
    val title: String,
    val description: String = "",
)

/** Kontakt z exportu Google Kontaktů. [nameParts] jsou pole jména tak, jak je kdo vyplnil. */
data class ContactRecord(val nameParts: List<String>, val phones: List<String>, val notes: String) {
    val displayName: String get() = nameParts.filter { it.isNotBlank() }.joinToString(" ").trim()
}

/** Jeden úkon zapsaný písmenem ve zkratce. */
data class HistoryService(val letter: Char, val serviceId: String, val label: String)

/** Část názvu události pro jednu klientku: „9:00 BS Nováková“. */
data class TitleSegment(
    val time: LocalTime?,
    val code: String,
    val name: String,
    val phone: String? = null,
    /** Jméno přesně jak je v kalendáři (včetně závorek), pro přesnou shodu s názvem kontaktu. */
    val rawName: String = name,
)

/** Datovaný záznam z poznámky kontaktu. Prázdné [dates] = poznámka bez data. */
data class NoteEntry(val dates: List<LocalDate>, val text: String) {
    val date: LocalDate? get() = dates.firstOrNull()
}

data class ImportedClient(
    /** Stálý klíč klientky v rámci jednoho importu. */
    val key: String,
    val name: String,
    val phone: String,
    /** Celá poznámka z kontaktu beze změn. */
    val contactNotes: String,
    val entries: List<NoteEntry>,
    val fromContact: Boolean,
)

data class ImportedVisit(
    val clientKey: String,
    val start: LocalDateTime,
    val durationMin: Int,
    /** Zkratka z kalendáře velkými písmeny, např. „BMS“. */
    val code: String,
    /** Úkony jako ID z ceníku, opakované podle počtu (SS = dvakrát střih). */
    val serviceIds: List<String>,
    val label: String,
    /** Původní název události. */
    val title: String,
    /** Receptura z kontaktu ke stejnému dni, pokud se našla. */
    val recipe: String?,
    /** Úkony naplánovaného termínu, jak je kadeřnice zkontrolovala (jen ze souboru kartotéky). */
    val plannedItems: List<VisitItem>? = null,
    /** Náročnost (délka vlasů) naplánovaného termínu. */
    val hairLength: HairLength? = null,
    /** Nízká náročnost naplánovaného termínu. */
    val lowDemand: Boolean = false,
)

data class ImportReport(
    val eventsTotal: Int,
    val visits: Int,
    val clients: Int,
    val clientsFromContacts: Int,
    val visitsMatchedToContact: Int,
    val recipesMatchedToVisit: Int,
    val recipesTotal: Int,
    /** Události se zkratkou, které nevypadají jako návštěva (neznámá písmena), a jejich počet. */
    val skippedCodes: Map<String, Int>,
    /** Jména z kalendáře, ke kterým se nenašel jednoznačný kontakt, s počtem návštěv. */
    val unmatchedNames: Map<String, Int>,
    /** Jména, která sedí na víc kontaktů. */
    val ambiguousNames: Map<String, Int>,
    /** Přehled párování jmen z kalendáře na kontakty (pro kontrolu v tabulce). */
    val names: List<NameMatch> = emptyList(),
    /** Totéž jen pro návštěvy od [HistoryBuilder.FULL_MATCHING_FROM]. */
    val recentNames: List<NameMatch> = emptyList(),
    /** Klienti ze souboru, kteří jsou v kartotéce smazaní, takže se nevrátili. */
    val skippedDeleted: Int = 0,
)

/** Jak se jméno z kalendáře spárovalo s kontaktem. */
enum class MatchStatus(val label: String) {
    PHONE("podle telefonu"),
    FAMILY("rodina, jediný kontakt s tímto příjmením"),
    SURE("jisté (příjmení + jméno/iniciála)"),
    SURNAME_ONLY("jen příjmení, jediný kontakt"),
    BEST_GUESS("odhad (příjmení, ostatní kontakty mají jiné jméno)"),
    BY_RECIPE("podle data v poznámce kontaktu"),
    AMBIGUOUS("nejasné, víc kontaktů"),
    CONFLICT("kontakt má jiné křestní jméno"),
    NOT_FOUND("kontakt nenalezen"),
    OLD_NOT_MATCHED("starší záznam bez jednoznačné shody, nepárováno"),
}

data class Match<T>(val contact: T?, val status: MatchStatus, val candidates: List<T>) {
    fun <R> map(f: (T) -> R): Match<R> = Match(contact?.let(f), status, candidates.map(f))
}

/** Souhrn pro jedno jméno z kalendáře: kolik návštěv, ke kterým kontaktům se přiřadily a proč. */
data class NameMatch(
    val calendarName: String,
    val visits: Int,
    /** Jméno kontaktu, telefon, počet návštěv. */
    val contacts: List<Triple<String, String, Int>>,
    val statuses: Map<MatchStatus, Int>,
    val candidates: List<Pair<String, String>>,
)

data class ImportedHistory(
    val clients: List<ImportedClient>,
    val visits: List<ImportedVisit>,
    val report: ImportReport,
    /** Chemie u návštěv (jen ze souboru kartotéky). */
    val chemistry: List<ChemVisit> = emptyList(),
)

/** Význam písmen ve zkratkách v kalendáři. */
object VisitCodes {
    val letters: Map<Char, HistoryService> = listOf(
        HistoryService('S', "strih", "Střih"),
        HistoryService('B', "barveni", "Barvení"),
        HistoryService('M', "melir_blond", "Melír"),
        HistoryService('F', "foukana", "Foukaná"),
        HistoryService('V', "vodova", "Vodová"),
        HistoryService('T', "trvala", "Trvalá"),
        HistoryService('U', "spolecensky_uces", "Účes"),
        HistoryService('P', "barveni", "Přeliv"),
        HistoryService('Ž', "regenerace_maska_styling", "Žehlení"),
    ).associateBy { it.letter }

    /** Zkratky, které písmeny vypadají jako návštěva, ale jsou to osobní poznámky. */
    private val notVisits = setOf("MBP")

    /** Úkony ve zkratce, nebo null, když zkratka obsahuje neznámé písmeno. */
    fun parse(code: String): List<HistoryService>? {
        val up = code.uppercase()
        if (up.isEmpty() || up.length > 6 || up in notVisits) return null
        return up.map { letters[it] ?: return null }
    }

    /** „Barvení, melír, střih“, opakované úkony jako „Střih ×2“. */
    fun label(code: String): String {
        val services = parse(code) ?: return code
        return services.groupBy { it.label }.entries.mapIndexed { i, (label, list) ->
            val name = if (i == 0) label else label.lowercase()
            if (list.size > 1) "$name ×${list.size}" else name
        }.joinToString(", ")
    }
}

/** Čtení kalendáře ve formátu iCalendar (.ics). */
object IcsParser {
    private val zone: ZoneId = ZoneId.of("Europe/Prague")

    fun parse(text: String): List<CalendarEvent> {
        // Pokračovací řádky začínají mezerou nebo tabulátorem.
        val unfolded = text.replace("\r\n", "\n").replace(Regex("\n[ \t]"), "")
        val events = mutableListOf<CalendarEvent>()
        var props: MutableMap<String, Pair<String, String>>? = null
        for (line in unfolded.split('\n')) {
            when {
                line == "BEGIN:VEVENT" -> props = mutableMapOf()
                line == "END:VEVENT" -> {
                    props?.let { p -> toEvent(p)?.let(events::add) }
                    props = null
                }
                props != null -> {
                    val colon = line.indexOf(':')
                    if (colon <= 0) continue
                    val head = line.substring(0, colon)
                    val name = head.substringBefore(';')
                    if (name !in props!!) props!![name] = head to line.substring(colon + 1)
                }
            }
        }
        return events
    }

    private fun toEvent(p: Map<String, Pair<String, String>>): CalendarEvent? {
        val start = p["DTSTART"]?.let { parseTime(it.first, it.second) } ?: return null
        val end = p["DTEND"]?.let { parseTime(it.first, it.second) } ?: start
        return CalendarEvent(
            start = start,
            end = end,
            title = unescape(p["SUMMARY"]?.second ?: ""),
            description = unescape(p["DESCRIPTION"]?.second ?: ""),
        )
    }

    private val dateTime = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val dateOnly = DateTimeFormatter.ofPattern("yyyyMMdd")

    /** Čas v UTC (končí Z) převede na pražský, čas s TZID nebo bez zóny bere jako místní. */
    internal fun parseTime(head: String, value: String): LocalDateTime? = runCatching {
        when {
            value.length == 8 -> LocalDate.parse(value, dateOnly).atStartOfDay()
            value.endsWith("Z") -> {
                val utc = LocalDateTime.parse(value.dropLast(1), dateTime)
                LocalDateTime.ofInstant(utc.toInstant(java.time.ZoneOffset.UTC), zone)
            }
            head.contains("TZID=") && !head.contains("Europe/Prague") -> {
                val tz = ZoneId.of(head.substringAfter("TZID=").substringBefore(';'))
                LocalDateTime.parse(value, dateTime).atZone(tz).withZoneSameInstant(zone).toLocalDateTime()
            }
            else -> LocalDateTime.parse(value, dateTime)
        }
    }.getOrNull()

    private fun unescape(s: String) = s
        .replace("\\n", "\n").replace("\\N", "\n")
        .replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\")
}

/** Čtení exportu Google Kontaktů (.csv, víceřádkové poznámky v uvozovkách). */
object ContactsCsvParser {
    fun parse(text: String): List<ContactRecord> {
        val rows = readCsv(text.removePrefix("\uFEFF"))
        if (rows.isEmpty()) return emptyList()
        val header = rows.first()
        fun idx(name: String) = header.indexOf(name)
        val nameCols = listOf("First Name", "Middle Name", "Last Name", "Nickname").map(::idx).filter { it >= 0 }
        val phoneCols = header.indices.filter { header[it].matches(Regex("Phone \\d+ - Value")) }
        val notesCol = idx("Notes")
        return rows.drop(1).mapNotNull { r ->
            fun col(i: Int) = r.getOrNull(i)?.trim().orEmpty()
            val names = nameCols.map(::col)
            // V jednom poli může být víc čísel oddělených „:::“.
            val phones = phoneCols.flatMap { col(it).split(":::") }.map { it.trim() }.filter { it.isNotEmpty() }
            val notes = if (notesCol >= 0) col(notesCol) else ""
            if (names.all { it.isBlank() } && phones.isEmpty()) null else ContactRecord(names, phones, notes)
        }
    }

    /** Jednoduché čtení CSV podle RFC 4180. */
    internal fun readCsv(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"'); i++
                    } else quoted = false
                } else field.append(c)
            } else when (c) {
                '"' -> quoted = true
                ',' -> { row.add(field.toString()); field.clear() }
                '\r' -> {}
                '\n' -> { row.add(field.toString()); field.clear(); rows.add(row); row = mutableListOf() }
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) { row.add(field.toString()); rows.add(row) }
        return rows
    }
}

/** Rozdělení názvu události na klientky a zkratky. */
object TitleParser {
    private const val CODE_CHARS = "SBMFVTUPŽ"
    private val timeRe = Regex("""(\d{1,2})[:.](\d{2})(?!\d)""")
    private val phoneRe = Regex("""(?:\+420\s?)?[67]\d{2}\s?\d{3}\s?\d{3}""")
    /** První slovo po zkratce, které ukazuje na osobní událost, ne na klientku. */
    private val personalWords = setOf(
        "schůzka", "schuzka", "oslava", "in", "účtenky", "nastavit", "faktura", "složenka", "podpis",
        "nakupy", "nákupy", "penize", "peníze", "porada", "školení", "skoleni",
    )

    /**
     * Rozdělí název na části po klientkách. Vrací null, když název nezačíná zkratkou úkonů
     * (osobní událost, dovolená, lékař).
     */
    fun parse(title: String): List<TitleSegment>? {
        val t = title.trim()
        val first = Regex("""^([A-ZÁČĎÉĚÍŇÓŘŠŤÚŮÝŽ]{1,6})(?=\s|$)""").find(t) ?: return null
        val firstCode = first.groupValues[1]
        if (VisitCodes.parse(firstCode) == null) return null
        val rest = t.substring(first.range.last + 1).trim()
        val firstWord = rest.split(Regex("\\s+")).firstOrNull().orEmpty().trimEnd(',', '.').lowercase()
        if (firstWord in personalWords) return null

        // 1) Rozdělit podle časů: „BS Vzorová 8:45 S Kučera“.
        val pieces = mutableListOf<Pair<LocalTime?, String>>()
        var cursor = 0
        var currentTime: LocalTime? = null
        for (m in timeRe.findAll(rest)) {
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2].toInt()
            if (h > 23 || min > 59) continue
            pieces += currentTime to rest.substring(cursor, m.range.first)
            currentTime = LocalTime.of(h, min)
            cursor = m.range.last + 1
        }
        pieces += currentTime to rest.substring(cursor)

        val segments = mutableListOf<TitleSegment>()
        pieces.forEachIndexed { index, (time, rawText) ->
            var text = rawText.trim().trim(',', ' ')
            var code = if (index == 0) firstCode else ""
            if (index > 0) {
                // Po čase může být zkratka i malým písmem („8:30 f Nováková“) nebo nalepená („15:30BS“).
                val m = Regex("""^([$CODE_CHARS${CODE_CHARS.lowercase()}]{1,6})(?=\s|$|[A-ZÁČĎÉĚÍŇÓŘŠŤÚŮÝŽ][a-záčďéěíňóřšťúůýž])""").find(text)
                if (m != null && VisitCodes.parse(m.groupValues[1]) != null &&
                    (m.groupValues[1].length == 1 || m.groupValues[1] == m.groupValues[1].uppercase())
                ) {
                    code = m.groupValues[1].uppercase()
                    text = text.substring(m.range.last + 1).trim()
                }
            }
            if (text.isEmpty() && code.isEmpty()) return@forEachIndexed
            // 2) Uvnitř části: další zkratka velkými písmeny před jménem („B Nováková SM Dvořáková“).
            splitInner(code, text).forEachIndexed { j, (c, n) ->
                segments += TitleSegment(if (j == 0) time else null, c, n)
            }
        }
        // Zkratka bez jména („SB SB Nováková a dcera“) převezme jméno další části.
        val fixed = segments.mapIndexed { i, s ->
            if (cleanName(s.name).isBlank()) s.copy(name = segments.drop(i + 1).firstOrNull { cleanName(it.name).isNotBlank() }?.name ?: s.name) else s
        }
        return fixed.map { s ->
            val phone = phoneRe.find(s.name)?.value
            s.copy(name = cleanName(s.name), phone = phone?.let { Phones.classify(it).normalized }, rawName = s.name.trim())
        }
    }

    private fun splitInner(code: String, text: String): List<Pair<String, String>> {
        val re = Regex("""(?<=\s|^)([$CODE_CHARS]{1,6})\s+(?=[A-ZÁČĎÉĚÍŇÓŘŠŤÚŮÝŽ][a-záčďéěíňóřšťúůýž])""")
        val out = mutableListOf<Pair<String, String>>()
        var c = code
        var start = 0
        for (m in re.findAll(text)) {
            if (VisitCodes.parse(m.groupValues[1]) == null) continue
            if (m.range.first == 0) { // zkratka hned na začátku části
                if (c.isEmpty()) { c = m.groupValues[1]; start = m.range.last + 1; continue }
            }
            out += c to text.substring(start, m.range.first)
            c = m.groupValues[1]
            start = m.range.last + 1
        }
        out += c to text.substring(start)
        return out.filter { it.first.isNotEmpty() || it.second.isNotBlank() }
    }

    /** Jméno bez telefonu, cen a poznámek v závorkách. */
    fun cleanName(raw: String): String = raw
        .replace(Regex("""\(.*?\)"""), " ")
        .replace(phoneRe, " ")
        .replace(Regex("""-?\d+\s*(kč|Kč|,-)"""), " ")
        .replace(Regex("""[?!]"""), " ")
        .trim().trim(',', '-', ' ', '.')
        .replace(Regex("\\s+"), " ")
}

/** Rozdělení poznámky kontaktu na datované záznamy. */
object NotesParser {
    /** Řádek začínající celým datem: 31.7.2019, 02.05.2019, 13. 4. 2018, 19/2/2020. */
    private val dateLine = Regex("""^\s*(\d{1,2})\s*[./]\s*(\d{1,2})\s*[./]\s*(\d{4}|\d{2}(?!\d))[,;.]?\s*(.*)$""")

    fun parse(notes: String): List<NoteEntry> {
        val entries = mutableListOf<NoteEntry>()
        var dates = mutableListOf<LocalDate>()
        val text = StringBuilder()
        fun flush() {
            val t = text.toString().trim()
            if (t.isNotEmpty() || dates.isNotEmpty()) entries += NoteEntry(dates.toList(), t)
            dates = mutableListOf()
            text.clear()
        }
        for (line in notes.replace("\r", "").split('\n')) {
            val m = dateLine.find(line)
            val date = m?.let { toDate(it.groupValues[1], it.groupValues[2], it.groupValues[3]) }
            if (m != null && date != null) {
                // Více dat za sebou bez textu patří ke stejnému záznamu.
                if (text.isNotBlank()) flush()
                dates += date
                val after = m.groupValues[4].trim()
                if (after.isNotEmpty()) text.appendLine(after)
            } else {
                text.appendLine(line)
            }
        }
        flush()
        return entries.map { it.copy(text = it.text.replace(Regex("\n{3,}"), "\n\n").trim()) }
            .filter { it.text.isNotEmpty() || it.dates.isNotEmpty() }
    }

    private fun toDate(d: String, m: String, y: String): LocalDate? {
        val year = if (y.length == 2) 2000 + y.toInt() else y.toInt()
        if (year !in 2000..2100) return null
        return runCatching { LocalDate.of(year, m.toInt(), d.toInt()) }.getOrNull()
    }

    /** Vypadá poznámka jako kadeřnická (receptura, úkon)? Odliší klientky od ostatních kontaktů. */
    fun looksLikeSalonNote(notes: String): Boolean {
        val n = notes.lowercase()
        return Regex("""\d\s*g\b|\d\s*%|barv|melír|melir|blond|střih|strih|přeliv|trval|odrost|konce|alobal""").containsMatchIn(n)
    }
}

/** Spojí kalendář a kontakty do klientek, návštěv a receptur. */
object HistoryBuilder {
    /** Události s touto značkou v popisu zapsala sama aplikace, do historie nepatří. */
    const val APP_EVENT_MARKER = "[hairmony:"

    /** Slova v kontaktech a kalendáři, která nejsou jméno. */
    private val ignoredTokens = setOf(
        "od", "sestra", "mamka", "maminka", "babicka", "dcera", "syn", "a", "p", "pani", "pan", "zs", "ms",
        "na", "s", "bab", "neter", "holky", "kluci", "deti", "tata", "manzel", "manzelka", "sousedka", "nas",
    )

    /** Od tohoto data se páruje naplno (odhady, receptury). Starší návštěvy jen při jednoznačné shodě. */
    val FULL_MATCHING_FROM: LocalDate = LocalDate.of(2025, 1, 1)

    /** Shody, které platí i pro starší návštěvy: jediný možný kontakt. */
    private val uniqueStatuses = setOf(MatchStatus.PHONE, MatchStatus.SURE, MatchStatus.SURNAME_ONLY, MatchStatus.FAMILY)

    fun build(
        events: List<CalendarEvent>,
        contacts: List<ContactRecord>,
        fullMatchingFrom: LocalDate = FULL_MATCHING_FROM,
    ): ImportedHistory {
        // --- Kontakty: sloučit duplicity podle telefonu, nechat delší poznámku ---
        data class C(val key: String, val record: ContactRecord, val phone: String, val tokens: Set<String>)
        val merged = LinkedHashMap<String, ContactRecord>()
        contacts.forEach { c ->
            val phone = c.phones.map { Phones.classify(it).normalized }.firstOrNull { it.isNotEmpty() }
            val key = phone ?: "jmeno:${norm(c.displayName)}"
            val prev = merged[key]
            if (prev == null || c.notes.length > prev.notes.length) merged[key] = c
        }
        val indexed = merged.map { (key, rec) ->
            C(
                key = "k:$key",
                record = rec,
                phone = rec.phones.firstOrNull()?.let { Phones.classify(it).normalized.ifEmpty { it } } ?: "",
                tokens = tokens(rec.nameParts.joinToString(" ")) + listOfNotNull(trailingInitial(rec.displayName)),
            )
        }
        val byToken = HashMap<String, MutableList<C>>()
        indexed.forEach { c -> c.tokens.forEach { byToken.getOrPut(it) { mutableListOf() } += c } }
        val byPhone = indexed.filter { it.phone.isNotEmpty() }.associateBy { it.phone }
        /** Kontakty podle celého názvu („Vzorová (babička od Evy)“) pro přesnou shodu s kalendářem. */
        val byFullName = indexed.groupBy { norm(it.record.displayName) }

        /** Datované záznamy v poznámkách, aby šlo rozhodnout mezi kontakty se stejným příjmením. */
        val noteDates = indexed.associate { c -> c.key to NotesParser.parse(c.record.notes).flatMap { it.dates }.map { it.toEpochDay() } }

        /**
         * Najde kontakt ke jménu z kalendáře. Příjmení musí sedět celé. Křestní jméno, iniciála („Příkladová B“)
         * nebo domácí jméno („Alča“ = Alena) rozhodne mezi kontakty se stejným příjmením. Když křestní jméno
         * v kalendáři odporuje kontaktu („Ukázková Jana“ × Hana Ukázková), kontakt se nepřiřadí.
         */
        fun pickOne(list: List<C>): C? = when {
            list.size == 1 -> list.first()
            list.isNotEmpty() && list.map { it.tokens }.toSet().size == 1 ->
                list.maxWith(compareBy<C>({ it.phone.isNotEmpty() }, { it.record.notes.length }))
            else -> null
        }

        fun findContact(name: String, phone: String?, day: LocalDate, rawName: String = name): Match<C> {
            phone?.let { p -> byPhone[p]?.let { return Match(it, MatchStatus.PHONE, listOf(it)) } }
            // Celý text z kalendáře se shoduje s názvem jediného kontaktu (i s poznámkou v závorce).
            if (rawName.length > name.length) {
                byFullName[norm(rawName)]?.singleOrNull()?.let { return Match(it, MatchStatus.SURE, listOf(it)) }
            }
            val t = nameTokens(name)
            if (t.isEmpty()) return Match(null, MatchStatus.NOT_FOUND, emptyList())
            // Příjmení = slovo, které má některý kontakt a není běžné křestní jméno.
            val surnames = t.filter { it.length >= 4 && byToken.containsKey(it) && it !in firstNames }
            if (surnames.isEmpty()) {
                // Rodina („Vzorovi“, „Příkladovi“): kontakt s příjmením Vzorová / Příklad, pokud je jediný.
                t.firstOrNull { it.length >= 6 && (it.endsWith("ovi") || it.endsWith("ovy")) }?.let { fam ->
                    val stem = fam.dropLast(3)
                    val fc = (byToken[stem + "ova"].orEmpty() + byToken[stem].orEmpty()).distinct()
                    pickOne(fc)?.let { return Match(it, MatchStatus.FAMILY, fc) }
                    if (fc.isNotEmpty()) return Match(null, MatchStatus.AMBIGUOUS, fc)
                }
                // Jen křestní jména („Petr Pavel“): kontakt musí obsahovat všechna slova.
                val full = t.filter { it.length >= 2 }
                if (full.size < 2) return Match(null, MatchStatus.NOT_FOUND, emptyList())
                val all = full.map { byToken[it].orEmpty().toSet() }.reduce { a, b -> a intersect b }.toList()
                return when {
                    all.size == 1 -> Match(all.first(), MatchStatus.SURE, all)
                    all.isEmpty() -> Match(null, MatchStatus.NOT_FOUND, emptyList())
                    all.map { it.tokens }.toSet().size == 1 ->
                        Match(all.maxWith(compareBy<C>({ it.phone.isNotEmpty() }, { it.record.notes.length })), MatchStatus.SURE, all)
                    else -> Match(null, MatchStatus.AMBIGUOUS, all)
                }
            }
            val candidates = surnames.flatMap { byToken[it].orEmpty() }.distinct()
            // Body za křestní jméno: kladné = shoda, záporné = rozpor, 0 = nic neříká.
            val scored = candidates.map { c ->
                val surnameHits = t.filter { it in surnames && it in c.tokens }.toSet()
                val others = c.tokens.filter { it !in surnameHits }
                // Každé další shodné slovo (křestní jméno, druhé příjmení) 3 body, první příjmení je základ.
                val score = 3 * (surnameHits.size - 1) + t.filter { it !in surnameHits }.sumOf { g ->
                    when {
                        g in c.tokens -> 3
                        g in surnames -> 0
                        else -> givenNameScore(g, others)
                    }
                }
                c to score
            }
            val best = scored.maxOf { it.second }
            var top = scored.filter { it.second == best }.map { it.first }
            // Shoda celého jména: kontakt nemá žádné slovo navíc oproti kalendáři.
            if (top.size > 1) {
                val cover = top.maxOf { c -> t.count { it in c.tokens } }
                top = top.filter { c -> t.count { it in c.tokens } == cover }
            }
            if (top.size > 1) {
                val exact = top.filter { c -> t.toSet().containsAll(c.tokens) }
                if (exact.isNotEmpty()) top = exact
            }
            fun pick(list: List<C>): C? = when {
                list.size == 1 -> list.first()
                // Tentýž člověk uložený vícekrát (jednou bez čísla): vezme se záznam s číslem a delší poznámkou.
                list.map { it.tokens }.toSet().size == 1 ->
                    list.maxWith(compareBy<C>({ it.phone.isNotEmpty() }, { it.record.notes.length }))
                else -> null
            }
            pick(top)?.let { c ->
                return when {
                    best > 0 -> Match(c, MatchStatus.SURE, candidates)
                    best == 0 && candidates.size == 1 -> Match(c, MatchStatus.SURNAME_ONLY, candidates)
                    best == 0 -> Match(c, MatchStatus.BEST_GUESS, candidates)
                    else -> Match(null, MatchStatus.CONFLICT, candidates)
                }
            }
            if (best < 0) return Match(null, MatchStatus.CONFLICT, candidates)
            // Víc kontaktů stejně dobře: rozhodne záznam v poznámce kontaktu ze stejných dnů.
            val near = top.filter { c -> noteDates[c.key].orEmpty().any { kotlin.math.abs(it - day.toEpochDay()) <= 3 } }
            pick(near)?.let { return Match(it, MatchStatus.BY_RECIPE, candidates) }
            return Match(null, MatchStatus.AMBIGUOUS, top)
        }

        // --- Kalendář: návštěvy ---
        data class V(val clientKey: String, val seg: TitleSegment, val start: LocalDateTime, val duration: Int, val title: String)
        val visits = mutableListOf<V>()
        val skipped = HashMap<String, Int>()
        val unmatched = HashMap<String, Int>()
        val ambiguous = HashMap<String, Int>()
        val unmatchedNames = HashMap<String, String>() // klíč -> zobrazované jméno
        var matchedCount = 0
        val nameLog = LinkedHashMap<String, MutableList<Match<Pair<String, String>>>>()
        val recentLog = LinkedHashMap<String, MutableList<Match<Pair<String, String>>>>()
        fun display0(s: TitleSegment) = s.name.ifBlank { s.phone ?: "?" }
        val salonEvents = events.filter { !it.description.contains(APP_EVENT_MARKER) }
        for (e in salonEvents.sortedBy { it.start }) {
            val segs = TitleParser.parse(e.title)
            if (segs == null) {
                Regex("""^([A-ZÁČĎÉĚÍŇÓŘŠŤÚŮÝŽ]{1,6})\s""").find(e.title.trim())?.let {
                    skipped.merge(it.groupValues[1], 1, Int::plus)
                }
                continue
            }
            val totalMin = java.time.Duration.between(e.start, e.end).toMinutes().toInt().coerceAtLeast(0)
            val starts = segs.mapIndexed { i, s ->
                if (i == 0) e.start else s.time?.let { e.start.toLocalDate().atTime(it) }
            }
            segs.forEachIndexed { i, s ->
                if (s.code.isEmpty() || s.name.isBlank() && s.phone == null) return@forEachIndexed
                val start = starts[i] ?: starts.take(i).filterNotNull().last()
                val nextStart = starts.drop(i + 1).filterNotNull().firstOrNull { it > start }
                val duration = when {
                    nextStart != null -> java.time.Duration.between(start, nextStart).toMinutes().toInt()
                    else -> java.time.Duration.between(start, e.end).toMinutes().toInt()
                }.coerceIn(0, maxOf(totalMin, 0))
                val found = findContact(s.name, s.phone, start.toLocalDate(), s.rawName)
                // Starší návštěvy: jen jednoznačná shoda, jinak zůstanou pod jménem z kalendáře.
                val match = if (start.toLocalDate() < fullMatchingFrom && found.status !in uniqueStatuses) {
                    Match(null, MatchStatus.OLD_NOT_MATCHED, found.candidates)
                } else found
                val contact = match.contact
                if (start.toLocalDate() >= fullMatchingFrom) {
                    recentLog.getOrPut(display0(s)) { mutableListOf() } += match.map { c -> c.record.displayName to c.phone }
                }
                val display = s.name.ifBlank { s.phone ?: "?" }
                nameLog.getOrPut(display) { mutableListOf() } += match.map { c -> c.record.displayName to c.phone }
                val key = if (contact != null) {
                    matchedCount++
                    contact.key
                } else {
                    if (match.status == MatchStatus.AMBIGUOUS) ambiguous.merge(display, 1, Int::plus) else unmatched.merge(display, 1, Int::plus)
                    val k = "n:" + tokens(display).sorted().joinToString(" ").ifEmpty { norm(display) }
                    unmatchedNames.putIfAbsent(k, display)
                    k
                }
                visits += V(key, s, start, duration, e.title)
            }
        }

        // --- Klientky: kontakty s návštěvou nebo kadeřnickou poznámkou + jména bez kontaktu ---
        val visitedKeys = visits.map { it.clientKey }.toSet()
        val clients = mutableListOf<ImportedClient>()
        indexed.filter { it.key in visitedKeys || NotesParser.looksLikeSalonNote(it.record.notes) }.forEach { c ->
            clients += ImportedClient(
                key = c.key,
                name = c.record.displayName.ifBlank { c.phone },
                phone = c.phone,
                contactNotes = c.record.notes,
                entries = NotesParser.parse(c.record.notes),
                fromContact = true,
            )
        }
        unmatchedNames.forEach { (k, display) ->
            if (k in visitedKeys) clients += ImportedClient(k, display, "", "", emptyList(), fromContact = false)
        }

        // --- Receptury k návštěvám: stejný den, případně do 3 dnů ---
        val entriesByClient = clients.associate { it.key to it.entries.filter { e -> e.dates.isNotEmpty() && e.text.isNotBlank() } }
        val usedRecipe = HashSet<Pair<String, Int>>()
        val visitsByClient = visits.groupBy { it.clientKey }
        val recipeFor = HashMap<V, String>()
        entriesByClient.forEach { (key, entries) ->
            val vs = visitsByClient[key].orEmpty()
            entries.forEachIndexed { idx, entry ->
                for (d in entry.dates) {
                    val best = vs.filter { it !in recipeFor }
                        .minByOrNull { kotlin.math.abs(it.start.toLocalDate().toEpochDay() - d.toEpochDay()) }
                        ?: continue
                    if (kotlin.math.abs(best.start.toLocalDate().toEpochDay() - d.toEpochDay()) <= 3) {
                        recipeFor[best] = entry.text
                        usedRecipe += key to idx
                    }
                }
            }
        }

        val outVisits = visits.map { v ->
            val services = VisitCodes.parse(v.seg.code).orEmpty()
            ImportedVisit(
                clientKey = v.clientKey,
                start = v.start,
                durationMin = v.duration,
                code = v.seg.code,
                serviceIds = services.map { it.serviceId },
                label = VisitCodes.label(v.seg.code),
                title = v.title,
                recipe = recipeFor[v],
            )
        }
        val report = ImportReport(
            eventsTotal = events.size,
            visits = outVisits.size,
            clients = clients.size,
            clientsFromContacts = clients.count { it.fromContact },
            visitsMatchedToContact = matchedCount,
            recipesMatchedToVisit = usedRecipe.size,
            recipesTotal = entriesByClient.values.sumOf { it.size },
            skippedCodes = skipped.toSortedMapByCount(),
            unmatchedNames = unmatched.toSortedMapByCount(),
            ambiguousNames = ambiguous.toSortedMapByCount(),
            names = summarize(nameLog),
            recentNames = summarize(recentLog),
        )
        return ImportedHistory(clients, outVisits, report)
    }

    private fun summarize(log: Map<String, List<Match<Pair<String, String>>>>): List<NameMatch> =
        log.map { (name, list) ->
                val chosen = list.mapNotNull { it.contact }.groupingBy { it }.eachCount()
                NameMatch(
                    calendarName = name,
                    visits = list.size,
                    contacts = chosen.entries.sortedByDescending { it.value }.map { Triple(it.key.first, it.key.second, it.value) },
                    statuses = list.groupingBy { it.status }.eachCount(),
                    candidates = list.flatMap { it.candidates }.distinct(),
                )
            }.sortedByDescending { it.visits }

    /** Domácí jména a zkratky → úřední jména (malá písmena bez diakritiky). */
    private val nicknames: Map<String, List<String>> = mapOf(
        "alca" to listOf("alena", "alexandra"), "ala" to listOf("alena"), "aja" to listOf("alena", "alexandra", "aneta"),
        "janca" to listOf("jana"), "janka" to listOf("jana"), "janicka" to listOf("jana"),
        "ivca" to listOf("iva", "ivana"), "ivka" to listOf("iva", "ivana"), "ivanka" to listOf("ivana"),
        "evca" to listOf("eva"), "evicka" to listOf("eva"), "evka" to listOf("eva"),
        "misa" to listOf("michaela", "michal", "milena"), "vladka" to listOf("vladimira"), "vlada" to listOf("vladimira", "vladimir"),
        "mila" to listOf("miloslava", "ludmila", "milada", "milena"), "milenka" to listOf("milena"),
        "gabca" to listOf("gabriela"), "gabina" to listOf("gabriela"), "gabka" to listOf("gabriela"),
        "verca" to listOf("veronika"), "verunka" to listOf("veronika"), "verka" to listOf("vera"), "verusk" to listOf("vera"),
        "klarka" to listOf("klara"), "majka" to listOf("marie"), "maja" to listOf("marie"), "marenka" to listOf("marie"),
        "olinka" to listOf("olga"), "standa" to listOf("stanislav", "stanislava"), "stana" to listOf("stanislava"),
        "pepa" to listOf("josef"), "bohdanka" to listOf("bohdana"), "lucka" to listOf("lucie"),
        "katka" to listOf("katerina"), "kaca" to listOf("katerina"), "kacka" to listOf("katerina"),
        "peta" to listOf("petra", "petr"), "petka" to listOf("petra"), "dasa" to listOf("dagmar"),
        "hanka" to listOf("hana"), "hanicka" to listOf("hana"), "irenka" to listOf("irena"), "marcelka" to listOf("marcela"),
        "terezka" to listOf("tereza"), "jarka" to listOf("jaroslava"), "mirka" to listOf("miroslava"),
        "danka" to listOf("daniela", "dana"), "zuzka" to listOf("zuzana"), "kveta" to listOf("kvetoslava"),
        "kvetka" to listOf("kvetoslava"), "liba" to listOf("libuse"), "simca" to listOf("simona"), "nikca" to listOf("nikola"),
        "adelka" to listOf("adela"), "anicka" to listOf("anna"), "anca" to listOf("anna"), "andulka" to listOf("anna"),
        "bara" to listOf("barbora"), "barca" to listOf("barbora"), "tyna" to listOf("kristyna"), "kiki" to listOf("kristyna"),
        "pavlinka" to listOf("pavla", "pavlina"), "magda" to listOf("magdalena"), "sonka" to listOf("sona"),
        "tana" to listOf("tatana"), "tanicka" to listOf("tatana"), "elis" to listOf("eliska"), "eli" to listOf("eliska"),
        "honza" to listOf("jan"), "honzik" to listOf("jan"), "tom" to listOf("tomas"), "tomik" to listOf("tomas"),
        "kuba" to listOf("jakub"), "vojta" to listOf("vojtech"), "ondra" to listOf("ondrej"), "maty" to listOf("matej"),
        "matysek" to listOf("matej"), "jirka" to listOf("jiri"), "fila" to listOf("filip"), "sima" to listOf("simon"),
        "lenicka" to listOf("lenka"), "martinka" to listOf("martina"), "sarka" to listOf("sarka"), "radka" to listOf("radka", "radmila"),
        "zdenicka" to listOf("zdenka", "zdenka"), "zdena" to listOf("zdenka", "zdenek"), "vlasta" to listOf("vlasta", "vlastimila"),
        "dominka" to listOf("dominika"), "nela" to listOf("nela", "nella"), "renda" to listOf("renata"),
    )

    /** Běžná křestní jména (bez diakritiky), aby se „Marie“ nebo „Jana“ nebrala jako příjmení. */
    private val firstNames: Set<String> = nicknames.keys + nicknames.values.flatten() + setOf(
        "jana", "marie", "petra", "hana", "eva", "lenka", "martina", "alena", "vera", "monika", "lucie", "katerina",
        "michaela", "ivana", "iva", "zuzana", "veronika", "jitka", "tereza", "dana", "pavla", "marketa", "kristyna",
        "anna", "barbora", "simona", "irena", "renata", "vladimira", "milena", "blanka", "zdenka", "sarka", "andrea",
        "nikola", "eliska", "klara", "gabriela", "adela", "dagmar", "ludmila", "jarmila", "jaroslava", "miroslava",
        "stanislava", "olga", "marcela", "radka", "romana", "helena", "libuse", "kveta", "bohdana", "magdalena",
        "denisa", "karolina", "natalie", "sona", "edita", "vendula", "vendulka", "ilona", "iveta", "lada", "miluse",
        "vlasta", "hedvika", "jindriska", "lydie", "emilie", "ema", "sabina", "silvie", "aneta", "pavlina", "milada",
        "martin", "petr", "jan", "pavel", "tomas", "jiri", "josef", "jakub", "lukas", "ondrej", "vojtech", "david",
        "michal", "milan", "marek", "filip", "adam", "stanislav", "ladislav", "zdenek", "karel", "frantisek", "vaclav",
        "roman", "richard", "daniel", "matej", "libor", "miroslav", "jaroslav", "vladimir", "antonin", "simon",
        "patrik", "dominik", "radek", "ales", "ivan", "viktor", "lubos", "ludek", "vit", "kamil", "dalibor", "oldrich",
    )

    /** Shoda křestního jména z kalendáře [g] se slovy kontaktu [others] (bez příjmení). */
    private fun givenNameScore(g: String, others: List<String>): Int {
        if (others.isEmpty()) return 0
        if (g in others) return 3
        nicknames[g]?.let { full -> if (full.any { it in others }) return 3 }
        // Iniciála nebo zkratka: „B“ = Bohdana, „Vl“ = Vladimíra, „Zd“ = Zdeňka.
        // Shoda s křestním jménem má přednost před jiným slovem v kontaktu („teta od Vladimíry“).
        fun w(token: String) = if (token in firstNames) 2 else 1
        if (g.length <= 2) return others.filter { it.startsWith(g) }.maxOfOrNull(::w) ?: -1
        return others.filter { it.length >= 3 && it.take(3) == g.take(3) }.maxOfOrNull(::w) ?: -1
    }

    /** Slova jména z kalendáře včetně iniciál („Příkladová B“). */
    private fun trailingInitial(s: String): String? {
        val last = s.trim().split(Regex("\\s+")).lastOrNull().orEmpty().trimEnd('.')
        return if (last.length == 1 && last[0].isUpperCase()) norm(last) else null
    }

    private fun nameTokens(s: String): List<String> {
        val base = norm(s).split(Regex("[^a-z]+")).filter { it.isNotEmpty() && it !in ignoredTokens }
        // Iniciála na konci („Vzorová A“) se bere, i když je to jinak spojka „a“.
        val last = s.trim().split(Regex("\\s+")).lastOrNull().orEmpty().trimEnd('.')
        val initial = if (last.length == 1 && last[0].isUpperCase()) norm(last) else null
        return (base + listOfNotNull(initial)).distinct()
    }

    /** Malá písmena bez diakritiky. */
    fun norm(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    /** Slova jména použitelná pro hledání (bez zkratek a slov jako „sestra“). */
    fun tokens(s: String): Set<String> = norm(s)
        .split(Regex("[^a-z]+"))
        .filter { it.length >= 2 && it !in ignoredTokens }
        .toSet()

    private fun Map<String, Int>.toSortedMapByCount(): Map<String, Int> =
        entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .associate { it.key to it.value }
}
