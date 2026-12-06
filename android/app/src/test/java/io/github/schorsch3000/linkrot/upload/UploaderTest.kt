package io.github.schorsch3000.linkrot.upload

import io.github.schorsch3000.linkrot.api.Account
import io.github.schorsch3000.linkrot.api.ApiException
import io.github.schorsch3000.linkrot.api.LinkrotApi
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class UploaderTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private lateinit var api: LinkrotApi
    private val pauses = mutableListOf<Long>()
    private lateinit var uploader: Uploader

    @Before
    fun start() {
        server.start()
        val account = Account(server.url("/").toString().trimEnd('/'), "lr_" + "t".repeat(43), "phone")
        api = LinkrotApi(account, OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).build())
        uploader = Uploader(api) { pauses += it }
    }

    @After
    fun stop() {
        server.close()
    }

    private fun json(code: Int, body: String, vararg headers: Pair<String, String>): MockResponse =
        MockResponse.Builder().code(code).body(body).apply { headers.forEach { (k, v) -> addHeader(k, v) } }.addHeader("Content-Type", "application/json").build()

    private fun file(bytes: ByteArray): File = tmp.newFile().apply { writeBytes(bytes) }

    private fun created(id: String, offset: Long, chunk: Long) =
        """{"id":"$id","name":"a.bin","size":25,"status":"uploading","offset":$offset,"created_at":1,"chunk_size":$chunk}"""

    private fun ready(id: String) =
        """{"id":"$id","name":"a.bin","size":25,"status":"ready","offset":25,"created_at":1,"expires_at":99,"uses_left":3,"url":"https://lr.example/file/$id/a.bin"}"""

    /** The chunk of a request: its bytes without the sha256 at the end, which must be right. */
    private fun RecordedRequest.chunk(): ByteArray {
        val all = body!!.toByteArray()
        val data = all.copyOfRange(0, all.size - 32)
        assertArrayEquals("sha256 of the chunk", MessageDigest.getInstance("SHA-256").digest(data), all.copyOfRange(all.size - 32, all.size))
        return data
    }

    @Test
    fun sendsTheFileInChunksEachWithItsHash() = runTest {
        val bytes = ByteArray(25) { it.toByte() }
        server.enqueue(json(201, created("abc", 0, 10)))
        server.enqueue(json(200, """{"offset":10}"""))
        server.enqueue(json(200, """{"offset":20}"""))
        server.enqueue(json(200, ready("abc")))

        val result = uploader.upload(file(bytes), "a.bin", "2d", 3)

        assertEquals(Uploader.Result("abc", "https://lr.example/file/abc/a.bin", duplicate = false, usesLeft = 3), result)
        val create = server.takeRequest()
        assertEquals("POST", create.method)
        assertEquals("Bearer lr_" + "t".repeat(43), create.headers["Authorization"])
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals("""{"name":"a.bin","size":25,"sha256":"$sha","rm_after":"2d","uses":3}""", create.body!!.utf8())
        val chunks = (0 until 3).map { server.takeRequest() }
        assertEquals(listOf("0", "10", "20"), chunks.map { it.headers["Upload-Offset"] })
        assertEquals(listOf("PATCH"), chunks.map { it.method }.distinct())
        assertEquals("/api/v1/files/abc/content", chunks[0].url.encodedPath)
        assertArrayEquals(bytes, chunks.flatMap { it.chunk().toList() }.toByteArray())
    }

    @Test
    fun resumesWhereTheServerIs() = runTest {
        server.enqueue(json(200, created("abc", 20, 10)))
        server.enqueue(json(200, ready("abc")))

        uploader.upload(file(ByteArray(25) { it.toByte() }), "a.bin", null, null)

        assertTrue(server.takeRequest().body!!.utf8().let { !it.contains("rm_after") && !it.contains("uses") })
        val chunk = server.takeRequest()
        assertEquals("20", chunk.headers["Upload-Offset"])
        assertArrayEquals(ByteArray(5) { (20 + it).toByte() }, chunk.chunk())
    }

    @Test
    fun aDuplicateIsTheLinkOfTheFileThatIsThere() = runTest {
        server.enqueue(json(409, """{"error":{"code":"duplicate","message":"exists","id":"old","url":"https://lr.example/file/old/a.bin"}}"""))

        val result = uploader.upload(file(ByteArray(25)), "a.bin", null, null)

        assertEquals(Uploader.Result("old", "https://lr.example/file/old/a.bin", duplicate = true), result)
    }

    @Test
    fun followsTheOffsetOfTheServerAndWaitsForALock() = runTest {
        server.enqueue(json(201, created("abc", 0, 10)))
        server.enqueue(json(409, """{"error":{"code":"offset_mismatch","message":"no","offset":10}}"""))
        server.enqueue(json(409, """{"error":{"code":"locked","message":"busy"}}""", "Retry-After" to "1"))
        server.enqueue(json(200, """{"offset":20}"""))
        server.enqueue(json(200, ready("abc")))

        uploader.upload(file(ByteArray(25)), "a.bin", null, null)

        server.takeRequest()
        assertEquals(listOf("0", "10", "10", "20"), (0 until 4).map { server.takeRequest().headers["Upload-Offset"] })
        assertEquals(listOf(1000L), pauses)
    }

    @Test
    fun aLostConnectionCostsOneChunk() = runTest {
        server.enqueue(json(201, created("abc", 0, 10)))
        server.enqueue(MockResponse.Builder().onRequestStart(SocketEffect.ShutdownConnection).build())
        server.enqueue(json(200, created("abc", 10, 10))) // GET /files/abc: the server got the chunk after all
        server.enqueue(json(200, """{"offset":20}"""))
        server.enqueue(json(200, ready("abc")))

        val result = uploader.upload(file(ByteArray(25)), "a.bin", null, null)

        assertEquals("abc", result.id)
        server.takeRequest()
        server.takeRequest()
        val ask = server.takeRequest()
        assertEquals("GET /api/v1/files/abc", "${ask.method} ${ask.url.encodedPath}")
        assertEquals("10", server.takeRequest().headers["Upload-Offset"])
        assertEquals(listOf(1000L), pauses)
    }

    @Test
    fun whatTheServerRefusesIsThrown() = runTest {
        server.enqueue(json(201, created("abc", 0, 10)))
        server.enqueue(json(422, """{"error":{"code":"file_hash_mismatch","message":"start over"}}"""))

        val e = assertThrows(ApiException::class.java) { kotlinx.coroutines.runBlocking { uploader.upload(file(ByteArray(25)), "a.bin", null, null) } }

        assertEquals("file_hash_mismatch", e.code)
        assertEquals("start over", e.message)
    }

    @Test
    fun aServerThatDoesNotMoveOnIsGivenUp() = runTest {
        server.enqueue(json(201, created("abc", 0, 10)))
        repeat(Uploader.MAX_FAILURES) { server.enqueue(json(200, """{"offset":0}""")) }

        assertThrows(java.io.IOException::class.java) { kotlinx.coroutines.runBlocking { uploader.upload(file(ByteArray(25)), "a.bin", null, null) } }
    }

    @Test
    fun anEmptyFileIsReadyAtOnce() = runTest {
        server.enqueue(json(201, ready("nil").replace("\"size\":25", "\"size\":0")))

        assertEquals("nil", uploader.upload(file(ByteArray(0)), "a.bin", null, null).id)
        assertEquals(1, server.requestCount)
    }
}
