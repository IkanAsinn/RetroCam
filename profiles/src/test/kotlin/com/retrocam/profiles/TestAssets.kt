package com.retrocam.profiles

import java.io.File
import kotlinx.serialization.json.Json

/** Reads the shipped assets straight from the source tree (JVM tests run with the module dir as cwd). */
internal object TestAssets {
    val dir: File = File("src/main/assets")
    val profilesDir: File = File(dir, "profiles")
    val lutsDir: File = File(dir, "luts")
    val json = Json { ignoreUnknownKeys = true }

    /** Shipping order, one family per line. */
    val prdOrder = listOf(
        "gold_snap", "power_800", "green_snap", "mono_snap", "pop_simple", "lebox_red", "aqua",
        "classic_200", "studio_400", "vivid_100", "street_400", "airy_400", "budget_200", "luxe_compact", "faded_70s",
        "instant_square", "instant_mini", "instant_classic",
        "grit_400", "silver_100", "grit_3200", "plate_1900",
        "slide_100", "chrome_64", "cinema_250", "super_8", "night_800t", "cross_process",
        "plastic_120", "expired_90s", "half_frame", "purple_haze", "turquoise_100", "infra_color", "metro_400", "redscale_200",
        "digicam_ccd", "pocket_phone",
        "camcorder_vhs", "camcorder_dv",
    )

    val profileFiles: List<File>
        get() = profilesDir.listFiles { f -> f.extension == "json" && f.name != "index.json" }!!.sortedBy { it.name }

    fun parse(file: File): CameraProfile = json.decodeFromString(file.readText())

    fun profiles(): List<CameraProfile> = profileFiles.map(::parse)

    /** Repository over the source-tree assets (no Android needed for all()/byId()). */
    fun repository() = ProfileRepository(AssetSource { path -> File(dir, path).inputStream() })
}
