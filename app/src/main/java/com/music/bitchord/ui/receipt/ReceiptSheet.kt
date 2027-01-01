package com.music.bitchord.ui.receipt

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.music.bitchord.ui.components.chrome.IosSwitch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.stats.ListeningStats
import com.music.bitchord.data.stats.ReplaySummary
import com.music.bitchord.playback.output.AudioOutputStatus
import com.music.bitchord.playback.output.AudioRouting
import com.music.bitchord.ui.components.glass.ReChordGlassChip
import com.music.bitchord.ui.components.glass.ReChordGlassTextField
import com.music.bitchord.ui.components.glass.rechordGlassCard
import com.music.bitchord.ui.icons.rounded.Download
import com.music.bitchord.ui.icons.rounded.IosShare
import com.music.bitchord.ui.replay.cacheForSharing
import com.music.bitchord.ui.replay.saveToGallery
import com.music.bitchord.ui.replay.sendIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

private data class ReceiptRenderKey(
    val data: ReceiptData,
    val theme: ReceiptTheme,
    val format: ReceiptFormat,
    val paperSeed: Long,
)

/**
 * 1-press-ready Receiptify sheet: renders immediately on open with smart defaults
 * (Classic Thermal, Standalone Receipt, auto-detected current DAC) so Save and Share
 * work on the first tap without any forms.
 */
