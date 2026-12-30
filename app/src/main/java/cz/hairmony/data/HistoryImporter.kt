package cz.hairmony.data

import cz.hairmony.core.CalendarEvent
import cz.hairmony.core.ContactRecord
import cz.hairmony.core.ContactsCsvParser
import cz.hairmony.core.HistoryBuilder
import cz.hairmony.core.IcsParser
import cz.hairmony.core.ImportReport
import cz.hairmony.core.KartotekaFile

/**
 * Načte historii do kartotéky: buď z exportu Google Kalendáře (.ics) a Google Kontaktů (.csv),
 * nebo z připraveného souboru kartotéky (.json, už spárované klientky a návštěvy).
 */
class HistoryImporter(val dao: ClientDao, private val chemistry: ChemistryDao) {

    /**
     * [files] jsou obsahy vybraných souborů. Který je kalendář a který kontakty, se pozná z obsahu.
     * Celá dosavadní kartotéka se nahradí, jen smazaní klienti zůstanou smazaní. Termíny z aplikace zůstávají beze změny.
     */
    suspend fun import(files: List<String>): ImportReport {
        files.firstOrNull { KartotekaFile.matches(it) }?.let { json ->
            require(files.size == 1) { "Soubor kartotéky (.json) vyberte samostatně, bez kalendáře a kontaktů" }
            val history = KartotekaFile.parse(json)
            val skipped = dao.replaceAll(history)
            chemistry.replaceVisits(history.chemistry)
            return history.report.copy(skippedDeleted = skipped)
        }
        val events = mutableListOf<CalendarEvent>()
        val contacts = mutableListOf<ContactRecord>()
        files.forEach { text ->
            val head = text.trimStart('\uFEFF', ' ', '\n', '\r').take(200)
            when {
                head.startsWith("BEGIN:VCALENDAR") -> events += IcsParser.parse(text)
                head.contains("First Name") || head.contains("Notes") -> contacts += ContactsCsvParser.parse(text)
                else -> error("Soubor není export kalendáře (.ics), kontaktů (.csv) ani kartotéka (.json)")
            }
        }
        require(events.isNotEmpty()) { "Chybí kalendář (.ics) nebo v něm nejsou události" }
        val history = HistoryBuilder.build(events, contacts)
        return history.report.copy(skippedDeleted = dao.replaceAll(history))
    }
}
