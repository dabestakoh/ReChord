package com.music.bitchord.ui.player

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.music.bitchord.data.settings.GraphicsEffects
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.PlayerTheme
import com.music.bitchord.data.settings.ReelCover
import com.music.bitchord.data.settings.computeHarmonizedSurfacePalette
import com.music.bitchord.data.settings.SpeakerAppearance
import com.music.bitchord.data.settings.TapeDeckAppearance
import com.music.bitchord.data.settings.VinylAppearance
import com.music.bitchord.data.settings.VinylFinish
import com.music.bitchord.ui.player.automix.artworkMeshColors
import com.music.bitchord.ui.player.layouts.common.computeAuroraBlob
import com.music.bitchord.ui.player.layouts.common.tuneAuroraPalette
import com.music.bitchord.ui.player.layouts.poster.PosterArc
import com.music.bitchord.ui.player.layouts.poster.PosterSidewaysArc
import com.music.bitchord.ui.player.layouts.poster.addPosterMask
import com.music.bitchord.ui.player.layouts.poster.addPosterSidewaysMask
import com.music.bitchord.ui.player.layouts.speaker.BezelLight
import com.music.bitchord.ui.player.layouts.speaker.ConeTexture
import com.music.bitchord.ui.player.layouts.speaker.SPEAKER_ARC_FRACTION
import com.music.bitchord.ui.player.layouts.speaker.SPEAKER_CAP_FRACTION
import com.music.bitchord.ui.player.layouts.speaker.SPEAKER_CROPPED_ARC
import com.music.bitchord.ui.player.layouts.speaker.SPEAKER_FULL_ARC
import com.music.bitchord.ui.player.layouts.speaker.SpeakerColors
import com.music.bitchord.ui.player.layouts.speaker.SpeakerGeometry
import com.music.bitchord.ui.player.layouts.speaker.SpeakerGrain
import com.music.bitchord.ui.player.layouts.speaker.SurroundLight
import com.music.bitchord.ui.player.layouts.speaker.drawScreenBezel
import com.music.bitchord.ui.player.layouts.speaker.drawSpeakerCone
import com.music.bitchord.ui.player.layouts.speaker.drawSpeakerFrame
import com.music.bitchord.ui.player.layouts.speaker.drawSpeakerSurround
import com.music.bitchord.ui.player.layouts.speaker.speakerColors
import com.music.bitchord.ui.player.layouts.speaker.speakerShadow
import com.music.bitchord.ui.player.layouts.tapedeck.DeckArt
import com.music.bitchord.ui.player.layouts.tapedeck.REEL_HUB_FRACTION
import com.music.bitchord.ui.player.layouts.tapedeck.ReelArt
import com.music.bitchord.ui.player.layouts.tapedeck.ReelColors
import com.music.bitchord.ui.player.layouts.tapedeck.ReelsGeometry
import com.music.bitchord.ui.player.layouts.tapedeck.drawDeck
import com.music.bitchord.ui.player.layouts.tapedeck.drawHubFittings
import com.music.bitchord.ui.player.layouts.tapedeck.drawReelBase
import com.music.bitchord.ui.player.layouts.tapedeck.drawReelFront
import com.music.bitchord.ui.player.layouts.tapedeck.drawTape
import com.music.bitchord.ui.player.layouts.tapedeck.reelColors
import com.music.bitchord.ui.player.layouts.tapedeck.woundTape
import com.music.bitchord.ui.player.layouts.vinyl.buildGrooveOverlayCache
import com.music.bitchord.ui.player.layouts.vinyl.buildVinylWaxCache
import com.music.bitchord.ui.player.layouts.vinyl.drawArm
import com.music.bitchord.ui.player.layouts.vinyl.drawGrooveOverlay
import com.music.bitchord.ui.player.layouts.vinyl.drawTonearmMount
import com.music.bitchord.ui.player.layouts.vinyl.drawVinylWax
import com.music.bitchord.ui.player.layouts.vinyl.resolveVinylColors
import com.music.bitchord.ui.theme.artworkPlayerAccent
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Surface shape a home-screen widget asks [WidgetSkinCanvas] to compose. */
enum class WidgetSkinForm {
    /** 2×2 (or < 215dp wide) square widget: skin stage above a stacked title + transport band. */
    COMPACT,

    /** 4×2 (or >= 215dp wide, < 196dp tall) wide widget: split for Vinyl/Poster/Speaker, full-deck for Tape Deck. */
    WIDE,

    /** 4×3 / 4×4 (>= 196dp tall) full showcase card: generous skin stage above a 5-button transport deck. */
    LARGE,

    /** 4×1 capsule body background. */
    PILL_BODY,

    /** 4×1 circular artwork badge on the capsule's start edge. */
    PILL_BADGE,
}

/** Everything needed to deterministically render and cache one widget skin bitmap. */
data class WidgetSkinSpec(
    val skin: NowPlayingLayout,
    val form: WidgetSkinForm,
    val widthPx: Int,
    val heightPx: Int,
    val bandPx: Int,
    val density: Float,
    val isPlaying: Boolean,
    val isRtl: Boolean,
    val accentArgb: Int,
    val isMonochrome: Boolean,
    val playerTheme: PlayerTheme = PlayerTheme.SOLID,
    val vinylLandscapeFullDisc: Boolean = false,
    val tapeDeckWholeReels: Boolean = true,
    val tapeDeckReelsLevel: Boolean = false,
    val vinylAppearance: VinylAppearance = VinylAppearance(),
    val tapeDeckAppearance: TapeDeckAppearance = TapeDeckAppearance(),
    val speakerAppearance: SpeakerAppearance = SpeakerAppearance(),
) {
    /** Unique cache key covering every visual input that affects the rendered bitmap. */
    fun cacheKey(artKey: String): String {
        val appearanceTag = when (skin) {
            NowPlayingLayout.VINYL ->
                "${vinylAppearance.colorMode.ordinal}:${vinylAppearance.finish.ordinal}:${vinylAppearance.customColor}:${vinylAppearance.secondaryColor ?: "n"}:${if (vinylLandscapeFullDisc) 1 else 0}"
            NowPlayingLayout.TAPE_DECK ->
                "${tapeDeckAppearance.finish.ordinal}:${tapeDeckAppearance.colorMode.ordinal}:${tapeDeckAppearance.customColor}:${tapeDeckAppearance.tape.ordinal}:${tapeDeckAppearance.cover.ordinal}:${if (tapeDeckWholeReels) 1 else 0}:${if (tapeDeckReelsLevel) 1 else 0}"
            NowPlayingLayout.SPEAKER ->
                "${speakerAppearance.finish.ordinal}:${speakerAppearance.colorMode.ordinal}:${speakerAppearance.customColor}:${if (speakerAppearance.fullSpeaker) 1 else 0}:${if (vinylLandscapeFullDisc) 1 else 0}"
            NowPlayingLayout.POSTER,
            NowPlayingLayout.SPECTRUM,
            NowPlayingLayout.DEFAULT,
            NowPlayingLayout.EXTENSION,
            -> "base"
        }
        val stateSensitive = skin == NowPlayingLayout.VINYL ||
            skin == NowPlayingLayout.TAPE_DECK ||
            skin == NowPlayingLayout.SPEAKER
        val playTag = if (stateSensitive && isPlaying) "1" else "0"
        val rtlTag = if (isRtl) "r" else "l"
        val monoTag = if (isMonochrome) "m" else accentArgb.toString(16)
        return "wskin|${skin.ordinal}|${form.ordinal}|t${playerTheme.ordinal}|$artKey|${widthPx}x${heightPx}|$bandPx|$playTag|$rtlTag|$monoTag|$appearanceTag"
    }
}

/** Pure placement result for close-up Start-edge cropped Speaker widget drivers. */
internal data class WidgetCloseUpDriverPlacement(
    val center: Offset,
    val radius: Float,
    val capRadius: Float,
    val stageOffsetX: Float,
    val stageWidth: Float,
)

/** Pure placement result for close-up Start-edge cropped Vinyl records & corner tonearm. */
internal data class WidgetCloseUpVinylPlacement(
    val center: Offset,
    val pivot: Offset,
    val radius: Float,
    val labelRadius: Float,
    val reach: Float,
    val stageOffsetX: Float,
    val stageWidth: Float,
)

/**
 * Headless offscreen widget renderer reusing the exact same Compose [DrawScope] skin code
 * as Now Playing (Vinyl wax/tonearm, Poster curved rim, Tape Deck open reels/head/sensor,
 * and Speaker cast-metal driver/14-ridge cone/glass bezel/rim arc) plus all 4 [PlayerTheme] backgrounds.
 *
 * Lives directly in `ui.player` (outside `layouts/common`) so [LayoutIsolationTest] stays green
 * and zero artwork geometry is duplicated in Android XML or custom Canvas code.
 */
object WidgetSkinCanvas {

    /**
     * Wide skins that place the iconic visual stage on the Start ~44% and the title/artist/controls
     * on the End ~56% (`widget_media_wide_split.xml`), leaving the artwork unobstructed.
     */
    fun usesSplitWideLayout(skin: NowPlayingLayout): Boolean = when (skin) {
        NowPlayingLayout.VINYL,
        NowPlayingLayout.POSTER,
        NowPlayingLayout.SPEAKER,
        -> true
        NowPlayingLayout.DEFAULT,
        NowPlayingLayout.TAPE_DECK,
        NowPlayingLayout.SPECTRUM,
        NowPlayingLayout.EXTENSION,
        -> false
    }

