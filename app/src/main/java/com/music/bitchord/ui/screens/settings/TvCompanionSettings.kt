package com.music.bitchord.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import com.music.bitchord.ui.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.data.companion.CompanionDevice
import com.music.bitchord.data.companion.TvCompanionConnectionState
import com.music.bitchord.data.companion.TvCompanionProtocol
import com.music.bitchord.data.companion.TvPairRequest
import com.music.bitchord.data.settings.AppMode
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.playback.cast.CastController
import com.music.bitchord.playback.companion.TvCompanionClient
import com.music.bitchord.playback.companion.TvPairDeepLink
import com.music.bitchord.wear.WearBridge
import com.music.bitchord.ui.components.PillTextField
import com.music.bitchord.ui.components.glass.ReChordPrimaryButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Extracted Connected Devices group so `SettingsSheet.kt` stays under its 830-line budget
 * with zero net growth.
 */
@Composable
internal fun ConnectedDevicesSettingsRows(
    watchAvailable: Boolean,
    onWearOs: () -> Unit,
    onTvCompanion: () -> Unit,
) {
    val conn by TvCompanionClient.connectionState.collectAsStateWithLifecycle()
    val connectedName = (conn as? TvCompanionConnectionState.Connected)?.device?.displayName
    SettingsGroup {
        if (watchAvailable) {
            WearOsSettingsRow(onClick = onWearOs)
        }
        SettingsRow(
            icon = Icons.Rounded.Tv,
            title = stringResource(R.string.tv_companion_section),
            value = connectedName ?: stringResource(R.string.tv_companion_value_ready),
            onClick = onTvCompanion,
        )
    }
}

@Composable
internal fun ConnectedDevicesSearchRows(
    search: SettingsSearch,
    watchAvailable: Boolean,
    onWearOs: () -> Unit,
    onTvCompanion: () -> Unit,
) {
    SearchableSettingsGroup(search) {
        if (watchAvailable) {
            row(stringResource(R.string.wear_os_section), "watch", "wear os", "galaxy watch", "pixel watch", "install") {
                WearOsSettingsRow(onClick = onWearOs)
            }
        }
        row(stringResource(R.string.tv_companion_section), "tv", "rechord tv", "cast", "remote", "pair", "sign in") {
            SettingsRow(
                icon = Icons.Rounded.Tv,
                title = stringResource(R.string.tv_companion_section),
                value = stringResource(R.string.tv_companion_value_ready),
                onClick = onTvCompanion,
            )
        }
    }
}

