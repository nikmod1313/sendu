package app.sendu.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sendu.data.ItemEntity
import app.sendu.data.MemoryEntity
import app.sendu.data.MemoryStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    vm: HomeViewModel,
    openCamera: () -> Unit,
    openAppSettings: () -> Unit,
    openMemory: (String) -> Unit,
    openSettings: () -> Unit,
    openCameraWithSendu: () -> Unit,
) {
    val context = LocalContext.current
    val live by vm.live.collectAsStateWithLifecycle()
    val items by vm.liveItems.collectAsStateWithLifecycle()
    val memories by vm.memories.collectAsStateWithLifecycle()

    var access by remember { mutableStateOf(Permissions.mediaAccess(context)) }
    var asked by rememberSaveable { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = Permissions.mediaAccess(context)
        asked++
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access = Permissions.mediaAccess(context) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sendu", fontWeight = FontWeight.SemiBold) },
                actions = { TextButton(onClick = openSettings) { Text("Settings") } },
            )
        },
    ) { pad ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (access != MediaAccess.FULL) {
                item(span = { GridItemSpan(3) }) {
                    PermissionCard(access, asked > 1, onGrant = { launcher.launch(Permissions.requestList()) }, openAppSettings)
                }
            }
            if (access == MediaAccess.FULL) {
                item(span = { GridItemSpan(3) }) { CameraSetupCard() }
            }
            val m = live
            if (m != null) {
                item(span = { GridItemSpan(3) }) {
                    LiveCard(m, items, openCamera, onEnd = { vm.end(m.id); openMemory(m.id) })
                }
                items(items, key = { it.id }) { item -> ItemTile(vm, m, item, onRemove = { vm.remove(item.id) }) }
            } else {
                item(span = { GridItemSpan(3) }) {
                    StartCard(
                        vm.defaultName(), enabled = access == MediaAccess.FULL,
                        onOpenCamera = openCameraWithSendu,
                    ) { name -> vm.start(name, openCamera) }
                }
            }
            val past = memories.filter { it.status != MemoryStatus.LIVE }
            if (past.isNotEmpty()) {
                item(span = { GridItemSpan(3) }) {
                    Column(Modifier.padding(top = 24.dp)) {
                        Text("Your memories", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        past.forEach { s ->
                            Row(
                                Modifier.fillMaxWidth().clickable { openMemory(s.id) }.padding(vertical = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(s.name)
                                Text("${s.itemCount} · ${dateLabel(s.createdAtMs)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
            item(span = { GridItemSpan(3) }) { Spacer(Modifier.height(32.dp)) }
        }
    }
}

@Composable
private fun PermissionCard(access: MediaAccess, deniedBefore: Boolean, onGrant: () -> Unit, openSettings: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.padding(16.dp)) {
            if (access == MediaAccess.PARTIAL) {
                Text("Sendu needs access to all photos", fontWeight = FontWeight.SemiBold)
                Text(
                    "With “Select photos”, Android hides new camera shots from Sendu, so nothing would be added to your memory. " +
                        "Choose “Allow all”. Sendu only ever picks up photos you take while a memory is on.",
                    Modifier.padding(top = 6.dp),
                )
            } else {
                Text("Let Sendu see new camera photos", fontWeight = FontWeight.SemiBold)
                Text(
                    "While a memory is on, Sendu adds photos and videos you take with your camera. " +
                        "It never touches older photos, screenshots or other apps' images. Notifications show what's being collected.",
                    Modifier.padding(top = 6.dp),
                )
            }
            Row(Modifier.padding(top = 12.dp)) {
                Button(onClick = onGrant) { Text("Continue") }
                if (deniedBefore) TextButton(onClick = openSettings) { Text("Open settings") }
            }
        }
    }
}

@Composable
private fun StartCard(defaultName: String, enabled: Boolean, onOpenCamera: () -> Unit, onStart: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(defaultName) }
    var startHere by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    if (app.sendu.overlay.OverlayService.canShow(context) && !startHere) {
        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
            Button(onClick = onOpenCamera, enabled = enabled, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Text("Open camera")
            }
            Text(
                "Then swipe up the green Sendu button beside the shutter to pick who it's for.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            TextButton(onClick = { startHere = true }) { Text("Start a memory here instead") }
        }
        return
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
        Text("Name this memory", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = name, onValueChange = { name = it.take(60) }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        Button(onClick = { onStart(name) }, enabled = enabled, modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(52.dp)) {
            Text("Start memory")
        }
        Text(
            "Opens your camera. Photos you take from now on are added, encrypted on this phone.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun LiveCard(m: MemoryEntity, items: List<ItemEntity>, openCamera: () -> Unit, onEnd: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(LiveGreen).semantics { contentDescription = "Live" })
                Spacer(Modifier.width(8.dp))
                Text(m.name, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
            }
            Text(
                "${items.size} item${if (items.size == 1) "" else "s"} · encrypted on this phone",
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
            )
            m.notice?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp)) }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = openCamera) { Text("Open camera") }
                OutlinedButton(onClick = onEnd) { Text("End memory") }
            }
        }
    }
}

@Composable
internal fun ItemTile(vm: HomeViewModel, memory: MemoryEntity, item: ItemEntity, onRemove: () -> Unit) {
    val bmp by produceState<Bitmap?>(null, item.id) { value = vm.thumbnail(memory, item) }
    Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (item.kind == "video") {
            Text(
                item.durationMs?.let { "%d:%02d".format(it / 60000, (it / 1000) % 60) } ?: "Video",
                color = Color.White, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)
                    .background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
            )
        }
        Text(
            item.state, color = Color.White, fontSize = 10.sp,
            modifier = Modifier.align(Alignment.TopStart).padding(4.dp)
                .background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
        )
        TextButton(
            onClick = onRemove,
            modifier = Modifier.align(Alignment.TopEnd).size(40.dp).semantics { contentDescription = "Remove from memory" },
        ) { Text("✕", color = Color.White) }
    }
}

private fun dateLabel(ms: Long) = SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(ms))
