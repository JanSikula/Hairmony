package cz.hairmony.core

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Černobílý obrázek pro termotiskárnu. Šířka je násobek 8, protože tiskárna bere osm bodů v jednom bajtu. */
class MonoImage(val width: Int, val height: Int, private val isBlack: (x: Int, y: Int) -> Boolean) {
    init {
        require(width > 0 && width % 8 == 0 && height > 0) { "Neplatný rozměr obrázku $width × $height" }
    }

    val bytesPerRow: Int get() = width / 8

    /** Řádky [from] až [from]+[count]-1, jeden bit na bod, nejvyšší bit vlevo, 1 = černá. */
    fun rows(from: Int, count: Int): ByteArray {
        val out = ByteArray(bytesPerRow * count)
        for (y in 0 until count) for (x in 0 until width) {
            if (isBlack(x, from + y)) {
                val i = y * bytesPerRow + x / 8
                out[i] = (out[i].toInt() or (0x80 shr (x % 8))).toByte()
            }
        }
        return out
    }

    companion object {
        /** Z bodů ARGB na bílém podkladu. Co je tmavší než polovina, tiskne se černě. */
        fun fromArgb(width: Int, height: Int, pixels: IntArray): MonoImage {
            require(pixels.size == width * height) { "Počet bodů nesedí s rozměrem" }
            return MonoImage(width, height) { x, y ->
                val p = pixels[y * width + x]
                val luma = (299 * (p shr 16 and 0xFF) + 587 * (p shr 8 and 0xFF) + 114 * (p and 0xFF)) / 1000
                (p ushr 24) >= 128 && luma < 128
            }
        }
    }
}

/**
 * Příkazy ESC/POS pro 58mm tiskárnu. Všechno se posílá jako obrázek: vestavěné písmo levných tiskáren nemá spolehlivě
 * háčky a čárky a obrázek vypadá na každé stejně.
 */
object EscPos {
    /** Bodů na řádek: 48 mm při 203 DPI (8 bodů na milimetr). */
    const val WIDTH = 384

    /** Obrázek se dělí na pruhy, aby ho tiskárna nemusela mít v paměti celý. */
    const val BAND_ROWS = 64

    /** Prázdné řádky na konci, aby text vyjel nad odtrhávací hranu. */
    private const val FEED_LINES = 4

    val INIT = byteArrayOf(0x1B, 0x40)
    val FEED = byteArrayOf(0x1B, 0x64, FEED_LINES.toByte())

    /** Dotaz na papír (DLE EOT 4). */
    val PAPER_QUERY = byteArrayOf(0x10, 0x04, 0x04)

    /** Příkazy pro vytištění obrázku po pruzích (GS v 0). */
    fun image(image: MonoImage): List<ByteArray> = (0 until image.height step BAND_ROWS).map { y ->
        val rows = minOf(BAND_ROWS, image.height - y)
        val w = image.bytesPerRow
        byteArrayOf(
            0x1D, 0x76, 0x30, 0,
            (w and 0xFF).toByte(), (w shr 8).toByte(),
            (rows and 0xFF).toByte(), (rows shr 8).toByte(),
        ) + image.rows(y, rows)
    }

    /** Hlásí odpověď na [PAPER_QUERY], že došel papír? Odpověď, která do protokolu nepatří, se nebere v úvahu. */
    fun paperOut(answer: Int): Boolean = answer and 0x93 == 0x12 && answer and 0x60 != 0
}

/** Chyba tisku s textem, který se rovnou ukáže na obrazovce. */
class PrintException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Pošle obrázek do otevřeného spojení. Tiskárna neumí říct „počkej“, proto se posílá po malých částech a pomaleji,
 * než tiskne (90 mm/s je asi 34 kB/s, tady vychází nejvýš asi 13 kB/s). Jinak by se jí zaplnila paměť a část by chyběla.
 */
class EscPosSender(private val pause: (Long) -> Unit = Thread::sleep) {

    fun send(output: OutputStream, input: InputStream, image: MonoImage) {
        try {
            output.write(EscPos.INIT)
            checkPaper(output, input)
        } catch (e: PrintException) {
            throw e
        } catch (e: IOException) {
            throw PrintException("Tiskárna přerušila spojení, nic se nevytisklo. Zkuste to znovu.", e)
        }
        try {
            (EscPos.image(image) + EscPos.FEED).forEach { write(output, it) }
            // Zavřením spojení by se zahodilo, co ještě není v tiskárně.
            pause(CLOSE_MS)
        } catch (e: IOException) {
            throw PrintException("Tisk se přerušil, na papíru může být jen část. Zkontrolujte tiskárnu a zkuste to znovu.", e)
        }
    }

    private fun write(output: OutputStream, data: ByteArray) {
        for (from in data.indices step CHUNK) {
            output.write(data, from, minOf(CHUNK, data.size - from))
            output.flush()
            pause(CHUNK_MS)
        }
    }

    /** Když tiskárna na dotaz neodpoví (levné modely často ne), tiskne se dál. */
    private fun checkPaper(output: OutputStream, input: InputStream) {
        while (input.available() > 0) if (input.read() < 0) break
        output.write(EscPos.PAPER_QUERY)
        output.flush()
        repeat(ANSWER_TRIES) {
            pause(ANSWER_MS)
            if (input.available() > 0) {
                if (EscPos.paperOut(input.read())) throw PrintException("V tiskárně došel papír nebo je otevřené víko.")
                return
            }
        }
    }

    companion object {
        const val CHUNK = 256
        const val CHUNK_MS = 20L
        const val CLOSE_MS = 1500L
        const val ANSWER_MS = 50L
        const val ANSWER_TRIES = 8
    }
}
