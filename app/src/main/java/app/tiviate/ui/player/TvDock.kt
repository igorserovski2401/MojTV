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
    GlassMenu(items, focusTag, onFocusTag, onMore, restart, channel?.name)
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
