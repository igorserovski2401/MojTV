package app.tiviate.ui.player

import app.tiviate.ui.theme.glass
import app.tiviate.ui.theme.glassEnter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import app.tiviate.ui.components.ChannelLogo
import app.tiviate.ui.components.Clock
import app.tiviate.ui.components.ProgressLine
import app.tiviate.ui.components.formatTime
import app.tiviate.ui.components.progressOf
import app.tiviate.ui.components.minutesLeft
import app.tiviate.ui.components.rememberNow
import app.tiviate.ui.theme.Tokens
import app.tiviate.ui.t
import app.tiviate.ui.tf

/** Bottom info bar shown while zapping: channel, now/next, progress and stream badges. */
@Composable
fun ZapBanner(
    channel: ChannelEntity,
    info: NowNext?,
    playback: PlaybackState,
    showNumber: Boolean,
    requestInfo: (String) -> Unit,
    modifier: Modifier = Modifier,
    source: String? = null,
    inCatchup: Boolean = false,
    /** The channel's place in a group that counts from 1 (discussion #56); null shows its own number. */
    number: Int? = null,
    /** The seek bar, drawn right above the channel info inside the fade: above the whole banner it floated over the
     *  fade's empty top, mid-screen on a phone held sideways (owner, 3 Dec). */
    above: @Composable () -> Unit = {},
) {
    LaunchedEffect(channel.epgRef) { channel.epgRef?.let(requestInfo) }
    val now = rememberNow()
    val settled = androidx.compose.runtime.remember(channel.id) { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(channel.id) {
        kotlinx.coroutines.delay(420)
        settled.value = true
    }
    Column(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))))
            .padding(start = Tokens.SafeMargin, end = Tokens.SafeMargin, top = 60.dp, bottom = 26.dp)
            .testTag("zap_banner"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (settled.value) above()
        ChannelInfo(channel, info, playback, showNumber, now, source, inCatchup, number, settled.value)
    }
}

@Composable
@Suppress("UNUSED_PARAMETER")
fun ChannelInfo(channel: ChannelEntity, info: NowNext?, playback: PlaybackState, showNumber: Boolean, now: Long, source: String? = null, inCatchup: Boolean = false, number: Int? = null, detailed: Boolean = true) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        ChannelLogo(channel, if (detailed) 72.dp else 42.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            val current = info?.now
            val prefix = if (showNumber) "${number ?: channel.number}   " else ""
            Text(prefix + channel.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = Tokens.Text, fontSize = Tokens.HeadingSize, fontWeight = FontWeight.SemiBold))
            if (detailed) {
                source?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = Tokens.TextSecondary, fontSize = Tokens.CaptionSize)) }
                if (current != null && !inCatchup) {
                    Text(current.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = Tokens.Text, fontSize = Tokens.TitleSize, fontWeight = FontWeight.Bold))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${formatTime(current.startMs)} – ${formatTime(current.stopMs)}", style = TextStyle(color = Tokens.Text, fontSize = Tokens.BodySize))
                        ProgressLine(progressOf(current.startMs, current.stopMs, now), Modifier.weight(1f), height = 2.dp)
                        Text(tf("%d min left", minutesLeft(current.stopMs, now)), style = TextStyle(color = Tokens.TextSecondary, fontSize = Tokens.CaptionSize))
                    }
                    info?.next?.let { next ->
                        Text(tf("Next: %s  %s", formatTime(next.startMs), next.title), style = TextStyle(color = Tokens.TextSecondary, fontSize = Tokens.BodySize), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

fun resolutionLabel(height: Int) = when {
    height >= 2000 -> "4K"
    height >= 1000 -> "1080p"
    height >= 700 -> "720p"
    height >= 540 -> "576p"
    else -> "${height}p"
}
