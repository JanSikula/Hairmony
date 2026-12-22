package cz.hairmony.core

import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Ceník se načítá ze stejného souboru, který aplikace používá (app/src/main/assets/sluzby.json). */
object TestData {
    val catalog: Catalog by lazy {
        val path = System.getProperty("sluzby") ?: "../app/src/main/assets/sluzby.json"
        CatalogParser.parse(File(path).readText())
    }

    /** Pondělí 7. 12. 2026. */
    val MONDAY: LocalDate = LocalDate.of(2026, 12, 7)
    val TUESDAY: LocalDate = MONDAY.plusDays(1)
    val SATURDAY: LocalDate = MONDAY.plusDays(5)

    fun at(date: LocalDate, h: Int, m: Int = 0): LocalDateTime = date.atTime(LocalTime.of(h, m))

    fun work(min: Int) = Phase(PhaseKind.WORK, min)
    fun wait(min: Int) = Phase(PhaseKind.WAIT, min)
}
