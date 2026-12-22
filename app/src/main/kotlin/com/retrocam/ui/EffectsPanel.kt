package com.retrocam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.retrocam.R
import com.retrocam.profiles.EffectToggles
import com.retrocam.profiles.FlareMode
import com.retrocam.profiles.GrainLevel
import com.retrocam.profiles.LeakMode
import com.retrocam.ui.skin.EngravedText
import com.retrocam.ui.skin.LocalSurface
import com.retrocam.ui.skin.PanelSurface
import com.retrocam.ui.skin.Selector
import com.retrocam.ui.skin.housing

/** Small door over the finder with every film effect in one place, each chosen directly instead of by cycling. */
@Composable
fun EffectsPanel(
    toggles: EffectToggles,
    strengthPercent: Int,
    onGrain: (GrainLevel) -> Unit,
    onFlare: (FlareMode) -> Unit,
    onLeaks: (LeakMode) -> Unit,
    hasDust: Boolean,
    onDust: (Boolean) -> Unit,
    onStrength: (Int) -> Unit,
    onInteraction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    CompositionLocalProvider(LocalSurface provides PanelSurface) {
        Column(
            modifier.fillMaxWidth().shadow(12.dp, shape).clip(shape).housing(PanelSurface).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val off = stringResource(R.string.badge_off)
            val auto = stringResource(R.string.badge_auto)
            EffectRow(
                stringResource(R.string.fx_grain),
                listOf(off, stringResource(R.string.badge_low), stringResource(R.string.badge_normal), stringResource(R.string.badge_high)),
                GrainLevel.entries.indexOf(toggles.grain),
            ) { onGrain(GrainLevel.entries[it]); onInteraction() }
            EffectRow(
                stringResource(R.string.fx_flare), listOf(off, auto, stringResource(R.string.badge_always)),
                FlareMode.entries.indexOf(toggles.flare),
            ) { onFlare(FlareMode.entries[it]); onInteraction() }
            EffectRow(
                stringResource(R.string.fx_leaks), listOf(off, stringResource(R.string.badge_subtle), stringResource(R.string.badge_strong)),
                LeakMode.entries.indexOf(toggles.leaks),
            ) { onLeaks(LeakMode.entries[it]); onInteraction() }
            if (hasDust) {
                // The finder stays clean, so the key says where the dust goes.
                EffectRow(stringResource(R.string.fx_dust), listOf(off, stringResource(R.string.badge_in_photo)), if (toggles.dust) 1 else 0) {
                    onDust(it == 1)
                    onInteraction()
                }
            } else {
                Row(Modifier.weight(1f, fill = false).height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                    EngravedText(stringResource(R.string.fx_dust), Modifier.width(60.dp), size = 12.sp)
                    EngravedText(stringResource(R.string.fx_dust_none), size = 12.sp)
                }
            }
            StrengthRow(strengthPercent, onStrength, onInteraction)
        }
    }
}

@Composable
private fun ColumnScope.EffectRow(label: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    // Weighted, so on a short screen the rows shrink together instead of squeezing out the last one.
    Row(Modifier.weight(1f, fill = false).semantics { contentDescription = label }, verticalAlignment = Alignment.CenterVertically) {
        EngravedText(label, Modifier.width(60.dp), size = 12.sp)
        Selector(options, selected, onSelect, Modifier.weight(1f))
    }
}
