package io.github.schorsch3000.linkrot.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import io.github.schorsch3000.linkrot.api.Account
import io.github.schorsch3000.linkrot.api.Limits
import io.github.schorsch3000.linkrot.upload.Notifications
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import java.io.IOException

private const val COMMAND = "lr token new phone --qr"

/**
 * Connects the app to a server: the QR code of `lr token new <name> --qr` (scanned here, or opened as a linkrot:// link
 * from elsewhere), or server and token typed in. The token is checked with the server before it is kept.
 */
@Composable
fun ConnectScreen(vm: AppViewModel, pendingLink: String?, onLinkHandled: () -> Unit) {
    val c = Linkrot.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var manual by rememberSaveable { mutableStateOf(false) }
    var server by rememberSaveable { mutableStateOf("") }
    val token = rememberTextFieldState()
    var busy by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var candidate by rememberSaveable(stateSaver = AccountSaver) { mutableStateOf<Account?>(null) }
    var fullScope by rememberSaveable { mutableStateOf(false) }
    var checked by remember { mutableStateOf<Limits?>(null) }

    fun check(account: Account) {
        busy = true
        error = null
        scope.launch {
            try {
                val limits = vm.verify(account)
                if (limits.token?.scope == "full") {
                    candidate = account
                    checked = limits
                    fullScope = true
                } else {
                    vm.connect(account, limits)
                }
            } catch (e: IOException) {
                error = e.message ?: "The server cannot be reached."
            } finally {
                busy = false
            }
        }
    }

    fun fromLink(link: String) {
        try {
            check(Account.fromPairingLink(link))
        } catch (e: IllegalArgumentException) {
            error = e.message
        }
    }

    val scanner = rememberLauncherForActivityResult(ScanContract()) { result -> result.contents?.let(::fromLink) }

    LaunchedEffect(pendingLink) {
        if (pendingLink != null) {
            onLinkHandled()
            fromLink(pendingLink)
        }
    }

    Box(Modifier.fillMaxSize().background(c.bg).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 544.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Brand(Modifier.padding(bottom = 24.dp))
            LinkrotCard(Modifier.fillMaxWidth()) {
                Box(
                    Modifier.align(Alignment.CenterHorizontally).size(72.dp).clip(RoundedCornerShape(18.dp)).background(c.iconBg(150)),
                    contentAlignment = Alignment.Center,
                ) { ChainMark(Modifier.size(width = 42.dp, height = 36.dp)) }
                Text(
                    "Connect this phone",
                    style = androidx.compose.material3.MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp),
                )
                Text(
                    "Share files from any app; the links rot on their own.",
                    color = c.muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp),
                )
                Steps(
                    listOf(
                        {
                            Column {
                                Text("On your computer, make a token for this phone:")
                                Spacer(Modifier.height(6.dp))
                                CopyBox(COMMAND, { Notifications.copy(context, COMMAND) })
                                Text("It can handle files, nothing else.", fontSize = 13.6.sp, color = c.muted, modifier = Modifier.padding(top = 4.dp))
                            }
                        },
                        { Text("Scan the code it shows.") },
                    ),
                )
                Spacer(Modifier.height(20.dp))
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 12.dp))
                error?.let { Text(it, color = c.danger, modifier = Modifier.padding(bottom = 12.dp)) }
                PrimaryButton(
                    "Scan QR code",
                    {
                        scanner.launch(
                            ScanOptions()
                                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                .setPrompt("The code of $COMMAND")
                                .setBeepEnabled(false)
                                .setOrientationLocked(false),
                        )
                    },
                    Modifier.fillMaxWidth(),
                    enabled = !busy,
                )
                Spacer(Modifier.height(10.dp))
                if (!manual) {
                    AltButton("Enter by hand", { manual = true }, Modifier.fillMaxWidth(), enabled = !busy)
                } else {
                    OutlinedTextField(
                        server, { server = it },
                        label = { Text("Server") },
                        placeholder = { Text("files.example.com") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedSecureTextField(
                        state = token,
                        label = { Text("Token") },
                        placeholder = { Text("lr_…") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton(
                        "Connect",
                        {
                            try {
                                check(Account.create(server, token.text.toString(), ""))
                            } catch (e: IllegalArgumentException) {
                                error = e.message
                            }
                        },
                        Modifier.fillMaxWidth(),
                        enabled = !busy && server.isNotBlank() && token.text.isNotBlank(),
                    )
                }
            }
            Text(
                "Or open the linkrot:// link of the code on this phone.",
                fontSize = 13.6.sp,
                color = c.muted,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }

    val pending = candidate
    if (fullScope && pending != null) {
        AlertDialog(
            onDismissRequest = { fullScope = false },
            title = { Text("This token may do everything") },
            text = {
                Text(
                    "Whoever has this phone could also change how your host looks and its pages. A token for files only is " +
                        "safer for a phone: $COMMAND",
                )
            },
            confirmButton = {
                TextButton({
                    fullScope = false
                    scope.launch {
                        busy = true
                        try {
                            vm.connect(pending, checked ?: vm.verify(pending))
                        } catch (e: IOException) {
                            error = e.message
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("Use it anyway") }
            },
            dismissButton = { TextButton({ fullScope = false }) { Text("Cancel") } },
        )
    }
}

/** Keeps the account of the warning across a rotation. */
private val AccountSaver = androidx.compose.runtime.saveable.Saver<Account?, List<String>>(
    save = { it?.let { a -> listOf(a.server, a.token, a.name) } ?: emptyList() },
    restore = { if (it.size == 3) Account(it[0], it[1], it[2]) else null },
)
