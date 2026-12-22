package cz.hairmony.core

import cz.hairmony.core.TestData.MONDAY
import cz.hairmony.core.TestData.at
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecentCallsTest {
    private val now = at(MONDAY, 12)
    private fun call(number: String, hour: Int) = RecentCall(number, at(MONDAY, hour), CallDirection.INCOMING)
    private val log = listOf(
        call("777 000 111", 11), call("", 10), call("158", 10), call("+420777000222", 9), call("00420777000111", 8),
    )

    @Test
    fun `kazde cislo jednou, bez skrytych a kratkych`() {
        val r = RecentCalls.list(null, now, log.asSequence())
        assertEquals(listOf("+420777000111", "+420777000222"), r.map { it.number })
        assertEquals(at(MONDAY, 11), r.first().at)
    }

    @Test
    fun `probihajici hovor je prvni`() {
        val r = RecentCalls.list(CallSession(listOf("+420777000222"), true, 0), now, log.asSequence())
        assertEquals(listOf("+420777000222", "+420777000111"), r.map { it.number })
        assertTrue(r.first().ongoing)
    }

    @Test
    fun `skonceny hovor se bere ze seznamu, a kdyz v nem jeste neni, doplni se`() {
        val listed = RecentCalls.list(CallSession(listOf("+420777000222"), false, 0), now, log.asSequence())
        assertEquals("+420777000111", listed.first().number)
        val missing = RecentCalls.list(CallSession(listOf("+420777000333"), false, 0), now, log.asSequence())
        assertEquals("+420777000333", missing.first().number)
        assertFalse(missing.first().ongoing)
    }

    @Test
    fun `nejvys zadany pocet`() {
        assertEquals(1, RecentCalls.list(null, now, log.asSequence(), max = 1).size)
    }
}
