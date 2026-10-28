package app.sendu.overlay

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sendu.capture.PickedRecipient
import app.sendu.data.ItemEntity
import app.sendu.data.Person
import app.sendu.data.RecipientKind
import app.sendu.data.SavedGroup
import app.sendu.device.Heat
import app.sendu.send.WhatsAppLinks
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val Green = Color(0xFF1FA45B)
private val Amber = Color(0xFFEF9F27)
private const val SWIPE_TRIGGER_DP = 32
private val Scrim = Color(0xD9000000)
private val Card = Color(0xF21B1B1B)
private val BubbleColors = listOf(
    Color(0xFFCECBF6) to Color(0xFF3C3489),
    Color(0xFF9FE1CB) to Color(0xFF085041),
    Color(0xFFF5C4B3) to Color(0xFF712B13),
    Color(0xFFFAC775) to Color(0xFF633806),
    Color(0xFFB5D4F4) to Color(0xFF0C447C),
)

/** Content of the small window: the handle, the live pill, or the send card. */
@Composable
fun OverlaySmall(s: OverlayService) {
    val mode by s.mode.collectAsStateWithLifecycle()
    when (mode) {
        OverlayMode.HANDLE -> Handle(s)
        OverlayMode.PILL -> Pill(s)
        OverlayMode.SENDING -> Sending(s)
        else -> Unit
    }
}

/** Content of the full-screen panel: the bubble picker or the live review. */
@Composable
fun OverlayPanel(s: OverlayService) {
    val mode by s.mode.collectAsStateWithLifecycle()
    when (mode) {
        OverlayMode.PICKER -> Picker(s)
        OverlayMode.REVIEW -> Review(s)
        else -> Unit
    }
}

/** Long-press and drag to move it; swipe up or tap to open the picker. */
private fun Modifier.handleGestures(s: OverlayService, onSwipe: (Float) -> Unit, onOpen: () -> Unit): Modifier = this
    .pointerInput(Unit) {
        detectDragGesturesAfterLongPress(
            onDrag = { change, amount -> change.consume(); s.dragHandle(amount.x, amount.y) },
            onDragEnd = { s.dropHandle() },
        )
    }
    .pointerInput(Unit) {
        var dy = 0f
        detectVerticalDragGestures(
            onDragStart = { dy = 0f },
            onVerticalDrag = { change, amount -> change.consume(); dy = (dy + amount).coerceAtMost(0f); onSwipe(dy) },
            onDragEnd = { if (dy < -SWIPE_TRIGGER_DP.dp.toPx()) onOpen(); onSwipe(0f) },
            onDragCancel = { onSwipe(0f) },
        )
    }
    .pointerInput(Unit) { detectTapGestures(onTap = { onOpen() }) }

@Composable
private fun Handle(s: OverlayService) {
    var lift by remember { mutableStateOf(0f) }
    val pulse = remember { Animatable(0.6f) }
    LaunchedEffect(Unit) { pulse.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow)) }
    // Gestures are read on this fixed outer box; only the inner circle moves with the finger. Measuring on the
    // moving circle made every swipe count as roughly half its real length.
    Box(
        Modifier
            .size((OverlayService.HANDLE_DP + 8).dp)
            .semantics { contentDescription = "Sendu: swipe up to start a memory" }
            .handleGestures(s, onSwipe = { lift = it }, onOpen = { s.openPicker() }),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .offset { IntOffset(0, (lift * 0.35f).roundToInt().coerceAtLeast(-24.dp.roundToPx())) }
                .scale(pulse.value * (1f + (-lift / 600f).coerceAtMost(0.25f)))
                .size(OverlayService.HANDLE_DP.dp)
                .clip(CircleShape)
                .background(Green),
            contentAlignment = Alignment.Center,
        ) { Text("↑", Color.White, 22) }
    }
}

@Composable
private fun Pill(s: OverlayService) {
    val items by s.liveItems.collectAsStateWithLifecycle()
    val recipients by s.liveRecipients.collectAsStateWithLifecycle()
    val live by s.live.collectAsStateWithLifecycle()
    val heat by s.thermal.level.collectAsStateWithLifecycle()
    Row(
        Modifier
            .clip(RoundedCornerShape(24.dp))
            .background(Card)
            .handleGestures(s, onSwipe = {}, onOpen = { s.openReview() })
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics { contentDescription = "Live memory, ${items.size} items. Tap to review or end." },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val hot = heat == Heat.HOT
        Box(Modifier.size(9.dp).clip(CircleShape).background(if (hot) Amber else Green))
        Spacer(Modifier.width(8.dp))
        // First names keep the pill short; the count is a separate label so it's never cut off.
        val who = if (recipients.isEmpty()) live?.name.orEmpty() else WhatsAppLinks.names(recipients.map { it.name.substringBefore(' ') })
        Text(who, Color.White, 14, maxWidthDp = 150)
        Text("  ·  ${items.size}", Color.White, 14, weight = FontWeight.SemiBold)
        // Photos taken while hot wait in the gallery and are added once the phone cools.
        if (hot) Text("  ·  cooling", Amber, 13)
    }
}

