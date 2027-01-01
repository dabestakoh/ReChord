package com.music.bitchord.ui.player.layouts.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.music.bitchord.data.settings.PlayerTheme
import com.music.bitchord.data.settings.computeHarmonizedSurfacePalette
import com.music.bitchord.ui.effects.LocalGraphicsEffects
import com.music.bitchord.ui.player.automix.ArtworkMeshBackdrop
import com.music.bitchord.ui.player.automix.FullArtworkBlurBackdrop
import com.music.bitchord.ui.player.automix.MeshGradientBackground
import com.music.bitchord.ui.player.automix.isArtworkMeshLoading
import com.music.bitchord.ui.player.automix.rememberArtworkColors
import com.music.bitchord.ui.player.automix.rememberArtworkMesh
import com.music.bitchord.ui.player.automix.rememberFullArtworkBlurImage
import com.music.bitchord.ui.theme.LocalReChordAccent
import com.music.bitchord.ui.theme.isAmoledScheme
import kotlin.math.abs

/** Resolved backdrop renderer for a [PlayerTheme] given current graphics/motion preferences. */
internal enum class ThemeBackdropKind {
    SOLID,
    APP_THEME,
    BLEND_MESH,
    AURORA,
    LEGACY_MESH,
    BLUR,
}

/**
 * Single source of truth mapping [PlayerTheme] to its concrete backdrop renderer across all
 * player views:
 * - [PlayerTheme.SOLID] -> skin's own solid studio backdrop
 * - [PlayerTheme.APP_THEME] -> app's harmonized surface with subtle active accent glow
 * - [PlayerTheme.DEFAULT] ("Blend") -> vivid cover-color artwork mesh
 * - [PlayerTheme.LEGACY] ("Aura") -> orbiting aurora blobs when enabled & animated, else mesh gradient
 * - [PlayerTheme.SIMPLE] ("Blur") -> full blurred album cover
 */
internal fun resolveThemeBackdropKind(
    theme: PlayerTheme,
    auroraEnabled: Boolean,
    reduceAnimation: Boolean,
): ThemeBackdropKind = when (theme) {
    PlayerTheme.SOLID -> ThemeBackdropKind.SOLID
    PlayerTheme.APP_THEME -> ThemeBackdropKind.APP_THEME
    PlayerTheme.DEFAULT -> ThemeBackdropKind.BLEND_MESH
    PlayerTheme.LEGACY -> if (auroraEnabled && !reduceAnimation) {
        ThemeBackdropKind.AURORA
    } else {
        ThemeBackdropKind.LEGACY_MESH
    }
    PlayerTheme.SIMPLE -> ThemeBackdropKind.BLUR
}

/**
 * Uniform app-theme player backdrop. Uses dark harmonized surfaces (or pure black on AMOLED)
 * paired with a subtle [LocalReChordAccent] wash so white Now Playing controls and lyrics stay
 * crisp even while the app chrome uses Light mode.
 */
@Composable
internal fun AppThemePlayerBackdrop(modifier: Modifier = Modifier) {
    val isAmoled = MaterialTheme.colorScheme.isAmoledScheme()
    val accent = LocalReChordAccent.current
    val surfaces = remember(accent) {
        computeHarmonizedSurfacePalette(accent.toArgb(), darkTheme = true)
    }
    val bgColor = if (isAmoled) Color.Black else Color(surfaces.background)
    val surfaceColor = if (isAmoled) Color.Black else Color(surfaces.surface)
    val glowAlpha = if (isAmoled) 0.08f else 0.14f
    Box(
        modifier = modifier
            .background(
                Brush.verticalGradient(
                    0f to surfaceColor,
                    0.55f to bgColor,
                    1f to bgColor,
                ),
            )
            .drawBehind {
                val radius = size.maxDimension.coerceAtLeast(1f) * 1.1f
                drawRect(
                    Brush.radialGradient(
                        0f to accent.copy(alpha = glowAlpha),
                        0.72f to Color.Transparent,
                        center = Offset.Zero,
                        radius = radius,
                    ),
                )
            },
    )
}

/**
 * The chosen theme, over the layout's own backdrop. The Solid theme is that backdrop itself, with only what the
 * layout adds to it ([solid]).
 */
