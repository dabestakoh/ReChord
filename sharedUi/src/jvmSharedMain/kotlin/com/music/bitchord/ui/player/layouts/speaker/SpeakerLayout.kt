package com.music.bitchord.ui.player.layouts.speaker

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.key
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.ui.player.PlayerSettings
import com.music.bitchord.ui.player.layouts.common.BACKDROP_BASE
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
import com.music.bitchord.ui.player.layouts.common.rememberBackdropTone
import com.music.bitchord.ui.player.layouts.common.rememberLanded
import com.music.bitchord.ui.player.layouts.common.rememberLayoutDockAnchor
import com.music.bitchord.ui.player.layouts.common.rememberLayoutTrackSwipe
import com.music.bitchord.ui.player.layouts.common.rememberLayoutTransport
import com.music.bitchord.ui.player.layouts.common.rememberNeighborCovers
import com.music.bitchord.ui.player.layouts.common.roundDockCover
import com.music.bitchord.ui.player.layouts.common.swipeIdentity
import com.music.bitchord.ui.player.rememberPlayerOpenSettled

/** How many of its own widths a swipe carries the song; the speaker itself stays where it is. */
internal const val SPEAKER_STRIDE = 1.64f

// Kept while the app runs, so opening the player finds the speaker already the right size.
private val floors = StageFloorMemory()

/** The song's cover on the screen in the middle of a loudspeaker, sought round its rim. */
@Composable
internal fun SpeakerLayout(args: LayoutPlayerArgs) {
    val swipe = rememberLayoutTrackSwipe(
        args.song, args.previousSong, args.nextSong,
        animate = args.onMainPane && !args.reduceAnimation,
        lift = true,
    )
    val covers = rememberNeighborCovers(args, rememberPlayerOpenSettled(args.dock))
    val anchor = rememberLayoutDockAnchor(args)
    val speaker = rememberSpeakerState(args, swipe, covers, anchor)
    val measures = remember { PortraitMeasures() }
    val transport = rememberLayoutTransport(args, swipe)

    LayoutFrame(
        args = args,
        anchor = anchor,
        cover = covers.model(0),
        backdrop = Modifier.drawWithCache {
            val shade = Brush.verticalGradient(
                listOf(lerp(BACKDROP_BASE, backdropTint(speaker.tone.value), 0.30f), BACKDROP_BASE),
            )
            // Nothing slides here: the new colour comes in with the speaker's own song change.
            onDrawBehind { drawRect(shade) }
        },
        dockCover = { SpeakerDockCover(args, speaker) },
    ) {
        if (args.landscape) SpeakerLandscape(args, speaker, transport)
        else SpeakerPortrait(args, speaker, transport, floors, measures)
    }
}

/** What the speaker, its seek arc and the background need to know about one another. */
@Stable
internal class SpeakerState(
    val swipe: LayoutTrackSwipe,
    val cover: Any?,
    val anchor: LayoutDockAnchor,
    /** The background's colour on screen now. */
    val tone: State<Color>,
    /** Show the whole speaker in landscape, rather than most of it. */
    val wholeInLandscape: Boolean,
    ready: MutableState<Boolean>,
    private val landed: State<Boolean>,
) {
    val songLanded: Boolean get() = landed.value

    /** The seek arc is at rest, so the cone may move. */
    var arcReady by ready
}

@Composable
private fun rememberSpeakerState(
    args: LayoutPlayerArgs,
    swipe: LayoutTrackSwipe,
    covers: NeighborCovers,
    anchor: LayoutDockAnchor,
): SpeakerState {
    val target = if (args.preview) covers.tone else speakerColorHold.tone(covers.tone, args.song.swipeIdentity)
    // The setting is shared with the other layout that crops its artwork this way.
    val whole by PlayerSettings.vinylLandscapeFullDisc.collectAsStateWithLifecycle()
    return SpeakerState(
        swipe = swipe,
        cover = covers.model(0),
        anchor = anchor,
        tone = rememberBackdropTone(target, args, swipe, changeMs = if (args.preview) 260 else SpeakerSwap.COLOR_MS),
        wholeInLandscape = whole,
        ready = remember { mutableStateOf(true) },
        landed = swipe.rememberLanded(args.song, args.reduceAnimation),
    )
}

/** The cover flying between the mini player and the speaker's round screen. */
@Composable
private fun SpeakerDockCover(args: LayoutPlayerArgs, speaker: SpeakerState) {
    val toScreen = args.onMainPane
    LayoutDockCover(speaker.anchor, speaker.cover, args.song.videoId) { dock ->
        roundDockCover(
            dock,
            corner = if (toScreen) size.minDimension.toDp() / 2 else PANE_COVER_CORNER,
            opacity = 1f - speaker.anchor.coverAlpha(),
        )
    }
}

/** The cone is ready to move for as long as play is pressed. */
internal fun speakerMoves(args: LayoutPlayerArgs): Boolean = args.playRequested

/** The speaker and its seek arc. */
@Composable
internal fun SpeakerStage(
    args: LayoutPlayerArgs,
    speaker: SpeakerState,
    /** The speaker is the main thing on screen, so its screen is where the cover flies to and it can be sought. */
    front: Boolean,
    moving: Boolean,
    topInset: Int,
    speakerFloor: Float?,
) {
    val swipe = speaker.swipe
    val song = args.song
    val whole = args.landscape && speaker.wholeInLandscape
    key(song.swipeIdentity) {
        SpeakerDriver(
            artwork = speaker.cover,
            trackKey = song.swipeIdentity,
            palette = args.coverPalette,
            spin = moving && speakerMoves(args) && speaker.arcReady && speaker.songLanded && !args.reduceAnimation,
            modifier = Modifier.fillMaxSize(),
            labelPlacement = if (front) ({ coordinates, _ -> speaker.anchor.reportArtwork(coordinates) }) else null,
            coverAlpha = { if (front) speaker.anchor.coverAlpha() else 1f },
            mountTopInset = topInset,
            maxDiscBottom = speakerFloor,
            landscape = args.landscape,
            dropElevation = { swipe.currentDropElevation(song) },
            whole = whole,
            current = !args.preview,
            tone = if (args.preview) null else ({ speaker.tone.value }),
        )
    }
    SpeakerScrubber(
        shown = args.shown,
        onScrub = args.scrubWhen(front),
        onFinish = args.onScrubFinished,
        onCancel = args.onScrubCanceled,
        onSeeking = {},
        reduced = args.reduceAnimation,
        modifier = Modifier.fillMaxSize(),
        durationMs = args.durationMs,
        mountTopInset = topInset,
        maxDiscBottom = speakerFloor,
        landscape = args.landscape,
        recordLanded = speaker.songLanded,
        onNeedleSeated = { speaker.arcReady = it },
        whole = whole,
    )
}
