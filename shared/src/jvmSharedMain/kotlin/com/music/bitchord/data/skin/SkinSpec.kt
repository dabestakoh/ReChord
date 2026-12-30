package com.music.bitchord.data.skin

import com.music.bitchord.data.settings.LyricsStyle
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.PlayerTheme
import com.music.bitchord.data.settings.SpeakerAppearance
import com.music.bitchord.data.settings.TapeDeckAppearance
import com.music.bitchord.data.settings.VinylAppearance
import kotlinx.serialization.Serializable

/** The newest `format` this version reads. A skin asking for more is refused rather than half applied. */
const val SKIN_FORMAT = 1

/**
 * `skin.json`, as written. Everything but the identity is optional, unknown keys are ignored and an option
 * this version doesn't know is left at the user's own, so a skin made for a newer ReChord still opens.
 *
 * Nothing here is trusted until [SkinValidator] has read it.
 */
@Serializable
data class SkinSpec(
    val format: Int = SKIN_FORMAT,
    val id: String = "",
    val name: String = "",
    val author: String = "",
    val version: String = "",
    val dark: SkinPalette? = null,
    val light: SkinPalette? = null,
    val corners: Float = 1f,
    val font: SkinFont? = null,
    val background: SkinBackground? = null,
    val player: SkinPlayer? = null,
) {
    /** Every file the skin says it carries. Anything else in the package is dropped. */
    val files: List<String>
        get() = (font?.files?.values.orEmpty() + listOfNotNull(background?.image)).distinct()
}

/** One mode's colours, each `#RRGGBB`. What is left out is worked out from the rest: see [SkinColors]. */
@Serializable
data class SkinPalette(
    val background: String? = null,
    val onBackground: String? = null,
    val surface: String? = null,
    val onSurface: String? = null,
    val surfaceVariant: String? = null,
    val onSurfaceVariant: String? = null,
    val primary: String? = null,
    val onPrimary: String? = null,
    val secondary: String? = null,
    val tertiary: String? = null,
    val outline: String? = null,
    /** The slab long-press menus are drawn on. */
    val menu: String? = null,
    /** The tint of the glass bars. */
    val glass: String? = null,
    /** A switch that is on. */
    val switchOn: String? = null,
)

/** Font files by weight. A weight left out falls back to the nearest one given. */
@Serializable
data class SkinFont(
    val regular: String? = null,
    val medium: String? = null,
    val semibold: String? = null,
    val bold: String? = null,
    val heavy: String? = null,
) {
    /** CSS weight to file. */
    val files: Map<Int, String>
        get() = buildMap {
            regular?.let { put(400, it) }
            medium?.let { put(500, it) }
            semibold?.let { put(600, it) }
            bold?.let { put(700, it) }
            heavy?.let { put(800, it) }
        }
}

@Serializable
data class SkinBackground(
    val image: String = "",
    /** How far the page's own colour is laid back over the picture, so text stays readable. */
    val dim: Float = 0.5f,
    /** Blur radius in dp. */
    val blur: Float = 0f,
)

/** The player options a skin picks. These are the same settings the user has; see [PlayerLook]. */
@Serializable
data class SkinPlayer(
    val layout: String? = null,
    val theme: String? = null,
    val lyricsStyle: String? = null,
    val liquidGlass: Boolean? = null,
    val vinyl: SkinVinyl? = null,
    val tapeDeck: SkinTapeDeck? = null,
    val speaker: SkinSpeaker? = null,
)

@Serializable
data class SkinVinyl(
    val colorMode: String? = null,
    val finish: String? = null,
    val color: String? = null,
    val secondaryColor: String? = null,
)

@Serializable
data class SkinTapeDeck(
    val finish: String? = null,
    val colorMode: String? = null,
    val color: String? = null,
    val tape: String? = null,
    val cover: String? = null,
)

@Serializable
data class SkinSpeaker(
    val finish: String? = null,
    val colorMode: String? = null,
    val color: String? = null,
    val fullSpeaker: Boolean? = null,
    val moveWithMusic: Boolean? = null,
)

