package io.github.schorsch3000.linkrot.upload

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.schorsch3000.linkrot.MainActivity
import io.github.schorsch3000.linkrot.R

/** The notifications of uploads: one with progress while it runs, one with the link (copy, share) when it is done. */
object Notifications {
    private const val PROGRESS = "progress"
    private const val DONE = "done"

    fun channels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(PROGRESS, "Running uploads", NotificationManager.IMPORTANCE_LOW))
        manager.createNotificationChannel(NotificationChannel(DONE, "Finished uploads", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun open(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

    fun progress(context: Context, name: String, sent: Long, total: Long, preparing: Boolean): android.app.Notification {
        val percent = if (total > 0) (sent * 100 / total).toInt() else 0
        return NotificationCompat.Builder(context, PROGRESS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(name)
            .setContentText(if (preparing) "Preparing…" else "Uploading, $percent%")
            .setProgress(100, percent, preparing)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open(context))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .build()
    }

    fun done(context: Context, id: Int, name: String, url: String, duplicate: Boolean) {
        val share = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), null)
        val copy = Intent(context, CopyReceiver::class.java).putExtra(CopyReceiver.URL, url).putExtra(CopyReceiver.NOTIFICATION, id)
        val notification = NotificationCompat.Builder(context, DONE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (duplicate) "$name was there already" else "$name is up")
            .setContentText(url)
            .setStyle(NotificationCompat.BigTextStyle().bigText(url))
            .setContentIntent(open(context))
            .setAutoCancel(true)
            .addAction(0, "Copy link", PendingIntent.getBroadcast(context, id, copy, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .addAction(0, "Share link", PendingIntent.getActivity(context, id, share, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .build()
        notify(context, id, notification)
    }

    fun failed(context: Context, id: Int, name: String, message: String) {
        val notification = NotificationCompat.Builder(context, DONE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("$name was not uploaded")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(open(context))
            .setAutoCancel(true)
            .build()
        notify(context, id, notification)
    }

    private fun notify(context: Context, id: Int, notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        NotificationManagerCompat.from(context).notify(id, notification)
    }

    fun copy(context: Context, url: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("linkrot link", url))
        // Android 13 shows its own confirmation of a copy
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
    }
}

/** "Copy link" of the notification. */
class CopyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val url = intent.getStringExtra(URL) ?: return
        Notifications.copy(context, url)
        NotificationManagerCompat.from(context).cancel(intent.getIntExtra(NOTIFICATION, 0))
    }

    companion object {
        const val URL = "url"
        const val NOTIFICATION = "notification"
    }
}
