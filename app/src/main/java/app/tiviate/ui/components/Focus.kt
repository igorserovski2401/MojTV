package app.tiviate.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Surface
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import app.tiviate.ui.theme.Tokens
import app.tiviate.ui.theme.Glass
import app.tiviate.ui.theme.sweepBrush
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged

/**
 * The one focusable building block: a tv-material Surface with Tiviate's focus look
 * (cyan border, slight scale). tv-material animates these on the render thread.
 * The TV Surface only reacts to the remote's OK key, so taps and long-presses are handled here too
 * (phones and tablets); while the screen is being touched, the focus look stays off.
 */
@Composable
fun FocusSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    shape: Shape = Tokens.Shape,
    container: Color = Tokens.Surface,
    focusedContainer: Color = Tokens.Focused,
    scale: Float = Tokens.FocusScale,
    plainFocus: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val touch = LocalInputModeManager.current.inputMode == InputMode.Touch
    val click by rememberUpdatedState(onClick)
    val longClick by rememberUpdatedState(onLongClick)
    val haptics = LocalHapticFeedback.current
    val ok = remember { OkPress() }
    // MojTv: the light sweep — when a card takes the focus, a band of light crosses its glass once (Apple Wallet's
    // shine, on a remote). One card at a time, drawn in its own layer: no cost for the rest of the screen.
    var focused by remember { mutableStateOf(false) }
    val sweep = remember { Animatable(-1f) }
    LaunchedEffect(focused) {
        if (!plainFocus && focused && !touch && app.tiviate.ui.theme.ThemeState.animations && !app.tiviate.ui.theme.ThemeState.lite) {
            sweep.snapTo(-0.05f)
            sweep.animateTo(1.05f, tween(durationMillis = 640, easing = FastOutSlowInEasing))
        }
    }
    Surface(
        onClick = { if (ok.swallowClick) ok.swallowClick = false else click() },
        // The remote's long press is handled by [OkPress], which never lets the TV Surface see a held OK; passing it
        // here keeps the long-click action for TalkBack and Switch Access.
        onLongClick = onLongClick,
        modifier = modifier.onFocusChanged { focused = it.isFocused }.onPreviewKeyEvent { ok.consume(it.nativeKeyEvent, longClick) }.pointerInput(Unit) {
            detectTapGestures(
                onTap = { haptics.performHapticFeedback(HapticFeedbackType.VirtualKey); click() },
                onLongPress = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    longClick?.invoke() ?: click()
                },
            )
        },
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = container,
            focusedContainerColor = if (touch) container else focusedContainer,
            pressedContainerColor = focusedContainer,
            contentColor = Tokens.Text,
            focusedContentColor = Tokens.Text,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = if (app.tiviate.ui.theme.ThemeState.animations && !touch) scale else 1f),
        // MojTv glass: a hairline rim at rest; focused, the rim catches the light and runs into the accent colour.
        border = ClickableSurfaceDefaults.border(
            border = if (plainFocus) Border.None else Border(BorderStroke(1.dp, Glass.RestRim), shape = shape),
            // TV-05: a plain row's focus is the lens too (bright glass with a white edge), so it reads without colour.
            focusedBorder = when {
                touch -> Border.None
                plainFocus -> Border(BorderStroke(1.dp, Glass.LensRim), shape = shape)
                else -> Border(BorderStroke(Tokens.FocusBorder, Glass.FocusRim), shape = shape)
            },
        ),
        // One soft shadow under the focused card only (the tvOS lift); none at rest, so lists stay cheap to draw.
        glow = ClickableSurfaceDefaults.glow(
            glow = Glow.None,
            focusedGlow = if (plainFocus || touch || !app.tiviate.ui.theme.ThemeState.animations) Glow.None else Glow(elevationColor = Color.Black.copy(alpha = 0.55f), elevation = 10.dp),
            pressedGlow = Glow.None,
        ),
        content = {
            content()
            if (!plainFocus && focused && !touch) Box(
                Modifier.matchParentSize().drawBehind {
                    val p = sweep.value
                    if (p > 0f && p < 1f) drawRect(sweepBrush(p, size.width, size.height))
                },
            )
        },
    )
}

/**
 * One card's view of the remote's OK key. A release only counts on the card that saw the press: a held OK that
 * opened a menu used to "click" the menu's first item (Add to favourites) when it was let go, because the TV
 * Surface clicks on any release. The long press is detected here too: the TV Surface's own long-press flag stayed
 * set when the release went to the menu, and the card's next short press was then lost.
 */
internal class OkPress {
    private var down = false
    private var longFired = false
    /** The release that ends a long press: the TV Surface reports it as a click, which is dropped. */
    var swallowClick = false

    /** True when [e] must not reach the TV Surface. */
    fun consume(e: android.view.KeyEvent, onLong: (() -> Unit)?): Boolean {
        if (e.keyCode != android.view.KeyEvent.KEYCODE_DPAD_CENTER && e.keyCode != android.view.KeyEvent.KEYCODE_ENTER &&
            e.keyCode != android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) return false
        return when (e.action) {
            android.view.KeyEvent.ACTION_DOWN -> when {
                e.repeatCount == 0 -> { down = true; longFired = false; swallowClick = false; false }
                !down -> true // a hold that began on another card
                onLong != null && !longFired -> { longFired = true; onLong(); true }
                else -> true
            }
            android.view.KeyEvent.ACTION_UP -> if (!down) true else { down = false; swallowClick = longFired; false }
            else -> false
        }
    }
}

/**
 * Room for a focused card to grow (scale and ring) past a row's edges: a lazy row clips at its bounds, which cut the
 * first card's side off (Sports, Movies & Series; owner and GitHub #49). Pair with [FocusRoom] as the row's contentPadding
 * so the cards stay where they were.
 */
fun Modifier.roomForFocus(): Modifier = layout { measurable, constraints ->
    val extra = FOCUS_ROOM.roundToPx()
    val wide = if (constraints.hasBoundedWidth) constraints.copy(minWidth = constraints.minWidth + 2 * extra, maxWidth = constraints.maxWidth + 2 * extra) else constraints
    val p = measurable.measure(wide)
    layout((p.width - 2 * extra).coerceAtLeast(0), p.height) { p.place(-extra, 0) }
}

private val FOCUS_ROOM = 14.dp
val FocusRoom = androidx.compose.foundation.layout.PaddingValues(horizontal = FOCUS_ROOM)
