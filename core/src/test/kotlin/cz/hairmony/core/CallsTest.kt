package cz.hairmony.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CallTrackerTest {
    private val a = "+420777111222"
    private val b = "+420603333444"
    private val min = 60_000L

    @Test
    fun `prichozi hovor, hlaseni chodi dvakrat v libovolnem poradi`() {
        var s = CallTracker.onState(null, CallPhase.RINGING, null, 1000)
        assertNull(CallTracker.visible(s, 1000))
        s = CallTracker.onState(s, CallPhase.RINGING, "777 111 222", 1001)
        s = CallTracker.onState(s, CallPhase.ACTIVE, "00420777111222", 5000)
        s = CallTracker.onState(s, CallPhase.ACTIVE, null, 5001)
        assertEquals(listOf(a), s?.numbers)
        assertTrue(CallTracker.visible(s, 6000)!!.ongoing)
    }

    @Test
    fun `odchozi hovor zacina rovnou jako aktivni`() {
        val s = CallTracker.onState(null, CallPhase.ACTIVE, "+420 777 111 222", 0)
        assertEquals(listOf(a), CallTracker.visible(s, 1)?.numbers)
    }

    @Test
    fun `po zaveseni se nabizi jeste 10 minut`() {
        var s = CallTracker.onState(null, CallPhase.ACTIVE, a, 0)
        s = CallTracker.onState(s, CallPhase.IDLE, a, 20 * min)
        s = CallTracker.onState(s, CallPhase.IDLE, null, 21 * min)
        assertEquals(false, CallTracker.visible(s, 29 * min)?.ongoing)
        assertNull(CallTracker.visible(s, 30 * min))
    }

    @Test
    fun `dalsi hovor nahradi predchozi, i kdyz ma skryte cislo`() {
        var s = CallTracker.onState(null, CallPhase.ACTIVE, a, 0)
        s = CallTracker.onState(s, CallPhase.IDLE, null, min)
        s = CallTracker.onState(s, CallPhase.RINGING, "", 2 * min)
        assertNull(CallTracker.visible(s, 2 * min))
    }

    @Test
    fun `druhy hovor behem prvniho ukaze obe cisla`() {
        var s = CallTracker.onState(null, CallPhase.ACTIVE, a, 0)
        s = CallTracker.onState(s, CallPhase.RINGING, b, min)
        s = CallTracker.onState(s, CallPhase.ACTIVE, null, 2 * min)
        assertEquals(listOf(b, a), s?.numbers)
    }

    @Test
    fun `zapomenuty hovor se neukazuje jako probihajici`() {
        val s = CallTracker.onState(null, CallPhase.ACTIVE, a, 0)
        assertNull(CallTracker.visible(s, CallTracker.STALE_MS))
        assertEquals(listOf(b), CallTracker.onState(s, CallPhase.RINGING, b, CallTracker.STALE_MS)?.numbers)
        assertEquals(false, CallTracker.settle(s, phoneIsIdle = true)?.ongoing)
        assertEquals(true, CallTracker.settle(s, phoneIsIdle = false)?.ongoing)
    }
}

class TakeoverTest {
    private val catalog = TestData.catalog
    private val now = TestData.at(TestData.MONDAY, 12)

    private fun ids(t: Takeover?) = t?.items?.map { it.serviceId }

    @Test
    fun `prednost ma posledni minula navsteva, ne budouci termin`() {
        val t = TakeoverBuilder.latest(
            listOf(
                VisitSource(now.minusDays(60), emptyList(), code = "S"),
                VisitSource(now.minusDays(30), listOf(VisitItem("melir_barevny", 8), VisitItem("myti")), length = HairLength.LONG, lowDemand = true),
                VisitSource(now.plusDays(10), listOf(VisitItem("strih")), length = HairLength.SHORT),
            ),
            now, catalog,
        )
        assertEquals(now.minusDays(30), t?.start)
        assertEquals(8, t?.items?.first { it.serviceId == "melir_barevny" }?.quantity)
        assertEquals(HairLength.LONG, t?.length)
        assertEquals(true, t?.lowDemand)
    }

    @Test
    fun `navsteva z kalendare se prevede ze zkratky a delka vlasu se vezme z jineho terminu`() {
        val t = TakeoverBuilder.latest(
            listOf(
                VisitSource(now.minusDays(30), emptyList(), code = "BS"),
                VisitSource(now.plusDays(10), listOf(VisitItem("strih")), length = HairLength.SHORT),
            ),
            now, catalog,
        )
        assertEquals(catalog.packageById("barveni_strih_komplet")?.serviceIds, ids(t))
        assertEquals(HairLength.SHORT, t?.length)
    }

    @Test
    fun `navsteva jen z poznamky se preskoci`() {
        val t = TakeoverBuilder.latest(
            listOf(
                VisitSource(now.minusDays(5), emptyList(), code = ""),
                VisitSource(now.minusDays(30), emptyList(), code = "S"),
            ),
            now, catalog,
        )
        assertEquals(now.minusDays(30), t?.start)
        assertNull(t?.length)
    }

    @Test
    fun `bez minule navstevy se nabidne nejblizsi objednany termin, bez navstev nic`() {
        val visits = listOf(20L, 10L).map { VisitSource(now.plusDays(it), listOf(VisitItem("strih"))) }
        assertEquals(now.plusDays(10), assertNotNull(TakeoverBuilder.latest(visits, now, catalog)).start)
        assertNull(TakeoverBuilder.latest(emptyList(), now, catalog))
    }

    @Test
    fun `drivejsi ID ukonu se prevedou a nezname vynechaji`() {
        val t = TakeoverBuilder.latest(
            listOf(VisitSource(now.minusDays(1), listOf(VisitItem("strih"), VisitItem("styling"), VisitItem("neexistuje")))),
            now, catalog,
        )
        assertEquals(setOf("strih", RMS), ids(t)?.toSet())
    }
}
