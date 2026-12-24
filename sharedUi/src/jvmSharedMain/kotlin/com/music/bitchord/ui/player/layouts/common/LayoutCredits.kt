package com.music.bitchord.ui.player.layouts.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.music.bitchord.data.model.Song
import com.music.bitchord.ui.player.ArtistCreditsMarquee
import com.music.bitchord.ui.player.LocalPlayerAccent
import com.music.bitchord.ui.player.MarqueeText
import com.music.bitchord.ui.player.PlaybackOriginCaption
import com.music.bitchord.ui.player.artistCredits
import com.music.bitchord.ui.player.opensPage

@Composable
internal fun LayoutCredits(
    song: Song,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String?, String) -> Unit,
) {
    Column {
        MarqueeText(
            text = song.title.orEmpty(),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = LocalPlayerAccent.current,
            enabled = true,
            modifier = Modifier.opensPage(song.albumId, onOpenAlbum),
        )
        ArtistCreditsMarquee(
            text = song.artist,
            credits = remember(song.artist, song.artists, song.artistId) {
                artistCredits(song.artist, song.artists, song.artistId)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = LocalPlayerAccent.current.copy(alpha = 0.74f),
            enabled = true,
            onOpenArtist = onOpenArtist,
        )
    }
}

/** Where the song is being played from, when there is somewhere to name. */
@Composable
internal fun PlaybackOrigin(args: LayoutPlayerArgs) {
    val origin = args.playbackOrigin ?: return
    PlaybackOriginCaption(origin, args.onOpenPlaybackOrigin, TextAlign.Start, PaddingValues(0.dp))
}
