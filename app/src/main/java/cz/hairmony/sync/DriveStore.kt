package cz.hairmony.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Soubor v úložišti. [stamp] se změní s každým nahráním. */
data class CloudFile(val id: String, val name: String, val stamp: String)

/** Společné úložiště souborů telefonů. */
interface CloudStore {
    suspend fun list(): List<CloudFile>
    suspend fun read(id: String): String

    /** Vytvoří soubor, nebo přepíše soubor [id]. */
    suspend fun write(name: String, text: String, id: String? = null)
    suspend fun delete(id: String)

    /** E-mail účtu, na kterém data jsou. */
    suspend fun account(): String?
}

/** Skrytá složka aplikace na Google Disku (Drive API v3). Soubory jsou zabalené (gzip). */
class DriveStore(private val auth: TokenSource, private val base: String = "https://www.googleapis.com") : CloudStore {

    override suspend fun list(): List<CloudFile> {
        val out = mutableListOf<CloudFile>()
        var page: String? = null
        do {
            val query = "spaces=appDataFolder&pageSize=200&orderBy=modifiedTime%20desc&fields=" +
                enc("nextPageToken,files(id,name,modifiedTime,md5Checksum)") + (page?.let { "&pageToken=" + enc(it) } ?: "")
            val root = json(call("GET", "/drive/v3/files?$query"))
            root["files"]?.jsonArray?.forEach { el ->
                val o = el.jsonObject
                fun s(k: String) = o[k]?.jsonPrimitive?.contentOrNull.orEmpty()
                out += CloudFile(s("id"), s("name"), s("modifiedTime") + "/" + s("md5Checksum"))
            }
            page = root["nextPageToken"]?.jsonPrimitive?.contentOrNull
        } while (page != null)
        return out
    }

    override suspend fun read(id: String): String =
        GZIPInputStream(call("GET", "/drive/v3/files/$id?alt=media").inputStream()).use { it.readBytes().decodeToString() }

    override suspend fun write(name: String, text: String, id: String?) {
        val data = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(text.toByteArray()) } }.toByteArray()
        if (id != null) {
            call("PATCH", "/upload/drive/v3/files/$id?uploadType=media", data, "application/gzip")
            return
        }
        val meta = buildJsonObject {
            put("name", name)
            put("parents", buildJsonArray { add("appDataFolder") })
        }.toString()
        val boundary = "hairmony-" + System.nanoTime()
        val body = ByteArrayOutputStream().apply {
            write("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n".toByteArray())
            write("--$boundary\r\nContent-Type: application/gzip\r\n\r\n".toByteArray())
            write(data)
            write("\r\n--$boundary--\r\n".toByteArray())
        }.toByteArray()
        call("POST", "/upload/drive/v3/files?uploadType=multipart", body, "multipart/related; boundary=$boundary")
    }

    override suspend fun delete(id: String) {
        call("DELETE", "/drive/v3/files/$id")
    }

    override suspend fun account(): String? =
        json(call("GET", "/drive/v3/about?fields=" + enc("user(emailAddress)")))["user"]
            ?.jsonObject?.get("emailAddress")?.jsonPrimitive?.contentOrNull

    private fun json(bytes: ByteArray): JsonObject = Json.parseToJsonElement(bytes.decodeToString()).jsonObject
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private suspend fun call(method: String, path: String, body: ByteArray? = null, type: String? = null): ByteArray {
        val token = auth.token()
        val (code, bytes) = request(method, path, token, body, type)
        if (code != 401) return checked(code, bytes)
        // Token mezitím přestal platit: jednou zkusit nový.
        auth.invalidate(token)
        val (again, retried) = request(method, path, auth.token(), body, type)
        return checked(again, retried)
    }

    private fun checked(code: Int, bytes: ByteArray): ByteArray {
        if (code in 200..299) return bytes
        val text = bytes.decodeToString()
        throw when {
            code == 401 -> ConsentNeededException(null)
            code == 403 && "storageQuotaExceeded" in text -> SyncException("Na Google Disku došlo místo")
            code == 403 && ("accessNotConfigured" in text || "SERVICE_DISABLED" in text) ->
                SyncException("V Google Cloud není zapnuté Google Drive API")
            code == 403 && ("insufficient" in text || "Insufficient" in text) -> ConsentNeededException(null)
            code == 429 || code >= 500 || code == 403 -> IOException("Google Disk je teď přetížený ($code)")
            // Soubor mezitím smazal jiný telefon, příští pokus načte seznam znovu.
            code == 404 -> IOException("Soubor na Google Disku už není")
            else -> SyncException("Google Disk vrátil chybu $code")
        }
    }

    private suspend fun request(method: String, path: String, token: String, body: ByteArray?, type: String?): Pair<Int, ByteArray> =
        runInterruptible(Dispatchers.IO) {
            val c = URL(base + path).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                // Java metodu PATCH nezná, Google ji přijme v hlavičce.
                if (method == "PATCH") {
                    c.requestMethod = "POST"
                    c.setRequestProperty("X-HTTP-Method-Override", "PATCH")
                } else {
                    c.requestMethod = method
                }
                c.setRequestProperty("Authorization", "Bearer $token")
                if (body != null) {
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", type)
                    c.setFixedLengthStreamingMode(body.size)
                    c.outputStream.use { it.write(body) }
                }
                val code = c.responseCode
                val stream = if (code in 200..299) c.inputStream else c.errorStream
                code to (stream?.use { it.readBytes() } ?: ByteArray(0))
            } finally {
                c.disconnect()
            }
        }
}
