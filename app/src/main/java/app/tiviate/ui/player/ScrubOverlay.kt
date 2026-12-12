package app.tiviate.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
fun ScrubOverlay(info: SeekInfo, targetMs: Long, span: Pair<Long, Long>?, title: String?, modifier: Modifier = Modifier, boundaries: List<Long> = emptyList()) {
    val total = (span?.let { it.second - it.first } ?: info.durationMs).coerceAtLeast(1L)
    val targetFraction = (targetMs.toFloat() / total).coerceIn(0f, 1f)
    // The lens glides after the remote on the follow spring instead of jumping: each press reads as a movement.
    val fraction by animateFloatAsState(targetFraction, Glass.follow(), label = "scrub")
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
    val accent = Tokens.Live

    Box(modifier.fillMaxSize().testTag("scrub_overlay")) {
        // A soft dark fade at the bottom so the bar reads on any picture; the picture itself stays visible.
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(190.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f)))),
        )
        // Top: which way and how far, big enough to read from the sofa.
        Row(
            Modifier.align(Alignment.TopCenter).padding(top = 28.dp)
                .glassEnter().glass(Glass.ChipShape, strong = true).padding(horizontal = 20.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(if (atLive) "●" else "⏸", style = TextStyle(color = if (atLive) Tokens.Live else Tokens.Text, fontSize = 16.sp))
            Text(
                if (atLive) t("Live") else if (behindMs > 0) "−" + clock(behindMs) else timeOfDay,
                style = TextStyle(color = Tokens.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold),
            )
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = Tokens.SafeMargin, vertical = 18.dp)
                .glassEnter().glass(Glass.SheetShape).padding(horizontal = 24.dp, vertical = 16.dp),
        ) {
            if (!title.isNullOrBlank()) {
                Text(title, maxLines = 1, style = TextStyle(color = Tokens.TextSecondary, fontSize = Tokens.CaptionSize, fontWeight = FontWeight.Medium))
                Spacer(Modifier.height(6.dp))
            }
            // The time bubble rides above the thumb.
            BoxWithConstraints(Modifier.fillMaxWidth().height(34.dp)) {
                val bubble = 92.dp
                val x = ((maxWidth * fraction) - bubble / 2).coerceIn(0.dp, maxWidth - bubble)
                // The lens: the accent seen through glass, with the glass rim.
                Box(
                    Modifier.offset(x = x).width(bubble).height(30.dp)
                        .background(accent.copy(alpha = 0.85f), Glass.ChipShape)
                        .background(Glass.Fill, Glass.ChipShape)
                        .border(1.dp, Glass.Rim, Glass.ChipShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(timeOfDay, style = TextStyle(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold))
                }
            }
            Spacer(Modifier.height(4.dp))
            // The bar: what is kept (grey), up to the chosen place (accent), the thumb.
            BoxWithConstraints(Modifier.fillMaxWidth().height(20.dp), contentAlignment = Alignment.CenterStart) {
                Box(Modifier.fillMaxWidth().height(8.dp).background(Color.White.copy(alpha = 0.22f), RoundedCornerShape(4.dp)))
                Box(Modifier.width(maxWidth * fraction).height(8.dp).background(accent, RoundedCornerShape(4.dp)))
                boundaries.forEach { point ->
                    Box(Modifier.offset(x = (maxWidth - 2.dp) * (point.toFloat() / total).coerceIn(0f, 1f))
                        .width(2.dp).height(14.dp).background(Color.White))
                }
                Box(Modifier.offset(x = (maxWidth - 20.dp) * fraction).size(20.dp).background(Color.White, CircleShape))
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (span == null && info.live) app.tiviate.ui.tf("Rewind to %s", windowStart) else windowStart, style = TextStyle(color = Tokens.TextSecondary, fontSize = Tokens.CaptionSize))
                Spacer(Modifier.weight(1f))
                Text(
                    when {
                        span != null -> clockOfDay(span.second).dropLast(3)
                        info.live -> t("Live")
                        else -> clock(info.durationMs)
                    },
                    style = TextStyle(color = if (info.live && span == null) Tokens.Live else Tokens.TextSecondary, fontSize = Tokens.CaptionSize, fontWeight = FontWeight.Bold),
                )
            }
            Spacer(Modifier.height(12.dp))
            // The keys, always in view: nothing to remember.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                KeyHint("◀ ▶", t("Rewind / forward (hold: faster)"))
                Spacer(Modifier.width(26.dp))
                KeyHint("OK", t("Play from here"))
                Spacer(Modifier.width(26.dp))
                if (span == null && info.live) {
                    KeyHint("↓", t("Back to live"))
                    Spacer(Modifier.width(20.dp))
                }
                KeyHint("↩", t("Cancel"))
            }
        }
    }
}

@Composable
private fun KeyHint(key: String, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.glass(Glass.ChipShape).padding(horizontal = 10.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(key, style = TextStyle(color = Tokens.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold))
        }
        Text(label, style = TextStyle(color = Tokens.Text, fontSize = 13.sp))
    }
}
