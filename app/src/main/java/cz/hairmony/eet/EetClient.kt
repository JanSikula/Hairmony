package cz.hairmony.eet

import cz.hairmony.core.EetEnvironment
import cz.hairmony.core.EetSigner
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Odešle zprávu Finanční správě a vrátí text odpovědi. Spojení i ověření serveru řeší Android (HTTPS). */
class EetClient(private val url: (EetEnvironment) -> String = { it.url }) {

    fun send(environment: EetEnvironment, message: String): String {
        // Druhá pojistka vedle EetProfile.environment: do ostrého provozu odsud nic neodejde, dokud není povolený.
        check(environment == EetEnvironment.TEST || EetEnvironment.LIVE_ALLOWED) { "Ostrý provoz EET je vypnutý" }
        val connection = URL(url(environment)).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "text/xml; charset=utf-8")
            connection.setRequestProperty("SOAPAction", EetSigner.SOAP_ACTION)
            val bytes = message.toByteArray(Charsets.UTF_8)
            // S pevnou délkou systém po výpadku nepošle tutéž zprávu sám podruhé, opakování řídí EetService.
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            val code = connection.responseCode
            // SOAP smí chybu poslat i se stavem 500, rozhodne až obsah odpovědi.
            val stream = if (code < 400) connection.inputStream else connection.errorStream
            val text = stream?.use { it.readBytes().decodeToString() }.orEmpty()
            if (text.isBlank()) throw IOException("server odpověděl $code")
            return text
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        /** Zákon chce čekat na odpověď aspoň 2 sekundy. Mobilní připojení může být pomalejší. */
        const val TIMEOUT_MS = 10_000
    }
}
