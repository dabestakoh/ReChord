package com.music.bitchord.widget

import com.music.bitchord.data.settings.TurntableMotion

/** What the vinyl widget may do with the launcher's frames right now. */
internal enum class WidgetMotion { SPIN, CHANGES_ONLY, STILL }

/** What the phone is like right now. Null is "could not be read", which counts against moving. */
internal data class MotionSignals(
    val reduceAnimation: Boolean,
    val animationsOff: Boolean,
    val lowRam: Boolean,
    val powerSave: Boolean?,
    val hot: Boolean?,
    val charging: Boolean?,
    val batteryPercent: Int?,
)

/**
 * A turning record keeps the launcher drawing for as long as the home screen is
 * showing, so it is a luxury: it stops first, and for every reason there is.
 */
internal object WidgetMotionPolicy {
    private const val LOW_BATTERY = 30

    /** Higher than [LOW_BATTERY], or a level sitting on the line would stop and start the record. */
    private const val RECOVERED_BATTERY = 35

    /** [wasSaving] is whether the battery was too low to spin at the last asking. */
    fun batteryLow(signals: MotionSignals, wasSaving: Boolean): Boolean {
        if (signals.charging == true) return false
        val percent = signals.batteryPercent ?: return true
        return if (wasSaving) percent <= RECOVERED_BATTERY else percent <= LOW_BATTERY
    }

    fun allowed(setting: TurntableMotion, signals: MotionSignals, batteryLow: Boolean): WidgetMotion = when {
        setting == TurntableMotion.OFF -> WidgetMotion.STILL
        signals.reduceAnimation || signals.animationsOff || signals.lowRam -> WidgetMotion.STILL
        signals.powerSave != false || signals.hot != false -> WidgetMotion.STILL
        setting == TurntableMotion.RECORD_CHANGES_ONLY || batteryLow -> WidgetMotion.CHANGES_ONLY
        else -> WidgetMotion.SPIN
    }
}