    /**
     * Skins whose `4×1` Pill paints its own full-bleed curved artwork slice inside [WidgetSkinForm.PILL_BODY]
     * instead of showing the separate circular `widget_art` badge (avoiding circle-vs-curved-rim clash).
     */
    fun usesFullBleedPillArt(skin: NowPlayingLayout): Boolean = skin == NowPlayingLayout.POSTER

    /**
     * Resolves whether a Speaker widget renders the whole driver (vs close-up Start-edge crop),
     * matching Now Playing [com.music.bitchord.ui.player.layouts.speaker.SpeakerLayout]:
     * `fullSpeaker` shows whole everywhere; `landscapeFullDisc` also shows whole on `WIDE` (`4×2`).
     */
    internal fun resolveSpeakerWholeMode(
        form: WidgetSkinForm,
        fullSpeaker: Boolean,
        landscapeFullDisc: Boolean,
    ): Boolean = fullSpeaker || (form == WidgetSkinForm.WIDE && landscapeFullDisc)

    /**
     * Resolves whether a Vinyl widget renders the whole disc (vs close-up Start-edge crop),
     * matching Now Playing [com.music.bitchord.ui.player.layouts.vinyl.VinylLayout] where
     * `landscapeFullDisc` is landscape-only (`WIDE` `4×2`).
     */
    internal fun resolveVinylWholeMode(
        form: WidgetSkinForm,
        landscapeFullDisc: Boolean,
    ): Boolean = form == WidgetSkinForm.WIDE && landscapeFullDisc

    /**
     * Pure close-up Speaker driver geometry matching Now Playing Speaker's bold Start-edge crop:
     * - On `WIDE` (`4×2` split): fills the Start 45% stage vertically while guaranteeing the center
     *   album cover screen stays 100% unclipped inside the Start edge and the outer frame clears
     *   the End text/controls column.
     * - On `COMPACT` / `LARGE` (`2×2`, `3×2`, `4×3`, `4×4`, wide tablets): hero-scale driver
     *   sweeping ~82–90% across the card width (zero dead right half) with the cover screen
     *   guaranteed 100% inside card bounds and strictly above the bottom transport band.
     */
    internal fun resolveWidgetCloseUpSpeakerGeometry(
        width: Float,
        height: Float,
        bandPx: Float,
        wideSplit: Boolean,
        isRtl: Boolean,
    ): WidgetCloseUpDriverPlacement {
        val safeW = width.coerceAtLeast(1f)
        val safeH = height.coerceAtLeast(1f)
        val stageW = if (wideSplit) safeW * 0.45f else safeW
        val stageOffsetX = if (wideSplit && isRtl) safeW - stageW else 0f
        if (wideSplit) {
            // 1.33 * 0.68 + 0.05 = 0.9544 <= 0.96 -> guarantees cover unclipped AND frame inside stageW.
            val radius = min(safeH * 0.56f, stageW * 0.68f).coerceAtLeast(12f)
            val capRadius = radius * SPEAKER_CAP_FRACTION
            val minLocalCx = capRadius + stageW * 0.05f
            val maxLocalCx = (stageW * 0.96f - radius).coerceAtLeast(minLocalCx)
            val localCx = max(stageW * 0.28f, minLocalCx).coerceAtMost(maxLocalCx)
            val cx = if (isRtl) stageOffsetX + stageW - localCx else stageOffsetX + localCx
            return WidgetCloseUpDriverPlacement(
                center = Offset(cx, safeH * 0.50f),
                radius = radius,
                capRadius = capRadius,
                stageOffsetX = stageOffsetX,
                stageWidth = stageW,
            )
        }
        val availStageH = (safeH - bandPx).coerceAtLeast(safeH * 0.22f)
        val topPad = max(2f, safeH * 0.04f).coerceAtMost(availStageH * 0.20f)
        val maxRadiusForCover = ((availStageH - topPad) / (2f * SPEAKER_CAP_FRACTION)).coerceAtLeast(12f)
        val radius = min(min(safeW * 0.64f, safeH * 0.80f), maxRadiusForCover).coerceAtLeast(12f)
        val capRadius = radius * SPEAKER_CAP_FRACTION
        val minLocalCx = capRadius + safeW * 0.05f
        val startCropCap = (radius * 0.78f).coerceAtLeast(minLocalCx)
        val maxLocalCx = min(safeW * 0.88f - radius, startCropCap).coerceAtLeast(minLocalCx)
        val targetLocalCx = (safeW * 0.86f - radius).coerceIn(minLocalCx, maxLocalCx)
        val cx = if (isRtl) safeW - targetLocalCx else targetLocalCx
        val minCy = capRadius + topPad
        val maxCy = (availStageH - capRadius).coerceAtLeast(minCy)
        val cy = (radius * 0.90f).coerceIn(minCy, maxCy)
        return WidgetCloseUpDriverPlacement(
            center = Offset(cx, cy),
            radius = radius,
            capRadius = capRadius,
            stageOffsetX = 0f,
            stageWidth = safeW,
        )
    }

    /** Exact Now Playing Vinyl center-label proportion (`VinylDisc.kt`), meeting `drawGrooveOverlay`'s 0.534r inner ring. */
    internal const val VINYL_LABEL_FRACTION = 0.516f

    /**
     * Pure close-up Vinyl platter & tonearm geometry matching Now Playing Vinyl's Start-edge crop
     * and Speaker's bold height-filling scale:
     * - On `WIDE` (`4×2` split): fills the Start 46% stage vertically (`min(0.56h, 0.68 stageW)`,
     *   matching Speaker's hero presence) while keeping the turntable plinth mount (`dist >= 1.16r`)
     *   and outer wax rim clear of each other and of the End text/controls column, and keeping the
     *   `0.516r` center label's center comfortably inside the Start edge (100% unclipped on wider
     *   cards, gentle Now-Playing-style edge bleed on tall phone cards).
     * - On `COMPACT` / `LARGE` (`2×2`, `3×2`, `4×3`, `4×4`, wide tablets): bold Start-edge platter
     *   with the `0.516r` center album label strictly inside top/bottom bounds above the transport
     *   band, generous top-right plinth mount clearance, and a tonearm `reach` guaranteed to satisfy
     *   the law-of-cosines triangle inequality for both playing (0.84r) and paused (1.08r).
     */
    internal fun resolveWidgetCloseUpVinylGeometry(
        width: Float,
        height: Float,
        bandPx: Float,
        wideSplit: Boolean,
        isRtl: Boolean,
    ): WidgetCloseUpVinylPlacement {
        val safeW = width.coerceAtLeast(1f)
        val safeH = height.coerceAtLeast(1f)
        val stageW = if (wideSplit) safeW * 0.46f else safeW
        val stageOffsetX = if (wideSplit && isRtl) safeW - stageW else 0f

        val radius: Float
        val labelRadius: Float
        val localCx: Float
        val localCy: Float
        val localPivotX: Float
        val localPivotY: Float

        if (wideSplit) {
            // Match Speaker close-up's bold vertical scale (0.56h / 0.68 stageW).
            radius = min(safeH * 0.56f, stageW * 0.68f).coerceAtLeast(12f)
            labelRadius = radius * VINYL_LABEL_FRACTION
            localCy = safeH * 0.50f
            localPivotY = safeH * 0.15f
            val pivotTargetX = stageW * 0.90f
            val dy = localCy - localPivotY
            val minMountClearance = radius * 1.16f
            val minDxForMount = sqrt(max(0f, minMountClearance * minMountClearance - dy * dy))
            val maxCxByMount = pivotTargetX - minDxForMount
            val maxCxByStage = stageW * 0.93f - radius
            val startCropCap = radius * 0.72f
            val minCxFloor = min(stageW * 0.16f, radius * 0.55f)
            val maxLocalCx = min(min(maxCxByStage, maxCxByMount), startCropCap).coerceAtLeast(minCxFloor)
            val preferredCx = labelRadius + stageW * 0.03f
            localCx = preferredCx.coerceIn(minCxFloor, maxLocalCx)
            val minPivotX = (localCx + minDxForMount).coerceAtMost(stageW * 0.92f)
            localPivotX = min(pivotTargetX, localCx + radius * 1.42f).coerceAtLeast(minPivotX)
        } else {
            val availStageH = (safeH - bandPx).coerceAtLeast(safeH * 0.22f)
            val topPad = max(2f, safeH * 0.04f).coerceAtMost(availStageH * 0.20f)
            val maxRadiusForLabel = ((availStageH - topPad) / (2f * VINYL_LABEL_FRACTION)).coerceAtLeast(12f)
            radius = min(min(safeW * 0.60f, safeH * 0.78f), maxRadiusForLabel).coerceAtLeast(12f)
            labelRadius = radius * VINYL_LABEL_FRACTION
            val minCy = labelRadius + topPad
            val maxCy = (availStageH - labelRadius).coerceAtLeast(minCy)
            localCy = (radius * 0.84f).coerceIn(minCy, maxCy)
            localPivotY = safeH * 0.14f
            val pivotTargetX = safeW * 0.89f
            val dy = localCy - localPivotY
            val minMountClearance = radius * 1.16f
            val minDxForMount = sqrt(max(0f, minMountClearance * minMountClearance - dy * dy))
            val maxCxByMount = pivotTargetX - minDxForMount
            val maxCxByStage = safeW * 0.88f - radius
            val startCropCap = radius * 0.75f
            val minCxFloor = min(safeW * 0.16f, radius * 0.55f)
            val maxLocalCx = min(min(maxCxByStage, maxCxByMount), startCropCap).coerceAtLeast(minCxFloor)
            val preferredCx = max(safeW * 0.86f - radius, labelRadius + safeW * 0.03f)
            localCx = preferredCx.coerceIn(minCxFloor, maxLocalCx)
            val minPivotX = (localCx + minDxForMount).coerceAtMost(safeW * 0.92f)
            localPivotX = min(pivotTargetX, localCx + radius * 1.48f).coerceAtLeast(minPivotX)
        }

        val dist = hypot(localCx - localPivotX, localCy - localPivotY).coerceAtLeast(1f)
        val playGroove = radius * 0.84f
        val pauseGroove = radius * 1.08f
        val minValidReach = max(abs(dist - playGroove), abs(dist - pauseGroove)) + radius * 0.08f
        val maxValidReach = (dist + playGroove - radius * 0.08f).coerceAtLeast(minValidReach)
        val reach = (radius * if (wideSplit) 1.12f else 1.24f)
            .coerceIn(minValidReach, maxValidReach)
            .coerceAtLeast(1f)

        val cx = if (isRtl) stageOffsetX + stageW - localCx else stageOffsetX + localCx
        val pivotX = if (isRtl) stageOffsetX + stageW - localPivotX else stageOffsetX + localPivotX
        return WidgetCloseUpVinylPlacement(
            center = Offset(cx, localCy),
            pivot = Offset(pivotX, localPivotY),
            radius = radius,
            labelRadius = labelRadius,
            reach = reach,
            stageOffsetX = stageOffsetX,
            stageWidth = stageW,
        )
    }

