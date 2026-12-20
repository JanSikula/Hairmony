package cz.hairmony.data

import cz.hairmony.core.CalendarEvent
import cz.hairmony.core.ContactRecord
import cz.hairmony.core.ContactsCsvParser
import cz.hairmony.core.HistoryBuilder
import cz.hairmony.core.IcsParser
import cz.hairmony.core.ImportReport

/** Načte historii z exportu Google Kalendáře (.ics) a Google Kontaktů (.csv) do kartotéky. */
class HistoryImporter(val dao: ClientDao) {

    /**
     * [files] jsou obsahy vybraných souborů. Který je kalendář a který kontakty, se pozná z obsahu.
     * Celá dosavadní kartotéka se nahradí. Termíny z aplikace zůstávají beze změny.
     */
    suspend fun import(files: List<String>): ImportReport {
        val events = mutableListOf<CalendarEvent>()
        val contacts = mutableListOf<ContactRecord>()
        files.forEach { text ->
            val head = text.trimStart('\uFEFF', ' ', '\n', '\r').take(200)
            when {
                head.startsWith("BEGIN:VCALENDAR") -> events += IcsParser.parse(text)
                head.contains("First Name") || head.contains("Notes") -> contacts += ContactsCsvParser.parse(text)
                else -> error("Soubor není export kalendáře (.ics) ani kontaktů (.csv)")
            }
        }
        require(events.isNotEmpty()) { "Chybí kalendář (.ics) nebo v něm nejsou události" }
        val history = HistoryBuilder.build(events, contacts)
        dao.replaceAll(history)
        return history.report
    }
}
