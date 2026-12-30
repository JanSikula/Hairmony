package cz.hairmony.print

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import cz.hairmony.core.EscPos
import cz.hairmony.core.Money
import cz.hairmony.core.MonoImage
import cz.hairmony.core.QrCode
import cz.hairmony.core.ReceiptContent
import java.time.LocalDate
import kotlin.math.ceil

/** Nakreslí účtenku jako obrázek pro 58mm tiskárnu. Velikosti odpovídají účtence v HTML ([cz.hairmony.core.Receipt.html]). */
object ReceiptImage {
    fun receipt(c: ReceiptContent): MonoImage = page {
        c.warning?.let {
            boxed(it)
            gap(MM)
        }
        if (c.name.isNotEmpty()) text(c.name, NAME, bold = true)
        if (c.address.isNotEmpty()) {
            gap(MM)
            text(c.address)
        }
        if (c.ico.isNotEmpty()) {
            gap(MM)
            text("IČO: ${c.ico}")
        }
        line()
        row(c.item, c.amount)
        line()
        row(c.totalLabel, c.amount, TOTAL, bold = true)
        line()
        c.rows.forEach { (label, value) -> row(label, value) }
        c.pok?.let {
            gap(MM)
            text("POK\n$it", SMALL)
        }
    }

    /** Lístek s QR kódem k zaplacení. Účtenka to není, ta se tiskne až po zapsání tržby. */
    fun payment(code: QrCode, amount: Long, account: String, date: LocalDate): MonoImage = page {
        text("K zaplacení ${Money.format(amount)}", TOTAL, bold = true, align = Layout.Alignment.ALIGN_CENTER)
        qr(code)
        text("Na účet $account", align = Layout.Alignment.ALIGN_CENTER)
        gap(MM)
        text("${date.dayOfMonth}. ${date.monthValue}. ${date.year} · není to účtenka", SMALL, align = Layout.Alignment.ALIGN_CENTER)
    }

    /** Zkušební lístek z Nastavení: čeština, celá šířka papíru, drobné písmo a QR kód (jen text, žádná platba). */
    fun testPage(): MonoImage = page {
        boxed("Zkouška tisku")
        gap(MM)
        text("Hairmony", NAME, bold = true)
        text("Příliš žluťoučký kůň úpěl ďábelské ódy")
        line()
        row("Střih komplet", "660 Kč")
        line()
        row("Celkem", "660 Kč", TOTAL, bold = true)
        line()
        text("Rámeček nahoře musí být vidět celý, vlevo i vpravo. QR kód zkuste načíst fotoaparátem.", SMALL)
        qr(QrCode.of("Hairmony: QR kod se vytiskl v poradku."))
    }

    fun toBitmap(image: MonoImage): Bitmap {
        val rows = image.rows(0, image.height)
        val pixels = IntArray(image.width * image.height) { i ->
            if (rows[i / 8].toInt() and (0x80 shr (i % 8)) != 0) Color.BLACK else Color.WHITE
        }
        return Bitmap.createBitmap(pixels, image.width, image.height, Bitmap.Config.ARGB_8888)
    }

    internal fun page(build: PaperPage.() -> Unit): MonoImage = PaperPage().apply(build).draw()

    /** Bodů na milimetr papíru. */
    internal const val MM = 8

    /**
     * Dva prázdné řádky na konci každého lístku, aby šel odtrhnout pod posledním řádkem. Jsou součástí obrázku, takže papír
     * posunou na každé tiskárně, i kdyby příkaz k posunu ([EscPos.FEED]) brala jinak.
     */
    internal const val TEAR_SPACE = 2 * 30

    // Velikosti písma v bodech tiskárny: 9, 11, 12 a 8 typografických bodů při 203 DPI.
    internal const val BODY = 25f
    internal const val NAME = 31f
    internal const val TOTAL = 34f
    internal const val SMALL = 22.5f
}

/** Skládá řádky pod sebe a nakonec je nakreslí na papír široký [EscPos.WIDTH] bodů. */
internal class PaperPage {
    private class Block(val height: Int, val draw: (Canvas) -> Unit)

    private val width = EscPos.WIDTH
    private val blocks = mutableListOf<Block>()

