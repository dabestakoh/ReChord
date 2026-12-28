package com.music.bitchord.playback.diagnostics

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.analytics.AnalyticsListener
import java.io.IOException
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTimelineTest {
    private val lines = mutableListOf<String>()
    private val urgent = mutableListOf<String>()
    private val timers = mutableListOf<Pair<Long, () -> Unit>>()
    private var now = 0L
    private var state = Player.STATE_READY
    private var wanted = true
    private var position = 0L
    private var deck: Player? = null
    private val event = AnalyticsListener.EventTime(0, Timeline.EMPTY, 0, null, 0, Timeline.EMPTY, 0, null, 0, 0)
    private val listeners = mutableListOf<Player.Listener>()

    private val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, args ->
        when (method.name) {
            "addListener" -> { listeners += args[0] as Player.Listener; null }
            "removeListener" -> { listeners -= args[0] as Player.Listener; null }
            "getPlaybackState" -> state
            "getPlayWhenReady" -> wanted
            "isPlaying" -> wanted && state == Player.STATE_READY
            "getCurrentPosition" -> position
            "getTotalBufferedDuration" -> 30_000L
            else -> null
        }
    } as Player

    private var notRun = 0

    private val timeline = PlaybackTimeline(
        onNotRun = { notRun++ },
        log = { line, now -> lines += line; if (now) urgent += line },
        clock = { now },
        later = { delayMs, task ->
            val timer = delayMs to task
            timers += timer
            val cancel: () -> Unit = { timers -= timer }
            cancel
        },
        surroundings = { "output USB" },
        origin = { _, _ -> "local file" },
        deckOf = { deck },
    ).apply { attach(player) }

    private fun item(id: String) = MediaItem.Builder().setMediaId(id)
        .setMediaMetadata(MediaMetadata.Builder().setTitle("Secret song").build()).build()

    private fun at(item: MediaItem, positionMs: Long) =
        Player.PositionInfo(null, 0, item, null, 0, positionMs, positionMs, -1, -1)

    @Test
    fun aPauseSaysWhyAndIsSavedAtOnce() {
        position = 65_000
        timeline.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
        timeline.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
        assertEquals(
            listOf("pause at 1:05: the output was unplugged", "pause at 1:05: another app took the audio"),
            urgent,
        )
    }

    @Test
    fun aWaitForAudioIsMeasuredAndAShortOneLeftOut() {
        lines.clear()
        fun waitFor(ms: Long) {
            state = Player.STATE_BUFFERING
            timeline.onPlaybackStateChanged(state)
            now += ms
            state = Player.STATE_READY
            timeline.onPlaybackStateChanged(state)
        }
        waitFor(PlaybackTimeline.SHORT_WAIT_MS - 1)
        assertEquals(emptyList<String>(), lines)
        waitFor(1_200)
        assertEquals(listOf("waited 1200 ms for audio at 0:00"), lines)
        assertTrue(timers.isEmpty())
    }

    @Test
    fun aWaitThatNeverEndsIsLoggedByItself() {
        state = Player.STATE_BUFFERING
        timeline.onPlaybackStateChanged(state)
        assertEquals(PlaybackTimeline.LONG_WAIT_MS, timers.single().first)
        timers.single().second()
        assertTrue(urgent.last().startsWith("still waiting for audio"))
    }

    @Test
    fun aPausedPlayerThatLoadsIsNotWaiting() {
        wanted = false
        state = Player.STATE_BUFFERING
        timeline.onPlaybackStateChanged(state)
        assertTrue(timers.isEmpty())
    }

    @Test
    fun tracksAreNumberedAndNeverNamed() {
        lines.clear()
        val first = item("file:///music/Secret song.flac")
        timeline.onMediaItemTransition(first, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
        timeline.onMediaItemTransition(item("abc"), Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        timeline.onMediaItemTransition(first, Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
        timeline.onPlayerError(
            PlaybackException("https://host/secret?token=1", IOException("/music/secret"), PlaybackException.ERROR_CODE_IO_UNSPECIFIED),
        )
        assertEquals(
            listOf(
                "track #1 (skipped to), local file",
                "track #2 (after the one before), local file",
                "track #1 (repeated), local file",
                "playback error 2000 IOException at 0:00",
            ),
            lines,
        )
        assertFalse(lines.any { "ecret" in it })
    }

    @Test
    fun aSeekAndAnUnexplainedJumpAreToldApart() {
        lines.clear()
        val song = item("a")
        fun move(from: Long, to: Long, reason: Int) =
            timeline.listenTo(player).onPositionDiscontinuity(event, at(song, from), at(song, to), reason)
        // Another deck being put in place for the same song.
        move(0, 30_000, Player.DISCONTINUITY_REASON_SEEK)
        deck = player
        move(10_000, 70_000, Player.DISCONTINUITY_REASON_SEEK)
        move(10_000, 11_000, Player.DISCONTINUITY_REASON_INTERNAL)
        move(10_000, 15_000, Player.DISCONTINUITY_REASON_INTERNAL)
        // Repeat one.
        move(200_000, 0, Player.DISCONTINUITY_REASON_AUTO_TRANSITION)
        assertEquals(listOf("seek 0:10 -> 1:10", "position jumped 0:10 -> 0:15"), lines)
    }

    @Test
    fun aHealthyLineComesEveryFiveMinutesOnlyWhilePlaying() {
        timeline.onIsPlayingChanged(true)
        val beat = timers.single { it.first == PlaybackTimeline.HEARTBEAT_MS }
        timers -= beat
        beat.second()
        assertEquals("status: playing no track at 0:00, 30 s ready, output USB", lines.last())
        assertEquals(1, timers.count { it.first == PlaybackTimeline.HEARTBEAT_MS })
        timeline.onIsPlayingChanged(false)
        assertTrue(timers.isEmpty())
    }

    @Test
    fun timeTheAppDidNotRunWhilePlayingIsLogged() {
        fun check(afterMs: Long) {
            now += afterMs
            val timer = timers.single { it.first == PlaybackTimeline.RUN_CHECK_MS }
            timers -= timer
            timer.second()
        }
        urgent.clear()
        timeline.onIsPlayingChanged(true)
        check(PlaybackTimeline.RUN_CHECK_MS)
        check(PlaybackTimeline.NOT_RUN_MS - 1)
        assertEquals(emptyList<String>(), urgent)
        assertEquals(0, notRun)
        check(42_000)
        assertEquals(1, notRun)
        assertEquals(listOf("the app did not run for about 42 s while playing; output USB"), urgent)
        // Stopped by whatever happens first once it runs again.
        now += 20_000
        timeline.onIsPlayingChanged(false)
        assertEquals(2, urgent.size)
        assertTrue(timers.isEmpty())
        now += 60_000
        timeline.onIsPlayingChanged(true)
        assertEquals(2, urgent.size)
        assertEquals("a pause is not one", 2, notRun)
    }

    @Test
    fun aNewServiceReplacesTheOldListener() {
        timeline.attach(player)
        assertEquals(1, listeners.size)
        timeline.detach()
        assertTrue(listeners.isEmpty())
        val before = lines.size
        timeline.noteStatus()
        assertEquals(before, lines.size)
    }

    @Test
    fun aSettingIsLoggedOnlyWhenItChanges() = runBlocking {
        val changes = mutableListOf<String>()
        PlaybackSettingsLog.logChanges("usbBuffer", flowOf("BALANCED", "BALANCED", "LOW_CPU")) { changes += it }
        assertEquals(listOf("setting usbBuffer: BALANCED -> LOW_CPU"), changes)
    }
}
