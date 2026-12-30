package cz.hairmony.core

import java.time.YearMonth

/** Statistiky jako sešit: měsíce a úkony zvoleného roku a srovnání všech let. */
object StatisticsExport {
    private val MONTHS = listOf(
        "leden", "únor", "březen", "duben", "květen", "červen", "červenec", "srpen", "září", "říjen", "listopad", "prosinec",
    )

    fun fileName(year: Int) = "hairmony-statistiky-$year.xlsx"

    fun write(stats: Statistics, year: Int): ByteArray = Xlsx.write(sheets(stats, year))

    fun sheets(stats: Statistics, year: Int): List<Sheet> {
        val months = stats.months(year)
        val total = stats.year(year)
        return listOf(
            summary(
                stats, "Měsíce $year", "Měsíc",
                months.map { MONTHS[it.monthValue - 1] to stats.month(it) }, total,
            ),
            services(stats, "Úkony $year", months, total),
            summary(stats, "Roky", "Rok", stats.years.map { it.toString() to stats.year(it) }, null),
        )
    }

    private fun summary(stats: Statistics, name: String, first: String, periods: List<Pair<String, StatTotals>>, total: StatTotals?): Sheet {
        val groups = ServiceGroup.entries.filter { g -> periods.any { (_, t) -> count(stats, t, g) > 0 } }
        fun row(label: String, t: StatTotals, bold: Boolean): List<Cell> = listOf<Cell>(
            Cell.Text(label, bold),
            Cell.Decimal(t.minutes / 60.0, bold),
            t.workMinutes?.let { Cell.Decimal(it / 60.0, bold) } ?: Cell.Text(""),
            Cell.Whole(t.visits, bold),
            Cell.Whole(t.clients, bold),
        ) + groups.map { Cell.Whole(count(stats, t, it), bold) }

        val rows = mutableListOf<List<Cell>>()
        rows += (listOf(first, "Hodiny na klientech", "Práce bez působení (h)", "Návštěvy", "Různí klienti") + groups.map { it.label })
            .map { Cell.Text(it, bold = true) }
        periods.forEach { (label, t) -> rows += row(label, t, bold = false) }
        total?.let { rows += row("Celkem", it, bold = true) }
        rows += emptyList<Cell>()
        val day = stats.now.toLocalDate()
        rows += note("Návštěvy do ${day.dayOfMonth}. ${day.monthValue}. ${day.year}, objednané termíny se nepočítají.")
        rows += note("Hodiny na klientech: čas s klienty v salonu i s působením, dva klienti naráz se počítají jednou.")
        if (periods.any { it.second.workMinutes == null }) {
            rows += note("Práce bez působení chybí tam, kde jsou návštěvy ze starého kalendáře, působení v něm zapsané není.")
        }
        return Sheet(name, listOf(12, 20, 23, 10, 14) + groups.map { it.label.length + 3 }, rows)
    }

    private fun services(stats: Statistics, name: String, months: List<YearMonth>, total: StatTotals): Sheet {
        val byMonth = months.map { stats.month(it).services }
        val rows = mutableListOf<List<Cell>>()
        rows += (listOf("Druh", "Úkon") + months.map { MONTHS[it.monthValue - 1] } + "Celkem").map { Cell.Text(it, bold = true) }
        stats.groups(total).forEach { g ->
            g.services.forEach { s ->
                rows += listOf(Cell.Text(g.group.label), Cell.Text(s.name)) +
                    byMonth.map { Cell.Whole(it[s.id] ?: 0) } + Cell.Whole(s.count, bold = true)
            }
        }
        rows += emptyList<Cell>()
        rows += note("Starý kalendář znal jen hlavní úkony, mytí a foukaná po střihu nebo barvení v něm zapsané nejsou.")
        return Sheet(name, listOf(20, 32) + months.map { 10 } + 10, rows)
    }

    private fun count(stats: Statistics, t: StatTotals, g: ServiceGroup) = stats.groups(t).firstOrNull { it.group == g }?.count ?: 0

    private fun note(text: String): List<Cell> = listOf(Cell.Text(text))
}
