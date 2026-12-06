package io.github.schorsch3000.linkrot

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import io.github.schorsch3000.linkrot.data.AccountStore
import io.github.schorsch3000.linkrot.ui.Linkrot
import io.github.schorsch3000.linkrot.ui.LinkrotCard
import io.github.schorsch3000.linkrot.ui.LinkrotTheme
import io.github.schorsch3000.linkrot.ui.PrimaryButton
import io.github.schorsch3000.linkrot.ui.UploadSheet
import io.github.schorsch3000.linkrot.ui.UploadViewModel
import io.github.schorsch3000.linkrot.upload.Staging
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The share target: whatever an app shares (files, photos, text) gets the upload dialog over that app. */
class ShareActivity : ComponentActivity() {
    private val vm: UploadViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val items = items(intent)
        setContent {
            LinkrotTheme {
                val account by AccountStore.get(this).account.collectAsState()
                val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = .55f))
                        .clickable(remember { MutableInteractionSource() }, indication = null) { finish() }
                        .safeDrawingPadding(),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    LinkrotCard(
                        Modifier
                            .widthIn(max = 544.dp)
                            .fillMaxWidth()
                            .padding(12.dp)
                            .clickable(remember { MutableInteractionSource() }, indication = null) {},
                    ) {
                        when {
                            account == null -> {
                                Text("linkrot is not connected yet", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
                                Text(
                                    "Connect it to your server first, with the QR code of lr token new phone --qr.",
                                    color = Linkrot.colors.muted,
                                    modifier = Modifier.padding(vertical = 12.dp),
                                )
                                PrimaryButton("Open linkrot", {
                                    startActivity(Intent(this@ShareActivity, MainActivity::class.java))
                                    finish()
                                }, Modifier.fillMaxWidth())
                            }
                            items.isEmpty() -> {
                                Text("Nothing to upload", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
                                PrimaryButton("Close", { finish() }, Modifier.fillMaxWidth().padding(top = 12.dp))
                            }
                            else -> {
                                LaunchedEffect(Unit) { vm.offer(items) }
                                UploadSheet(vm, onClose = { finish() })
                            }
                        }
                    }
                }
            }
        }
    }

    private fun items(intent: Intent): List<UploadViewModel.Item> {
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        if (uris.isNotEmpty()) {
            return uris.map { uri ->
                val meta = Staging.meta(contentResolver, uri)
                UploadViewModel.Item(uri, null, meta.name, meta.size)
            }
        }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: return emptyList()
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.replace(Regex("[^\\p{L}\\p{N} ._-]+"), "")?.trim()?.take(60)
        val name = (subject?.takeIf { it.isNotEmpty() } ?: "note ${SimpleDateFormat("yyyy-MM-dd HH-mm", Locale.ROOT).format(Date())}") + ".txt"
        return listOf(UploadViewModel.Item(null, text, name, text.toByteArray(Charsets.UTF_8).size.toLong()))
    }
}
