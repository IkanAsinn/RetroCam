package com.retrocam.ui.skin

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.retrocam.R
import com.retrocam.profiles.BodyMaterial

/** Picture (tools/ui/bake_assets.py) and one-line description of a camera type. */
class CameraArt(@DrawableRes val picture: Int, @StringRes val description: Int)

private val ART: Map<String, CameraArt> = mapOf(
    "gold_snap" to CameraArt(R.drawable.cam_gold_snap, R.string.about_gold_snap),
    "power_800" to CameraArt(R.drawable.cam_power_800, R.string.about_power_800),
    "green_snap" to CameraArt(R.drawable.cam_green_snap, R.string.about_green_snap),
    "mono_snap" to CameraArt(R.drawable.cam_mono_snap, R.string.about_mono_snap),
    "pop_simple" to CameraArt(R.drawable.cam_pop_simple, R.string.about_pop_simple),
    "lebox_red" to CameraArt(R.drawable.cam_lebox_red, R.string.about_lebox_red),
    "aqua" to CameraArt(R.drawable.cam_aqua, R.string.about_aqua),
    "classic_200" to CameraArt(R.drawable.cam_classic_200, R.string.about_classic_200),
    "studio_400" to CameraArt(R.drawable.cam_studio_400, R.string.about_studio_400),
    "vivid_100" to CameraArt(R.drawable.cam_vivid_100, R.string.about_vivid_100),
    "street_400" to CameraArt(R.drawable.cam_street_400, R.string.about_street_400),
    "airy_400" to CameraArt(R.drawable.cam_airy_400, R.string.about_airy_400),
    "budget_200" to CameraArt(R.drawable.cam_budget_200, R.string.about_budget_200),
    "luxe_compact" to CameraArt(R.drawable.cam_luxe_compact, R.string.about_luxe_compact),
    "faded_70s" to CameraArt(R.drawable.cam_faded_70s, R.string.about_faded_70s),
    "instant_square" to CameraArt(R.drawable.cam_instant_square, R.string.about_instant_square),
    "instant_mini" to CameraArt(R.drawable.cam_instant_mini, R.string.about_instant_mini),
    "instant_classic" to CameraArt(R.drawable.cam_instant_classic, R.string.about_instant_classic),
    "grit_400" to CameraArt(R.drawable.cam_grit_400, R.string.about_grit_400),
    "silver_100" to CameraArt(R.drawable.cam_silver_100, R.string.about_silver_100),
    "grit_3200" to CameraArt(R.drawable.cam_grit_3200, R.string.about_grit_3200),
    "plate_1900" to CameraArt(R.drawable.cam_plate_1900, R.string.about_plate_1900),
    "slide_100" to CameraArt(R.drawable.cam_slide_100, R.string.about_slide_100),
    "chrome_64" to CameraArt(R.drawable.cam_chrome_64, R.string.about_chrome_64),
    "cinema_250" to CameraArt(R.drawable.cam_cinema_250, R.string.about_cinema_250),
    "super_8" to CameraArt(R.drawable.cam_super_8, R.string.about_super_8),
    "night_800t" to CameraArt(R.drawable.cam_night_800t, R.string.about_night_800t),
    "cross_process" to CameraArt(R.drawable.cam_cross_process, R.string.about_cross_process),
    "plastic_120" to CameraArt(R.drawable.cam_plastic_120, R.string.about_plastic_120),
    "expired_90s" to CameraArt(R.drawable.cam_expired_90s, R.string.about_expired_90s),
    "half_frame" to CameraArt(R.drawable.cam_half_frame, R.string.about_half_frame),
    "purple_haze" to CameraArt(R.drawable.cam_purple_haze, R.string.about_purple_haze),
    "turquoise_100" to CameraArt(R.drawable.cam_turquoise_100, R.string.about_turquoise_100),
    "infra_color" to CameraArt(R.drawable.cam_infra_color, R.string.about_infra_color),
    "metro_400" to CameraArt(R.drawable.cam_metro_400, R.string.about_metro_400),
    "redscale_200" to CameraArt(R.drawable.cam_redscale_200, R.string.about_redscale_200),
    "digicam_ccd" to CameraArt(R.drawable.cam_digicam_ccd, R.string.about_digicam_ccd),
    "pocket_phone" to CameraArt(R.drawable.cam_pocket_phone, R.string.about_pocket_phone),
    "camcorder_vhs" to CameraArt(R.drawable.cam_camcorder_vhs, R.string.about_camcorder_vhs),
    "camcorder_dv" to CameraArt(R.drawable.cam_camcorder_dv, R.string.about_camcorder_dv),
)

/** Unknown ids (a type without its picture yet) borrow the first camera's art. */
fun cameraArt(id: String): CameraArt = ART[id] ?: ART.getValue("gold_snap")

@DrawableRes
fun BodyMaterial.texture(): Int = when (this) {
    BodyMaterial.CARD -> R.drawable.mat_card
    BodyMaterial.PEBBLE -> R.drawable.mat_pebble
    BodyMaterial.SATIN -> R.drawable.mat_satin
    BodyMaterial.BRUSHED -> R.drawable.mat_brushed
    BodyMaterial.LEATHER -> R.drawable.mat_leather
    BodyMaterial.ENAMEL -> R.drawable.mat_enamel
    BodyMaterial.SOFT -> R.drawable.mat_soft
    BodyMaterial.WOOD -> R.drawable.mat_wood
}
