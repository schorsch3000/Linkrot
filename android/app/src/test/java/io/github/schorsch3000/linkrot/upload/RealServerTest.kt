package io.github.schorsch3000.linkrot.upload

import io.github.schorsch3000.linkrot.api.Account
import io.github.schorsch3000.linkrot.api.ApiException
import io.github.schorsch3000.linkrot.api.LinkrotApi
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.AfterClass
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import kotlin.random.Random

/**
 * The app against the real server: php -S on the server of this repository, with a token of the scope files, as the
 * phone gets it from `lr token new phone --qr`. Skipped where there is no PHP or no installed server (composer).
 */
class RealServerTest {
    companion object {
        private lateinit var dir: File
        private var php: Process? = null
        private lateinit var account: Account
        private val http = OkHttpClient()

        private fun run(vararg command: String, env: Map<String, String>): String {
            val process = ProcessBuilder(*command).apply { environment().putAll(env) }.redirectErrorStream(true).start()
            val out = process.inputStream.bufferedReader().readText()
            check(process.waitFor() == 0) { "${command.joinToString(" ")}: $out" }
            return out
        }

        @BeforeClass
        @JvmStatic
        fun startServer() {
            val server = File("../../server").canonicalFile
            val hasPhp = runCatching { ProcessBuilder("php", "-v").start().waitFor() == 0 }.getOrDefault(false)
            val ready = hasPhp && File(server, "app/vendor/autoload.php").isFile
            // CI sets LINKROT_E2E_REQUIRED: there a missing prerequisite is a failure, not a skip
            check(ready || System.getenv("LINKROT_E2E_REQUIRED") == null) { "php and an installed server (make -C server install) are needed" }
            assumeTrue("php and an installed server are needed", ready)
            dir = Files.createTempDirectory("linkrot-e2e").toFile()
            val data = File(dir, "127.0.0.1").apply { File(this, "files").mkdirs() }
            File(dir, "global-config.php").writeText("<?php return ['hosts' => ['127.0.0.1']];\n")
            File(data, "config.php").writeText("<?php return ['download_mode' => 'php', 'chunk_size' => 1_000_000, 'max_rm_after' => '30d', 'default_uses' => 5];\n")
            val env = mapOf("LINKROT_DATA" to dir.path)
            run("php", "${server.path}/app/bin/migrate", env = env)
            val token = run("php", "${server.path}/app/bin/lr-auth", "get", "phone", "--scope", "files", env = env).trim()
            val port = ServerSocket(0).use { it.localPort }
            php = ProcessBuilder("php", "-S", "127.0.0.1:$port", "-t", "${server.path}/htdocs", "${server.path}/htdocs/index.php")
                .apply { environment().putAll(env) }
                .redirectErrorStream(true)
                .redirectOutput(File(dir, "php.log"))
                .start()
            repeat(100) {
                if (runCatching { Socket("127.0.0.1", port).close() }.isSuccess) return@repeat
                Thread.sleep(50)
            }
            account = Account.fromPairingLink("linkrot://add?name=phone&server=http%3A%2F%2F127.0.0.1%3A$port&token=$token")
        }

        @AfterClass
        @JvmStatic
        fun stopServer() {
            php?.destroy()
            php?.waitFor()
            if (::dir.isInitialized) dir.deleteRecursively()
        }
    }

    private val api get() = LinkrotApi(account)

    private fun download(url: String): ByteArray {
        val dl = url.replace("/file/", "/dl/")
        return http.newCall(Request.Builder().url(dl).build()).execute().use { it.body.bytes() }
    }

    @Test
    fun uploadsListsChangesAndDeletes() = runBlocking {
        val bytes = Random(7).nextBytes(2_500_000)
        val file = File.createTempFile("upload", ".bin", dir).apply { writeBytes(bytes) }
        val progress = mutableListOf<Long>()

        val result = Uploader(api).upload(file, "holiday photo.jpg", "2d", 3) { sent, _ -> progress += sent }

        assertFalse(result.duplicate)
        assertEquals(3, result.usesLeft)
        assertEquals(listOf(0L, 1_000_000L, 2_000_000L, 2_500_000L), progress)
        val listed = api.files().files.single { it.id == result.id }
        assertEquals("holiday photo.jpg", listed.name)
        assertEquals(result.url, listed.url)

        val changed = api.update(result.id, rmAfter = "1w", unlimitedUses = true)
        assertNull(changed.usesLeft)
        assertTrue(changed.expiresAt!! > listed.expiresAt!!)
        assertArrayEquals(bytes, download(result.url))

        val again = Uploader(api).upload(file, "other name.jpg", null, null)
        assertEquals(Uploader.Result(result.id, result.url, duplicate = true), again)

        api.delete(result.id)
        assertTrue(api.files().files.none { it.id == result.id })
    }

    @Test
    fun theLimitsOfTheHostAndTheScopeOfThePhone() = runBlocking {
        val limits = api.limits()!!
        assertEquals("30d", limits.rmAfter.max)
        assertEquals(5, limits.uses.default)
        assertEquals("files", limits.token?.scope)
        assertEquals("phone", limits.token?.name)

        val settings = Request.Builder().url("${account.server}/api/v1/settings").header("Authorization", "Bearer ${account.token}").build()
        assertEquals(403, http.newCall(settings).execute().use { it.code })

        val tooLong = assertThrows(ApiException::class.java) {
            runBlocking { Uploader(api).upload(File.createTempFile("small", ".txt", dir).apply { writeText("x") }, "x.txt", "1y", null) }
        }
        assertEquals(400, tooLong.status)
    }

    @Test
    fun aRevokedTokenIsUnauthorized() = runBlocking {
        val stranger = LinkrotApi(account.copy(token = "lr_" + "x".repeat(43)))
        val e = assertThrows(ApiException::class.java) { runBlocking { stranger.files() } }
        assertTrue(e.isUnauthorized)
    }
}
