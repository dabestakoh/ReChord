package com.music.bitchord.ui.player.layouts.tapedeck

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
import androidx.compose.ui.layout.LayoutCoordinates
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.ReelCover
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
import com.music.bitchord.ui.player.layouts.common.rememberBackdropTone
import com.music.bitchord.ui.player.layouts.common.rememberLanded
import com.music.bitchord.ui.player.layouts.common.rememberLayoutDockAnchor
import com.music.bitchord.ui.player.layouts.common.rememberLayoutTrackSwipe
import com.music.bitchord.ui.player.layouts.common.rememberLayoutTransport
import com.music.bitchord.ui.player.layouts.common.rememberNeighborCovers
import com.music.bitchord.ui.player.layouts.common.roundDockCover
import com.music.bitchord.ui.player.layouts.common.swipeIdentity
import com.music.bitchord.ui.player.layouts.common.titleOpacity
import com.music.bitchord.ui.player.rememberPlayerOpenSettled

/** How many of its own widths a swipe carries the song; the reels themselves are swapped, not slid. */
internal const val REEL_STRIDE = 1.64f

// Kept while the app runs, so opening the player finds the reels already the right size.
private val floors = StageFloorMemory()

/** The song's cover on a pair of turning reels, sought along the tape. */
@Composable
internal fun TapeDeckLayout(args: LayoutPlayerArgs) {
    val swipe = rememberLayoutTrackSwipe(
        args.song, args.previousSong, args.nextSong,
        // The reels stay in view beside the landscape queue and lyrics, so they reload there too.
        animate = (args.onMainPane || args.landscape) && !args.reduceAnimation,
        lift = true,
    )
    val covers = rememberNeighborCovers(args, rememberPlayerOpenSettled(args.dock))
    val anchor = rememberLayoutDockAnchor(args)
    val deck = rememberReelDeck(args, swipe, covers, anchor)
    val caption = ReelCaption(args)
    val measures = remember { PortraitMeasures() }
    val transport = rememberLayoutTransport(
        args, swipe,
        canAct = { !caption.held },
        likedShown = { rememberTitledLike(args.liked, args.song.swipeIdentity, tapeDeck = !args.preview) },
    )

    LayoutFrame(
        args = args,
        anchor = anchor,
        cover = covers.model(0),
        backdrop = tapeDeckBackdrop(args, swipe, covers),
        dockCover = { ReelDockCover(args, deck) },
    ) {
        if (args.landscape) TapeDeckLandscape(args, deck, caption, transport)
        else TapeDeckPortrait(args, deck, caption, transport, floors, measures)
    }
}

/**
 * The title that goes with the reels on the deck. When the song changes it stays the old song's until the old
 * reels have left, and Like and More wait with it.
 */
internal class ReelCaption(private val args: LayoutPlayerArgs) {
    private val live = !args.preview
    private val key = args.song.swipeIdentity

    val song: Song get() = TapeDeckReloadBackdrop.captionSong(args.song, live)
    val held: Boolean get() = TapeDeckReloadBackdrop.captionHeld(key, live)

    fun titleOpacity(): Float = TapeDeckReloadBackdrop.captionAlpha(key, live)

    /** For the lyrics line, which is always the new song's, so it hides while the old title is held. */
    fun lineOpacity(): Float = titleOpacity() * TapeDeckReloadBackdrop.lineAlpha(key, live)
}

/** What the reels, the tape's scrubber and the flying cover need to know about one another. */
@Stable
internal class ReelDeck(
    val swipe: LayoutTrackSwipe,
    val cover: Any?,
    val anchor: LayoutDockAnchor,
    private val tape: TapeState,
    private val reelTurn: MutableState<(() -> Float)?>,
    private val landed: State<Boolean>,
) {
    val songLanded: Boolean get() = landed.value
    var tapeReady by tape::ready
    var seeking by tape::seeking

    /** Whether the cover fills a reel, rather than just the middle of one. */
    val coverFillsReel: Boolean get() = PlayerSettings.tapeDeckAppearance.value.cover != ReelCover.CENTER

    /** How far round the cover's reel is, in degrees. */
    fun reelAngle(): Float = reelTurn.value?.invoke() ?: 0f

    fun reportReel(coordinates: LayoutCoordinates, angle: () -> Float) {
        reelTurn.value = angle
        anchor.reportArtwork(coordinates)
    }

    /** Opacity of the cover on its reel. One that fills the reel hands over to the flying one all at once. */
    fun coverAlpha(): Float {
        val dock = anchor.dock
        if (dock == null || !anchor.canFly || !coverFillsReel) return anchor.coverAlpha()
        return if (dock.openFraction() > REEL_COVER_LANDS) 1f else 0f
    }
}

