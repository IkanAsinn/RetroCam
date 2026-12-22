package com.retrocam.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.retrocam.R
import com.retrocam.profiles.CameraFamily
import com.retrocam.profiles.CameraProfile
import com.retrocam.ui.skin.EngravedText
import com.retrocam.ui.skin.Fonts
import com.retrocam.ui.skin.Led
import com.retrocam.ui.skin.LocalSurface
import com.retrocam.ui.skin.ShelfSurface
import com.retrocam.ui.skin.cameraArt
import com.retrocam.ui.skin.housing
import kotlinx.coroutines.launch

@StringRes
fun CameraFamily.labelRes(): Int = when (this) {
    CameraFamily.DISPOSABLE -> R.string.family_disposable
    CameraFamily.COMPACT -> R.string.family_compact
    CameraFamily.INSTANT -> R.string.family_instant
    CameraFamily.BLACK_AND_WHITE -> R.string.family_bw
    CameraFamily.SLIDE_CINEMA -> R.string.family_slide
    CameraFamily.TOY -> R.string.family_toy
    CameraFamily.DIGITAL -> R.string.family_digital
    CameraFamily.VIDEO -> R.string.family_video
}

/** Every camera on a wooden shelf, one board per family. Tapping one loads it and closes the shelf. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraShelf(profiles: List<CameraProfile>, selectedId: String?, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheet, contentWindowInsets = { WindowInsets(0) },
        containerColor = Color(0xFF3A2414), dragHandle = null,
    ) {
        ShelfContent(profiles, selectedId, Modifier.fillMaxHeight(0.88f)) { id ->
            onSelect(id)
            scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
        }
    }
}

@Composable
internal fun ShelfContent(profiles: List<CameraProfile>, selectedId: String?, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    val groups = remember(profiles) { profiles.groupBy { it.family }.toList() }
    // Grid index of each family's header: one header plus its cameras per group.
    val headerIndex = remember(groups) { groups.runningFold(0) { at, (_, cameras) -> at + 1 + cameras.size }.dropLast(1) }
    val start = remember(groups) {
        groups.indexOfFirst { (_, cameras) -> cameras.any { it.id == selectedId } }.takeIf { it >= 0 }?.let(headerIndex::get) ?: 0
    }
    val grid = rememberLazyGridState(initialFirstVisibleItemIndex = start)
    val scope = rememberCoroutineScope()
    val open by remember(headerIndex) { derivedStateOf { headerIndex.indexOfLast { it <= grid.firstVisibleItemIndex }.coerceAtLeast(0) } }

    CompositionLocalProvider(LocalSurface provides ShelfSurface) {
        Column(modifier.fillMaxWidth().housing(ShelfSurface)) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 4.dp)) {
                EngravedText(stringResource(R.string.shelf_title), size = 24.sp)
                EngravedText(stringResource(R.string.shelf_hint, profiles.size), Modifier.padding(top = 4.dp), size = 13.sp)
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                groups.forEachIndexed { i, (family, _) ->
                    Row(
                        Modifier
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Tab) { scope.launch { grid.animateScrollToItem(headerIndex[i]) } }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Led(i == open, color = Color(0xFFFFC24A))
                        EngravedText(stringResource(family.labelRes()), size = 13.sp)
                    }
                }
            }
            LazyVerticalGrid(
                GridCells.Fixed(3), Modifier.fillMaxWidth().weight(1f).navigationBarsPadding(), grid,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
            ) {
                groups.forEach { (family, cameras) ->
                    item(key = family.name, span = { GridItemSpan(maxLineSpan) }) {
                        EngravedText(stringResource(family.labelRes()).uppercase(), Modifier.padding(start = 8.dp, top = 18.dp, bottom = 2.dp), size = 13.sp)
                    }
                    items(cameras, key = { it.id }) { ShelfCamera(it, it.id == selectedId) { onSelect(it.id) } }
                }
            }
        }
    }
}

@Composable
private fun ShelfCamera(profile: CameraProfile, selected: Boolean, onClick: () -> Unit) {
    val art = cameraArt(profile.id)
    val about = stringResource(art.description)
    val label = stringResource(if (selected) R.string.cd_camera_card_selected else R.string.cd_camera_card, profile.name)
    Column(
        Modifier.clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = label }.padding(horizontal = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().drawBehind {
                // Board under the camera and a lamp above the loaded one.
                if (selected) drawRect(Brush.radialGradient(listOf(Color(0xFFFFD98A).copy(alpha = 0.55f), Color.Transparent), Offset(size.width / 2, size.height * .45f), size.width * .62f))
                val y = size.height - 3.dp.toPx()
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f)), y - 9.dp.toPx(), y), Offset(-3.dp.toPx(), y - 9.dp.toPx()), Size(size.width + 6.dp.toPx(), 9.dp.toPx()))
                drawRect(Color(0xFF8A5C36), Offset(-3.dp.toPx(), y), Size(size.width + 6.dp.toPx(), 3.dp.toPx()))
            }.padding(start = 4.dp, end = 4.dp, bottom = 2.dp),
        ) {
            Image(painterResource(art.picture), null, Modifier.fillMaxWidth().aspectRatio(4f / 3f), contentScale = ContentScale.Fit)
        }
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (selected) Led(true, color = Color(0xFFFFC24A))
            EngravedText(profile.name, size = 13.sp)
        }
        Text(
            about, color = LocalSurface.current.ink.copy(alpha = 0.82f), fontFamily = Fonts.Barlow, fontSize = 11.sp, lineHeight = 13.sp,
            textAlign = TextAlign.Center, minLines = 2, maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.height(42.dp).padding(horizontal = 2.dp, vertical = 2.dp),
        )
    }
}
