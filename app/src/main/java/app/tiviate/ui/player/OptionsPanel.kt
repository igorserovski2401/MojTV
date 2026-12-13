package app.tiviate.ui.player

import app.tiviate.ui.theme.glass
import app.tiviate.ui.theme.glassEnter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.TvOff
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.AvTimer
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.tv.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.launch
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import app.tiviate.data.NowNext
import app.tiviate.data.db.ChannelEntity
import app.tiviate.player.PlaybackState
import app.tiviate.ui.components.FocusSurface
import app.tiviate.ui.components.rememberNow
import app.tiviate.ui.theme.Tokens

/** One card in the options row: what it is, and its current value (e.g. "Audio" · "Hindi · Stereo"). */
data class OptionItem(val tag: String, val title: String, val value: String?, val onClick: () -> Unit)

/**
 * Fullscreen options (Down, Menu or long-press OK): what's on now, then a row of cards for the
 * picture and sound choices. Focus starts on [focusTag] — the card used last, so a picker that
 * closes hands focus back to the card that opened it.
 */
@Composable
fun OptionsPanel(
    channel: ChannelEntity?,
    info: NowNext?,
    playback: PlaybackState,
    showNumber: Boolean,
    requestInfo: (String) -> Unit,
    options: List<OptionItem>,
    focusTag: String,
    /** Shown between the channel details and the tiles (the seek bar). */
    top: @Composable () -> Unit = {},
    /** Watching a catch-up: the channel details' on-air progress line is hidden (it measures the programme on now, not the one watched). */
    inCatchup: Boolean = false,
    /** The channel's place in a group that counts from 1 (discussion #56); null shows its own number. */
    number: Int? = null,
    /** Where the row was scrolled when the panel last closed (first card, offset), so it reopens unmoved. */
    savedScroll: Pair<Int, Int>? = null,
    onLeave: (scroll: Pair<Int, Int>) -> Unit = {},
    /** A card was used (before its own action). */
    onUse: (tag: String) -> Unit = {},
    /** "Loop lists": Right on the last card goes to the first, Left on the first to the last (Reddit). */
    wrap: Boolean = false,
    /** "Show playlist and group name" (Settings): the line under the channel, also here, since phones open the options on a tap (Reddit). */
    source: String? = null,
    /** TV-05: the heading over the tiles ("Quick options", opened with ↓ from the main menu or a long OK). */
    title: String? = null,
) {
    val now = rememberNow()
    val focus = remember { FocusRequester() }
    val cardFocus = remember(options.map { it.tag }) { options.associate { it.tag to FocusRequester() } }
    var focusedCard by remember { mutableStateOf(-1) }
    var focusedTag by remember { mutableStateOf<String?>(null) }
    val wrapScope = rememberCoroutineScope()
    val start = options.indexOfFirst { it.tag == focusTag }.coerceAtLeast(0)
    // Back from a picker: the row as it was (only if the focused card is still in that view).
    val saved = savedScroll?.takeIf { start - it.first in 0..6 }
    val rowState = rememberLazyListState(saved?.first ?: firstCardShown(start), saved?.second ?: 0)
    DisposableEffect(Unit) { onDispose { onLeave(rowState.firstVisibleItemIndex to rowState.firstVisibleItemScrollOffset) } }
    LaunchedEffect(channel?.epgRef) { channel?.epgRef?.let(requestInfo) }
    LaunchedEffect(start) {
        if (start > 0 && rowState.layoutInfo.visibleItemsInfo.none { it.index == start }) rowState.scrollToItem(start)
        focusSoon(focus)
    }
    // GitHub #82: "Back to live" removes its own card; the focus would stay on nothing and the remote do nothing.
    LaunchedEffect(cardFocus) { if (focusedTag != null && focusedTag !in cardFocus) focusSoon(focus) }
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Transparent, 1f to Tokens.ScrimSoft))
            .testTag("options_panel"),
        contentAlignment = Alignment.BottomStart,
    ) {
        // MojTv: one glass sheet holds the programme and the dock; it rises into place.
        Column(
            Modifier.fillMaxWidth().padding(start = Tokens.SafeMargin, end = Tokens.SafeMargin, bottom = 22.dp)
                .glassEnter().glass(app.tiviate.ui.theme.Glass.SheetShape).padding(start = 22.dp, end = 22.dp, top = 20.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            channel?.let { ChannelInfo(it, info, playback, showNumber, now, source = source, inCatchup = inCatchup, number = number) }
            top()
            title?.let { Text(it, modifier = Modifier.padding(start = 6.dp), style = TextStyle(color = Tokens.TextSecondary, fontSize = Tokens.CaptionSize, fontWeight = FontWeight.SemiBold)) }
            // Tiles are sized so a whole number fits the width: no tile is cut at the screen edge.
            BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = 14.dp
            val perRow = ((maxWidth.value + 2f) / 122f).toInt().coerceIn(1, 7)
            val tileWidth = (maxWidth - gap * (perRow - 1) - 12.dp) / perRow
            LazyRow(
                state = rowState,
                horizontalArrangement = Arrangement.spacedBy(gap),
                // Room above the tiles: the focused one grows upwards out of the dock.
                contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 22.dp, bottom = 8.dp),
                modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
                    val last = options.lastIndex
                    val target = when {
                        !wrap || last < 1 || e.type != KeyEventType.KeyDown || e.nativeKeyEvent.repeatCount != 0 -> null
                        e.key == Key.DirectionRight && focusedCard == last -> 0
                        e.key == Key.DirectionLeft && focusedCard == 0 -> last
                        else -> null
                    } ?: return@onPreviewKeyEvent false
                    wrapScope.launch {
                        rowState.scrollToItem(target)
                        repeat(20) { if (runCatching { cardFocus.getValue(options[target].tag).requestFocus() }.isSuccess) return@launch; kotlinx.coroutines.delay(16) }
                    }
                    true
                },
            ) {
                itemsIndexed(options, key = { _, o -> o.tag }) { i, o ->
                    // MojTv dock magnification: the focused tile 1.06×, its neighbours 1.02×, grown from the bottom edge
                    // like a dock, on the glass spring; the focused tile is drawn above its neighbours.
                    val distance = if (focusedCard < 0) 99 else kotlin.math.abs(i - focusedCard)
                    val magnify = if (!app.tiviate.ui.theme.ThemeState.animations) 1f else when (distance) { 0 -> 1.06f; 1 -> 1.02f; else -> 1f }
                    val dockScale by animateFloatAsState(magnify, app.tiviate.ui.theme.Glass.follow(), label = "dock")
                    FocusSurface(
                        onClick = { onUse(o.tag); o.onClick() },
                        modifier = (if (o.tag == options[start].tag) Modifier.focusRequester(focus) else Modifier).focusRequester(cardFocus.getValue(o.tag))
                            .onFocusChanged { if (it.isFocused) { focusedCard = i; focusedTag = o.tag } }
                            .zIndex(if (distance == 0) 2f else if (distance == 1) 1f else 0f)
                            .graphicsLayer { scaleX = dockScale; scaleY = dockScale; transformOrigin = TransformOrigin(0.5f, 1f) }
                            .width(tileWidth).height(94.dp).testTag(o.tag),
                        // TV-05: the tiles sit on the one glass sheet; only the focused one shows, as the lens.
                        container = Color.Transparent,
                        shape = app.tiviate.ui.theme.Glass.CardShape,
                        scale = 1f,
                        plainFocus = true,
                    ) {
                        Column(
                            Modifier.fillMaxSize().padding(horizontal = 5.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                        ) {
                            Icon(optionIcon(o.tag), contentDescription = null, tint = Tokens.Text, modifier = Modifier.size(22.dp))
                            Text(o.title, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = TextStyle(color = Tokens.Text, fontSize = Tokens.CaptionSize, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold))
                            o.value?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = TextStyle(color = Tokens.TextSecondary, fontSize = 11.sp, lineHeight = 13.sp)) }
                        }
                    }
                }
            }
            }
        }
    }
}

