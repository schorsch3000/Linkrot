package io.github.schorsch3000.linkrot.upload

import io.github.schorsch3000.linkrot.api.ApiException
import io.github.schorsch3000.linkrot.api.LinkrotApi
import kotlinx.coroutines.delay
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.math.min

/**
 * Sends one file with the chunked protocol of docs/API.md: create (or resume, by sha256), chunks each with its own
 * sha256, and the server checks the whole file at the end. A lost connection costs one chunk: the offset is asked for
 * and the upload goes on. What cannot be repaired here is thrown; the caller (a worker) may start over later, which
 * resumes again by the hash.
 */
class Uploader(
    private val api: LinkrotApi,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    /**
     * The link of the file; [duplicate] if the server had the same bytes already (its link, its own expiry). [usesLeft]
     * is what the server set (null: unlimited), unknown for a duplicate.
     */
    data class Result(val id: String, val url: String, val duplicate: Boolean, val usesLeft: Int? = null)

    fun interface Progress {
        fun report(sent: Long, total: Long)
    }

    suspend fun upload(file: File, name: String, rmAfter: String?, uses: Int?, sha256: String? = null, progress: Progress = Progress { _, _ -> }): Result {
        val size = file.length()
        val hash = sha256 ?: sha256Hex(file)
        val created = try {
            api.create(name, size, hash, rmAfter, uses)
        } catch (e: ApiException) {
            if (e.code == ApiException.DUPLICATE && e.url != null) return Result(e.id.orEmpty(), e.url, duplicate = true)
            throw e
        }
        if (created.isReady) return Result(created.id, created.url ?: throw IOException("the server sent no link"), duplicate = false, created.usesLeft)

        val chunkSize = (created.chunkSize ?: DEFAULT_CHUNK_SIZE).coerceIn(1, MAX_CHUNK_SIZE.toLong()).toInt()
        val buffer = ByteArray(min(chunkSize.toLong(), size).toInt().coerceAtLeast(1))
        var offset = created.offset
        var failures = 0
        RandomAccessFile(file, "r").use { input ->
            while (true) {
                if (offset < 0 || offset > size) throw IOException("the server is at byte $offset of a file of $size")
                progress.report(offset, size)
                val length = min(chunkSize.toLong(), size - offset).toInt()
                input.seek(offset)
                input.readFully(buffer, 0, length)
                try {
                    val answer = api.chunk(created.id, offset, buffer, length)
                    if (answer.file != null) {
                        progress.report(size, size)
                        return Result(answer.file.id, answer.file.url ?: throw IOException("the server sent no link"), duplicate = false, answer.file.usesLeft)
                    }
                    if (answer.offset <= offset) {
                        failures = fail(failures, IOException("the server did not move on from byte $offset"))
                    } else {
                        failures = 0
                    }
                    offset = answer.offset
                } catch (e: ApiException) {
                    when {
                        e.code == ApiException.OFFSET_MISMATCH && e.offset != null -> {
                            failures = fail(failures, e)
                            offset = e.offset
                        }
                        e.code == ApiException.CHUNK_HASH_MISMATCH || e.isTransient -> {
                            failures = fail(failures, e)
                            pause((e.retryAfter ?: 0L).coerceIn(1, 60) * 1000)
                        }
                        else -> throw e
                    }
                } catch (e: IOException) {
                    failures = fail(failures, e)
                    pause(backoff(failures))
                    offset = try {
                        api.file(created.id).offset
                    } catch (e2: ApiException) {
                        throw e2 // the upload is gone, or the token: nothing to resume here
                    } catch (_: IOException) {
                        offset // still offline: the same chunk once more
                    }
                }
            }
        }
    }

    private fun fail(failures: Int, cause: IOException): Int {
        if (failures + 1 >= MAX_FAILURES) throw cause
        return failures + 1
    }

    companion object {
        const val DEFAULT_CHUNK_SIZE = 32L * 1024 * 1024
        const val MAX_CHUNK_SIZE = 100_000_000
        const val MAX_FAILURES = 8

        /** 1, 2, 4 ... seconds, at most a minute. */
        fun backoff(failures: Int): Long = min(60_000L, 1000L shl (failures - 1).coerceIn(0, 6))

        fun sha256Hex(file: File): String = file.inputStream().use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
            digest.digest().toHex()
        }

        fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
    }
}
