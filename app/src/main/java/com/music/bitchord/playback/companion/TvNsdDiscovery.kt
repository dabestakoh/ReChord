package com.music.bitchord.playback.companion

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import com.music.bitchord.data.companion.CompanionDevice
import com.music.bitchord.data.companion.TvCompanionProtocol
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors

/**
 * Discovers ReChord TVs on the local Wi-Fi network via Android NSD/mDNS
 * (`_rechord-tv._tcp.`). Zero external dependencies.
 */
class TvNsdDiscovery(
    context: Context,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val nsdManager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val executor = Executors.newSingleThreadExecutor()

    private val _devices = MutableStateFlow<List<CompanionDevice>>(emptyList())
    val devices: StateFlow<List<CompanionDevice>> = _devices.asStateFlow()

    private val _discovering = MutableStateFlow(false)
    val discovering: StateFlow<Boolean> = _discovering.asStateFlow()

    private val lock = Any()
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private val serviceToDeviceId = LinkedHashMap<String, String>()
    private val manualDevices = LinkedHashMap<String, CompanionDevice>()
    private val legacyResolveQueue = ArrayDeque<NsdServiceInfo>()
    private var legacyResolving = false
    private val activeInfoCallbacks = LinkedHashSet<Any>()

    fun start() {
        val manager = nsdManager ?: return
        synchronized(lock) {
            if (discoveryListener != null) return
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) {
                    _discovering.value = true
                }

                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (!serviceInfo.serviceType.contains("rechord-tv", ignoreCase = true)) return
                    resolveService(manager, serviceInfo)
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                    val lostId = synchronized(lock) {
                        serviceToDeviceId.remove(serviceInfo.serviceName)
                    } ?: return
                    _devices.update { list -> list.filterNot { it.deviceId == lostId } }
                }

                override fun onDiscoveryStopped(serviceType: String) {
                    _discovering.value = false
                }

                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    Log.w(TAG, "NSD start discovery failed ($errorCode)")
                    synchronized(lock) { discoveryListener = null }
                    _discovering.value = false
                }

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                    _discovering.value = false
                }
            }
            discoveryListener = listener
            runCatching {
                manager.discoverServices(
                    TvCompanionProtocol.NSD_SERVICE_TYPE,
                    NsdManager.PROTOCOL_DNS_SD,
                    listener,
                )
            }.onFailure { err ->
                Log.w(TAG, "Failed to start TV discovery", err)
                discoveryListener = null
                _discovering.value = false
            }
        }
    }

    fun stop() {
        val manager = nsdManager
        val listener: NsdManager.DiscoveryListener?
        val callbacks: List<Any>
        synchronized(lock) {
            listener = discoveryListener
            discoveryListener = null
            callbacks = activeInfoCallbacks.toList()
            activeInfoCallbacks.clear()
        }
        _discovering.value = false
        if (manager != null) {
            if (listener != null) {
                runCatching { manager.stopServiceDiscovery(listener) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                callbacks.forEach { cb ->
                    runCatching {
                        manager.unregisterServiceInfoCallback(cb as NsdManager.ServiceInfoCallback)
                    }
                }
            }
        }
    }

    fun addOrUpdateManual(device: CompanionDevice) {
        val stamped = device.copy(lastSeenEpochMs = clockMs())
        synchronized(lock) { manualDevices[stamped.deviceId] = stamped }
        upsertDevice(stamped)
    }

    fun pruneStale(maxAgeMs: Long = STALE_AFTER_MS) {
        val cutoff = clockMs() - maxAgeMs
        _devices.update { list ->
            list.filter { d ->
                d.deviceId in manualDevices || d.lastSeenEpochMs >= cutoff
            }
        }
    }

    private fun resolveService(manager: NsdManager, info: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val callback = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                    synchronized(lock) { activeInfoCallbacks.remove(this) }
                }
                override fun onServiceUpdated(updated: NsdServiceInfo) {
                    handleResolved(updated)
                    synchronized(lock) { activeInfoCallbacks.remove(this) }
                    runCatching { manager.unregisterServiceInfoCallback(this) }
                }
                override fun onServiceLost() {
                    synchronized(lock) { activeInfoCallbacks.remove(this) }
                    runCatching { manager.unregisterServiceInfoCallback(this) }
                }
                override fun onServiceInfoCallbackUnregistered() {
                    synchronized(lock) { activeInfoCallbacks.remove(this) }
                }
            }
            synchronized(lock) { activeInfoCallbacks.add(callback) }
            runCatching {
                manager.registerServiceInfoCallback(info, executor, callback)
            }.onFailure {
                synchronized(lock) { activeInfoCallbacks.remove(callback) }
            }
        } else {
            val shouldStart = synchronized(lock) {
                legacyResolveQueue.addLast(info)
                if (legacyResolving) false else {
                    legacyResolving = true
                    true
                }
            }
            if (shouldStart) drainLegacyResolveQueue(manager)
        }
    }

    @Suppress("DEPRECATION")
    private fun drainLegacyResolveQueue(manager: NsdManager) {
        val next = synchronized(lock) {
            legacyResolveQueue.removeFirstOrNull().also { if (it == null) legacyResolving = false }
        } ?: return
        runCatching {
            manager.resolveService(
                next,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        drainLegacyResolveQueue(manager)
                    }
                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        handleResolved(serviceInfo)
                        drainLegacyResolveQueue(manager)
                    }
                },
            )
        }.onFailure {
            drainLegacyResolveQueue(manager)
        }
    }

    private fun handleResolved(info: NsdServiceInfo) {
        val host = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            info.hostAddresses.firstOrNull()?.hostAddress
        } else {
            @Suppress("DEPRECATION")
            info.host?.hostAddress
        }?.trim().orEmpty()
        val port = info.port
        if (host.isEmpty() || port !in 1..65535) return

        val attrs = info.attributes
        val deviceId = attrs[TvCompanionProtocol.TXT_KEY_ID]?.decodeToString()?.trim()
            ?.takeIf { it.isNotEmpty() } ?: info.serviceName
        val name = attrs[TvCompanionProtocol.TXT_KEY_NAME]?.decodeToString()
            ?.let { TvCompanionProtocol.sanitizeDisplayName(it) } ?: info.serviceName
        val ver = attrs[TvCompanionProtocol.TXT_KEY_VER]?.decodeToString()?.toIntOrNull()
            ?: TvCompanionProtocol.PROTOCOL_VERSION
        val pairing = attrs[TvCompanionProtocol.TXT_KEY_PAIRING]?.decodeToString() == "1"
        val playing = attrs[TvCompanionProtocol.TXT_KEY_PLAYING]?.decodeToString() == "1"

        val device = CompanionDevice(
            deviceId = deviceId,
            displayName = name,
            host = host,
            port = port,
            protocolVersion = ver,
            acceptingPairing = pairing,
            isPlaying = playing,
            lastSeenEpochMs = clockMs(),
        )
        synchronized(lock) { serviceToDeviceId[info.serviceName] = deviceId }
        upsertDevice(device)
    }

    private fun upsertDevice(device: CompanionDevice) {
        _devices.update { list ->
            val updated = list.filterNot { it.deviceId == device.deviceId } + device
            disambiguateNames(updated).sortedBy { it.displayName.lowercase() }
        }
    }

    private fun disambiguateNames(list: List<CompanionDevice>): List<CompanionDevice> {
        val counts = list.groupingBy { it.displayName.lowercase() }.eachCount()
        return list.map { d ->
            if ((counts[d.displayName.lowercase()] ?: 0) > 1 && !d.displayName.contains("(")) {
                val suffix = d.deviceId.filter { it.isLetterOrDigit() }.takeLast(4).uppercase()
                d.copy(displayName = "${d.displayName} ($suffix)")
            } else {
                d
            }
        }
    }

    companion object {
        private const val TAG = "TvNsdDiscovery"
        const val STALE_AFTER_MS = 45_000L
    }
}
