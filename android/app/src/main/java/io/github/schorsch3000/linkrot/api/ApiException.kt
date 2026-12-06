package io.github.schorsch3000.linkrot.api

import java.io.IOException

/** An error answer of the server: the HTTP status and the stable code of docs/API.md, "Errors". */
class ApiException(
    val status: Int,
    val code: String,
    message: String,
    /** The current offset of an upload (offset_mismatch). */
    val offset: Long? = null,
    /** The existing file of a duplicate. */
    val id: String? = null,
    val url: String? = null,
    /** Seconds to wait (Retry-After), if the server said so. */
    val retryAfter: Long? = null,
) : IOException(message.ifEmpty { "HTTP $status $code" }) {
    val isUnauthorized: Boolean get() = status == 401
    val isForbiddenScope: Boolean get() = code == FORBIDDEN_SCOPE

    /** Worth trying again as it is: the server is busy, or another request holds the upload. */
    val isTransient: Boolean get() = status == 429 || status == 503 || code == LOCKED

    companion object {
        const val DUPLICATE = "duplicate"
        const val OFFSET_MISMATCH = "offset_mismatch"
        const val LOCKED = "locked"
        const val CHUNK_HASH_MISMATCH = "chunk_hash_mismatch"
        const val FILE_HASH_MISMATCH = "file_hash_mismatch"
        const val NOT_FOUND = "not_found"
        const val FORBIDDEN_SCOPE = "forbidden_scope"
    }
}
