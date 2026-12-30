package cz.hairmony.core

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QrPaymentTest {
    // Účty z veřejných příkladů (standard QR platby, ukázkový IBAN), nikomu z nás nepatří.
    private val account = assertNotNull(CzechAccount.parse("1265098001/5500"))

    @Test
    fun `IBAN sedí s příkladem ze standardu`() {
        assertEquals("CZ5855000000001265098001", account.iban)
        assertEquals("CZ6508000000192000145399", CzechAccount.parse("19-2000145399/0800")?.iban)
    }

    @Test
    fun `účet jde zadat různě`() {
        listOf("19-2000145399/0800", " 000019-2000145399 / 0800 ", "CZ65 0800 0000 1920 0014 5399", "cz6508000000192000145399").forEach {
            assertEquals("19-2000145399/0800", CzechAccount.parse(it)?.label, it)
        }
        assertEquals("1265098001/5500", account.label)
    }

    @Test
    fun `překlep v účtu se pozná`() {
        listOf(
            "", "1265098001", "1265098001/550", "1265098002/5500", "1256098001/5500", "18-2000145399/0800",
            "0000000000/0800", "CZ6608000000192000145399", "SK6508000000192000145399", "abc/0800",
        ).forEach { assertNull(CzechAccount.parse(it), it) }
    }

    @Test
    fun `text platby má částku, okamžitou platbu a zprávu bez diakritiky`() {
        assertEquals(
            "SPD*1.0*ACC:CZ5855000000001265098001*AM:660.00*CC:CZK*PT:IP*MSG:KADERNICKE SLUZBY 25.12.2026",
            QrPayment.text(account, 66_000, "Kadeřnické služby 25.12.2026"),
        )
        assertTrue("*AM:81.60*" in QrPayment.text(account, 8_160, "x"))
        assertTrue("*AM:0.05*" in QrPayment.text(account, 5, "x"))
    }

    @Test
    fun `zpráva nemůže přidat vlastní pole`() {
        val text = QrPayment.text(account, 100, "  a*AM:1.00*%2AACC:x\n" + "b".repeat(100))
        assertEquals(5, text.removePrefix("SPD*1.0*").split("*").size)
        assertFalse("%" in text)
        assertTrue(text.substringAfter("MSG:").length <= 60)
        assertFalse("MSG" in QrPayment.text(account, 100, " * "))
    }

    @Test
    fun `nesmyslná částka neprojde`() {
        listOf(0L, -100L, 1_000_000_000L).forEach {
            assertFalse(QrPayment.fits(it))
            assertFailsWith<IllegalArgumentException> { QrPayment.text(account, it, "") }
        }
        assertEquals(10, QrPayment.text(account, 999_999_999, "").substringAfter("AM:").substringBefore("*").length)
    }

    @Test
    fun `kód jde přečíst zpátky`() {
        val text = QrPayment.text(account, 125_050, "Kadeřnické služby")
        val code = QrCode.of(text)
        val scale = 4
        val side = (code.size + 2 * QrCode.QUIET_ZONE) * scale
        val pixels = IntArray(side * side) {
            val x = it % side / scale - QrCode.QUIET_ZONE
            val y = it / side / scale - QrCode.QUIET_ZONE
            if (x in 0 until code.size && y in 0 until code.size && code.isDark(x, y)) 0x000000 else 0xFFFFFF
        }
        val image = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels)))
        assertEquals(text, QRCodeReader().decode(image).text)
    }
}
