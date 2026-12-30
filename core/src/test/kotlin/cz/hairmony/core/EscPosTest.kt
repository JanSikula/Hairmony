package cz.hairmony.core

import kotlin.test.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EscPosTest {
    private val silent: InputStream = ByteArrayInputStream(ByteArray(0))

    /** Odpoví až po dotazu, jako skutečná tiskárna. */
    private class Answering(private val answer: Int) : InputStream() {
        private var asked = 0
        override fun available() = if (asked++ == 0) 0 else 1
        override fun read() = answer
    }

    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    @Test
    fun `osm bodu je jeden bajt a levy bod je nejvyssi bit`() {
        val image = MonoImage(16, 2) { x, y -> if (y == 0) x == 0 || x == 15 else x in 0..7 }
        assertContentEquals(bytes(0x80, 0x01, 0xFF, 0x00), image.rows(0, 2))
        assertFailsWith<IllegalArgumentException> { MonoImage(10, 1) { _, _ -> true } }
    }

    @Test
    fun `barvy se prevedou na cernou a bilou, pruhledne je bile`() {
        val pixels = intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0x00000000, 0xFF505050.toInt(), 0xFFC0C0C0.toInt(), 0xFFFFFFFF.toInt(), -1, -1)
        assertContentEquals(bytes(0b10010000), MonoImage.fromArgb(8, 1, pixels).rows(0, 1))
    }

    @Test
    fun `obrazek se rozdeli na pruhy se spravnou hlavickou`() {
        val parts = EscPos.image(MonoImage(EscPos.WIDTH, 150) { _, _ -> true })
        assertEquals(listOf(64, 64, 22), parts.map { it[6].toInt() })
        parts.forEach {
            assertContentEquals(bytes(0x1D, 0x76, 0x30, 0, 48, 0), it.copyOf(6))
            assertEquals(8 + 48 * it[6], it.size)
        }
    }

    @Test
    fun `posila se po malych castech s pauzou a nic nechybi`() {
        val image = MonoImage(EscPos.WIDTH, 100) { x, y -> (x + y) % 3 == 0 }
        val writes = mutableListOf<Int>()
        val out = object : ByteArrayOutputStream() {
            override fun write(b: ByteArray, off: Int, len: Int) {
                writes += len
                super.write(b, off, len)
            }
        }
        var waited = 0L
        EscPosSender { waited += it }.send(out, silent, image)
        val expected = EscPos.INIT + EscPos.PAPER_QUERY + EscPos.image(image).reduce(ByteArray::plus) + EscPos.FEED
        assertContentEquals(expected, out.toByteArray())
        assertTrue(writes.all { it <= EscPosSender.CHUNK })
        // Pomaleji, než tiskárna tiskne: 34 bajtů za milisekundu.
        assertTrue(expected.size / waited < 34)
    }

    @Test
    fun `dosly papir tisk zastavi, nesmyslna odpoved ne`() {
        assertTrue(EscPos.paperOut(0x72))
        assertFalse(EscPos.paperOut(0x12))
        assertFalse(EscPos.paperOut(0xFF))
        assertFalse(EscPos.paperOut(-1))
        val image = MonoImage(8, 1) { _, _ -> true }
        val out = ByteArrayOutputStream()
        assertFailsWith<PrintException> { EscPosSender {}.send(out, Answering(0x72), image) }
        assertEquals(EscPos.INIT.size + EscPos.PAPER_QUERY.size, out.size())
        EscPosSender {}.send(ByteArrayOutputStream(), Answering(0x12), image)
    }

    @Test
    fun `preruseni pri tisku rekne, ze na papiru muze byt cast`() {
        val broken = object : OutputStream() {
            var left = 300
            override fun write(b: Int) {
                if (left-- <= 0) throw IOException("spojení spadlo")
            }
        }
        val e = assertFailsWith<PrintException> { EscPosSender {}.send(broken, silent, MonoImage(EscPos.WIDTH, 64) { _, _ -> true }) }
        assertTrue("jen část" in e.message!!)
    }
}