@Stable
internal class TapeState {
    /** The tape is threaded, so the reels may turn. */
    var ready by mutableStateOf(true)
    var seeking by mutableStateOf(false)
}

@Composable
private fun rememberReelDeck(
    args: LayoutPlayerArgs,
    swipe: LayoutTrackSwipe,
    covers: NeighborCovers,
    anchor: LayoutDockAnchor,
): ReelDeck = ReelDeck(
    swipe = swipe,
    cover = covers.model(0),
    anchor = anchor,
    tape = remember { TapeState() },
    reelTurn = remember(args.pane) { mutableStateOf(null) },
    landed = swipe.rememberLanded(args.song, args.reduceAnimation),
)

/** The cover's colour, darkening downward; the reels' reload decides when the new song's comes in. */
@Composable
private fun tapeDeckBackdrop(args: LayoutPlayerArgs, swipe: LayoutTrackSwipe, covers: NeighborCovers): Modifier {
    val tone = rememberBackdropTone(covers.tone, args, swipe)
    val songId = args.song.swipeIdentity
    return Modifier.drawWithCache {
        fun shade(color: Color) =
            Brush.verticalGradient(listOf(lerp(BACKDROP_BASE, backdropTint(color), 0.30f), BACKDROP_BASE))
        val shown = if (swipe.isSwipeCommittedPending(songId)) covers.tone else tone.value
        val current = shade(shown)
        onDrawBehind {
            if (args.preview) drawRect(current)
            else with(TapeDeckReloadBackdrop) { draw(shown, songId, current) { shade(it) } }
        }
    }
}

/** The cover flying between the mini player and its reel, turning with it. */
@Composable
private fun ReelDockCover(args: LayoutPlayerArgs, deck: ReelDeck) {
    val roll = remember(args.pane) { DockCoverRotation() }
    val toReel = args.onMainPane
    LayoutDockCover(
        deck.anchor, deck.cover, args.song.videoId,
        landsAt = { if (toReel && deck.coverFillsReel) REEL_COVER_LANDS else 1f },
    ) { dock ->
        val open = dock.openFraction()
        when {
            toReel && deck.coverFillsReel -> {
                val landed = (open / REEL_COVER_LANDS).coerceAtMost(1f)
                rotationZ = roll.angle(deck.reelAngle(), landed)
                shape = flyingReelCover(landed, dock.miniArtCorner())
                clip = true
                alpha = flyingReelCoverAlpha(open)
            }
            toReel -> {
                rotationZ = roll.angle(deck.reelAngle(), open)
                roundDockCover(dock, corner = size.minDimension.toDp() / 2, opacity = 1f - deck.anchor.coverAlpha())
            }
            else -> roundDockCover(dock, corner = PANE_COVER_CORNER, opacity = 1f - deck.anchor.coverAlpha())
        }
    }
}

/** Tape only moves while it is heard, so the reels stop for buffering and once the last song has ended. */
internal fun reelsTurn(args: LayoutPlayerArgs): Boolean = args.isPlaying

/** The reels, and the tape between them that seeks. */
@Composable
internal fun ReelStage(
    args: LayoutPlayerArgs,
    deck: ReelDeck,
    /** The reels are the main thing on screen, so one is where the cover flies to and the tape can be sought. */
    front: Boolean,
    turning: Boolean,
    topInset: Int,
    reelFloor: Float?,
) {
    val song = args.song
    key(song.swipeIdentity) {
        TapeDeck(
            song = song,
            artwork = deck.cover,
            trackKey = song.swipeIdentity,
            palette = args.coverPalette,
            spin = turning && reelsTurn(args) && deck.tapeReady && deck.songLanded && !args.reduceAnimation,
            shown = args.shown,
            seeking = { deck.seeking },
            modifier = Modifier.fillMaxSize(),
            labelPlacement = if (front) deck::reportReel else null,
            coastOnPause = turning && !args.reduceAnimation,
            coverAlpha = { if (front) deck.coverAlpha() else 1f },
            mountTopInset = topInset,
            maxDiscBottom = reelFloor,
            landscape = args.landscape,
            dropElevation = { deck.swipe.currentDropElevation(song) },
            current = !args.preview,
        )
    }
    TapeDeckScrubber(
        shown = args.shown,
        onScrub = args.scrubWhen(front),
        onFinish = args.onScrubFinished,
        onCancel = args.onScrubCanceled,
        onSeeking = { deck.seeking = it },
        reduced = args.reduceAnimation,
        modifier = Modifier.fillMaxSize(),
        durationMs = args.durationMs,
        mountTopInset = topInset,
        maxDiscBottom = reelFloor,
        landscape = args.landscape,
        recordLanded = deck.songLanded,
        onNeedleSeated = { deck.tapeReady = it },
    )
}
