package app.sendu.ui.design

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sendu.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

// ---------- surfaces ----------

/** Cream paper filling the screen; content draws on top. */
@Composable
fun PaperBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.fillMaxSize().background(Palette.Cream)) {
        Image(painterResource(R.drawable.paper), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        content()
    }
}

/** Slate-blue watercolour panel, like the blue slides of the moodboard. */
@Composable
fun WashSurface(
    modifier: Modifier = Modifier,
    shape: Shape = TornEdgeShape(),
    @DrawableRes texture: Int = R.drawable.wash,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.clip(shape).background(Palette.Slate)) {
        Image(painterResource(texture), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        content()
    }
}

/** An inked engraving (transparent cut-out), optionally faded into the page. */
@Composable
fun Engraving(@DrawableRes res: Int, modifier: Modifier = Modifier, alpha: Float = 1f, contentScale: ContentScale = ContentScale.Fit) {
    Image(painterResource(res), null, modifier, alpha = alpha, contentScale = contentScale)
}

// ---------- shapes ----------

/** A sheet whose bottom edge looks torn by hand; deterministic per [seed] so it doesn't shimmer. */
class TornEdgeShape(private val seed: Int = 3, private val depth: Dp = 7.dp, private val top: Boolean = false) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val d = with(density) { depth.toPx() }
        val rnd = Random(seed)
        val steps = (size.width / with(density) { 9.dp.toPx() }).toInt().coerceAtLeast(8)
        val path = Path()
        fun edgeY(base: Float) = base + (rnd.nextFloat() - 0.5f) * d
        if (top) {
            path.moveTo(0f, d)
            for (i in 1..steps) path.lineTo(size.width * i / steps, edgeY(d / 2))
            path.lineTo(size.width, size.height); path.lineTo(0f, size.height)
        } else {
            path.moveTo(0f, 0f); path.lineTo(size.width, 0f); path.lineTo(size.width, size.height - d)
            for (i in steps - 1 downTo 0) path.lineTo(size.width * i / steps, edgeY(size.height - d / 2))
        }
        path.close()
        return Outline.Generic(path)
    }
}

/** A postage stamp: perforated edges cut as half-circles. */
class StampShape(private val hole: Dp = 3.5.dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { hole.toPx() }
        val path = Path()
        path.addRect(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
        val holes = Path()
        fun row(len: Float, place: (Float) -> Offset) {
            val n = (len / (r * 3.2f)).toInt().coerceAtLeast(2)
            for (i in 0..n) holes.addOval(androidx.compose.ui.geometry.Rect(place(len * i / n), r))
        }
        row(size.width) { Offset(it, 0f) }; row(size.width) { Offset(it, size.height) }
        row(size.height) { Offset(0f, it) }; row(size.height) { Offset(size.width, it) }
        return Outline.Generic(Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, path, holes))
    }
}

// ---------- type helpers ----------

@Composable
fun Label(text: String, modifier: Modifier = Modifier, color: Color = Palette.InkSoft) {
    androidx.compose.material3.Text(text.uppercase(), modifier, style = Type.Label, color = color)
}

/** A hairline rule, the plates' only ornament. */
@Composable
fun Rule(modifier: Modifier = Modifier, color: Color = Palette.InkFaint) {
    Box(modifier.fillMaxWidth().height(1.dp).background(color))
}

@Composable
fun SectionHeader(title: String, script: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Bottom) {
            androidx.compose.material3.Text(title.uppercase(), style = Type.Heading, color = Palette.Ink)
            if (script != null) {
                Spacer(Modifier.width(10.dp))
                androidx.compose.material3.Text(script, style = Type.ScriptSmall, color = Palette.SlateDeep, modifier = Modifier.padding(bottom = 3.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Rule()
    }
}

// ---------- buttons ----------

@Composable
private fun pressScale(source: MutableInteractionSource): Float {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.96f else 1f, spring(dampingRatio = 0.5f, stiffness = 700f), label = "press")
    return s
}

/** Solid ink block with cream condensed caps: the primary action. */
@Composable
fun InkButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    container: Color = Palette.Ink,
    content: Color = Palette.Cream,
) {
    val src = remember { MutableInteractionSource() }
    Box(
        modifier.heightIn(min = 54.dp).scale(pressScale(src)).clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp))
            .background(if (enabled) container else container.copy(alpha = 0.35f))
            .clickable(src, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { androidx.compose.material3.Text(text.uppercase(), style = Type.Button, color = content, textAlign = TextAlign.Center) }
}

/** Outlined in ink: secondary actions. */
@Composable
fun GhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Palette.Ink) {
    val src = remember { MutableInteractionSource() }
    Box(
        modifier.heightIn(min = 44.dp).scale(pressScale(src)).border(1.dp, color, androidx.compose.foundation.shape.RoundedCornerShape(3.dp))
            .clickable(src, null, role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { androidx.compose.material3.Text(text.uppercase(), style = Type.Button.copy(fontSize = 16.sp), color = color) }
}

/** Underlined text action, like a note in the margin. */
@Composable
fun MarginLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Palette.SlateDeep) {
    androidx.compose.material3.Text(
        text, style = Type.ScriptSmall, color = color,
        modifier = modifier.clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp, horizontal = 2.dp),
    )
}