    /**
     * Pure Tape Deck reel & transport geometry for card widgets:
     * - `COMPACT` (`2×2`) uses whole `STAGGERED`/`LEVEL` layout strictly inside `height - bandPx`
     *   so neither reel nor the lower tape rollers/pinch roller drop behind the bottom controls band.
     * - `WIDE` (`4×2`) & `LARGE` (`4×3`/`4×4`) honor the user's `wholeReels` and `levelReels` toggles.
     */
    internal fun resolveWidgetTapeDeckGeometry(
        width: Float,
        height: Float,
        bandPx: Float,
        form: WidgetSkinForm,
        wholeReels: Boolean,
        levelReels: Boolean,
    ): ReelsGeometry {
        val safeW = width.coerceAtLeast(1f)
        val safeH = height.coerceAtLeast(1f)
        val isCompact = form == WidgetSkinForm.COMPACT
        val deckH = if (isCompact) {
            (safeH - bandPx).coerceAtLeast(safeH * 0.38f)
        } else {
            val bandShare = if (form == WidgetSkinForm.WIDE) 0.72f else 0.90f
            (safeH - bandPx * bandShare).coerceAtLeast(safeH * 0.50f)
        }
        return ReelsGeometry(
            size = Size(safeW, deckH),
            landscape = true,
            wholeReels = if (isCompact) true else wholeReels,
            levelReels = levelReels,
        )
    }

    /**
     * Width of the curved sideways Poster cover slice on a `4×1` Pill capsule (`widget_art` is hidden).
     * Keeps the curved rim (`topX = 0.90 * width`) cleanly inside the reserved Start column (`~86dp`)
     * so it stops clear of the title and heart icon while filling the left capsule end seamlessly.
     */
    internal fun resolvePosterPillAccentWidth(width: Float, height: Float): Float {
        val safeW = width.coerceAtLeast(1f)
        val safeH = height.coerceAtLeast(1f)
        return min(safeH * 1.12f, safeW * 0.25f).coerceAtLeast(1f)
    }

    /**
     * Resolves the album-driven highlight color for a widget skin, falling back to the user's
     * active accent (or neutral light silver in Monochrome) when no artwork is available.
     */
    fun resolvePaletteColor(
        cover: ImageBitmap?,
        fallbackAccentArgb: Int,
        isMonochrome: Boolean,
    ): Color {
        if (isMonochrome) return Color(0xFFB8BDC8)
        val fromCover = cover?.let { runCatching { artworkPlayerAccent(it) }.getOrNull() }
        if (fromCover != null && fromCover != Color.Unspecified) return fromCover
        return Color(fallbackAccentArgb)
    }

