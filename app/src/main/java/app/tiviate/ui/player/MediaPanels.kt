package app.tiviate.ui.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.ui.platform.testTag
import androidx.tv.material3.Icon
import app.tiviate.ui.theme.Glass
import app.tiviate.ui.theme.glass
import app.tiviate.ui.theme.glassLens
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.tiviate.data.db.ChannelEntity
import app.tiviate.player.Media3Engine
import app.tiviate.ui.components.ChannelLogo
import app.tiviate.ui.t
import app.tiviate.ui.theme.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun SeekPicture(engine: Media3Engine, stamp: Long, modifier: Modifier) {
    var image by remember(engine, stamp) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(engine, stamp) { image = engine.seekPicture() }
    image?.let {
        Image(it.asImageBitmap(), null, modifier.clip(Tokens.SmallShape).border(1.dp, Glass.LensRim, Tokens.SmallShape), contentScale = ContentScale.Crop)
    }
}

private fun decodeCover(bytes: ByteArray): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    if (opts.outWidth !in 1..8192 || opts.outHeight !in 1..8192) return null
    opts.inJustDecodeBounds = false
    opts.inSampleSize = 1
    while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 512) opts.inSampleSize *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
}

@Composable
internal fun RadioNowPlaying(engine: Media3Engine, station: ChannelEntity, input: Long, fullscreen: Boolean, playing: Boolean) {
    val title by engine.radioTitle.collectAsStateWithLifecycle()
    val artist by engine.radioArtist.collectAsStateWithLifecycle()
    val art by engine.radioArt.collectAsStateWithLifecycle()
    var cover by remember(station.id, art) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(station.id, art) {
        val bytes = art ?: return@LaunchedEffect
        cover = withContext(Dispatchers.Default) { runCatching { decodeCover(bytes) }.getOrNull() }
    }
    val tracks = remember(station.id) { mutableStateListOf<String>() }
    LaunchedEffect(title, artist) {
        if (title.isNotBlank()) {
            val text = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" · ")
            tracks.remove(text)
            tracks.add(0, text)
            if (tracks.size > 4) tracks.removeAt(4)
        }
    }
    var dim by remember(station.id, input, fullscreen) { mutableStateOf(false) }
    LaunchedEffect(station.id, input, fullscreen) {
        if (fullscreen) { delay(120_000); dim = true }
    }
    // TV-05: a calm background in the cover's own colours (two soft glows); without a cover, a neutral night.
    val glows = remember(cover) {
        cover?.let {
            val a = Color(it.getPixel(it.width / 3, it.height / 3))
            val b = Color(it.getPixel(it.width * 2 / 3, it.height * 2 / 3))
            a.copy(alpha = 0.42f) to b.copy(alpha = 0.34f)
        } ?: (Color(0xFF3A2A4A).copy(alpha = 0.45f) to Color(0xFF1E2A44).copy(alpha = 0.4f))
    }
    Box(
        Modifier.fillMaxSize().background(Tokens.Background).drawBehind {
            drawRect(Brush.radialGradient(listOf(glows.first, Color.Transparent), center = Offset(size.width * 0.25f, size.height * 0.35f), radius = size.width * 0.55f))
            drawRect(Brush.radialGradient(listOf(glows.second, Color.Transparent), center = Offset(size.width * 0.85f, size.height * 0.85f), radius = size.width * 0.6f))
        }.testTag("radio_now_playing"),
        contentAlignment = Alignment.Center,
    ) {
        app.tiviate.ui.components.Wave(true)
        Row(Modifier.fillMaxWidth(0.84f), horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.CenterVertically) {
            val picture = cover
            val frame = RoundedCornerShape(28.dp)
            if (picture == null) Box(Modifier.size(260.dp).glass(frame).testTag("radio_logo"), contentAlignment = Alignment.Center) {
                ChannelLogo(station, 170.dp)
            } else Image(
                picture.asImageBitmap(), null,
                Modifier.size(260.dp).clip(frame).border(1.dp, Glass.LensRim, frame).testTag("radio_cover"),
                contentScale = ContentScale.Crop,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(t("Radio"), style = TextStyle(color = Tokens.Text, fontSize = 18.sp, fontWeight = FontWeight.Medium))
                    Box(Modifier.size(5.dp).background(if (playing) Tokens.Live else Tokens.TextSecondary, CircleShape))
                    Text(station.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = Tokens.TextSecondary, fontSize = 18.sp))
                }
                // Only this station's own metadata (the engine clears it on every switch): nothing left from the last one.
                Text(title.ifBlank { station.name }, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("radio_title"),
                    style = TextStyle(color = Tokens.Text, fontSize = 46.sp, lineHeight = 50.sp, fontWeight = FontWeight.Bold))
                if (artist.isNotBlank()) Text(artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = Tokens.TextSecondary, fontSize = 24.sp))
                Spacer(Modifier.height(18.dp))
                // ◀ ▶ change the station (a radio stream has no tracks to skip); the middle shows play / pause.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(34.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = t("Previous channel"), tint = Tokens.Text, modifier = Modifier.size(38.dp))
                    Box(Modifier.size(72.dp).glassLens(CircleShape), contentAlignment = Alignment.Center) {
                        Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = if (playing) t("Pause") else t("Play"), tint = Tokens.Text, modifier = Modifier.size(36.dp))
                    }
                    Icon(Icons.Rounded.SkipNext, contentDescription = t("Next channel"), tint = Tokens.Text, modifier = Modifier.size(38.dp))
                }
                if (tracks.size > 1) {
                    Spacer(Modifier.height(18.dp))
                    Text(t("Recently played"), style = TextStyle(color = Tokens.TextSecondary, fontSize = 16.sp))
                    tracks.drop(1).forEach {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Tokens.TextSecondary, modifier = Modifier.size(18.dp))
                            Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = Tokens.Text, fontSize = 17.sp))
                        }
                    }
                }
            }
        }
        if (dim) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.83f)))
    }
}
