package com.retrocam.ui.skin

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.retrocam.ui.theme.RetroColors

/** The Material slider (its accessibility included) with a machined track and a ribbed knob. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HousingSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    interaction: MutableInteractionSource,
    modifier: Modifier = Modifier,
) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = range,
        steps = steps,
        interactionSource = interaction,
        modifier = modifier,
        thumb = { Knob(Modifier.size(26.dp, 22.dp)) },
        track = { state ->
            val span = (range.endInclusive - range.start).coerceAtLeast(1e-6f)
            Box(
                Modifier.fillMaxWidth().height(8.dp).recess(4.dp).drawBehind {
                    val f = ((state.value - range.start) / span).coerceIn(0f, 1f)
                    drawRoundRect(RetroColors.Amber.copy(alpha = 0.85f), size = Size(size.width * f, size.height), cornerRadius = CornerRadius(4.dp.toPx()))
                },
            )
        },
    )
}
