package app.sendu.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sendu.data.ItemState
import app.sendu.data.MemoryStatus
import app.sendu.share.ShareManager
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One memory: upload progress, share, copy link, review items, delete. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryScreen(vm: HomeViewModel, memoryId: String, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val memory by remember(memoryId) { vm.memory(memoryId) }.collectAsStateWithLifecycle(null)
    val items by remember(memoryId) { vm.items(memoryId) }.collectAsStateWithLifecycle(emptyList())
    val share by vm.share.collectAsStateWithLifecycle()
    val recipients by remember(memoryId) { vm.recipients(memoryId) }.collectAsStateWithLifecycle(emptyList())
    var confirmDelete by remember { mutableStateOf(false) }
    val m = memory ?: return

    val uploaded = items.count { it.state == ItemState.READY }
    val total = items.size

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(m.name, fontWeight = FontWeight.SemiBold) },
                navigationIcon = { TextButton(onClick = onBack) { Text("Back") } },
            )
        },
    ) { pad ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item(span = { GridItemSpan(3) }) {
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text(
                        "${ShareManager.countLabel(items)} · ${SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()).format(Date(m.createdAtMs))}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    when {
                        total == 0 -> Text("No photos in this memory.")
                        uploaded < total -> {
                            Text(if (m.status == MemoryStatus.LIVE) "$uploaded of $total uploaded · the rest go after the buffer delay" else "Uploading $uploaded of $total…")
                            LinearProgressIndicator(progress = { uploaded / total.toFloat() }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                        }
                        else -> Text("All $total uploaded in full quality")
                    }
                    Spacer(Modifier.height(16.dp))
                    if (m.status == MemoryStatus.LIVE) {
                        OutlinedButton(onClick = { vm.end(m.id) }, modifier = Modifier.fillMaxWidth()) { Text("End memory") }
                        Spacer(Modifier.height(8.dp))
                    }
                    Button(
                        onClick = { vm.shareToWhatsApp(m.id) },
                        enabled = total > 0 && share != ShareState.Preparing,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) { Text(if (share == ShareState.Preparing) "Preparing…" else "Share to WhatsApp") }
                    if (total > 0 && uploaded < total) {
                        Text(
                            "Photos still uploading — the link will fill in.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    if (recipients.isNotEmpty()) {
                        Text("For", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp))
                        recipients.forEach { r ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.name)
                                    Text(
                                        if (r.openedAtMs != null) "Chat opened" else "Not sent yet",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                OutlinedButton(onClick = { vm.openChat(r) }) { Text(if (r.openedAtMs != null) "Open again" else "Open chat") }
                            }
                        }
                    }
                    (share as? ShareState.Failed)?.let {
                        Text(it.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
                    }
                    Row(Modifier.padding(top = 8.dp)) {
                        TextButton(onClick = {
                            scope.launch {
                                val link = vm.link(m.id)
                                if (link == null) {
                                    Toast.makeText(context, "Connect to the internet to get the link", Toast.LENGTH_SHORT).show()
                                } else {
                                    context.getSystemService(ClipboardManager::class.java)
                                        .setPrimaryClip(ClipData.newPlainText("Sendu link", link))
                                    Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }) { Text("Copy link") }
                        TextButton(onClick = { confirmDelete = true }) {
                            Text("Delete memory", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            items(items, key = { it.id }) { item -> ItemTile(vm, m, item, onRemove = { vm.remove(item.id) }) }
            item(span = { GridItemSpan(3) }) { Spacer(Modifier.height(32.dp)) }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this memory?") },
            text = { Text("The link stops working for everyone and the photos are removed from Sendu's servers. Photos in your gallery are not touched.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.delete(m.id, onBack) }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
