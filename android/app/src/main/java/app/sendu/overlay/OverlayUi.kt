package app.sendu.overlay

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sendu.R
import app.sendu.capture.PickedRecipient
import app.sendu.data.ItemEntity
import app.sendu.data.Person
import app.sendu.data.RecipientKind
import app.sendu.data.SavedGroup
import app.sendu.device.Heat
import app.sendu.send.WhatsAppLinks
import app.sendu.ui.design.Engraving
import app.sendu.ui.design.InkButton
import app.sendu.ui.design.InkField
import app.sendu.ui.design.Label
import app.sendu.ui.design.MarginLink
import app.sendu.ui.design.Palette
import app.sendu.ui.design.PaperBackground
import app.sendu.ui.design.PushPin
import app.sendu.ui.design.StampShape
import app.sendu.ui.design.Type
import app.sendu.ui.design.WaxSeal
import app.sendu.ui.design.handPlaced
import app.sendu.ui.design.tiltFor
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private const val SWIPE_TRIGGER_DP = 32

/** Content of the small window: the seal, the live tag, or the postcard while sending. */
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

/** Content of the full-screen panel: the medallion picker or the live review. */
@Composable
fun OverlayPanel(s: OverlayService) {
    val mode by s.mode.collectAsStateWithLifecycle()
    when (mode) {
        OverlayMode.PICKER -> Picker(s)
        OverlayMode.REVIEW -> Review(s)
        else -> Unit
    }
}

/** Long-press and drag to move it; swipe up or tap to open. */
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

// ---------- the seal beside the shutter ----------

@Composable
private fun Handle(s: OverlayService) {
    var lift by remember { mutableStateOf(0f) }
    val pop = remember { Animatable(0.4f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessLow)) }
    // Gestures live on this fixed box; only the seal moves with the finger (measuring on a moving target
    // made swipes count short).
    Box(
        Modifier.size((OverlayService.HANDLE_DP + 8).dp)
            .semantics { contentDescription = "Sendu: swipe up to start a memory" }
            .handleGestures(s, onSwipe = { lift = it }, onOpen = { s.openPicker() }),
        contentAlignment = Alignment.Center,
    ) {
        WaxSeal(
            Modifier
                .offset { IntOffset(0, (lift * 0.35f).roundToInt().coerceAtLeast(-24.dp.roundToPx())) }
                .scale(pop.value * (1f + (-lift / 600f).coerceAtMost(0.22f)))
                .rotate(-8f + (-lift / 20f).coerceAtMost(14f)),
            size = OverlayService.HANDLE_DP.dp,
        )
    }
}

// ---------- the live tag ----------

@Composable
private fun Pill(s: OverlayService) {
    val items by s.liveItems.collectAsStateWithLifecycle()
    val recipients by s.liveRecipients.collectAsStateWithLifecycle()
    val live by s.live.collectAsStateWithLifecycle()
    val heat by s.thermal.level.collectAsStateWithLifecycle()
    val hot = heat == Heat.HOT
    // A cream luggage tag: punched hole, red live dot, who it's for, how many.
    Row(
        Modifier.rotate(-2f).clip(RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp, topEnd = 4.dp, bottomEnd = 4.dp))
            .background(Palette.Cream).border(1.dp, Palette.InkFaint, RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp, topEnd = 4.dp, bottomEnd = 4.dp))
            .handleGestures(s, onSwipe = {}, onOpen = { s.openReview() })
            .padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp)
            .semantics { contentDescription = "Live memory, ${items.size} items. Tap to review or end." },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(Palette.CreamDeep).border(1.dp, Palette.InkSoft, CircleShape))
        Spacer(Modifier.width(9.dp))
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (hot) Color(0xFFC9932E) else Palette.Vermilion))
        Spacer(Modifier.width(8.dp))
        val who = if (recipients.isEmpty()) live?.name.orEmpty() else WhatsAppLinks.names(recipients.map { it.name.substringBefore(' ') })
        Text(who, style = Type.ScriptSmall, color = Palette.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
        Text("  ${items.size}", style = Type.Small, color = Palette.Ink)
        // Photos taken while hot wait in the gallery and are added once the phone cools.
        if (hot) Text("  cooling", style = Type.Label, color = Color(0xFF8A6417))
    }
}

