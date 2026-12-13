package app.tiviate.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * MojTv "Liquid Glass": the look of every panel, card and badge over the picture.
 *
 * Real frosted blur of the video behind a panel is not available on Android TV (the picture is a hardware SurfaceView
 * that apps can't read back), so the glass is built from what TV GPUs draw for free: a dark tinted body, a light
 * gradient that is brighter at the top (light falls from above), and a rim whose top-left edge catches the light and
 * whose bottom-right edge glints back — the two things the eye reads as "glass".
 *
 * Motion identity (motion-design skill, "Premium" personality with glass physics):
 *  - signature curve: one spring, critically damped enough to never wobble ([spring]);
 *  - three durations: quick 120 ms (feedback), standard 280 ms (cards), slow 460 ms (sheets);
 *  - one entrance: rise 18 dp, scale 0.97 → 1, fade in ([glassEnter]); exits are quicker than entrances.
 */
object Glass {
    /** TV-05 smoke glass: a neutral dark body (no colour cast on the picture), see-through so the picture stays alive. */
    val Tint: Color get() = Color(0xFF15171E).copy(alpha = 0.70f * (1f - ThemeState.transparency / 100f))
    val TintStrong: Color get() = Color(0xFF111319).copy(alpha = 0.92f * (1f - ThemeState.transparency / 100f))

    /** Light falling on the glass from above, fading out towards the bottom. */
    val Fill: Brush = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.13f), 0.55f to Color.White.copy(alpha = 0.04f), 1f to Color.White.copy(alpha = 0.02f))

    /** The rim: an asymmetric bright edge at the top (where the light hits), almost gone at the sides and bottom. */
    val Rim: Brush = Brush.verticalGradient(
        0f to Color.White.copy(alpha = 0.50f),
        0.14f to Color.White.copy(alpha = 0.14f),
        1f to Color.White.copy(alpha = 0.06f),
    )

    /** A focused card's rim: the lens's white edge (the focus reads without any colour). */
    val FocusRim: Brush get() = LensRim

    /** Hairline rim for cards at rest. */
    val RestRim: Brush = Brush.verticalGradient(
        0f to Color.White.copy(alpha = 0.16f),
        1f to Color.White.copy(alpha = 0.04f),
    )

    /** The focus lens: a brighter, clearer piece of glass that slides to the focused item (see TvDock and Focus). */
    val LensBody: Color = Color.White.copy(alpha = 0.17f)
    val LensFill: Brush = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.22f), 0.5f to Color.White.copy(alpha = 0.08f), 1f to Color.White.copy(alpha = 0.12f))
    val LensRim: Brush = Brush.verticalGradient(
        0f to Color.White.copy(alpha = 0.95f),
        0.35f to Color.White.copy(alpha = 0.35f),
        1f to Color.White.copy(alpha = 0.55f),
    )

    /** A focused card's body: the glass lit from inside. */
    val FocusFill: Color = LensBody

    val SheetShape = RoundedCornerShape(28.dp)
    val CardShape = RoundedCornerShape(18.dp)
    val ChipShape = RoundedCornerShape(50)

    const val QuickMs = 120
    const val StandardMs = 280
    const val SlowMs = 460

    /** The signature spring: settles in about 300 ms, no visible bounce (glass is rigid, not rubber). */
    fun <T> spring(): FiniteAnimationSpec<T> = androidx.compose.animation.core.spring(dampingRatio = 0.86f, stiffness = 380f)

    /** The lens gliding to the focus: settles in about 200 ms with a slight give (TV-05: 180–240 ms). */
    fun <T> lens(): FiniteAnimationSpec<T> = androidx.compose.animation.core.spring(dampingRatio = 0.78f, stiffness = 900f)

    /** For things that follow the remote (the scrub lens, the dock): quicker, still without bounce. */
    fun <T> follow(): FiniteAnimationSpec<T> = androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow * 2.2f)
}

/** A glass panel: tinted body, light from above, the catching rim. */
fun Modifier.glass(shape: Shape = Glass.SheetShape, strong: Boolean = false, rim: Dp = 1.dp): Modifier =
    this
        .background(if (strong) Glass.TintStrong else Glass.Tint, shape)
        .background(Glass.Fill, shape)
        .border(rim, Glass.Rim, shape)

/**
 * The one entrance: the panel rises a little, grows from 97 % and fades in on the signature spring. Off with
 * "Animations" off. Read in the layer, so the animation never recomposes the panel's content.
 */
@Composable
fun Modifier.glassEnter(rise: Dp = 18.dp): Modifier {
    if (!ThemeState.animations || ThemeState.lite) return this
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, Glass.spring()) }
    val risePx = with(LocalDensity.current) { rise.toPx() }
    return this.graphicsLayer {
        val p = progress.value
        alpha = p.coerceIn(0f, 1f)
        translationY = (1f - p) * risePx
        val s = 0.97f + 0.03f * p
        scaleX = s
        scaleY = s
    }
}

/** A diagonal band of light at [progress] (−0.4 … 1.4 crosses the card once), for the focus light sweep. */
fun sweepBrush(progress: Float, width: Float, height: Float): Brush {
    val band = width * 0.45f
    val x = progress * (width + band) - band
    return Brush.linearGradient(
        0f to Color.Transparent,
        0.5f to Color.White.copy(alpha = 0.22f),
        1f to Color.Transparent,
        start = Offset(x, 0f),
        end = Offset(x + band, height),
    )
}

/** The focus lens drawn on its own (the dock's sliding lens, a focused row): clear bright glass with a white top edge. */
fun Modifier.glassLens(shape: Shape = Glass.ChipShape): Modifier =
    this
        .background(Glass.LensBody, shape)
        .background(Glass.LensFill, shape)
        .border(1.dp, Glass.LensRim, shape)
