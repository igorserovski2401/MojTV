package app.tiviate.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tiviate.data.AppSettings
import app.tiviate.data.BackgroundTheme
import app.tiviate.data.ClockSize
import app.tiviate.data.LogoStyle

/**
 * Appearance chosen in Settings → Appearance. Compose state, so anything reading [Tokens] redraws
 * when the viewer changes a colour, transparency or style — no restart needed.
 */
object ThemeState {
    var accent by mutableStateOf(Color(0xFFE6007E))
    var background by mutableStateOf(BackgroundTheme.DARK)
    /** 0 (solid) … 60 % see-through panels. */
    var transparency by mutableStateOf(0)
    var animations by mutableStateOf(true)
    /**
     * TV-05 light mode: on a weak device (the Chromecast HD profile, or a low-memory box) panels appear without the
     * rise, the focus lens jumps instead of gliding and the light sweep is left out, so input never waits for a frame.
     */
    var lite by mutableStateOf(false)
    /** Set once at start from ActivityManager.isLowRamDevice. */
    var lowRamDevice = false
    var logoStyle by mutableStateOf(LogoStyle.ROUNDED)
    var twoLineNames by mutableStateOf(false)
    var twoLineTitles by mutableStateOf(false)
    var clockSize by mutableStateOf(ClockSize.MEDIUM)
    var clockShowDate by mutableStateOf(false)
    var loadingSpinner by mutableStateOf(true)
    var guideLogosFirst by mutableStateOf(false)
    var bigLogos by mutableStateOf(false)
    var onlineLogos by mutableStateOf(true)

    fun apply(s: AppSettings) {
        loadingSpinner = s.loadingSpinner
        guideLogosFirst = s.guideLogosFirst
        bigLogos = s.bigLogos
        onlineLogos = s.onlineLogos
        app.tiviate.ui.components.OnlineLogos.enabled = s.onlineLogos
        accent = Color(s.accent.argb)
        background = s.backgroundTheme
        transparency = s.panelTransparency.coerceIn(0, 60)
        animations = s.animations
        lite = s.hdProfile || lowRamDevice
        logoStyle = s.logoStyle
        twoLineNames = s.twoLineNames
        twoLineTitles = s.twoLineTitles
        clockSize = s.clockSize
        clockShowDate = s.clockShowDate
    }
}

/** Tiviate's own visual language, derived from the app logo (deep navy, blue → cyan). */
object Tokens {
    val Background: Color get() = when (ThemeState.background) {
        BackgroundTheme.DARK -> Color(0xFF08090D) // TV-05: deep neutral night
        BackgroundTheme.BLACK -> Color(0xFF000000)
        BackgroundTheme.BLUE_GREY -> Color(0xFF0F1720)
    }
    val Surface: Color get() = when (ThemeState.background) {
        BackgroundTheme.DARK -> Color(0xFF121216)
        BackgroundTheme.BLACK -> Color(0xFF0B0B0B)
        BackgroundTheme.BLUE_GREY -> Color(0xFF18232E)
    }
    val Raised: Color get() = when (ThemeState.background) {
        BackgroundTheme.DARK -> Color(0xFF212125)
        BackgroundTheme.BLACK -> Color(0xFF171717)
        BackgroundTheme.BLUE_GREY -> Color(0xFF223140)
    }
    val Outline: Color get() = when (ThemeState.background) {
        BackgroundTheme.DARK -> Color(0xFF48484E)
        BackgroundTheme.BLACK -> Color(0xFF282828)
        BackgroundTheme.BLUE_GREY -> Color(0xFF2E3F50)
    }
    val Text = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFB8BAC4)
    // MojTv: MOVE-like purple → magenta instead of blue → cyan.
    val Blue = Color(0xFF6A2BE8)

    /** The accent colour (named Cyan for its default). */
    val Cyan: Color get() = ThemeState.accent
    val Danger = Color(0xFFFF5A6E)
    /** The playing ("live") channel: its own colour, different from the focus. */
    val Live = Color(0xFFFF2D78) // TV-05: live status and progress
    /** The playing channel's outline: a light green, so the yellow selection stands out over it. */
    val LiveSoft = Color(0xFF9BEFC0).copy(alpha = 0.6f)
    /** The channel the viewer is moving through with Up/Down in the guide: yellow, noticed at once. */
    val Selector = Color(0xFFFFD23F)

    /** Panel backgrounds over video; "UI transparency" makes them more see-through. */
    // Neutral black (not the navy background) so panels over the video never tint the picture blue.
    val Scrim: Color get() = Color(0xFF0E0A18).copy(alpha = 0.80f * (1f - ThemeState.transparency / 100f)) // MojTv: violet glass, not black
    val ScrimSoft: Color get() = Color(0xFF0E0A18).copy(alpha = 0.55f * (1f - ThemeState.transparency / 100f))

    val BrandGradient: Brush get() = Brush.horizontalGradient(listOf(Blue, Cyan))

    /** TVs draw Tiviate at 960 × 540 dp (2× on a 1080p panel), so margins stay small: 24 dp = 48 px. */
    val SafeMargin = 24.dp
    val Radius = 18.dp // MojTv: rounder, as on Apple TV
    val Shape = RoundedCornerShape(Radius)
    val SmallShape = RoundedCornerShape(14.dp)
    val PillShape = RoundedCornerShape(50)

    /** Focused rows and cards: a glow of the accent over the raised surface (white text stays readable). */
    // MojTv: the focused card is the glass lit from inside (white), with the accent in its rim (see Glass).
    val Focused: Color get() = Glass.LensBody // TV-05: the focus is the glass lens, not a grey block
    /** The selected (current) item when not focused: a faint accent tint. */
    val Selected: Color get() = Cyan.copy(alpha = 0.12f).compositeOver(Surface)

    val LogoShape: Shape get() = when (ThemeState.logoStyle) {
        LogoStyle.ROUNDED -> SmallShape
        LogoStyle.SQUARE -> RectangleShape
        LogoStyle.CIRCLE -> CircleShape
    }

    /** Focused items grow slightly; "Animations" off keeps them still. */
    val FocusScale: Float get() = if (ThemeState.animations) 1.06f else 1f // MojTv: the tvOS "lift"
    val FocusBorder = 2.dp

    /** All UI motion stays short and simple so TV GPUs never drop frames. */
    const val MotionMs = 280 // MojTv: Glass.StandardMs
    // MojTv: the signature glass spring everywhere (motion-design: one curve for 80 % of the motion).
    fun <T> motion(): FiniteAnimationSpec<T> = if (ThemeState.animations) Glass.spring() else snap()

    val TitleSize = 24.sp
    val HeadingSize = 18.sp
    val BodySize = 15.sp
    val CaptionSize = 12.sp
}
