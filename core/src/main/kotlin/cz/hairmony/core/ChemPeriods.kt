package cz.hairmony.core

import java.time.LocalDate

/** Jak dlouhé období ukazuje přehled chemie. [months] 0 = jeden týden. */
enum class ChemPeriod(val label: String, val months: Int) {
    WEEK("Týden", 0),
    MONTH_1("1 měsíc", 1),
    MONTH_2("2 měsíce", 2),
    MONTH_3("3 měsíce", 3),
}

/**
 * Stránkování přehledu chemie. Po týdnech je stránka číslo týdne z [Weeks]. Delší období začíná dnem [anchor]
 * (stránka [CENTER]) a šipky ho posouvají o celou jeho délku, takže na sebe období navazují bez mezer.
 */
data class ChemPaging(val period: ChemPeriod, val anchor: LocalDate) {
    val count: Int get() = if (period == ChemPeriod.WEEK) Weeks.COUNT else 2 * CENTER + 1
    val initialPage: Int get() = if (period == ChemPeriod.WEEK) Weeks.pageOf(anchor) else CENTER

    /** První den období. */
    fun from(page: Int): LocalDate =
        if (period == ChemPeriod.WEEK) Weeks.mondayOf(page) else anchor.plusMonths((page - CENTER).toLong() * period.months)

    /** První den po období. */
    fun until(page: Int): LocalDate = from(page + 1)

    /** Jiná délka období od stejného dne, jaký je právě zobrazený. */
    fun switchTo(period: ChemPeriod, page: Int) = ChemPaging(period, from(page))

    companion object {
        const val CENTER = 60
    }
}
