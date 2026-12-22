package com.retrocam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.retrocam.profiles.CardBody
import com.retrocam.ui.skin.HousingKey
import com.retrocam.ui.skin.KeyCap
import com.retrocam.ui.skin.KeyShape
import com.retrocam.ui.skin.Led
import com.retrocam.ui.skin.LocalSkin
import com.retrocam.ui.skin.capInk
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FlipCameraAndroid
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.retrocam.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

/** Print tray (left), shutter (centre), camera shelf and front/back switch (right). */
@Composable
fun BottomBar(
    thumbnail: Uri?,
    saving: Boolean,
    counting: Boolean,
    canSwitch: Boolean,
    rotation: () -> Float,
    onThumbnail: () -> Unit,
    onShutter: () -> Unit,
    onSwitch: () -> Unit,
    onCameras: () -> Unit,
    modifier: Modifier = Modifier,
    onTrayPlaced: (Rect) -> Unit = {},
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            PrintTray(thumbnail, saving, rotation, onThumbnail, onTrayPlaced)
        }
        ShutterButton(counting, onShutter)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
            val metal = KeyShape.ROUND_METAL
            HousingKey(
                stringResource(R.string.key_cameras), stringResource(R.string.desc_cameras), active = null, onClick = onCameras,
                modifier = Modifier.width(56.dp), shape = metal, capHeight = 42.dp,
            ) { KeyIcon(Icons.Outlined.PhotoCamera, it, rotation, 21) }
            HousingKey(
                stringResource(R.string.key_flip), stringResource(R.string.cd_switch_camera), active = null, onClick = onSwitch,
                modifier = Modifier.width(56.dp), enabled = canSwitch, shape = metal, capHeight = 42.dp,
            ) { KeyIcon(Icons.Outlined.FlipCameraAndroid, it, rotation, 21) }
        }
    }
}

/** The release button of the selected camera: chrome, red or in the camera's own accent colour. */
@Composable
private fun ShutterButton(counting: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val label = stringResource(if (counting) R.string.cd_cancel_timer_short else R.string.cd_shutter)
    val skin = LocalSkin.current
    val shape = when (skin.body) {
        CardBody.MOVIE, CardBody.CAMCORDER -> KeyShape.SHUTTER_RED
        CardBody.RANGEFINDER, CardBody.SLR, CardBody.FOLDING, CardBody.DIGITAL -> KeyShape.SHUTTER_CHROME
        else -> KeyShape.SHUTTER_COLOR
    }
    // On a housing part in the accent colour (disposables) the button would vanish: use the shell colour there.
    val color = if (skin.bottom.color == skin.accent) skin.shell.color else skin.accent
    KeyCap(
        shape, pressed || counting,
        Modifier
            .size(86.dp)
            .clip(CircleShape)
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        color,
    ) {
        if (counting) Icon(Icons.Outlined.Close, null, tint = if (shape.tint) capInk(color) else Color(0xFF1D1C1A), modifier = Modifier.size(32.dp))
    }
}

/** The last print, lying a little askew on the housing. */
@Composable
private fun PrintTray(uri: Uri?, saving: Boolean, rotation: () -> Float, onOpen: () -> Unit, onPlaced: (Rect) -> Unit) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null, uri) {
        value = if (uri == null) null else withContext(Dispatchers.IO) { loadThumb(context, uri) }
    }
    val label = stringResource(if (uri != null) R.string.cd_thumbnail else R.string.cd_thumbnail_none)
    val shape = RoundedCornerShape(2.dp)
    Box(Modifier.size(64.dp).onGloballyPositioned { onPlaced(it.boundsInRoot()) }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(56.dp).graphicsLayer { rotationZ = 7f }.shadow(3.dp, shape).background(Color(0xFFE3DFD4), shape))
        Box(
            modifier = Modifier
                .size(56.dp)
                .graphicsLayer { rotationZ = rotation() - 4f }
                .shadow(4.dp, shape)
                .background(Color(0xFFF7F5EF), shape)
                .clickable(role = Role.Button, onClick = onOpen)
                .semantics { contentDescription = label }
                .padding(4.dp),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = bitmap,
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) },
                label = "thumbnail",
            ) { bmp ->
                if (bmp != null) {
                    Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    Box(Modifier.fillMaxSize().background(Color(0xFF2B2A28)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.PhotoLibrary, null, tint = Color(0xFFB9B3A6), modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
        if (saving) {
            val savingLabel = stringResource(R.string.cd_saving)
            Led(true, Modifier.align(Alignment.TopEnd).semantics { contentDescription = savingLabel }, size = 8.dp)
        }
    }
}

private fun loadThumb(context: android.content.Context, uri: Uri): ImageBitmap? = try {
    val source = ImageDecoder.createSource(context.contentResolver, uri)
    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val scale = 256f / max(info.size.width, info.size.height).coerceAtLeast(1)
        if (scale < 1f) decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }.asImageBitmap()
} catch (_: Throwable) {
    null
}
