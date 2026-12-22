package cz.hairmony.sync

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress

/** Požadavky na Drive API proti místnímu serveru. */
class DriveStoreTest {
    private val requests = mutableListOf<String>()
    private var answer: (RecordedRequest) -> MockResponse = { ok("{}") }
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += "${request.getHeader("X-HTTP-Method-Override") ?: request.method} ${request.path} ${request.getHeader("Authorization")}"
                return answer(request)
            }
        }
        start(InetAddress.getByName("127.0.0.1"), 0)
    }

    private fun ok(text: String) = MockResponse().setBody(text)
    private val tokens = object : TokenSource {
        var n = 1
        override suspend fun token() = "t$n"
        override suspend fun invalidate(token: String) {
            n++
        }
    }
    private val drive = DriveStore(tokens, "http://127.0.0.1:${server.port}")

    @After
    fun stop() = server.shutdown()

    @Test
    fun `zapsany soubor se precte stejne`() = runBlocking {
        var stored = Buffer()
        answer = { r ->
            if (r.method == "POST") stored = r.body.clone()
            MockResponse().setBody(stored.clone())
        }
        drive.write("telefon-a", "Příliš žluťoučký kůň", "id1")
        assertEquals("Příliš žluťoučký kůň", drive.read("id1"))
        assertEquals("PATCH /upload/drive/v3/files/id1?uploadType=media Bearer t1", requests[0])
        assertEquals("GET /drive/v3/files/id1?alt=media Bearer t1", requests[1])
    }

    @Test
    fun `novy soubor jde do slozky aplikace`() = runBlocking {
        var sent = ""
        answer = { r ->
            sent = r.getHeader("Content-Type") + "\n" + r.body.readString(Charsets.ISO_8859_1)
            ok("{}")
        }
        drive.write("telefon-a", "x")
        assertTrue(sent.startsWith("multipart/related; boundary=hairmony-"))
        assertTrue("""{"name":"telefon-a","parents":["appDataFolder"]}""" in sent)
    }

    @Test
    fun `seznam po strankach`() = runBlocking {
        answer = { r ->
            if ("pageToken=dal" in r.path!!) {
                ok("""{"files":[{"id":"2","name":"b","modifiedTime":"m2"}]}""")
            } else {
                ok("""{"nextPageToken":"dal","files":[{"id":"1","name":"a","modifiedTime":"m1","md5Checksum":"c"}]}""")
            }
        }
        assertEquals(listOf(CloudFile("1", "a", "m1/c"), CloudFile("2", "b", "m2/")), drive.list())
        assertTrue("spaces=appDataFolder" in requests[0])
    }

    @Test
    fun `propadly token se vymeni jednou`() = runBlocking {
        answer = { r -> if (r.getHeader("Authorization") == "Bearer t1") MockResponse().setResponseCode(401) else ok("""{"files":[]}""") }
        assertTrue(drive.list().isEmpty())
        assertEquals(2, requests.size)
        answer = { MockResponse().setResponseCode(401) }
        assertThrows(ConsentNeededException::class.java) { runBlocking { drive.list() } }
        Unit
    }

    @Test
    fun `chyby serveru`() {
        fun fail(code: Int, text: String) {
            answer = { ok(text).setResponseCode(code) }
        }
        fail(503, "")
        assertThrows(IOException::class.java) { runBlocking { drive.list() } }
        fail(403, """{"error":{"errors":[{"reason":"accessNotConfigured"}]}}""")
        assertTrue("Drive API" in assertThrows(SyncException::class.java) { runBlocking { drive.list() } }.message!!)
        fail(403, """{"error":{"errors":[{"reason":"storageQuotaExceeded"}]}}""")
        assertTrue("místo" in assertThrows(SyncException::class.java) { runBlocking { drive.list() } }.message!!)
    }
}
