package app.tiviate.ui.player

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.ViewTimeline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import app.tiviate.data.NowNext
import app.tiviate.data.db.ChannelEntity
import app.tiviate.ui.components.formatTime
import app.tiviate.ui.components.progressOf
import app.tiviate.ui.components.rememberNow
import app.tiviate.ui.t
import app.tiviate.ui.theme.Glass
import app.tiviate.ui.theme.ThemeState
import app.tiviate.ui.theme.Tokens
import app.tiviate.ui.theme.glass
import app.tiviate.ui.theme.glassEnter
import app.tiviate.ui.theme.glassLens
import kotlinx.coroutines.launch

/**
 * TV-05: shown once, the first time a channel plays: the keys of the remote in five lines, low on the screen, for about
 * nine seconds. It takes no key: everything works while it is up.
 */
@Composable
fun RemoteCoach(mode: app.tiviate.data.UpDownMode, backToPrevious: Boolean) {
    val lines = buildList {
        if (mode == app.tiviate.data.UpDownMode.UP_RECENT_DOWN_MENU) {
            add("▲" to t("Recently watched")); add("▼" to t("Menu"))
        } else add("▲ ▼" to t("Change channel"))
        add("OK" to t("Channel list"))
        if (mode == app.tiviate.data.UpDownMode.TV_ZAP) add(t("Hold OK") to t("Menu and options"))
        // TV-05c: the way in that needs no long press (TiviMate's): OK, then Left twice.
        if (mode == app.tiviate.data.UpDownMode.TV_ZAP) add("OK ◀ ◀" to t("Main menu"))
        add("◀ ▶" to t("Rewind and forward"))
        if (backToPrevious) add(t("Back") to t("Previous channel"))
    }
    Box(Modifier.fillMaxSize().testTag("remote_coach"), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier.padding(bottom = 40.dp).glassEnter(rise = 12.dp).glass(RoundedCornerShape(28.dp), strong = true).padding(horizontal = 30.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(t("Your remote in MojTv"), style = TextStyle(color = Tokens.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold))
            lines.forEach { (key, what) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(Modifier.widthIn(min = 92.dp).glassLens(RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 5.dp), contentAlignment = Alignment.Center) {
                        Text(key, maxLines = 1, style = TextStyle(color = Tokens.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold))
                    }
                    Text(what, style = TextStyle(color = Tokens.Text, fontSize = 17.sp))
                }
            }
        }
    }
}

/** One destination of the TV main menu. */
data class DockItem(val tag: String, val label: String, val icon: ImageVector, val onClick: () -> Unit)

/** The main menu's destinations, in their standard order (TV-05): only the ones this profile and playlist allow. */
object DockTags {
    const val LIVE = "dock_live"
    const val GUIDE = "dock_guide"
    const val DISCOVER = "dock_discover"
    const val RADIO = "dock_radio"
    const val LIBRARY = "dock_library"
    const val SETTINGS = "dock_settings"
    val ORDER = listOf(LIVE, GUIDE, DISCOVER, RADIO, LIBRARY, SETTINGS)

    fun icon(tag: String): ImageVector = when (tag) {
        LIVE -> Icons.Rounded.Tv
        GUIDE -> Icons.Rounded.ViewTimeline
        DISCOVER -> Icons.Rounded.Explore
        RADIO -> Icons.Rounded.Radio
        LIBRARY -> Icons.Rounded.SmartDisplay
        else -> Icons.Rounded.Settings
    }

    /** The menu's own destinations: the quick options leave these out on the TV profile (they are one ↓ above). */
    val NAVIGATION_OPTIONS = setOf("option_vod", "option_recordings", "option_radio", "option_channels", "option_guide", "option_settings")
}

/**
 * TV-05 main menu (↓ from the picture): the programme on now in a soft fade, and below it one floating glass bar with
 * the six destinations, evenly spread, each an icon with a short label. There is one visible focus: a clear glass lens
 * that glides to the focused destination, stretches a little on the way (the leading edge is quicker than the trailing
 * one) and settles in about 200 ms. ↓ in the menu opens the quick options; Back (or ↑) closes it.
 *
 * Input is taken at once; the lens only follows. With "Animations" off it jumps.
 */
