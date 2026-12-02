package cz.hairmony.core

import cz.hairmony.core.TestData.MONDAY
import cz.hairmony.core.TestData.at
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SmsTest {
    @Test
    fun `mobilni cisla`() {
        assertEquals(PhoneNumber("+420603123456", PhoneType.MOBILE), Phones.classify("603 123 456"))
        assertEquals(PhoneType.MOBILE, Phones.classify("+420 777-123-456").type)
        assertEquals("+420777123456", Phones.classify("00420777123456").normalized)
        assertEquals(PhoneType.MOBILE, Phones.classify("+421 905 123 456").type)
    }

    @Test
    fun `pevne linky a neplatna cisla`() {
        assertEquals(PhoneType.LANDLINE, Phones.classify("+420 224 123 456").type)
        assertEquals(PhoneType.LANDLINE, Phones.classify("553 123 456").type)
        assertEquals(PhoneType.LANDLINE, Phones.classify("800 123 456").type)
        assertEquals(PhoneType.INVALID, Phones.classify("12345").type)
        assertEquals(PhoneType.INVALID, Phones.classify(null).type)
        assertEquals(PhoneType.INVALID, Phones.classify("  ").type)
    }

    @Test
    fun `sablona pripominky`() {
        val text = SmsTemplates.render(SmsTemplates.DEFAULT_REMINDER, at(MONDAY.plusDays(3), 9, 15), salonPhone = "777 000 111")
        assertEquals(
            "Dobrý den, připomínáme Váš zítřejší termín v kadeřnictví ve čtvrtek 10. 12. v 9:15. " +
                "Pokud nemůžete přijít, zavolejte prosím na 777 000 111. Děkujeme.",
            text,
        )
    }

    @Test
    fun `bez diakritiky`() {
        assertEquals("Dobry den, ctvrtek, zitrejsi", SmsTemplates.removeDiacritics("Dobrý den, čtvrtek, zítřejší"))
    }

    @Test
    fun `pripominka den predem v 16 00`() {
        val appt = at(MONDAY.plusDays(1), 13)
        assertEquals(at(MONDAY, 16), Reminders.sendTime(appt))
        assertFalse(Reminders.isDue(appt, at(MONDAY, 15, 59), alreadySent = false))
        assertTrue(Reminders.isDue(appt, at(MONDAY, 16), alreadySent = false))
        assertTrue(Reminders.isDue(appt, at(MONDAY, 20), alreadySent = false), "objednáno po 16:00 → poslat hned")
        assertFalse(Reminders.isDue(appt, at(MONDAY, 16), alreadySent = true))
        assertFalse(Reminders.isDue(appt, at(MONDAY.plusDays(1), 8), alreadySent = false), "v den termínu už ne")
    }

    @Test
    fun `pondelni termin se pripomina v nedeli`() {
        assertEquals(at(MONDAY.minusDays(1), 16), Reminders.sendTime(at(MONDAY, 7)))
    }

    @Test
    fun `dalsi kontrola pripominek`() {
        assertEquals(at(MONDAY, 16), Reminders.nextRun(at(MONDAY, 10)))
        assertEquals(at(MONDAY.plusDays(1), 16), Reminders.nextRun(at(MONDAY, 16)))
    }
}
