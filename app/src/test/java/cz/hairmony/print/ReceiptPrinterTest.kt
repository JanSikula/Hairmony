package cz.hairmony.print

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import cz.hairmony.core.CzechAccount
import cz.hairmony.core.EetData
import cz.hairmony.core.EetEnvironment
import cz.hairmony.core.EetSale
import cz.hairmony.core.EscPos
import cz.hairmony.core.EscPosSender
import cz.hairmony.core.MonoImage
import cz.hairmony.core.PrintException
import cz.hairmony.core.QrPayment
import cz.hairmony.core.Receipt
import cz.hairmony.core.ReceiptHeader
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate

private class FakeBluetooth : PrinterBluetooth {
    override var permitted = true
    override var enabled = true
    var reachable = true
    var closed = 0
    val paper = ByteArrayOutputStream()

    override fun paired() = listOf(
        PrinterDevice("00:00:00:00:00:01", "Sluchátka", false),
        PrinterDevice("00:00:00:00:00:02", "Tiskárna", true),
    )

    override fun connect(address: String): PrinterLink {
        if (!reachable) throw IOException("nedostupná")
        return object : PrinterLink {
            override val input = ByteArrayInputStream(ByteArray(0))
            override val output = paper
            override fun close() {
                closed++
            }
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReceiptPrinterTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val bluetooth = FakeBluetooth()
    private fun printer() = ReceiptPrinter(context, bluetooth, EscPosSender {})
    private val header = ReceiptHeader("Zkušební Jana\nSalon Příklad", "Dlouhá 1\n110 00 Praha", "00000019")
    private val sale = EetSale(
        uid = "a",
        environment = EetEnvironment.TEST,
        data = EetData("CZ00000019", "11", "1", "T2027-00001", Instant.parse("2027-01-15T10:00:00Z"), 123450),
        label = "Střih komplet, barvení celé délky, foukaná a žehlení",
        appointmentUid = null,
        stornoOf = null,
        pok = "12345678-1234-4123-8123-123456789abc-ff",
    )

    private fun error(p: ReceiptPrinter): String = runBlocking {
        try {
            p.print(ReceiptImage::testPage)
            fail("Měl skončit chybou")
            ""
        } catch (e: PrintException) {
            e.message!!
        }
    }

    @Test
    fun `uctenka se posle cela a spojeni se zavre`() {
        val p = printer()
        assertEquals(listOf("Tiskárna", "Sluchátka"), p.paired().map { it.name })
        p.choose(p.paired().first())
        val image = ReceiptImage.receipt(Receipt.content(sale, header, null))
        runBlocking { p.print { image } }
        val expected = EscPos.INIT + EscPos.PAPER_QUERY + EscPos.image(image).reduce(ByteArray::plus) + EscPos.FEED
        assertTrue(expected.contentEquals(bluetooth.paper.toByteArray()))
        assertEquals(1, bluetooth.closed)
    }

    @Test
    fun `vyber tiskarny si telefon pamatuje a jde zrusit`() {
        val p = printer()
        assertNull(p.chosen.value)
        p.choose(p.paired().first())
        assertEquals("Tiskárna", printer().chosen.value?.name)
        p.choose(null)
        assertNull(printer().chosen.value)
    }

    @Test
    fun `kazda prekazka ma vlastni vysvetleni a nic se neposle`() {
        val p = printer()
        assertTrue("není vybraná" in error(p))
        p.choose(p.paired().first())
        bluetooth.reachable = false
        assertTrue("neodpovídá" in error(p))
        bluetooth.enabled = false
        assertTrue("vypnuté Bluetooth" in error(p))
        bluetooth.permitted = false
        assertTrue("Zařízení v okolí" in error(p))
        assertTrue(p.paired().isEmpty())
        assertEquals(0, bluetooth.paper.size())
    }

    @Test
    fun `obrazek vyuzije sirku papiru, dlouhy popis se zalomi a nic neutece z okraje`() {
        val short = ReceiptImage.receipt(Receipt.content(sale.copy(label = "Střih"), header, null))
        val long = ReceiptImage.receipt(Receipt.content(sale, header, null))
        assertEquals(EscPos.WIDTH, long.width)
        assertTrue(long.height > short.height)
        assertTrue(blackColumns(long).let { 0 in it && EscPos.WIDTH - 1 in it })
        save("uctenka", long)
        save("zkouska", ReceiptImage.testPage())
    }

    @Test
    fun `vytisteny QR kod platby jde precist`() {
        val date = LocalDate.of(2027, 1, 15)
        val account = CzechAccount.parse("19-2000145399/0800")!!
        val image = ReceiptImage.payment(QrPayment.code(account, 123450, date), 123450, account.label, date)
        val bitmap = ReceiptImage.toBitmap(image)
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
        val text = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
        assertEquals(QrPayment.text(account, 123450, "Kadeřnické služby 15.1.2027"), text)
        save("qr-platba", image)
    }

    @Test
    fun `kazdy listek konci dvema prazdnymi radky`() {
        val date = LocalDate.of(2027, 1, 15)
        val account = CzechAccount.parse("19-2000145399/0800")!!
        listOf(
            ReceiptImage.receipt(Receipt.content(sale, header, null)),
            ReceiptImage.receipt(Receipt.content(sale.copy(pok = null), header, null)),
            ReceiptImage.payment(QrPayment.code(account, 100, date), 100, account.label, date),
            ReceiptImage.testPage(),
        ).forEach { image ->
            val empty = (image.height - 1 downTo 0).takeWhile { y -> image.rows(y, 1).all { it == 0.toByte() } }.size
            assertTrue("prázdných bodů $empty", empty >= ReceiptImage.TEAR_SPACE)
        }
    }

    private fun blackColumns(image: MonoImage): Set<Int> {
        val rows = image.rows(0, image.height)
        return rows.indices.flatMap { i ->
            (0..7).filter { rows[i].toInt() and (0x80 shr it) != 0 }.map { i % image.bytesPerRow * 8 + it }
        }.toSet()
    }

    /** S proměnnou NAHLEDY=složka uloží obrázky na prohlédnutí. */
    private fun save(name: String, image: MonoImage) {
        val dir = System.getenv("NAHLEDY") ?: return
        File(dir, "$name.png").outputStream().use { ReceiptImage.toBitmap(image).compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