@Composable
fun ReceiptSheet(
    source: ReceiptSource,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val outputSnapshot by AudioOutputStatus.current.collectAsStateWithLifecycle()

    var connectedOutputs by remember(context) {
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val initial = if (manager != null) {
            runCatching { AudioRouting.outputs(manager) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        mutableStateOf(initial)
    }

    DisposableEffect(context) {
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (manager == null) {
            onDispose { }
        } else {
            val refresh = {
                connectedOutputs = runCatching { AudioRouting.outputs(manager) }.getOrDefault(emptyList())
            }
            val callback = object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = refresh()
                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = refresh()
            }
            manager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
            onDispose { manager.unregisterAudioDeviceCallback(callback) }
        }
    }

    var theme by remember { mutableStateOf(ReceiptTheme.CLASSIC) }
    var format by remember { mutableStateOf(ReceiptFormat.STANDALONE) }
    var replayKind by remember { mutableStateOf(ReplayReceiptKind.TRACKS) }
    var replayMetric by remember { mutableStateOf(ReplayReceiptMetric.LISTEN_TIME) }
    var showDac by remember { mutableStateOf(true) }
    var customDac by remember { mutableStateOf("") }
    var editingDac by remember { mutableStateOf(false) }
    // One physical sheet per open maker session: option toggles keep this paper, reopening gets a new one.
    val paperSeed = remember(source) { Random.nextLong() }

    var selectedPeriod by remember(source) {
        mutableStateOf(
            (source as? ReceiptSource.Replay)?.summary?.period?.let(ReceiptReplayPeriod::from)
                ?: ReceiptReplayPeriod.THIS_MONTH,
        )
    }
    var periodSummaries by remember(source) {
        mutableStateOf<Map<ReceiptReplayPeriod, ReplaySummary>>(
            if (source is ReceiptSource.Replay) {
                mapOf(ReceiptReplayPeriod.from(source.summary.period) to source.summary)
            } else {
                emptyMap()
            },
        )
    }
    val activeSummary = periodSummaries[selectedPeriod]
    val loadingPeriod = source is ReceiptSource.Replay && activeSummary == null

    LaunchedEffect(source, selectedPeriod) {
        if (source !is ReceiptSource.Replay) return@LaunchedEffect
        if (selectedPeriod in periodSummaries) return@LaunchedEffect
        val fetched = when (val rp = selectedPeriod.replayPeriod) {
            null -> ListeningStats.summaryForDay()
            else -> ListeningStats.summary(rp)
        }
        periodSummaries = periodSummaries + (selectedPeriod to fetched)
    }

    val resolvedDac = remember(outputSnapshot, connectedOutputs, customDac, showDac) {
        resolveCurrentDacLabel(
            snapshot = outputSnapshot,
            connectedOutputs = connectedOutputs,
            customOverride = customDac.takeIf { it.isNotBlank() },
            showDac = showDac,
        )
    }

    val receiptData = remember(source, activeSummary, format, replayKind, replayMetric, resolvedDac) {
        val replayLimit = if (format == ReceiptFormat.STORY_9_16) {
            PLAYLIST_RECEIPT_LIMIT
        } else {
            REPLAY_RECEIPT_LIMIT
        }
        when (source) {
            is ReceiptSource.Replay -> {
                val summary = activeSummary ?: return@remember null
                if (summary.isEmpty) return@remember null
                buildReplayReceipt(
                    summary = summary,
                    holder = source.holder,
                    kind = replayKind,
                    metric = replayMetric,
                    dacLabel = resolvedDac,
                    limit = replayLimit,
                )
            }
            is ReceiptSource.Playlist -> buildPlaylistReceipt(
                title = source.title,
                subtitle = source.subtitle,
                songs = source.songs,
                holder = source.holder,
                dacLabel = resolvedDac,
            )
        }
    }

    val renderKey = remember(receiptData, theme, format, paperSeed) {
        receiptData?.let { ReceiptRenderKey(it, theme, format, paperSeed) }
    }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var renderedKey by remember { mutableStateOf<ReceiptRenderKey?>(null) }
    var savedKey by remember { mutableStateOf<ReceiptRenderKey?>(null) }
    val saved = renderKey != null && savedKey == renderKey
    var sharing by remember { mutableStateOf(false) }

    LaunchedEffect(renderKey) {
        val data = receiptData
        if (data == null || renderKey == null) {
            bitmap = null
            renderedKey = null
            return@LaunchedEffect
        }
        val rendered = withContext(Dispatchers.Default) {
            runCatching { renderReceiptBitmap(context, data, theme, format, paperSeed) }.getOrNull()
        }
        bitmap = rendered
        renderedKey = if (rendered != null) renderKey else null
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(
                WindowInsets.navigationBars
                    .union(WindowInsets.displayCutout)
                    .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
            )
            .padding(horizontal = 20.dp)
            .padding(bottom = 20.dp),
    ) {
        // Header + tucked-away DAC edit toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.receipt_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.W800,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                if (resolvedDac != null) {
                    Text(
                        text = stringResource(R.string.receipt_dac_detected, resolvedDac),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = { editingDac = !editingDac },
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        if (editingDac) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = stringResource(R.string.receipt_edit_dac),
                    tint = if (editingDac) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        AnimatedVisibility(visible = editingDac) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .rechordGlassCard(RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.receipt_show_dac),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.W600,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    IosSwitch(checked = showDac, onCheckedChange = { showDac = it })
                }
                if (showDac) {
                    ReChordGlassTextField(
                        value = customDac,
                        onValueChange = { customDac = it.take(48) },
                        placeholder = resolvedDac ?: stringResource(R.string.receipt_dac_placeholder),
                        label = stringResource(R.string.receipt_dac_label),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Live preview
        val currentBitmap = bitmap
        val isEmptyReplay = source is ReceiptSource.Replay && activeSummary != null && activeSummary.isEmpty
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 240.dp, max = 380.dp)
                .rechordGlassCard(RoundedCornerShape(18.dp))
                .padding(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            when {
                isEmptyReplay -> {
                    Text(
                        text = stringResource(R.string.receipt_empty_period),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                loadingPeriod || currentBitmap == null -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 2.5.dp,
                    )
                }
                else -> {
                    val aspect = currentBitmap.width.toFloat() / currentBitmap.height.toFloat().coerceAtLeast(1f)
                    Image(
                        bitmap = currentBitmap.asImageBitmap(),
                        contentDescription = stringResource(R.string.receipt_title),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .heightIn(max = 356.dp)
                            .aspectRatio(aspect, matchHeightConstraintsFirst = true)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Row 1: Theme + Format chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ReceiptChip(
                label = stringResource(R.string.receipt_theme_classic),
                selected = theme == ReceiptTheme.CLASSIC,
                onClick = { theme = ReceiptTheme.CLASSIC },
            )
            ReceiptChip(
                label = stringResource(R.string.receipt_theme_vintage),
                selected = theme == ReceiptTheme.VINTAGE,
                onClick = { theme = ReceiptTheme.VINTAGE },
            )
            Spacer(Modifier.width(4.dp))
            ReceiptChip(
                label = stringResource(R.string.receipt_format_receipt),
                selected = format == ReceiptFormat.STANDALONE,
                onClick = { format = ReceiptFormat.STANDALONE },
            )
            ReceiptChip(
                label = stringResource(R.string.receipt_format_story),
                selected = format == ReceiptFormat.STORY_9_16,
                onClick = { format = ReceiptFormat.STORY_9_16 },
            )
        }

        // Row 2 (Replay only): Period chips
        if (source is ReceiptSource.Replay) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ReceiptChip(
                    label = stringResource(R.string.receipt_period_today),
                    selected = selectedPeriod == ReceiptReplayPeriod.TODAY,
                    onClick = { selectedPeriod = ReceiptReplayPeriod.TODAY },
                )
                ReceiptChip(
                    label = stringResource(R.string.replay_period_weekly),
                    selected = selectedPeriod == ReceiptReplayPeriod.THIS_WEEK,
                    onClick = { selectedPeriod = ReceiptReplayPeriod.THIS_WEEK },
                )
                ReceiptChip(
                    label = stringResource(R.string.replay_period_monthly),
                    selected = selectedPeriod == ReceiptReplayPeriod.THIS_MONTH,
                    onClick = { selectedPeriod = ReceiptReplayPeriod.THIS_MONTH },
                )
                ReceiptChip(
                    label = stringResource(R.string.replay_period_yearly),
                    selected = selectedPeriod == ReceiptReplayPeriod.THIS_YEAR,
                    onClick = { selectedPeriod = ReceiptReplayPeriod.THIS_YEAR },
                )
                ReceiptChip(
                    label = stringResource(R.string.replay_period_lifetime),
                    selected = selectedPeriod == ReceiptReplayPeriod.ALL_TIME,
                    onClick = { selectedPeriod = ReceiptReplayPeriod.ALL_TIME },
                )
            }
        }

        // Row 3 (Replay only): Kind + Metric chips
        if (source is ReceiptSource.Replay) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ReceiptChip(
                    label = stringResource(R.string.top_songs),
                    selected = replayKind == ReplayReceiptKind.TRACKS,
                    onClick = { replayKind = ReplayReceiptKind.TRACKS },
                )
                ReceiptChip(
                    label = stringResource(R.string.top_artists),
                    selected = replayKind == ReplayReceiptKind.ARTISTS,
                    onClick = { replayKind = ReplayReceiptKind.ARTISTS },
                )
                ReceiptChip(
                    label = stringResource(R.string.top_albums),
                    selected = replayKind == ReplayReceiptKind.ALBUMS,
                    onClick = { replayKind = ReplayReceiptKind.ALBUMS },
                )
                Spacer(Modifier.width(4.dp))
                ReceiptChip(
                    label = stringResource(R.string.receipt_metric_time),
                    selected = replayMetric == ReplayReceiptMetric.LISTEN_TIME,
                    onClick = { replayMetric = ReplayReceiptMetric.LISTEN_TIME },
                )
                ReceiptChip(
                    label = stringResource(R.string.receipt_metric_plays),
                    selected = replayMetric == ReplayReceiptMetric.PLAYS,
                    onClick = { replayMetric = ReplayReceiptMetric.PLAYS },
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // Primary 1-press Save & Share bar
        val canExport = currentBitmap != null &&
            renderKey != null &&
            renderedKey == renderKey &&
            receiptData != null &&
            receiptData.rows.isNotEmpty()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ReceiptActionButton(
                icon = Icons.Rounded.Download,
                label = stringResource(R.string.receipt_save),
                savedLabel = stringResource(R.string.saved),
                saved = saved,
                enabled = canExport,
                accent = false,
                modifier = Modifier.weight(1f),
                onClick = {
                    val bmp = bitmap ?: return@ReceiptActionButton
                    val data = receiptData ?: return@ReceiptActionButton
                    val key = renderKey ?: return@ReceiptActionButton
                    scope.launch {
                        val ok = saveToGallery(
                            context = context,
                            bitmap = bmp,
                            label = data.fileSlug,
                            prefix = "rechord-receipt",
                        )
                        if (ok) savedKey = key
                    }
                },
            )
            ReceiptActionButton(
                icon = Icons.Rounded.IosShare,
                label = stringResource(R.string.share),
                savedLabel = null,
                saved = false,
                busy = sharing,
                enabled = canExport && !sharing,
                accent = true,
                modifier = Modifier.weight(1f),
                onClick = {
                    val bmp = bitmap ?: return@ReceiptActionButton
                    sharing = true
                    scope.launch {
                        val uri = cacheForSharing(context, bmp, fileName = "receipt.png")
                        sharing = false
                        if (uri != null) {
                            context.startActivity(
                                Intent.createChooser(sendIntent(uri), context.getString(R.string.receipt_title)),
                            )
                            onDismiss()
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun ReceiptChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    ReChordGlassChip(
        label = label,
        selected = selected,
        onClick = onClick,
        minHeight = 40.dp,
        horizontalPadding = 14.dp,
        verticalPadding = 8.dp,
    )
}

@Composable
private fun ReceiptActionButton(
    icon: ImageVector,
    label: String,
    savedLabel: String?,
    saved: Boolean,
    busy: Boolean = false,
    enabled: Boolean,
    accent: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (accent) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bg.copy(alpha = if (enabled) 1f else 0.4f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crossfade(targetState = Triple(busy, saved, icon), label = "receiptAction") { (isBusy, isSaved, ic) ->
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(17.dp),
                        strokeWidth = 2.dp,
                        color = fg,
                    )
                } else {
                    Icon(
                        imageVector = if (isSaved) Icons.Rounded.Check else ic,
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isSaved && savedLabel != null) savedLabel else label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.W700,
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
