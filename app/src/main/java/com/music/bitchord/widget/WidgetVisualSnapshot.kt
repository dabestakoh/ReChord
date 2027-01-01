package com.music.bitchord.widget

import android.content.Context
import com.music.bitchord.data.settings.AccentStyle
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.PlayerTheme
import com.music.bitchord.data.settings.SpeakerAppearance
import com.music.bitchord.data.settings.TapeDeckAppearance
import com.music.bitchord.data.settings.VinylAppearance
import com.music.bitchord.data.settings.computeAccessibleAccentArgb
import com.music.bitchord.ui.player.WidgetSkinForm
import com.music.bitchord.ui.player.WidgetSkinSpec

/**
 * Snapshot of the user's current visual, theme, and skin framing settings used when rendering
 * a home-screen widget.
 *
 * Reads live [AppSettings] flows (initialized in [com.music.bitchord.BitChordApplication.onCreate])
 * and maps [AccentStyle] to a dark-surface WCAG-AA accent color so widgets stay visually cohesive
 * with the app's color theme, per-skin [PlayerTheme] backgrounds, and framing toggles.
 */
internal data class WidgetVisualSnapshot(
    val playerLayout: NowPlayingLayout = NowPlayingLayout.DEFAULT,
    val accentStyle: AccentStyle = AccentStyle.RECHORD,
    val accentArgb: Int = computeAccessibleAccentArgb(AccentStyle.RECHORD, darkTheme = true),
    val defaultTheme: PlayerTheme = PlayerTheme.DEFAULT,
    val vinylTheme: PlayerTheme = PlayerTheme.SOLID,
    val posterTheme: PlayerTheme = PlayerTheme.SOLID,
    val tapeDeckTheme: PlayerTheme = PlayerTheme.SOLID,
    val speakerTheme: PlayerTheme = PlayerTheme.SOLID,
    val spectrumTheme: PlayerTheme = PlayerTheme.SOLID,
    val vinylLandscapeFullDisc: Boolean = false,
    val tapeDeckWholeReels: Boolean = true,
    val tapeDeckReelsLevel: Boolean = false,
    val vinylAppearance: VinylAppearance = VinylAppearance(),
    val tapeDeckAppearance: TapeDeckAppearance = TapeDeckAppearance(),
    val speakerAppearance: SpeakerAppearance = SpeakerAppearance(),
) {
    val isMonochrome: Boolean get() = accentStyle == AccentStyle.MONOCHROME

    /** Active [PlayerTheme] configured for [skin]. */
    fun themeFor(skin: NowPlayingLayout): PlayerTheme = when (skin) {
        NowPlayingLayout.DEFAULT, NowPlayingLayout.EXTENSION -> defaultTheme
        NowPlayingLayout.VINYL -> vinylTheme
        NowPlayingLayout.POSTER -> posterTheme
        NowPlayingLayout.TAPE_DECK -> tapeDeckTheme
        NowPlayingLayout.SPEAKER -> speakerTheme
        NowPlayingLayout.SPECTRUM -> spectrumTheme
    }

    /** Single-source builder so cache keys and canvas renders always agree on every field. */
    fun toSpec(
        skin: NowPlayingLayout,
        form: WidgetSkinForm,
        widthPx: Int,
        heightPx: Int,
        bandPx: Int,
        density: Float,
        isPlaying: Boolean,
        isRtl: Boolean,
    ): WidgetSkinSpec = WidgetSkinSpec(
        skin = skin,
        form = form,
        widthPx = widthPx,
        heightPx = heightPx,
        bandPx = bandPx,
        density = density,
        isPlaying = isPlaying,
        isRtl = isRtl,
        accentArgb = accentArgb,
        isMonochrome = isMonochrome,
        playerTheme = themeFor(skin),
        vinylLandscapeFullDisc = vinylLandscapeFullDisc,
        tapeDeckWholeReels = tapeDeckWholeReels,
        tapeDeckReelsLevel = tapeDeckReelsLevel,
        vinylAppearance = vinylAppearance,
        tapeDeckAppearance = tapeDeckAppearance,
        speakerAppearance = speakerAppearance,
    )

    companion object {
        fun load(context: Context): WidgetVisualSnapshot {
            val style = AppSettings.accentStyle.value
            val accent = computeAccessibleAccentArgb(style, darkTheme = true)
            return WidgetVisualSnapshot(
                playerLayout = AppSettings.nowPlayingLayout.value,
                accentStyle = style,
                accentArgb = accent,
                defaultTheme = AppSettings.playerTheme.value,
                vinylTheme = AppSettings.vinylPlayerTheme.value,
                posterTheme = AppSettings.posterPlayerTheme.value,
                tapeDeckTheme = AppSettings.tapeDeckPlayerTheme.value,
                speakerTheme = AppSettings.speakerPlayerTheme.value,
                spectrumTheme = AppSettings.spectrumPlayerTheme.value,
                vinylLandscapeFullDisc = AppSettings.vinylLandscapeFullDisc.value,
                tapeDeckWholeReels = AppSettings.tapeDeckWholeReels.value,
                tapeDeckReelsLevel = AppSettings.tapeDeckReelsLevel.value,
                vinylAppearance = AppSettings.vinylAppearance.value,
                tapeDeckAppearance = AppSettings.tapeDeckAppearance.value,
                speakerAppearance = AppSettings.speakerAppearance.value,
            )
        }
    }
}
