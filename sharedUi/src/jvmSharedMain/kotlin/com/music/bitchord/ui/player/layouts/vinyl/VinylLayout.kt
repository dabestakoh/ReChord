/*
 * Vinyl (black) and Poster skin concepts inspired by Mochy Music by @realidkroo
 * (https://github.com/realidkroo/Mochy-Music, GPL-3.0).
 * Licensed under the GNU General Public License v3.0 (see LICENSE and NOTICE).
 */
package com.music.bitchord.ui.player.layouts.vinyl

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.data.settings.VinylAppearance
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.layouts.common.BACKDROP_BASE
import com.music.bitchord.ui.player.layouts.common.DockCoverRotation
import com.music.bitchord.ui.player.layouts.common.LayoutDockAnchor
import com.music.bitchord.ui.player.layouts.common.LayoutDockCover
import com.music.bitchord.ui.player.layouts.common.LayoutFrame
import com.music.bitchord.ui.player.layouts.common.LayoutPlayerArgs
import com.music.bitchord.ui.player.layouts.common.LayoutTrackSwipe
import com.music.bitchord.ui.player.layouts.common.NeighborCovers
import com.music.bitchord.ui.player.layouts.common.PANE_COVER_CORNER
import com.music.bitchord.ui.player.layouts.common.PortraitMeasures
import com.music.bitchord.ui.player.layouts.common.StageFloorMemory
import com.music.bitchord.ui.player.layouts.common.backdropTint
import com.music.bitchord.ui.player.layouts.common.drawSlidingBackdrop
import com.music.bitchord.ui.player.layouts.common.rememberBackdropTone
import com.music.bitchord.ui.player.layouts.common.rememberLanded
import com.music.bitchord.ui.player.layouts.common.rememberLayoutDockAnchor
import com.music.bitchord.ui.player.layouts.common.rememberLayoutTrackSwipe
import com.music.bitchord.ui.player.layouts.common.rememberLayoutTransport
import com.music.bitchord.ui.player.layouts.common.rememberNeighborCovers
import com.music.bitchord.ui.player.layouts.common.rememberSliding
import com.music.bitchord.ui.player.layouts.common.roundDockCover
import com.music.bitchord.ui.player.layouts.common.swipeIdentity
import com.music.bitchord.ui.player.rememberPlayerOpenSettled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** How many of its own widths a record travels when the song changes. */
internal const val RECORD_STRIDE = 1.64f

// Kept while the app runs, so opening the player finds the record already the right size.
private val floors = StageFloorMemory()

/** The song's cover as the label of a turning record, sought with the tonearm. */
@Composable
internal fun VinylLayout(args: LayoutPlayerArgs) {
    val swipe = rememberLayoutTrackSwipe(
        args.song, args.previousSong, args.nextSong,
        animate = args.onMainPane && !args.reduceAnimation,
        lift = true,
    )
    val openSettled = rememberPlayerOpenSettled(args.dock)
    val covers = rememberNeighborCovers(args, openSettled)
    val anchor = rememberLayoutDockAnchor(args)
    val turntable = rememberTurntable(args, swipe, covers, anchor)
    val measures = remember { PortraitMeasures() }
    val transport = rememberLayoutTransport(args, swipe)
    PrebakeNeighbors(args, covers, turntable.appearance, openSettled)

    LayoutFrame(
        args = args,
        anchor = anchor,
        cover = covers.model(0),
        backdrop = vinylBackdrop(args, swipe, covers),
        dockCover = { VinylDockCover(args, turntable) },
    ) {
        if (args.landscape) VinylLandscape(args, turntable, transport)
        else VinylPortrait(args, turntable, transport, floors, measures)
    }
}

/** What the record, the tonearm and the flying cover need to know about one another. */
@Stable
internal class Turntable(
    val swipe: LayoutTrackSwipe,
    val covers: NeighborCovers,
    val anchor: LayoutDockAnchor,
    val appearance: VinylAppearance,
    /** Show the whole record in landscape, rather than most of it. */
    val wholeRecordInLandscape: Boolean,
    private val arm: ArmState,
    private val labelTurn: MutableState<(() -> Float)?>,
    private val sliding: State<Boolean>,
    private val landed: State<Boolean>,
) {
    /** Whether a neighbouring record is in view. */
    val showsNeighbors: Boolean get() = sliding.value
    val recordLanded: Boolean get() = landed.value
    var armSeated by arm::seated
    var seeking by arm::seeking

    /** How far round the playing record's label is, in degrees. */
    fun labelAngle(): Float = labelTurn.value?.invoke() ?: 0f

    fun reportLabel(coordinates: LayoutCoordinates, angle: () -> Float) {
        labelTurn.value = angle
        anchor.reportArtwork(coordinates)
    }
}

@Stable
internal class ArmState {
    /** The needle is in the groove, so the record may turn. */
    var seated by mutableStateOf(true)
    var seeking by mutableStateOf(false)
}

@Composable
private fun rememberTurntable(
    args: LayoutPlayerArgs,
    swipe: LayoutTrackSwipe,
    covers: NeighborCovers,
    anchor: LayoutDockAnchor,
): Turntable {
    val appearance by PlayerSettings.vinylAppearance.collectAsStateWithLifecycle()
    val wholeRecord by PlayerSettings.vinylLandscapeFullDisc.collectAsStateWithLifecycle()
    return Turntable(
        swipe = swipe,
        covers = covers,
        anchor = anchor,
        appearance = appearance,
        wholeRecordInLandscape = wholeRecord,
        arm = remember { ArmState() },
        labelTurn = remember(args.pane) { mutableStateOf(null) },
        sliding = swipe.rememberSliding(args.song),
        landed = swipe.rememberLanded(args.song, args.reduceAnimation),
    )
}