@Composable
internal fun LayoutThemeBackdrop(
    args: LayoutPlayerArgs,
    swipe: LayoutTrackSwipe,
    covers: NeighborCovers,
    /** Whether a neighbour's colours are in view, for a layout whose background follows a swipe. */
    showsNeighbors: Boolean,
    solid: @Composable () -> Unit = {},
) {
    when (resolveThemeBackdropKind(args.theme, LocalGraphicsEffects.current.auroraBackdrop, args.reduceAnimation)) {
        ThemeBackdropKind.SOLID -> solid()
        ThemeBackdropKind.APP_THEME -> AppThemePlayerBackdrop(Modifier.fillMaxSize())
        ThemeBackdropKind.BLEND_MESH -> LayoutCoverColors(args, swipe, covers, showsNeighbors)
        ThemeBackdropKind.AURORA -> {
            val prevPalette = if (showsNeighbors && covers.previousUrl != null) {
                rememberArtworkColors(covers.previousUrl)
            } else {
                null
            }
            val nextPalette = if (showsNeighbors && covers.nextUrl != null) {
                rememberArtworkColors(covers.nextUrl)
            } else {
                null
            }
            AuroraMeshBackdrop(
                palette = rememberArtworkColors(args.artworkUrl),
                isPlaying = args.isPlaying,
                paused = args.preview,
                reduceAnimation = args.reduceAnimation,
                snapColors = swipe.isSwipeCommittedPending(args.song.swipeIdentity),
                previousPalette = prevPalette,
                nextPalette = nextPalette,
                swipeOffset = if (showsNeighbors) ({ swipe.artworkOffset(args.song) }) else ({ 0f }),
                modifier = Modifier.fillMaxSize(),
            )
        }
        ThemeBackdropKind.LEGACY_MESH -> MeshGradientBackground(
            palette = rememberArtworkColors(args.artworkUrl),
            modifier = Modifier.fillMaxSize(),
            trackKey = args.song.swipeIdentity,
            animated = !args.reduceAnimation && !args.preview,
            colorFadeMillis = 420,
        )
        ThemeBackdropKind.BLUR -> {
            val blurred = rememberFullArtworkBlurImage(args.artworkUrl, artPx = args.artPx, prepare = true)
            var hadBlur by remember { mutableStateOf(false) }
            if (blurred != null) hadBlur = true
            if (hadBlur) FullArtworkBlurBackdrop(image = blurred, modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * The covers' own colours, blurred, at [opacity]. A swipe brings the neighbour's in over the current song's, which
 * stay as they are so the backdrop never shows through between them, unless [fadesOut].
 */
@Composable
internal fun LayoutCoverColors(
    args: LayoutPlayerArgs,
    swipe: LayoutTrackSwipe,
    covers: NeighborCovers,
    showsNeighbors: Boolean,
    opacity: Float = 1f,
    fadesOut: Boolean = false,
) {
    val song = args.song
    val binding = if (args.preview) null else LocalAutoMixSkinBinding.current
    val snapKey = binding?.ambientSnapKey
    val mix = binding?.ambientMix
    // Always composed, and keyed only by a mix's own jumps, so one song's colours fade straight into the next one's.
    val current = key(snapKey) { rememberArtworkMesh(args.artworkUrl, null, args.artPx, binding?.ambientSeed) }
    var hadMesh by remember { mutableStateOf(false) }
    if (current != null) hadMesh = true
    key(snapKey) {
        ArtworkMeshBackdrop(
            mesh = current,
            modifier = Modifier.graphicsLayer {
                alpha = when {
                    !hadMesh && mix == null -> 0f
                    fadesOut -> opacity * (1f - abs(swipe.artworkOffset(song))).coerceIn(0f, 1f)
                    else -> opacity
                }
            },
            seam = { 0.dp },
            fallback = Color.Transparent,
            mix = mix,
            currentIsOutgoing = binding?.coverEntry != null && binding.coverEntry == mix?.outgoing,
            hasArtwork = isArtworkMeshLoading(args.artworkUrl),
            snapImmediate = swipe.isSwipeCommittedPending(song.swipeIdentity),
        )
    }
    if (!showsNeighbors) return
    for ((slot, track) in args.tracks()) {
        if (slot == 0) continue
        key(track.swipeIdentity) {
            val mesh = rememberArtworkMesh(if (slot < 0) covers.previousUrl else covers.nextUrl, artPx = args.artPx)
            if (mesh != null) {
                ArtworkMeshBackdrop(
                    mesh,
                    Modifier.graphicsLayer {
                        alpha = opacity * (1f - abs(slot + swipe.artworkOffset(song))).coerceIn(0f, 1f)
                    },
                )
            }
        }
    }
}
