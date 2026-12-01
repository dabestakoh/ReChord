package com.music.bitchord.playback.audio.bitperfect

import com.music.bitchord.data.settings.BitPerfectMode
import com.music.bitchord.playback.audio.bitperfect.route.RouteCandidate
import com.music.bitchord.playback.audio.bitperfect.route.SkipReason

/**
 * The names one DAC is saved under, in [write], and looked up under, in [read]:
 * its own name first, then names that may stand for another unit of its model.
 * A USB serial number is only readable with access to the DAC, so a DAC is also
 * known by its model.
 */
internal data class DacId(val read: List<String>, val write: List<String>) {
    companion object {
        const val ANON_PREFIX = "anon:"

        fun usb(model: String, serial: String): DacId {
            val shared = "usb:$model"
            // "anon" holds only what was saved while no serial was readable.
            val hidden = "$ANON_PREFIX$model"
            val own = if (serial.isEmpty()) hidden else "$shared:$serial"
            val other = if (serial.isEmpty()) shared else hidden
            return DacId(read = listOf(own, other), write = listOf(own, shared))
        }

        fun output(type: Int, product: String, address: String): DacId {
            val key = "out:$type|$product|$address"
            return DacId(listOf(key), listOf(key))
        }
    }
}

/**
 * A due lowering of the media volume. It is attempted once, as soon as media
 * targets the DAC, and never holds playback back: Android may ignore the request.
 */
internal class MediaCapRequest {
    enum class Outcome { NOT_DUE, NOT_TARGETED, LOWERED, REFUSED }

    @Volatile var pending = false
        private set

    private var refused: Any? = null

    /** A handback or a reset owes a request whatever happened before. */
    @Synchronized
    fun arm() {
        pending = true
    }

    /** Owed for a DAC never lowered, unless it already refused while attached. */
    @Synchronized
    fun armForNew(dac: Any) {
        if (dac != refused) pending = true
    }

    @Synchronized
    fun refusedBy(dac: Any) {
        refused = dac
    }

    /** The DAC has left. */
    @Synchronized
    fun clear() {
        pending = false
        refused = null
    }

    /** [lower] makes the one request and says whether the volume is now within the limit. */
    @Synchronized
    fun attempt(targetsDac: Boolean, lower: () -> Boolean): Outcome {
        if (!pending) return Outcome.NOT_DUE
        if (!targetsDac) return Outcome.NOT_TARGETED
        pending = false
        return if (runCatching(lower).getOrDefault(false)) Outcome.LOWERED else Outcome.REFUSED
    }
}

/**
 * What ReChord remembers about each DAC across connections and restarts: its
 * volume, the USB driver chosen for it, and the outputs known to fail on it.
 *
 * [stamp] names the app and Android build; failures learned under another one
 * are forgotten, since an update may have fixed them.
 */
internal class DacMemory(private val store: Store, private val stamp: String) {
    interface Store {
        fun get(key: String): String?
        fun put(key: String, value: String)
        fun clear()
    }

    /** A level that may belong to another unit of the model counts only up to [START_CAP]. */
    fun volume(id: DacId): Float? {
        fun level(name: String) = store.get("$VOLUME$name")?.toFloatOrNull()?.takeIf { it > 0f && it <= 1f }
        return level(id.read.first())
            ?: id.read.drop(1).firstNotNullOfOrNull(::level)?.coerceAtMost(START_CAP)
    }

    /**
     * Saves a level the listener set. Silence is never saved: a DAC comes back
     * at the last level that could be heard.
     */
    fun saveVolume(id: DacId, level: Float) {
        if (level > 0f && level <= 1f) save(id, VOLUME, level.toString())
    }

    /** Drops the level saved for [id], so that it starts at [START_CAP] again. */
    fun forgetVolume(id: DacId) = save(id, VOLUME, "")

    /** Whether this DAC's Android media volume has been lowered once. */
    fun mediaCapped(id: DacId): Boolean = store.get("$MEDIA${id.read.first()}") != null

    fun markMediaCapped(id: DacId) = id.write.forEach { store.put("$MEDIA$it", "1") }

