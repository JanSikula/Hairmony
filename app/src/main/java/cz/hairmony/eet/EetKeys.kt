package cz.hairmony.eet

import android.security.keystore.KeyProperties
import android.security.keystore.KeyProtection
import cz.hairmony.core.EetCertificateException
import cz.hairmony.core.EetCertificateInfo
import cz.hairmony.core.EetCertificates
import cz.hairmony.core.EetEnvironment
import cz.hairmony.core.EetSigner
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.time.Instant

/** Pokladní certifikát s klíčem, pro každé prostředí zvlášť. */
interface EetKeys {
    /** Údaje z certifikátu, nebo null, když v telefonu není. */
    fun info(environment: EetEnvironment): EetCertificateInfo?

    /** Podepisování, nebo null, když certifikát v telefonu není. */
    fun signer(environment: EetEnvironment): EetSigner?

    /** Načte soubor .p12. Vyhodí [EetCertificateException] se srozumitelným důvodem. */
    fun import(p12: ByteArray, password: CharArray, environment: EetEnvironment): EetCertificateInfo

    fun remove(environment: EetEnvironment)
}

/**
 * Klíč leží v úložišti klíčů Androidu: nejde z něj vyčíst ani zkopírovat, jen jím podepisovat, a systém ho nezálohuje
 * ani nepřenáší do jiného telefonu. Soubor .p12 a heslo se po načtení nikam neukládají, takže nemají jak
 * skončit v záloze. V novém telefonu se certifikát načte znovu.
 */
class AndroidEetKeys : EetKeys {
    private val cache = HashMap<EetEnvironment, EetCertificateInfo>()

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun alias(e: EetEnvironment) = "eet-${e.id}"

    @Synchronized
    override fun info(environment: EetEnvironment): EetCertificateInfo? = cache[environment] ?: try {
        (store().getCertificate(alias(environment)) as? X509Certificate)?.let(EetCertificates::info)?.also { cache[environment] = it }
    } catch (e: GeneralSecurityException) {
        null
    }

    override fun signer(environment: EetEnvironment): EetSigner? {
        val store = store()
        val key = store.getKey(alias(environment), null) as? PrivateKey ?: return null
        val certificate = store.getCertificate(alias(environment)) as? X509Certificate ?: return null
        return EetSigner(key, certificate)
    }

    @Synchronized
    override fun import(p12: ByteArray, password: CharArray, environment: EetEnvironment): EetCertificateInfo {
        val (key, certificate) = EetCertificates.open(p12, password, environment, Instant.now())
        val protection = KeyProtection.Builder(KeyProperties.PURPOSE_SIGN)
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
            .build()
        try {
            store().setEntry(alias(environment), KeyStore.PrivateKeyEntry(key, arrayOf(certificate)), protection)
        } catch (e: GeneralSecurityException) {
            throw EetCertificateException("Telefon certifikát neuložil: ${e.message}")
        }
        cache.remove(environment)
        return EetCertificates.info(certificate)
    }

    @Synchronized
    override fun remove(environment: EetEnvironment) {
        store().deleteEntry(alias(environment))
        cache.remove(environment)
    }
}
