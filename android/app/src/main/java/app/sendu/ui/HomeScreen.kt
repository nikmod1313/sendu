package app.sendu.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sendu.R
import app.sendu.data.ItemEntity
import app.sendu.data.ItemState
import app.sendu.data.MemoryEntity
import app.sendu.data.MemoryStatus
import app.sendu.data.MemorySummary
import app.sendu.overlay.OverlayService
import app.sendu.ui.design.Engraving
import app.sendu.ui.design.GhostButton
import app.sendu.ui.design.InkButton
import app.sendu.ui.design.InkField
import app.sendu.ui.design.Label
import app.sendu.ui.design.MarginLink
import app.sendu.ui.design.Palette
import app.sendu.ui.design.PaperBackground
import app.sendu.ui.design.Rule
import app.sendu.ui.design.SectionHeader
import app.sendu.ui.design.StampShape
import app.sendu.ui.design.TornEdgeShape
import app.sendu.ui.design.Type
import app.sendu.ui.design.WashSurface
import app.sendu.ui.design.WaxSeal
import app.sendu.ui.design.handPlaced
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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

    PaperBackground {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(3) }) { Masthead(openSettings) }
            if (access != MediaAccess.FULL) {
                item(span = { GridItemSpan(3) }) {
                    PermissionCard(access, asked > 1, onGrant = { launcher.launch(Permissions.requestList()) }, openAppSettings)
                }
            } else {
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
            item(span = { GridItemSpan(3) }) {
                Column(Modifier.padding(top = 18.dp)) {
                    SectionHeader("Your memories", "kept & sent")
                    if (past.isEmpty()) {
                        EmptyShelf()
                    } else {
                        past.forEach { s -> MemoryRow(s) { openMemory(s.id) } }
                    }
                }
            }
            item(span = { GridItemSpan(3) }) { Spacer(Modifier.height(40.dp)) }
        }
    }
}

/** The cover: a huge condensed title with a handwritten line laid across it, like the moodboard's first plate. */
@Composable
private fun Masthead(openSettings: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp)) {
        Engraving(R.drawable.eng_rose, Modifier.align(Alignment.TopEnd).size(150.dp).offset(x = 24.dp, y = (-6).dp), alpha = 0.22f)
        Column {
            Row(verticalAlignment = Alignment.Top) {
                Text("SENDU", style = Type.Hero, color = Palette.Ink, modifier = Modifier.weight(1f))
                MarginLink("settings", openSettings, Modifier.padding(top = 8.dp))
            }
            Text(
                "moments, sent whole",
                style = Type.Script, color = Palette.SlateDeep,
                modifier = Modifier.offset(x = 64.dp, y = (-14).dp),
            )
        }
    }
}

@Composable
private fun PermissionCard(access: MediaAccess, deniedBefore: Boolean, onGrant: () -> Unit, openSettings: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().border(1.dp, Palette.InkFaint).padding(18.dp),
    ) {
        Label(if (access == MediaAccess.PARTIAL) "One more step" else "Before we begin")
        Spacer(Modifier.height(6.dp))
        if (access == MediaAccess.PARTIAL) {
            Text("ALLOW ALL PHOTOS", style = Type.Heading, color = Palette.Ink)
            Text(
                "With “Select photos”, Android hides new camera shots from Sendu, so nothing would be added to your memory. " +
                    "Choose “Allow all”. Sendu only ever picks up photos you take while a memory is on.",
                style = Type.Body, color = Palette.InkSoft, modifier = Modifier.padding(top = 6.dp),
            )
        } else {
            Text("LET SENDU SEE NEW PHOTOS", style = Type.Heading, color = Palette.Ink)
            Text(
                "While a memory is on, Sendu adds the photos and videos you take with your camera. " +
                    "It never touches older photos, screenshots or other apps' images.",
                style = Type.Body, color = Palette.InkSoft, modifier = Modifier.padding(top = 6.dp),
            )
        }
        Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            InkButton("Continue", onGrant)
            if (deniedBefore) {
                Spacer(Modifier.width(14.dp))
                MarginLink("open settings", openSettings)
            }
        }
    }
}

