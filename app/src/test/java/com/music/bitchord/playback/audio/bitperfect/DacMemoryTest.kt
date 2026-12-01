package com.music.bitchord.playback.audio.bitperfect

import com.music.bitchord.data.settings.BitPerfectMode
import com.music.bitchord.playback.audio.bitperfect.route.RouteCandidate
import com.music.bitchord.playback.audio.bitperfect.route.SkipReason
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DacMemoryTest {
    private class MapStore : DacMemory.Store {
        val values = HashMap<String, String>()
        override fun get(key: String) = values[key]
        override fun put(key: String, value: String) {
            values[key] = value
        }
        override fun clear() = values.clear()
    }

    private val store = MapStore()
    private val memory = DacMemory(store, stamp = "1")
    private val dac = DacId.usb("1:2:maker:dac", "A")
    private val candidate = RouteCandidate(BitPerfectDriver.DIRECT_PCM, "android:7", 96_000, 2, 24, false)

    @Test
    fun theListenersLevelComesFirstAndTheStartingLevelOtherwise() {
        assertEquals(0.4f, DacMemory.startLevel(null))
        assertEquals(0.25f, DacMemory.startLevel(0.25f))
        assertEquals(1f, DacMemory.startLevel(1f))
    }

    @Test
    fun aForgottenLevelGivesTheStartingLevelAgain() {
        memory.saveVolume(dac, 0.9f)
        memory.forgetVolume(dac)
        assertNull(memory.volume(dac))
    }

    @Test
    fun savedLevelReturnsAndSilenceIsNeverSaved() {
        assertNull(memory.volume(dac))
        memory.saveVolume(dac, 0.7f)
        memory.saveVolume(dac, 0f)
        assertEquals(0.7f, memory.volume(dac))
    }

    @Test
    fun anotherUnitsLevelNeverStartsAboveTheCap() {
        memory.saveVolume(dac, 0.9f)
        assertNull(memory.volume(DacId.usb("1:2:maker:dac", "B")))
        // Without the serial number this may be any unit of the model.
        assertEquals(0.4f, memory.volume(DacId.usb("1:2:maker:dac", "")))
        memory.saveVolume(DacId.usb("1:2:maker:dac", ""), 0.8f)
        assertEquals(0.4f, memory.volume(DacId.usb("1:2:maker:dac", "B")))
        assertEquals(0.9f, memory.volume(dac))
    }

    @Test
    fun whatWasSavedWithoutTheSerialIsFoundOnceItIsReadable() {
        memory.saveDriver(DacId.usb("1:2:maker:dac", ""), BitPerfectMode.USB_ANDROID)
        assertEquals(BitPerfectMode.USB_ANDROID, memory.driver(dac))
    }

    @Test
    fun aNewerChoiceWinsWhileTheSerialIsUnreadable() {
        val unread = DacId.usb("1:2:maker:dac", "")
        memory.saveDriver(unread, BitPerfectMode.USB_DIRECT)
        memory.saveLeadInMs(unread, 2_000)
        memory.saveReconnectOnRateChange(unread, true)
        memory.saveDriver(dac, BitPerfectMode.USB_ANDROID)
        memory.saveLeadInMs(dac, 0)
        memory.saveReconnectOnRateChange(dac, false)
        assertEquals(BitPerfectMode.USB_ANDROID, memory.driver(unread))
        assertEquals(0, memory.leadInMs(unread))
        assertEquals(false, memory.reconnectsOnRateChange(unread))
    }

    @Test
    fun failuresAreForgottenAfterAnUpdateAndOnReset() {
        memory.saveFailure(dac, candidate, SkipReason.STALLED)
        // The attachment name changes on every replug and is not part of the memory.
        assertEquals(SkipReason.STALLED, memory.failure(dac, candidate.copy(attachment = "android:9")))
        assertNull(memory.failure(dac, candidate.copy(bits = 32)))
        assertNull(DacMemory(store, stamp = "2").failure(dac, candidate))
        memory.saveVolume(dac, 0.8f)
        memory.clear()
        assertNull(memory.failure(dac, candidate))
        assertNull(memory.volume(dac))
    }

    @Test
    fun leadInDefaultsToHalfASecondAndIsForgottenOnReset() {
        assertEquals(500, memory.leadInMs(dac))
        memory.saveLeadInMs(dac, 0)
        assertEquals(0, memory.leadInMs(dac))
        memory.saveLeadInMs(dac, 2_000)
        assertEquals(2_000, memory.leadInMs(dac))
        memory.clear()
        assertEquals(500, memory.leadInMs(dac))
    }

    @Test
    fun aDacIsKeptBetweenRatesUnlessReconnectWasChosen() {
        assertEquals(false, memory.reconnectsOnRateChange(dac))
        memory.saveReconnectOnRateChange(dac, true)
        assertEquals(true, memory.reconnectsOnRateChange(dac))
        memory.saveReconnectOnRateChange(dac, false)
        assertEquals(false, memory.reconnectsOnRateChange(dac))
        memory.saveReconnectOnRateChange(dac, true)
        memory.clear()
        assertEquals(false, memory.reconnectsOnRateChange(dac))
    }

    @Test
    fun theMediaVolumeIsRememberedPerDacApartFromTheVolume() {
        assertNull(memory.mediaVolume(dac))
        memory.saveMediaVolume(dac, 1f)
        memory.saveMediaVolume(dac, 0f)
        assertEquals(1f, memory.mediaVolume(dac))
        assertNull(memory.volume(dac))
        assertNull(memory.mediaVolume(DacId.usb("3:4:maker:other", "A")))
        // Without the serial number the latest choice for the model stands.
        memory.saveMediaVolume(DacId.usb("1:2:maker:dac", ""), 0.25f)
        memory.saveMediaVolume(dac, 0.8f)
        assertEquals(0.8f, memory.mediaVolume(DacId.usb("1:2:maker:dac", "")))
        memory.clear()
        assertNull(memory.mediaVolume(dac))
        assertEquals(90, DacMemory.mediaIndex(DacMemory.MEDIA_DEFAULT, 150))
        assertEquals(9, DacMemory.mediaIndex(DacMemory.MEDIA_DEFAULT, 15))
        assertEquals(113, DacMemory.mediaIndex(113f / 150f, 150))
    }

    @Test
    fun softwareGainScalesIntegerSamplesAndKeepsFullScaleExact() {
        assertEquals(1.0, BitPerfectPcm.softwareGain(1f), 0.0)
        assertEquals(0.0, BitPerfectPcm.softwareGain(0f), 0.0)
        // -1000 and 1000 as little-endian 16-bit, halved in place.
        val pcm = ByteBuffer.wrap(byteArrayOf(0x18, 0xfc.toByte(), 0xe8.toByte(), 0x03))
        BitPerfectPcm.applyGain(pcm, 0, pcm, 0, 4, outputBits = 16, validBits = 16, gain = 0.5)
        assertArrayEquals(byteArrayOf(0x0c, 0xfe.toByte(), 0xf4.toByte(), 0x01), pcm.array())
    }
}