// ---- picker ----

private sealed interface Pick {
    val key: String
    val label: String
    data class One(val p: Person) : Pick { override val key = p.phoneE164; override val label = p.name }
    data class Group(val g: SavedGroup) : Pick { override val key = "g:" + g.id; override val label = g.name }
    data object WhatsAppGroup : Pick { override val key = "wa"; override val label = "WhatsApp group" }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Picker(s: OverlayService) {
    val recents by s.recents.collectAsStateWithLifecycle()
    val groups by s.groups.collectAsStateWithLifecycle()
    val people by s.people.collectAsStateWithLifecycle()
    val contactsAllowed by s.contactsAllowed.collectAsStateWithLifecycle()
    val tray = remember { mutableStateListOf<Pick>() }
    var query by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var groupName by remember { mutableStateOf("") }

    // Drag-and-drop: a ghost bubble follows the finger; dropping it on the tray adds it.
    var dragging by remember { mutableStateOf<Pick?>(null) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }
    var trayRect by remember { mutableStateOf(Rect.Zero) }
    val density = LocalDensity.current

    fun toggle(p: Pick) {
        if (tray.any { it.key == p.key }) tray.removeAll { it.key == p.key } else tray.add(p)
    }

    val bubbles = buildList<Pick> {
        groups.forEach { add(Pick.Group(it)) }
        add(Pick.WhatsAppGroup)
        val shown = HashSet<String>()
        (recents + people).forEach { if (shown.add(it.phoneE164)) add(Pick.One(it)) }
    }

    Box(
        Modifier.fillMaxSize().background(Scrim)
            .pointerInput(Unit) { detectTapGestures(onTap = { s.closePanel() }) },
    ) {
        Column(
            Modifier.fillMaxSize().imePadding().padding(horizontal = 20.dp, vertical = 48.dp)
                .pointerInput(Unit) { detectTapGestures { } }, // taps inside don't close
        ) {
            Text("Who's this memory for?", Color.White, 20, weight = FontWeight.SemiBold)
            Text("Drag people into the tray, or tap them.", Color(0xFFBBBBBB), 13)
            Spacer(Modifier.height(12.dp))
            if (contactsAllowed) {
                BasicTextField(
                    value = query, onValueChange = { query = it; s.search(it) }, singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp), cursorBrush = SolidColor(Green),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0x33FFFFFF))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    decorationBox = { inner -> if (query.isEmpty()) Text("Search contacts", Color(0xFF999999), 15); inner() },
                )
            } else {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0x33FFFFFF))
                        .clickable { s.askContactsPermission() }.padding(12.dp),
                ) { Text("Allow contacts to see your people here →", Color.White, 14) }
            }
            Spacer(Modifier.height(16.dp))
            FlowRow(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                bubbles.forEachIndexed { i, p ->
                    var origin by remember(p.key) { mutableStateOf(Offset.Zero) }
                    Bubble(
                        p, index = i, selected = tray.any { it.key == p.key },
                        modifier = Modifier
                            .onGloballyPositioned { origin = it.positionInRoot() }
                            .pointerInput(p.key) {
                                detectDragGestures(
                                    onDragStart = { at -> dragging = p; dragPos = origin + at },
                                    onDrag = { change, amount -> change.consume(); dragPos += amount },
                                    onDragEnd = {
                                        if (trayRect.contains(dragPos) && tray.none { it.key == p.key }) tray.add(p)
                                        dragging = null
                                    },
                                    onDragCancel = { dragging = null },
                                )
                            }
                            .pointerInput(p.key) { detectTapGestures(onTap = { toggle(p) }) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            // The tray
            Column(
                Modifier.fillMaxWidth().heightIn(min = 76.dp)
                    .border(1.5.dp, if (dragging != null) Green else Color(0xFF5DCAA5), RoundedCornerShape(18.dp))
                    .onGloballyPositioned { trayRect = it.boundsInRoot() }
                    .padding(10.dp),
            ) {
                if (tray.isEmpty()) {
                    Text("Drop people here · or start and decide later", Color(0xFFBBBBBB), 13, modifier = Modifier.padding(8.dp))
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(tray.toList(), key = { it.key }) { p ->
                            Row(
                                Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0x33FFFFFF))
                                    .clickable { tray.removeAll { it.key == p.key } }.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) { Text(p.label + "  ✕", Color.White, 13, maxWidthDp = 140) }
                        }
                    }
                    val onlyPeople = tray.filterIsInstance<Pick.One>()
                    if (onlyPeople.size >= 2 && onlyPeople.size == tray.size) {
                        if (saving) {
                            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                BasicTextField(
                                    value = groupName, onValueChange = { groupName = it.take(30) }, singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = {
                                        s.saveGroup(groupName, onlyPeople.map { it.p }); saving = false; groupName = ""
                                    }),
                                    textStyle = TextStyle(color = Color.White, fontSize = 14.sp), cursorBrush = SolidColor(Green),
                                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Color(0x33FFFFFF))
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    decorationBox = { inner -> if (groupName.isEmpty()) Text("Group name", Color(0xFF999999), 14); inner() },
                                )
                                Text("Save", Green, 14, weight = FontWeight.SemiBold, modifier = Modifier.clickable {
                                    s.saveGroup(groupName, onlyPeople.map { it.p }); saving = false; groupName = ""
                                }.padding(12.dp))
                            }
                        } else {
                            Text("Save as a group", Green, 13, modifier = Modifier.clickable { saving = true }.padding(top = 8.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp)).background(Green)
                    .clickable { s.start(expand(tray)) },
                contentAlignment = Alignment.Center,
            ) { Text(if (tray.isEmpty()) "Start memory" else "Start for ${WhatsAppLinks.names(expand(tray).map { it.name })}", Color.White, 16, weight = FontWeight.SemiBold, maxWidthDp = 300) }
            Text("Not now", Color(0xFFBBBBBB), 14, modifier = Modifier.align(Alignment.CenterHorizontally).clickable { s.closePanel() }.padding(12.dp))
        }

        dragging?.let { p ->
            val half = with(density) { 28.dp.toPx() }
            Box(Modifier.offset { IntOffset((dragPos.x - half).roundToInt(), (dragPos.y - half).roundToInt()) }) {
                BubbleFace(p, size = 56, lifted = true)
            }
        }
    }
}

