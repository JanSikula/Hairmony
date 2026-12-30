package cz.hairmony.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.X509Certificate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.UUID

/**
 * Datová zpráva EET 2.0, rozhraní verze 4.1 („Popis datového rozhraní“ v1.2b, https://eet.gov.cz, sekce Pro vývojáře).
 * Úřadu jdou jen údaje z [EetData]; jméno klientky ani úkony v ní nemají místo.
 */

/** Kam se tržby posílají. [id] je uložené u každé tržby. */
enum class EetEnvironment(val id: String, val label: String, val url: String) {
    TEST("test", "Testovací", "https://pg.trzbyeet.gov.cz/eet/services/EETServiceSOAP/v4"),
    LIVE("ostry", "Ostrý", "https://trzbyeet.gov.cz/eet/services/EETServiceSOAP/v4"),
    ;

    companion object {
        /**
         * Pojistka: dokud je false, aplikace do ostrého provozu nic nepošle, ať je nastavená jakkoliv.
         * Zapíná se až na výslovný pokyn majitele.
         */
        const val LIVE_ALLOWED = false

        fun fromId(id: String): EetEnvironment = entries.firstOrNull { it.id == id } ?: TEST
    }
}

/** Údaje o tržbě. Při opakovaném odeslání se nesmí změnit, podle nich úřad pozná, že jde o tutéž tržbu. */
data class EetData(
    /** EIČ poplatníka z certifikátu, např. CZ00000019. */
    val eic: String,
    /** Číslo evidenční jednotky (provozovny) z portálu MOJE daně. */
    val unitId: String,
    /** Označení pokladního zařízení. */
    val registerId: String,
    /** Pořadové číslo tržby. */
    val number: String,
    val soldAt: Instant,
    /** Částka v haléřích, u storna záporná. */
    val amount: Long,
) {
    init {
        EetRules.check(eic, unitId, registerId, number, amount)
    }
}

/** Hlavička jednoho pokusu o odeslání. Každý pokus má nové [uuid]. */
data class EetHeader(
    val uuid: String = UUID.randomUUID().toString(),
    val sentAt: Instant,
    /** První pokus o odeslání tržby, bez ohledu na to, jak dopadl. */
    val first: Boolean,
    /** Ověřovací mód: úřad zprávu jen zkontroluje a nic neuloží. */
    val check: Boolean = false,
)

object EetRules {
    private val EIC = Regex("CZ[0-9]{8,10}")
    private val UNIT = Regex("[1-9][0-9]{0,8}")
    private val REGISTER = Regex("[0-9a-zA-Z.,:;/#\\-_ ]{1,20}")
    private val NUMBER = Regex("[0-9a-zA-Z.,:;/#\\-_ ]{1,25}")

    /** Největší částka v haléřích (99 999 999,99 Kč). */
    const val MAX_AMOUNT = 9_999_999_999L

    fun isEic(text: String) = EIC.matches(text)

    /** Úřad přiděluje aspoň dvoumístná čísla končící 1 až 4, jiné přijme s varováním. */
    fun unitError(text: String): String? = when {
        !UNIT.matches(text) -> "Číslo provozovny má 1 až 9 číslic a nezačíná nulou"
        text.length < 2 || text.last() !in '1'..'4' -> "Číslo od úřadu má aspoň 2 číslice a končí 1, 2, 3 nebo 4"
        else -> null
    }

    fun registerError(text: String): String? =
        if (REGISTER.matches(text)) null else "Označení pokladny: 1 až 20 znaků, písmena bez diakritiky a číslice"

    fun icoError(text: String): String? = if (Regex("\\d{8}").matches(text)) null else "IČO má 8 číslic. Rodné číslo na účtenku nepište"

    internal fun check(eic: String, unitId: String, registerId: String, number: String, amount: Long) {
        require(isEic(eic)) { "Neplatné EIČ v certifikátu: $eic" }
        require(UNIT.matches(unitId)) { "Neplatné číslo provozovny" }
        require(REGISTER.matches(registerId)) { "Neplatné označení pokladny" }
        require(NUMBER.matches(number)) { "Neplatné pořadové číslo tržby" }
        require(amount in -MAX_AMOUNT..MAX_AMOUNT) { "Částka je mimo povolený rozsah" }
    }

    /** Pořadové číslo tržby. Testovací řada má vlastní značku, aby se s ostrou nemohla splést. */
    fun number(environment: EetEnvironment, year: Int, order: Int): String =
        (if (environment == EetEnvironment.TEST) "T" else "") + "$year-" + order.toString().padStart(5, '0')
}

/** Částky v haléřích. */
object Money {
    fun ofCrowns(kc: Int): Long = kc * 100L

    /** „1 250,50 Kč“, celé koruny bez desetinných míst. */
    fun format(amount: Long): String {
        val abs = kotlin.math.abs(amount)
        val crowns = (abs / 100).toString().reversed().chunked(3).joinToString(" ").reversed()
        val rest = (abs % 100).let { if (it == 0L) "" else "," + it.toString().padStart(2, '0') }
        return (if (amount < 0) "−" else "") + "$crowns$rest Kč"
    }

    /** „1250,50“ do tabulky nebo k úpravě. */
    fun plain(amount: Long): String = BigDecimal.valueOf(amount, 2).toPlainString().replace('.', ',')

    /** Částka zadaná rukou („1 250“, „81,60“). Null, když to není kladná částka nejvýš na haléře. */
    fun parse(text: String): Long? {
        val t = text.filterNot { it.isWhitespace() }.replace(',', '.')
        if (!Regex("\\d{1,8}(\\.\\d{1,2})?").matches(t)) return null
        return BigDecimal(t).setScale(2, RoundingMode.UNNECESSARY).unscaledValue().toLong().takeIf { it > 0 }
    }
}

