package io.github.schorsch3000.linkrot.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.work.WorkInfo
import io.github.schorsch3000.linkrot.api.Account
import io.github.schorsch3000.linkrot.api.Limits
import io.github.schorsch3000.linkrot.api.RemoteFile
import io.github.schorsch3000.linkrot.model.FileKind
import io.github.schorsch3000.linkrot.model.Format
import io.github.schorsch3000.linkrot.model.Lifetime
import io.github.schorsch3000.linkrot.model.Lifetimes
import io.github.schorsch3000.linkrot.upload.Notifications
import io.github.schorsch3000.linkrot.upload.UploadWorker

/** The files on the server, newest first, with the running uploads above them. */
@Composable
fun FilesScreen(vm: AppViewModel, account: Account, onUpload: () -> Unit) {
    val state by vm.files.collectAsState()
    val limits by vm.limits.collectAsState()
    val message by vm.message.collectAsState()
    val uploads by vm.uploads.collectAsState(initial = emptyList())
    LaunchedEffect(account) { vm.refresh() }
    // a finished upload belongs in the list
    val finished = uploads.count { it.state == WorkInfo.State.SUCCEEDED }
    LaunchedEffect(finished) { if (finished > 0) vm.refresh() }
    FilesContent(
        account = account,
        state = state,
        limits = limits,
        uploads = uploads,
        message = message,
        actions = FilesActions(
            refresh = vm::refresh,
            messageShown = vm::messageShown,
            change = vm::change,
            delete = vm::delete,
            disconnect = vm::disconnect,
            upload = onUpload,
        ),
    )
}

/** What the list can do. */
class FilesActions(
    val refresh: () -> Unit,
    val messageShown: () -> Unit,
    val change: (RemoteFile, String?, Int?, Boolean) -> Unit,
    val delete: (RemoteFile) -> Unit,
    val disconnect: () -> Unit,
    val upload: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesContent(
    account: Account,
    state: AppViewModel.FilesState,
    limits: Limits?,
    uploads: List<WorkInfo>,
    message: String?,
    actions: FilesActions,
    now: Long = System.currentTimeMillis() / 1000,
    initiallySelected: RemoteFile? = null,
) {
    val c = Linkrot.colors
    val snackbar = remember { SnackbarHostState() }
    var selected by remember { mutableStateOf(initiallySelected) }
    var menu by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            actions.messageShown()
        }
    }

    Scaffold(
        containerColor = c.bg,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = actions.upload, containerColor = c.accent, contentColor = c.accentFg, shape = RoundedCornerShape(14.dp)) {
                Text("Upload", fontWeight = FontWeight.SemiBold)
            }
        },
    ) { padding ->
        PullToRefreshBox(isRefreshing = state.loading, onRefresh = actions.refresh, modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item {
                    Box(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
                        Brand(Modifier.align(Alignment.Center))
                        Box(Modifier.align(Alignment.CenterEnd)) {
                            IconButton({ menu = true }) { Text("⋮", fontSize = 22.sp, color = c.muted) }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem(text = { Text("Connected as ${account.name.ifEmpty { "this phone" }}", color = c.muted) }, onClick = {}, enabled = false)
                                DropdownMenuItem(text = { Text(account.server, color = c.muted) }, onClick = {}, enabled = false)
                                DropdownMenuItem(text = { Text("Disconnect") }, onClick = {
                                    menu = false
                                    confirmDisconnect = true
                                })
                            }
                        }
                    }
                }
                val running = uploads.filter { !it.state.isFinished }
                if (running.isNotEmpty()) {
                    items(running, key = { it.id }) { info ->
                        LinkrotCard(Modifier.widthIn(max = 544.dp).fillMaxWidth(), padding = PaddingValues(16.dp)) {
                            UploadRow(info.tags.firstOrNull { it.startsWith(UploadWorker.NAME_TAG) }?.removePrefix(UploadWorker.NAME_TAG) ?: "Upload", info) {}
                        }
                    }
                }
                when {
                    state.unauthorized -> item { Problem("This phone is not connected any more", "The server does not know its token: it was revoked. Connect again with a new one.", "Connect again", actions.disconnect) }
                    state.error != null && state.files.isEmpty() -> item { Problem("No files", state.error, "Try again", actions.refresh) }
                    state.loaded && state.files.isEmpty() && running.isEmpty() -> item { Empty() }
                }
                items(state.files, key = { it.id }) { file ->
                    FileRow(file, now, Modifier.widthIn(max = 544.dp).fillMaxWidth()) { selected = file }
                }
                state.quota?.let { quota ->
                    item {
                        Text("Quota: ${Format.quota(quota)}", fontSize = 14.sp, color = c.muted, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
    }

    selected?.let { file ->
        val sheet = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
        ModalBottomSheet(onDismissRequest = { selected = null }, sheetState = sheet, containerColor = c.card) {
            FileSheet(
                file = state.files.firstOrNull { it.id == file.id } ?: file,
                limits = limits ?: Limits.Unknown,
                now = now,
                onChange = { lifetime, uses, unlimited -> actions.change(file, lifetime, uses, unlimited) },
                onDelete = {
                    actions.delete(file)
                    selected = null
                },
            )
        }
    }
    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text("Disconnect this phone?") },
            text = { Text("The app forgets the token. The token itself keeps working until you revoke it: lr token rm ${account.name.ifEmpty { "<name>" }}") },
            confirmButton = {
                TextButton({
                    confirmDisconnect = false
                    actions.disconnect()
                }) { Text("Disconnect", color = c.danger) }
            },
            dismissButton = { TextButton({ confirmDisconnect = false }) { Text("Keep") } },
        )
    }
}

