package com.music.bitchord.data.settings

/** What the vinyl widget's turntable is built from. Decides its shading and how glossy it is. */
enum class TurntableMaterial { WOOD, METAL, LACQUER, STONE, LEATHER, PLASTIC }

/** The surface pattern laid over the material. */
enum class TurntableTexture { SMOOTH, GRAIN, BRUSHED, SPECKLED }

/**
 * How much the vinyl widget may move. A ceiling, not a promise: battery, heat and
 * the reduce-animation settings can lower it further.
 */
enum class TurntableMotion { AUTOMATIC, RECORD_CHANGES_ONLY, OFF }

/** The look of the vinyl widget, shared by every one placed. The record is the player's own model. */
data class TurntableStyle(
    val material: TurntableMaterial = TurntableMaterial.WOOD,
    val texture: TurntableTexture = TurntableTexture.GRAIN,
    val color: Int = 0xFF6B4226.toInt(),
    val record: VinylAppearance = VinylAppearance(),
)

/** One-tap looks. Never stored: a style simply matches one or it doesn't. */
enum class TurntablePreset(val style: TurntableStyle) {
    WALNUT(TurntableStyle()),
    OAK(
        TurntableStyle(
            TurntableMaterial.WOOD, TurntableTexture.GRAIN, 0xFFC79A63.toInt(),
            VinylAppearance(VinylColorMode.ALBUM, VinylFinish.TRANSLUCENT),
        ),
    ),
    STUDIO_BLACK(TurntableStyle(TurntableMaterial.LACQUER, TurntableTexture.SMOOTH, 0xFF16171A.toInt())),
    SILVER(
        TurntableStyle(
            TurntableMaterial.METAL, TurntableTexture.BRUSHED, 0xFFB9BEC6.toInt(),
            VinylAppearance(finish = VinylFinish.METALLIC),
        ),
    ),
    MARBLE(
        TurntableStyle(
            TurntableMaterial.STONE, TurntableTexture.SPECKLED, 0xFFE6E3DD.toInt(),
            VinylAppearance(VinylColorMode.ALBUM, VinylFinish.MARBLED),
        ),
    ),
    RETRO_CREAM(
        TurntableStyle(
            TurntableMaterial.PLASTIC, TurntableTexture.SMOOTH, 0xFFE9DDC2.toInt(),
            VinylAppearance(VinylColorMode.CUSTOM, VinylFinish.COLOR_IN_COLOR, 0xFFC53C54.toInt()),
        ),
    ),
    ;

    companion object {
        fun matching(style: TurntableStyle): TurntablePreset? = entries.firstOrNull { it.style == style }
    }
}

/** The enum constant called [name], or [fallback] for one this version doesn't know. */
inline fun <reified T : Enum<T>> enumNamed(name: String?, fallback: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: fallback
