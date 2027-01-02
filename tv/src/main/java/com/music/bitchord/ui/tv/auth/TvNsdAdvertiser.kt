package com.music.bitchord.ui.tv.auth

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.music.bitchord.data.companion.TvCompanionProtocol

/**
 * Publishes this ReChord TV on the local Wi-Fi network via Android NSD/mDNS
 * (`_rechord-tv._tcp.`).
 */
object TvNsdAdvertiser {
    private const val TAG = "TvNsdAdvertiser"

    private val lock = Any()
    private var nsdManager: NsdManager? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var registeredPort: Int = -1
    private var registeredDeviceId: String = ""
    private var registeredName: String = "ReChord TV"
    private var lastPairing: Boolean = false
    private var lastPlaying: Boolean = false

    fun register(
        context: Context,
        port: Int,
        deviceId: String,
        displayName: String,
        acceptingPairing: Boolean,
        isPlaying: Boolean,
    ) {
        if (port !in 1..65535 || deviceId.isBlank()) return
        synchronized(lock) {
            if (
                registrationListener != null &&
                registeredPort == port &&
                registeredDeviceId == deviceId &&
                registeredName == displayName &&
                lastPairing == acceptingPairing &&
                lastPlaying == isPlaying
            ) {
                return
            }
            unregisterLocked()
            val manager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
                ?: return
            val info = NsdServiceInfo().apply {
                serviceName = TvCompanionProtocol.buildNsdServiceName(deviceId)
                serviceType = TvCompanionProtocol.NSD_SERVICE_TYPE
                setPort(port)
                setAttribute(TvCompanionProtocol.TXT_KEY_ID, deviceId)
                setAttribute(
                    TvCompanionProtocol.TXT_KEY_NAME,
                    TvCompanionProtocol.sanitizeDisplayName(displayName),
                )
                setAttribute(
                    TvCompanionProtocol.TXT_KEY_VER,
                    TvCompanionProtocol.PROTOCOL_VERSION.toString(),
                )
                setAttribute(TvCompanionProtocol.TXT_KEY_PAIRING, if (acceptingPairing) "1" else "0")
                setAttribute(TvCompanionProtocol.TXT_KEY_PLAYING, if (isPlaying) "1" else "0")
            }
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                    Log.d(TAG, "Registered TV companion service: ${serviceInfo.serviceName}:$port")
                }

                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    Log.w(TAG, "NSD registration failed ($errorCode)")
                    synchronized(lock) {
                        if (registrationListener === this) registrationListener = null
                    }
                }

                override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                    Log.d(TAG, "Unregistered TV companion service")
                }

                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    Log.w(TAG, "NSD unregistration failed ($errorCode)")
                }
            }
            nsdManager = manager
            registrationListener = listener
            registeredPort = port
            registeredDeviceId = deviceId
            registeredName = displayName
            lastPairing = acceptingPairing
            lastPlaying = isPlaying
            runCatching {
                manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
            }.onFailure { err ->
                Log.w(TAG, "Failed to start NSD registration", err)
                registrationListener = null
            }
        }
    }

    fun updatePairing(context: Context, acceptingPairing: Boolean) {
        val (port, id, name, playing) = synchronized(lock) {
            if (registeredPort !in 1..65535 || registeredDeviceId.isBlank()) return
            if (lastPairing == acceptingPairing) return
            Quad(registeredPort, registeredDeviceId, registeredName, lastPlaying)
        }
        register(context, port, id, name, acceptingPairing, playing)
    }

    private data class Quad(val port: Int, val id: String, val name: String, val playing: Boolean)

    fun updateFlags(
        context: Context,
        acceptingPairing: Boolean,
        isPlaying: Boolean,
    ) {
        val (port, id, name) = synchronized(lock) {
            if (registeredPort !in 1..65535 || registeredDeviceId.isBlank()) return
            if (lastPairing == acceptingPairing && lastPlaying == isPlaying) return
            Triple(registeredPort, registeredDeviceId, registeredName)
        }
        register(context, port, id, name, acceptingPairing, isPlaying)
    }

    fun unregister() {
        synchronized(lock) {
            unregisterLocked()
            registeredPort = -1
        }
    }

    private fun unregisterLocked() {
        val manager = nsdManager
        val listener = registrationListener
        registrationListener = null
        if (manager != null && listener != null) {
            runCatching { manager.unregisterService(listener) }
        }
    }
}
