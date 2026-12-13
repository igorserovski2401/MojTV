package app.tiviate.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.tiviate.AppGraph
import app.tiviate.data.Category
import app.tiviate.data.db.ChannelEntity
import app.tiviate.ui.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

private val blue = Color(0xFF66D4FF)
private val secondary = Color(0xFFBAC6D8)

@Composable
private fun Label(s: String, size: Int = 15, color: Color = Color.White, modifier: Modifier = Modifier) {
    Text(s, modifier = modifier, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = color, fontSize = size.sp))
}

@Composable
internal fun RadioList(
    graph: AppGraph, pid: Long, favorites: Set<String>, current: ChannelEntity?,
    tune: (ChannelEntity) -> Unit, favorite: (ChannelEntity) -> Unit, menu: () -> Unit
) {
    var rows by remember(pid) { mutableStateOf<List<ChannelEntity>?>(null) }
    LaunchedEffect(pid) {
        graph.db.invalidationTracker.createFlow("channel", "kids_group", "group_pref").collectLatest {
            val at = android.os.SystemClock.elapsedRealtime()
            rows = withContext(Dispatchers.IO) { graph.channels.list(pid, Category.Radio) }
            android.util.Log.i("MojRadio", "list_query_ms=" + (android.os.SystemClock.elapsedRealtime() - at))
        }
    }
    RadioBody(rows, pid, favorites, current, tune, favorite, menu)
}

@Composable
internal fun RadioBody(rows: List<ChannelEntity>?, pid: Long, favorites: Set<String>, current: ChannelEntity?,
    tune: (ChannelEntity) -> Unit, favorite: (ChannelEntity) -> Unit, menu: () -> Unit) {
    var query by remember(pid) { mutableStateOf("") }
    var group by remember(pid) { mutableStateOf<String?>(null) }
    var stars by remember(pid) { mutableStateOf(false) }
    var az by remember(pid) { mutableStateOf(false) }
    val start = remember(pid) { FocusRequester() }
    LaunchedEffect(pid) { app.tiviate.ui.player.focusSoon(start) }
    val groups = remember(rows) { rows.orEmpty().mapNotNull { it.groupName?.takeIf(String::isNotBlank) }.distinct().sorted() }
    val visible = remember(rows, query, group, stars, favorites, az) {
        val input = query.trim()
        val filtered = rows.orEmpty().filter {
            (!stars || it.stableKey in favorites) && (group == null || it.groupName == group) &&
                (it.name.contains(input,true) || it.groupName.orEmpty().contains(input,true))
        }
        if (az) filtered.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }) else filtered
    }
    Box(Modifier.fillMaxSize()) {
    Wave(true)
    Column(Modifier.fillMaxSize().testTag("radio_screen").padding(40.dp,22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Brand(150)
            LiquidButton(tile = true, onClick = menu, modifier = Modifier.width(105.dp).height(42.dp)) {
                Label("‹  " + t("Menu"), modifier = Modifier.align(Alignment.Center))
            }
            Label(t("Radio"), 24)
            Label(visible.size.toString(), 16, blue)
            Spacer(Modifier.weight(1f))
            BasicTextField(value = query, onValueChange = { query = it.take(80) }, singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(blue),
                modifier = Modifier.width(240.dp).crystal(radius = 22).padding(12.dp),
                decorationBox = { inner -> Box { if (query.isEmpty()) Label(t("Search"), 16, secondary); inner() } })
            LiquidButton(tile = true, onClick = { az = !az }, modifier = Modifier.size(82.dp,42.dp)) {
                Label(if (az) "✓ A–Z" else "A–Z", modifier = Modifier.align(Alignment.Center))
            }
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            LazyColumn(Modifier.width(230.dp).fillMaxHeight().crystal().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    LiquidButton(onClick = { group = null; stars = false; query = "" },
                        modifier = Modifier.fillMaxWidth().height(46.dp).focusRequester(start).testTag("radio_all")) {
                        Label(t("All stations"),16,if (!stars && group == null) blue else Color.White,Modifier.align(Alignment.CenterStart).padding(start = 12.dp))
                    }
                }
                item {
                    LiquidButton(onClick = { group = null; stars = true }, modifier = Modifier.fillMaxWidth().height(46.dp)) {
                        Label("★  "+t("Favorites"),16,if (stars) blue else Color.White,Modifier.align(Alignment.CenterStart).padding(start = 12.dp))
                    }
                }
                items(groups) { g ->
                    LiquidButton(onClick = { group = g; stars = false },modifier = Modifier.fillMaxWidth().height(43.dp)) {
                        Label(g,14,if (group == g) blue else secondary,Modifier.align(Alignment.CenterStart).padding(horizontal = 12.dp))
                    }
                }
            }
            key(pid,group,stars,az,query) {
                LazyColumn(Modifier.weight(1f).fillMaxHeight().crystal().padding(12.dp).testTag("radio_stations"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (visible.isEmpty()) item {
                        Label(when {
                            rows == null -> t("Loading channels…")
                            query.isNotBlank() || group != null -> t("No results")
                            stars -> t("No favorite radio stations yet")
                            else -> t("No radio stations in this playlist")
                        },16,secondary)
                    }
                    items(visible,key = { it.id }) { c ->
                        val active = current?.id == c.id
                        LiquidButton(onClick = { tune(c) },onLongClick = { favorite(c) },
                            modifier = Modifier.fillMaxWidth().height(56.dp).then(if (active) Modifier.crystal(radius = 17) else Modifier), scale = 1.01f) {
                            Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                ChannelLogo(c,36.dp)
                                Column(Modifier.weight(1f)) {
                                    Label(c.name,17,if (active) blue else Color.White)
                                    c.groupName?.let { Label(it,12,secondary) }
                                }
                                if (active) Label("▶",16,blue)
                                if (c.stableKey in favorites) Label("★",18,Color(0xFFFFCF60))
                            }
                        }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("OK  ·  "+t("Play")+"       OK …  ·  ★ "+t("Favorites"),13,secondary)
            Spacer(Modifier.weight(1f))
            current?.takeIf { c -> rows?.any { it.id == c.id } == true }?.let { Label("♫   "+it.name,15,blue,Modifier.widthIn(max = 350.dp)) }
        }
    }
}
}
