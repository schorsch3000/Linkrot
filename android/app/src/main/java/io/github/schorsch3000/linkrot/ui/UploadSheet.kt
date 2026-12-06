package io.github.schorsch3000.linkrot.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.work.WorkInfo
import io.github.schorsch3000.linkrot.api.Limits
import io.github.schorsch3000.linkrot.model.FileKind
import io.github.schorsch3000.linkrot.model.Lifetime
import io.github.schorsch3000.linkrot.model.Format
import io.github.schorsch3000.linkrot.model.Lifetimes
import io.github.schorsch3000.linkrot.upload.Notifications
import io.github.schorsch3000.linkrot.upload.UploadWorker

/** The content of the upload dialog: choose, then watch it go up, then share the link. */
@Composable
fun UploadSheet(vm: UploadViewModel, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val phase by vm.phase.collectAsState()
    Column(modifier.verticalScroll(rememberScrollState())) {
        when (val p = phase) {
            UploadViewModel.Phase.Choosing -> Choose(vm, onClose)
            is UploadViewModel.Phase.Preparing -> Preparing(p, vm)
            is UploadViewModel.Phase.Running -> Running(vm, onClose)
            is UploadViewModel.Phase.Failed -> {
                Text("Nothing was uploaded", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
                Text(p.message, color = Linkrot.colors.muted, modifier = Modifier.padding(vertical = 12.dp))
                AltButton("Close", onClose, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun ColumnScope.Choose(vm: UploadViewModel, onClose: () -> Unit) {
    val items by vm.items.collectAsState()
    val limits by vm.limits.collectAsState()
    val lifetime by vm.lifetime.collectAsState()
    val uses by vm.uses.collectAsState()
    ChooseContent(items, limits, lifetime, uses, vm::rename, vm::pickLifetime, vm::pickUses, vm::start, onClose)
}

/** The choices before an upload: the name (of one file), how long it lives, how often it may be downloaded. */
@Composable
fun ColumnScope.ChooseContent(
    items: List<UploadViewModel.Item>,
    limits: Limits?,
    lifetime: Lifetime?,
    uses: Int,
    onRename: (Int, String) -> Unit,
    onLifetime: (Lifetime) -> Unit,
    onUses: (Int) -> Unit,
    onStart: () -> Unit,
    onClose: () -> Unit,
) {
    val c = Linkrot.colors

    if (items.size == 1) {
        val item = items[0]
        val kind = FileKind.of(item.name)
        FileIcon(kind, Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = item.name,
            onValueChange = { onRename(0, it) },
            label = { Text("Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        item.size?.let { SizeLine(Format.bytes(it), FileKind.extension(item.name), Modifier.padding(top = 8.dp)) }
    } else {
        Text("${items.size} files", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        for (item in items.take(8)) {
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                FileIcon(FileKind.of(item.name), size = 36.dp)
                Spacer(Modifier.width(10.dp))
                Text(item.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.weight(1f))
                item.size?.let { Text(Format.bytes(it), color = c.muted, fontSize = 14.sp) }
            }
        }
        if (items.size > 8) Text("and ${items.size - 8} more", color = c.muted)
        Text("Each file gets a link of its own.", color = c.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
    }

    Spacer(Modifier.height(20.dp))
    SectionLabel("Rots after")
    Spacer(Modifier.height(6.dp))
    val currentLimits = limits
    if (currentLimits == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
    } else {
        ChoiceChips(Lifetimes.choices(currentLimits), lifetime, { it.label }, onLifetime)
        Spacer(Modifier.height(14.dp))
        SectionLabel("Downloads")
        Spacer(Modifier.height(6.dp))
        val options = (listOf(UploadWorker.UNLIMITED, 1, 2, 3, 5, 10) + listOfNotNull(currentLimits.uses.default, uses)).distinct().sortedWith(compareBy { if (it == 0) Int.MAX_VALUE else it })
        ChoiceChips(options, uses, { if (it == UploadWorker.UNLIMITED) "unlimited" else "$it" }, onUses)
        Text(
            "A convenience for honest people: whoever has the link can copy the file.",
            fontSize = 13.6.sp,
            color = c.muted,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
    Spacer(Modifier.height(20.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AltButton("Cancel", onClose)
        PrimaryButton("Upload", onStart, Modifier.weight(1f), enabled = currentLimits != null && items.isNotEmpty())
    }
}

@Composable
private fun Preparing(p: UploadViewModel.Phase.Preparing, vm: UploadViewModel) {
    val items by vm.items.collectAsState()
    val name = items.getOrNull(p.index)?.name.orEmpty()
    Text("Preparing", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
    Text(
        if (p.count > 1) "$name (${p.index + 1} of ${p.count})" else name,
        color = Linkrot.colors.muted,
        maxLines = 1,
        overflow = TextOverflow.MiddleEllipsis,
        modifier = Modifier.padding(vertical = 8.dp),
    )
    val size = p.size
    if (size != null && size > 0) {
        LinearProgressIndicator(progress = { (p.copied.toFloat() / size).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    Text("Keep this open until the copy is made, then the upload goes on by itself.", fontSize = 13.6.sp, color = Linkrot.colors.muted, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun Running(vm: UploadViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val works by vm.works.collectAsState(initial = emptyList())
    var qr by remember { mutableStateOf<String?>(null) }
    var copiedOnce by rememberSaveable { mutableStateOf(false) }
    val urls = works.mapNotNull { (_, info) -> info?.takeIf { it.state == WorkInfo.State.SUCCEEDED }?.outputData?.getString(UploadWorker.URL) }
    val allDone = works.isNotEmpty() && works.all { it.second?.state?.isFinished == true }

    LaunchedEffect(allDone, urls.size) {
        if (allDone && urls.isNotEmpty() && !copiedOnce) {
            copiedOnce = true
            Notifications.copy(context, urls.joinToString("\n"))
        }
    }

    Text(if (allDone) "Done" else "Uploading", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
    Spacer(Modifier.height(12.dp))
    for ((name, info) in works) {
        UploadRow(name, info, onQr = { qr = it })
        Spacer(Modifier.height(14.dp))
    }
    if (!allDone) {
        Text("You can close this: the upload goes on, a notification has the link when it is done.", fontSize = 13.6.sp, color = Linkrot.colors.muted)
        Spacer(Modifier.height(12.dp))
        AltButton("Close", onClose, Modifier.fillMaxWidth())
    } else {
        if (urls.isNotEmpty()) {
            Text(if (urls.size == 1) "The link is copied." else "The links are copied.", fontSize = 13.6.sp, color = Linkrot.colors.muted)
            Spacer(Modifier.height(12.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AltButton("Close", onClose)
            if (urls.isNotEmpty()) PrimaryButton(if (urls.size == 1) "Share link" else "Share links", { shareText(context, urls.joinToString("\n")) }, Modifier.weight(1f))
        }
    }
    qr?.let { QrDialog(it) { qr = null } }
}

@Composable
fun UploadRow(name: String, info: WorkInfo?, onQr: (String) -> Unit) {
    val c = Linkrot.colors
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        FileIcon(FileKind.of(name), size = 36.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            when (info?.state) {
                WorkInfo.State.SUCCEEDED -> {
                    val url = info.outputData.getString(UploadWorker.URL).orEmpty()
                    if (info.outputData.getBoolean(UploadWorker.DUPLICATE, false)) {
                        Text("It was there already: its own link, its own expiry.", fontSize = 13.6.sp, color = c.muted)
                    }
                    Spacer(Modifier.height(6.dp))
                    CopyBox(url, { Notifications.copy(context, url) })
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        androidx.compose.material3.TextButton({ shareText(context, url) }) { Text("Share", color = c.accent) }
                        androidx.compose.material3.TextButton({ onQr(url) }) { Text("QR code", color = c.accent) }
                    }
                }
                WorkInfo.State.FAILED -> Text(info.outputData.getString(UploadWorker.ERROR) ?: "failed", color = c.danger, fontSize = 14.sp)
                WorkInfo.State.CANCELLED -> Text("cancelled", color = c.muted, fontSize = 14.sp)
                WorkInfo.State.RUNNING -> {
                    val sent = info.progress.getLong(UploadWorker.SENT, 0)
                    val total = info.progress.getLong(UploadWorker.TOTAL, 0)
                    if (total > 0) {
                        LinearProgressIndicator(progress = { sent.toFloat() / total }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                        Text("${Format.bytes(sent)} of ${Format.bytes(total)}", fontSize = 13.6.sp, color = c.muted)
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                    }
                }
                else -> Text(if ((info?.runAttemptCount ?: 0) > 0) "waiting to try again" else "waiting for the network", fontSize = 13.6.sp, color = c.muted)
            }
        }
    }
}

fun shareText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