    /**
     * Renders the requested [spec] headlessly onto a fresh [ImageBitmap] (ARGB_8888).
     * Safe to invoke from background threads (`Dispatchers.Default`); requires no Activity.
     *
     * [blurredBackdrop] is an optional pre-blurred cover image supplied by `MediaWidgetArt`
     * for [PlayerTheme.DEFAULT] (soft color wash) and [PlayerTheme.SIMPLE] (full blurred cover).
     */
    fun render(
        spec: WidgetSkinSpec,
        cover: ImageBitmap?,
        artKey: String,
        blurredBackdrop: ImageBitmap? = null,
    ): ImageBitmap {
        val w = spec.widthPx.coerceAtLeast(1)
        val h = spec.heightPx.coerceAtLeast(1)
        val bitmap = ImageBitmap(w, h)
        val canvas = ComposeCanvas(bitmap)
        val palette = resolvePaletteColor(cover, spec.accentArgb, spec.isMonochrome)
        val accent = if (spec.isMonochrome) Color(0xFFD2D6DE) else palette
        val layoutDir = if (spec.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
        val safeDensity = spec.density.coerceIn(1f, 5f)
        CanvasDrawScope().draw(
            density = Density(safeDensity),
            layoutDirection = layoutDir,
            canvas = canvas,
            size = Size(w.toFloat(), h.toFloat()),
        ) {
            when (spec.skin) {
                NowPlayingLayout.VINYL -> drawVinylSkin(spec, cover, blurredBackdrop, artKey, palette, accent)
                NowPlayingLayout.POSTER -> drawPosterSkin(spec, cover, blurredBackdrop, artKey, palette, accent)
                NowPlayingLayout.TAPE_DECK -> drawTapeDeckSkin(spec, cover, blurredBackdrop, artKey, palette, accent)
                NowPlayingLayout.SPEAKER -> drawSpeakerSkin(spec, cover, blurredBackdrop, artKey, palette, accent)
                NowPlayingLayout.SPECTRUM,
                NowPlayingLayout.DEFAULT, NowPlayingLayout.EXTENSION -> drawStandardFallback(spec, cover, blurredBackdrop, artKey, palette, accent)
            }
        }
        return bitmap
    }

    // ---- Shared PlayerTheme Backdrops (Solid / Blend / Aura / Blur) ----

    private fun DrawScope.drawThemedSkinBackdrop(
        spec: WidgetSkinSpec,
        cover: ImageBitmap?,
        blurredBackdrop: ImageBitmap?,
        artKey: String,
        palette: Color,
        accent: Color,
        solidDrawer: DrawScope.() -> Unit,
    ) {
        when (spec.playerTheme) {
            PlayerTheme.SOLID -> solidDrawer()
            PlayerTheme.APP_THEME -> {
                val surfaces = computeHarmonizedSurfacePalette(spec.accentArgb, darkTheme = true)
                val bgColor = Color(surfaces.background)
                val surfaceColor = Color(surfaces.surface)
                drawRect(
                    Brush.verticalGradient(
                        0f to surfaceColor,
                        0.55f to bgColor,
                        1f to bgColor,
                    ),
                )
                drawRect(
                    Brush.radialGradient(
                        0f to Color(spec.accentArgb).copy(alpha = 0.14f),
                        0.72f to Color.Transparent,
                        center = Offset.Zero,
                        radius = size.maxDimension.coerceAtLeast(1f) * 1.1f,
                    ),
                )
            }
            PlayerTheme.DEFAULT -> {
                // Blend: cover's own deeply diffused colours carrying across the widget.
                if (blurredBackdrop != null && !spec.isMonochrome) {
                    drawCroppedCover(blurredBackdrop, Rect(Offset.Zero, size))
                    // Soft radial bloom and contrast veil so Blend feels lush while keeping white text crisp.
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.22f),
                            0.55f to Color.Black.copy(alpha = 0.26f),
                            1f to Color.Black.copy(alpha = 0.44f),
                        ),
                    )
                } else {
                    val top = if (spec.isMonochrome) Color(0xFF23252B) else lerp(Color(0xFF141620), palette, 0.56f)
                    val mid = if (spec.isMonochrome) Color(0xFF15171C) else lerp(Color(0xFF0E1018), accent, 0.36f)
                    val bottom = if (spec.isMonochrome) Color(0xFF0B0C0F) else lerp(Color(0xFF07080D), palette, 0.22f)
                    drawRect(
                        Brush.linearGradient(
                            listOf(top, mid, bottom),
                            start = Offset.Zero,
                            end = Offset(size.width, size.height),
                        ),
                    )
                }
            }
            PlayerTheme.LEGACY -> {
                // Aura: 4 vivid radial aurora blobs tuned from the real cover palette.
                val rawColors = if (spec.isMonochrome) {
                    listOf(Color(0xFF42464F), Color(0xFF2F333B), Color(0xFF565B66), Color(0xFF22252B))
                } else {
                    val extracted = cover?.let { runCatching { artworkMeshColors(it) }.getOrNull() }
                    if (!extracted.isNullOrEmpty()) extracted else listOf(palette, accent)
                }
                val tuned = tuneAuroraPalette(rawColors)
                val baseColor = lerp(Color(0xFF121318), tuned.first(), 0.34f)
                drawRect(baseColor)
                val phaseRad = 0.65f
                val maxDim = size.maxDimension.coerceAtLeast(1f)
                for (i in 0 until 4) {
                    val blob = computeAuroraBlob(i, phaseRad, bassBloom = 0f)
                    val center = Offset(blob.centerXFraction * size.width, blob.centerYFraction * size.height)
                    val radius = (blob.radiusFraction * maxDim).coerceAtLeast(1f)
                    val color = tuned[i]
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to color.copy(alpha = blob.alpha),
                            0.35f to color.copy(alpha = blob.alpha * 0.68f),
                            0.72f to color.copy(alpha = blob.alpha * 0.22f),
                            1f to Color.Transparent,
                            center = center,
                            radius = radius,
                        ),
                        radius = radius,
                        center = center,
                    )
                }
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.16f),
                        0.5f to Color.Black.copy(alpha = 0.12f),
                        1f to Color.Black.copy(alpha = 0.36f),
                    ),
                )
            }
            PlayerTheme.SIMPLE -> {
                // Blur: full blurred album artwork behind the skin stage.
                if (blurredBackdrop != null) {
                    drawCroppedCover(blurredBackdrop, Rect(Offset.Zero, size))
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.26f),
                            0.55f to Color.Black.copy(alpha = 0.30f),
                            1f to Color.Black.copy(alpha = 0.48f),
                        ),
                    )
                } else {
                    solidDrawer()
                }
            }
        }
    }

    /** Protects End-side title/artist/controls in 4×2 split widgets over bright Blur/Blend/Aura art. */
    private fun DrawScope.drawSplitEndReadabilityScrim(spec: WidgetSkinSpec) {
        if (spec.playerTheme == PlayerTheme.SOLID || spec.playerTheme == PlayerTheme.APP_THEME) return
        val w = size.width
        val brush = if (spec.isRtl) {
            Brush.horizontalGradient(
                0f to Color.Black.copy(alpha = 0.42f),
                0.56f to Color.Black.copy(alpha = 0.26f),
                0.76f to Color.Transparent,
                startX = 0f,
                endX = w,
            )
        } else {
            Brush.horizontalGradient(
                0.24f to Color.Transparent,
                0.44f to Color.Black.copy(alpha = 0.26f),
                1f to Color.Black.copy(alpha = 0.42f),
                startX = 0f,
                endX = w,
            )
        }
        drawRect(brush)
    }

    // ---- Vinyl ----

    private fun DrawScope.drawVinylSkin(
        spec: WidgetSkinSpec,
        cover: ImageBitmap?,
        blurredBackdrop: ImageBitmap?,
        artKey: String,
        palette: Color,
        accent: Color,
    ) {
        val w = size.width
        val h = size.height
        val d = spec.density.coerceAtLeast(1f)
        when (spec.form) {
            WidgetSkinForm.PILL_BADGE -> {
                val r = min(w, h) * 0.495f
                val c = Offset(w / 2f, h / 2f)
                drawVinylRecord(
                    center = c,
                    radius = r,
                    spec = spec,
                    cover = cover,
                    artKey = artKey,
                    palette = palette,
                    labelFraction = VINYL_LABEL_FRACTION,
                    detailed = false,
                )
            }
            WidgetSkinForm.PILL_BODY -> {
                drawThemedSkinBackdrop(spec, cover, blurredBackdrop, artKey, palette, accent) {
                    drawStudioBackdrop(palette, accent, tintAmount = 0.24f, isMonochrome = spec.isMonochrome)
                }
                drawRect(
                    Brush.linearGradient(
                        0f to Color.White.copy(alpha = 0.08f),
                        0.45f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.36f),
                        start = Offset.Zero,
                        end = Offset(w, h),
                    ),
                )
                drawCapsuleRimHighlight(accent, d, spec.isMonochrome)
            }
            WidgetSkinForm.WIDE -> {
                drawThemedSkinBackdrop(spec, cover, blurredBackdrop, artKey, palette, accent) {
                    drawStudioBackdrop(palette, accent, tintAmount = 0.22f, isMonochrome = spec.isMonochrome)
                }
                drawSplitEndReadabilityScrim(spec)
                if (resolveVinylWholeMode(spec.form, spec.vinylLandscapeFullDisc)) {
                    // Whole circular vinyl disc inside the Start ~44% stage.
                    val discR = min(h * 0.43f, w * 0.205f).coerceAtLeast(8f)
                    val cx = if (spec.isRtl) w * 0.765f else w * 0.235f
                    val cy = h * 0.50f
                    val center = Offset(cx, cy)
                    drawVinylShadow(center, discR)
                    drawVinylRecord(
                        center = center,
                        radius = discR,
                        spec = spec,
                        cover = cover,
                        artKey = artKey,
                        palette = palette,
                        labelFraction = VINYL_LABEL_FRACTION,
                        detailed = true,
                    )
                    drawWholeWidgetTonearm(
                        discCenter = center,
                        discRadius = discR,
                        isPlaying = spec.isPlaying,
                        isRtl = spec.isRtl,
                        compact = false,
                    )
                } else {
                    // Default close-up Start-edge cropped record matching Now Playing Vinyl.
                    drawCloseUpVinylStage(
                        bandPx = 0f,
                        wideSplit = true,
                        spec = spec,
                        cover = cover,
                        artKey = artKey,
                        palette = palette,
                    )
                }
                drawTopSpecularSheen(d)
            }
            WidgetSkinForm.COMPACT,
            WidgetSkinForm.LARGE,
            -> {
                drawThemedSkinBackdrop(spec, cover, blurredBackdrop, artKey, palette, accent) {
                    drawStudioBackdrop(palette, accent, tintAmount = 0.22f, isMonochrome = spec.isMonochrome)
                }
                // Portrait/square Vinyl widgets always match Now Playing Vinyl Portrait's close-up framing
                // (`vinylLandscapeFullDisc` is landscape-only).
                drawCloseUpVinylStage(
                    bandPx = spec.bandPx.toFloat(),
                    wideSplit = false,
                    spec = spec,
                    cover = cover,
                    artKey = artKey,
                    palette = palette,
                )
                drawBottomLegibilityScrim(
                    spec.bandPx.toFloat(),
                    strength = if (spec.playerTheme == PlayerTheme.SOLID || spec.playerTheme == PlayerTheme.APP_THEME) 0.84f else 0.90f,
                )
                drawTopSpecularSheen(d)
            }
        }
    }

    private fun DrawScope.drawCloseUpVinylStage(
        bandPx: Float,
        wideSplit: Boolean,
        spec: WidgetSkinSpec,
        cover: ImageBitmap?,
        artKey: String,
        palette: Color,
    ) {
        val placement = resolveWidgetCloseUpVinylGeometry(
            width = size.width,
            height = size.height,
            bandPx = bandPx,
            wideSplit = wideSplit,
            isRtl = spec.isRtl,
        )
        val radius = placement.radius
        val reach = placement.reach
        val u = radius / 0.703f

        // Compute law-of-cosines groove angle in canonical LTR space so needle lands cleanly on the groove.
        val ltrDx = if (spec.isRtl) placement.pivot.x - placement.center.x else placement.center.x - placement.pivot.x
        val ltrDy = placement.center.y - placement.pivot.y
        val dist = hypot(ltrDx, ltrDy).coerceAtLeast(1f)
        val towardCenter = atan2(ltrDy, ltrDx)
        val targetGroove = if (spec.isPlaying) radius * 0.84f else radius * 1.08f
        val cosVal = ((reach * reach + dist * dist - targetGroove * targetGroove) / (2f * reach * dist))
            .coerceIn(-1f, 1f)
        val swingDeg = (towardCenter - acos(cosVal)) * (180f / PI.toFloat())

        // Draw cast drop shadow unclipped on the split edge so its soft halo fades gently behind the text column.
        drawVinylShadow(placement.center, radius)
        clipRect(
            left = placement.stageOffsetX,
            top = 0f,
            right = (placement.stageOffsetX + placement.stageWidth).coerceAtMost(size.width),
            bottom = size.height,
        ) {
            drawVinylRecord(
                center = placement.center,
                radius = radius,
                spec = spec,
                cover = cover,
                artKey = artKey,
                palette = palette,
                labelFraction = VINYL_LABEL_FRACTION,
                detailed = true,
            )
            // Exact Now Playing turntable plinth mount, cue lever & sweeping tonearm.
            val pivot = placement.pivot
            val liftShift = if (spec.isPlaying) u * 0.012f else u * 0.024f
            val paintArmAssembly: DrawScope.() -> Unit = {
                drawTonearmMount(pivot, u, shadows = true)
                rotate(swingDeg, pivot) {
                    translate(liftShift, liftShift * 1.25f) {
                        drawArm(pivot, reach, u, Color.Black.copy(alpha = 0.28f))
                    }
                    val s = if (spec.isPlaying) 1f else 1.02f
                    scale(s, s, pivot) {
                        drawArm(pivot, reach, u, null)
                    }
                }
            }
            if (spec.isRtl) {
                withTransform({ scale(-1f, 1f, pivot = pivot) }) { paintArmAssembly() }
            } else {
                paintArmAssembly()
            }
        }
    }

    private fun DrawScope.drawVinylShadow(center: Offset, radius: Float) {
        drawCircle(
            Brush.radialGradient(
                0.72f to Color.Black.copy(alpha = 0.54f),
                1f to Color.Transparent,
                center = center + Offset(0f, radius * 0.06f),
                radius = radius * 1.16f,
            ),
            radius = radius * 1.16f,
            center = center + Offset(0f, radius * 0.06f),
        )
    }

    private fun DrawScope.drawVinylRecord(
        center: Offset,
        radius: Float,
        spec: WidgetSkinSpec,
        cover: ImageBitmap?,
        artKey: String,
        palette: Color,
        labelFraction: Float,
        detailed: Boolean,
    ) {
        val style = spec.vinylAppearance
        val colors = resolveVinylColors(style, palette)
        val pictureCover = style.finish == VinylFinish.PICTURE_DISC && cover != null
        val discClip = Path().apply { addOval(Rect(center, radius)) }
        val waxCache = buildVinylWaxCache(
            finish = style.finish,
            seedKey = artKey,
            r = radius,
            center = center,
            base = colors.base,
            tint = colors.tint,
            darkTint = colors.darkTint,
            accent = colors.accent,
        )
        val grooves = buildGrooveOverlayCache(
            center = center,
            radius = radius,
            finePeriodPx = (radius / 38f).coerceAtLeast(1.8f),
            bandWidthPx = (radius / 26f).coerceAtLeast(1.5f),
            detailed = detailed,
        )
        clipPath(discClip) {
            if (pictureCover && cover != null) {
                drawCroppedCover(cover, Rect(center, radius))
            }
            drawVinylWax(
                finish = style.finish,
                r = radius,
                center = center,
                base = colors.base,
                tint = colors.tint,
                darkTint = colors.darkTint,
                accent = colors.accent,
                hasArtwork = cover != null,
                cache = waxCache,
            )
            drawGrooveOverlay(
                c = center,
                r = radius,
                pictureCover = pictureCover,
                cache = grooves,
                gapStrokePx = (radius * 0.008f).coerceAtLeast(0.75f),
                sheenStrokePx = (radius * 0.011f).coerceAtLeast(1f),
            )
        }
        val labelR = radius * labelFraction
        if (!pictureCover) {
            val labelRect = Rect(center, labelR)
            val labelClip = Path().apply { addOval(labelRect) }
            clipPath(labelClip) {
                if (cover != null) {
                    drawCroppedCover(cover, labelRect)
                } else {
                    drawCircle(
                        Brush.radialGradient(
                            0f to lerp(palette, Color.White, 0.16f),
                            1f to lerp(palette, Color.Black, 0.55f),
                            center = center,
                            radius = labelR,
                        ),
                        radius = labelR,
                        center = center,
                    )
                }
            }
            // Match VinylDisc.kt subtle double-hairline label rim (no center hole or metallic spindle).
            val d = spec.density.coerceAtLeast(1f)
            val outerStroke = (0.8f * d).coerceAtLeast(1.2f)
            val innerStroke = (0.5f * d).coerceAtLeast(0.8f)
            drawCircle(Color.Black.copy(alpha = 0.28f), (labelR - outerStroke * 0.5f).coerceAtLeast(1f), center, style = Stroke(outerStroke))
            drawCircle(Color.White.copy(alpha = 0.14f), labelR * 0.94f, center, style = Stroke(innerStroke))
        }
    }

    private fun DrawScope.drawWholeWidgetTonearm(
        discCenter: Offset,
        discRadius: Float,
        isPlaying: Boolean,
        isRtl: Boolean,
        compact: Boolean,
    ) {
        val u = discRadius * 1.55f
        val pivotDx = if (compact) discRadius * 0.84f else discRadius * 0.78f
        val pivotX = if (isRtl) discCenter.x - pivotDx else discCenter.x + pivotDx
        val pivotY = (discCenter.y - discRadius * 0.80f).coerceAtLeast(discRadius * 0.18f)
        val pivot = Offset(pivotX, pivotY)
        val reach = discRadius * 1.12f
        val swing = if (isPlaying) 114f else 90f
        val liftShift = if (isPlaying) u * 0.012f else u * 0.024f
        val drawAssembly: DrawScope.() -> Unit = {
            drawTonearmMount(pivot, u, shadows = true)
            rotate(swing, pivot) {
                translate(liftShift, liftShift * 1.25f) {
                    drawArm(pivot, reach, u, Color.Black.copy(alpha = 0.28f))
                }
                val s = if (isPlaying) 1f else 1.02f
                scale(s, s, pivot) {
                    drawArm(pivot, reach, u, null)
                }
            }
        }
        if (isRtl) {
            withTransform({ scale(-1f, 1f, pivot = pivot) }) { drawAssembly() }
        } else {
            drawAssembly()
        }
    }

    // ---- Poster ----

    private fun DrawScope.drawPosterSkin(
        spec: WidgetSkinSpec,
        cover: ImageBitmap?,
        blurredBackdrop: ImageBitmap?,
        artKey: String,
        palette: Color,
        accent: Color,
    ) {
        val w = size.width
        val h = size.height
        val d = spec.density.coerceAtLeast(1f)
        val rimInk = lerp(accent, Color.White, 0.34f)
        when (spec.form) {
            WidgetSkinForm.PILL_BADGE -> {
                val rect = Rect(Offset.Zero, size)
                val clip = Path().apply { addOval(rect) }
                clipPath(clip) {
                    if (cover != null) {
                        drawCroppedCover(cover, rect)
                    } else {
                        drawStudioBackdrop(palette, accent, tintAmount = 0.35f, isMonochrome = spec.isMonochrome)
                    }
                }
                drawCircle(
                    rimInk.copy(alpha = 0.85f),
                    radius = min(w, h) / 2f - d,
                    center = Offset(w / 2f, h / 2f),
                    style = Stroke(2f * d),
                )
            }
            WidgetSkinForm.PILL_BODY -> {
                drawThemedSkinBackdrop(spec, cover, blurredBackdrop, artKey, palette, accent) {
                    drawPosterCardBackdrop(palette, spec.isMonochrome)
                }
                // Keep white title & transport icons legible over bright Blend/Aura/Blur covers without dimming the Start cover slice.
                drawRect(
                    Brush.horizontalGradient(
                        0f to Color.Black.copy(alpha = 0.10f),
                        0.28f to Color.Black.copy(alpha = 0.34f),
                        1f to Color.Black.copy(alpha = 0.44f),
                        startX = if (spec.isRtl) w else 0f,
                        endX = if (spec.isRtl) 0f else w,
                    ),
                )
                // Full-bleed curved sideways Poster cover slice (`widget_art` is hidden on POSTER pills).
                val accentW = resolvePosterPillAccentWidth(w, h)
                val gutter = (w - accentW).coerceAtLeast(1f)
                val coverSize = Size(accentW, h)
                val mask = Path().apply { addPosterSidewaysMask(size, gutter) }
                val arc = PosterSidewaysArc(coverSize, outward = 0f, verticalInset = 0f)
                drawPosterClippedSideways(mask, arc.path, cover, Rect(0f, 0f, accentW, h), rimInk, d, spec.isRtl)
                drawCapsuleRimHighlight(rimInk, d, spec.isMonochrome)
            }
            WidgetSkinForm.WIDE -> {
                drawThemedSkinBackdrop(spec, cover, blurredBackdrop, artKey, palette, accent) {
                    drawPosterCardBackdrop(palette, spec.isMonochrome)
                }
                drawSplitEndReadabilityScrim(spec)
                val gutter = w * 0.50f
                val coverSize = Size((w - gutter).coerceAtLeast(1f), h)
                val mask = Path().apply { addPosterSidewaysMask(size, gutter) }
                val arc = PosterSidewaysArc(coverSize, outward = 0f, verticalInset = 0f)
                drawPosterClippedSideways(mask, arc.path, cover, Rect(0f, 0f, coverSize.width, h), rimInk, d, spec.isRtl)
                drawTopSpecularSheen(d)
            }
            WidgetSkinForm.COMPACT,
            WidgetSkinForm.LARGE,
            -> {
                drawThemedSkinBackdrop(spec, cover, blurredBackdrop, artKey, palette, accent) {
                    drawPosterCardBackdrop(palette, spec.isMonochrome)
                }
                val footerScale = if (spec.form == WidgetSkinForm.LARGE) 0.96f else 0.86f
                val footer = (spec.bandPx * footerScale).coerceIn(h * 0.24f, h * 0.58f)
                val coverHeight = (h - footer).coerceAtLeast(1f)
                val mask = Path().apply { addPosterMask(size, footer = footer, fraction = 1f) }
                clipPath(mask) {
                    if (cover != null) {
                        drawCroppedCover(cover, Rect(0f, 0f, w, coverHeight))
                    } else {
                        drawStudioBackdrop(palette, accent, tintAmount = 0.40f, isMonochrome = spec.isMonochrome)
                    }
                    drawRect(
                        Brush.verticalGradient(
                            0.62f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.28f),
                            startY = 0f,
                            endY = coverHeight,
                        ),
                        size = Size(w, coverHeight),
                    )
                }
                val arc = PosterArc(Size(w, coverHeight), inward = 0f, horizontalInset = 0f, curveHeight = coverHeight)
                drawPath(arc.path, rimInk.copy(alpha = 0.26f), style = Stroke(4.5f * d, cap = StrokeCap.Round))
                drawPath(arc.path, rimInk.copy(alpha = 0.90f), style = Stroke(1.6f * d, cap = StrokeCap.Round))
                drawBottomLegibilityScrim(
                    spec.bandPx.toFloat(),
                    strength = if (spec.playerTheme == PlayerTheme.SOLID || spec.playerTheme == PlayerTheme.APP_THEME) 0.72f else 0.84f,
                )
                drawTopSpecularSheen(d)
            }
        }
    }

    private fun DrawScope.drawPosterClippedSideways(
        mask: Path,
        arcPath: Path,
        cover: ImageBitmap?,
        coverRect: Rect,
        rimInk: Color,
        density: Float,
        isRtl: Boolean,
    ) {
        val w = size.width
        val h = size.height
        val targetRect = if (isRtl) Rect(w - coverRect.right, 0f, w - coverRect.left, h) else coverRect
        val paintCoverAndRim: DrawScope.() -> Unit = {
            clipPath(mask) {
                if (isRtl) {
                    // Counter-mirror so cover artwork itself is never horizontally reversed in RTL.
                    withTransform({ scale(-1f, 1f, pivot = Offset(w / 2f, h / 2f)) }) {
                        if (cover != null) {
                            drawCroppedCover(cover, targetRect)
                        } else {
                            drawRect(
                                Brush.linearGradient(listOf(Color(0xFF343B52), Color(0xFF191D2B))),
                                topLeft = targetRect.topLeft,
                                size = targetRect.size,
                            )
                        }
                    }
                } else {
                    if (cover != null) {
                        drawCroppedCover(cover, coverRect)
                    } else {
                        drawRect(
                            Brush.linearGradient(listOf(Color(0xFF343B52), Color(0xFF191D2B))),
                            topLeft = coverRect.topLeft,
                            size = coverRect.size,
                        )
                    }
                }
            }
            drawPath(arcPath, rimInk.copy(alpha = 0.28f), style = Stroke(5f * density, cap = StrokeCap.Round))
            drawPath(arcPath, rimInk.copy(alpha = 0.92f), style = Stroke(1.7f * density, cap = StrokeCap.Round))
        }
        if (isRtl) {
            withTransform({ scale(-1f, 1f, pivot = Offset(w / 2f, h / 2f)) }) { paintCoverAndRim() }
        } else {
            paintCoverAndRim()
        }
    }

    private fun DrawScope.drawPosterCardBackdrop(palette: Color, isMonochrome: Boolean) {
        val top = if (isMonochrome) Color(0xFF17181C) else lerp(Color(0xFF12141E), palette, 0.34f)
        val bottom = if (isMonochrome) Color(0xFF0A0B0E) else lerp(Color(0xFF07080D), palette, 0.20f)
        drawRect(Brush.verticalGradient(listOf(top, bottom)))
    }

    // ---- Tape Deck ----

    private fun DrawScope.drawTapeDeckSkin(
        spec: WidgetSkinSpec,
        cover: ImageBitmap?,
        blurredBackdrop: ImageBitmap?,
        artKey: String,
        palette: Color,
        accent: Color,
    ) {
        val w = size.width
        val h = size.height
        val d = spec.density.coerceAtLeast(1f)
        val colors = reelColors(spec.tapeDeckAppearance, palette)
        val effects = GraphicsEffects()
        when (spec.form) {
            WidgetSkinForm.PILL_BADGE -> {
                val wound = widgetWoundTape(colors)
                val r = min(w, h) * 0.49f
                val c = Offset(w / 2f, h / 2f)
                val reel = ReelArt(c, r, colors, d, wound, effects)
                drawReelBase(reel, r * 0.78f, angle = 24f, onto = false)
                drawReelFront(reel, angle = 24f, blankHub = false, cover = spec.tapeDeckAppearance.cover)
                drawReelCoverImage(reel, cover, angle = 24f, mode = spec.tapeDeckAppearance.cover)
                drawHubFittings(reel, angle = 24f, cover = spec.tapeDeckAppearance.cover)
            }
            WidgetSkinForm.PILL_BODY -> {
                drawThemedSkinBackdrop(spec, cover, blurredBackdrop, artKey, palette, accent) {
                    drawTapeFaceplateBackdrop(palette, spec.isMonochrome)
                }
                val tapeY = h - 4f * d
                drawLine(
                    colors.tapeLight.copy(alpha = 0.55f),
                    start = Offset(w * 0.16f, tapeY),
                    end = Offset(w * 0.88f, tapeY),
                    strokeWidth = 1.5f * d,
                    cap = StrokeCap.Round,
                )
                val ledX = if (spec.isRtl) w * 0.08f else w * 0.92f
                val led = Offset(ledX, h * 0.24f)
                if (spec.isPlaying) {
                    drawCircle(
                        Brush.radialGradient(
                            0f to Color(0xAA59F08A),
                            1f to Color.Transparent,
                            center = led,
                            radius = 7f * d,
                        ),
                        radius = 7f * d,
                        center = led,
                    )
                    drawCircle(Color(0xFF72F79E), 2.2f * d, led)
                } else {
                    drawCircle(Color(0xFF2E333C), 2.2f * d, led)
                }
                drawCapsuleRimHighlight(accent, d, spec.isMonochrome)
            }
            WidgetSkinForm.WIDE,
            WidgetSkinForm.COMPACT,
            WidgetSkinForm.LARGE,
            -> {
                val wound = widgetWoundTape(colors)
                drawThemedSkinBackdrop(spec, cover, blurredBackdrop, artKey, palette, accent) {
                    drawTapeFaceplateBackdrop(palette, spec.isMonochrome)
                }
                val g = resolveWidgetTapeDeckGeometry(
                    width = w,
                    height = h,
                    bandPx = spec.bandPx.toFloat(),
                    form = spec.form,
                    wholeReels = spec.tapeDeckWholeReels,
                    levelReels = spec.tapeDeckReelsLevel,
                )
                val supplyArt = ReelArt(g.supply, g.radius, colors, d, wound, effects)
                val takeUpArt = ReelArt(g.takeUp, g.radius, colors, d, wound, effects)
                val deck = DeckArt(g, shadows = true)
                val supplyPack = g.radius * 0.80f
                val takeUpPack = g.radius * 0.62f
                val supplyAngle = 12f
                val takeUpAngle = 48f

                drawReelBase(supplyArt, supplyPack, supplyAngle, onto = false)
                drawReelBase(takeUpArt, takeUpPack, takeUpAngle, onto = true)
                drawTape(
                    deck = deck,
                    supplyPack = supplyPack,
                    takeUpPack = takeUpPack,
                    from = 0f,
                    to = 1f,
                    travel = if (spec.isPlaying) 0.4f else 0f,
                    colors = colors,
                )
                drawDeck(deck = deck, travel = 0f, tapeInSensor = spec.isPlaying)

                val coverMode = spec.tapeDeckAppearance.cover
                drawReelFront(supplyArt, supplyAngle, blankHub = false, cover = coverMode)
                drawReelCoverImage(supplyArt, cover, supplyAngle, coverMode)
                drawHubFittings(supplyArt, supplyAngle, coverMode)

                val coverOnBoth = coverMode != ReelCover.CENTER && cover != null
                drawReelFront(takeUpArt, takeUpAngle, blankHub = !coverOnBoth, cover = coverMode)
                if (coverOnBoth) {
                    drawReelCoverImage(takeUpArt, cover, takeUpAngle, coverMode)
                }
                drawHubFittings(takeUpArt, takeUpAngle, if (coverOnBoth) coverMode else ReelCover.CENTER)

                drawBottomLegibilityScrim(
                    spec.bandPx.toFloat(),
                    strength = if (spec.playerTheme == PlayerTheme.SOLID || spec.playerTheme == PlayerTheme.APP_THEME) 0.88f else 0.92f,
                )
                drawTopSpecularSheen(d)
            }
        }
    }

    private fun DrawScope.drawReelCoverImage(
        art: ReelArt,
        cover: ImageBitmap?,
        angle: Float,
        mode: ReelCover,
    ) {
        if (cover == null || art.radius <= 0f) return
        val c = art.c
        when (mode) {
            ReelCover.CENTER -> {
                val hubR = art.radius * REEL_HUB_FRACTION
                val rect = Rect(c, hubR)
                clipPath(Path().apply { addOval(rect) }) {
                    drawCroppedCover(cover, rect)
                }
            }
            ReelCover.WHOLE_REEL -> {
                val rect = Rect(c, art.radius)
                rotate(angle, c) {
                    clipPath(art.flange) {
                        rotate(-angle, c) { drawCroppedCover(cover, rect) }
                    }
                }
            }
            ReelCover.FULL -> {
                val rect = Rect(c, art.radius)
                clipPath(Path().apply { addOval(rect) }) {
                    drawCroppedCover(cover, rect)
                }
            }
        }
    }

    private fun DrawScope.drawTapeFaceplateBackdrop(palette: Color, isMonochrome: Boolean) {
        val top = if (isMonochrome) Color(0xFF1A1B1F) else lerp(Color(0xFF171920), palette, 0.14f)
        val bottom = Color(0xFF0A0B0F)
        drawRect(Brush.verticalGradient(listOf(top, bottom)))
        drawRect(
            Brush.horizontalGradient(
                0f to Color.Transparent,
                0.32f to Color.White.copy(alpha = 0.05f),
                0.68f to Color.Transparent,
                1f to Color.White.copy(alpha = 0.03f),
            ),
        )
    }

    // ---- Speaker ----

    private fun DrawScope.drawSpeakerSkin(
        spec: WidgetSkinSpec,
        cover: ImageBitmap?,
        blurredBackdrop: ImageBitmap?,
        artKey: String,
        palette: Color,
        accent: Color,
    ) {
        val w = size.width
        val h = size.height
        val d = spec.density.coerceAtLeast(1f)
        val colors = speakerColors(spec.speakerAppearance, palette)
        val grain = SpeakerGrain.brush()
        val push = if (spec.isPlaying) 0.16f else 0f
        val lit = if (spec.isPlaying) 0.90f else 0.35f
        val showWholeWide = resolveSpeakerWholeMode(WidgetSkinForm.WIDE, spec.speakerAppearance.fullSpeaker, spec.vinylLandscapeFullDisc)
        val showWholeVertical = resolveSpeakerWholeMode(spec.form, spec.speakerAppearance.fullSpeaker, spec.vinylLandscapeFullDisc)
        when (spec.form) {
            WidgetSkinForm.PILL_BADGE -> {
                val side = min(w, h)
                drawSpeakerDriverCentered(
                    cx = w / 2f,
                    cy = h / 2f,
                    stageSide = side * 1.06f,
                    spec = spec,
                    cover = cover,
                    colors = colors,
                    accent = accent,
                    grain = null,
                    push = push,
                    lit = lit,
                    detailed = false,
                    showShadow = false,
                    showArc = false,
                    fullArc = true,
                )
            }
            WidgetSkinForm.PILL_BODY -> {
                drawThemedSkinBackdrop(spec, cover, blurredBackdrop, artKey, palette, accent) {
                    drawStudioBackdrop(palette, accent, tintAmount = 0.18f, isMonochrome = spec.isMonochrome)
                }
                val glowX = if (spec.isRtl) w * 0.86f else w * 0.14f
                drawCircle(
                    Brush.radialGradient(
                        0f to accent.copy(alpha = if (spec.isPlaying) 0.24f else 0.12f),
                        1f to Color.Transparent,
                        center = Offset(glowX, h / 2f),
                        radius = h * 1.25f,
                    ),
                    radius = h * 1.25f,
                    center = Offset(glowX, h / 2f),
                )
                drawCapsuleRimHighlight(accent, d, spec.isMonochrome)
            }
            WidgetSkinForm.WIDE -> {
                drawThemedSkinBackdrop(spec, cover, blurredBackdrop, artKey, palette, accent) {
                    drawStudioBackdrop(palette, accent, tintAmount = 0.16f, isMonochrome = spec.isMonochrome)
                }
                drawSplitEndReadabilityScrim(spec)
                if (showWholeWide) {
                    val stageSide = min(h * 0.96f, w * 0.44f).coerceAtLeast(24f)
                    val cx = if (spec.isRtl) w * 0.765f else w * 0.235f
                    val cy = h * 0.50f
                    drawSpeakerDriverCentered(
                        cx = cx,
                        cy = cy,
                        stageSide = stageSide,
                        spec = spec,
                        cover = cover,
                        colors = colors,
                        accent = accent,
                        grain = grain,
                        push = push,
                        lit = lit,
                        detailed = true,
                        showShadow = true,
                        showArc = true,
                        fullArc = true,
                    )
                } else {
                    drawCloseUpSpeakerStage(
                        wideSplit = true,
                        spec = spec,
                        cover = cover,
                        colors = colors,
                        accent = accent,
                        grain = grain,
                        push = push,
                        lit = lit,
                    )
                }
                drawTopSpecularSheen(d)
            }
            WidgetSkinForm.COMPACT,
            WidgetSkinForm.LARGE,
            -> {
                drawThemedSkinBackdrop(spec, cover, blurredBackdrop, artKey, palette, accent) {
                    drawStudioBackdrop(palette, accent, tintAmount = 0.16f, isMonochrome = spec.isMonochrome)
                }
                if (showWholeVertical) {
                    val bandFactor = if (spec.form == WidgetSkinForm.LARGE) 0.90f else 0.84f
                    val stageH = (h - spec.bandPx * bandFactor).coerceAtLeast(h * 0.48f)
                    val stageSide = min(w * 0.86f, stageH * 0.96f).coerceAtLeast(24f)
                    drawSpeakerDriverCentered(
                        cx = w * 0.50f,
                        cy = stageH * 0.52f,
                        stageSide = stageSide,
                        spec = spec,
                        cover = cover,
                        colors = colors,
                        accent = accent,
                        grain = grain,
                        push = push,
                        lit = lit,
                        detailed = true,
                        showShadow = true,
                        showArc = true,
                        fullArc = true,
                    )
                } else {
                    drawCloseUpSpeakerStage(
                        wideSplit = false,
                        spec = spec,
                        cover = cover,
                        colors = colors,
                        accent = accent,
                        grain = grain,
                        push = push,
                        lit = lit,
                    )
                }
                drawBottomLegibilityScrim(
                    spec.bandPx.toFloat(),
                    strength = if (spec.playerTheme == PlayerTheme.SOLID || spec.playerTheme == PlayerTheme.APP_THEME) 0.84f else 0.90f,
                )
                drawTopSpecularSheen(d)
            }
        }
    }

    private fun DrawScope.drawCloseUpSpeakerStage(
        wideSplit: Boolean,
        spec: WidgetSkinSpec,
        cover: ImageBitmap?,
        colors: SpeakerColors,
        accent: Color,
        grain: Brush?,
        push: Float,
        lit: Float,
    ) {
        val placement = resolveWidgetCloseUpSpeakerGeometry(
            width = size.width,
            height = size.height,
            bandPx = if (wideSplit) 0f else spec.bandPx.toFloat(),
            wideSplit = wideSplit,
            isRtl = spec.isRtl,
        )
        val stageSide = placement.radius / 0.46f
        // Draw cast drop shadow unclipped on the split edge so its soft halo fades naturally behind the text column.
        drawSpeakerShadowAt(placement.center, stageSide)
        clipRect(
            left = placement.stageOffsetX,
            top = 0f,
            right = (placement.stageOffsetX + placement.stageWidth).coerceAtMost(size.width),
            bottom = size.height,
        ) {
            drawSpeakerDriverCentered(
                cx = placement.center.x,
                cy = placement.center.y,
                stageSide = stageSide,
                spec = spec,
                cover = cover,
                colors = colors,
                accent = accent,
                grain = grain,
                push = push,
                lit = lit,
                detailed = true,
                showShadow = false,
                showArc = true,
                fullArc = false,
            )
        }
    }

    private fun DrawScope.drawSpeakerShadowAt(center: Offset, stageSide: Float) {
        val g = SpeakerGeometry(Size(stageSide, stageSide), centered = true)
        translate(center.x - stageSide / 2f, center.y - stageSide / 2f) {
            val shadow = speakerShadow(g)
            drawCircle(
                shadow,
                g.radius * 1.22f,
                g.center + Offset(g.radius * 0.06f, g.radius * 0.24f),
            )
        }
    }

    private fun DrawScope.drawSpeakerDriverCentered(
        cx: Float,
        cy: Float,
        stageSide: Float,
        spec: WidgetSkinSpec,
        cover: ImageBitmap?,
        colors: SpeakerColors,
        accent: Color,
        grain: Brush?,
        push: Float,
        lit: Float,
        detailed: Boolean,
        showShadow: Boolean,
        showArc: Boolean,
        fullArc: Boolean,
    ) {
        val g = SpeakerGeometry(Size(stageSide, stageSide), centered = true)
        translate(cx - stageSide / 2f, cy - stageSide / 2f) {
            if (showShadow) {
                val shadow = speakerShadow(g)
                drawCircle(
                    shadow,
                    g.radius * 1.22f,
                    g.center + Offset(g.radius * 0.06f, g.radius * 0.24f),
                )
            }
            drawSpeakerDriverGeometry(
                g = g,
                spec = spec,
                cover = cover,
                colors = colors,
                accent = accent,
                grain = grain,
                push = push,
                lit = lit,
                detailed = detailed,
                counterMirrorCover = false,
            )
            if (showArc) {
                drawSpeakerWidgetArc(
                    g = g,
                    accent = accent,
                    density = spec.density.coerceAtLeast(1f),
                    isPlaying = spec.isPlaying,
                    fullArc = fullArc,
                    isRtl = spec.isRtl,
                    isMonochrome = spec.isMonochrome,
                )
            }
        }
    }

    /** Draws the signature Speaker outer rim arc & glowing knob from Now Playing (`SpeakerScrubber`). */
    private fun DrawScope.drawSpeakerWidgetArc(
        g: SpeakerGeometry,
        accent: Color,
        density: Float,
        isPlaying: Boolean,
        fullArc: Boolean,
        isRtl: Boolean,
        isMonochrome: Boolean,
    ) {
        val r = g.radius * SPEAKER_ARC_FRACTION
        if (r <= 4f) return
        val arc = if (fullArc) SPEAKER_FULL_ARC else SPEAKER_CROPPED_ARC
        val arcColor = if (isMonochrome) {
            Color(0xFFE0E3EA)
        } else {
            lerp(lerp(Color(0xFFC9C6F2), accent, 0.42f), Color.White, 0.22f)
        }
        val glow = if (isPlaying) 0.96f else 0.55f
        val progress = if (isPlaying) 0.56f else 0.34f
        val trackStroke = (g.radius * 0.022f).coerceIn(1.8f * density, 4.5f * density)
        val glowStroke = (g.radius * 0.052f).coerceIn(4.0f * density, 10.5f * density)
        val coreStroke = (g.radius * 0.019f).coerceIn(1.6f * density, 4.0f * density)
        val knobR = (g.radius * 0.036f).coerceIn(3.0f * density, 7.2f * density)
        val topLeft = g.center - Offset(r, r)
        val box = Size(r * 2f, r * 2f)
        val start = arc.start - 90f
        val sweep = arc.sweep
        val paintArc: DrawScope.() -> Unit = {
            drawArc(
                Color.Black.copy(alpha = 0.52f),
                startAngle = start,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = topLeft,
                size = box,
                style = Stroke(trackStroke, cap = StrokeCap.Round),
            )
            drawArc(
                arcColor.copy(alpha = 0.28f * glow),
                startAngle = start,
                sweepAngle = sweep * progress,
                useCenter = false,
                topLeft = topLeft,
                size = box,
                style = Stroke(glowStroke, cap = StrokeCap.Round),
            )
            drawArc(
                arcColor.copy(alpha = glow),
                startAngle = start,
                sweepAngle = sweep * progress,
                useCenter = false,
                topLeft = topLeft,
                size = box,
                style = Stroke(coreStroke, cap = StrokeCap.Round),
            )
            val knob = g.pointAt(arc.angle(progress), r)
            drawCircle(Color.Black.copy(alpha = 0.40f), knobR * 1.18f, knob + Offset(0f, knobR * 0.16f))
            drawCircle(lerp(arcColor, Color.White, 0.48f), knobR, knob)
        }
        if (isRtl && !fullArc) {
            withTransform({ scale(-1f, 1f, pivot = g.center) }) { paintArc() }
        } else {
            paintArc()
        }
    }

    private fun DrawScope.drawSpeakerDriverGeometry(
        g: SpeakerGeometry,
        spec: WidgetSkinSpec,
        cover: ImageBitmap?,
        colors: SpeakerColors,
        accent: Color,
        grain: Brush?,
        push: Float,
        lit: Float,
        detailed: Boolean,
        counterMirrorCover: Boolean,
    ) {
        val d = spec.density.coerceAtLeast(1f)
        drawSpeakerFrame(g, g.center, colors, grain)
        drawSpeakerSurround(g, colors, SurroundLight(g.center), grain, push = push, glow = lit)
        val coneDiam = (g.coneRadius * 2f).coerceAtLeast(1f)
        val coneTex = ConeTexture(Size(coneDiam, coneDiam), spec.speakerAppearance.finish, d, detailed)
        translate(g.center.x - g.coneRadius, g.center.y - g.coneRadius) {
            drawSpeakerCone(coneTex, colors, spec.speakerAppearance.finish, grain, d)
        }
        val bezel = BezelLight(g.center, g.capRadius)
        drawScreenBezel(bezel, push = push, lit = lit, glowColor = accent)
        val capRect = Rect(g.center, g.capRadius)
        clipPath(Path().apply { addOval(capRect) }) {
            if (cover != null) {
                if (counterMirrorCover) {
                    withTransform({ scale(-1f, 1f, pivot = g.center) }) {
                        drawCroppedCover(cover, capRect)
                    }
                } else {
                    drawCroppedCover(cover, capRect)
                }
            } else {
                drawCircle(
                    Brush.radialGradient(
                        0f to lerp(accent, Color.White, 0.14f),
                        1f to Color(0xFF101218),
                        center = g.center,
                        radius = g.capRadius,
                    ),
                    radius = g.capRadius,
                    center = g.center,
                )
            }
            drawCircle(
                Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.22f),
                    0.42f to Color.Transparent,
                    1f to Color.Transparent,
                    start = capRect.topLeft,
                    end = capRect.bottomRight,
                ),
                radius = g.capRadius,
                center = g.center,
            )
        }
    }

    // ---- Standard fallback & shared chrome helpers ----

    private fun DrawScope.drawStandardFallback(
        spec: WidgetSkinSpec,
        cover: ImageBitmap?,
        blurredBackdrop: ImageBitmap?,
        artKey: String,
        palette: Color,
        accent: Color,
    ) {
        if (spec.form == WidgetSkinForm.PILL_BODY) {
            drawThemedSkinBackdrop(spec, cover, blurredBackdrop, artKey, palette, accent) {
                drawStudioBackdrop(palette, accent, tintAmount = 0.22f, isMonochrome = spec.isMonochrome)
            }
            drawCapsuleRimHighlight(accent, spec.density.coerceAtLeast(1f), spec.isMonochrome)
            return
        }
        if (cover != null) {
            drawCroppedCover(cover, Rect(Offset.Zero, size))
        } else {
            drawStudioBackdrop(palette, accent, tintAmount = 0.22f, isMonochrome = spec.isMonochrome)
        }
        drawBottomLegibilityScrim(spec.bandPx.toFloat(), strength = 0.78f)
    }

    private fun DrawScope.drawStudioBackdrop(
        palette: Color,
        accent: Color,
        tintAmount: Float,
        isMonochrome: Boolean,
    ) {
        val topLeft = if (isMonochrome) Color(0xFF1B1C20) else lerp(Color(0xFF12141B), palette, tintAmount)
        val bottomRight = if (isMonochrome) Color(0xFF0A0B0D) else lerp(Color(0xFF07080C), palette, tintAmount * 0.45f)
        drawRect(
            Brush.linearGradient(
                listOf(topLeft, bottomRight),
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            ),
        )
        if (!isMonochrome) {
            drawCircle(
                Brush.radialGradient(
                    0f to accent.copy(alpha = 0.14f),
                    1f to Color.Transparent,
                    center = Offset(size.width * 0.25f, size.height * 0.20f),
                    radius = size.maxDimension * 0.85f,
                ),
                radius = size.maxDimension * 0.85f,
                center = Offset(size.width * 0.25f, size.height * 0.20f),
            )
        }
    }

    private fun DrawScope.drawBottomLegibilityScrim(bandPx: Float, strength: Float) {
        if (bandPx <= 0f) return
        val top = (size.height - bandPx * 1.55f).coerceAtLeast(0f)
        drawRect(
            Brush.verticalGradient(
                0f to Color.Transparent,
                0.34f to Color.Black.copy(alpha = strength * 0.62f),
                0.72f to Color.Black.copy(alpha = strength * 0.92f),
                1f to Color.Black.copy(alpha = strength),
                startY = top,
                endY = size.height,
            ),
            topLeft = Offset(0f, top),
            size = Size(size.width, size.height - top),
        )
    }

    private fun DrawScope.drawTopSpecularSheen(density: Float) {
        val sheenH = (26f * density).coerceAtMost(size.height * 0.30f)
        drawRect(
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.10f),
                1f to Color.Transparent,
                startY = 0f,
                endY = sheenH,
            ),
            size = Size(size.width, sheenH),
        )
    }

    private fun DrawScope.drawCapsuleRimHighlight(accent: Color, density: Float, isMonochrome: Boolean) {
        val rimColor = if (isMonochrome) Color.White.copy(alpha = 0.16f) else lerp(accent, Color.White, 0.42f).copy(alpha = 0.34f)
        val stroke = (1.1f * density).coerceAtLeast(1f)
        val inset = stroke / 2f
        val r = (size.height / 2f - inset).coerceAtLeast(1f)
        drawRoundRect(
            color = rimColor,
            topLeft = Offset(inset, inset),
            size = Size((size.width - stroke).coerceAtLeast(1f), (size.height - stroke).coerceAtLeast(1f)),
            cornerRadius = CornerRadius(r, r),
            style = Stroke(stroke),
        )
    }

    private fun DrawScope.drawCroppedCover(cover: ImageBitmap, dst: Rect) {
        val dstW = dst.width.roundToInt().coerceAtLeast(1)
        val dstH = dst.height.roundToInt().coerceAtLeast(1)
        val srcW = cover.width.coerceAtLeast(1)
        val srcH = cover.height.coerceAtLeast(1)
        val scale = maxOf(dstW.toFloat() / srcW, dstH.toFloat() / srcH)
        val sampleW = (dstW / scale).roundToInt().coerceIn(1, srcW)
        val sampleH = (dstH / scale).roundToInt().coerceIn(1, srcH)
        val srcLeft = ((srcW - sampleW) / 2).coerceIn(0, srcW - sampleW)
        val srcTop = ((srcH - sampleH) / 2).coerceIn(0, srcH - sampleH)
        drawImage(
            image = cover,
            srcOffset = IntOffset(srcLeft, srcTop),
            srcSize = IntSize(sampleW, sampleH),
            dstOffset = IntOffset(dst.left.roundToInt(), dst.top.roundToInt()),
            dstSize = IntSize(dstW, dstH),
            filterQuality = FilterQuality.High,
        )
    }

    private const val WOUND_CACHE_PX = 160

    /** Dedicated widget-only wound-tape cache so 160px widget draws never evict Now Playing's full-res cache. */
    private var cachedWoundColor: Color? = null
    private var cachedWoundImage: java.lang.ref.WeakReference<ImageBitmap> = java.lang.ref.WeakReference(null)

    @Synchronized
    private fun widgetWoundTape(colors: ReelColors): ImageBitmap {
        val existing = cachedWoundImage.get()
        if (existing != null && cachedWoundColor == colors.tapeMid) return existing
        val created = woundTape(colors, WOUND_CACHE_PX)
        cachedWoundColor = colors.tapeMid
        cachedWoundImage = java.lang.ref.WeakReference(created)
        return created
    }
}