/** Saved groups expand to their members; duplicates (same number) are dropped. */
private fun expand(tray: List<Pick>): List<PickedRecipient> {
    val out = LinkedHashMap<String, PickedRecipient>()
    for (p in tray) when (p) {
        is Pick.One -> out.putIfAbsent(p.p.phoneE164, PickedRecipient(RecipientKind.CONTACT, p.p.name, p.p.phoneE164))
        is Pick.Group -> p.g.members.forEach { out.putIfAbsent(it.phoneE164, PickedRecipient(RecipientKind.CONTACT, it.name, it.phoneE164)) }
        Pick.WhatsAppGroup -> out.putIfAbsent("wa", PickedRecipient(RecipientKind.WHATSAPP_PICKER, "WhatsApp group", null))
    }
    return out.values.toList()
}

@Composable
private fun Bubble(p: Pick, index: Int, selected: Boolean, modifier: Modifier) {
    // Bubbles pop in one after another with a little overshoot.
    val pop = remember(p.key) { Animatable(0f) }
    LaunchedEffect(p.key) {
        delay((index.coerceAtMost(20) * 22).toLong())
        pop.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 420f))
    }
    Column(modifier.width(68.dp).scale(pop.value), horizontalAlignment = Alignment.CenterHorizontally) {
        BubbleFace(p, size = 56, selected = selected)
        Text(p.label, Color.White, 12, maxWidthDp = 68, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun BubbleFace(p: Pick, size: Int, selected: Boolean = false, lifted: Boolean = false) {
    val (bg, fg) = when (p) {
        is Pick.WhatsAppGroup -> Color(0xFF25D366) to Color.White
        is Pick.Group -> Color.White to Color(0xFF111111)
        is Pick.One -> BubbleColors[abs(p.p.phoneE164.hashCode()) % BubbleColors.size]
    }
    val label = when (p) {
        is Pick.WhatsAppGroup -> "WA"
        is Pick.Group -> p.g.members.size.toString()
        is Pick.One -> initials(p.p.name)
    }
    Box(
        Modifier.size(size.dp).scale(if (lifted) 1.15f else 1f).clip(CircleShape).background(bg)
            .then(if (selected) Modifier.border(3.dp, Green, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) { Text(label, fg, if (p is Pick.Group) 18 else 16, weight = FontWeight.SemiBold) }
}

private fun initials(name: String) =
    name.split(' ', '-', '.').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" }

// ---- live review ----

@Composable
private fun Review(s: OverlayService) {
    val items by s.liveItems.collectAsStateWithLifecycle()
    val recipients by s.liveRecipients.collectAsStateWithLifecycle()
    val live by s.live.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().background(Scrim).pointerInput(Unit) { detectTapGestures(onTap = { s.closePanel() }) }) {
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 48.dp).pointerInput(Unit) { detectTapGestures { } }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Green))
                Spacer(Modifier.width(8.dp))
                Text(live?.name.orEmpty(), Color.White, 20, weight = FontWeight.SemiBold)
            }
            Text(
                "${items.size} item${if (items.size == 1) "" else "s"} · for ${WhatsAppLinks.names(recipients.map { it.name }, max = 3)}",
                Color(0xFFBBBBBB), 13,
            )
            Spacer(Modifier.height(12.dp))
            LazyVerticalGrid(
                GridCells.Fixed(3), Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(items, key = { it.id }) { item -> Thumb(s, item) }
            }
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp)).background(Green).clickable { s.endAndSend() },
                contentAlignment = Alignment.Center,
            ) { Text(if (recipients.isEmpty()) "End memory" else "End and send", Color.White, 16, weight = FontWeight.SemiBold) }
            Text("Keep shooting", Color(0xFFBBBBBB), 14, modifier = Modifier.align(Alignment.CenterHorizontally).clickable { s.closePanel() }.padding(12.dp))
        }
    }
}