/** The first card in view when the options open: the row's start while the focused card is still on screen there (GitHub #48). */
internal fun firstCardShown(focused: Int): Int = if (focused < 6) 0 else focused - 2

/** The icon for an options tile, by its tag. */
fun optionIcon(tag: String): ImageVector = when (tag) {
    "option_vod" -> Icons.Rounded.PlayArrow
    "option_recordings" -> Icons.Rounded.ViewList
    "option_radio" -> Icons.Rounded.Audiotrack
    "option_channels" -> Icons.Rounded.ViewList
    "option_guide" -> Icons.Rounded.CalendarMonth
    "option_exit_fullscreen" -> Icons.Rounded.FullscreenExit
    "option_exit" -> Icons.AutoMirrored.Rounded.ExitToApp
    "option_archive" -> Icons.Rounded.History // the guide's ↺ (GitHub #16)
    "option_playpause" -> Icons.Rounded.Pause
    "option_live" -> Icons.Rounded.LiveTv
    "option_reload" -> Icons.Rounded.Refresh
    "option_previous", "option_recent_1", "option_recent_2", "option_recent_3" -> Icons.Rounded.SkipPrevious
    "option_restart" -> Icons.Rounded.Replay
    "option_audio" -> Icons.Rounded.Audiotrack
    "option_speed" -> Icons.Rounded.Speed
    "option_subtitles" -> Icons.Rounded.Subtitles
    "option_audio_sync" -> Icons.Rounded.AvTimer
    "option_pip" -> Icons.Rounded.PictureInPictureAlt
    "option_display" -> Icons.Rounded.AspectRatio
    "option_zoom" -> Icons.Rounded.ZoomIn
    "option_quality" -> Icons.Rounded.HighQuality
    "option_stats" -> Icons.Rounded.QueryStats
    "option_sleep" -> Icons.Rounded.Bedtime
    "option_screen_off" -> Icons.Rounded.TvOff
    "option_record" -> Icons.Rounded.FiberManualRecord
    "option_multiview" -> Icons.Rounded.GridView
    "option_favorite" -> Icons.Rounded.Star
    "option_external" -> Icons.Rounded.OpenInNew
    "option_channel" -> Icons.Rounded.Tune
    "option_search" -> Icons.Rounded.Search
    "option_settings" -> Icons.Rounded.Settings
    else -> Icons.Rounded.MoreHoriz
}
