package cz.hairmony.core

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.File
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.time.Duration
import java.time.Instant
import java.util.Base64
import javax.xml.crypto.dsig.XMLSignatureFactory
import javax.xml.crypto.dsig.dom.DOMValidateContext
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.validation.SchemaFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Zkušební certifikát se pro testy pokaždé vyrobí, žádný skutečný v repozitáři není. */
internal object TestCertificate {
    const val PASSWORD = "heslo123"

    fun p12(cn: String = "CZ00000019", issuer: String = "playground test CA"): ByteArray {
        val dir = File.createTempFile("eet", "").apply { delete(); mkdirs() }
        try {
            val store = File(dir, "k.p12").path
            val tool = File(System.getProperty("java.home"), "bin/keytool").path
            fun run(vararg args: String) {
                val p = ProcessBuilder(tool, *args, "-keystore", store, "-storepass", PASSWORD, "-storetype", "PKCS12")
                    .redirectErrorStream(true).start()
                val out = p.inputStream.readBytes().decodeToString()
                check(p.waitFor() == 0) { out }
            }
            val rsa = arrayOf("-keyalg", "RSA", "-keysize", "2048")
            run("-genkeypair", "-alias", "ca", "-dname", "CN=$issuer", *rsa)
            run("-genkeypair", "-alias", "pokladna", "-dname", "CN=$cn,C=CZ", "-signer", "ca", *rsa)
            run("-delete", "-alias", "ca")
            return File(store).readBytes()
        } finally {
            dir.deleteRecursively()
        }
    }

    val file: ByteArray by lazy { p12() }
    val opened: Pair<PrivateKey, X509Certificate> by lazy {
        EetCertificates.open(file, PASSWORD.toCharArray(), EetEnvironment.TEST, Instant.now())
    }
}

class EetMessageTest {
    private val sold = Instant.parse("2027-01-09T03:25:28Z")
    private val data = EetData("CZ00000019", "11", "telefon/1", "T2027-00001", sold, 66050)
    private val header = EetHeader("b3a09b52-7c87-4014-a496-4c7a53cf9125", sold, first = true)
    private val signer = TestCertificate.opened.let { (k, c) -> EetSigner(k, c) }