@Composable
private fun Thumb(s: OverlayService, item: ItemEntity) {
    val bmp by produceState<Bitmap?>(null, item.id) { value = s.thumbnail(item) }
    Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(6.dp)).background(Color(0xFF2A2A2A))) {
        bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Box(
            Modifier.align(Alignment.TopEnd).padding(4.dp).size(28.dp).clip(CircleShape).background(Color(0x99000000))
                .clickable { s.removeItem(item.id) }.semantics { contentDescription = "Remove from memory" },
            contentAlignment = Alignment.Center,
        ) { Text("✕", Color.White, 13) }
    }
}

// ---- sending, shown on top of WhatsApp ----

@Composable
private fun Sending(s: OverlayService) {
    val st by s.sending.collectAsStateWithLifecycle()
    val state = st ?: return
    val scope = rememberCoroutineScope()
    val enter = remember { Animatable(0.85f) }
    LaunchedEffect(state.next?.position) { enter.snapTo(0.9f); enter.animateTo(1f, spring(dampingRatio = 0.5f)) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).scale(enter.value)
            .clip(RoundedCornerShape(20.dp)).background(Card).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            val next = state.next
            if (next != null) {
                Text(
                    if (state.opened == 0) "Send ${state.memoryName} to" else "Sent? Next one:",
                    Color(0xFFBBBBBB), 12,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(next.name, Color.White, 16, weight = FontWeight.SemiBold, maxWidthDp = 190)
                    if (state.total > 1) Text("  ${state.opened + 1} of ${state.total}", Color(0xFFBBBBBB), 13)
                }
            } else {
                Text("All chats opened", Color.White, 16, weight = FontWeight.SemiBold)
                Text("Tap send in WhatsApp if you haven't yet.", Color(0xFFBBBBBB), 12)
            }
            state.error?.let { Text(it, Color(0xFFF09595), 12) }
        }
        Box(
            Modifier.clip(RoundedCornerShape(20.dp)).background(if (state.next != null) Green else Color(0x33FFFFFF))
                .clickable(enabled = !state.busy) { scope.launch { if (state.next != null) s.sendNext() else s.finishSending() } }
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) { Text(if (state.busy) "…" else if (state.next != null) "Open chat" else "Done", Color.White, 14, weight = FontWeight.SemiBold) }
        if (state.next != null) {
            Text("✕", Color(0xFFBBBBBB), 16, modifier = Modifier.clickable { s.finishSending() }.padding(start = 12.dp))
        }
    }
}

@Composable
private fun Text(
    text: String,
    color: Color,
    size: Int,
    weight: FontWeight = FontWeight.Normal,
    maxWidthDp: Int? = null,
    modifier: Modifier = Modifier,
) {
    androidx.compose.material3.Text(
        text, color = color, fontSize = size.sp, fontWeight = weight, maxLines = if (maxWidthDp != null) 1 else Int.MAX_VALUE,
        overflow = TextOverflow.Ellipsis,
        // Single-line labels shrink to fit short names and ellipsise long ones.
        modifier = if (maxWidthDp != null) modifier.widthIn(max = maxWidthDp.dp) else modifier,
    )
}
