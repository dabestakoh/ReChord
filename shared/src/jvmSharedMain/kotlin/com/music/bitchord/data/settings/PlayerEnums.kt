package com.music.bitchord.data.settings

/**
 * Stream bitrate ceiling on the YouTube fallback path — MEDIUM, HIGH and
 * LOSSLESS all mean "whatever the best available Opus format is" there; what
 * actually tells them apart is which other sources are allowed to answer
 * *before* YouTube gets asked. That part is [permits], and the rungs read:
 *
 * - [LOSSLESS] — the user's own addons and JioSaavn both asked.
 * - [HIGH] — the addons skipped, JioSaavn asked.
 * - [MEDIUM] and [LOW] — both skipped; YouTube's own Opus ladder is all there
 *   is, capped at [maxKbps].
 *
 * [hourly] is what the ceiling costs in data over an hour of listening, which
 * is the only part of this a user actually cares about on a metered plan.
 */
enum class AudioQuality(
    val maxKbps: Int,
    val label: String,
    val detail: String,
    val hourly: String,
) {
    LOW(64, "Low", "~64 kbps · smallest download", "29 MB/hr"),
    MEDIUM(Int.MAX_VALUE, "Medium", "Best available · ~171 kbps Opus", "77 MB/hr"),
    HIGH(Int.MAX_VALUE, "High", "Up to 320kbps where available, YouTube fallback", "144 MB/hr"),
    LOSSLESS(Int.MAX_VALUE, "Lossless", "Your addons, bit-exact where available", "300+ MB/hr"),
    ;
}

enum class NowPlayingLayout {
    DEFAULT, SPECTRUM, VINYL, POSTER, TAPE_DECK, SPEAKER,

    /** Drawn by an extension. Never saved: what is saved is the extension's layout, and the built-in one under it. */
    EXTENSION,
    ;

    companion object {
        /** The layouts ReChord has itself. */
        val builtIn: List<NowPlayingLayout> = entries - EXTENSION
    }
}

/** The drawn style of the player's progress bar. */
enum class SeekbarStyle { CAPSULE, BOLD, CLASSIC }

enum class VinylColorMode { BLACK, ALBUM, CUSTOM }

enum class VinylFinish {
    PLAIN, TRANSLUCENT, SMOKED, MARBLED, SWIRL, GALAXY, SPLATTER, SPLIT, COLOR_IN_COLOR,
    SHIMMER, METALLIC, GLITTER, PICTURE_DISC, PINWHEEL, TRI_COLOR, GOLD_RECORD,
}

data class VinylAppearance(
    val colorMode: VinylColorMode = VinylColorMode.BLACK,
    val finish: VinylFinish = VinylFinish.PLAIN,
    val customColor: Int = 0xFF275C79.toInt(),
    val secondaryColor: Int? = null,
)

/** The metal (or plastic) the Tape Deck layout's tape reels are made of. */
enum class ReelFinish { ALUMINUM, BLACK, GOLD, CHROME, SMOKED }

/** What colours the Tape Deck layout's reels: their own finish, the album art, or a picked colour. */
enum class ReelColorMode { NATURAL, ALBUM, CUSTOM }

/** The colour of the tape wound on the Tape Deck layout's reels. */
enum class TapeColor { BROWN, BLACK }

/**
 * How much of the Tape Deck layout's reels the album cover fills: the supply reel's centre, the whole face
 * of both reels with their windows left open to the tape, or both reels as solid cover discs.
 */
enum class ReelCover { CENTER, WHOLE_REEL, FULL }

data class TapeDeckAppearance(
    val finish: ReelFinish = ReelFinish.ALUMINUM,
    val colorMode: ReelColorMode = ReelColorMode.NATURAL,
    val customColor: Int = 0xFF33668D.toInt(),
    val tape: TapeColor = TapeColor.BROWN,
    val cover: ReelCover = ReelCover.CENTER,
)

/** What the Speaker layout's cone is made of. */
enum class SpeakerConeFinish { PAPER, WOVEN, ALUMINUM }

/** What colours the Speaker layout's driver: its own graphite, the album art, or a picked colour. */
enum class SpeakerColorMode { GRAPHITE, ALBUM, CUSTOM }

data class SpeakerAppearance(
    val finish: SpeakerConeFinish = SpeakerConeFinish.PAPER,
    val colorMode: SpeakerColorMode = SpeakerColorMode.GRAPHITE,
    val customColor: Int = 0xFF4B4E6D.toInt(),
    /** Shows all of the speaker instead of a close-up cropped by the screen's edge. */
    val fullSpeaker: Boolean = false,
    /** The cone pumps with the music's bass while a song plays. */
    val moveWithMusic: Boolean = true,
)

/** What colours the Spectrum visualizer layout's bars. */
enum class SpectrumColorMode { MONOCHROME, ALBUM_ART, MATERIAL_YOU, CUSTOM }

/** How the Spectrum visualizer layout draws its 24 frequency bands. */
enum class SpectrumStyle { BARS, LED_SEGMENTS, MIRROR }

data class SpectrumAppearance(
    val colorMode: SpectrumColorMode = SpectrumColorMode.ALBUM_ART,
    val style: SpectrumStyle = SpectrumStyle.BARS,
    val customColor: Int = 0xFF00E5FF.toInt(),
    val showPeakHold: Boolean = true,
)

enum class LyricsStyle(val rises: Boolean, val blooms: Boolean, val shimmers: Boolean) {
    DEFAULT(rises = true, blooms = true, shimmers = false),
    MOTION(rises = true, blooms = true, shimmers = false),
    WAVE(rises = false, blooms = true, shimmers = true),
    LIFT(rises = true, blooms = false, shimmers = false),
    PLAIN(rises = false, blooms = false, shimmers = false),
}

/** What the phone's main player stands on, below the artwork. */
enum class PlayerTheme {
    /** The artwork's own colours hung off its bottom edge, as a mesh. */
    DEFAULT,

    /** v1.5's four quantised blobs, drifting behind the whole screen. */
    LEGACY,

    /** The cover blurred across the whole screen, as the lyrics and queue are. */
    SIMPLE,

    /** Each alternate skin's original dark tinted studio backdrop (subtle 36% mesh on Poster). */
    SOLID,

    /** Matches the app's harmonized surface and accent color uniformly across skins. */
    APP_THEME,
}

/** The surface that was last open inside the expanded player. */
enum class LastPlayerScreen {
    MAIN,
    LYRICS,
    QUEUE,
}
