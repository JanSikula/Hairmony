package cz.hairmony.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateKey
import java.time.Duration
import java.time.Instant

/** Co je v pokladním certifikátu vidět. */
data class EetCertificateInfo(val eic: String, val validTo: Instant, val environment: EetEnvironment) {
    fun expired(now: Instant) = now >= validTo

    /** Certifikát platí rok, na výměnu se upozorní měsíc předem. */
    fun expiresSoon(now: Instant) = now >= validTo.minus(Duration.ofDays(30))
}

class EetCertificateException(message: String) : Exception(message)

object EetCertificates {
    fun info(c: X509Certificate): EetCertificateInfo {
        val eic = Regex("(?:^|,)\\s*CN=([^,]+)").find(c.subjectX500Principal.name)?.groupValues?.get(1)?.trim().orEmpty()
        if (!EetRules.isEic(eic)) throw EetCertificateException("Tohle není pokladní certifikát EET, chybí v něm EIČ")
        val test = c.issuerX500Principal.name.contains("playground", ignoreCase = true)
        return EetCertificateInfo(eic, c.notAfter.toInstant(), if (test) EetEnvironment.TEST else EetEnvironment.LIVE)
    }

    /** Otevře soubor .p12 a ověří, že je pro dané prostředí. Heslo ani soubor se nikam neukládají. */
    fun open(p12: ByteArray, password: CharArray, environment: EetEnvironment, now: Instant): Pair<PrivateKey, X509Certificate> {
        val store = KeyStore.getInstance("PKCS12")
        try {
            store.load(ByteArrayInputStream(p12), password)
        } catch (e: IOException) {
            throw EetCertificateException("Soubor nejde otevřít. Zkontrolujte heslo a že jde o soubor .p12")
        }
        val alias = store.aliases().toList().firstOrNull { store.isKeyEntry(it) }
            ?: throw EetCertificateException("V souboru není soukromý klíč")
        val key = store.getKey(alias, password) as? PrivateKey
        val certificate = store.getCertificate(alias) as? X509Certificate
        if (key == null || certificate == null || key !is RSAPrivateKey) throw EetCertificateException("V souboru není klíč pro EET")
        val info = info(certificate)
        if (info.expired(now)) throw EetCertificateException("Certifikátu už skončila platnost")
        if (info.environment != environment) {
            throw EetCertificateException(
                if (environment == EetEnvironment.TEST) "Tohle je ostrý certifikát. Do testovacího provozu patří testovací z webu eet.gov.cz"
                else "Tohle je testovací certifikát, pro ostrý provoz nejde použít",
            )
        }
        return key to certificate
    }
}
