package com.music.bitchord.data.innertube

/**
 * Premium is a verified stream capability, not a boolean inferred from cookies.
 * Only a successfully probed, authenticated high-bitrate URL qualifies.
 * A signed-in account may still receive nothing beyond standard Opus.
 */
internal object PremiumAudioPolicy {
    const val MIN_PREMIUM_KBPS = 220

    fun shouldProbe(
        signedIn: Boolean,
        highQualitySelected: Boolean,
        maxKbps: Int,
        isUserUpload: Boolean,
    ): Boolean = signedIn && highQualitySelected && !isUserUpload && maxKbps >= MIN_PREMIUM_KBPS

    fun isPremiumTier(kbps: Int): Boolean = kbps >= MIN_PREMIUM_KBPS

    fun shouldProbeForDownload(
        signedIn: Boolean,
        maxKbps: Int,
        isUserUpload: Boolean,
    ): Boolean = signedIn && !isUserUpload && maxKbps >= MIN_PREMIUM_KBPS

    /**
     * Public Music folder (MediaStore) only accepts AAC-in-MP4 (.m4a).
     * App-private storage accepts Opus-in-WebM (.webm), and also accepts .m4a
     * when YouTube returns a verified Premium high-bitrate AAC stream.
     */
    fun isAcceptedDownloadExtension(
        extension: String,
        requireM4a: Boolean,
        isPremiumTier: Boolean,
    ): Boolean = when {
        requireM4a -> extension.equals("m4a", ignoreCase = true)
        isPremiumTier -> extension.equals("webm", ignoreCase = true) || extension.equals("m4a", ignoreCase = true)
        else -> extension.equals("webm", ignoreCase = true)
    }
}
