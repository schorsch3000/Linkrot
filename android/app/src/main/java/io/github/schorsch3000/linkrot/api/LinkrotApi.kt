package io.github.schorsch3000.linkrot.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** The HTTP API of one server with the token of this device (docs/API.md). Every call runs on the IO dispatcher. */
class LinkrotApi(
    private val account: Account,
    private val http: OkHttpClient = defaultClient,
    private val userAgent: String = "linkrot-android",
) {
    /** The answer to one chunk: more to come at [offset], or the [file] is complete. */
    data class ChunkResult(val offset: Long, val file: RemoteFile?)

    /** GET /limits; null for a server from before it (404). */
    suspend fun limits(): Limits? = try {
        decode<Limits>(call(get("limits")))
    } catch (e: ApiException) {
        if (e.status == 404) null else throw e
    }

    suspend fun files(): FileList = decode(call(get("files")))

    suspend fun file(id: String): RemoteFile = decode(call(get("files/$id")))

    /**
     * PATCH /files/{id}: [rmAfter] counts from now, [uses] is the number of downloads left. Only what is set changes;
     * [unlimitedUses] sets uses to null.
     */
    suspend fun update(id: String, rmAfter: String? = null, uses: Int? = null, unlimitedUses: Boolean = false, name: String? = null): RemoteFile {
        val body = buildJsonObject {
            if (name != null) put("name", name)
            if (rmAfter != null) put("rm_after", rmAfter)
            if (unlimitedUses) put("uses", JsonNull) else if (uses != null) put("uses", uses)
        }
        return decode(call(request("files/$id").patch(body.toString().toRequestBody(JSON))))
    }

    suspend fun delete(id: String) {
        call(request("files/$id").delete())
    }

    /** POST /files: a new upload, or the resume of the one with the same sha256. A finished one is [ApiException.DUPLICATE]. */
    suspend fun create(name: String, size: Long, sha256: String, rmAfter: String?, uses: Int?): RemoteFile {
        val body = buildJsonObject {
            put("name", name)
            put("size", size)
            put("sha256", sha256)
            if (rmAfter != null) put("rm_after", rmAfter)
            if (uses != null) put("uses", uses)
        }
        return decode(call(request("files").post(body.toString().toRequestBody(JSON))))
    }

    /** PATCH /files/{id}/content: [length] bytes of [data] at [offset], followed by their sha256. */
    suspend fun chunk(id: String, offset: Long, data: ByteArray, length: Int): ChunkResult {
        val digest = MessageDigest.getInstance("SHA-256").apply { update(data, 0, length) }.digest()
        val body = ByteArray(length + digest.size).also {
            System.arraycopy(data, 0, it, 0, length)
            System.arraycopy(digest, 0, it, length, digest.size)
        }
        val text = call(
            request("files/$id/content")
                .header("Upload-Offset", offset.toString())
                .patch(body.toRequestBody(OFFSET_STREAM)),
        )
        val json = decode<JsonObject>(text)
        if (json.containsKey("status")) {
            val file = decode<RemoteFile>(text)
            // only the last chunk answers with the file, and then it is ready
            return if (file.isReady) ChunkResult(file.offset, file) else ChunkResult(file.offset, null)
        }
        val next = (json["offset"] as? JsonPrimitive)?.longOrNull ?: throw IOException("the server answered a chunk without an offset")
        return ChunkResult(next, null)
    }

    /** A 2xx answer that is no JSON of the expected shape is a broken answer (a cut connection), not a bug here. */
    private inline fun <reified T> decode(text: String): T = try {
        ApiJson.decodeFromString<T>(text)
    } catch (e: SerializationException) {
        throw IOException("the server sent an answer that cannot be read", e)
    } catch (e: IllegalArgumentException) {
        throw IOException("the server sent an answer that cannot be read", e)
    }

    private fun url(path: String): HttpUrl = "${account.server}/api/v1/$path".toHttpUrl()

    private fun request(path: String): Request.Builder = Request.Builder()
        .url(url(path))
        .header("Authorization", "Bearer ${account.token}")
        .header("User-Agent", userAgent)
        .header("Accept", "application/json")

    private fun get(path: String): Request.Builder = request(path).get()

    /** Runs the request and returns the body of a 2xx answer; anything else is an [ApiException]. */
    private suspend fun call(builder: Request.Builder): String = withContext(Dispatchers.IO) {
        http.newCall(builder.build()).execute().use { response ->
            val text = response.body.string()
            if (!response.isSuccessful) throw error(response, text)
            text
        }
    }

    private fun error(response: Response, text: String): ApiException {
        val retryAfter = response.header("Retry-After")?.trim()?.toLongOrNull()
        val detail = try {
            ApiJson.decodeFromString<ErrorBody>(text).error
        } catch (_: Exception) {
            null
        }
        return ApiException(
            status = response.code,
            code = detail?.code ?: "http_${response.code}",
            message = detail?.message ?: "the server answered ${response.code}",
            offset = detail?.offset,
            id = detail?.id,
            url = detail?.url,
            retryAfter = retryAfter,
        )
    }

    companion object {
        private val JSON = "application/json".toMediaType()
        private val OFFSET_STREAM = "application/offset+octet-stream".toMediaType()

        /** Generous for a chunk of 32 MiB on a slow mobile line, still ends a connection that stands still. */
        val defaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(2, TimeUnit.MINUTES)
                .writeTimeout(2, TimeUnit.MINUTES)
                .build()
        }
    }
}