// ---------- the picker ----------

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

    // Drag-and-drop: a lifted medallion follows the finger; dropping it on the envelope adds it.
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

    Box(Modifier.fillMaxSize().background(Palette.Slate)) {
        Image(painterResource(R.drawable.wash_tall), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Engraving(R.drawable.eng_pigeons, Modifier.align(Alignment.BottomEnd).size(width = 300.dp, height = 240.dp).offset(x = 60.dp, y = (-150).dp), alpha = 0.22f)
        Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 22.dp, vertical = 40.dp)) {
            Label("A new memory", color = Palette.Cream.copy(alpha = .8f))
            Text("WHO IS IT FOR?", style = Type.Title.copy(fontSize = 52.sp, lineHeight = 50.sp), color = Palette.Cream)
            Text(
                "drag them into the envelope, or just tap",
                style = Type.ScriptSmall, color = Palette.Cream, modifier = Modifier.offset(x = 30.dp, y = (-4).dp),
            )
            Spacer(Modifier.height(8.dp))
            if (contactsAllowed) {
                InkField(query, { query = it; s.search(it) }, "search your people", Modifier.fillMaxWidth(), color = Palette.Cream, style = Type.Body)
            } else {
                MarginLink("allow contacts to see your people here →", { s.askContactsPermission() }, color = Palette.Cream)
            }
            Spacer(Modifier.height(14.dp))
            FlowRow(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                bubbles.forEachIndexed { i, p ->
                    var origin by remember(p.key) { mutableStateOf(Offset.Zero) }
                    Medallion(
                        p, index = i, selected = tray.any { it.key == p.key }, lifted = dragging?.key == p.key,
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
            Envelope(
                tray, open = dragging != null,
                onRemove = { k -> tray.removeAll { it.key == k } },
                modifier = Modifier.fillMaxWidth().onGloballyPositioned { trayRect = it.boundsInRoot() },
            )
            val onlyPeople = tray.filterIsInstance<Pick.One>()
            if (onlyPeople.size >= 2 && onlyPeople.size == tray.size) {
                if (saving) {
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        InkField(
                            groupName, { groupName = it.take(30) }, "name this group", Modifier.weight(1f),
                            color = Palette.Cream, style = Type.Body,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        )
                        MarginLink("save", {
                            s.saveGroup(groupName, onlyPeople.map { it.p }); saving = false; groupName = ""
                        }, Modifier.padding(start = 12.dp), color = Palette.Cream)
                    }
                } else {
                    MarginLink("keep these together as a group", { saving = true }, color = Palette.Cream)
                }
            }
            Spacer(Modifier.height(12.dp))
            InkButton(
                if (tray.isEmpty()) "Seal & start" else "Seal for ${WhatsAppLinks.names(expand(tray).map { it.name.substringBefore(' ') })}",
                { s.start(expand(tray)) }, Modifier.fillMaxWidth(), container = Palette.Cream, content = Palette.Ink,
            )
            MarginLink("not now", { s.closePanel() }, Modifier.align(Alignment.CenterHorizontally), color = Palette.Cream)
        }

        dragging?.let { p ->
            val half = with(density) { 34.dp.toPx() }
            Box(Modifier.offset { IntOffset((dragPos.x - half).roundToInt(), (dragPos.y - half).roundToInt()) }) {
                CameoFace(p, size = 68, selected = false, lifted = true)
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

/**
 * A person as a cameo medallion: pops in with a little overshoot, settles at a hand-placed tilt, and
 * floats gently. Choosing it drives a red push pin into it.
 */
@Composable
private fun Medallion(p: Pick, index: Int, selected: Boolean, lifted: Boolean, modifier: Modifier) {
    val pop = remember(p.key) { Animatable(0f) }
    LaunchedEffect(p.key) {
        delay((index.coerceAtMost(18) * 28).toLong())
        pop.animateTo(1f, spring(dampingRatio = 0.48f, stiffness = 380f))
    }
    val float = rememberInfiniteTransition(label = "float")
    val bob by float.animateFloat(
        -2f, 2f, infiniteRepeatable(tween(1600 + (index % 5) * 230), RepeatMode.Reverse), label = "bob",
    )
    val press by animateFloatAsState(if (selected) 0.92f else 1f, spring(dampingRatio = 0.5f), label = "press")
    Column(
        modifier.width(74.dp).alpha(if (lifted) 0.35f else 1f).offset { IntOffset(0, bob.dp.roundToPx()) }
            .scale(pop.value).rotate(tiltFor(p.key, 7f) * (1f - pop.value * 0.4f)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.TopCenter) {
            CameoFace(p, size = 66, selected = selected, modifier = Modifier.scale(press).padding(top = 8.dp))
            if (selected) {
                val drop = remember { Animatable(1.8f) }
                LaunchedEffect(Unit) { drop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 600f)) }
                PushPin(Modifier.offset(y = (-6).dp).scale(drop.value).rotate(14f), size = 18.dp)
            }
        }
        Text(
            p.label, style = Type.ScriptSmall.copy(fontSize = 16.sp, lineHeight = 18.sp), color = Palette.Cream,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun CameoFace(p: Pick, size: Int, selected: Boolean, modifier: Modifier = Modifier, lifted: Boolean = false) {
    val (fill, ink) = when (p) {
        is Pick.WhatsAppGroup -> Color(0xFFB9CBB0) to Color(0xFF3F5636)
        is Pick.Group -> Palette.Cream to Palette.Ink
        is Pick.One -> Palette.Cameo[abs(p.p.phoneE164.hashCode()) % Palette.Cameo.size]
    }
    val label = when (p) {
        is Pick.WhatsAppGroup -> "WA"
        is Pick.Group -> p.g.members.size.toString()
        is Pick.One -> initials(p.p.name)
    }
    Box(modifier.size(size.dp).scale(if (lifted) 1.12f else 1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size.dp)) {
            val r = this.size.minDimension / 2
            val c = Offset(r, r)
            // Cream outer frame with a fine inked bead, then the coloured cameo with a soft light from the top-left.
            drawCircle(Palette.Cream, r, c)
            drawCircle(Palette.Ink.copy(alpha = .55f), r * 0.93f, c, style = Stroke(1.2f))
            drawCircle(
                Brush.radialGradient(listOf(fill.copy(alpha = 1f), fill, ink.copy(alpha = .35f)), c.copy(x = r * .7f, y = r * .65f), r * 1.15f),
                r * 0.84f, c,
            )
            drawCircle(ink.copy(alpha = .35f), r * 0.84f, c, style = Stroke(1f))
            if (p is Pick.Group) {
                // A stack of cards behind a group
                drawCircle(Palette.Ink.copy(alpha = .3f), r * 0.6f, c, style = Stroke(1f))
            }
            if (selected) drawCircle(Palette.Vermilion, r * 0.97f, c, style = Stroke(r * 0.09f))
        }
        Text(label, style = Type.Heading.copy(fontSize = (size * 0.36f).sp, lineHeight = (size * 0.36f).sp), color = ink)
    }
}

private fun initials(name: String) =
    name.split(' ', '-', '.').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" }

/** The tray as an envelope: its flap lifts while you drag someone over; each person lands as a stamp. */
@Composable
private fun Envelope(tray: List<Pick>, open: Boolean, onRemove: (String) -> Unit, modifier: Modifier = Modifier) {
    val flap by animateFloatAsState(if (open) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 300f), label = "flap")
    Box(modifier.height(118.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            val top = h * 0.18f
            drawRect(Palette.Cream, Offset(0f, top), Size(w, h - top))
            drawRect(Palette.Ink.copy(alpha = .4f), Offset(0f, top), Size(w, h - top), style = Stroke(1.2f))
            // flap: closed points down into the envelope, open flips up above it
            val tipY = top + (h * 0.42f) * (1 - flap) - (top * 0.95f) * flap
            val flapPath = Path().apply { moveTo(0f, top); lineTo(w / 2, tipY); lineTo(w, top); close() }
            drawPath(flapPath, if (flap > .5f) Palette.CreamDeep else Palette.Cream)
            drawPath(flapPath, Palette.Ink.copy(alpha = .4f), style = Stroke(1.2f))
            // the bottom fold lines
            drawLine(Palette.Ink.copy(alpha = .18f), Offset(0f, h), Offset(w * .42f, h * .62f), 1f)
            drawLine(Palette.Ink.copy(alpha = .18f), Offset(w, h), Offset(w * .58f, h * .62f), 1f)
        }
        if (tray.isEmpty()) {
            Text(
                if (open) "let go to add" else "drop your people here",
                style = Type.ScriptSmall, color = Palette.SlateDeep,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 14.dp),
            )
        } else {
            LazyRow(
                Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(tray, key = { it.key }) { p ->
                    // A small stamp per person; tap to take it back out
                    Box(
                        Modifier.size(width = 50.dp, height = 58.dp).handPlaced(p.key, 5f).clip(StampShape(3.dp))
                            .background(Palette.CreamDeep).clickable { onRemove(p.key) }.padding(4.dp)
                            .border(1.dp, Palette.InkFaint),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                when (p) { is Pick.One -> initials(p.p.name); is Pick.Group -> p.g.members.size.toString(); else -> "WA" },
                                style = Type.Small, color = Palette.Ink,
                            )
                            Text(p.label.substringBefore(' '), style = Type.Label.copy(fontSize = 8.sp), color = Palette.InkSoft, maxLines = 1)
                        }
                    }
                }
            }
        }
        Text("To,", style = Type.Script, color = Palette.Ink, modifier = Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = 22.dp))
    }
}

