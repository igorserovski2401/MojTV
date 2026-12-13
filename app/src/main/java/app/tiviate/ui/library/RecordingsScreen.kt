package app.tiviate.ui.library

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.tiviate.data.VodPlay
import app.tiviate.data.db.RecordingEntity
import app.tiviate.data.db.RecordingStatus
import app.tiviate.data.record.Recordings
import app.tiviate.ui.LocalGraph
import app.tiviate.ui.LocalNavigator
import app.tiviate.ui.Screen
import app.tiviate.ui.components.FocusSurface
import app.tiviate.ui.player.Choice
import app.tiviate.ui.player.ChoiceDialog
import app.tiviate.ui.player.LineProgress
import app.tiviate.ui.player.clock
import app.tiviate.ui.player.focusSoon
import app.tiviate.ui.t
import app.tiviate.ui.tf
import app.tiviate.ui.theme.Tokens
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The Media library's parts (TV-05): recordings, the ones to come, downloads, and what to continue watching. */
private enum class MediathekTab(val tag: String, val english: String) {
    RECORDINGS("mediathek_tab_recordings", "Recordings"),
    SCHEDULED("mediathek_tab_scheduled", "Scheduled"),
    DOWNLOADS("mediathek_tab_downloads", "Downloads"),
    CONTINUE("mediathek_tab_continue", "Continue watching"),
}

/**
 * TV-05 Media library ("Recordings" in the menu of earlier versions): tabs on top, a list of cards with a picture, the
 * channel, date and time, the length, where the viewer stopped, and the state. The tab in use is a filled pill with a
 * line under its name; the focus is the glass lens, so the two never look like two focused things. Deleting asks first,
 * with Cancel focused.
 */
