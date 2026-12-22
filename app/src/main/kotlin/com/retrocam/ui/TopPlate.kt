package com.retrocam.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.retrocam.R
import com.retrocam.data.ROLL_LENGTH
import com.retrocam.ui.skin.Fonts
import com.retrocam.ui.skin.LocalSkin
import com.retrocam.ui.skin.recess
import java.util.Locale

/** Everything the display shows. [indicators] are the short words of the effects that are switched on. */
data class LcdInfo(
    val name: String,
    val ratio: String,
    val exposure: String?,
    val frame: Int,
    val saving: Boolean,
    val indicators: List<String>,
)

/** The status display on top of the camera; tapping it opens the camera shelf. */
@Composable
fun LcdPanel(info: LcdInfo, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val glow = LocalSkin.current.glowingLcd
    val ink = if (glow) Color(0xFF8DF0E2) else Color(0xFF1E2A20)
    val ghost = ink.copy(alpha = if (glow) 0.10f else 0.08f)
    val back = if (glow) listOf(Color(0xFF06211F), Color(0xFF0B3431)) else listOf(Color(0xFF9FAE8E), Color(0xFFB9C6A5))
    val shadow = if (glow) Shadow(ink.copy(alpha = 0.8f), blurRadius = 9f) else Shadow(ink.copy(alpha = 0.28f), Offset(1.5f, 2.5f), 1f)
    val counter = String.format(Locale.ROOT, "%02d/%d", info.frame, ROLL_LENGTH)
    val description = stringResource(R.string.cd_lcd, info.name, info.ratio, counter)
    Box(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .recess(8.dp)
            .padding(4.dp)
            .clip(RoundedCornerShape(4.dp))
            .drawWithCache {
                val fill = Brush.verticalGradient(back)
                val top = Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.35f), 0.25f to Color.Transparent)
                val glass = Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.22f), 0.42f to Color.White.copy(alpha = 0.05f), 0.43f to Color.Transparent,
                    start = Offset.Zero, end = Offset(size.width * 0.6f, size.height * 2f),
                )
                onDrawWithContent {
                    drawRect(fill)
                    drawContent()
                    drawRect(top)
                    drawRect(glass)
                }
            }
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick { onClick(); true }
            },
    ) {
        Row(Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                LcdText(info.name.uppercase(), 17.sp, ink, shadow)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LcdText(info.ratio.uppercase(), 11.sp, ink, shadow)
                    info.exposure?.let { LcdText("EV$it", 11.sp, ink, shadow) }
                    info.indicators.forEach { LcdText(it, 11.sp, ink, shadow) }
                }
            }
            if (info.saving) LcdText(stringResource(R.string.lcd_saving), 11.sp, ink, shadow, Modifier.padding(end = 8.dp))
            Box(contentAlignment = Alignment.CenterEnd) {
                LcdText("88", 27.sp, ghost, null) // unlit segments
                LcdText(String.format(Locale.ROOT, "%02d", info.frame), 27.sp, ink, shadow)
            }
            LcdText("/$ROLL_LENGTH", 11.sp, ink, shadow, Modifier.padding(start = 2.dp, top = 8.dp).width(20.dp))
        }
    }
}

@Composable
private fun LcdText(text: String, size: TextUnit, color: Color, shadow: Shadow?, modifier: Modifier = Modifier) {
    Text(
        text, modifier, color = color, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
        style = TextStyle(fontFamily = Fonts.Lcd, fontSize = size, lineHeight = size, shadow = shadow),
    )
}