@Composable
private fun StartCard(defaultName: String, enabled: Boolean, onOpenCamera: () -> Unit, onStart: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(defaultName) }
    var startHere by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    if (OverlayService.canShow(context) && !startHere) {
        Column {
            // Watercolour plate with the messenger pigeons spilling over its torn edge.
            Box(Modifier.fillMaxWidth().height(330.dp)) {
                WashSurface(Modifier.fillMaxWidth().height(290.dp), shape = TornEdgeShape(seed = 8)) {
                    Column(Modifier.padding(22.dp)) {
                        Label("Begin a memory", color = Palette.Cream.copy(alpha = .8f))
                        Text("OPEN THE\nCAMERA", style = Type.Title, color = Palette.Cream, modifier = Modifier.padding(top = 6.dp))
                        Text(
                            "then swipe up the\nlittle seal by the shutter",
                            style = Type.ScriptSmall, color = Palette.Cream, modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                Engraving(
                    R.drawable.eng_pigeons,
                    Modifier.align(Alignment.BottomEnd).size(width = 230.dp, height = 190.dp).offset(x = 18.dp, y = 6.dp),
                )
                WaxSeal(Modifier.align(Alignment.TopEnd).padding(18.dp), size = 46.dp)
            }
            InkButton("Open camera", onOpenCamera, Modifier.fillMaxWidth(), enabled = enabled)
            MarginLink("or start a memory here instead", { startHere = true }, Modifier.padding(top = 4.dp))
        }
        return
    }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Label("Name this memory")
        InkField(name, { name = it.take(60) }, "Sat 26 Oct", Modifier.fillMaxWidth().padding(top = 4.dp))
        Text(
            "Opens your camera. Photos you take from now on are added, encrypted on this phone.",
            style = Type.BodySmall, color = Palette.InkSoft, modifier = Modifier.padding(top = 10.dp),
        )
        InkButton("Start memory", { onStart(name) }, Modifier.fillMaxWidth().padding(top = 14.dp), enabled = enabled)
    }
}

@Composable
private fun LiveCard(m: MemoryEntity, items: List<ItemEntity>, openCamera: () -> Unit, onEnd: () -> Unit) {
    WashSurface(Modifier.fillMaxWidth(), shape = TornEdgeShape(seed = 2)) {
        Engraving(R.drawable.eng_dove, Modifier.align(Alignment.BottomEnd).size(140.dp).offset(x = 20.dp, y = 10.dp), alpha = 0.55f)
        Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 20.dp, bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(Palette.Vermilion).semantics { contentDescription = "Live" })
                Spacer(Modifier.width(8.dp))
                Label("Live now", color = Palette.Cream)
            }
            Text(m.name.uppercase(), style = Type.Title, color = Palette.Cream, modifier = Modifier.padding(top = 6.dp))
            Text(
                "${items.size} ${if (items.size == 1) "keepsake" else "keepsakes"}, sealed on this phone",
                style = Type.ScriptSmall, color = Palette.Cream,
            )
            m.notice?.let { Text(it, style = Type.BodySmall, color = Palette.Cream, modifier = Modifier.padding(top = 6.dp)) }
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                InkButton("Open camera", openCamera, container = Palette.Cream, content = Palette.Ink)
                GhostButton("End", onEnd, color = Palette.Cream)
            }
        }
    }
}

/** A print laid on the page: cream border, hairline edge, slight hand-placed tilt. */
@Composable
internal fun ItemTile(vm: HomeViewModel, memory: MemoryEntity, item: ItemEntity, onRemove: () -> Unit) {
    val bmp by produceState<Bitmap?>(null, item.id) { value = vm.thumbnail(memory, item) }
    Box(
        Modifier.aspectRatio(0.86f).handPlaced(item.id, 2.5f).background(Palette.Cream).border(1.dp, Palette.InkFaint)
            .padding(start = 5.dp, end = 5.dp, top = 5.dp, bottom = 18.dp),
    ) {
        Box(Modifier.fillMaxSize().background(Palette.CreamDeep)) {
            bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        if (item.kind == "video") {
            Text(
                item.durationMs?.let { "%d:%02d".format(it / 60000, (it / 1000) % 60) } ?: "film",
                style = Type.Label, color = Palette.Cream,
                modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).background(Palette.Ink.copy(alpha = .7f)).padding(horizontal = 4.dp),
            )
        }
        Text(
            when (item.state) {
                ItemState.READY -> "sent"
                ItemState.UPLOADING -> "sending"
                else -> "waiting"
            },
            style = Type.ScriptSmall.copy(fontSize = app.sendu.ui.design.Type.BodySmall.fontSize), color = Palette.InkSoft,
            modifier = Modifier.align(Alignment.BottomStart).offset(y = 17.dp),
        )
        Box(
            Modifier.align(Alignment.TopEnd).padding(3.dp).size(26.dp).clip(CircleShape).background(Palette.Ink.copy(alpha = .75f))
                .clickable(onClick = onRemove).semantics { contentDescription = "Remove from memory" },
            contentAlignment = Alignment.Center,
        ) { Text("×", style = Type.Small, color = Palette.Cream) }
    }
}

/** A memory as an entry in a ledger: a postage stamp with its date, then its name. */
@Composable
private fun MemoryRow(s: MemorySummary, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(width = 54.dp, height = 64.dp).handPlaced(s.id, 4f).clip(StampShape()).background(Palette.CreamDeep)
                    .padding(5.dp).border(1.dp, Palette.InkFaint),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(SimpleDateFormat("d", Locale.getDefault()).format(Date(s.createdAtMs)), style = Type.Heading, color = Palette.Ink)
                    Label(SimpleDateFormat("MMM", Locale.getDefault()).format(Date(s.createdAtMs)))
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(s.name.uppercase(), style = Type.Heading, color = Palette.Ink, maxLines = 1)
                Text(
                    "${s.itemCount} ${if (s.itemCount == 1) "photograph" else "photographs"}",
                    style = Type.ScriptSmall, color = Palette.SlateDeep,
                )
            }
            Text("›", style = Type.Heading, color = Palette.InkSoft)
        }
        Rule()
    }
}

@Composable
private fun EmptyShelf() {
    Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Engraving(R.drawable.eng_dove, Modifier.size(150.dp), alpha = 0.7f)
        Text("Your first memory will rest here.", style = Type.Script, color = Palette.SlateDeep, modifier = Modifier.padding(top = 6.dp))
    }
}
