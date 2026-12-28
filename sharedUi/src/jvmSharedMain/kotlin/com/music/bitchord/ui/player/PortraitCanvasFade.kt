package com.music.bitchord.ui.player

/**
 * The widest portrait clip that keeps running full-height behind the controls
 * under [PortraitClipScrim]. Wider portrait clips (such as Apple Music 3:4
 * motion covers at ~0.75) dissolve cleanly above the title, artist, and action
 * buttons instead of bleeding behind them.
 */
internal const val PORTRAIT_SCRIM_MAX_ASPECT = 0.7f

/** Softer dissolve band used when a 3:4-class portrait clip is trimmed above the credits. */
internal const val PORTRAIT_TRIMMED_FADE_FRACTION = 0.18f

/** Compact-window variant of [PORTRAIT_TRIMMED_FADE_FRACTION]. */
internal const val COMPACT_PORTRAIT_TRIMMED_FADE_FRACTION = 0.16f

internal data class PortraitCanvasFade(
    val fadeEndPx: Float,
    val fadeFraction: Float,
    val trimmed: Boolean,
)

/**
 * Computes where a top-aligned, width-contained portrait clip dissolves into
 * the backdrop and how tall its smootherstep feather is.
 *
 * - For 3:4-class portrait clips (`aspect >= PORTRAIT_SCRIM_MAX_ASPECT`) whose
 *   natural height extends past [heroHeightPx] (into Title / Artist / Like / ...),
 *   trims [PortraitCanvasFade.fadeEndPx] to [heroHeightPx] so the credits and
 *   action buttons always sit on the darkened, lightness-capped backdrop.
 * - For tall `< 0.7f` clips or tall viewports where the clip already ends above
 *   [heroHeightPx], preserves the untrimmed bottom and exact
 *   `(heroHeightPx * heroFadeFraction / rawBottomPx)` dissolve height.
 */
internal fun computePortraitCanvasFade(
    aspect: Float,
    viewWidthPx: Float,
    viewHeightPx: Float,
    heroHeightPx: Float,
    heroFadeFraction: Float,
    compactPortrait: Boolean = false,
): PortraitCanvasFade {
    if (aspect <= 0f || aspect >= 1f || viewWidthPx <= 0f || viewHeightPx <= 0f) {
        return PortraitCanvasFade(fadeEndPx = 0f, fadeFraction = 0f, trimmed = false)
    }
    val viewAspect = viewWidthPx / viewHeightPx
    val rawBottomPx = if (aspect >= viewAspect) viewWidthPx / aspect else viewHeightPx
    val trimmed = aspect >= PORTRAIT_SCRIM_MAX_ASPECT && heroHeightPx > 0f && rawBottomPx > heroHeightPx
    val fadeEndPx = if (trimmed) heroHeightPx else rawBottomPx
    val fadeFraction = if (trimmed) {
        val target = if (compactPortrait) {
            COMPACT_PORTRAIT_TRIMMED_FADE_FRACTION
        } else {
            PORTRAIT_TRIMMED_FADE_FRACTION
        }
        maxOf(heroFadeFraction, target).coerceIn(0f, 1f)
    } else if (fadeEndPx > 0f) {
        (heroHeightPx * heroFadeFraction / fadeEndPx).coerceIn(0f, 1f)
    } else {
        0f
    }
    return PortraitCanvasFade(fadeEndPx = fadeEndPx, fadeFraction = fadeFraction, trimmed = trimmed)
}
