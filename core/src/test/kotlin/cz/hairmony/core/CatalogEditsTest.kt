package cz.hairmony.core

import java.time.DayOfWeek
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class CatalogEditsTest {
    private val base = TestData.catalog

    private fun edited(s: Service) = CatalogEdits.serviceKey(s.id) to CatalogEdits.encode(s)
    private fun form(id: String) = ServiceForm.of(base.service(id))

    @Test
    fun `bez uprav plati cenik ze souboru`() = assertEquals(base, CatalogEdits.apply(base, emptyMap()))

    @Test
    fun `kazdy ukon z ceniku prezije ulozeni beze zmeny`() {
        val edits = base.services.associate(::edited)
        assertEquals(base.services, CatalogEdits.apply(base, edits).services)
        base.services.forEach { assertNull(ServiceForm.of(it).error(), it.id) }
        base.services.forEach { assertEquals(it, ServiceForm.of(it).toService(it)) }
    }

    @Test
    fun `nova cena a cas se pouziji ve vypoctu`() {
        val f = form("strih").let {
            it.copy(price = it.price + (HairLength.SHORT to "290"), work = it.work + (HairLength.SHORT to "35"), wait = "10")
        }
        assertNull(f.error())
        val catalog = CatalogEdits.apply(base, mapOf(edited(f.toService(base.service("strih")))))
        val plan = PriceCalculator(catalog).calculate(listOf(VisitItem("strih")), HairLength.SHORT)
        assertEquals(290, plan.totalPrice)
        assertEquals(listOf(TestData.work(35), TestData.wait(10)), plan.phases)
        // Ostatní úkony se nezměnily.
        assertEquals(base.services.filter { it.id != "strih" }, catalog.services.filter { it.id != "strih" })
    }

    @Test
    fun `hodinova sazba jde zmenit`() {
        val s = form("spolecensky_uces").copy(hourlyRate = "640").toService(base.service("spolecensky_uces"))
        val catalog = CatalogEdits.apply(base, mapOf(edited(s)))
        assertEquals(320, PriceCalculator(catalog).calculate(listOf(VisitItem(s.id, minutes = 30)), HairLength.LONG).totalPrice)
    }

    @Test
    fun `vlastni ukon jde pouzit i kdyz se uz nenabizi`() {
        val id = CatalogEdits.CUSTOM_PREFIX + "1"
        val lengths = HairLength.entries.associateWith { "100" }
        val s = ServiceForm.of(CatalogEdits.blank(id))
            .copy(name = "Keratin", price = lengths, work = lengths, hidden = true).toService(CatalogEdits.blank(id))
        val catalog = CatalogEdits.apply(base, mapOf(edited(s)))
        assertEquals(s, catalog.service(id))
        assertEquals("Keratin", ItemsLabel.of(listOf(VisitItem(id)), catalog))
        assertEquals(100, PriceCalculator(catalog).calculate(listOf(VisitItem(id)), HairLength.SHORT).totalPrice)
    }

    @Test
    fun `chyby ve formulari`() {
        val f = form("strih")
        assertNotNull(f.copy(name = " ").error())
        assertNotNull(f.copy(price = f.price + (HairLength.SHORT to "")).error())
        assertNotNull(f.copy(price = f.price + (HairLength.SHORT to "-5")).error())
        assertNotNull(f.copy(work = f.work + (HairLength.SHORT to "20,5")).error())
        assertNotNull(f.copy(wait = "x").error())
        assertNotNull(form("spolecensky_uces").copy(hourlyRate = "").error())
        val none = HairLength.entries.associateWith { "" }
        assertNotNull(f.copy(price = none, work = none, workLow = none).error())
        // Úkon se pro jednu délku nedělá.
        fun without(m: Map<HairLength, String>) = m + (HairLength.LONG to "")
        assertNull(f.copy(price = without(f.price), work = without(f.work), workLow = without(f.workLow)).error())
    }

    @Test
    fun `bezny tyden jde zmenit i zavrit`() {
        val catalog = CatalogEdits.apply(
            base,
            mapOf(
                CatalogEdits.hoursKey(DayOfWeek.MONDAY) to "09:00-12:00,13:00-19:00",
                CatalogEdits.hoursKey(DayOfWeek.TUESDAY) to "",
            ),
        )
        val finder = SlotFinder(catalog)
        val slots = finder.slotsForDay(TestData.MONDAY, listOf(TestData.work(30)), emptyList())
        assertEquals(LocalTime.of(9, 0), slots.first().start.toLocalTime())
        assertEquals(LocalTime.of(18, 30), slots.last().start.toLocalTime())
        assertEquals(listOf("Dopoledne", "Odpoledne", "Večer"), slots.map { it.part.name }.distinct())
        assertEquals(emptyList(), finder.slotsForDay(TestData.TUESDAY, listOf(TestData.work(30)), emptyList()))
        assertEquals(base.schedule.hoursFor(DayOfWeek.WEDNESDAY), catalog.schedule.hoursFor(DayOfWeek.WEDNESDAY))
    }

    @Test
    fun `nove ceny z aplikace nahradi upravene, casy a vlastni ukony zustanou`() {
        val strih = base.service("strih")
        val balayage = base.service("balayage")
        val uces = base.service("spolecensky_uces")
        val short = HairLength.SHORT
        val custom = CatalogEdits.blank(CatalogEdits.CUSTOM_PREFIX + "1")
            .copy(name = "Keratin", priceByLength = mapOf(short to 700), workMinByLength = mapOf(short to 60))
        val edits = mapOf(
            // Jen jiná cena, jiná cena i čas, délka navíc, hodinová sazba, vlastní úkon.
            edited(base.service("myti").copy(priceByLength = base.service("myti").priceByLength + (short to 50))),
            edited(strih.copy(priceByLength = strih.priceByLength + (short to 200), workMinByLength = strih.workMinByLength + (short to 25))),
            edited(balayage.copy(priceByLength = balayage.priceByLength + (short to 333), workMinByLength = balayage.workMinByLength + (short to 40))),
            edited(uces.copy(hourlyRate = 480)),
            edited(custom),
            CatalogEdits.hoursKey(DayOfWeek.MONDAY) to "09:00-12:00",
        )
        val changes = CatalogEdits.basePrices(base, edits)
        assertEquals(setOf("myti", "strih", "balayage", "spolecensky_uces").map(CatalogEdits::serviceKey).toSet(), changes.keys)
        assertNull(changes[CatalogEdits.serviceKey("myti")])
        assertNull(changes[CatalogEdits.serviceKey("spolecensky_uces")])

        val after = (edits + changes).mapNotNull { (k, v) -> v?.let { k to it } }.toMap() + (CatalogEdits.PRICES_FROM to "2027-01-01")
        val catalog = CatalogEdits.apply(base, after)
        assertEquals(strih.priceByLength, catalog.service("strih").priceByLength)
        assertEquals(25, catalog.service("strih").workMinByLength[short])
        assertEquals(333, catalog.service("balayage").priceByLength[short])
        assertEquals(700, catalog.service(custom.id).priceByLength[short])
        assertEquals(LocalTime.of(9, 0), catalog.schedule.hoursFor(DayOfWeek.MONDAY).single().from)
    }

    @Test
    fun `poskozena uprava se preskoci`() {
        val edits = mapOf("ukon:strih" to "{", "ukon:myti" to "{}", "doba:1" to "nesmysl", "neco" to "x", "ukon:vlastni_1" to "[]")
        assertEquals(base, CatalogEdits.apply(base, edits))
    }
}
