package com.music.bitchord.wear.preview

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.TimeText
import com.music.bitchord.wear.data.NowPlaying
import com.music.bitchord.wear.data.PhoneOutput
import com.music.bitchord.wear.data.Queue
import com.music.bitchord.wear.data.QueueRow
import com.music.bitchord.wear.data.Volume
import com.music.bitchord.wear.ui.Ambient
import com.music.bitchord.wear.ui.AmbientPlayer
import com.music.bitchord.wear.ui.BitChordWearTheme
import com.music.bitchord.wear.ui.LocalInk
import com.music.bitchord.wear.ui.MoreScreen
import com.music.bitchord.wear.ui.NoPhone
import com.music.bitchord.wear.ui.NothingPlaying
import com.music.bitchord.wear.ui.NowPlayingScreen
import com.music.bitchord.wear.ui.OutputScreen
import com.music.bitchord.wear.ui.PlayerActions
import com.music.bitchord.wear.ui.QueueScreen

/**
 * Every screen of the watch app on made-up data, so its look can be checked on
 * a watch with no phone in reach. Debug builds only:
 *
 *     adb shell am start -n com.rechord.preview/com.music.bitchord.wear.preview.DesignPreviewActivity \
 *         --es screen player --es cover bright
 *
 * screen: player, queue, more, output, empty, nophone, ambient.
 * cover: teal, bright, dark, grey, none.
 */
class DesignPreviewActivity : ComponentActivity() {

    private var screen by mutableStateOf("player")
    private var sample by mutableStateOf(Sample.of(null))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        read(intent)
        setContent { BitChordWearTheme { Gallery(screen, sample) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(intent)
    }

    private fun read(intent: Intent) {
        screen = intent.getStringExtra("screen") ?: "player"
        sample = Sample.of(intent.getStringExtra("cover"))
    }
}

/** A made-up cover: what the phone would have sent for it. */
private class Sample(
    val title: String,
    val artist: String,
    val accent: Color?,
    val colors: List<Color>,
) {
    val art: ImageBitmap? = if (colors.isEmpty()) null else cover(colors)

    companion object {
        fun of(name: String?): Sample = when (name) {
            "bright" -> Sample(
                "A Very Long Song Title That Has To Scroll (Remastered)", "An Artist With A Long Name & Friends",
                Color(0xFFFFD54F), listOf(Color(0xFFFFF8E1), Color(0xFFFFD54F), Color(0xFFFFFFFF), Color(0xFFFFAB91)),
            )
            "dark" -> Sample(
                "휘파람 (Whistle)", "블랙핑크",
                Color(0xFFB8A9F5), listOf(Color(0xFF0B0B14), Color(0xFF1B1538), Color(0xFF2A2050), Color(0xFF101020)),
            )
            "grey" -> Sample(
                "तुम ही हो", "अरिजीत सिंह",
                Color(0xFFC6C6C6), listOf(Color(0xFF303030), Color(0xFF6A6A6A), Color(0xFF909090), Color(0xFF1C1C1C)),
            )
            "none" -> Sample("Voice memo 14", "Unknown artist", null, emptyList())
            else -> Sample(
                "Psycho", "Red Velvet",
                Color(0xFF62E0BC), listOf(Color(0xFF14664F), Color(0xFF2E8B6F), Color(0xFFB03A48), Color(0xFF2B5876)),
            )
        }

        private fun cover(colors: List<Color>): ImageBitmap {
            val bitmap = ImageBitmap(240, 240)
            val canvas = Canvas(bitmap)
            colors.forEachIndexed { i, c ->
                val x = (i % 2) * 120f
                val y = (i / 2) * 120f
                canvas.drawRect(Rect(x, y, x + 120f, y + 120f), Paint().apply { color = c })
            }
            canvas.drawCircle(Offset(120f, 120f), 54f, Paint().apply { color = colors[1] })
            return bitmap
        }
    }
}

@Composable
private fun Gallery(screen: String, sample: Sample) {
    var np by remember(sample) { mutableStateOf(sample.nowPlaying()) }
    var volume by remember { mutableStateOf(Volume(9, 15)) }
    var onWatch by remember { mutableStateOf(false) }
    val actions = remember(sample) {
        PlayerActions(
            togglePlay = { np = np.copy(playing = !np.playing, advancing = !np.playing) },
            next = {},
            previous = {},
            toggleLike = { np = np.copy(liked = !np.liked) },
            volume = { volume = volume.copy(level = (volume.level + it).coerceIn(0, volume.max)) },
            seekTo = { np = np.copy(positionMs = it, positionAt = System.currentTimeMillis()) },
            openQueue = {},
            openMore = {},
        )
    }
    CompositionLocalProvider(LocalInk provides (sample.accent ?: Color.White)) {
        AppScaffold(timeText = { TimeText(backgroundColor = Color.Transparent) }) {
            when (screen) {
                "queue" -> QueueScreen(sample.queue(), np.mediaId, np.colors, onRequest = {}, onPlay = {})
                "more" -> MoreScreen(
                    np = np,
                    onWatch = onWatch,
                    onOpenOutput = {},
                    onShuffle = { np = np.copy(shuffle = !np.shuffle) },
                    onRepeat = { np = np.copy(repeatMode = (np.repeatMode + 1) % 3) },
                    onLike = { np = np.copy(liked = !np.liked) },
                )
                "output" -> OutputScreen(
                    outputs = OUTPUTS.map { it.copy(active = it.active && !onWatch) },
                    onWatch = onWatch,
                    colors = np.colors,
                    onRequest = {},
                    onPlayOnWatch = { onWatch = true },
                    onPlayOnPhone = { onWatch = false },
                )
                "empty" -> ScreenScaffold { NothingPlaying(onResume = {}) }
                "nophone" -> ScreenScaffold { NoPhone(onRetry = {}) }
                "ambient" -> AmbientPlayer(np, Ambient(active = true))
                else -> ScreenScaffold { NowPlayingScreen(np, sample.art, volume, actions) }
            }
        }
    }
}

private fun Sample.nowPlaying() = NowPlaying(
    mediaId = "2",
    title = title,
    artist = artist,
    album = "",
    playing = true,
    advancing = true,
    positionMs = 84_000L,
    positionAt = System.currentTimeMillis(),
    durationMs = 210_000L,
    speed = 1f,
    hasPrevious = true,
    hasNext = true,
    liked = true,
    canLike = true,
    shuffle = true,
    repeatMode = 0,
    colors = colors,
    accent = accent,
    artId = null,
)

private fun Sample.queue() = Queue(
    rows = listOf(
        QueueRow(0, "Smart", "LE SSERAFIM", art),
        QueueRow(1, title, artist, art),
        QueueRow(2, "INVU", "TAEYEON", art),
        QueueRow(3, "A Very Long Song Title That Is Cut Short", "An Artist With A Long Name", art),
        QueueRow(4, "Supernatural", "NewJeans", null),
        QueueRow(5, "Motto", "ITZY", art),
    ),
    currentIndex = 1,
    mediaId = "2",
)

private val OUTPUTS = listOf(
    PhoneOutput(1, "", "PHONE", active = true),
    PhoneOutput(2, "Living Room Headphones Pro", "BLUETOOTH", active = false),
    PhoneOutput(3, "", "USB", active = false),
)
