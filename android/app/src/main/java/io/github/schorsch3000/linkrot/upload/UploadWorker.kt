package io.github.schorsch3000.linkrot.upload

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.schorsch3000.linkrot.api.ApiException
import io.github.schorsch3000.linkrot.api.LinkrotApi
import io.github.schorsch3000.linkrot.data.AccountStore
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Uploads one staged file, in the foreground (a notification) so that a large file survives the app going away. A
 * network failure is retried by WorkManager later, which resumes the upload by its hash; what the server refuses is
 * the end, and the copy in the cache goes with it.
 */
class UploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val name = inputData.getString(NAME) ?: "file"
    private val notificationId = inputData.getInt(NOTIFICATION, 1)

    override suspend fun getForegroundInfo(): ForegroundInfo = foreground(0, 0, preparing = true)

    private fun foreground(sent: Long, total: Long, preparing: Boolean): ForegroundInfo {
        val notification = Notifications.progress(applicationContext, name, sent, total, preparing)
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    override suspend fun doWork(): Result {
        val file = File(inputData.getString(PATH) ?: return Result.failure(error("nothing to upload")))
        val account = AccountStore.get(applicationContext).account.value ?: return finalFailure(file, "this phone is not connected to a server")
        if (!file.isFile) return finalFailure(file, "the copy of the file is gone, share it again")
        val api = LinkrotApi(account, userAgent = USER_AGENT)
        try {
            setForeground(foreground(0, file.length(), preparing = false))
        } catch (_: IllegalStateException) {
            // not allowed from the background right now: it runs without, as normal work
        }
        var last = 0L
        return try {
            val result = Uploader(api).upload(
                file,
                name,
                rmAfter = inputData.getString(RM_AFTER),
                uses = inputData.getInt(USES, DEFAULT_USES).takeIf { it > 0 },
                sha256 = inputData.getString(SHA256),
            ) { sent, total ->
                val now = System.currentTimeMillis()
                if (now - last >= 500 || sent == total) {
                    last = now
                    setProgressAsync(workDataOf(SENT to sent, TOTAL to total))
                    try {
                        setForegroundAsync(foreground(sent, total, preparing = false))
                    } catch (_: IllegalStateException) {
                        // running without a foreground service, see above
                    }
                }
            }
            if (!result.duplicate && inputData.getInt(USES, DEFAULT_USES) == UNLIMITED && result.usesLeft != null) {
                // the host has a default number of downloads, which a new upload cannot turn off: changed right after
                api.update(result.id, unlimitedUses = true)
            }
            file.delete()
            Notifications.done(applicationContext, notificationId, name, result.url, result.duplicate)
            Result.success(workDataOf(URL to result.url, ID to result.id, DUPLICATE to result.duplicate))
        } catch (e: ApiException) {
            if (e.isTransient && runAttemptCount < MAX_ATTEMPTS) return Result.retry()
            finalFailure(file, message(e))
        } catch (e: IOException) {
            if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else finalFailure(file, e.message ?: "the connection failed")
        }
    }

    private fun message(e: ApiException): String = when {
        e.isUnauthorized -> "the server does not know the token of this phone any more: connect it again"
        e.code == "too_large" || e.code == "quota_exceeded" -> e.message ?: e.code
        else -> e.message ?: e.code
    }

    private fun finalFailure(file: File, message: String): Result {
        file.delete()
        Notifications.failed(applicationContext, notificationId, name, message)
        return Result.failure(error(message))
    }

    private fun error(message: String): Data = workDataOf(ERROR to message)

    companion object {
        const val TAG = "upload"

        /** The name of the file, as a tag, so that a list of work can show it. */
        const val NAME_TAG = "name:"
        const val USER_AGENT = "linkrot-android"
        private const val PATH = "path"
        const val NAME = "name"
        private const val SHA256 = "sha256"
        private const val RM_AFTER = "rm_after"
        private const val USES = "uses"
        private const val NOTIFICATION = "notification"
        const val SENT = "sent"
        const val TOTAL = "total"
        const val URL = "url"
        const val ID = "id"
        const val DUPLICATE = "duplicate"
        const val ERROR = "error"
        private const val MAX_ATTEMPTS = 6

        /** [enqueue] uses: the default of the host. */
        const val DEFAULT_USES = -1

        /** [enqueue] uses: no limit. */
        const val UNLIMITED = 0

        /** Queues the upload of a staged file and returns the id of the work. */
        fun enqueue(context: Context, staged: Staging.Staged, name: String, rmAfter: String?, uses: Int): UUID {
            val request = OneTimeWorkRequestBuilder<UploadWorker>()
                .setInputData(
                    workDataOf(
                        PATH to staged.file.absolutePath,
                        NAME to name,
                        SHA256 to staged.sha256,
                        RM_AFTER to rmAfter,
                        USES to uses,
                        NOTIFICATION to (staged.sha256.take(7).toLong(16) % Int.MAX_VALUE).toInt(),
                    ),
                )
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag(TAG)
                .addTag("$NAME_TAG$name")
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("upload-${staged.file.name}", ExistingWorkPolicy.KEEP, request)
            return request.id
        }
    }
}
