package app.tiviate.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.tiviate.R

@Composable
internal fun Wave(violet: Boolean = false) {
    Image(painterResource(if (violet) R.drawable.moj_violet else R.drawable.moj_wave),null,
        Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    Box(Modifier.fillMaxSize().background(Color(0x30101730)))
}

@Composable
internal fun Brand(width: Int) {
    Image(painterResource(R.drawable.moj_logo),"MojTV",Modifier.width(width.dp).height((width/3).dp))
}

internal fun Modifier.crystal(selected: Boolean = false, radius: Int = 24): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    val shine = if (selected) listOf(Color(0xA664E3FF),Color(0x783D83D9),Color(0x926957DD))
                else listOf(Color(0x422C456F),Color(0x63213056),Color(0x55322952))
    val edge = if (selected) listOf(Color.White,Color(0xFF94FAFF),Color(0x99FFFFFF),Color(0xFFDBB8FF))
               else listOf(Color(0x9DE4F9FF),Color(0x34B5D6FF),Color(0x25FFFFFF),Color(0x71B4A3F8))
    return this.clip(shape).background(Brush.linearGradient(shine))
        .background(Brush.verticalGradient(listOf(Color.White.copy(alpha=if(selected) .22f else .09f),
            Color.Transparent, Color.Transparent,Color(0x125DC7FF))))
        .border(if(selected) 1.65.dp else .85.dp,Brush.linearGradient(edge),shape)
}

@Composable
internal fun LiquidButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null,
    scale: Float = 1.025f, radius: Int = 17, tile: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    var focus by remember { mutableStateOf(false) }
    FocusSurface(onClick, modifier.onFocusChanged { focus = it.hasFocus }, onLongClick,
        shape = RoundedCornerShape(radius.dp),container = Color.Transparent,focusedContainer = Color.Transparent,
        plainFocus = true,scale = scale) {
        Box(Modifier.fillMaxSize().then(if (tile || focus) Modifier.crystal(focus,radius) else Modifier),content=content)
    }
}
