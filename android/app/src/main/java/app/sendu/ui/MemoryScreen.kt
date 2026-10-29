package app.sendu.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import app.sendu.R
import app.sendu.ui.design.DashedRule
import app.sendu.ui.design.Engraving
import app.sendu.ui.design.InkProgress
import app.sendu.ui.design.GhostButton
import app.sendu.ui.design.InkButton
import app.sendu.ui.design.Label
import app.sendu.ui.design.MarginLink
import app.sendu.ui.design.Palette
import app.sendu.ui.design.PaperBackground
import app.sendu.ui.design.SectionHeader
import app.sendu.ui.design.TornEdgeShape
import app.sendu.ui.design.Type
import app.sendu.ui.design.WashSurface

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

    PaperBackground {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(3) }) {
                Column(Modifier.padding(top = 4.dp)) {
                    MarginLink("← back", onBack)
                    Text(m.name.uppercase(), style = Type.Title, color = Palette.Ink)
                    Text(
                        SimpleDateFormat("EEEE, d MMMM · HH:mm", Locale.getDefault()).format(Date(m.createdAtMs)),
                        style = Type.ScriptSmall, color = Palette.SlateDeep,
                    )
                    Spacer(Modifier.height(18.dp))
                    Label(ShareManager.countLabel(items))
                    Spacer(Modifier.height(8.dp))
                    when {
                        total == 0 -> Text("No photographs in this memory.", style = Type.Body, color = Palette.InkSoft)
                        else -> {
                            InkProgress(uploaded / total.toFloat())
                            Text(
                                when {
                                    uploaded == total -> "all $total sent in full quality"
                                    m.status == MemoryStatus.LIVE -> "$uploaded of $total sent · the rest after a short wait"
                                    else -> "sending $uploaded of $total…"
                                },
                                style = Type.ScriptSmall, color = Palette.SlateDeep, modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    // The send-off card
                    WashSurface(Modifier.fillMaxWidth(), shape = TornEdgeShape(seed = 4)) {
                        Engraving(R.drawable.eng_pigeons, Modifier.align(Alignment.TopEnd).size(width = 170.dp, height = 135.dp).offset(x = 22.dp, y = (-4).dp), alpha = 0.9f)
                        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 30.dp)) {
                            Label("Send it", color = Palette.Cream.copy(alpha = .85f))
                            Text("BY WHATSAPP", style = Type.Heading, color = Palette.Cream, modifier = Modifier.padding(top = 2.dp))
                            Text(
                                if (total > 0 && uploaded < total) "photos still on their way,\nthe link fills in by itself" else "one link, every photo,\nin full quality",
                                style = Type.ScriptSmall, color = Palette.Cream, modifier = Modifier.padding(top = 2.dp),
                            )
                            Spacer(Modifier.height(16.dp))
                            if (m.status == MemoryStatus.LIVE) {
                                GhostButton("End memory", { vm.end(m.id) }, Modifier.fillMaxWidth(), color = Palette.Cream)
                                Spacer(Modifier.height(10.dp))
                            }
                            InkButton(
                                if (share == ShareState.Preparing) "Preparing…" else "Share to WhatsApp",
                                { vm.shareToWhatsApp(m.id) }, Modifier.fillMaxWidth(),
                                enabled = total > 0 && share != ShareState.Preparing, container = Palette.Vermilion,
                            )
                        }
                    }
                    (share as? ShareState.Failed)?.let {
                        Text(it.message, style = Type.BodySmall, color = Palette.Vermilion, modifier = Modifier.padding(top = 8.dp))
                    }
                    if (recipients.isNotEmpty()) {
                        Spacer(Modifier.height(22.dp))
                        Text("To,", style = Type.Script, color = Palette.SlateDeep)
                        recipients.forEach { r ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.name.uppercase(), style = Type.Small, color = Palette.Ink)
                                    Text(
                                        if (r.openedAtMs != null) "chat opened" else "not sent yet",
                                        style = Type.BodySmall, color = Palette.InkSoft,
                                    )
                                }
                                GhostButton(if (r.openedAtMs != null) "Again" else "Open chat", { vm.openChat(r) })
                            }
                            DashedRule()
                        }
                    }
                    Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                        MarginLink("copy link", {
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
                        })
                        MarginLink("delete memory", { confirmDelete = true }, color = Palette.Vermilion)
                    }
                    Spacer(Modifier.height(10.dp))
                    if (items.isNotEmpty()) SectionHeader("The photographs")
                }
            }
            items(items, key = { it.id }) { item -> ItemTile(vm, m, item, onRemove = { vm.remove(item.id) }) }
            item(span = { GridItemSpan(3) }) { Spacer(Modifier.height(40.dp)) }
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