@Composable
fun TvDock(
    channel: ChannelEntity?,
    info: NowNext?,
    items: List<DockItem>,
    /** TV-05: "Watch from the start" for the programme on now (null: no archive for it). ↑ from the bar reaches it. */
    restart: (() -> Unit)? = null,
    focusTag: String,
    requestInfo: (String) -> Unit,
    onFocusTag: (String) -> Unit,
    onMore: () -> Unit,
    onClose: () -> Unit,
    showNumber: Boolean,
    inCatchup: Boolean,
    number: Int? = null,
) {
    val now = rememberNow()
    LaunchedEffect(channel?.epgRef) { channel?.epgRef?.let(requestInfo) }
    val requesters = remember(items.map { it.tag }) { items.associate { it.tag to FocusRequester() } }
    val restartFocus = remember { FocusRequester() }
    val start = items.indexOfFirst { it.tag == focusTag }.coerceAtLeast(0)
    LaunchedEffect(requesters) { items.getOrNull(start)?.let { requesters[it.tag]?.let { r -> focusSoon(r) } } }

    // Where each destination sits in the bar (px), and the lens's two edges following the focused one.
    val bounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }
    var focused by remember { mutableIntStateOf(-1) }
    val left = remember { Animatable(0f) }
    val right = remember { Animatable(0f) }
    var lensShown by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(focused, bounds[focused]) {
        val (x, w) = bounds[focused] ?: return@LaunchedEffect
        if (!lensShown || !ThemeState.animations || ThemeState.lite) {
            left.snapTo(x); right.snapTo(x + w); lensShown = true
            return@LaunchedEffect
        }
        val movingRight = x > left.value
        // The leading edge is quicker: the lens stretches towards the target, then the trailing edge catches up.
        val lead = spring<Float>(dampingRatio = 0.8f, stiffness = 1500f)
        val trail = spring<Float>(dampingRatio = 0.74f, stiffness = 700f)
        scope.launch { left.animateTo(x, if (movingRight) trail else lead) }
        scope.launch { right.animateTo(x + w, if (movingRight) lead else trail) }
    }

    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.48f to Color.Transparent, 1f to Color(0xF208090D)))
            .testTag("tv_dock"),
        contentAlignment = Alignment.BottomStart,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(start = Tokens.SafeMargin + 4.dp, end = Tokens.SafeMargin + 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            channel?.let { DockProgramme(it, info, now, showNumber, inCatchup, number) }
            restart?.let { onRestart ->
                DockPill(androidx.compose.material.icons.Icons.Rounded.Replay, t("Watch from the start"), Modifier.focusRequester(restartFocus).testTag("dock_restart"), onRestart)
            }
            Box(
                Modifier.fillMaxWidth().glassEnter(rise = 12.dp)
                    .glass(RoundedCornerShape(34.dp))
                    .padding(6.dp)
                    .testTag("tv_dock_bar"),
            ) {
                // The lens, under the destinations.
                if (lensShown && focused >= 0) {
                    // The edges are read in the layout phase only: the gliding lens never recomposes the menu per frame.
                    Box(
                        Modifier
                            .layout { measurable, constraints ->
                                val w = (right.value - left.value).coerceAtLeast(0f).toInt()
                                val h = DockHeight.roundToPx()
                                val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
                                layout(constraints.maxWidth, h) { placeable.place(left.value.toInt(), 0) }
                            }
                            .glassLens(RoundedCornerShape(28.dp))
                            .testTag("tv_dock_lens"),
                    )
                }
                Row(Modifier.fillMaxWidth().height(DockHeight)) {
                    items.forEachIndexed { i, item ->
                        DockButton(
                            item = item,
                            focused = focused == i,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                                .onPlaced { bounds[i] = it.positionInParent().x to it.size.width.toFloat() }
                                .focusRequester(requesters.getValue(item.tag))
                                .onFocusChanged { if (it.isFocused) { focused = i; onFocusTag(item.tag) } },
                            onMore = onMore,
                            onClose = if (restart != null) ({ runCatching { restartFocus.requestFocus() }; Unit }) else onClose,
                        )
                    }
                }
            }
            // The quick options are always one visible step away.
            Text(
                t("↓ More options"),
                modifier = Modifier.align(Alignment.CenterHorizontally),
                style = TextStyle(color = Tokens.TextSecondary.copy(alpha = 0.8f), fontSize = 12.sp),
            )
        }
    }
}

private val DockHeight: Dp = 66.dp

/** A glass pill button over the picture (the focus is the lens; OK acts on release). */
@Composable
private fun DockPill(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    var okDown by remember { mutableStateOf(false) }
    Row(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e ->
                val n = e.nativeKeyEvent
                when (n.keyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        if (n.action == AndroidKeyEvent.ACTION_DOWN && n.repeatCount == 0) okDown = true
                        else if (n.action == AndroidKeyEvent.ACTION_UP) { if (okDown) onClick(); okDown = false }
                        true
                    }
                    else -> false
                }
            }
            .pointerInput(label) { detectTapGestures { onClick() } }
            .focusable()
            .then(if (focused) Modifier.glassLens(RoundedCornerShape(24.dp)) else Modifier.glass(RoundedCornerShape(24.dp)))
            .padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        Text(label, style = TextStyle(color = Color.White, fontSize = 15.sp, fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium))
    }
}