    fun gap(height: Int) {
        blocks += Block(height) {}
    }

    fun line() {
        gap(ReceiptImage.MM * 3 / 2)
        blocks += Block(2) { it.drawRect(0f, 0f, width.toFloat(), 2f, BLACK) }
        gap(ReceiptImage.MM * 3 / 2)
    }

    fun text(text: String, size: Float = ReceiptImage.BODY, bold: Boolean = false, align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL) {
        val layout = layout(text, paint(size, bold), width, align)
        blocks += Block(layout.height) { layout.draw(it) }
    }

    /** Popisek vlevo, hodnota vpravo. Hodnota zůstává vcelku, dokud nezabere víc než dvě třetiny šířky. */
    fun row(left: String, right: String, size: Float = ReceiptImage.BODY, bold: Boolean = false) {
        val paint = paint(size, bold)
        val gap = 2 * ReceiptImage.MM
        val rightWidth = minOf(textWidth(right, paint), maxOf(width * 2 / 3, width - gap - textWidth(left, paint)))
        val l = layout(left, paint, width - gap - rightWidth, Layout.Alignment.ALIGN_NORMAL)
        val r = layout(right, paint, rightWidth, Layout.Alignment.ALIGN_OPPOSITE)
        blocks += Block(maxOf(l.height, r.height) + ReceiptImage.MM) {
            it.translate(0f, ReceiptImage.MM / 2f)
            l.draw(it)
            it.translate((width - rightWidth).toFloat(), 0f)
            r.draw(it)
        }
    }

    fun boxed(text: String) {
        val inset = ReceiptImage.MM + BORDER
        val layout = layout(text, paint(ReceiptImage.BODY, bold = true), width - 2 * inset, Layout.Alignment.ALIGN_CENTER)
        val height = layout.height + 2 * inset
        blocks += Block(height) {
            val border = Paint(BLACK).apply {
                style = Paint.Style.STROKE
                strokeWidth = BORDER.toFloat()
            }
            val half = BORDER / 2f
            it.drawRect(half, half, width - half, height - half, border)
            it.translate(inset.toFloat(), inset.toFloat())
            layout.draw(it)
        }
    }

    /** QR kód uprostřed i s povinným okrajem. Políčko má vždy celý počet bodů, jinak by byl rozmazaný. */
    fun qr(code: QrCode) {
        val cells = code.size + 2 * QrCode.QUIET_ZONE
        val cell = minOf(width / cells, MAX_CELL)
        require(cell >= MIN_CELL) { "QR kód se na papír nevejde" }
        val left = (width - code.size * cell) / 2
        val top = QrCode.QUIET_ZONE * cell
        blocks += Block(cells * cell) {
            for (y in 0 until code.size) for (x in 0 until code.size) {
                if (code.isDark(x, y)) {
                    val l = (left + x * cell).toFloat()
                    val t = (top + y * cell).toFloat()
                    it.drawRect(l, t, l + cell, t + cell, BLACK)
                }
            }
        }
    }

    fun draw(): MonoImage {
        gap(ReceiptImage.MM + ReceiptImage.TEAR_SPACE)
        val height = blocks.sumOf { it.height }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        var y = 0
        blocks.forEach {
            val saved = canvas.save()
            canvas.translate(0f, y.toFloat())
            it.draw(canvas)
            canvas.restoreToCount(saved)
            y += it.height
        }
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        bitmap.recycle()
        return MonoImage.fromArgb(width, height, pixels)
    }

    private fun paint(size: Float, bold: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textSize = size
        typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun textWidth(text: String, paint: TextPaint) = ceil(text.lines().maxOf { Layout.getDesiredWidth(it, paint) }).toInt()

    private fun layout(text: String, paint: TextPaint, width: Int, align: Layout.Alignment): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setAlignment(align).setIncludePad(false).build()

    private companion object {
        const val BORDER = 4

        /** Políčko 1 mm je pro telefon pohodlné, pod 3 body (0,4 mm) se slévá. */
        const val MAX_CELL = 8
        const val MIN_CELL = 3
        val BLACK = Paint().apply { color = Color.BLACK }
    }
}
