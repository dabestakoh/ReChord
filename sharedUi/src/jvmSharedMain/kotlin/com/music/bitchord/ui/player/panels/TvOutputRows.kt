package com.music.bitchord.ui.player.panels

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import com.music.bitchord.ui.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.ui.player.TvCompanionDeviceUi
import com.music.bitchord.ui.player.TvCompanionUi

private val TV_ROW_SHAPE = RoundedCornerShape(14.dp)

/**
 * Renders discovered ReChord TV devices, active remote controls ("Switch to This Phone",
 * "Disconnect"), the "Control TV vs. Cast from Phone" smart-default prompt, and any
 * disconnected/reconnect banner inside [AudioOutputSheet].
 */
@Composable
internal fun TvCompanionOutputRows(
    state: TvCompanionUi,
    onTapDevice: (String) -> Unit,
    onConnectOnly: (String) -> Unit,
    onCastPhone: (String) -> Unit,
    onDismissPrompt: () -> Unit,
    onSwitchToPhone: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val prompt = state.promptDevice
    if (prompt != null) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(TV_ROW_SHAPE)
                .background(Color.White.copy(alpha = 0.08f))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "${prompt.name} is already playing",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.W600),
                color = Color.White,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TvPillButton(
                    label = "Control TV",
                    modifier = Modifier.weight(1f),
                    primary = true,
                    onClick = { onConnectOnly(prompt.id) },
                )
                TvPillButton(
                    label = "Cast Phone",
                    modifier = Modifier.weight(1f),
                    primary = false,
                    onClick = { onCastPhone(prompt.id) },
                )
            }
            Text(
                text = "Cancel",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.6f),
                modifier = Modifier
                    .align(Alignment.End)
                    .clickable(onClick = onDismissPrompt)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }

    val disc = state.disconnectedMessage
    val retryId = state.lastDeviceId
    if (disc != null && state.connectedDevice == null) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(TV_ROW_SHAPE)
                .background(Color(0x33FF6B63))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = disc,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (retryId != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Reconnect",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.W600),
                    color = Color.White,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.16f))
                        .clickable { onConnectOnly(retryId) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
    }

    val rows = if (state.connectedDevice != null && state.devices.none { it.id == state.connectedDevice.id }) {
        listOf(state.connectedDevice) + state.devices
    } else {
        state.devices
    }
    rows.forEach { device ->
        TvDeviceRow(
            device = device,
            onClick = { onTapDevice(device.id) },
        )
    }

    if (state.connectedDevice != null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TvPillButton(
                label = "Switch to This Phone",
                modifier = Modifier.weight(1.3f),
                primary = true,
                onClick = onSwitchToPhone,
            )
            TvPillButton(
                label = "Disconnect",
                modifier = Modifier.weight(1f),
                primary = false,
                onClick = onDisconnect,
            )
        }
    }
}

@Composable
private fun TvDeviceRow(
    device: TvCompanionDeviceUi,
    onClick: () -> Unit,
) {
    val subtitle = when {
        device.isConnected && !device.currentTitle.isNullOrBlank() ->
            "Playing on ${device.name} • ${device.currentTitle}"
        device.isConnected -> "Connected • Controlling TV"
        device.isConnecting -> "Connecting…"
        device.isPlaying && !device.currentTitle.isNullOrBlank() ->
            "Playing • ${device.currentTitle}"
        device.isPlaying -> "Playing on TV"
        else -> "Ready on Wi-Fi"
    }
    AudioOutputOptionRow(
        icon = Icons.Rounded.Tv,
        title = device.name,
        subtitle = subtitle,
        active = device.isConnected,
        showChevronWhenNoTrailing = false,
        onClick = onClick,
        trailing = when {
            device.isConnecting -> {
                {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = Color.White.copy(alpha = 0.8f),
                        strokeWidth = 1.75.dp,
                    )
                }
            }
            device.isConnected -> {
                {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            else -> null
        },
    )
}

@Composable
private fun TvPillButton(
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = if (primary) 0.18f else 0.08f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.W600,
            ),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
