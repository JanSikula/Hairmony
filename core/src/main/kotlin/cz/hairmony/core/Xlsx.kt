package cz.hairmony.core

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Buňka tabulky. */
sealed interface Cell {
    data class Text(val value: String, val bold: Boolean = false) : Cell
    data class Whole(val value: Int, val bold: Boolean = false) : Cell

    /** Číslo na jedno desetinné místo, například hodiny. */
    data class Decimal(val value: Double, val bold: Boolean = false) : Cell
}

/** List sešitu. První řádek je záhlaví a zůstává při posouvání vidět. [widths] = šířky sloupců ve znacích. */
data class Sheet(val name: String, val widths: List<Int>, val rows: List<List<Cell>>)

/** Nejmenší možný sešit Excelu (.xlsx), otevře ho i Google Tabulky a LibreOffice. */
object Xlsx {
    fun write(sheets: List<Sheet>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun file(name: String, xml: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write((HEADER + xml).toByteArray())
                zip.closeEntry()
            }
            val ids = sheets.indices.map { it + 1 }
            file(
                "[Content_Types].xml",
                """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""" +
                    """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
                    """<Default Extension="xml" ContentType="application/xml"/>""" +
                    """<Override PartName="/xl/workbook.xml" ContentType="$TYPE.sheet.main+xml"/>""" +
                    """<Override PartName="/xl/styles.xml" ContentType="$TYPE.styles+xml"/>""" +
                    ids.joinToString("") { """<Override PartName="/xl/worksheets/sheet$it.xml" ContentType="$TYPE.worksheet+xml"/>""" } +
                    "</Types>",
            )
            file(
                "_rels/.rels",
                """<Relationships xmlns="$PACKAGE_RELS"><Relationship Id="rId1" Type="$RELS/officeDocument" Target="xl/workbook.xml"/></Relationships>""",
            )
            file(
                "xl/workbook.xml",
                """<workbook xmlns="$MAIN" xmlns:r="$RELS"><sheets>""" +
                    sheets.mapIndexed { i, s -> """<sheet name="${escape(s.name)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""" }.joinToString("") +
                    "</sheets></workbook>",
            )
            file(
                "xl/_rels/workbook.xml.rels",
                """<Relationships xmlns="$PACKAGE_RELS">""" +
                    ids.joinToString("") { """<Relationship Id="rId$it" Type="$RELS/worksheet" Target="worksheets/sheet$it.xml"/>""" } +
                    """<Relationship Id="rId${sheets.size + 1}" Type="$RELS/styles" Target="styles.xml"/></Relationships>""",
            )
            file("xl/styles.xml", STYLES)
            sheets.forEachIndexed { i, s -> file("xl/worksheets/sheet${i + 1}.xml", sheetXml(s)) }
        }
        return out.toByteArray()
    }

    private fun sheetXml(s: Sheet) = buildString {
        append("""<worksheet xmlns="$MAIN"><sheetViews><sheetView workbookViewId="0">""")
        append("""<pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews><cols>""")
        s.widths.forEachIndexed { i, w -> append("""<col min="${i + 1}" max="${i + 1}" width="$w" customWidth="1"/>""") }
        append("</cols><sheetData>")
        s.rows.forEachIndexed { r, cells ->
            append("""<row r="${r + 1}">""")
            cells.forEachIndexed { c, cell ->
                val ref = column(c) + (r + 1)
                // Čísla stylů odpovídají pořadí v STYLES.
                when (cell) {
                    is Cell.Text -> if (cell.value.isNotEmpty()) {
                        append("""<c r="$ref" s="${if (cell.bold) 1 else 0}" t="inlineStr"><is><t xml:space="preserve">${escape(cell.value)}</t></is></c>""")
                    }
                    is Cell.Whole -> append("""<c r="$ref" s="${if (cell.bold) 1 else 0}"><v>${cell.value}</v></c>""")
                    is Cell.Decimal -> append("""<c r="$ref" s="${if (cell.bold) 3 else 2}"><v>${cell.value}</v></c>""")
                }
            }
            append("</row>")
        }
        append("</sheetData></worksheet>")
    }

    /** 0 = A, 25 = Z, 26 = AA. */
    internal fun column(index: Int): String = (if (index >= 26) column(index / 26 - 1) else "") + ('A' + index % 26)

    private fun escape(s: String) = s.filter { it >= ' ' || it == '\n' }
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private const val HEADER = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>"""
    private const val MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val RELS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val PACKAGE_RELS = "http://schemas.openxmlformats.org/package/2006/relationships"
    private const val TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml"
    private const val STYLES = """<styleSheet xmlns="$MAIN"><numFmts count="1"><numFmt numFmtId="164" formatCode="#,##0.0"/></numFmts>""" +
        """<fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts>""" +
        """<fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills>""" +
        """<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>""" +
        """<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="4">""" +
        """<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>""" +
        """<xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/>""" +
        """<xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>""" +
        """<xf numFmtId="164" fontId="1" fillId="0" borderId="0" xfId="0" applyNumberFormat="1" applyFont="1"/></cellXfs></styleSheet>"""
}