/** The player settings a skin sets, with null for each one it leaves to the user. */
@Serializable
data class PlayerLook(
    val layout: NowPlayingLayout? = null,
    /** By layout, as each keeps its own. */
    val themes: Map<NowPlayingLayout, PlayerTheme> = emptyMap(),
    val lyricsStyle: LyricsStyle? = null,
    val liquidGlass: Boolean? = null,
    val vinyl: VinylAppearance? = null,
    val tapeDeck: TapeDeckAppearance? = null,
    val speaker: SpeakerAppearance? = null,
)

/** What the player settings were before a skin was applied, and what the skin made them. */
@Serializable
data class SkinRestore(val before: PlayerLook = PlayerLook(), val written: PlayerLook = PlayerLook()) {

    /**
     * What to write back when the skin comes off, given the settings as they are [now]. A setting the user has
     * changed since is theirs and stays: only one still standing as the skin left it goes back.
     */
    fun undo(now: PlayerLook): PlayerLook = PlayerLook(
        layout = before.layout.takeIf { written.layout != null && now.layout == written.layout },
        themes = before.themes.filterKeys { it in written.themes && now.themes[it] == written.themes[it] },
        lyricsStyle = before.lyricsStyle.takeIf { written.lyricsStyle != null && now.lyricsStyle == written.lyricsStyle },
        liquidGlass = before.liquidGlass.takeIf { written.liquidGlass != null && now.liquidGlass == written.liquidGlass },
        vinyl = before.vinyl.takeIf { written.vinyl != null && now.vinyl == written.vinyl },
        tapeDeck = before.tapeDeck.takeIf { written.tapeDeck != null && now.tapeDeck == written.tapeDeck },
        speaker = before.speaker.takeIf { written.speaker != null && now.speaker == written.speaker },
    )
}

private inline fun <reified T : Enum<T>> enumOrNull(name: String?): T? = enumValues<T>().firstOrNull { it.name == name }

private inline fun <reified T : Enum<T>> enumNamed(name: String?, fallback: T): T = enumOrNull<T>(name) ?: fallback

/** Colours have been through [SkinValidator] by the time this runs, so one that doesn't parse can't reach it. */
fun SkinPlayer.toLook(): PlayerLook = PlayerLook(
    layout = enumOrNull<NowPlayingLayout>(layout),
    // For the layout the skin picks, or every one if it picks none.
    themes = enumOrNull<PlayerTheme>(theme)?.let { picked ->
        (enumOrNull<NowPlayingLayout>(layout)?.let(::listOf) ?: NowPlayingLayout.entries).associateWith {
            // The default layout has no plain backdrop of its own to offer.
            if (it == NowPlayingLayout.DEFAULT && picked == PlayerTheme.SOLID) PlayerTheme.DEFAULT else picked
        }
    }.orEmpty(),
    // The app reads a saved DEFAULT back as MOTION, so storing it would look like a change the user made.
    lyricsStyle = enumOrNull<LyricsStyle>(lyricsStyle)?.let { if (it == LyricsStyle.DEFAULT) LyricsStyle.MOTION else it },
    liquidGlass = liquidGlass,
    vinyl = vinyl?.toAppearance(),
    tapeDeck = tapeDeck?.let {
        val default = TapeDeckAppearance()
        TapeDeckAppearance(
            finish = enumNamed(it.finish, default.finish),
            colorMode = enumNamed(it.colorMode, default.colorMode),
            customColor = it.color?.let(::parseSkinColor) ?: default.customColor,
            tape = enumNamed(it.tape, default.tape),
            cover = enumNamed(it.cover, default.cover),
        )
    },
    speaker = speaker?.let {
        val default = SpeakerAppearance()
        SpeakerAppearance(
            finish = enumNamed(it.finish, default.finish),
            colorMode = enumNamed(it.colorMode, default.colorMode),
            customColor = it.color?.let(::parseSkinColor) ?: default.customColor,
            fullSpeaker = it.fullSpeaker ?: default.fullSpeaker,
            moveWithMusic = it.moveWithMusic ?: default.moveWithMusic,
        )
    },
)

private fun SkinVinyl.toAppearance(): VinylAppearance {
    val default = VinylAppearance()
    return VinylAppearance(
        colorMode = enumNamed(colorMode, default.colorMode),
        finish = enumNamed(finish, default.finish),
        customColor = color?.let(::parseSkinColor) ?: default.customColor,
        secondaryColor = secondaryColor?.let(::parseSkinColor),
    )
}