// ---------- live review ----------

@Composable
private fun Review(s: OverlayService) {
    val items by s.liveItems.collectAsStateWithLifecycle()
    val recipients by s.liveRecipients.collectAsStateWithLifecycle()
    val live by s.live.collectAsStateWithLifecycle()
    PaperBackground {
        Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 40.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(Palette.Vermilion))
                Spacer(Modifier.width(8.dp))
                Label("Live now")
            }
            Text(live?.name.orEmpty().uppercase(), style = Type.Title, color = Palette.Ink)
            Text(
                "${items.size} kept so far" + if (recipients.isEmpty()) "" else ", for ${WhatsAppLinks.names(recipients.map { it.name.substringBefore(' ') }, max = 3)}",
                style = Type.ScriptSmall, color = Palette.SlateDeep,
            )
            Spacer(Modifier.height(14.dp))
            LazyVerticalGrid(
                GridCells.Fixed(3), Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(items, key = { it.id }) { item -> Print(s, item) }
            }
            Spacer(Modifier.height(12.dp))
            InkButton(if (recipients.isEmpty()) "End memory" else "Seal & send", { s.endAndSend() }, Modifier.fillMaxWidth(), container = Palette.Vermilion)
            MarginLink("keep shooting", { s.closePanel() }, Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun Print(s: OverlayService, item: ItemEntity) {
    val bmp by produceState<Bitmap?>(null, item.id) { value = s.thumbnail(item) }
    Box(
        Modifier.aspectRatio(0.86f).handPlaced(item.id, 3f).background(Palette.Cream).border(1.dp, Palette.InkFaint)
            .padding(start = 5.dp, end = 5.dp, top = 5.dp, bottom = 16.dp),
    ) {
        Box(Modifier.fillMaxSize().background(Palette.CreamDeep)) {
            bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(3.dp).size(26.dp).clip(CircleShape).background(Palette.Ink.copy(alpha = .75f))
                .clickable { s.removeItem(item.id) }.semantics { contentDescription = "Remove from memory" },
            contentAlignment = Alignment.Center,
        ) { Text("×", style = Type.Small, color = Palette.Cream) }
    }
}

// ---------- sending: a postcard on top of WhatsApp ----------

@Composable
private fun Sending(s: OverlayService) {
    val st by s.sending.collectAsStateWithLifecycle()
    val state = st ?: return
    val enter = remember { Animatable(0.85f) }
    LaunchedEffect(state.next?.position) { enter.snapTo(0.9f); enter.animateTo(1f, spring(dampingRatio = 0.5f)) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp).scale(enter.value).rotate(-0.8f)
            .background(Palette.Cream).border(1.dp, Palette.InkFaint).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            val next = state.next
            if (next != null) {
                Text(if (state.opened == 0) "send ${state.memoryName} to," else "sent? next,", style = Type.ScriptSmall, color = Palette.SlateDeep)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(next.name.uppercase(), style = Type.Heading, color = Palette.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 170.dp))
                    if (state.total > 1) Text("  ${state.opened + 1} of ${state.total}", style = Type.Label, color = Palette.InkSoft, modifier = Modifier.padding(bottom = 4.dp))
                }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    InkButton(if (state.busy) "…" else "Open chat", { s.sendNext() }, container = Palette.Vermilion, enabled = !state.busy)
                    MarginLink("stop", { s.finishSending() }, Modifier.padding(start = 14.dp))
                }
            } else {
                Text("ALL CHATS OPENED", style = Type.Heading, color = Palette.Ink)
                Text("tap send in WhatsApp if you haven't yet", style = Type.ScriptSmall, color = Palette.SlateDeep)
                InkButton("Done", { s.finishSending() }, Modifier.padding(top = 8.dp))
            }
            state.error?.let { Text(it, style = Type.BodySmall, color = Palette.Vermilion) }
        }
        // the stamp in the corner
        Box(
            Modifier.padding(start = 10.dp).size(width = 62.dp, height = 74.dp).rotate(4f).clip(StampShape(3.dp))
                .background(Palette.SlateMist).padding(5.dp).border(1.dp, Palette.InkFaint),
            contentAlignment = Alignment.Center,
        ) { Engraving(R.drawable.eng_dove, Modifier.fillMaxSize().padding(2.dp)) }
    }
}
