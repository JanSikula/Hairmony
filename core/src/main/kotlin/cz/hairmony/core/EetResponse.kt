package cz.hairmony.core

import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/** Co úřad na zprávu odpověděl. */
sealed interface EetResult {
    val warnings: List<String>

    /** Tržba je zaevidovaná, [pok] je potvrzovací kód. */
    data class Accepted(val pok: String, override val warnings: List<String>) : EetResult

    /** Ověřovací mód: zpráva je v pořádku, nic se neuložilo. */
    data class CheckedOk(override val warnings: List<String>) : EetResult

    /** Úřad zprávu odmítl. [temporary] = dočasná porucha, má se zkusit znovu beze změny. */
    data class Refused(val code: Int, val message: String, override val warnings: List<String>) : EetResult {
        val temporary: Boolean get() = code < 0 || code == TECHNICAL_ERROR
    }

    companion object {
        /** „Zpráva nebyla zpracována kvůli technické chybě nebo chybě dat.“ */
        const val TECHNICAL_ERROR = 8
    }
}

/** Odpověď, které aplikace nerozumí (výpadek, cizí stránka místo služby). Tržba zůstává neodeslaná. */
class EetResponseException(message: String) : Exception(message)

object EetResponse {
    private const val EET = "http://fs.gov.cz/eet/schema/v4"
    private val POK = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}-[0-9a-fA-F]{2}")

    /**
     * Přečte odpověď na zprávu [uuid]. Potvrzení se uzná jen tehdy, když patří k této zprávě a prostředí sedí,
     * aby testovací kód nemohl vypadat jako skutečně zaevidovaná tržba.
     */
    fun parse(xml: String, uuid: String, environment: EetEnvironment): EetResult {
        val answer = root(xml).getElementsByTagNameNS(EET, "Odpoved").item(0) as? Element
            ?: throw EetResponseException("Server neodpověděl podle pravidel EET")
        val warnings = answer.all("Varovani").map { "${it.getAttribute("kod_varov")}: ${it.text()}" }

        answer.all("Chyba").firstOrNull()?.let { e ->
            val code = e.getAttribute("kod").trim().toIntOrNull() ?: throw EetResponseException("Odpověď EET má neplatný kód chyby")
            return if (code == 0) EetResult.CheckedOk(warnings) else EetResult.Refused(code, e.text(), warnings)
        }
        val ok = answer.all("Potvrzeni").firstOrNull() ?: throw EetResponseException("Odpověď EET neobsahuje potvrzení")
        val header = answer.all("Hlavicka").firstOrNull()
        if (!header?.getAttribute("uuid_zpravy").equals(uuid, ignoreCase = true)) {
            throw EetResponseException("Potvrzení patří k jiné zprávě")
        }
        val pok = ok.getAttribute("pok").trim()
        if (!POK.matches(pok)) throw EetResponseException("Potvrzovací kód má neplatný tvar")
        val test = ok.getAttribute("test").trim() in setOf("true", "1")
        if (test != (environment == EetEnvironment.TEST)) throw EetResponseException("Potvrzení přišlo z jiného prostředí EET")
        return EetResult.Accepted(pok, warnings)
    }

    private fun root(xml: String): Element {
        // SOAP deklaraci typu dokumentu zakazuje, bez ní nejde podstrčit cizí soubor.
        if ("<!DOCTYPE" in xml) throw EetResponseException("Server neodpověděl podle pravidel EET")
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            val builder = factory.newDocumentBuilder()
            builder.setErrorHandler(null)
            builder.parse(InputSource(StringReader(xml))).documentElement
        } catch (e: org.xml.sax.SAXException) {
            throw EetResponseException("Server neodpověděl podle pravidel EET")
        }
    }

    private fun Element.all(name: String): List<Element> =
        getElementsByTagNameNS(EET, name).let { list -> (0 until list.length).map { list.item(it) as Element } }

    private fun Element.text(): String = textContent.trim().replace(Regex("\\s+"), " ")
}