    private fun parse(xml: String) = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray()))

    private fun org.w3c.dom.Document.one(name: String) = getElementsByTagNameNS("*", name).item(0) as Element

    /** Ověření podpisu nezávislou knihovnou, stejně jako na straně úřadu. */
    private fun signatureValid(xml: String): Boolean {
        val doc = parse(xml)
        val token = doc.one("BinarySecurityToken").textContent
        val certificate = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(Base64.getDecoder().decode(token)))
        val context = DOMValidateContext(certificate.publicKey, doc.one("Signature"))
        context.setIdAttributeNS(doc.one("Body"), "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd", "Id")
        return XMLSignatureFactory.getInstance("DOM").unmarshalXMLSignature(context).validate(context)
    }

    private fun checkSchema(xml: String) {
        val schema = SchemaFactory.newInstance("http://www.w3.org/2001/XMLSchema").newSchema(javaClass.getResource("/eet/EETXMLSchema.xsd"))
        schema.newValidator().validate(DOMSource(parse(xml).one("Trzba") as Node))
    }

    @Test
    fun `zprava ma platny podpis a odpovida oficialnimu schematu`() {
        listOf(header, header.copy(first = false), header.copy(check = true)).forEach { h ->
            listOf(66050L, -66050L, 0L, 5L, -5L, EetRules.MAX_AMOUNT).forEach { amount ->
                val xml = signer.message(h, data.copy(amount = amount))
                assertTrue(signatureValid(xml), "podpis: $h $amount")
                checkSchema(xml)
                assertTrue(xml.length < 12_000, "nejvýš 12 kB")
            }
        }
    }

    @Test
    fun `zmenena castka podpis zneplatni`() {
        assertFalse(signatureValid(signer.message(header, data).replace("660.50", "60.50")))
    }

    @Test
    fun `hodnoty ve zprave`() {
        val doc = parse(signer.message(header, data))
        val d = doc.one("Data").attributes
        val values = (0 until d.length).associate { d.item(it).nodeName to d.item(it).nodeValue }
        // Přesný výčet: do zprávy se nesmí dostat nic navíc (jméno, úkony).
        assertEquals(
            mapOf(
                "eic_popl" to "CZ00000019", "id_jednotky" to "11", "id_pokl" to "telefon/1", "porad_cis" to "T2027-00001",
                "dat_trzby" to "2027-01-09T04:25:28+01:00", "celk_trzba" to "660.50",
            ),
            values,
        )
        assertEquals("true", doc.one("Hlavicka").getAttribute("prvni_zaslani"))
    }

    @Test
    fun `letni cas ma posun dve hodiny`() {
        assertEquals("2027-06-09T05:25:28+02:00", EetSigner.time(Instant.parse("2027-06-09T03:25:28.900Z")))
    }

    @Test
    fun `neplatne udaje se nedaji ani zapsat`() {
        assertFailsWith<IllegalArgumentException> { data.copy(registerId = "pokladna\" x=\"1") }
        assertFailsWith<IllegalArgumentException> { data.copy(registerId = "křeslo") }
        assertFailsWith<IllegalArgumentException> { data.copy(unitId = "0") }
        assertFailsWith<IllegalArgumentException> { data.copy(eic = "00000019") }
        assertFailsWith<IllegalArgumentException> { data.copy(amount = EetRules.MAX_AMOUNT + 1) }
        assertNull(EetRules.unitError("11"))
        assertTrue(EetRules.unitError("15") != null)
        assertTrue(EetRules.unitError("1") != null)
    }

    @Test
    fun `certifikat`() {
        val now = Instant.now()
        val (_, c) = TestCertificate.opened
        val info = EetCertificates.info(c)
        assertEquals("CZ00000019", info.eic)
        assertEquals(EetEnvironment.TEST, info.environment)
        assertFalse(info.expired(now))
        assertTrue(info.expiresSoon(info.validTo.minus(Duration.ofDays(29))))
        fun fails(password: String, e: EetEnvironment, at: Instant = now, file: ByteArray = TestCertificate.file) =
            assertFailsWith<EetCertificateException> { EetCertificates.open(file, password.toCharArray(), e, at) }.message!!
        assertTrue("heslo" in fails("spatne", EetEnvironment.TEST))
        assertTrue("testovací" in fails(TestCertificate.PASSWORD, EetEnvironment.LIVE))
        assertTrue("platnost" in fails(TestCertificate.PASSWORD, EetEnvironment.TEST, info.validTo))
        assertTrue("EIČ" in fails(TestCertificate.PASSWORD, EetEnvironment.TEST, file = TestCertificate.p12(cn = "Jana")))
    }

    // --- Odpověď ---

    private val pok = "987a6be5-6af5-44f3-b4fc-987654321000-ff"

    private fun answer(inside: String, uuid: String = header.uuid) =
        """<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>""" +
            """<e:Odpoved xmlns:e="http://fs.gov.cz/eet/schema/v4"><e:Hlavicka uuid_zpravy="$uuid" dat_prij="2027-03-04T18:25:21+01:00"/>""" +
            "$inside</e:Odpoved></s:Body></s:Envelope>"

    private fun read(xml: String, e: EetEnvironment = EetEnvironment.TEST) = EetResponse.parse(xml, header.uuid, e)

    @Test
    fun `potvrzeni s varovanim`() {
        val r = read(answer("""<e:Potvrzeni pok="$pok" test="true"/><e:Varovani kod_varov="1">EIC se
            neshoduje</e:Varovani>"""))
        assertEquals(EetResult.Accepted(pok, listOf("1: EIC se neshoduje")), r)
    }

    @Test
    fun `odmitnuti a docasna chyba`() {
        val refused = read(answer("""<e:Chyba kod="4" test="true">Neplatny podpis SOAP zpravy</e:Chyba>""")) as EetResult.Refused
        assertEquals(4 to false, refused.code to refused.temporary)
        assertTrue((read(answer("""<e:Chyba kod="-1">Docasna</e:Chyba>""")) as EetResult.Refused).temporary)
        assertTrue((read(answer("""<e:Chyba kod="8">Technicka</e:Chyba>""")) as EetResult.Refused).temporary)
        assertEquals(EetResult.CheckedOk(emptyList()), read(answer("""<e:Chyba kod="0" test="true">OK</e:Chyba>""")))
    }

    @Test
    fun `cizi nebo nesrozumitelna odpoved neni potvrzeni`() {
        val good = """<e:Potvrzeni pok="$pok" test="true"/>"""
        listOf(
            answer(good, uuid = "00000000-0000-4000-8000-000000000000"),
            answer("""<e:Potvrzeni pok="$pok"/>"""),
            answer("""<e:Potvrzeni pok="abc" test="true"/>"""),
            answer(""),
            "<html><body>Request Rejected</body></html>",
            "<html><br>neuzavřené",
            "",
            "<!DOCTYPE a [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>" + answer(good),
        ).forEach { xml -> assertFailsWith<EetResponseException>(xml) { read(xml) } }
        assertFailsWith<EetResponseException> { read(answer(good), EetEnvironment.LIVE) }
    }
}