@Composable
fun RecordingsScreen() {
    val graph = LocalGraph.current
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val recordings by remember { graph.db.recordings().observeAll() }.collectAsStateWithLifecycle(emptyList())
    var tab by rememberSaveable { mutableStateOf(MediathekTab.RECORDINGS) }
    var deleting by remember { mutableStateOf<RecordingEntity?>(null) }
    val tabFocus = remember { FocusRequester() }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusSoon(tabFocus) }
    // After the delete question the focus returns to the same card (or the first one, or the tabs): never lost.
    val cardFocus = remember { mutableMapOf<Long, FocusRequester>() }
    var lastFocused by remember { mutableStateOf<Long?>(null) }
    var askedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(deleting) {
        if (deleting != null) { askedOnce = true; return@LaunchedEffect }
        if (!askedOnce) return@LaunchedEffect
        kotlinx.coroutines.delay(60)
        val target = lastFocused?.let { cardFocus[it] }
        if (target == null || runCatching { target.requestFocus() }.isFailure) {
            if (runCatching { first.requestFocus() }.isFailure) runCatching { tabFocus.requestFocus() }
        }
    }

    val settings by graph.settings.screenSettings.collectAsStateWithLifecycle(app.tiviate.data.AppSettings())
    val libraryPid by remember(settings.activePlaylistId) { graph.library.libraryPlaylist(settings.activePlaylistId) }.collectAsStateWithLifecycle(null)

    fun play(r: RecordingEntity) {
        val path = r.path ?: return
        nav.push(Screen.VodPlayer(VodPlay(r.playlistId, "recording:${r.id}", "${r.title} · ${r.channelName}", null, File(path).toURI().toString())))
    }

    val shown = when (tab) {
        MediathekTab.RECORDINGS -> recordings.filter { it.url == null && it.status != RecordingStatus.SCHEDULED }
        MediathekTab.SCHEDULED -> recordings.filter { it.status == RecordingStatus.SCHEDULED }
        MediathekTab.DOWNLOADS -> recordings.filter { it.url != null && it.status != RecordingStatus.SCHEDULED }
        MediathekTab.CONTINUE -> emptyList()
    }
    // Where the viewer stopped in each recording (the player keeps it under "recording:<id>").
    val progress by remember(shown.map { it.id }) {
        val byPlaylist = shown.groupBy { it.playlistId }
        kotlinx.coroutines.flow.combine(
            byPlaylist.map { (pid, list) -> graph.library.progressFor(pid, list.map { "recording:${it.id}" }) }.ifEmpty { listOf(kotlinx.coroutines.flow.flowOf(emptyList())) },
        ) { lists -> lists.flatMap { it.toList() }.associateBy { it.itemKey } }
    }.collectAsStateWithLifecycle(emptyMap())

    Column(
        Modifier.fillMaxSize().background(Tokens.Background).padding(horizontal = Tokens.SafeMargin + 8.dp, vertical = 22.dp).testTag("recordings_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(t("Media library"), modifier = Modifier.padding(end = 18.dp), style = TextStyle(color = Tokens.Text, fontSize = 30.sp, fontWeight = FontWeight.SemiBold))
            MediathekTab.entries.forEach { tb ->
                TabPill(t(tb.english), active = tb == tab, modifier = (if (tb == tab) Modifier.focusRequester(tabFocus) else Modifier).testTag(tb.tag)) { tab = tb }
            }
        }

        if (tab == MediathekTab.CONTINUE) {
            val pid = libraryPid
            if (pid == null) {
                EmptyNote(t("Nothing to continue yet. Films and series you start in Discover show up here."))
            } else {
                val resume by remember(pid) { graph.library.continueWatching(pid) }.collectAsStateWithLifecycle(emptyList())
                if (resume.isEmpty()) EmptyNote(t("Nothing to continue yet. Films and series you start in Discover show up here."))
                else ResumeRow(pid, resume, 300.dp) { }
            }
            return@Column
        }

        if (shown.isEmpty()) {
            EmptyNote(
                when (tab) {
                    MediathekTab.SCHEDULED -> t("Nothing scheduled. In the TV guide, long-press OK on a programme and pick Record.")
                    MediathekTab.DOWNLOADS -> t("No downloads yet.")
                    else -> t("Nothing recorded yet. In the TV guide, long-press OK on a programme and pick Record; while watching, open the options and pick Record.")
                },
            )
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
            itemsIndexed(shown, key = { _, r -> r.id }) { i, r ->
                RecordingCard(
                    r, progress["recording:${r.id}"]?.let { (it.positionMs.toFloat() / it.durationMs.coerceAtLeast(1)).coerceIn(0f, 1f) },
                    modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier)
                        .focusRequester(cardFocus.getOrPut(r.id) { FocusRequester() })
                        .onFocusChanged { if (it.isFocused) lastFocused = r.id }
                        .testTag("recording_$i"),
                    onOpen = {
                        when (r.status) {
                            RecordingStatus.DONE -> play(r)
                            RecordingStatus.RECORDING, RecordingStatus.SCHEDULED -> graph.appScope.launch { Recordings.stop(context, r.id) }
                            else -> deleting = r
                        }
                    },
                    onMenu = { if (r.status != RecordingStatus.RECORDING) deleting = r },
                )
            }
        }
    }

    // Deleting asks first; Cancel has the focus, so a slip of OK changes nothing.
    deleting?.let { r ->
        ChoiceDialog(
            title = t("Delete recording?"),
            message = r.title + "  ·  " + r.channelName,
            choices = listOf(
                Choice(t("Cancel"), false) { deleting = null },
                Choice(t("Delete"), false) {
                    deleting = null
                    graph.appScope.launch { Recordings.delete(context, r.id) }
                },
            ),
            tag = "recording_delete_dialog",
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun TabPill(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick,
        modifier = modifier,
        shape = Tokens.PillShape,
        // In use: a filled pill with a line under the name. Focused: the lens (rim and lift). Never the same look.
        container = if (active) Color.White.copy(alpha = 0.12f) else Color.Transparent,
        scale = 1.04f,
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = TextStyle(color = Tokens.Text, fontSize = 17.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal))
            Spacer(Modifier.height(3.dp))
            Box(Modifier.width(if (active) 22.dp else 0.dp).height(2.dp).background(Tokens.Text, RoundedCornerShape(1.dp)))
        }
    }
}

