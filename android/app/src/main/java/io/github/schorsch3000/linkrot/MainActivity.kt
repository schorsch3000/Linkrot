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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.schorsch3000.linkrot.ui.AppViewModel
import io.github.schorsch3000.linkrot.ui.ConnectScreen
import io.github.schorsch3000.linkrot.ui.FilesScreen
import io.github.schorsch3000.linkrot.ui.LinkrotTheme

/** The list of files, or connecting to a server first. Also opens linkrot://add links (the QR code of the CLI). */
class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private var pendingLink by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) pendingLink = linkOf(intent)
        setContent {
            LinkrotTheme { App() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        linkOf(intent)?.let { pendingLink = it }
    }

    private fun linkOf(intent: Intent?): String? = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data?.takeIf { it.scheme == "linkrot" }?.toString()

    @Composable
    private fun App() {
        val account by vm.account.collectAsState()
        val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) upload(uris)
        }
        val current = account
        val link = pendingLink
        if (current == null || link != null) {
            ConnectScreen(vm, link, onLinkHandled = { pendingLink = null })
        } else {
            FilesScreen(vm, current, onUpload = {
                if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                picker.launch(arrayOf("*/*"))
            })
        }
    }

    /** Files picked in the app go through the same dialog as shared ones. */
    private fun upload(uris: List<Uri>) {
        val intent = Intent(this, ShareActivity::class.java)
            .setAction(Intent.ACTION_SEND_MULTIPLE)
            .setType("*/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(intent)
    }
}
