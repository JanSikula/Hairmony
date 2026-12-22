package cz.hairmony.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyncTest {
    private fun body(v: String) = JsonObject(mapOf("v" to JsonPrimitive(v)))
    private fun key(id: String) = SyncKey("termin", id)

    /** Zjednodušený telefon: data, značky z minulé synchronizace a společné úložiště souborů. */
    private inner class Phone(val id: String, val cloud: MutableMap<String, String>) {
        val data = HashMap<SyncKey, JsonObject>()
        var marks = emptyMap<SyncKey, SyncMark>()

        fun sync(now: Long, baseline: Boolean = false) {
            val others = cloud.filterKeys { it != id }.values.map { SyncFile.decode(it).records }
            val mine = SyncEngine.detect(data, marks, now, id, baseline)
            val incoming = SyncEngine.incoming(mine, others)
            incoming.forEach { (k, r) -> r.body?.let { data[k] = it } ?: data.remove(k) }
            val state = mine + incoming
            marks = state.mapValues { SyncMark(it.value.version, it.value.body?.let(SyncEngine::hash)) }
            cloud[id] = SyncFile.encode(SyncSnapshot(id, "Telefon $id", now, state))
        }
    }

    private val cloud = HashMap<String, String>()
    private val a = Phone("A", cloud)
    private val b = Phone("B", cloud)

    @Test
    fun `novy zaznam, zmena i smazani dojdou do druheho telefonu`() {
        a.data[key("1")] = body("střih")
        a.sync(100)
        b.sync(110)
        assertEquals(body("střih"), b.data[key("1")])

        b.data[key("1")] = body("barva")
        b.sync(120)
        a.sync(130)
        assertEquals(body("barva"), a.data[key("1")])

        a.data.remove(key("1"))
        a.sync(140)
        b.sync(150)
        assertNull(b.data[key("1")])
        a.sync(160)
        assertNull(a.data[key("1")], "smazaný termín se nesmí vrátit")
    }

    @Test
    fun `zmeny ruznych zaznamu bez spojeni se spoji obe`() {
        a.data[key("1")] = body("a")
        b.data[key("2")] = body("b")
        a.sync(100); b.sync(101); a.sync(102)
        assertEquals(setOf(key("1"), key("2")), a.data.keys)
        assertEquals(a.data, b.data)
    }

    @Test
    fun `u stejneho zaznamu plati posledni zmena`() {
        a.data[key("1")] = body("x")
        a.sync(100); b.sync(101)
        a.data[key("1")] = body("z A")
        b.data[key("1")] = body("z B")
        a.sync(200); b.sync(300); a.sync(301)
        assertEquals(body("z B"), a.data[key("1")])
        assertEquals(a.data, b.data)
    }

    @Test
    fun `telefon s hodinami pozadu svou zmenu neztrati`() {
        a.data[key("1")] = body("x")
        a.sync(1_000_000); b.sync(10)
        b.data[key("1")] = body("novější")
        b.sync(20); a.sync(1_000_001)
        assertEquals(body("novější"), a.data[key("1")])
    }

    @Test
    fun `pri prvnim pripojeni maji prednost data z uloziste a nic se neztrati`() {
        a.data[key("1")] = body("správně")
        a.sync(100)
        b.data[key("1")] = body("staré")
        b.data[key("2")] = body("jen v B")
        b.sync(999, baseline = true)
        assertEquals(body("správně"), b.data[key("1")])
        a.sync(1000)
        assertEquals(body("jen v B"), a.data[key("2")])
        assertEquals(body("správně"), a.data[key("1")])
    }

    @Test
    fun `beze zmeny zustavaji verze stejne`() {
        a.data[key("1")] = body("x")
        a.sync(100)
        val before = a.marks
        a.sync(200)
        assertEquals(before, a.marks)
    }

    @Test
    fun `nahodne upravy na trech telefonech skonci stejne`() {
        repeat(200) { seed ->
            val r = Random(seed)
            val store = HashMap<String, String>()
            val phones = listOf("A", "B", "C").map { Phone(it, store) }
            var now = 100L
            repeat(60) {
                val p = phones.random(r)
                val k = key(r.nextInt(6).toString())
                when (r.nextInt(4)) {
                    0, 1 -> p.data[k] = body(r.nextInt(100).toString())
                    2 -> p.data.remove(k)
                    else -> p.sync(now + r.nextInt(-50, 50))
                }
                now += r.nextInt(5)
            }
            repeat(2) { phones.forEach { it.sync(++now) } }
            assertTrue(phones.all { it.data == phones[0].data }, "seed $seed")
        }
    }

    @Test
    fun `poradi poli nemeni otisk`() {
        val x = JsonObject(linkedMapOf("a" to JsonPrimitive(1), "b" to JsonPrimitive(2)))
        val y = JsonObject(linkedMapOf("b" to JsonPrimitive(2), "a" to JsonPrimitive(1)))
        assertEquals(SyncEngine.hash(x), SyncEngine.hash(y))
    }

    @Test
    fun `soubor z novejsi verze aplikace se necte`() {
        val text = SyncFile.encode(SyncSnapshot("A", "A54", 1, emptyMap()))
        assertTrue(SyncFile.matches(text))
        assertFailsWith<NewerSyncFormatException> { SyncFile.decode(text.replace("\"verze\":1", "\"verze\":2")) }
        assertFailsWith<IllegalArgumentException> { SyncFile.decode("{\"format\":\"jiny\"}") }
    }
}
