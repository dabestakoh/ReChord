package com.music.bitchord.playback.diagnostics

import androidx.media3.common.MediaItem
import com.music.bitchord.download.Downloads
import com.music.bitchord.playback.EXTRA_LOCAL_PATH
import com.music.bitchord.playback.EXTRA_LOCAL_URI

/** Where a queued track is read from. */
internal object TrackOrigin {
    fun isLocalPlayback(mediaId: String, mediaItem: MediaItem?): Boolean {
        if (mediaId.startsWith("content://") || mediaId.startsWith("file://") || mediaId.startsWith("/")) {
            return true
        }
        val uri = mediaItem?.localConfiguration?.uri
        if (uri != null && (uri.scheme == "file" || uri.scheme == "content")) {
            return true
        }
        val requestUri = mediaItem?.requestMetadata?.mediaUri
        if (requestUri != null && (requestUri.scheme == "file" || requestUri.scheme == "content")) {
            return true
        }
        val extras = mediaItem?.mediaMetadata?.extras
        val localUri = extras?.getString(EXTRA_LOCAL_URI)
        if (!localUri.isNullOrBlank() && (localUri.startsWith("content://") || localUri.startsWith("file://"))) {
            return true
        }
        val localPath = extras?.getString(EXTRA_LOCAL_PATH)
        if (!localPath.isNullOrBlank()) {
            return true
        }
        if (Downloads.verifiedSavedUri(mediaId) != null) {
            return true
        }
        return false
    }

    fun isRemoteDirectFile(mediaId: String, mediaItem: MediaItem?): Boolean {
        if (mediaId.startsWith("smb:") || mediaId.startsWith("webdav:") || mediaId.startsWith("jellyfin:")) {
            return true
        }
        val uri = mediaItem?.localConfiguration?.uri
        if (uri?.scheme.equals("smb", ignoreCase = true)) {
            return true
        }
        val requestUri = mediaItem?.requestMetadata?.mediaUri
        if (requestUri?.scheme.equals("smb", ignoreCase = true)) {
            return true
        }
        val extraUri = mediaItem?.mediaMetadata?.extras?.getString(EXTRA_LOCAL_URI)
        if (!extraUri.isNullOrBlank() && extraUri.startsWith("smb://", ignoreCase = true)) {
            return true
        }
        return false
    }

    /** One fixed word for the log, never the address itself. */
    fun kind(mediaId: String, mediaItem: MediaItem?): String = when {
        isLocalPlayback(mediaId, mediaItem) -> "local file"
        mediaId.startsWith("webdav:") -> "WebDAV"
        mediaId.startsWith("jellyfin:") -> "Jellyfin"
        isRemoteDirectFile(mediaId, mediaItem) -> "SMB"
        else -> "online"
    }
}
