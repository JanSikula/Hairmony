package cz.hairmony.core

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.math.BigDecimal
import java.math.BigInteger
import java.text.Normalizer
import java.time.LocalDate

/** Český bankovní účet, na který mají chodit QR platby. */
data class CzechAccount(val prefix: String, val number: String, val bank: String) {
    /** Tvar „19-2000145399/0800“. */
    val label: String get() = (if (prefix.isEmpty()) "" else "$prefix-") + "$number/$bank"

    val iban: String
        get() {
            val bban = bank + prefix.padStart(6, '0') + number.padStart(10, '0')
            // Kontrolní číslice: 98 − (BBAN + „CZ00“ převedené na číslo) mod 97, C = 12, Z = 35.
            val check = 98 - (bban + "123500").toBigInteger().mod(BigInteger.valueOf(97)).toInt()
            return "CZ" + check.toString().padStart(2, '0') + bban
        }

    companion object {
        private val DOMESTIC = Regex("(?:(\\d{1,6})-)?(\\d{2,10})/(\\d{4})")
        private val IBAN = Regex("CZ\\d{2}(\\d{4})(\\d{6})(\\d{10})")
        private val PREFIX_WEIGHTS = intArrayOf(10, 5, 8, 4, 2, 1)
        private val NUMBER_WEIGHTS = intArrayOf(6, 3, 7, 9, 10, 5, 8, 4, 2, 1)

        /** Číslo účtu zapsané česky nebo jako IBAN. Null, když je neúplné nebo nesedí kontrolní číslice (překlep). */
        fun parse(text: String): CzechAccount? {
            val t = text.filterNot { it.isWhitespace() }.uppercase().replace('–', '-')
            val account = DOMESTIC.matchEntire(t)?.destructured?.let { (prefix, number, bank) -> of(prefix, number, bank) }
                ?: IBAN.matchEntire(t)?.destructured?.let { (bank, prefix, number) -> of(prefix, number, bank) }?.takeIf { it.iban == t }
                ?: return null
            // Aspoň dvě nenulové číslice (vyhláška č. 169/2011 Sb.).
            if (account.number.count { it != '0' } < 2) return null
            return account.takeIf { valid(it.prefix, PREFIX_WEIGHTS) && valid(it.number, NUMBER_WEIGHTS) }
        }

        private fun of(prefix: String, number: String, bank: String) =
            CzechAccount(prefix.trimStart('0'), number.trimStart('0'), bank)

        private fun valid(digits: String, weights: IntArray): Boolean =
            digits.padStart(weights.size, '0').mapIndexed { i, c -> (c - '0') * weights[i] }.sum() % 11 == 0
    }
}

/** QR Platba podle standardu České bankovní asociace, verze 1.2 (formát SPD 1.0). */
object QrPayment {
    private const val MAX_MESSAGE = 60

    /** Nejvyšší částka, kterou formát unese (10 znaků). */
    private const val MAX_AMOUNT = 999_999_999L

    /**
     * Text do QR kódu. [amount] je v haléřích. `PT:IP` žádá banku plátce o okamžitou platbu; když ji banka neumí,
     * pošle běžnou.
     */
    fun text(account: CzechAccount, amount: Long, message: String): String {
        require(amount in 1..MAX_AMOUNT) { "Částka je mimo rozsah" }
        val fields = listOfNotNull(
            "ACC:${account.iban}",
            "AM:${BigDecimal.valueOf(amount, 2).toPlainString()}",
            "CC:CZK",
            "PT:IP",
            plain(message).ifEmpty { null }?.let { "MSG:$it" },
        )
        return "SPD*1.0*" + fields.joinToString("*")
    }

    /** Hotový QR kód k zaplacení služeb ze dne [date], stejný na displej i na papír. */
    fun code(account: CzechAccount, amount: Long, date: LocalDate): QrCode =
        QrCode.of(text(account, amount, "Kadeřnické služby ${date.dayOfMonth}.${date.monthValue}.${date.year}"))

    fun fits(amount: Long): Boolean = amount in 1..MAX_AMOUNT

    /** Bez diakritiky a jen znaky, které kód udrží malý. Hvězdička odděluje pole a procento uvozuje kód znaku, ty nesmí zůstat. */
    private fun plain(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").uppercase()
            .replace(Regex("[^0-9A-Z $+\\-./:]+"), " ").replace(Regex(" +"), " ").trim().take(MAX_MESSAGE).trim()
}

/** QR kód jako čtverec políček, bez okraje. */
class QrCode private constructor(val size: Int, private val dark: BooleanArray) {
    fun isDark(x: Int, y: Int): Boolean = dark[y * size + x]

    companion object {
        /** Prázdný okraj, který kód potřebuje, aby šel přečíst (v políčkách). */
        const val QUIET_ZONE = 4

        fun of(text: String): QrCode {
            val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 0)
            val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
            return QrCode(m.width, BooleanArray(m.width * m.height) { m[it % m.width, it / m.width] })
        }
    }
}