@Composable
private fun EmptyNote(text: String) {
    Text(text, modifier = Modifier.padding(top = 8.dp).testTag("mediathek_empty"), style = TextStyle(color = Tokens.TextSecondary, fontSize = 17.sp))
}

@Composable
private fun RecordingCard(r: RecordingEntity, watched: Float?, modifier: Modifier, onOpen: () -> Unit, onMenu: () -> Unit) {
    val context = LocalContext.current
    FocusSurface(
        onClick = onOpen, onLongClick = onMenu,
        modifier = modifier.fillMaxWidth(0.72f),
        shape = RoundedCornerShape(20.dp),
        container = Color.White.copy(alpha = 0.05f),
        scale = 1.02f,
    ) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            RecordingPicture(r, Modifier.width(168.dp).height(95.dp).clip(RoundedCornerShape(12.dp)))
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(r.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = Tokens.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold))
                val time = android.text.format.DateFormat.getMediumDateFormat(context).format(java.util.Date(r.startMs)) + ", " +
                    android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(r.startMs))
                Text("${r.channelName}  ·  $time", maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = Tokens.TextSecondary, fontSize = 15.sp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val failed = r.status == RecordingStatus.FAILED
                    Text(statusLabel(r), style = TextStyle(color = if (failed) Tokens.Danger else if (r.status == RecordingStatus.RECORDING) Tokens.Live else Tokens.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium))
                    if (r.bytes > 0) Text(android.text.format.Formatter.formatShortFileSize(context, r.bytes), style = TextStyle(color = Tokens.TextSecondary, fontSize = 14.sp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LineProgress(watched ?: 0f, Modifier.weight(1f))
                    Text(tf("%d min", ((r.stopMs - r.startMs) / 60_000).coerceAtLeast(0)), style = TextStyle(color = Tokens.Text, fontSize = 14.sp))
                }
            }
        }
    }
}

/** A frame from the recorded file (read once, small, never stored); before it is there, or without a file, a quiet tile. */
@Composable
private fun RecordingPicture(r: RecordingEntity, modifier: Modifier) {
    val frame by produceState<Bitmap?>(null, r.path, r.status) {
        val path = r.path?.takeIf { r.status == RecordingStatus.DONE } ?: return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val m = android.media.MediaMetadataRetriever()
                try {
                    m.setDataSource(path)
                    val at = 30_000_000L
                    if (android.os.Build.VERSION.SDK_INT >= 27) m.getScaledFrameAtTime(at, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 336, 190)
                    else m.getFrameAtTime(at, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { Bitmap.createScaledBitmap(it, 336, 190, true) }
                } finally { m.release() }
            }.getOrNull()
        }
    }
    Box(modifier.background(Color.White.copy(alpha = 0.07f)), contentAlignment = Alignment.Center) {
        val f = frame
        if (f != null) Image(f.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(r.channelName.take(3).uppercase(), style = TextStyle(color = Tokens.TextSecondary, fontSize = 20.sp, fontWeight = FontWeight.Bold))
    }
}

@Composable
private fun statusLabel(r: RecordingEntity): String = when (r.status) {
    RecordingStatus.SCHEDULED -> t("Scheduled")
    RecordingStatus.RECORDING -> if (r.url != null) t("● Downloading") else t("● Recording")
    RecordingStatus.DONE -> if (r.url != null) t("Downloaded") else t("Recorded")
    RecordingStatus.CANCELLED -> t("Cancelled")
    else -> r.error?.let { tf("Failed: %s", it) } ?: t("Failed")
}
