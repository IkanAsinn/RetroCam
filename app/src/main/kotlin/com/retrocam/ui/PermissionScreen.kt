package com.retrocam.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.retrocam.R
import com.retrocam.logic.CameraPermissionUi
import com.retrocam.ui.skin.Fonts
import com.retrocam.ui.skin.LocalSurface
import com.retrocam.ui.skin.PanelSurface
import com.retrocam.ui.skin.bodyLight
import com.retrocam.ui.skin.housing
import com.retrocam.ui.theme.RetroColors

/** Friendly rationale on first launch; a settings shortcut once the system dialog can no longer be shown. */
@Composable
fun PermissionScreen(mode: CameraPermissionUi, onAllow: () -> Unit, onOpenSettings: () -> Unit) {
    CompositionLocalProvider(LocalSurface provides PanelSurface) {
        Box(Modifier.fillMaxSize().bodyLight().housing(PanelSurface)) {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Image(painterResource(R.drawable.cam_silver_100), null, Modifier.fillMaxWidth().widthIn(max = 320.dp))
                Text(
                    stringResource(R.string.perm_title), style = MaterialTheme.typography.headlineSmall, color = RetroColors.Cream,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp),
                )
                Text(
                    stringResource(
                        when (mode) {
                            CameraPermissionUi.OPEN_SETTINGS -> R.string.perm_denied_body
                            CameraPermissionUi.ASK_AGAIN -> R.string.perm_retry_body
                            else -> R.string.perm_body
                        },
                    ),
                    style = MaterialTheme.typography.bodyLarge, color = RetroColors.Cream.copy(alpha = 0.85f),
                    textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 16.dp),
                )
                val settings = mode == CameraPermissionUi.OPEN_SETTINGS
                PlateButton(stringResource(if (settings) R.string.perm_open_settings else R.string.perm_allow), if (settings) onOpenSettings else onAllow)
            }
        }
    }
}

/** Wide moulded button with its text printed on it. */
@Composable
fun PlateButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = RetroColors.Orange) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier
            .drawBehind {
                val r = CornerRadius(12.dp.toPx())
                drawRoundRect(Color.Black.copy(alpha = 0.7f), Offset(0f, -1.dp.toPx()), size, r)
                drawRoundRect(Color.White.copy(alpha = 0.2f), Offset(0f, 1.dp.toPx()), size, r)
                drawRoundRect(Color(0xFF0E0E0F), cornerRadius = r)
            }
            .padding(4.dp)
            .graphicsLayer { if (pressed) translationY = 1.dp.toPx() }
            .clip(RoundedCornerShape(9.dp))
            .clickable(source, null, role = Role.Button, onClick = onClick)
            .drawBehind {
                drawRect(color)
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = if (pressed) 0.10f else 0.38f), 0.12f to Color.White.copy(alpha = 0.08f), 0.8f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.35f),
                    ),
                )
            }
            .padding(horizontal = 28.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color(0xFF221A14), fontFamily = Fonts.Barlow, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1) }
}
