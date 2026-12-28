package com.music.bitchord.data.innertube

import com.metrolist.innertubex.extraction.AudioQuality as InnerTubeXAudioQuality
import com.music.bitchord.data.innertube.potoken.PoTokenGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PremiumAudioPolicyTest {
    @Test
    fun loggedInHighQualityCanProbePremiumTier() {
        assertTrue(PremiumAudioPolicy.shouldProbe(true, true, Int.MAX_VALUE, false))
    }

    @Test
    fun neverTryPremiumForAnonymousOrLowerQualityOrUploads() {
        assertFalse(PremiumAudioPolicy.shouldProbe(false, true, Int.MAX_VALUE, false))
        assertFalse(PremiumAudioPolicy.shouldProbe(true, false, Int.MAX_VALUE, false))
        assertFalse(PremiumAudioPolicy.shouldProbe(true, true, 64, false))
        assertFalse(PremiumAudioPolicy.shouldProbe(true, true, Int.MAX_VALUE, true))
    }

    @Test
    fun standardOpusIsNotMislabelledAsPremium() {
        assertFalse(PremiumAudioPolicy.isPremiumTier(0))
        assertFalse(PremiumAudioPolicy.isPremiumTier(139))
        assertFalse(PremiumAudioPolicy.isPremiumTier(160))
        assertTrue(PremiumAudioPolicy.isPremiumTier(220))
        assertTrue(PremiumAudioPolicy.isPremiumTier(256))
    }

    @Test
    fun playerConfigUrlMatchesInnerTubeXAllowlist() {
        assertTrue(
            InnerTubeXResolver.PLAYER_CONFIG_URL.startsWith("https://raw.githubusercontent.com/MetrolistGroup/faraday/"),
        )
        assertTrue(InnerTubeXResolver.PLAYER_CONFIG_URL.endsWith("/player_configs.json"))
    }

    @Test
    fun poTokenSessionIdDecodingPreservesPlusAndDecodesPercentEscapes() {
        assertEquals("Cgtabc+def==", PoTokenGenerator.decodeSessionId("Cgtabc+def%3D%3D"))
        assertEquals("bad%ZZ", PoTokenGenerator.decodeSessionId("bad%ZZ"))
    }

    @Test
    fun downloadPremiumProbeFollowsSignInCeilingAndUploadRules() {
        assertTrue(PremiumAudioPolicy.shouldProbeForDownload(signedIn = true, maxKbps = Int.MAX_VALUE, isUserUpload = false))
        assertFalse(PremiumAudioPolicy.shouldProbeForDownload(signedIn = false, maxKbps = Int.MAX_VALUE, isUserUpload = false))
        assertFalse(PremiumAudioPolicy.shouldProbeForDownload(signedIn = true, maxKbps = 128, isUserUpload = false))
        assertFalse(PremiumAudioPolicy.shouldProbeForDownload(signedIn = true, maxKbps = Int.MAX_VALUE, isUserUpload = true))
    }

    @Test
    fun downloadContainerPolicyAcceptsPremiumM4aOnPrivateAndGuardsPublicMediaStore() {
        // Private storage: accepts Opus WebM always, and accepts M4A only for verified Premium streams.
        assertTrue(PremiumAudioPolicy.isAcceptedDownloadExtension("webm", requireM4a = false, isPremiumTier = false))
        assertTrue(PremiumAudioPolicy.isAcceptedDownloadExtension("webm", requireM4a = false, isPremiumTier = true))
        assertTrue(PremiumAudioPolicy.isAcceptedDownloadExtension("m4a", requireM4a = false, isPremiumTier = true))
        assertFalse(PremiumAudioPolicy.isAcceptedDownloadExtension("m4a", requireM4a = false, isPremiumTier = false))

        // Public Music folder (MediaStore): only M4A is accepted, even for Premium.
        assertTrue(PremiumAudioPolicy.isAcceptedDownloadExtension("m4a", requireM4a = true, isPremiumTier = false))
        assertTrue(PremiumAudioPolicy.isAcceptedDownloadExtension("m4a", requireM4a = true, isPremiumTier = true))
        assertFalse(PremiumAudioPolicy.isAcceptedDownloadExtension("webm", requireM4a = true, isPremiumTier = true))
    }

    @Test
    fun innerTubeXAudioQualityAndClientOverrideSelectPremiumM4aOnPublicStorage() {
        // Public Music (requireM4a = true) + Premium pins authenticated WEB_REMIX with MP4
        // so FormatSelectors picks 256 kbps AAC (itag 141) instead of Opus (itag 774) or logged-out VISIONOS.
        assertEquals(
            InnerTubeXAudioQuality.MP4,
            InnerTubeXResolver.selectAudioQuality(maxKbps = Int.MAX_VALUE, requireM4a = true, premiumHighQuality = true),
        )
        assertEquals(
            "WEB_REMIX",
            InnerTubeXResolver.selectPremiumClientOverride(requireM4a = true, premiumHighQuality = true, uploaded = false),
        )
        assertEquals(
            null,
            InnerTubeXResolver.selectPremiumClientOverride(requireM4a = true, premiumHighQuality = true, uploaded = true),
        )
        assertEquals(
            null,
            InnerTubeXResolver.selectPremiumClientOverride(
                requireM4a = true,
                premiumHighQuality = true,
                uploaded = false,
                excludedClients = setOf("WEB_REMIX__nopo"),
            ),
        )
        // Private storage + Premium uses AudioQuality.HIGH without pinning a client override.
        assertEquals(
            InnerTubeXAudioQuality.HIGH,
            InnerTubeXResolver.selectAudioQuality(maxKbps = Int.MAX_VALUE, requireM4a = false, premiumHighQuality = true),
        )
        assertEquals(
            null,
            InnerTubeXResolver.selectPremiumClientOverride(requireM4a = false, premiumHighQuality = true, uploaded = false),
        )
        // Non-Premium Public Music uses MP4 without override; non-Premium Private uses AUTO.
        assertEquals(
            InnerTubeXAudioQuality.MP4,
            InnerTubeXResolver.selectAudioQuality(maxKbps = Int.MAX_VALUE, requireM4a = true, premiumHighQuality = false),
        )
        assertEquals(
            null,
            InnerTubeXResolver.selectPremiumClientOverride(requireM4a = true, premiumHighQuality = false, uploaded = false),
        )
        assertEquals(
            InnerTubeXAudioQuality.AUTO,
            InnerTubeXResolver.selectAudioQuality(maxKbps = Int.MAX_VALUE, requireM4a = false, premiumHighQuality = false),
        )
    }
}
