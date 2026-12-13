package app.tiviate.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.tiviate.player.SeekInfo
import app.tiviate.ui.t
import app.tiviate.ui.theme.Tokens
import app.tiviate.ui.theme.Glass
import app.tiviate.ui.theme.glass
import app.tiviate.ui.theme.glassEnter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.runtime.getValue

/** MojTv: how far one press of Left/Right moves in the scrub mode; held, the steps grow (10 s → 30 s → 1 min → 5 min). */
fun scrubStepMs(heldMs: Long): Long = when {
    heldMs < 1_000 -> 10_000L
    heldMs < 3_000 -> 30_000L
    heldMs < 6_000 -> 60_000L
    else -> 5 * 60_000L
}

/** Within this of the live edge the scrub mode counts as "live". */
const val SCRUB_LIVE_EDGE_MS = 8_000L

/**
 * MojTv's scrub mode (MOVE-style): while Left/Right move through live TV or the archive, the picture stands still on
 * the exact frame of the chosen place (the player seeks there at every step), and this panel shows where that is:
 * the time of day, how far behind live, and the keys. OK plays from there; it also plays by itself after a moment;
 * Back goes back to where it was.
 *
 * [targetMs] is a position in [info]'s window; [span] the archived programme (start, stop as epoch ms), if any.
 */
@Composable
fun ScrubOverlay(
    info: SeekInfo, targetMs: Long, span: Pair<Long, Long>?, title: String?, modifier: Modifier = Modifier, boundaries: List<Long> = emptyList(),
    /** TV-05: the picture at the chosen place, drawn just above the playhead (nothing while there is none: no stale picture). */
    preview: (@Composable () -> Unit)? = null,
) {
    val total = (span?.let { it.second - it.first } ?: info.durationMs).coerceAtLeast(1L)
    val targetFraction = (targetMs.toFloat() / total).coerceIn(0f, 1f)
    // The playhead glides after the remote on the follow spring instead of jumping: each press reads as a movement.
    // Read in the layout and draw phases only (offset/draw lambdas): the gliding playhead does not recompose per frame.
    val fraction = animateFloatAsState(targetFraction, Glass.follow(), label = "scrub")
    val now = System.currentTimeMillis()
    val atLive = span == null && info.live && info.durationMs - targetMs < SCRUB_LIVE_EDGE_MS
    val behindMs = if (span == null && info.live) (info.durationMs - targetMs).coerceAtLeast(0) else 0L
    // The time of day at the chosen place: the programme's start plus the place for an archive, now minus the
    // distance to live for live TV (films: the place itself).
    val timeOfDay = when {
        span != null -> clockOfDay(span.first + targetMs)
        info.live -> clockOfDay(now - behindMs)
        else -> clock(targetMs)
    }
    val windowStart = when {
        span != null -> clockOfDay(span.first).dropLast(3)
        info.live -> clockOfDay(now - info.durationMs).dropLast(3)
        else -> "0:00"
    }
    val windowEnd = when {
        span != null -> clockOfDay(span.second).dropLast(3)
        info.live -> t("Live")
        else -> clock(info.durationMs)
    }
    val accent = Tokens.Live
    val label = 64.dp
    val gap = 14.dp

    Box(modifier.fillMaxSize().testTag("scrub_overlay")) {
        // A soft fade at the bottom so the line reads on any picture; the picture itself stays visible.
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(230.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)))),
        )
        // Top: what is on at the chosen place, and how far behind live.
        Row(
            Modifier.align(Alignment.TopStart).padding(start = Tokens.SafeMargin + 4.dp, end = Tokens.SafeMargin, top = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            if (!title.isNullOrBlank()) {
                Text(title, maxLines = 1, style = TextStyle(color = Tokens.Text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold))
            }
            Row(
                Modifier.glassEnter().glass(Glass.ChipShape, strong = true).padding(horizontal = 16.dp, vertical = 6.dp).testTag("scrub_behind"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (atLive) Box(Modifier.size(8.dp).background(Tokens.Live, CircleShape))
                Text(
                    if (atLive) t("Live") else if (behindMs > 0) "−" + clock(behindMs) else timeOfDay,
                    style = TextStyle(color = Tokens.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                )
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = Tokens.SafeMargin, end = Tokens.SafeMargin, bottom = 22.dp)) {
            // The preview and the time ride above the playhead, held inside the screen at both ends.
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = label + gap).height(PREVIEW_H + 34.dp)) {
                val w = PREVIEW_W
                val span = maxWidth
                Column(Modifier.offset { androidx.compose.ui.unit.IntOffset(((span * fraction.value) - w / 2).coerceIn(0.dp, (span - w).coerceAtLeast(0.dp)).roundToPx(), 0) }.width(w).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                    if (preview != null) {
                        // The frame is drawn by the picture itself: with no picture there is no empty frame, only the time.
                        Box(Modifier.width(w).height(PREVIEW_H).testTag("scrub_preview"), contentAlignment = Alignment.Center) { preview() }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(timeOfDay, style = TextStyle(color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.testTag("scrub_time"))
                }
            }
            Spacer(Modifier.height(6.dp))
            // One line: start, what is kept, the playhead, the end (Live).
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
                Text(windowStart, modifier = Modifier.width(label), style = TextStyle(color = Tokens.Text, fontSize = 15.sp))
                BoxWithConstraints(Modifier.weight(1f).height(20.dp), contentAlignment = Alignment.CenterStart) {
                    Box(Modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.28f), RoundedCornerShape(2.dp)))
                    Box(Modifier.fillMaxWidth().height(4.dp).drawBehind { drawRoundRect(accent, size = androidx.compose.ui.geometry.Size(size.width * fraction.value, size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())) })
                    boundaries.forEach { point ->
                        Box(Modifier.offset(x = (maxWidth - 2.dp) * (point.toFloat() / total).coerceIn(0f, 1f))
                            .width(2.dp).height(10.dp).background(Color.White.copy(alpha = 0.7f)))
                    }
                    val track = maxWidth
                    Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(((track - 18.dp) * fraction.value).roundToPx(), 0) }.size(18.dp).background(Color.White, CircleShape).border(1.dp, Glass.LensRim, CircleShape))
                }
                Text(
                    windowEnd, modifier = Modifier.width(label), textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    style = TextStyle(color = Tokens.Text, fontSize = 15.sp, fontWeight = if (info.live && span == null) FontWeight.SemiBold else FontWeight.Normal),
                )
            }
        }
    }
}

private val PREVIEW_W = 200.dp
private val PREVIEW_H = 112.dp