/** Paints the neighbouring songs' records ahead of time, so a swipe has them ready. */
@Composable
private fun PrebakeNeighbors(
    args: LayoutPlayerArgs,
    covers: NeighborCovers,
    appearance: VinylAppearance,
    openSettled: Boolean,
) {
    val previous = args.previousSong
    val next = args.nextSong
    LaunchedEffect(
        openSettled, appearance, previous?.swipeIdentity, next?.swipeIdentity,
        covers.previousColor, covers.nextColor, covers.previousUrl, covers.nextUrl,
    ) {
        if (!openSettled) return@LaunchedEffect
        delay(150L)
        withContext(Dispatchers.Default) {
            if (previous != null) {
                prebakeVinylWax(appearance, previous.videoId, covers.previousColor, covers.previousUrl != null)
            }
            if (next != null) prebakeVinylWax(appearance, next.videoId, covers.nextColor, covers.nextUrl != null)
        }
    }
}

/** The cover's colour, darkening downward; a swipe blends in the next record's. */
@Composable
private fun vinylBackdrop(args: LayoutPlayerArgs, swipe: LayoutTrackSwipe, covers: NeighborCovers): Modifier {
    val tone = rememberBackdropTone(covers.tone, args, swipe)
    return Modifier.drawWithCache {
        fun shade(color: Color) =
            Brush.verticalGradient(listOf(lerp(BACKDROP_BASE, backdropTint(color), 0.30f), BACKDROP_BASE))
        val shown = if (swipe.isSwipeCommittedPending(args.song.swipeIdentity)) covers.tone else tone.value
        val current = shade(shown)
        val previous = shade(covers.previousTone(shown))
        val next = shade(covers.nextTone(shown))
        onDrawBehind { drawSlidingBackdrop(current, previous, next, swipe.artworkOffset(args.song)) }
    }
}

/** The cover flying between the mini player and the record's label, turning with it. */
@Composable
private fun VinylDockCover(args: LayoutPlayerArgs, turntable: Turntable) {
    val roll = remember(args.pane) { DockCoverRotation() }
    val toLabel = args.onMainPane
    LayoutDockCover(turntable.anchor, turntable.covers.model(0), args.song.videoId) { dock ->
        if (toLabel) rotationZ = roll.angle(turntable.labelAngle(), dock.openFraction())
        roundDockCover(
            dock,
            corner = if (toLabel) size.minDimension.toDp() / 2 else PANE_COVER_CORNER,
            opacity = 1f - turntable.anchor.coverAlpha(),
        )
    }
}

/** A record keeps going round, under a lifted arm if need be, for as long as play is pressed. */
internal fun recordTurns(args: LayoutPlayerArgs): Boolean = args.playRequested

/** The records in view, and the tonearm over them. */
@Composable
internal fun VinylStage(
    args: LayoutPlayerArgs,
    turntable: Turntable,
    /** The record is the main thing on screen, so its label is where the cover flies to and it can be sought. */
    front: Boolean,
    turning: Boolean,
    topInset: Int,
    recordFloor: Float?,
    travel: GraphicsLayerScope.() -> Float,
) {
    val swipe = turntable.swipe
    val song = args.song
    val wholeRecord = args.landscape && turntable.wholeRecordInLandscape
    val lessBlur by PlayerSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val tracks = remember(song, args.previousSong, args.nextSong) { args.tracks() }
    for ((slot, track) in tracks) {
        val current = slot == 0
        if (!current && !turntable.showsNeighbors) continue
        key(track.swipeIdentity) {
            VinylDisc(
                artwork = turntable.covers.model(slot),
                trackKey = track.swipeIdentity,
                style = turntable.appearance,
                palette = turntable.covers.color(slot, args.coverPalette),
                spin = current && turning && recordTurns(args) && turntable.armSeated && turntable.recordLanded &&
                    !args.reduceAnimation,
                shown = if (current) args.shown else ({ 0f }),
                seeking = { current && turntable.seeking },
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    translationX = (slot + swipe.artworkOffset(song)) * travel()
                },
                albumKey = track.videoId,
                labelPlacement = if (front && current) turntable::reportLabel else null,
                coastOnPause = current && turning && !args.reduceAnimation,
                coverAlpha = { if (front && current) turntable.anchor.coverAlpha() else 1f },
                mountTopInset = topInset,
                maxDiscBottom = recordFloor,
                landscape = args.landscape,
                dropElevation = {
                    if (current) swipe.currentDropElevation(song) else swipe.neighborDropElevation(song)
                },
                wholeDisc = wholeRecord,
            )
        }
    }
    VinylTonearm(
        shown = args.shown,
        onScrub = args.scrubWhen(front),
        onFinish = args.onScrubFinished,
        onCancel = args.onScrubCanceled,
        onSeeking = { turntable.seeking = it },
        reduced = args.reduceAnimation,
        blurReduced = lessBlur,
        moving = { swipe.artworkOffset(song) },
        modifier = Modifier.fillMaxSize(),
        durationMs = args.durationMs,
        trackKey = song.swipeIdentity,
        mountTopInset = topInset,
        maxDiscBottom = recordFloor,
        isPlaying = args.isPlaying,
        landscape = args.landscape,
        recordLanded = turntable.recordLanded,
        onNeedleSeated = { turntable.armSeated = it },
        wholeDisc = wholeRecord,
    )
}
