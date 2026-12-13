package app.tiviate.ui.welcome

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Layers
import app.tiviate.ui.theme.glass
import androidx.compose.foundation.background
import androidx.compose.ui.unit.sp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import app.tiviate.R
import app.tiviate.data.db.PlaylistType
import app.tiviate.ui.LocalNavigator
import app.tiviate.ui.Screen
import app.tiviate.ui.components.FocusSurface
import app.tiviate.ui.theme.Tokens
import app.tiviate.ui.t

@Composable
fun WelcomeScreen() {
    val nav = LocalNavigator.current
    val first = remember { FocusRequester() }
    // TV-05: the brand at the top left, the provider types as one calm list (the focus is the lens), and a note on
    // the phone set-up that the next step offers (its code comes from the TV; no login is ever put in a QR code).
    val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 720
    var languageOpen by remember { androidx.compose.runtime.mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val graphTop = app.tiviate.ui.LocalGraph.current
    val extras: @Composable () -> Unit = {
        // Back from a reinstall or a new TV: a backup brings the playlists and settings back (GitHub discussion #15).
        val graph = app.tiviate.ui.LocalGraph.current
        val context = androidx.compose.ui.platform.LocalContext.current
        var note by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
        val latest by androidx.compose.runtime.produceState<app.tiviate.data.backup.BackupFile?>(null) {
            value = runCatching { app.tiviate.data.backup.BackupFiles.list(context).firstOrNull() }.getOrNull()
        }
        val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) graph.restoreRequest.value = uri // the restore dialog asks before anything is replaced
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            app.tiviate.ui.components.ActionButton(t("Language"), { languageOpen = true }, tag = "welcome_language")
            latest?.let { f ->
                app.tiviate.ui.components.ActionButton(t("Restore") + ": " + f.name.removePrefix("tiviate-backup-").removeSuffix(".json"), { graph.restoreRequest.value = f.uri }, tag = "welcome_restore_latest")
            }
            app.tiviate.ui.components.ActionButton(t("Restore a backup"), {
                runCatching { pick.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }.onFailure { note = t("This device can't pick a file.") }
            }, tag = "welcome_restore")
        }
        note?.let { Text(it, style = TextStyle(color = Tokens.TextSecondary, fontSize = Tokens.CaptionSize)) }
        }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    Column(
        Modifier.fillMaxSize()
            .background(androidx.compose.ui.graphics.Brush.radialGradient(
                listOf(androidx.compose.ui.graphics.Color(0xFF1B2233), Tokens.Background),
                center = androidx.compose.ui.geometry.Offset(1400f, 200f), radius = 1600f,
            ))
            .padding(horizontal = if (narrow) 16.dp else Tokens.SafeMargin + 16.dp, vertical = 24.dp)
            .testTag("welcome_screen"),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.Top,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Image(painterResource(R.mipmap.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(36.dp)) // the logo layer of the adaptive icon (the icon itself is XML)
            Text(app.tiviate.ui.t("MojTv"), style = TextStyle(color = Tokens.Text, fontSize = 22.sp, fontWeight = FontWeight.Medium))
            // Language and restoring a backup: small, top right (out of the way of the first choice).
            if (!narrow) { Spacer(Modifier.weight(1f)); extras() }
        }
        Spacer(Modifier.height(10.dp))
        Text(t("Add provider"), style = TextStyle(color = Tokens.Text, fontSize = 34.sp, fontWeight = FontWeight.Medium))
        Spacer(Modifier.height(2.dp))
        Text(
            t("Add the playlist from your TV provider to start watching. MojTv is a player only and includes no channels."),
            style = TextStyle(color = Tokens.TextSecondary, fontSize = 16.sp),
            modifier = Modifier.widthIn(max = 900.dp),
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) {
            Column(Modifier.width(if (narrow) 320.dp else 420.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SourceRow(androidx.compose.material.icons.Icons.Rounded.Layers, t("Xtream Codes"), t("Server, username and password"), Modifier.focusRequester(first)) { nav.push(Screen.AddPlaylist(PlaylistType.XTREAM)) }
                SourceRow(androidx.compose.material.icons.Icons.Rounded.Link, t("M3U link"), t("Paste a playlist web address"), Modifier) { nav.push(Screen.AddPlaylist(PlaylistType.M3U_URL)) }
                SourceRow(androidx.compose.material.icons.Icons.Rounded.AccountTree, t("Stalker portal"), t("Portal address and MAC"), Modifier.testTag("welcome_stalker")) { nav.push(Screen.AddPlaylist(PlaylistType.STALKER)) }
                SourceRow(androidx.compose.material.icons.Icons.Rounded.Description, t("Local file"), t("An .m3u file on this device"), Modifier) { nav.push(Screen.AddPlaylist(PlaylistType.M3U_FILE)) }
            }
            if (!narrow) Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            // TV-05: the phone set-up right here (QR code, address and a short-lived code; never a login in the code).
            val ctx = androidx.compose.ui.platform.LocalContext.current
            var phoneError by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
            app.tiviate.ui.components.PhonePanel(
                app.tiviate.data.PhoneLink.Form.PLAYLIST,
                onReceive = { f ->
                    when (val r = addPlaylistFromPhone(graphTop, ctx, f)) {
                        is PhoneAdd.Added -> nav.push(Screen.Syncing(r.id))
                        is PhoneAdd.Problem -> phoneError = r.message
                        PhoneAdd.Ignored -> Unit
                    }
                },
                modifier = Modifier.width(320.dp).testTag("welcome_phone"),
                compact = true,
            )
            phoneError?.let { Text(it, modifier = Modifier.width(320.dp), style = TextStyle(color = Tokens.Danger, fontSize = 14.sp)) }
            }
        }
        if (narrow) extras()
    }
        if (languageOpen) {
            androidx.activity.compose.BackHandler { languageOpen = false }
            val i18n = app.tiviate.ui.I18n
            app.tiviate.ui.player.ChoiceDialog(t("Language"),
                listOf(app.tiviate.ui.player.Choice(t("TV's language"), graphTop.settings.latest.language == null) {
                    languageOpen = false
                    scope.launch { graphTop.settings.update { it.copy(language = null) } }
                }) + i18n.LANGUAGES.map { (code, name) ->
                    app.tiviate.ui.player.Choice(name, graphTop.settings.latest.language == code) {
                        languageOpen = false
                        scope.launch { graphTop.settings.update { it.copy(language = code) } }
                    }
                }, onDismiss = { languageOpen = false })
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
private fun SourceRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, modifier: Modifier, onClick: () -> Unit) {
    FocusSurface(onClick = onClick, modifier = modifier.fillMaxWidth(), container = androidx.compose.ui.graphics.Color.Transparent, shape = Tokens.PillShape, scale = 1.03f) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            androidx.tv.material3.Icon(icon, contentDescription = null, tint = Tokens.Text, modifier = Modifier.size(26.dp))
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, style = TextStyle(color = Tokens.Text, fontSize = 19.sp, fontWeight = FontWeight.Medium))
                Text(subtitle, style = TextStyle(color = Tokens.TextSecondary, fontSize = 13.sp))
            }
        }
    }
}
