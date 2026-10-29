package app.sendu.ui.design

import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.sendu.R

/**
 * Sendu's look: an old natural-history plate. Cream paper, slate-blue watercolour, inked engravings,
 * tall condensed titles with a handwritten script beside them, and a single vermilion accent
 * (wax seals, push pins) for the things you act on.
 */
object Palette {
    val Cream = Color(0xFFF3ECDC)
    val CreamDeep = Color(0xFFE6DAC0)
    val Slate = Color(0xFF8093A8)
    val SlateDeep = Color(0xFF5E7389)
    val SlateMist = Color(0xFFA9B7C7)
    val Ink = Color(0xFF34485F)
    val InkSoft = Color(0xFF6B7B8D)
    val InkFaint = Color(0x3334485F)
    val Vermilion = Color(0xFFB4432F)
    val VermilionDeep = Color(0xFF8A2F22)
    val Moss = Color(0xFF6E8063)

    /** Muted plate colours for people's medallions: fill to text. */
    val Cameo = listOf(
        Color(0xFFDCC0B4) to Color(0xFF6E3F36), // dusty rose
        Color(0xFFC3CCB2) to Color(0xFF45533A), // sage
        Color(0xFFB9C6D4) to Color(0xFF34485F), // slate
        Color(0xFFE4CF9E) to Color(0xFF6A521F), // ochre
        Color(0xFFCCC3DA) to Color(0xFF4A4163), // lavender
        Color(0xFFE3C2A5) to Color(0xFF6B4528), // apricot
    )
}

@OptIn(ExperimentalTextApi::class)
private fun variable(res: Int, weight: Int) = Font(
    res, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Tall condensed titles (Big Shoulders Display), handwritten accents (Marck Script), quiet body (Jost). */
object Fonts {
    val Display = FontFamily(variable(R.font.big_shoulders, 300), variable(R.font.big_shoulders, 400), variable(R.font.big_shoulders, 600))
    val Script = FontFamily(Font(R.font.marck_script))
    val Body = FontFamily(variable(R.font.jost, 300), variable(R.font.jost, 400), variable(R.font.jost, 500))
}

object Type {
    val Hero = TextStyle(fontFamily = Fonts.Display, fontWeight = FontWeight(300), fontSize = 76.sp, lineHeight = 70.sp, letterSpacing = (-0.01).em)
    val Title = TextStyle(fontFamily = Fonts.Display, fontWeight = FontWeight(300), fontSize = 48.sp, lineHeight = 46.sp)
    val Heading = TextStyle(fontFamily = Fonts.Display, fontWeight = FontWeight(400), fontSize = 30.sp, lineHeight = 30.sp, letterSpacing = 0.01.em)
    val Small = TextStyle(fontFamily = Fonts.Display, fontWeight = FontWeight(400), fontSize = 20.sp, lineHeight = 22.sp, letterSpacing = 0.04.em)
    val Script = TextStyle(fontFamily = Fonts.Script, fontSize = 26.sp, lineHeight = 30.sp)
    val ScriptSmall = TextStyle(fontFamily = Fonts.Script, fontSize = 19.sp, lineHeight = 22.sp)
    val Body = TextStyle(fontFamily = Fonts.Body, fontWeight = FontWeight(400), fontSize = 15.sp, lineHeight = 22.sp)
    val BodySmall = TextStyle(fontFamily = Fonts.Body, fontWeight = FontWeight(400), fontSize = 13.sp, lineHeight = 18.sp)
    /** Small-caps style labels: "YOUR MEMORIES", "UPLOAD AFTER". */
    val Label = TextStyle(fontFamily = Fonts.Body, fontWeight = FontWeight(500), fontSize = 11.sp, letterSpacing = 0.22.em)
    val Button = TextStyle(fontFamily = Fonts.Display, fontWeight = FontWeight(600), fontSize = 19.sp, letterSpacing = 0.12.em)
}

/** Material components (dialogs, text fields, switches) pick these up so they match the plates. */
val SenduTypography = Typography(
    displayLarge = Type.Hero, headlineLarge = Type.Title, headlineMedium = Type.Heading,
    titleLarge = Type.Heading, titleMedium = Type.Small, titleSmall = Type.Label,
    bodyLarge = Type.Body, bodyMedium = Type.Body, bodySmall = Type.BodySmall,
    labelLarge = Type.Button, labelMedium = Type.Label, labelSmall = Type.Label,
)
