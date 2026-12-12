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
        Image(it.asImageBitmap(), null, modifier.width(176.dp).height(99.dp).clip(Tokens.SmallShape),
            contentScale = ContentScale.Fit)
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
    val tint = remember(cover) {
        cover?.let { Color(it.getPixel(it.width / 2, it.height / 2)).copy(alpha = 0.22f) } ?: Tokens.Surface
    }
    Box(Modifier.fillMaxSize().background(Tokens.Background)
        .background(Brush.horizontalGradient(listOf(tint, Color.Transparent))), contentAlignment = Alignment.Center) {
        Row(Modifier.fillMaxWidth(0.82f), horizontalArrangement = Arrangement.spacedBy(36.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val picture = cover
            if (picture == null) Box(Modifier.size(202.dp), contentAlignment = Alignment.Center) {
                ChannelLogo(station, 146.dp)
            } else Image(picture.asImageBitmap(), null, Modifier.size(202.dp).clip(Tokens.SmallShape), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(if (playing) "▶  " + t("Radio") else t("Radio"),
                    style = TextStyle(color = if (playing) Tokens.Live else Tokens.TextSecondary, fontSize = Tokens.BodySize))
                Text(station.name, style = TextStyle(color = Tokens.TextSecondary, fontSize = Tokens.HeadingSize),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(title.ifBlank { station.groupName?.let { app.tiviate.ui.groupLabel(it) } ?: t("Radio") }, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = Tokens.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold))
                if (artist.isNotBlank()) Text(artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = Tokens.Text, fontSize = Tokens.HeadingSize))
                if (tracks.size > 1) {
                    Spacer(Modifier.height(6.dp))
                    Text(t("Recently played"), style = TextStyle(color = Tokens.TextSecondary, fontSize = Tokens.CaptionSize))
                    tracks.drop(1).forEach { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = Tokens.TextSecondary, fontSize = Tokens.BodySize)) }
                }
            }
        }
        if (dim) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.83f)))
    }
}