/** Sestaví a podepíše zprávu. Podpis dělá předaný [PrivateKey], klíč samotný aplikace nikdy nevidí. */
class EetSigner(private val key: PrivateKey, private val certificate: X509Certificate) {

    /** Celá podepsaná zpráva připravená k odeslání. */
    fun message(header: EetHeader, data: EetData): String {
        val body = body(header, data)
        val digest = MessageDigest.getInstance("SHA-256").digest(body.toByteArray(Charsets.UTF_8)).base64()
        val signedInfo = signedInfo(digest)
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(key)
            update(signedInfo.toByteArray(Charsets.UTF_8))
            sign().base64()
        }
        return buildString {
            append("""<?xml version="1.0" encoding="UTF-8"?>""")
            append("""<soapenv:Envelope xmlns:soapenv="$SOAP"><soapenv:Header>""")
            append("""<wsse:Security xmlns:wsse="$WSSE" xmlns:wsu="$WSU">""")
            append("""<wsse:BinarySecurityToken EncodingType="$WSS#Base64Binary" ValueType="$X509" wsu:Id="$TOKEN_ID">""")
            append(certificate.encoded.base64())
            append("</wsse:BinarySecurityToken>")
            append("""<ds:Signature xmlns:ds="$DS" Id="SIG-1">""")
            append(signedInfo)
            append("<ds:SignatureValue>$signature</ds:SignatureValue>")
            append("""<ds:KeyInfo Id="KI-1"><wsse:SecurityTokenReference wsu:Id="STR-1">""")
            append("""<wsse:Reference URI="#$TOKEN_ID" ValueType="$X509"/>""")
            append("</wsse:SecurityTokenReference></ds:KeyInfo></ds:Signature></wsse:Security></soapenv:Header>")
            append(body)
            append("</soapenv:Envelope>")
        }
    }

    // Podepisuje se kanonický tvar (Exclusive C14N). Oba podepsané úseky se proto rovnou píšou kanonicky: prázdné prvky
    // s koncovou značkou, deklarace jmenných prostorů a pak atributy podle abecedy. Hodnoty hlídá EetRules, žádná
    // neobsahuje znak, který by se v XML musel nahrazovat. Pořadí ani mezery tu neměňte.

    private fun body(h: EetHeader, d: EetData) = buildString {
        append("""<soapenv:Body xmlns:soapenv="$SOAP" xmlns:wsu="$WSU" wsu:Id="$BODY_ID">""")
        append("""<eet:Trzba xmlns:eet="$EET">""")
        append("""<eet:Hlavicka dat_odesl="${time(h.sentAt)}"""")
        if (h.check) append(""" overeni="true"""")
        append(""" prvni_zaslani="${h.first}" uuid_zpravy="${h.uuid}"></eet:Hlavicka>""")
        append("""<eet:Data celk_trzba="${amount(d.amount)}" dat_trzby="${time(d.soldAt)}" eic_popl="${d.eic}"""")
        append(""" id_jednotky="${d.unitId}" id_pokl="${d.registerId}" porad_cis="${d.number}"></eet:Data>""")
        append("</eet:Trzba></soapenv:Body>")
    }

    private fun signedInfo(digest: String) = buildString {
        append("""<ds:SignedInfo xmlns:ds="$DS">""")
        append("""<ds:CanonicalizationMethod Algorithm="$C14N"></ds:CanonicalizationMethod>""")
        append("""<ds:SignatureMethod Algorithm="http://www.w3.org/2001/04/xmldsig-more#rsa-sha256"></ds:SignatureMethod>""")
        append("""<ds:Reference URI="#$BODY_ID"><ds:Transforms><ds:Transform Algorithm="$C14N"></ds:Transform></ds:Transforms>""")
        append("""<ds:DigestMethod Algorithm="http://www.w3.org/2001/04/xmlenc#sha256"></ds:DigestMethod>""")
        append("<ds:DigestValue>$digest</ds:DigestValue></ds:Reference></ds:SignedInfo>")
    }

    companion object {
        const val SOAP_ACTION = "http://fs.gov.cz/eet/OdeslaniTrzby"
        private const val EET = "http://fs.gov.cz/eet/schema/v4"
        private const val SOAP = "http://schemas.xmlsoap.org/soap/envelope/"
        private const val DS = "http://www.w3.org/2000/09/xmldsig#"
        private const val C14N = "http://www.w3.org/2001/10/xml-exc-c14n#"
        private const val OASIS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss"
        private const val WSSE = "$OASIS-wssecurity-secext-1.0.xsd"
        private const val WSU = "$OASIS-wssecurity-utility-1.0.xsd"
        private const val WSS = "$OASIS-soap-message-security-1.0"
        private const val X509 = "$OASIS-x509-token-profile-1.0#X509v3"
        private const val TOKEN_ID = "X509-1"
        private const val BODY_ID = "id-1"

        /** Čas se posílá v místním čase provozovny s vyznačeným posunem. */
        val ZONE: ZoneId = ZoneId.of("Europe/Prague")
        private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx")

        fun time(t: Instant): String = t.truncatedTo(ChronoUnit.SECONDS).atZone(ZONE).format(TIME)

        /** Vždy dvě desetinná místa a tečka. */
        fun amount(amount: Long): String = BigDecimal.valueOf(amount, 2).toPlainString()

        private fun ByteArray.base64(): String = Base64.getEncoder().encodeToString(this)
    }
}
