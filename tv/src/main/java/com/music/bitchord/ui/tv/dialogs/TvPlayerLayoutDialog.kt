package com.music.bitchord.ui.tv.dialogs

import android.view.KeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.NowPlayingLayout
import com.music.bitchord.data.settings.TvLyricsMode
import com.music.bitchord.data.settings.TvPlayerStyle
import com.music.bitchord.data.settings.TvSettings
import com.music.bitchord.data.settings.VinylColorMode
import com.music.bitchord.data.settings.VinylFinish
import com.music.bitchord.data.settings.effectiveTvLyricsMode
import com.music.bitchord.data.settings.nextTvLyricsStyle
import com.music.bitchord.data.settings.tvLyricsStyleLabel
import com.music.bitchord.data.settings.vinylFinishLabel
import com.music.bitchord.ui.tv.components.TvDialog
import com.music.bitchord.ui.tv.components.TvDialogButton
import com.music.bitchord.ui.tv.components.TvListRow
import com.music.bitchord.ui.tv.components.tvClick
import com.music.bitchord.ui.tv.components.tvInitialFocus
import com.music.bitchord.ui.tv.components.tvLift
import com.music.bitchord.ui.tv.theme.TvGlass
import com.music.bitchord.ui.tv.theme.TvType

/**
 * Visual D-pad-first layout picker for Android TV Now Playing.
 * Offers Default, Vinyl (Full Disc / Cropped), and Poster skins, plus all-skin Lyrics Style
 * and per-skin customization options.
 */
