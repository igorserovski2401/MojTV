package app.tiviate.ui.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import app.tiviate.R
import app.tiviate.ui.components.*
import app.tiviate.ui.t

private val pictures = mapOf(
    DockTags.LIVE to R.drawable.moj_tile_0, DockTags.DISCOVER to R.drawable.moj_tile_1,
    "series" to R.drawable.moj_tile_2, DockTags.GUIDE to R.drawable.moj_tile_3,
    "favorites" to R.drawable.moj_tile_4, "search" to R.drawable.moj_tile_5,
    DockTags.SETTINGS to R.drawable.moj_tile_6, "sports" to R.drawable.moj_tile_7,
    "groups" to R.drawable.moj_tile_8, DockTags.LIBRARY to R.drawable.moj_tile_9,
    "profiles" to R.drawable.moj_tile_10, "recent" to R.drawable.moj_tile_11
)

@Composable
private fun Caption(value: String, size: Int = 16) {
    Text(value, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = Color.White, fontWeight = FontWeight.Medium, fontSize = size.sp))
}

@Composable
internal fun GlassMenu(items: List<DockItem>, tag: String, focused: (String)->Unit,
    options: ()->Unit, restart: (() -> Unit)?, channel: String?) {
    val profile = items.firstOrNull { it.tag == "profiles" }
    val grid = items.filterNot { it.tag == "profiles" }
    val requesters = remember(grid.map { it.tag }) { grid.associate { it.tag to FocusRequester() } }
    LaunchedEffect(requesters) { (requesters[tag] ?: requesters.values.firstOrNull())?.let { focusSoon(it) } }
    Box(Modifier.fillMaxSize().testTag("tv_dock")) {
        Wave()
        Column(Modifier.fillMaxSize().padding(horizontal = 54.dp,vertical = 16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().height(62.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(15.dp)) {
                Brand(177)
                Spacer(Modifier.weight(1f))
                if (profile != null) LiquidButton(profile.onClick,Modifier.width(137.dp).height(42.dp).testTag("profiles"),tile=true,radius=21) {
                    Row(Modifier.align(Alignment.Center),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Image(painterResource(R.drawable.moj_tile_10),null,Modifier.size(29.dp))
                        Caption(profile.label,14)
                    }
                }
                Caption(formatTime(rememberNow()),19)
            }
            Column(Modifier.weight(1f).fillMaxWidth().testTag("tv_dock_bar"),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                val lines = grid.chunked(4)
                lines.forEach { line ->
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                        line.forEach { item ->
                            LiquidButton(item.onClick, Modifier.weight(1f).fillMaxHeight()
                                .focusRequester(requesters.getValue(item.tag))
                                .onFocusChanged { if (it.hasFocus) focused(item.tag) }
                                .testTag(item.tag),tile=true,scale=1.045f,radius=24) {
                                Column(Modifier.align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally) {
                                    val pic = pictures[item.tag]
                                    if(pic!=null) Image(painterResource(pic), null, Modifier.size(72.dp))
                                    else Box(Modifier.size(72.dp),contentAlignment=Alignment.Center) {
                                        Icon(item.icon,null,Modifier.size(51.dp),tint=Color(0xFFE0FCFF))
                                    }
                                    Caption(item.label)
                                }
                            }
                        }
                        repeat(4-line.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                repeat(3-lines.size) { Spacer(Modifier.weight(1f)) }
            }
            Row(Modifier.height(38.dp).fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                Box(Modifier.weight(1f)) { if (!channel.isNullOrBlank()) Caption(channel,14) }
                if(restart!=null) LiquidButton(restart,Modifier.width(220.dp).fillMaxHeight().testTag("dock_restart"),tile=true) {
                    Box(Modifier.align(Alignment.Center)) { Caption(t("Watch from the start"),13) }
                }
                LiquidButton(options,Modifier.width(182.dp).fillMaxHeight().testTag("dock_more"),tile=true) {
                    Box(Modifier.align(Alignment.Center)) { Caption(t("↓ More options"),14) }
                }
            }
        }
    }
}
