package io.github.schorsch3000.linkrot.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The JSON of the server: unknown members are fine (newer servers), missing optional ones are null. */
val ApiJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

/** A file as the server describes it (docs/API.md, "File object"). */
@Serializable
data class RemoteFile(
    val id: String,
    val name: String,
    val size: Long? = null,
    val sha256: String? = null,
    val status: String,
    val offset: Long = 0,
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("completed_at") val completedAt: Long? = null,
    @SerialName("expires_at") val expiresAt: Long? = null,
    @SerialName("uses_left") val usesLeft: Int? = null,
    val url: String? = null,
    @SerialName("chunk_size") val chunkSize: Long? = null,
) {
    val isReady: Boolean get() = status == "ready"
}

@Serializable
data class Quota(val used: Long, val limit: Long? = null)

@Serializable
data class FileList(val files: List<RemoteFile>, val quota: Quota? = null)

@Serializable
data class RmAfterLimits(
    val default: String,
    @SerialName("default_seconds") val defaultSeconds: Long,
    val max: String,
    @SerialName("max_seconds") val maxSeconds: Long,
)

@Serializable
data class UsesLimits(val default: Int? = null)

@Serializable
data class TokenInfo(val name: String? = null, val scope: String? = null)

/** What the host allows (GET /limits). */
@Serializable
data class Limits(
    @SerialName("rm_after") val rmAfter: RmAfterLimits,
    val uses: UsesLimits = UsesLimits(),
    @SerialName("max_file_size") val maxFileSize: Long? = null,
    val quota: Long? = null,
    @SerialName("chunk_size") val chunkSize: Long? = null,
    val token: TokenInfo? = null,
) {
    companion object {
        /** For a server from before /limits: its defaults, and the cap is found out by asking. */
        val Unknown = Limits(RmAfterLimits("1w", 7 * 86400L, "1y", 365 * 86400L))
    }
}

@Serializable
internal data class ErrorBody(val error: ErrorDetail)

@Serializable
internal data class ErrorDetail(
    val code: String,
    val message: String = "",
    val offset: Long? = null,
    val id: String? = null,
    val url: String? = null,
)