    fun driver(id: DacId): BitPerfectMode? = first(id, DRIVER)?.let(::driverNamed)

    fun saveDriver(id: DacId, driver: BitPerfectMode) = save(id, DRIVER, driver.name)

    /** The driver for a DAC with no choice of its own. */
    var defaultDriver: BitPerfectMode?
        get() = store.get(DEFAULT_DRIVER)?.let(::driverNamed)
        set(value) {
            if (value != null) store.put(DEFAULT_DRIVER, value.name)
        }

    fun failure(id: DacId, candidate: RouteCandidate): SkipReason? {
        val prefix = signature(candidate) + "="
        val reason = failures(id).firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix) ?: return null
        return SkipReason.entries.firstOrNull { it.name == reason }
    }

    fun saveFailure(id: DacId, candidate: RouteCandidate, reason: SkipReason) {
        val signature = signature(candidate)
        val kept = failures(id).filterNot { it.startsWith("$signature=") }.takeLast(MAX_FAILURES - 1)
        save(id, FAILURES, (listOf(stamp) + kept + "$signature=${reason.name}").joinToString("\n"))
    }

    /** Silence played before music when this DAC opens in a new format. */
    fun leadInMs(id: DacId): Int =
        first(id, LEAD_IN)?.toIntOrNull()?.takeIf { it in LEAD_IN_CHOICES_MS } ?: DEFAULT_LEAD_IN_MS

    fun saveLeadInMs(id: DacId, millis: Int) = save(id, LEAD_IN, millis.toString())

    /** Whether this DAC is released between formats instead of being retuned. */
    fun reconnectsOnRateChange(id: DacId): Boolean = first(id, RATE) == RECONNECT

    fun saveReconnectOnRateChange(id: DacId, reconnect: Boolean) =
        save(id, RATE, if (reconnect) RECONNECT else KEEP)

    fun clear() = store.clear()

    private fun failures(id: DacId): List<String> {
        val lines = first(id, FAILURES)?.split('\n') ?: return emptyList()
        return if (lines.firstOrNull() == stamp) lines.drop(1) else emptyList()
    }

    private fun signature(candidate: RouteCandidate) = with(candidate) {
        "${driver.name}|$sampleRate|$channels|$bits|$convert"
    }

    private fun driverNamed(name: String) = BitPerfectMode.entries.firstOrNull { it.name == name }

    /**
     * A setting as last chosen. Without a serial number the model's name comes
     * first: every save writes it, while "anon" keeps what was saved before the
     * serial was readable and would otherwise override a newer choice.
     */
    private fun first(id: DacId, field: String): String? {
        val names = if (id.read.first().startsWith(DacId.ANON_PREFIX)) id.read.reversed() else id.read
        return names.firstNotNullOfOrNull { store.get("$field$it") }
    }

    private fun save(id: DacId, field: String, value: String) = id.write.forEach { store.put("$field$it", value) }

    companion object {
        /** Where a DAC starts when the listener has set no level for it, or setting theirs fails. */
        const val START_CAP = 0.4f

        /** The loudest Android's media volume is left when a USB DAC comes to it. */
        const val MEDIA_CAP = 0.6f

        /** Where a DAC starts: the listener's level, however loud or quiet, else [START_CAP]. */
        fun startLevel(saved: Float?): Float = saved ?: START_CAP

        /** Android's media volume step for [MEDIA_CAP]: [current], or lower. */
        fun mediaIndexCap(current: Int, max: Int): Int = minOf(current, (max * MEDIA_CAP).toInt())

        val LEAD_IN_CHOICES_MS = listOf(0, 500, 1_000, 2_000)
        const val DEFAULT_LEAD_IN_MS = 500

        private const val LEAD_IN = "lead:"
        private const val RATE = "rate:"
        private const val RECONNECT = "reconnect"
        private const val KEEP = "keep"
        private const val VOLUME = "vol:"
        private const val DRIVER = "drv:"
        private const val MEDIA = "media:"
        private const val FAILURES = "fail:"
        private const val DEFAULT_DRIVER = "default_driver"
        private const val MAX_FAILURES = 64
    }
}
