package io.github.schorsch3000.linkrot.upload

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import io.github.schorsch3000.linkrot.upload.Uploader.Companion.toHex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

/**
 * Shared files arrive as content:// URIs whose permission ends with the activity that got them, and some can be read
 * only once. So each one is copied into the cache first, hashed on the way: the upload then knows size and sha256,
 * can resume after the app was killed, and the copy is removed when it is done.
 */
object Staging {
    data class Staged(val file: File, val name: String, val size: Long, val sha256: String)

    /** The name and size a provider tells, without reading the content; size null if it does not know. */
    data class Meta(val name: String, val size: Long?)

    fun dir(context: Context): File = File(context.cacheDir, "uploads").apply { mkdirs() }

    fun meta(resolver: ContentResolver, uri: Uri): Meta {
        var name: String? = null
        var size: Long? = null
        if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 && !c.isNull(it) }?.let { name = c.getString(it) }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let { size = c.getLong(it) }
                }
            }
        }
        return Meta(name?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "file", size)
    }

    /** Copies [uri] into the cache. [progress] gets the bytes copied so far. */
    suspend fun stage(context: Context, uri: Uri, name: String, progress: (Long) -> Unit = {}): Staged = withContext(Dispatchers.IO) {
        val target = File(dir(context), UUID.randomUUID().toString())
        val digest = MessageDigest.getInstance("SHA-256")
        var copied = 0L
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("cannot read $name")
            input.use { source ->
                target.outputStream().use { sink ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        ensureActive()
                        val n = source.read(buffer)
                        if (n < 0) break
                        sink.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        copied += n
                        progress(copied)
                    }
                }
            }
        } catch (e: Throwable) {
            target.delete()
            throw e
        }
        Staged(target, name, copied, digest.digest().toHex())
    }

    /** A text shared as text, not as a file: it becomes a .txt file. */
    suspend fun stageText(context: Context, text: String, name: String): Staged = withContext(Dispatchers.IO) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val target = File(dir(context), UUID.randomUUID().toString())
        target.writeBytes(bytes)
        Staged(target, name, bytes.size.toLong(), MessageDigest.getInstance("SHA-256").digest(bytes).toHex())
    }

    /** Copies older than a day belong to uploads that will not come back. */
    fun sweep(context: Context, now: Long = System.currentTimeMillis()) {
        dir(context).listFiles()?.filter { now - it.lastModified() > 24 * 3600 * 1000L }?.forEach { it.delete() }
    }
}