@Composable
fun TvPlayerLayoutDialog(onDismiss: () -> Unit) {
    val layout by TvSettings.tvPlayerLayout.collectAsState()
    val explicitLyricsMode by TvSettings.tvLyricsMode.collectAsState()
    val lyricsStyle by AppSettings.lyricsStyle.collectAsState()
    val playerStyle by TvSettings.tvPlayerStyle.collectAsState()
    val animatedCanvas by AppSettings.animatedCanvas.collectAsState()
    val lyricsCanvas by TvSettings.tvLyricsCanvasEnabled.collectAsState()
    val vinylFullDisc by TvSettings.tvVinylFullDisc.collectAsState()
    val vinylColorMode by TvSettings.tvVinylColorMode.collectAsState()
    val vinylFinish by TvSettings.tvVinylFinish.collectAsState()
    val posterVisualizer by TvSettings.tvPosterVisualizer.collectAsState()
    val posterAnimatedArtwork by TvSettings.tvPosterAnimatedArtwork.collectAsState()

    val effectiveLyrics = effectiveTvLyricsMode(layout, explicitLyricsMode)
    val toggleLyricsStyle: () -> Unit = {
        TvSettings.setTvLyricsMode(
            if (effectiveLyrics == TvLyricsMode.NORMAL) TvLyricsMode.INTERACTIVE else TvLyricsMode.NORMAL,
        )
    }
    val stepVinylFinish: (Int) -> Unit = { delta ->
        val entries = VinylFinish.entries
        val nextIndex = (vinylFinish.ordinal + delta + entries.size) % entries.size
        TvSettings.setTvVinylFinish(entries[nextIndex])
    }

    TvDialog(
        title = "Player Layout",
        message = "Choose a Now Playing layout and tune its style for this TV.",
        width = 620.dp,
        onDismissRequest = onDismiss,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LayoutPreviewCard(
                option = NowPlayingLayout.DEFAULT,
                label = "Default",
                selected = layout == NowPlayingLayout.DEFAULT,
                vinylFullDisc = vinylFullDisc,
                onClick = { TvSettings.setTvPlayerLayout(NowPlayingLayout.DEFAULT) },
                modifier = Modifier
                    .weight(1f)
                    .then(if (layout == NowPlayingLayout.DEFAULT) Modifier.tvInitialFocus() else Modifier),
            )
            LayoutPreviewCard(
                option = NowPlayingLayout.VINYL,
                label = "Vinyl",
                selected = layout == NowPlayingLayout.VINYL,
                vinylFullDisc = vinylFullDisc,
                onClick = { TvSettings.setTvPlayerLayout(NowPlayingLayout.VINYL) },
                modifier = Modifier
                    .weight(1f)
                    .then(if (layout == NowPlayingLayout.VINYL) Modifier.tvInitialFocus() else Modifier),
            )
            LayoutPreviewCard(
                option = NowPlayingLayout.POSTER,
                label = "Poster",
                selected = layout == NowPlayingLayout.POSTER,
                vinylFullDisc = vinylFullDisc,
                onClick = { TvSettings.setTvPlayerLayout(NowPlayingLayout.POSTER) },
                modifier = Modifier
                    .weight(1f)
                    .then(if (layout == NowPlayingLayout.POSTER) Modifier.tvInitialFocus() else Modifier),
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        val listState = rememberLazyListState()
        val fadeTop by remember { derivedStateOf { listState.canScrollBackward } }
        val fadeBottom by remember { derivedStateOf { listState.canScrollForward } }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .heightIn(max = 260.dp)
                .graphicsLayer {
                    compositingStrategy = if (fadeTop || fadeBottom) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                }
                .drawWithContent {
                    drawContent()
                    if (fadeTop || fadeBottom) {
                        val h = size.height.coerceAtLeast(1f)
                        val topFrac = if (fadeTop) (18.dp.toPx() / h).coerceAtMost(0.20f) else 0f
                        val bottomFrac = if (fadeBottom) (26.dp.toPx() / h).coerceAtMost(0.28f) else 0f
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to if (fadeTop) Color.Transparent else Color.Black,
                                topFrac to Color.Black,
                                (1f - bottomFrac).coerceAtLeast(topFrac) to Color.Black,
                                1f to if (fadeBottom) Color.Transparent else Color.Black,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            item(key = "lyrics_display") {
                TvListRow(
                    title = "Lyrics Display",
                    subtitle = "Normal scrolling or large Interactive lyrics on the right.",
                    value = effectiveLyrics.label,
                    modifier = Modifier.onLeftRightKey { toggleLyricsStyle() },
                    onClick = toggleLyricsStyle,
                )
            }
            if (effectiveLyrics == TvLyricsMode.NORMAL) {
                item(key = "lyrics_style") {
                    TvListRow(
                        title = "Lyrics Style",
                        subtitle = "Press Left or Right to switch Normal lyrics animation effect.",
                        value = tvLyricsStyleLabel(lyricsStyle),
                        modifier = Modifier.onKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                            when (event.nativeKeyEvent.keyCode) {
                                KeyEvent.KEYCODE_DPAD_LEFT -> {
                                    AppSettings.setLyricsStyle(nextTvLyricsStyle(lyricsStyle, -1)); true
                                }
                                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                    AppSettings.setLyricsStyle(nextTvLyricsStyle(lyricsStyle, 1)); true
                                }
                                else -> false
                            }
                        },
                        onClick = { AppSettings.setLyricsStyle(nextTvLyricsStyle(lyricsStyle, 1)) },
                    )
                }
            }

            when (layout) {
                NowPlayingLayout.DEFAULT -> {
                    item(key = "default_bg") {
                        TvListRow(
                            title = "Player Background",
                            value = playerStyle.label,
                            modifier = Modifier.onLeftRightKey {
                                val next = if (playerStyle == TvPlayerStyle.DEFAULT) TvPlayerStyle.AMOLED else TvPlayerStyle.DEFAULT
                                TvSettings.setTvPlayerStyle(next)
                            },
                            onClick = {
                                val next = if (playerStyle == TvPlayerStyle.DEFAULT) TvPlayerStyle.AMOLED else TvPlayerStyle.DEFAULT
                                TvSettings.setTvPlayerStyle(next)
                            },
                        )
                    }
                    item(key = "default_motion") {
                        TvListRow(
                            title = "Motion Artwork",
                            value = if (animatedCanvas) "On" else "Off",
                            onClick = { AppSettings.setAnimatedCanvas(!animatedCanvas) },
                        )
                    }
                    item(key = "default_lyrics_motion") {
                        TvListRow(
                            title = "Motion Artwork in Lyrics",
                            value = if (lyricsCanvas) "On" else "Off",
                            onClick = { TvSettings.setTvLyricsCanvasEnabled(!lyricsCanvas) },
                        )
                    }
                }

                NowPlayingLayout.VINYL -> {
                    item(key = "vinyl_framing") {
                        TvListRow(
                            title = "Disc Framing",
                            subtitle = "Show the full vinyl turntable or a close-up cropped disc.",
                            value = if (vinylFullDisc) "Full Disc" else "Cropped",
                            modifier = Modifier.onLeftRightKey { TvSettings.setTvVinylFullDisc(!vinylFullDisc) },
                            onClick = { TvSettings.setTvVinylFullDisc(!vinylFullDisc) },
                        )
                    }
                    item(key = "vinyl_color") {
                        val toggleColor: () -> Unit = {
                            val next = if (vinylColorMode == VinylColorMode.ALBUM) VinylColorMode.BLACK else VinylColorMode.ALBUM
                            TvSettings.setTvVinylColorMode(next)
                        }
                        TvListRow(
                            title = "Vinyl Color",
                            value = if (vinylColorMode == VinylColorMode.ALBUM) "Album Color" else "Black",
                            modifier = Modifier.onLeftRightKey(toggleColor),
                            onClick = toggleColor,
                        )
                    }
                    item(key = "vinyl_finish") {
                        TvListRow(
                            title = "Vinyl Finish",
                            subtitle = "Press Left or Right to cycle through all 16 pressings.",
                            value = vinylFinishLabel(vinylFinish),
                            modifier = Modifier.onKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                                when (event.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_LEFT -> { stepVinylFinish(-1); true }
                                    KeyEvent.KEYCODE_DPAD_RIGHT -> { stepVinylFinish(1); true }
                                    else -> false
                                }
                            },
                            onClick = { stepVinylFinish(1) },
                        )
                    }
                    item(key = "vinyl_bg") {
                        TvListRow(
                            title = "Player Background",
                            value = playerStyle.label,
                            modifier = Modifier.onLeftRightKey {
                                val next = if (playerStyle == TvPlayerStyle.DEFAULT) TvPlayerStyle.AMOLED else TvPlayerStyle.DEFAULT
                                TvSettings.setTvPlayerStyle(next)
                            },
                            onClick = {
                                val next = if (playerStyle == TvPlayerStyle.DEFAULT) TvPlayerStyle.AMOLED else TvPlayerStyle.DEFAULT
                                TvSettings.setTvPlayerStyle(next)
                            },
                        )
                    }
                }

                NowPlayingLayout.POSTER -> {
                    item(key = "poster_canvas") {
                        TvListRow(
                            title = "Motion Artwork & Canvas",
                            subtitle = "Play animated artwork and Spotify Canvas inside the curved Poster cover.",
                            value = if (posterAnimatedArtwork) "On" else "Off",
                            onClick = { TvSettings.setTvPosterAnimatedArtwork(!posterAnimatedArtwork) },
                        )
                    }
                    item(key = "poster_visualizer") {
                        TvListRow(
                            title = "Rim Visualizer",
                            subtitle = "Audio-reactive spectrum bars along Poster's curved edge.",
                            value = if (posterVisualizer) "On" else "Off",
                            onClick = { TvSettings.setTvPosterVisualizer(!posterVisualizer) },
                        )
                    }
                    item(key = "poster_bg") {
                        TvListRow(
                            title = "Player Background",
                            value = playerStyle.label,
                            modifier = Modifier.onLeftRightKey {
                                val next = if (playerStyle == TvPlayerStyle.DEFAULT) TvPlayerStyle.AMOLED else TvPlayerStyle.DEFAULT
                                TvSettings.setTvPlayerStyle(next)
                            },
                            onClick = {
                                val next = if (playerStyle == TvPlayerStyle.DEFAULT) TvPlayerStyle.AMOLED else TvPlayerStyle.DEFAULT
                                TvSettings.setTvPlayerStyle(next)
                            },
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        TvDialogButton(text = "Done", onClick = onDismiss)
    }
}

private fun Modifier.onLeftRightKey(onToggle: () -> Unit): Modifier = onKeyEvent { event ->
    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
    when (event.nativeKeyEvent.keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
            onToggle()
            true
        }
        else -> false
    }
}

@Composable
private fun LayoutPreviewCard(
    option: NowPlayingLayout,
    label: String,
    selected: Boolean,
    vinylFullDisc: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(12.dp)
    val borderColor = when {
        focused -> Color.White
        selected -> Color.White.copy(alpha = 0.55f)
        else -> Color.White.copy(alpha = 0.14f)
    }
    val containerColor = when {
        focused -> Color.White.copy(alpha = 0.18f)
        selected -> Color.White.copy(alpha = 0.11f)
        else -> Color.White.copy(alpha = 0.06f)
    }

    Column(
        modifier = modifier
            .tvLift(interaction, shape, focusedScale = 1.04f, elevation = 12.dp)
            .clip(shape)
            .background(containerColor)
            .border(width = if (focused) 2.dp else 1.dp, color = borderColor, shape = shape)
            .tvClick(interaction, onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2.25f)
                .clip(RoundedCornerShape(7.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(Color(0xFF282A33), Color(0xFF14151B)),
                    ),
                ),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                when (option) {
                    NowPlayingLayout.DEFAULT -> {
                        val art = h * 0.58f
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.85f),
                            topLeft = Offset(w * 0.10f, (h - art) * 0.5f),
                            size = Size(art, art),
                            cornerRadius = CornerRadius(6.dp.toPx()),
                        )
                        val rx = w * 0.50f
                        for (row in 0..3) {
                            val barW = w * when (row) {
                                0 -> 0.34f
                                1 -> 0.40f
                                2 -> 0.28f
                                else -> 0.36f
                            }
                            drawRoundRect(
                                color = Color.White.copy(alpha = if (row == 1) 0.90f else 0.34f),
                                topLeft = Offset(rx, h * (0.24f + row * 0.15f)),
                                size = Size(barW, h * 0.08f),
                                cornerRadius = CornerRadius(4.dp.toPx()),
                            )
                        }
                    }

                    NowPlayingLayout.VINYL -> {
                        val radius = if (vinylFullDisc) h * 0.36f else h * 0.46f
                        val center = Offset(if (vinylFullDisc) w * 0.27f else w * 0.12f, h * 0.52f)
                        drawCircle(Color(0xFF0A0A0D), radius = radius, center = center)
                        drawCircle(
                            Color.White.copy(alpha = 0.22f),
                            radius = radius * 0.78f,
                            center = center,
                            style = Stroke(1.dp.toPx()),
                        )
                        drawCircle(Color.White.copy(alpha = 0.85f), radius = radius * 0.34f, center = center)
                        drawCircle(Color(0xFF181920), radius = radius * 0.08f, center = center)
                        val pivot = Offset(w * 0.46f, h * 0.20f)
                        val tip = Offset(center.x + radius * 0.70f, center.y + radius * 0.36f)
                        drawCircle(Color.White.copy(alpha = 0.65f), radius = 3.dp.toPx(), center = pivot)
                        drawLine(
                            color = Color.White.copy(alpha = 0.72f),
                            start = pivot,
                            end = tip,
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        val rx = w * 0.56f
                        for (row in 0..2) {
                            drawRoundRect(
                                color = Color.White.copy(alpha = if (row == 1) 0.88f else 0.34f),
                                topLeft = Offset(rx, h * (0.29f + row * 0.17f)),
                                size = Size(w * (0.32f - row * 0.03f), h * 0.09f),
                                cornerRadius = CornerRadius(4.dp.toPx()),
                            )
                        }
                    }

                    NowPlayingLayout.POSTER -> {
                        val coverPath = Path().apply {
                            moveTo(0f, 0f)
                            lineTo(w * 0.44f, 0f)
                            cubicTo(w * 0.44f, h * 0.33f, w * 0.40f, h * 0.66f, w * 0.32f, h)
                            lineTo(0f, h)
                            close()
                        }
                        drawPath(coverPath, color = Color.White.copy(alpha = 0.82f))
                        val arcPath = Path().apply {
                            moveTo(w * 0.355f, h * 0.90f)
                            cubicTo(w * 0.435f, h * 0.63f, w * 0.475f, h * 0.35f, w * 0.475f, h * 0.10f)
                        }
                        drawPath(
                            arcPath,
                            color = Color.White.copy(alpha = 0.92f),
                            style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round),
                        )
                        val rx = w * 0.55f
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.92f),
                            topLeft = Offset(rx, h * 0.26f),
                            size = Size(w * 0.36f, h * 0.14f),
                            cornerRadius = CornerRadius(4.dp.toPx()),
                        )
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.72f),
                            topLeft = Offset(rx, h * 0.48f),
                            size = Size(w * 0.28f, h * 0.14f),
                            cornerRadius = CornerRadius(4.dp.toPx()),
                        )
                    }
                }
            }
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(Color.White),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = TvType.Body.copy(
                fontSize = 13.sp,
                fontWeight = if (selected || focused) FontWeight.W700 else FontWeight.W500,
            ),
            color = if (focused || selected) TvGlass.TextPrimary else TvGlass.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