@Composable
private fun FileRow(file: RemoteFile, now: Long, modifier: Modifier, onClick: () -> Unit) {
    val c = Linkrot.colors
    LinkrotCard(modifier.clickable(onClick = onClick), padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FileIcon(FileKind.of(file.name), size = 48.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(file.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                Text(metaLine(file, now), fontSize = 14.sp, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (!file.isReady && (file.size ?: 0) > 0) {
            LinearProgressIndicator(progress = { file.offset.toFloat() / (file.size ?: 1) }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
        }
    }
}

private fun metaLine(file: RemoteFile, now: Long): String {
    val parts = mutableListOf<String>()
    file.size?.let { parts += Format.bytes(it) }
    if (!file.isReady) {
        val size = file.size
        parts += if (size != null && size > 0) "uploading ${file.offset * 100 / size}%" else "uploading"
    } else {
        file.expiresAt?.let { parts += "rots in ${Format.remaining(it, now)}" }
        parts += when (val uses = file.usesLeft) {
            null -> "no download limit"
            1 -> "1 download left"
            else -> "$uses downloads left"
        }
    }
    return parts.joinToString(" · ")
}

@Composable
private fun Empty() {
    LinkrotCard(Modifier.widthIn(max = 544.dp).fillMaxWidth()) {
        FileIcon(FileKind.Generic, Modifier.align(Alignment.CenterHorizontally))
        Text("Nothing here.", style = androidx.compose.material3.MaterialTheme.typography.titleLarge, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 16.dp, bottom = 4.dp))
        Text(
            "Share a file to linkrot from any app, or tap Upload. Its link rots on its own.",
            color = Linkrot.colors.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Problem(title: String, text: String, action: String, onAction: () -> Unit) {
    LinkrotCard(Modifier.widthIn(max = 544.dp).fillMaxWidth()) {
        Text(title, style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
        Text(text, color = Linkrot.colors.muted, modifier = Modifier.padding(vertical = 10.dp))
        PrimaryButton(action, onAction, Modifier.fillMaxWidth())
    }
}

/** One file: what the download page shows, the link, and what can be changed. */
@Composable
private fun FileSheet(file: RemoteFile, limits: Limits, now: Long, onChange: (String?, Int?, Boolean) -> Unit, onDelete: () -> Unit) {
    val c = Linkrot.colors
    val context = LocalContext.current
    var qr by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val lifetimes = remember(limits) { Lifetimes.choices(limits) }
    var lifetime by remember(file.id) { mutableStateOf<Lifetime?>(null) }
    var uses by remember(file.id) { mutableStateOf<Int?>(null) }
    val url = file.url

    Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FileIcon(FileKind.of(file.name))
        Text(file.name, fontSize = 21.6.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
        file.size?.let { SizeLine(Format.bytes(it), FileKind.extension(file.name)) }
        Text(metaLine(file, now).substringAfter(" · ", ""), color = c.muted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(20.dp))
        if (url != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton("Open", { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }, Modifier.weight(1f))
                AltButton("QR code", { qr = true })
            }
            Spacer(Modifier.height(16.dp))
            CopyBox(url, { Notifications.copy(context, url) })
            TextButton({ shareText(context, url) }, Modifier.align(Alignment.Start)) { Text("Share link", color = c.accent) }
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = c.line)
        Spacer(Modifier.height(16.dp))
        Column(Modifier.fillMaxWidth()) {
            SectionLabel("Rots after, from now")
            Spacer(Modifier.height(6.dp))
            ChoiceChips(lifetimes, lifetime, { it.label }, { lifetime = if (lifetime == it) null else it })
            Spacer(Modifier.height(12.dp))
            SectionLabel("Downloads left")
            Spacer(Modifier.height(6.dp))
            val options = (listOf(UploadWorker.UNLIMITED, 1, 2, 3, 5, 10) + listOfNotNull(file.usesLeft)).distinct().sortedWith(compareBy { if (it == 0) Int.MAX_VALUE else it })
            ChoiceChips(options, uses ?: (file.usesLeft ?: UploadWorker.UNLIMITED), { if (it == UploadWorker.UNLIMITED) "unlimited" else "$it" }, { uses = it })
            Spacer(Modifier.height(16.dp))
            val usesChanged = uses != null && uses != (file.usesLeft ?: UploadWorker.UNLIMITED)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AltButton("Delete", { confirmDelete = true }, color = c.danger)
                PrimaryButton(
                    "Save",
                    {
                        val u = uses
                        onChange(lifetime?.value, u?.takeIf { usesChanged && it > 0 }, usesChanged && u == UploadWorker.UNLIMITED)
                        lifetime = null
                        uses = null
                    },
                    Modifier.weight(1f),
                    enabled = lifetime != null || usesChanged,
                )
            }
        }
    }
    if (qr && url != null) QrDialog(url) { qr = false }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${file.name}?") },
            text = { Text("The link stops working at once and the file is gone from the server.") },
            confirmButton = {
                TextButton({
                    confirmDelete = false
                    onDelete()
                }) { Text("Delete", color = c.danger) }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Keep") } },
        )
    }
}
