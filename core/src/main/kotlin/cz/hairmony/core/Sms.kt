package cz.hairmony.core

import java.text.Normalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

enum class PhoneType {
    /** Mobilní číslo, SMS jde poslat. */
    MOBILE,
    /** Pevná linka (nebo jiné číslo, které SMS nepřijme), SMS se neposílá. */
    LANDLINE,
    /** Neplatné nebo prázdné číslo. */
    INVALID,
}

data class PhoneNumber(val normalized: String, val type: PhoneType)

/** Rozpozná české mobilní číslo a převede ho do tvaru +420XXXXXXXXX. */
object Phones {
    fun classify(raw: String?): PhoneNumber {
        if (raw.isNullOrBlank()) return PhoneNumber("", PhoneType.INVALID)
        var s = raw.trim().filter { it.isDigit() || it == '+' }
        if (s.startsWith("00")) s = "+" + s.substring(2)
        if (s.startsWith("+") && !s.startsWith("+420")) {
            // Zahraniční číslo: nedá se spolehlivě poznat, zda je mobilní, proto se SMS pošle.
            val digits = s.substring(1)
            return if (digits.length in 8..15 && digits.all { it.isDigit() }) {
                PhoneNumber(s, PhoneType.MOBILE)
            } else PhoneNumber(s, PhoneType.INVALID)
        }
        val national = s.removePrefix("+420")
        if (national.length != 9 || !national.all { it.isDigit() }) return PhoneNumber(s, PhoneType.INVALID)
        val type = when (national[0]) {
            '6', '7' -> PhoneType.MOBILE
            else -> PhoneType.LANDLINE // 2–5 pevné linky, 8 a 9 bezplatné / VoIP
        }
        return PhoneNumber("+420$national", type)
    }

    fun isMobile(raw: String?): Boolean = classify(raw).type == PhoneType.MOBILE
}

/** Vyplní šablonu SMS. Zástupné značky: {jmeno}, {datum}, {den}, {cas}, {telefon}, {sluzby}. */
object SmsTemplates {
    const val DEFAULT_REMINDER =
        "Dobrý den, připomínáme Váš zítřejší termín v kadeřnictví Sedmikráska {den} {datum} v {cas}. " +
            "Pokud nemůžete přijít, dejte prosím vědět. Děkujeme."

    const val DEFAULT_CONFIRMATION =
        "Dobrý den, potvrzujeme Váš termín v kadeřnictví Sedmikráska {den} {datum} v {cas}. Těšíme se na Vás. {telefon}"

    /** Výchozí texty starších verzí: bez názvu kadeřnictví, připomínka s telefonem. */
    private val PREVIOUS_DEFAULTS = setOf(
        "Dobrý den, připomínáme Váš zítřejší termín v kadeřnictví {den} {datum} v {cas}. " +
            "Pokud nemůžete přijít, zavolejte prosím na {telefon}. Děkujeme.",
        "Dobrý den, připomínáme Váš zítřejší termín v kadeřnictví Sedmikráska {den} {datum} v {cas}. " +
            "Pokud nemůžete přijít, zavolejte na {telefon}. Děkujeme.",
        "Dobrý den, potvrzujeme Váš termín v kadeřnictví {den} {datum} v {cas}. Těšíme se na Vás. {telefon}",
    )

    /** Uložený text, nebo [default], když žádný není nebo je to nezměněný výchozí text starší verze. */
    fun savedOr(saved: String?, default: String): String =
        if (saved == null || saved.trim() in PREVIOUS_DEFAULTS) default else saved

    private val dayNames = mapOf(
        DayOfWeek.MONDAY to "v pondělí",
        DayOfWeek.TUESDAY to "v úterý",
        DayOfWeek.WEDNESDAY to "ve středu",
        DayOfWeek.THURSDAY to "ve čtvrtek",
        DayOfWeek.FRIDAY to "v pátek",
        DayOfWeek.SATURDAY to "v sobotu",
        DayOfWeek.SUNDAY to "v neděli",
    )

    private val timeFormat = DateTimeFormatter.ofPattern("H:mm")

    fun render(
        template: String,
        start: LocalDateTime,
        clientName: String = "",
        salonPhone: String = "",
        services: String = "",
        withoutDiacritics: Boolean = false,
    ): String {
        val text = template
            .replace("{jmeno}", clientName)
            .replace("{datum}", "${start.dayOfMonth}. ${start.monthValue}.")
            .replace("{den}", dayNames.getValue(start.dayOfWeek))
            .replace("{cas}", start.format(timeFormat))
            .replace("{telefon}", salonPhone)
            .replace("{sluzby}", services)
            .replace(Regex(" {2,}"), " ")
            .trim()
        return if (withoutDiacritics) removeDiacritics(text) else text
    }

    /** Odstraní háčky a čárky. SMS bez diakritiky je levnější (160 místo 70 znaků na jednu zprávu). */
    fun removeDiacritics(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
}

/** Kdy poslat připomínku: den před termínem v nastavený čas (výchozí 16:00). */
object Reminders {
    fun sendTime(appointmentStart: LocalDateTime, at: LocalTime = LocalTime.of(16, 0)): LocalDateTime =
        appointmentStart.toLocalDate().minusDays(1).atTime(at)

    /**
     * Připomínka se má poslat teď, když je den před termínem a už bylo [at] hodin.
     * Termín domluvený až po 16:00 na zítřek dostane připomínku hned.
     * Termín na dnešek připomínku nedostane (text říká „zítra“), potvrzení se posílá při objednání.
     */
    fun isDue(
        appointmentStart: LocalDateTime,
        now: LocalDateTime,
        alreadySent: Boolean,
        at: LocalTime = LocalTime.of(16, 0),
    ): Boolean {
        if (alreadySent) return false
        val dayBefore: LocalDate = appointmentStart.toLocalDate().minusDays(1)
        return now.toLocalDate() == dayBefore && !now.toLocalTime().isBefore(at)
    }

    /** Nejbližší okamžik, kdy má proběhnout kontrola připomínek. */
    fun nextRun(now: LocalDateTime, at: LocalTime = LocalTime.of(16, 0)): LocalDateTime {
        val today = now.toLocalDate().atTime(at)
        return if (now.isBefore(today)) today else today.plusDays(1)
    }
}