@Composable
fun TvCompanionScreen(
    accountName: String?,
    sessionCookie: String?,
    onSignIn: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val devices by TvCompanionClient.devices.collectAsStateWithLifecycle()
    val discovering by TvCompanionClient.discovering.collectAsStateWithLifecycle()
    val conn by TvCompanionClient.connectionState.collectAsStateWithLifecycle()
    val pendingPair by TvPairDeepLink.pending.collectAsStateWithLifecycle()
    val appMode by AppSettings.appMode.collectAsStateWithLifecycle()
    val tvVolumeControl by AppSettings.tvCompanionVolumeControl.collectAsStateWithLifecycle()
    val localOnlyMode = appMode == AppMode.LOCAL_ONLY

    var manualHost by rememberSaveable { mutableStateOf("") }
    var manualPort by rememberSaveable { mutableStateOf(TvCompanionProtocol.DEFAULT_PORT.toString()) }
    var manualError by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var pairTarget by remember { mutableStateOf<TvPairRequest?>(null) }
    var pairWasRemoteTriggered by remember { mutableStateOf(false) }
    var pairRequestInFlight by remember { mutableStateOf(false) }
    var pairError by remember { mutableStateOf<String?>(null) }
    var pairSending by remember { mutableStateOf(false) }
    var pairDoneMsg by remember { mutableStateOf<String?>(null) }
    var scanBurstKey by remember { mutableIntStateOf(0) }
    var showScanSpinner by remember { mutableStateOf(false) }
    val hasPhoneSession = !sessionCookie.isNullOrBlank()
    val connectedState = conn as? TvCompanionConnectionState.Connected
    val connected = connectedState?.device

    LaunchedEffect(pairDoneMsg) {
        if (pairDoneMsg != null) {
            delay(5_000L)
            pairDoneMsg = null
        }
    }

    LaunchedEffect(scanBurstKey, localOnlyMode) {
        if (localOnlyMode) {
            showScanSpinner = false
            return@LaunchedEffect
        }
        showScanSpinner = true
        delay(if (scanBurstKey == 0) 4_000L else 3_000L)
        showScanSpinner = false
    }

    LaunchedEffect(devices.isNotEmpty()) {
        if (scanBurstKey == 0 && devices.isNotEmpty()) {
            showScanSpinner = false
        }
    }

    val connectFromSettings: (CompanionDevice) -> Unit = { dev ->
        actionError = null
        pairDoneMsg = null
        val already = (conn as? TvCompanionConnectionState.Connected)?.device?.deviceId == dev.deviceId
        if (!already) {
            if (CastController.state.value.casting) CastController.disconnect(resumeHere = false)
            if (WearBridge.watchOutput.value.active) WearBridge.leaveWatchOutput()
            TvCompanionClient.connectToDevice(dev)
        }
    }

    val triggerOrOpenPairing: (CompanionDevice) -> Unit = { dev ->
        actionError = null
        if (dev.acceptingPairing) {
            pairWasRemoteTriggered = false
            pairTarget = TvPairRequest(
                host = dev.host,
                port = dev.port,
                token = "",
                code = "",
                name = dev.displayName,
                deviceId = dev.deviceId,
            )
        } else if (!pairRequestInFlight) {
            pairRequestInFlight = true
            scope.launch {
                try {
                    TvCompanionClient.requestPairing(dev.host, dev.port)
                        .onSuccess {
                            pairWasRemoteTriggered = true
                            pairTarget = TvPairRequest(
                                host = dev.host,
                                port = dev.port,
                                token = "",
                                code = "",
                                name = dev.displayName,
                                deviceId = dev.deviceId,
                            )
                        }
                        .onFailure { err ->
                            actionError = err.message ?: "Couldn't open sign-in on TV."
                        }
                } finally {
                    pairRequestInFlight = false
                }
            }
        }
    }

    val onSelectTvRow: (CompanionDevice) -> Unit = { dev ->
        scope.launch {
            TvCompanionClient.addManualDevice(dev.host, dev.port)
                .onSuccess { fresh ->
                    connectFromSettings(fresh)
                    if (fresh.acceptingPairing) {
                        pairWasRemoteTriggered = false
                        pairTarget = TvPairRequest(
                            host = fresh.host,
                            port = fresh.port,
                            token = "",
                            code = "",
                            name = fresh.displayName,
                            deviceId = fresh.deviceId,
                        )
                    } else if (fresh.accountHint.isNullOrBlank() && hasPhoneSession) {
                        triggerOrOpenPairing(fresh)
                    }
                }
                .onFailure {
                    connectFromSettings(dev)
                }
        }
    }

    DisposableEffect(context, localOnlyMode) {
        if (!localOnlyMode) {
            TvCompanionClient.startDiscovery(context)
        } else {
            TvCompanionClient.stopDiscovery()
        }
        onDispose {
            if (!TvCompanionClient.isConnected()) {
                TvCompanionClient.stopDiscovery()
            }
        }
    }

    val activePair = pendingPair ?: pairTarget
    val isRemoteTriggeredDialog = pendingPair == null && pairWasRemoteTriggered
    LaunchedEffect(activePair?.token, activePair?.deviceId, activePair?.host) {
        pairError = null
    }
    if (activePair != null && !localOnlyMode) {
        TvPairConfirmationDialog(
            request = activePair,
            accountName = accountName,
            hasSession = hasPhoneSession,
            sending = pairSending,
            error = pairError,
            dismissLabel = stringResource(
                if (isRemoteTriggeredDialog || connected != null) R.string.tv_companion_skip else R.string.cancel,
            ),
            onSignIn = {
                if (pendingPair == null) {
                    pairWasRemoteTriggered = false
                    pairTarget = null
                }
                TvPairDeepLink.clear()
                onSignIn()
            },
            onCancel = {
                if (!pairSending) {
                    if (pendingPair != null) {
                        TvPairDeepLink.clear()
                        pairError = null
                    } else {
                        val shouldCancelRemote = pairWasRemoteTriggered
                        val cancelHost = activePair.host
                        val cancelPort = activePair.port
                        pairWasRemoteTriggered = false
                        pairTarget = null
                        pairError = null
                        if (shouldCancelRemote) {
                            scope.launch {
                                TvCompanionClient.cancelPairing(cancelHost, cancelPort)
                            }
                        }
                    }
                }
            },
            onApprove = { code ->
                val cookie = sessionCookie ?: return@TvPairConfirmationDialog
                val approved = activePair.copy(code = code)
                pairSending = true
                pairError = null
                scope.launch {
                    TvCompanionClient.confirmPairing(
                        request = approved,
                        cookie = cookie,
                        accountName = accountName.orEmpty(),
                    ).onSuccess {
                        pairSending = false
                        pairDoneMsg = "Sign-in sent to ${activePair.name}."
                        if (TvPairDeepLink.pending.value?.token == approved.token && approved.token.isNotBlank()) {
                            TvPairDeepLink.clear()
                        }
                        if (pairTarget?.deviceId == approved.deviceId ||
                            (pairTarget?.host == approved.host && pairTarget?.port == approved.port)
                        ) {
                            pairWasRemoteTriggered = false
                            pairTarget = null
                        }
                        scope.launch {
                            TvCompanionClient.addManualDevice(approved.host, approved.port)
                        }
                    }.onFailure { err ->
                        pairSending = false
                        pairError = err.message ?: "Could not complete pairing."
                    }
                }
            },
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding),
    ) {
        SettingsPageTitle(stringResource(R.string.tv_companion_page_title))

        Text(
            text = stringResource(R.string.tv_companion_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )

        if (pairDoneMsg != null) {
            Text(
                text = pairDoneMsg.orEmpty(),
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.W600),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
            )
        }

        val connectingDevice = (conn as? TvCompanionConnectionState.Connecting)?.target
        val connError = if (connected == null) {
            actionError
                ?: (conn as? TvCompanionConnectionState.Error)?.message
                ?: (conn as? TvCompanionConnectionState.Disconnected)?.reason
        } else {
            actionError
        }
        if (connError != null) {
            Text(
                text = connError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
            )
        }
        if (connected != null) {
            val connectedAcceptingPairing = connected.acceptingPairing || connectedState.snapshot.acceptingPairing
            val connectedAccountHint = connectedState.snapshot.accountHint ?: connected.accountHint
            val showConnectedSignIn = connectedAcceptingPairing ||
                (connectedAccountHint.isNullOrBlank() && hasPhoneSession)
            SettingsGroup(topSpacing = 14.dp) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val statusRes = if (connectedState.snapshot.isPlaying) {
                        R.string.tv_companion_playing_on
                    } else {
                        R.string.tv_companion_connected_to
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(statusRes, connected.displayName),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.W600),
                            modifier = Modifier.weight(1f),
                        )
                        if (showConnectedSignIn) {
                            TextButton(
                                onClick = { triggerOrOpenPairing(connected) },
                            ) {
                                Text(stringResource(R.string.tv_companion_pair_approve))
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReChordPrimaryButton(
                            text = stringResource(R.string.tv_companion_switch_phone),
                            onClick = {
                                scope.launch {
                                    actionError = null
                                    TvCompanionClient.switchToThisPhone().onFailure { err ->
                                        actionError = err.message ?: "Couldn't switch back to this phone."
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { actionError = null; pairDoneMsg = null; TvCompanionClient.disconnect() }) {
                            Text(stringResource(R.string.tv_companion_disconnect))
                        }
                    }
                }
            }
        }

        if (localOnlyMode) {
            SettingsGroup(topSpacing = 14.dp) {
                Text(
                    text = "Turn off Local Only mode to discover and control ReChord TV.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            return@Column
        }

        SettingsGroup(topSpacing = 14.dp) {
            CompositionLocalProvider(LocalSubRowStandalone provides true) {
                SettingsSubRow(
                    title = stringResource(R.string.tv_companion_volume_control_title),
                    subtitle = stringResource(R.string.tv_companion_volume_control_subtitle),
                    checked = tvVolumeControl,
                    startInset = 16.dp,
                    onCheckedChange = { enabled ->
                        AppSettings.setTvCompanionVolumeControl(enabled)
                        TvCompanionClient.notifyVolumeControlPreferenceChanged()
                    },
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.tv_companion_nearby_title),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.W600),
                modifier = Modifier.weight(1f),
            )
            if (discovering && showScanSpinner) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            TextButton(onClick = { scanBurstKey++; TvCompanionClient.restartDiscovery(context) }) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.tv_companion_scan))
            }
        }

        if (devices.isEmpty()) {
            SettingsGroup(topSpacing = 4.dp) {
                Text(
                    text = stringResource(R.string.tv_companion_none_found),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            SettingsGroup(topSpacing = 4.dp) {
                devices.forEach { dev ->
                    val isRowConnected = connected?.deviceId == dev.deviceId
                    val showRowSignIn = !isRowConnected &&
                        (dev.acceptingPairing || (dev.accountHint.isNullOrBlank() && hasPhoneSession))
                    DiscoveredTvRow(
                        device = dev,
                        connected = isRowConnected,
                        connecting = connectingDevice?.deviceId == dev.deviceId,
                        onSignInTv = if (showRowSignIn) {
                            { triggerOrOpenPairing(dev) }
                        } else {
                            null
                        },
                        onClick = { onSelectTvRow(dev) },
                    )
                }
            }
        }

        SettingsGroup(topSpacing = 16.dp) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.tv_companion_manual_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.W600),
                )
                PillTextField(
                    value = manualHost,
                    onValueChange = { manualHost = it; manualError = null },
                    placeholder = "192.168.1.50",
                    modifier = Modifier.fillMaxWidth(),
                )
                PillTextField(
                    value = manualPort,
                    onValueChange = { manualPort = it.filter(Char::isDigit).take(5); manualError = null },
                    placeholder = TvCompanionProtocol.DEFAULT_PORT.toString(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (manualError != null) {
                    Text(
                        text = manualError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                ReChordPrimaryButton(
                    text = stringResource(R.string.tv_companion_connect_manual),
                    onClick = {
                        val port = manualPort.toIntOrNull() ?: TvCompanionProtocol.DEFAULT_PORT
                        scope.launch {
                            TvCompanionClient.addManualDevice(manualHost, port)
                                .onSuccess { dev ->
                                    manualError = null
                                    connectFromSettings(dev)
                                    if (dev.acceptingPairing) {
                                        pairWasRemoteTriggered = false
                                        pairTarget = TvPairRequest(
                                            host = dev.host,
                                            port = dev.port,
                                            token = "",
                                            code = "",
                                            name = dev.displayName,
                                            deviceId = dev.deviceId,
                                        )
                                    } else if (dev.accountHint.isNullOrBlank() && hasPhoneSession) {
                                        triggerOrOpenPairing(dev)
                                    }
                                }
                                .onFailure { err -> manualError = err.message }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Spacer(Modifier.height(96.dp))
    }
}

@Composable
private fun DiscoveredTvRow(
    device: CompanionDevice,
    connected: Boolean,
    connecting: Boolean = false,
    onSignInTv: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Tv, contentDescription = null, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = device.displayName,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.W500),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = when {
                    connected -> stringResource(R.string.tv_companion_connected)
                    device.acceptingPairing -> stringResource(R.string.tv_companion_waiting_signin)
                    device.isPlaying -> stringResource(R.string.tv_companion_playing)
                    else -> "${device.host}:${device.port}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onSignInTv != null) {
            TextButton(onClick = onSignInTv) {
                Text(stringResource(R.string.tv_companion_pair_approve))
            }
        }
        when {
            connecting -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            connected -> Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun TvPairConfirmationDialog(
    request: TvPairRequest,
    accountName: String?,
    hasSession: Boolean,
    sending: Boolean,
    error: String?,
    dismissLabel: String = stringResource(R.string.cancel),
    onSignIn: () -> Unit,
    onCancel: () -> Unit,
    onApprove: (code: String) -> Unit,
) {
    val requiresManualCode = request.token.isBlank()
    var enteredCode by rememberSaveable(request.host, request.port, request.deviceId, request.token) {
        mutableStateOf(request.code)
    }
    AlertDialog(
        onDismissRequest = { if (!sending) onCancel() },
        title = { Text(stringResource(R.string.tv_companion_pair_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("TV: ${request.name} (${request.host})")
                if (requiresManualCode) {
                    PillTextField(
                        value = enteredCode,
                        onValueChange = { enteredCode = it.filter(Char::isDigit).take(6) },
                        placeholder = stringResource(R.string.tv_companion_enter_code_hint),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text("Confirmation code: ${request.code}", fontWeight = FontWeight.W600)
                }
                if (hasSession) {
                    Text(
                        text = stringResource(
                            R.string.tv_companion_pair_account,
                            accountName?.takeIf { it.isNotBlank() } ?: "Active Account",
                        ),
                    )
                } else {
                    Text(
                        text = stringResource(R.string.tv_companion_pair_signed_out),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (error != null) {
                    Text(text = error, color = MaterialTheme.colorScheme.error)
                }
                if (sending) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, enabled = !sending) {
                Text(dismissLabel)
            }
        },
        confirmButton = {
            if (hasSession) {
                val codeReady = !requiresManualCode || enteredCode.length == 6
                TextButton(
                    onClick = { onApprove(if (requiresManualCode) enteredCode else request.code) },
                    enabled = !sending && codeReady,
                ) {
                    Text(stringResource(R.string.tv_companion_pair_approve))
                }
            } else {
                TextButton(onClick = onSignIn) {
                    Text(stringResource(R.string.sign_in))
                }
            }
        },
    )
}