// ---------- ornaments ----------

/** A red wax seal with a pressed rim; [label] is stamped in the middle. */
@Composable
fun WaxSeal(modifier: Modifier = Modifier, label: String = "S", size: Dp = 56.dp, seed: Int = 5) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val rnd = Random(seed)
            val c = Offset(this.size.width / 2, this.size.height / 2)
            val r = this.size.minDimension / 2
            // Irregular blob of wax
            val blob = Path()
            val n = 28
            for (i in 0..n) {
                val a = 2 * PI * i / n
                val rr = r * (0.93f + rnd.nextFloat() * 0.07f)
                val p = Offset(c.x + (rr * cos(a)).toFloat(), c.y + (rr * sin(a)).toFloat())
                if (i == 0) blob.moveTo(p.x, p.y) else blob.lineTo(p.x, p.y)
            }
            blob.close()
            drawPath(blob, Brush.radialGradient(listOf(Color(0xFFC6553F), Palette.Vermilion, Palette.VermilionDeep), c.copy(x = c.x - r * .25f, y = c.y - r * .3f), r * 1.3f))
            // Pressed inner rim
            drawCircle(Palette.VermilionDeep.copy(alpha = .55f), r * 0.70f, c, style = Stroke(r * 0.07f))
            drawCircle(Color.White.copy(alpha = .14f), r * 0.66f, c.copy(x = c.x - 1f, y = c.y - 1f), style = Stroke(r * 0.03f))
        }
        androidx.compose.material3.Text(label, style = Type.Heading.copy(fontSize = (size.value * 0.42f).sp, lineHeight = (size.value * 0.42f).sp), color = Color(0xFFF6E2D6))
    }
}

/** A paper-cut red push pin, pinning whatever it sits on. */
@Composable
fun PushPin(modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Canvas(modifier.size(size, size * 1.5f)) {
        val w = this.size.width; val h = this.size.height
        // needle
        drawLine(Color(0xFF9AA0A6), Offset(w / 2, h * .62f), Offset(w / 2, h), strokeWidth = w * .09f)
        // base cap
        drawOval(Palette.VermilionDeep, Offset(w * .08f, h * .48f), Size(w * .84f, h * .2f))
        drawOval(Palette.Vermilion, Offset(w * .1f, h * .44f), Size(w * .8f, h * .2f))
        // body
        drawRect(Palette.Vermilion, Offset(w * .3f, h * .14f), Size(w * .4f, h * .36f))
        drawRect(Color(0x22000000), Offset(w * .55f, h * .14f), Size(w * .15f, h * .36f))
        // top cap
        drawOval(Color(0xFFC85A44), Offset(w * .14f, 0f), Size(w * .72f, h * .2f))
    }
}

/** Ink underline input field, like writing on a ruled line. */
@Composable
fun InkField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    color: Color = Palette.Ink,
    style: TextStyle = Type.Heading,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    Column(modifier) {
        BasicTextField(
            value = value, onValueChange = onValueChange, singleLine = true, keyboardOptions = keyboardOptions,
            textStyle = style.copy(color = color), cursorBrush = SolidColor(Palette.Vermilion),
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            decorationBox = { inner ->
                Box { if (value.isEmpty()) androidx.compose.material3.Text(placeholder, style = style, color = color.copy(alpha = .35f)); inner() }
            },
        )
        Box(Modifier.fillMaxWidth().height(1.dp).background(color.copy(alpha = .6f)))
    }
}

/** Dashed cut line, like the edge of a coupon. */
@Composable
fun DashedRule(modifier: Modifier = Modifier, color: Color = Palette.InkFaint) {
    Canvas(modifier.fillMaxWidth().height(1.dp)) {
        drawLine(color, Offset.Zero, Offset(size.width, 0f), strokeWidth = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
    }
}

/** Roman numerals for numbered steps, as on old plates. */
fun roman(n: Int): String = listOf("", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X").getOrElse(n) { n.toString() }

/** Slight, stable tilt for things that look hand-placed (photos, bubbles). */
fun tiltFor(key: String, max: Float = 4f): Float = ((key.hashCode() % 1000) / 1000f) * max

fun Modifier.handPlaced(key: String, max: Float = 3f): Modifier = this.rotate(tiltFor(key, max))

/** Progress as a line of ink filling a hairline track. */
@Composable
fun InkProgress(fraction: Float, modifier: Modifier = Modifier) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), label = "progress")
    Box(modifier.fillMaxWidth().height(3.dp).background(Palette.InkFaint)) {
        Box(Modifier.fillMaxWidth(f).height(3.dp).background(Palette.Ink))
    }
}
