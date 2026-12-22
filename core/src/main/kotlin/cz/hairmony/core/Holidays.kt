package cz.hairmony.core

import java.time.LocalDate

/**
 * České státní a ostatní svátky, kdy se nepracuje (zákon č. 245/2000 Sb.).
 * Počítají se přímo v telefonu, aby platily i bez Google kalendáře se svátky.
 */
object CzechHolidays {
    fun of(year: Int): Map<LocalDate, String> {
        val easter = easterSunday(year)
        return mapOf(
            LocalDate.of(year, 1, 1) to "Nový rok",
            easter.minusDays(2) to "Velký pátek",
            easter.plusDays(1) to "Velikonoční pondělí",
            LocalDate.of(year, 5, 1) to "Svátek práce",
            LocalDate.of(year, 5, 8) to "Den vítězství",
            LocalDate.of(year, 7, 5) to "Cyril a Metoděj",
            LocalDate.of(year, 7, 6) to "Mistr Jan Hus",
            LocalDate.of(year, 9, 28) to "Den české státnosti",
            LocalDate.of(year, 10, 28) to "Vznik Československa",
            LocalDate.of(year, 11, 17) to "Den boje za svobodu a demokracii",
            LocalDate.of(year, 12, 24) to "Štědrý den",
            LocalDate.of(year, 12, 25) to "1. svátek vánoční",
            LocalDate.of(year, 12, 26) to "2. svátek vánoční",
        )
    }

    fun of(years: IntRange): Map<LocalDate, String> = years.fold(emptyMap()) { all, y -> all + of(y) }

    /** Velikonoční neděle (gregoriánský výpočet, Meeus/Jones/Butcher). */
    fun easterSunday(year: Int): LocalDate {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
        val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val n = h + l - 7 * m + 114
        return LocalDate.of(year, n / 31, n % 31 + 1)
    }
}

/** Rozpoznání českého kalendáře svátků od Googlu a dnů volna v něm. */
object GoogleHolidays {
    private const val SUFFIX = "#holiday@group.v.calendar.google.com"

    /** Např. `cs.czech#holiday@group.v.calendar.google.com`; svátky jiných zemí ne. */
    fun isCzechCalendar(id: String?): Boolean =
        id != null && id.endsWith(SUFFIX) && "czech" in id.removeSuffix(SUFFIX).split('.')

    /**
     * Google v kalendáři míchá dny volna s významnými dny (Den matek, Mikuláš), liší se popisem události.
     * Bere se jen den výslovně popsaný jako státní svátek, aby se omylem nezavřel pracovní den.
     */
    fun isDayOff(description: String?): Boolean {
        val first = description?.trim()?.lineSequence()?.firstOrNull()?.trim()?.lowercase() ?: return false
        return first == "státní svátek" || first == "public holiday"
    }
}