@Composable
private fun DockButton(item: DockItem, focused: Boolean, modifier: Modifier, onMore: () -> Unit, onClose: () -> Unit) {
    // OK acts on its release, and only after a press that began here: a held OK never fires when it is let go.
    var okDown by remember { mutableStateOf(false) }
    var okLong by remember { mutableStateOf(false) }
    Column(
        modifier
            .semantics { contentDescription = item.label; role = Role.Button; selected = focused }
            .testTag(item.tag)
            .onPreviewKeyEvent { e ->
                val n = e.nativeKeyEvent
                when (n.keyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        if (n.action == AndroidKeyEvent.ACTION_DOWN) {
                            if (n.repeatCount == 0) { okDown = true; okLong = false } else okLong = true
                        } else if (n.action == AndroidKeyEvent.ACTION_UP) {
                            if (okDown && !okLong) item.onClick()
                            okDown = false
                        }
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> { if (n.action == AndroidKeyEvent.ACTION_DOWN && n.repeatCount == 0) onMore(); true }
                    AndroidKeyEvent.KEYCODE_DPAD_UP -> { if (n.action == AndroidKeyEvent.ACTION_DOWN && n.repeatCount == 0) onClose(); true }
                    else -> false
                }
            }
            .pointerInput(item.tag) { detectTapGestures { item.onClick() } }
            .focusable(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        val tint = if (focused) Color.White else Color.White.copy(alpha = 0.82f)
        Icon(item.icon, contentDescription = null, tint = tint, modifier = Modifier.size(if (focused) 27.dp else 25.dp))
        Text(
            item.label, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 6.dp),
            style = TextStyle(color = tint, fontSize = 14.sp, fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium),
        )
    }
}

/** What's on, above the menu: channel · LIVE, the title, and one progress line between start and end. */
@Composable
private fun DockProgramme(channel: ChannelEntity, info: NowNext?, now: Long, showNumber: Boolean, inCatchup: Boolean, number: Int?) {
    Column(Modifier.padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val prefix = if (showNumber) "${number ?: channel.number}  " else ""
            Text(prefix + channel.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = Tokens.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold))
            LiveMark(inCatchup)
        }
        val current = info?.now
        Text(
            current?.title ?: channel.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 720.dp),
            style = TextStyle(color = Tokens.Text, fontSize = 30.sp, fontWeight = FontWeight.Bold),
        )
        if (current != null && !inCatchup) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(formatTime(current.startMs), style = TextStyle(color = Tokens.Text, fontSize = 14.sp))
                LineProgress(progressOf(current.startMs, current.stopMs, now), Modifier.width(230.dp))
                Text(formatTime(current.stopMs), style = TextStyle(color = Tokens.Text, fontSize = 14.sp))
            }
        }
    }
}

/** "● LIVE" (or "● Catch-up"): the dot carries the live colour, the word stays white so it reads on any picture. */
@Composable
internal fun LiveMark(inCatchup: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(7.dp).background(Tokens.Live, CircleShape))
        Text(
            if (inCatchup) t("Catch-up") else t("Live").uppercase(),
            style = TextStyle(color = Tokens.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp),
        )
    }
}

/** A thin rounded progress line in the live colour. */
@Composable
internal fun LineProgress(progress: Float, modifier: Modifier = Modifier, height: Dp = 3.dp) {
    Box(modifier.height(height).background(Color.White.copy(alpha = 0.26f), RoundedCornerShape(height))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(Tokens.Live, RoundedCornerShape(height)))
    }
}

/**
 * ↑ from the picture (TV-05): the channels watched last, newest first, in a narrow glass column on the left. OK switches,
 * Back closes. The playing channel is not in it.
 */
@Composable
fun RecentChannels(
    channels: List<ChannelEntity>,
    nowNext: Map<String, NowNext>,
    requestInfo: (List<String>) -> Unit,
    favorites: Set<String>,
    showNumbers: Boolean,
    onTune: (ChannelEntity) -> Unit,
) {
    val now = rememberNow()
    val first = remember { FocusRequester() }
    LaunchedEffect(channels.map { it.id }) {
        requestInfo(channels.mapNotNull { it.epgRef })
        if (channels.isNotEmpty()) focusSoon(first)
    }
    val empty = remember { FocusRequester() }
    LaunchedEffect(channels.isEmpty()) { if (channels.isEmpty()) focusSoon(empty) }
    Box(Modifier.fillMaxSize().testTag("recent_channels")) {
        Column(
            Modifier.padding(start = 14.dp, top = 14.dp, bottom = 14.dp).width(360.dp)
                .glassEnter(rise = 10.dp).glass(RoundedCornerShape(26.dp), strong = true)
                .padding(horizontal = 12.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(t("Recently watched"), modifier = Modifier.padding(start = 10.dp, bottom = 8.dp), style = TextStyle(color = Tokens.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold))
            if (channels.isEmpty()) {
                Text(
                    t("No channels watched yet"),
                    modifier = Modifier.padding(10.dp).focusRequester(empty).focusable(),
                    style = TextStyle(color = Tokens.TextSecondary, fontSize = Tokens.BodySize),
                )
            }
            channels.forEachIndexed { i, ch ->
                ChannelRow(
                    channel = ch,
                    isPlaying = false,
                    isFavorite = ch.stableKey in favorites,
                    info = ch.epgRef?.let(nowNext::get),
                    now = now,
                    showNumber = showNumbers,
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                    onClick = { onTune(ch) },
                )
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}
