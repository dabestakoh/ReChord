package com.music.bitchord.data.settings

import com.music.bitchord.data.jellyfin.updateFromUrl
import com.music.bitchord.data.subsonic.updateFromUrl as updateSubsonicFromUrl
import com.music.bitchord.data.webdav.update
import com.music.bitchord.ui.components.VideoThumbnails
import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import androidx.media3.common.Player
import com.music.bitchord.BuildConfig
import com.music.bitchord.auth.AuthStore
import com.music.bitchord.data.local.FavoriteLocalArtist
import com.music.bitchord.data.SecureDns
import com.music.bitchord.data.SecureDnsMode
import com.music.bitchord.data.local.parseFavoriteLocalArtists
import com.music.bitchord.data.local.serializeFavoriteLocalArtists
import com.music.bitchord.data.local.toggleFavoriteLocalArtistList
import com.music.bitchord.data.scrobbling.ScrobbleRetry
import com.music.bitchord.data.canvas.SpotifyToken
import com.music.bitchord.data.innertube.StreamResolver
import com.music.bitchord.data.lyrics.LyricsSource
import com.music.bitchord.data.sources.SourceKind
import com.music.bitchord.download.DownloadPathTemplate
import com.music.bitchord.playback.AutoMixVisualFeed
import com.music.bitchord.playback.EqLayout
import com.music.bitchord.playback.EqualizerPreset
import com.music.bitchord.ui.player.automix.AutoMixArtworkPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File


/**
 * App settings, backed by SharedPreferences and exposed as flows.
 *
 * PlaybackService runs in the same process as the UI, so it observes these
 * same flows and applies changes to the live ExoPlayer instance immediately —
 * no restart, no rebinding.
 */
object AppSettings {

    internal lateinit var prefs: SharedPreferences

    /** Application context set during [init] for background worker scheduling/cancellation. */
    @Volatile
    internal var appContext: Context? = null

    /** Only for the Discord, WebDAV and SMB secrets — everything else on here is plain prefs. */
    internal lateinit var authStore: AuthStore

    /**
     * Quality ceilings, one per kind of connection — the point of the split is
     * that Wi-Fi can stay on Lossless while mobile data is capped. Both
     * default to Lossless; the mobile plan is the user's to budget, not ours
     * to assume.
     */
    val audioQualityWifi = MutableStateFlow(AudioQuality.LOSSLESS)
    val audioQualityCellular = MutableStateFlow(AudioQuality.LOSSLESS)

    /** Allowed duration difference when replacing a playing stream with one from a source. */
    val upgradeLengthSlackSeconds = MutableStateFlow(DEFAULT_UPGRADE_LENGTH_SLACK_SECONDS)

    /**
     * What a saved file should be, answered on its own terms.
     *
     * Kept apart from the two ceilings above on purpose. Those are about what
     * this minute's connection costs, and a download outlives the minute it was
     * started in — capping a permanent file at whichever network happened to be
     * in hand bakes a temporary decision into a lasting artefact, and the
     * reverse (a High ceiling on Wi-Fi implying 35MB FLACs of everything) is
     * just as wrong in the other direction.
     *
     * Data spend on a download is [wifiOnlyDownloads]' problem, not this
     * setting's, which is what lets this one be purely about the file.
     *
     * Defaults to [DownloadQuality.LOSSLESS] because that is what the download
     * path already did on an uncapped connection, and [migrateDownloadQuality]
     * keeps it that way for the people it didn't.
     */
    val downloadQuality = MutableStateFlow(DownloadQuality.LOSSLESS)

    /**
     * Refuse to start a download while the connection charges for data.
     *
     * Metered rather than literally-Wi-Fi, the same test [effectiveAudioQuality]
     * makes, because the thing worth protecting is the bill and not the radio: a
     * tethered hotspot is Wi-Fi that costs money, and an unmetered home
     * connection is worth using whether or not it arrives over Wi-Fi.
     *
     * On by default, and that is a deliberate change of behaviour for anyone
     * updating. [downloadQuality] defaulting to Lossless means a tap that used
     * to spend four megabytes of mobile data can now spend thirty-five, and of
     * the two ways to get that wrong — silently overspending a data plan, or
     * refusing with a sentence naming the switch that would allow it — only the
     * second is recoverable by the person it happens to.
     */
    val wifiOnlyDownloads = MutableStateFlow(true)

    /**
     * Where new downloads are stored: Music/ReChord (default), a user-picked
     * SAF folder, or app-private storage. Offline HLS/DASH packages always stay
     * private regardless of this setting.
     */
    val downloadSaveMode = MutableStateFlow(DownloadSaveMode.MUSIC)

    /** Persisted SAF tree URI when [downloadSaveMode] is [DownloadSaveMode.CUSTOM]. */
    val downloadFolderUri = MutableStateFlow<String?>(null)

    /** Path template for single songs, albums, and artist downloads. */
    val downloadTemplate = MutableStateFlow(DownloadPathTemplate.DEFAULT_TEMPLATE)

    /** Path template for playlist downloads. */
    val downloadPlaylistTemplate = MutableStateFlow(DownloadPathTemplate.DEFAULT_PLAYLIST_TEMPLATE)

    /** Whether downloads go to visible user storage (Music/ReChord or custom folder). */
    val downloadsUseVisibleStorage: Boolean
        get() = downloadSaveMode.value != DownloadSaveMode.PRIVATE

    /**
     * Legacy compatibility mirror of [downloadsUseVisibleStorage].
     * Kept in sync so existing callers and tests keep working.
     */
    val exportDownloads = MutableStateFlow(true)

    /**
     * Check the playlists downloaded whole for newly added songs and download
     * them, in the background. Off by default: it spends data and storage
     * without being asked each time. See [com.music.bitchord.download.PlaylistSync].
     */
    val syncDownloadedPlaylists = MutableStateFlow(false)

    /**
     * Keep every liked song downloaded: the account's Liked Music is fetched
     * whole once, then each new like follows it. Off by default for the same
     * reason as [syncDownloadedPlaylists], which does the work for it — see
     * [com.music.bitchord.download.PlaylistSync].
     */
    val downloadLikedSongs = MutableStateFlow(false)

    /** Whether the active network charges for data. `null` while offline. */
    val meteredConnection = MutableStateFlow<Boolean?>(null)

    // `losslessAudio` used to live here, behind a "Prefer lossless" switch on
    // the Sources screen. It is gone: sources are asked for their best and each
    // degrades on its own terms, so the switch's only real effect was to ask a
    // module for a worse file than it was holding. See
    // [SourceResolver.requestForNow][com.music.bitchord.data.sources.SourceResolver.requestForNow],
    // which now reads [effectiveAudioQuality] and nothing else.

    val crossfadeSeconds = MutableStateFlow(0)
    /** Smooth volume fade duration (ms) for play, pause, next, and previous (0 = off, 100..1000 ms). */
    val playbackFadeMs = MutableStateFlow(0)

    /**
     * Lets Automix's analyzer decide the transition's timing and length
     * from each track's tempo, energy and structure, replacing the fixed
     * [crossfadeSeconds] window rather than needing it set to anything first
     * — [crossfadeSeconds] only matters here as a fallback while a pair is
     * still being analysed. Off by default: analysis costs a background
     * decode per track.
     *
     * See [com.music.bitchord.playback.smart.TransitionPlanner].
     */
    val smartFadeEnabled = MutableStateFlow(false)
    internal val _autoMixArtwork = MutableStateFlow(AutoMixArtworkPreferences())
    val autoMixArtwork = _autoMixArtwork.asStateFlow()
    val sleepTimerFadeOut = MutableStateFlow(true)

    /** The CPU budget used by Beat This! and vocal analysis for Automix. */
    val automixPerformanceMode = MutableStateFlow(AutomixPerformanceMode.BALANCED)
    /** User-selected AutoMix transition style preset. */
    val automixStylePreset = MutableStateFlow(AutomixStylePreset.AUTO)
    /** Attenuation-only RMS loudness matching during AutoMix transitions. */
    val automixLoudnessMatch = MutableStateFlow(true)
    /** Whether AutoMix respects musical key compatibility during transitions. */
    val automixHarmonicAware = MutableStateFlow(true)
    /** Show the live "Mixing" badge in the player while an AutoMix blend is active. */
    val automixLiveBadge = MutableStateFlow(true)
    /** Opt-in BPM & musical key ordering for non-album queues. */
    val automixSmartQueueOrder = MutableStateFlow(false)
    val skipSilence = MutableStateFlow(false)

    /** Requested PCM representation at the Android AudioTrack boundary. */
    val outputPcmMode = MutableStateFlow(OutputPcmMode.AUTO)

    /**
     * Android 14+ defaults to Android USB bit-perfect; Android 13 and below
     * (most DAPs) default to Direct USB. Both active modes also automatically
     * engage the built-in Hi-Res DAC on wired/DAP outputs when no USB DAC is routed.
     */
    internal fun defaultBitPerfectMode(): BitPerfectMode =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) BitPerfectMode.USB_ANDROID
        else BitPerfectMode.USB_DIRECT

    internal fun compatibleBitPerfectMode(mode: BitPerfectMode): BitPerfectMode = when {
        mode == BitPerfectMode.DAP_EXCLUSIVE -> defaultBitPerfectMode()
        mode == BitPerfectMode.USB_ANDROID &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> BitPerfectMode.USB_DIRECT
        else -> mode
    }

    /** Unprocessed output to a DAC; see [BitPerfectMode]. */
    val bitPerfectMode = MutableStateFlow(defaultBitPerfectMode())

    /** Preferred driver for wired / DAP built-in headphone jacks. */
    val wiredHiResDriver = MutableStateFlow(WiredHiResDriver.AUTO)

    /** Device-local override for built-in headphone jack vs phone speaker detection. */
    val builtInDacMode = MutableStateFlow(BuiltInDacMode.AUTO)

    /** Remembers the user's chosen USB driver across Bit-Perfect Off/On toggles. */
    val usbBitPerfectDriver = MutableStateFlow(defaultBitPerfectMode())

    /**
     * Lets direct USB play to a DAC with no volume control BitChord can set:
     * full scale, with the DAC's own knob (if any) the only volume. Off by
     * default; enable explicitly only when the listener accepts the risk.
     */
    val usbSoftwareVolume = MutableStateFlow(false)
    val usbAllowFixedVolume = MutableStateFlow(false)

    /**
     * Lets the exclusive output convert a track its DAC can't take as it is, to
     * the DAC's highest format. Off, such a track goes to normal output and no
     * sample on the exclusive path is ever changed.
     */
    val convertForLimitedDac = MutableStateFlow(true)
    val usbDsdMode = MutableStateFlow(UsbDsdMode.AUTO)
    val usbCompatibilityMode = MutableStateFlow(UsbCompatibilityMode.STANDARD)
    val usbStrictClockVerification = MutableStateFlow(false)
    val usbBufferProfile = MutableStateFlow(UsbBufferProfile.BALANCED)

    /**
     * YouTube's normalization gain, when available. Off by default to preserve
     * decoded PCM for listeners preferring bit-perfect playback. The user can
     * enable normalization explicitly; exclusive output bypasses DSP regardless.
     */
    val loudnessNormalization = MutableStateFlow(false)

    /** Skip loudness normalization while the active output is the phone's own speaker. */
    val loudnessOffOnSpeaker = MutableStateFlow(true)
    val replayGainMode = MutableStateFlow(ReplayGainMode.OFF)
    val replayGainPreampDb = MutableStateFlow(0f)
    val replayGainPreventClipping = MutableStateFlow(true)

    /**
     * Whether a source offering a Dolby Atmos rendition is allowed to serve it.
     *
     * On by default: where the device can decode it, Atmos is the premium
     * rendition the catalogue holds and the one most people are paying a
     * subscription for.
     *
     * Off is a real preference and not just a safety valve. Atmos is E-AC-3,
     * which is *lossy* — a track with an Atmos master is frequently also held
     * as a FLAC, and someone listening on wired headphones may well prefer the
     * bit-exact stereo copy to a spatial mix their output can't render. Turning
     * this off is how they say so; see
     * [ModuleSource.unplayable][com.music.bitchord.data.sources.ModuleSource],
     * which is where the refusal is applied.
     *
     * Independent of whether the device *can* decode it — that question is
     * [DeviceCodecs.playsDolbyAtmos][com.music.bitchord.data.sources.DeviceCodecs],
     * and the two are deliberately not folded together: this one is the
     * listener's answer, is persisted, and must survive being read on a phone
     * that cannot honour it (a restored backup, a swapped device) without
     * quietly rewriting itself.
     */
    /**
     * Request Dolby Atmos renditions when available: skips platform E-AC-3 decoder
     * gating, overrides Bit-Perfect USB mode so Atmos plays through Android's
     * mixer/spatializer, and asks add-ons for Atmos renditions.
     */
    val dolbyAtmos = MutableStateFlow(false)

    /** Resolve addons before playback; prepare only the current and next queued tracks. */
    val directSourceStream = MutableStateFlow(true)

    /** Opt-in seamless mid-track rendition handoff; disabled for existing installs. */
    val seamlessQualityUpgrade = MutableStateFlow(false)


    /**
     * Widens stereo output via [com.music.bitchord.playback.SpatialAudioProcessor],
     * a stereo widening + cross-feed effect running inside ExoPlayer's own
     * pipeline. Not true object-based spatial audio — YouTube only ever hands
     * us a stereo stream, so there's no Atmos-style source to render.
     */
    val spatialAudio = MutableStateFlow(false)

    /**
     * The app's own equaliser, master switch.
     *
     * Separate from the system equaliser row beside it, which is still there and
     * still opens the device's panel. The two stack rather than compete — this
     * one runs inside ExoPlayer before the sink, that one hangs off the audio
     * session after it — so someone who prefers their OEM's can leave this off
     * and lose nothing.
     */
    val equalizerEnabled = MutableStateFlow(false)

    /** Which tab is driving it. */
    val equalizerMode = MutableStateFlow(EqualizerMode.DYNAMIC)

    /** Tone pad, horizontal: warm at -5, bright at +5. */
    val equalizerToneX = MutableStateFlow(0)

    /** Tone pad, vertical: scooped at -5, mid-forward at +5. */
    val equalizerToneY = MutableStateFlow(0)

    /** Tone pad bandwidth: Broad when false, Focused when true. */
    val equalizerFocused = MutableStateFlow(false)

    /** Left/right trim, -1 hard left to +1 hard right. Applies to both tabs. */
    val equalizerBalance = MutableStateFlow(0f)

    /** The manual tab's twelve gains, in decibels, low to high. */
    val equalizerBands = MutableStateFlow(EqualizerPreset.FLAT.bands)

    /** Manual preamp trim, -12 dB to +12 dB. */
    val equalizerPreampDb = MutableStateFlow(0f)

    /** Whether automatic boost headroom compensation is added on top of [equalizerPreampDb]. */
    val equalizerAutoPreamp = MutableStateFlow(true)

    /** Whether the EQ peak limiter protects against clipping past 0 dBFS. */
    val equalizerLimiter = MutableStateFlow(true)

    /** User-saved custom equalizer presets (bands + preamp). */
    val equalizerCustomPresets = MutableStateFlow<List<com.music.bitchord.playback.CustomEqualizerPreset>>(emptyList())

    /** Imported parametric EQ profiles (AutoEQ / Equalizer APO / Poweramp). */
    val equalizerPeqProfiles = MutableStateFlow<List<com.music.bitchord.playback.PeqProfile>>(emptyList())

    /** Active parametric EQ profile ID when [equalizerMode] is [EqualizerMode.PARAMETRIC]. */
    val equalizerActivePeqId = MutableStateFlow<String?>(null)

    /** Automatically switch parametric EQ when a bound Bluetooth, USB, wired, or speaker route connects. */
    val equalizerAutoSwitchByDevice = MutableStateFlow(true)

    /** Saved per-device AutoEQ / PEQ profile assignments keyed by stable `(routeKind, deviceName)`. */
    val equalizerDeviceProfiles = MutableStateFlow<List<DeviceEqBinding>>(emptyList())

    /**
     * Which preset the bands currently are, or [EqualizerPreset.CUSTOM].
     *
     * Derived from [equalizerBands] rather than independent of it — see
     * [setEqualizerBands] — so a slider dragged back to where a preset left it
     * makes the row say that preset's name again instead of "Custom" forever.
     */
    val equalizerPreset = MutableStateFlow(EqualizerPreset.FLAT)

    val playbackSpeed = MutableStateFlow(1.0f)
    val playbackPitchSemitones = MutableStateFlow(0f)
    val concertTuning = MutableStateFlow(com.music.bitchord.playback.ConcertTuning.STANDARD_440)
    val themeMode = MutableStateFlow(ThemeMode.DARK)
    val accentStyle = MutableStateFlow(AccentStyle.RECHORD)
    val appBackdropStyle = MutableStateFlow(AppBackdropStyle.AMBIENT_MESH)
    val appFont = MutableStateFlow(AppFont.DEFAULT)

    /** Keep playing similar music once the queue runs out. */
    val autoplay = MutableStateFlow(true)

    /** Hide AI-generated YouTube songs from Home, Search, and Radio/AutoPlay. */
    val filterAiMusic = MutableStateFlow(false)

    /** Personal "Not AI" allowlist keys (`@handle`, `UC...` channel ID, or `video:<id>`). */
    val aiFilterAllowlist = MutableStateFlow<Set<String>>(emptySet())

    /** Autoplay balance: Familiar (closer to known artists/tracks) vs Discovery (fresh relevant tracks). */
    val autoplayMode = MutableStateFlow(com.music.bitchord.data.model.AutoplayMode.FAMILIAR)

    /** Whether the queue is held in shuffled order (Mix button). */
    val shuffleEnabled = MutableStateFlow(false)

    /**
     * Whether the Play button on an album or playlist turns shuffle off so the
     * release plays in order. Off by default: shuffle stays as the listener left it.
     */
    val playResetsShuffle = MutableStateFlow(false)

    /**
     * When an album finishes (with Repeat Off), automatically queue the next album
     * (local library order or online artist discography) before falling back to Autoplay.
     */
    val continueNextAlbum = MutableStateFlow(false)

    /** Repeat mode for the player — Off, All, or One. */
    val repeatMode = MutableStateFlow(Player.REPEAT_MODE_OFF)

    /** Put the playing track's codec, bitrate and sample rate on the player. */
    val showNerdStats = MutableStateFlow(false)

    /** Built-in DNS-over-HTTPS resolver mode (Off = system DNS). */
    val secureDnsMode = MutableStateFlow(SecureDnsMode.OFF)

    /** User-configured custom DNS-over-HTTPS endpoint URL (`https://...`). */
    val secureDnsCustomUrl = MutableStateFlow("")

    /**
     * The "Best Part" button on the player's artwork, which skips to the part of
     * the song listeners replay most. On unless turned off.
     */
    val showBestPart = MutableStateFlow(false)

    /** Show the output / Listen Together pill under the player's transport. */
    val showListenTogetherButton = MutableStateFlow(false)

    /** Freezes the main player's mesh gradient instead of letting it drift/crossfade. */
    val reduceAnimation = MutableStateFlow(false)

    /** Keeps the display awake on Now Playing or across the entire app while foregrounded. */
    val keepScreenOn = MutableStateFlow(KeepScreenOnMode.OFF)

    /**
     * Whether the welcome pages (party name, then YouTube sign-in) have been
     * through. Absent rather than true for anyone updating from a build that
     * had no onboarding, so they get it once too — they have no party name yet.
     */
    val onboardingComplete = MutableStateFlow(false)

    /** Requests a sustained high-refresh UI. Off keeps Android's automatic policy. */
    val highPerformanceMode = MutableStateFlow(false)

    /** Preferred UI refresh rate while [highPerformanceMode] is enabled. */
    val performanceRefreshRate = MutableStateFlow(DEFAULT_PERFORMANCE_REFRESH_RATE)

    /** Stop playback when the app is swiped away from the recent apps screen. */
    val stopOnTaskRemoved = MutableStateFlow(true)

    /** Keep playing without requesting or yielding Android audio focus to other apps. */
    val playAlongsideOtherApps = MutableStateFlow(false)

    /** Hides the volume slider on the main player, leaving the rest of the layout to reflow. */
    val hideVolumeBar = MutableStateFlow(false)
    val hideVinylVolumeBar = MutableStateFlow(false)
    val hidePosterVolumeBar = MutableStateFlow(false)
    val hideTapeDeckVolumeBar = MutableStateFlow(false)
    val hideSpeakerVolumeBar = MutableStateFlow(false)
    val hideSpectrumVolumeBar = MutableStateFlow(false)
    val posterVisualizer = MutableStateFlow(false)
    val posterInteractiveLyrics = MutableStateFlow(true)
    val posterWordZoom = MutableStateFlow(true)
    val posterAnimatedArtwork = MutableStateFlow(true)
    val vinylLandscapeFullDisc = MutableStateFlow(false)
    val tapeDeckWholeReels = MutableStateFlow(true)
    val tapeDeckReelsLevel = MutableStateFlow(false)
    /** Per-song lyrics timing offsets in milliseconds, keyed by song videoId. */
    val perSongLyricsOffsets = MutableStateFlow<Map<String, Int>>(emptyMap())

    /** Hides the device status bar (clock, battery, notifications) while the main player is open. */
    val hideStatusBarInPlayer = MutableStateFlow(false)

    /** Hides the "Playing from" / "Played by" caption at the top of the main player. */
    val hideSongStatus = MutableStateFlow(false)

    /** Hides the lyrics preview strip on the main and mini player screens. */
    val hideLyricsPreview = MutableStateFlow(false)

    /** Draws the BitChord mark at the top of a shared lyrics card. */
    val lyricsCardLogo = MutableStateFlow(true)

    val showQueueHistory = MutableStateFlow(false)

    /** Swiping a song row plays it next instead of adding it to the end of the queue. */
    val swipeToPlayNext = MutableStateFlow(false)

    /** Once a song has been suggested or played this session, AutoPlay won't offer it again. */
    val dontRepeatSuggestions = MutableStateFlow(false)

    /** Music videos play as their audio version — see [com.music.bitchord.playback.MusicOnlyPlayback]. */
    val preferMusicOnly = MutableStateFlow(false)

    /** Home's Recents shelf. */
    val hideRecents = MutableStateFlow(false)

    /** Music videos come off the Home feed, along with any shelf left with nothing else on it. */
    val hideHomeVideos = MutableStateFlow(false)

    /** Home's Top Picks for You shelf. */
    val hideTopPicks = MutableStateFlow(false)
    val homeSectionOverrides = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    /** Persisted labels ONLY for explicitly hidden dynamic YouTube Music shelves (never grows unboundedly). */
    val homeShelfCatalog = MutableStateFlow<Map<String, String>>(emptyMap())
    /** In-memory extra YouTube Music shelves seen in the current session (never written to disk). */
    val liveHomeShelves = MutableStateFlow<Map<String, String>>(emptyMap())
    /** User-configured order of Home page sections (normalized against [com.music.bitchord.data.model.HomeSections.DEFAULT_ORDER]). */
    val homeSectionOrder = MutableStateFlow(com.music.bitchord.data.model.HomeSections.DEFAULT_ORDER)

    /** Home's Find Your Mood shelf. Explore's moods are a page the listener opened, so they stay. */
    val hideHomeMoods = MutableStateFlow(false)

    /** Music videos are square wherever they show — see [com.music.bitchord.ui.components.VideoThumbnails]. */
    val squareVideoThumbnails = MutableStateFlow(false)

    /** Remembered Now Playing video container aspect ratio: true = square crop, false = original video aspect. */
    val videoSquareAspect = MutableStateFlow(false)

    /** Analyzes audio waveform/envelope to align matching playback moment between versions. */
    val smartVersionAlignment = MutableStateFlow(true)

    /** Drops haze blur (status bar, mini player, bottom fade, lyrics focus) for a solid-fill look. */
    val reduceDynamicBlur = MutableStateFlow(false)

    /**
     * Draws the player's glyphs and text, and the dark menus' rows, in plain white
     * over what is behind them instead of blending the artwork's colour into them.
     */
    val disableBlendEffects = MutableStateFlow(false)

    /** Real backdrop-sampled glass (blur, lens refraction) on the floating nav bar, Android 12+ only. */
    val liquidGlass = MutableStateFlow(false)

    /**
     * Frosts the glass instead of refracting it, for phones the lens shader is too
     * much for: the bar's rim, shadow, tint and motion all stay. A Liquid Glass
     * option, honoured only while [liquidGlass] is on.
     */
    val glassPerformance = MutableStateFlow(false)

    /**
     * Blurs what scrolls under the status bar and the top controls, easing out
     * just below them, instead of fading it to the page colour. A Liquid Glass
     * option, honoured only while [liquidGlass] is on. Off by default: it costs
     * frames. Reduce dynamic blur overrides it.
     */
    val progressiveBlur = MutableStateFlow(false)

    /** Blurs unfocused lyric lines, keeping the active line sharp. */
    val lyricsBlur = MutableStateFlow(true)

    /** Shadows under covers, bars, menus and the player's records, reels and speaker. */
    val graphicsShadows = MutableStateFlow(true)

    /** Fine grooves, grain and full-size record and tape textures, rather than lighter ones. */
    val detailedTextures = MutableStateFlow(true)

    /** The most frames a second that continuous player animations draw. */
    val motionFrameRate = MutableStateFlow(MotionFrameRate.DISPLAY)

    /** Animated zero-blur aurora mesh backdrop in Now Playing. */
    val auroraBackdrop = MutableStateFlow(true)

    /** Ambient top cover-art glow on Home/Library and tint inside the MiniPlayer. */
    val ambientChrome = MutableStateFlow(true)

    /** Artwork-tinted shadows and subtle tactile depth on album covers and cards. */
    val coloredShadows = MutableStateFlow(true)

    /** Live audio-reactive spectrum visualizer in Now Playing. */
    val audioVisualizer = MutableStateFlow(true)

    /** Positive values delay synced lyrics; negative values bring them forward. */
    val lyricsOffsetMs = MutableStateFlow(0)

    /**
     * Which language the lyrics translate button translates *into*.
     *
     * Blank — the default — means "whatever the app is set to", and is stored
     * as blank rather than resolved once: someone who has never touched this
     * has expressed no preference, and switching the app to Spanish should
     * carry their lyrics with it rather than leaving them on the English they
     * happened to be reading the day the setting was written.
     */
    val translationLanguage = MutableStateFlow("")

    /** Automatically translates foreign-language lyrics when loaded. */
    val autoTranslateLyrics = MutableStateFlow(false)

    /** Automatically romanizes non-Latin lyrics when loaded. Seeded on for fresh installs. */
    val autoRomanizeLyrics = MutableStateFlow(false)

    /** Swaps translated/romanized lyrics into the main primary slot with the original smaller underneath. */
    val swapTranslatedLyrics = MutableStateFlow(false)

    /**
     * Plays a looping video behind the cover art on the player when one is
     * published for the track — Spotify's Canvas, Apple's motion artwork.
     *
     * Costs a video stream on top of the audio one and reaches three
     * services that have nothing to do with playback, so it stays a switch —
     * but it is the better default, and most tracks resolve to no canvas at
     * all. See [CanvasRepository][com.music.bitchord.data.canvas.CanvasRepository].
     */
    val animatedCanvas = MutableStateFlow(true)

    /**
     * Whether [animatedCanvas] is allowed to actually stream on a metered
     * connection, as distinct from the switch that turns the feature off
     * altogether.
     *
     * Off by default. A canvas clip loops for as long as its track plays,
     * and every loop past the first re-fetches the same few seconds of video
     * — see [CanvasCache][com.music.bitchord.data.canvas.CanvasCache] for why
     * that costs network at all rather than being answered from a buffer —
     * so a few-second clip behind a four-minute track on cellular is not a
     * flat video cost, it is that cost repeated dozens of times per song.
     * That is the shape of the reported 8GB day: still art costs nothing
     * here and stays up regardless of this setting.
     */
    val canvasOverCellular = MutableStateFlow(false)

    val disableSpotifyCanvas = MutableStateFlow(false)

    /** Automatically collapses the lower controls after Spotify Canvas settles. */
    val spotifyCanvasAutoHide = MutableStateFlow(true)

    /** Tries Spotify before Apple Music and the other animated-art providers. */
    val prioritizeSpotifyCanvas = MutableStateFlow(false)
    val effectiveSpotifyCanvasAutoHide = MutableStateFlow(true)
    val effectivePrioritizeSpotifyCanvas = MutableStateFlow(false)

    internal fun updateEffectiveSpotifyCanvasSettings() {
        effectiveSpotifyCanvasAutoHide.value = spotifyCanvasAutoHide.value && !disableSpotifyCanvas.value
        effectivePrioritizeSpotifyCanvas.value = prioritizeSpotifyCanvas.value && !disableSpotifyCanvas.value
    }

    /**
     * Secondary artist art: a user-hosted artist-signature API used only when
     * Apple Music has no title logo. Blank URL means unconfigured and the
     * lookup is skipped entirely — there is no hosted default.
     */
    val signatureApiEnabled = MutableStateFlow(false)
    val signatureApiUrl = MutableStateFlow("")

    /**
     * Blows the player's cover art out to a full-bleed banner running off the
     * top of the screen, rather than sitting it in a square card.
     *
     * The treatment motion artwork has always had, applied to still sleeves too.
     * Off restores the card: the sleeve keeps its corners, its shadow and its
     * shrink-while-paused, and only a clip goes full-bleed. Phones only either
     * way — see the hero notes in
     * [NowPlayingScreen][com.music.bitchord.ui.player.NowPlayingScreen].
     */
    val fullBleedArtwork = MutableStateFlow(true)
    /**
     * When [fullBleedArtwork] is off in the Default Now Playing layout, fits
     * non-square album artwork to its native aspect ratio inside the available
     * cover area instead of cropping it into a 1:1 square.
     */
    val nativeAspectArtwork = MutableStateFlow(false)

    /**
     * The album and playlist page's answer to [fullBleedArtwork]: the sleeve
     * runs edge to edge off the top of the screen and dissolves into the page
     * colour, instead of sitting framed in the middle. Everything under it —
     * the page colour, title, credit and buttons — stays as it is. Off by
     * default, the framed sleeve being the page's own look.
     */
    val fullBleedDetailArtwork = MutableStateFlow(false)
    /** Use Now Playing's spatial multi-color artwork mesh behind album and artist pages. */
    val detailMeshBackground = MutableStateFlow(true)

    /** Shows the track's total duration at the end of the player scrubber. */
    val showTotalDuration = MutableStateFlow(false)
    val seekbarStyle = MutableStateFlow(SeekbarStyle.CAPSULE)
    val seekIncrementSeconds = MutableStateFlow(DEFAULT_SEEK_INCREMENT_SECONDS)
    val doubleTapArtworkToSeek = MutableStateFlow(true)

    /**
     * What the main player stands on below the artwork.
     *
     * [PlayerTheme.DEFAULT] because that is the look people asked to have back,
     * and because the alternatives each give something up: see
     * [ArtworkMesh][com.music.bitchord.ui.player.ArtworkMesh] for what
     * [PlayerTheme.LEGACY]'s quantiser does to a cover that is nine-tenths black
     * with a red stripe (a red screen), and
     * [ArtworkMeshBackdrop][com.music.bitchord.ui.player.ArtworkMeshBackdrop] for
     * its cost (blobs that drift are a full-screen blur redrawn while they move,
     * where a mesh is drawn once per track and then composited).
     */
    val nowPlayingLayout = MutableStateFlow(NowPlayingLayout.DEFAULT)

    /**
     * The extension's layout chosen over [nowPlayingLayout], or null. It stays chosen while the extension is off
     * or missing, so see [ShownPlayerLayout] for what the player looks like.
     */
    val nowPlayingExtensionLayout = MutableStateFlow<String?>(null)

    /** The player theme and hidden volume bar of extensions' layouts, by key. Only those the user has set. */
    val extensionLayoutThemes = MutableStateFlow<Map<String, PlayerTheme>>(emptyMap())
    val extensionLayoutHideVolume = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val lyricsStyle = MutableStateFlow(LyricsStyle.MOTION)
    val vinylAppearance = MutableStateFlow(VinylAppearance())
    val tapeDeckAppearance = MutableStateFlow(TapeDeckAppearance())
    val speakerAppearance = MutableStateFlow(SpeakerAppearance())
    val spectrumAppearance = MutableStateFlow(SpectrumAppearance())
    val playerTheme = MutableStateFlow(PlayerTheme.DEFAULT)
    val vinylPlayerTheme = MutableStateFlow(PlayerTheme.SOLID)
    val posterPlayerTheme = MutableStateFlow(PlayerTheme.SOLID)
    val tapeDeckPlayerTheme = MutableStateFlow(PlayerTheme.SOLID)
    val speakerPlayerTheme = MutableStateFlow(PlayerTheme.SOLID)
    val spectrumPlayerTheme = MutableStateFlow(PlayerTheme.SOLID)

    /** Restores the expanded player to the surface the listener left open. */
    val lastPlayerScreen = MutableStateFlow(LastPlayerScreen.MAIN)

    /**
     * Time-synced lyrics on the player, lit up as they are sung.
     *
     * On by default — it is most of the point of the player screen — but it
     * reaches third-party lyric databases for every track played, so it stays
     * a switch, and [lyricsSources] narrows which of them get asked.
     */
    val syncedLyrics = MutableStateFlow(true)

    /** The databases [syncedLyrics] may ask. Empty is the same as off. */
    val lyricsSources = MutableStateFlow(LyricsSource.offered.toSet())

    /**
     * The order [lyricsSources] are asked in — see [LyricsRepository][com.music.bitchord.data.lyrics.LyricsRepository]:
     * every enabled source is asked at once, but a higher-priority one still
     * pending is never preempted by a lower one that happened to answer first.
     * Reordered from Settings, so this is a full permutation of
     * [LyricsSource.offered] rather than a subset — enabling and ordering are
     * independent choices.
     */
    val lyricsSourceOrder = MutableStateFlow<List<LyricsSource>>(LyricsSource.offered)

    /**
     * Disk budget for cached audio. [AudioCache][com.music.bitchord.playback.AudioCache] evicts past it.
     * [UNLIMITED_CACHE_LIMIT_BYTES] means no ceiling of the app's own.
     */
    val audioCacheLimitBytes = MutableStateFlow(DEFAULT_CACHE_LIMIT_BYTES)

    /**
     * Whether Library's "On device" shelf carries the Cached songs folder —
     * the YouTube and JioSaavn tracks the song cache is holding. Off by
     * default: the cache is an implementation detail most people never need
     * to look inside.
     */
    val showCacheFolder = MutableStateFlow(false)

    // ── Replay ──────────────────────────────────────────────────────────────

    /**
     * Whether Replay may work out a genre chart.
     *
     * Its own switch because it is the one part of Replay that isn't purely
     * local: everything else on that page is counted on this device and never
     * leaves it, while a genre has to be looked up by artist name — see
     * [ArtistFacts][com.music.bitchord.data.stats.ArtistFacts]. On by default,
     * since it sends a name and nothing else and the answer is what makes a
     * quarter of the page exist; off, the genre chart simply isn't drawn.
     */
    val replayGenres = MutableStateFlow(true)

    // ── Library ─────────────────────────────────────────────────────────────

    /** Hides short clips, recorder output and non-music formats from Local Music. */
    val filterNonMusicAudio = MutableStateFlow(true)

    val localMusicSort = MutableStateFlow(LocalMusicSort.TITLE_ASC)
    val downloadedMusicSort = MutableStateFlow(LocalMusicSort.TITLE_ASC)
    val localMusicViewType = MutableStateFlow(LibraryViewType.LIST)
    val downloadedMusicViewType = MutableStateFlow(LibraryViewType.LIST)
    val libraryViewType = MutableStateFlow(LibraryViewType.LIST)
    /** Per-shelf display mode on Library "Show All" pages (falls back to [libraryViewType]). */
    val libraryShelfViewTypes = MutableStateFlow<Map<String, LibraryViewType>>(emptyMap())
    /** Display mode on online/local artist "Show All" pages; defaults to grid until toggled. */
    val artistShelfViewType = MutableStateFlow(LibraryViewType.GRID)
    /** Layout used by the Recents shelf on Play; compact tracks are the default. */
    val librarySort = MutableStateFlow(LibrarySort.DEFAULT)

    /** Per-shelf sort order on Library "Show All" grids (falls back to [librarySort]). */
    val libraryShelfSorts = MutableStateFlow<Map<String, LibrarySort>>(emptyMap())

    /**
     * Each album/playlist page's track-list order, keyed by browse id —
     * Spotify-style, every page keeps its own. A page never touched reads as
     * [SongSort.DEFAULT].
     */
    val detailSongSorts = MutableStateFlow<Map<String, SongSort>>(emptyMap())

    /** Empty means every MediaStore folder; otherwise this is a persisted SAF tree URI. */
    val localMusicFolderUri = MutableStateFlow("")

    val localMusicScanMode = MutableStateFlow(LocalMusicScanMode.NOT_CONFIGURED)
    val localMusicFolders = MutableStateFlow<List<LocalScanFolder>>(emptyList())
    val localMusicExcludedFolders = MutableStateFlow<List<LocalScanFolder>>(emptyList())
    val localLegacyScanMode = MutableStateFlow(LocalLegacyScanMode.AUTO)
    val libraryScrollStyle = MutableStateFlow(LibraryScrollStyle.ALPHABET)
    val localMusicLayout = MutableStateFlow(LocalMusicLayout.HUB)
    /** How leading articles ("The", "A", "An") are handled when sorting Local Music. */
    val localIgnoreArticles = MutableStateFlow(LocalIgnoreArticles.THE)
    /** Top-level app mode: ONLINE_AND_LOCAL (default) or LOCAL_ONLY. */
    val appMode = MutableStateFlow(AppMode.ONLINE_AND_LOCAL)
    /** Skip folders containing a `.nomedia` marker during direct/SAF scans (true on fresh installs, preserved for upgrades). */
    val localMusicRespectNomedia = MutableStateFlow(false)
    /** `LocalFolderTab.name` entries hidden by the user in Local Music (never hides all categories). */
    val localHubHiddenCategories = MutableStateFlow<Set<String>>(emptySet())
    /** Minimum audio duration in seconds (0..60, step 5) when [filterNonMusicAudio] is enabled. */
    val localMusicMinDurationSec = MutableStateFlow(DEFAULT_LOCAL_MIN_DURATION_SEC)
    /** Local song URIs hidden via "Remove from library" (survives rescans, never deletes files). */
    val localMusicIgnoredUris = MutableStateFlow<Set<String>>(emptySet())
    /** App-only tag overrides keyed by song localUri (survives rescans, never modifies file). */
    val localMusicTagOverrides = MutableStateFlow<Map<String, LocalTagOverride>>(emptyMap())
    /** True once the optional All-files access prompt has been shown for tag edit / delete. */
    val localAllFilesPromptShown = MutableStateFlow(false)
    /** Check for duplicate local songs when a library scan finishes (enabled by default). */
    val localCheckDuplicatesOnScan = MutableStateFlow(true)
    /** Device-local duplicate group signatures ignored by the user ("Ignore" in duplicate dialog). */
    val localDismissedDuplicateSignatures = MutableStateFlow<Set<String>>(emptySet())

    // ── WebDAV ────────────────────────────────────────────────────────────

    /**
     * Remote music library over WebDAV (e.g. Nextcloud's Music folder).
     *
     * The URL and username live in plain prefs like every other setting; the
     * password is mirrored out of [AuthStore] so it stays encrypted at rest
     * and out of backup exports — see [exportPrefs]. Empty URL means
     * unconfigured, and the library simply reads as empty.
     */
    val webdavUrl = MutableStateFlow("")
    val webdavUsername = MutableStateFlow("")
    val webdavPassword = MutableStateFlow("")

    // ── SMB ───────────────────────────────────────────────────────────────

    /**
     * Remote music library on an SMB file share (a NAS, a Windows box).
     *
     * Stored like the WebDAV settings: host, share, base folder and username
     * in plain prefs, the password mirrored out of [AuthStore] so it stays
     * encrypted at rest and out of backup exports. Empty host or share means
     * unconfigured, and the library simply reads as empty.
     */
    val smbHost = MutableStateFlow("")
    val smbShare = MutableStateFlow("")
    val smbBasePath = MutableStateFlow("")
    val smbUsername = MutableStateFlow("")
    val smbPassword = MutableStateFlow("")

    // ── Jellyfin ──────────────────────────────────────────────────────────

    /**
     * Remote music library on a Jellyfin server.
     *
     * Server URL, username, user ID and a stable per-install device ID live in
     * plain prefs; the session access token is mirrored out of [AuthStore] so
     * it stays encrypted at rest and out of backup exports.
     */
    val jellyfinUrl = MutableStateFlow("")
    val jellyfinUsername = MutableStateFlow("")
    val jellyfinUserId = MutableStateFlow("")
    val jellyfinToken = MutableStateFlow("")
    val jellyfinDeviceId = MutableStateFlow("")

    // ── Subsonic / OpenSubsonic ───────────────────────────────────────────

    /**
     * Remote music library on a Subsonic / OpenSubsonic server (Navidrome, Gonic, etc.).
     *
     * Server URL and username live in plain prefs; the password is stored
     * encrypted in [AuthStore] and bound to its `scheme://host:port` origin so
     * it stays out of backup exports and is never forwarded to another server.
     */
    val subsonicUrl = MutableStateFlow("")
    val subsonicUsername = MutableStateFlow("")
    val subsonicPassword = MutableStateFlow("")

    /**
     * Browse ids of the playlists pinned to the top of the Library tab, in the
     * order they were pinned.
     *
     * A [List] rather than a [Set]: pin order is part of what a pin means here —
     * the whole point is a small, hand-picked front row, and a set would leave
     * that order to hash iteration. Capped at [MAX_PINNED_PLAYLISTS] by
     * [togglePinnedPlaylist], the only way this is ever written.
     */
    val pinnedPlaylists = MutableStateFlow<List<String>>(emptyList())

    /** How many playlists [pinnedPlaylists] can hold at once. */
    const val MAX_PINNED_PLAYLISTS = 5

    /** Ordered video IDs pinned by the user to Home's 3x3 Speed Dial grid. */
    val pinnedSpeedDial = MutableStateFlow<List<com.music.bitchord.data.model.PinnedSpeedDialTrack>>(emptyList())

    /** Maximum tracks that can be pinned in [pinnedSpeedDial]. */
    const val MAX_PINNED_SPEED_DIAL = 9

    /** Local Music artists & album artists favorited by the user, newest first. */
    val favoriteLocalArtists = MutableStateFlow<List<FavoriteLocalArtist>>(emptyList())

    // ── Scrobbling ──────────────────────────────────────────────────────

    /** One release gate shared by the settings UI and the playback service. */
    val scrobblingAvailable = true

    val listenBrainzEnabled = MutableStateFlow(false)
    val listenBrainzToken = MutableStateFlow("")
    val listenBrainzPrimaryArtistOnly = MutableStateFlow(false)
    val spotifySpdcToken = MutableStateFlow("")
    val spotifyLikedSyncAutoEnabled = MutableStateFlow(false)
    val spotifyLikedSyncWifiOnly = MutableStateFlow(true)
    val spotifyViewType = MutableStateFlow(LibraryViewType.GRID)
    val spotifySort = MutableStateFlow(com.music.bitchord.data.spotify.SpotifySort.SPOTIFY_ORDER)
    val spotifyPinnedItems = MutableStateFlow<Set<String>>(emptySet())

    // ── Discord Rich Presence ───────────────────────────────────────────

    /**
     * The connected Discord account's token, mirrored out of [AuthStore] so
     * [PlaybackService][com.music.bitchord.playback.PlaybackService] can pick
     * up a login without polling for one. Empty means not connected.
     *
     * Only the mirror is here — the persisted copy is encrypted, because unlike
     * a scrobbler key this one is the account itself.
     */
    enum class DiscordAuthKind { NONE, OAUTH, LEGACY_TOKEN }

    data class DiscordTokenSession(
        val token: String,
        val epoch: Long,
        val authKind: DiscordAuthKind = DiscordAuthKind.NONE,
    )

    val discordToken = MutableStateFlow("")
    val discordAuthKind = MutableStateFlow(DiscordAuthKind.NONE)
    val discordOAuthExpiresAtMs = MutableStateFlow(0L)

    /**
     * Ephemeral runtime flag raised when Discord explicitly rejects the saved
     * token (gateway close 4004 or HTTP 401). Cleared when a token is saved,
     * cleared, or confirmed by gateway `READY`. Never persisted.
     */
    val discordSessionExpired = MutableStateFlow(false)

    /**
     * Atomic `(token, epoch)` state observed by [ScrobblePresence] so saving or
     * re-authenticating emits once (avoiding a double gateway rebuild) and
     * still reconnects after a fatal close (e.g. 4004) even if the token string
     * did not change.
     */
    internal val discordReconnectCounter = java.util.concurrent.atomic.AtomicLong(0L)
    internal val discordAuthLock = Any()
    val discordTokenSession = MutableStateFlow(DiscordTokenSession("", 0L))

    /**
     * Who the token belongs to, cached at login. Kept so the settings screen
     * can show the account without a round trip every time it opens, and can
     * still show it offline.
     */
    val discordUsername = MutableStateFlow("")
    val discordName = MutableStateFlow("")
    val discordAvatar = MutableStateFlow("")

    val discordRpcEnabled = MutableStateFlow(true)

    /** Put the track title on the bold profile line, in place of the artist. */
    val discordUseDetails = MutableStateFlow(false)

    /** Show measured Hi-Res, Lossless, or Dolby specs on the presence card. */
    val discordShowAudioQuality = MutableStateFlow(true)

    /** Show active USB DAC or Bluetooth output device on the presence card. */
    val discordShowOutputDevice = MutableStateFlow(true)

    /** Online catalog used to look up album covers for local tracks on Discord. */
    val discordArtworkSource = MutableStateFlow("auto")

    /** Reveals the presence-shape controls: status, activity type/name, buttons. */
    val discordAdvancedMode = MutableStateFlow(false)

    val discordStatus = MutableStateFlow("online")
    val discordActivityType = MutableStateFlow("listening")

    /** Overrides the "Listening to ___" line; empty means the app's own name. */
    val discordActivityName = MutableStateFlow("")

    val discordButton1Text = MutableStateFlow("")
    val discordButton1Visible = MutableStateFlow(true)
    val discordButton2Text = MutableStateFlow("")
    val discordButton2Visible = MutableStateFlow(true)

    /** The notice about what connecting an account actually does has been read. */
    val discordInfoDismissed = MutableStateFlow(false)

    /** Published by PlaybackService so the UI can open the system equalizer. */
    val audioSessionId = MutableStateFlow(0)

    /**
     * True only while a Automix transition that is actually *mixing* is
     * audible — one that beat-matched, cued the incoming track into its
     * arrangement, or rode a filter.
     *
     * Deliberately not "a crossfade is running". The fallback case, where
     * neither track was analysed in time and the incoming one starts from 0:00
     * under a plain equal-power fade, is exactly what this must stay dark for:
     * the whole point is that seeing it means the analysis landed and did
     * something a plain crossfade could not.
     */
    val smartMixInProgress = MutableStateFlow(false)

    /**
     * The Automix blend in flight — its progress and the beat it runs on — or
     * null between blends. Published by the crossfade controller every fade
     * tick; read it in draw, not in composition.
     */
    val smartMixBlend = MutableStateFlow<MixBlend?>(null)

    /** The Automix blend in flight laid out for the mix popup, or null between blends. */
    val smartMixView = MutableStateFlow<MixTransitionView?>(null)

    /** How far through [smartMixView]'s blend playback is, 0..1. Read it in draw. */
    val smartMixProgress = MutableStateFlow(0f)

    /** Live step-by-step AutoMix action status, updated only on phase changes (3–4 times per mix). */
    val smartMixStatus = MutableStateFlow<AutomixLiveStatus?>(null)

    /**
     * The *next* Automix transition laid out for the mix popup, as the plan
     * stands right now — for a popup opened by hand from the player's menu
     * between blends. Only published while [mixViewOpen], and null whenever
     * [smartMixView] has a blend to show instead.
     */
    val smartMixPreview = MutableStateFlow<MixTransitionView?>(null)

    /** The mix popup is up. Written by the player; tells the crossfade controller someone is looking. */
    val mixViewOpen = MutableStateFlow(false)

    /**
     * True while a version switch is fetching and analysing the other cut
     * before playback actually moves. Drains into the loading bar drawn along
     * the scrubber itself — `ThinSlider.loading` — so the wait reads as work
     * in progress rather than as a player frozen on a version that is about to
     * change, and lights the toggle button's spinner through the half of the
     * switch that has nothing else showing.
     */
    val versionAlignmentInProgress = MutableStateFlow(false)


    /**
     * How much of the *upcoming* transition has been analysed, for stats for
     * nerds. Published by the crossfade controller, which is the only thing
     * that knows which two tracks the next transition is between.
     */
    val smartAnalysis = MutableStateFlow(SmartAnalysis())

    /**
     * Automix's detailed line for stats for nerds: each song's analysis while
     * it waits, then the planned mix (a loop mix's loops and tempo ramp, a
     * blend's length and stretch, or why the pair isn't beatmatched). Published
     * by the crossfade controller; null while Automix is off.
     */
    val automixDetail = MutableStateFlow<String?>(null)

    /**
     * Where on the *playing* track the next transition is planned to happen, as
     * fractions of its duration, or null when there is nothing worth drawing.
     *
     * Only published once both tracks are measured. Before that the planner is
     * still working from a fallback window that moves as evidence arrives, and
     * a marker that slides around the bar would be worse than no marker.
     */
    val smartTransitionWindow = MutableStateFlow<TransitionWindow?>(null)

    /**
     * A temporary cap on [effectiveAudioQuality], for as long as something other
     * than this phone's own speaker is playing — the BitChord watch app, whose
     * audio goes over a Bluetooth link that cannot keep up with lossless. Never
     * persisted, never shown: the listener's own settings are untouched, and
     * apply again the moment the phone takes the music back.
     */
    val streamCeilingOverride = MutableStateFlow<AudioQuality?>(null)

    /** The ceiling that applies to a stream started right now. */
    val effectiveAudioQuality: AudioQuality
        get() = ceilingFor(
            wifi = audioQualityWifi.value,
            cellular = audioQualityCellular.value,
            metered = meteredConnection.value,
            override = streamCeilingOverride.value,
        )

    /**
     * [effectiveAudioQuality] from values a caller already holds — a screen
     * that collected the four flows so it recomposes when any of them moves.
     */
    fun ceilingFor(
        wifi: AudioQuality,
        cellular: AudioQuality,
        metered: Boolean?,
        override: AudioQuality?,
    ): AudioQuality {
        val chosen = if (metered == true) cellular else wifi
        val cap = override ?: return chosen
        return if (chosen.ordinal > cap.ordinal) cap else chosen
    }

    /**
     * Whether a download may start on the connection in hand.
     *
     * A null [meteredConnection] means there is no active network, and that is
     * deliberately allowed through: a download with nothing to download over
     * fails on the network and says so, which is true, where refusing it here
     * would blame a Wi-Fi setting for an outage.
     */
    val downloadsAllowedNow: Boolean
        get() = !wifiOnlyDownloads.value || meteredConnection.value != true

    /**
     * Whether a fresh install should start with lighter dynamic blur & glass settings.
     * Existing installs are never overwritten, and users can re-enable full blur in Settings.
     */
    internal fun shouldDefaultToLightBlur(
        isCarMode: Boolean,
        isLowRam: Boolean,
        isConstrainedDevice: Boolean,
        isDedicatedDap: Boolean,
    ): Boolean = isCarMode || isLowRam || isConstrainedDevice || isDedicatedDap

    /**
     * [authStore] is the application's own, passed in rather than opened again:
     * each open of the encrypted store is a keystore round trip, and a second
     * one here was a measurable slice of cold start.
     */
    fun init(context: Context, authStore: AuthStore) {
        appContext = context.applicationContext
        prefs = context.getSharedPreferences("bitchord_settings", Context.MODE_PRIVATE)
        this.authStore = authStore
        if (prefs.all.isEmpty()) {
            val isCarMode = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) ==
                android.content.res.Configuration.UI_MODE_TYPE_CAR
            val isLowRam = context.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true
            val editor = prefs.edit()
                .putBoolean(KEY_NERD_STATS, true)
                .putBoolean(KEY_AUTO_ROMANIZE_LYRICS, true)
                .putString(KEY_LOCAL_MUSIC_SCAN_MODE, LocalMusicScanMode.NOT_CONFIGURED.name)
                .putInt(KEY_LOCAL_MUSIC_MIN_DURATION_SEC, DEFAULT_LOCAL_MIN_DURATION_SEC)
                .putBoolean(KEY_LOCAL_MUSIC_RESPECT_NOMEDIA, true)
            if (shouldDefaultToLightBlur(
                    isCarMode = isCarMode,
                    isLowRam = isLowRam,
                    isConstrainedDevice = com.music.bitchord.BitChordApplication.isConstrainedDevice,
                    isDedicatedDap = com.music.bitchord.playback.audio.bitperfect.route.DeviceProfiles.isDedicatedDap(),
                )
            ) {
                editor.putBoolean(KEY_REDUCE_BLUR, true)
                editor.putBoolean(KEY_GLASS_PERFORMANCE, true)
            }
            editor.apply()
        } else if (!prefs.contains(KEY_LOCAL_MUSIC_SCAN_MODE)) {
            migrateLegacyLocalMusicConfig(context)
        }
        moveSecretsOutOfSettings()
        com.music.bitchord.data.spotify.LocalPlaylistStore.init(context)
        com.music.bitchord.data.playlists.OfflinePlaylists.init(
            context,
            likedTitle = context.getString(com.music.bitchord.R.string.auto_liked),
        )
        readAll()
        watchConnection(context)
    }

    /**
     * Re-reads every setting off disk.
     *
     * The one caller is an import ([Backup][com.music.bitchord.data.stats.Backup]),
     * which writes the whole preference file underneath these flows. Nothing
     * else in the app changes a preference without going through the setter
     * beside it, so nothing else has a reason to ask.
     *
     * Deliberately not re-registering the network callback: that watches the
     * device, not the preferences, and a second one would have both firing.
     */
    fun reload() {
        if (!this::prefs.isInitialized) return
        readAll()
    }


    internal fun isPrefsInitialized(): Boolean = this::prefs.isInitialized

    internal fun isAuthStoreInitialized(): Boolean = this::authStore.isInitialized

    internal fun secret(key: String): String = authStore.settingSecret(key).orEmpty()

    internal fun putSecret(key: String, value: String) = authStore.setSettingSecret(key, value)

    /**
     * The sources that existed before [KEY_LYRICS_SOURCES_SEEN] was written.
     * Fixed forever: it describes what an old build could have saved, so it
     * does not grow when [LyricsSource] does.
     */
    internal val LEGACY_SOURCES = setOf(
        LyricsSource.LYRICS_PLUS,
        LyricsSource.BETTER_LYRICS,
        LyricsSource.SIMP_MUSIC,
        LyricsSource.KUGOU,
        LyricsSource.LRCLIB,
        LyricsSource.GENIUS,
    )

    internal val localFoldersJson = Json { ignoreUnknownKeys = true }

    fun consumeVersionUpdate(currentVersionCode: Int): Boolean = consumeVersionUpdateImpl(currentVersionCode)
    fun setAutoplay(value: Boolean)= setAutoplayImpl(value)
    fun setFilterAiMusic(value: Boolean)= setFilterAiMusicImpl(value)
    fun allowAiKeys(keys: Collection<String>)= allowAiKeysImpl(keys)
    fun clearAiAllowlist()= clearAiAllowlistImpl()
    fun setShuffleEnabled(value: Boolean)= setShuffleEnabledImpl(value)
    fun setPlayResetsShuffle(value: Boolean)= setPlayResetsShuffleImpl(value)
    fun setContinueNextAlbum(value: Boolean)= setContinueNextAlbumImpl(value)
    fun setRepeatMode(value: Int)= setRepeatModeImpl(value)
    fun setAudioQualityWifi(value: AudioQuality)= setAudioQualityWifiImpl(value)
    fun setAudioQualityCellular(value: AudioQuality)= setAudioQualityCellularImpl(value)
    fun setUpgradeLengthSlackSeconds(value: Int)= setUpgradeLengthSlackSecondsImpl(value)
    fun setDownloadQuality(value: DownloadQuality)= setDownloadQualityImpl(value)
    fun setWifiOnlyDownloads(value: Boolean)= setWifiOnlyDownloadsImpl(value)
    fun setCrossfadeSeconds(value: Int)= setCrossfadeSecondsImpl(value)
    fun setPlaybackFadeMs(value: Int)= setPlaybackFadeMsImpl(value)
    fun setSmartFadeEnabled(value: Boolean)= setSmartFadeEnabledImpl(value)
    fun setAutoMixArtTransition(value: Boolean)= setAutoMixArtTransitionImpl(value)
    fun setAutoMixMiniPlayerTransition(value: Boolean)= setAutoMixMiniPlayerTransitionImpl(value)
    fun setSleepTimerFadeOut(value: Boolean)= setSleepTimerFadeOutImpl(value)
    fun setAutomixPerformanceMode(value: AutomixPerformanceMode)= setAutomixPerformanceModeImpl(value)
    fun setAutomixStylePreset(value: AutomixStylePreset)= setAutomixStylePresetImpl(value)
    fun setAutomixLoudnessMatch(value: Boolean)= setAutomixLoudnessMatchImpl(value)
    fun setAutomixHarmonicAware(value: Boolean)= setAutomixHarmonicAwareImpl(value)
    fun setAutomixLiveBadge(value: Boolean)= setAutomixLiveBadgeImpl(value)
    fun setAutomixSmartQueueOrder(value: Boolean)= setAutomixSmartQueueOrderImpl(value)
    fun setSkipSilence(value: Boolean)= setSkipSilenceImpl(value)
    fun setDolbyAtmos(value: Boolean)= setDolbyAtmosImpl(value)
    fun effectiveBitPerfectMode(): BitPerfectMode = effectiveBitPerfectModeImpl()
    internal fun resolveDirectSourceAndSeamless(savedDirectSource: Boolean?, savedSeamlessUpgrade: Boolean): Pair<Boolean, Boolean> = resolveDirectSourceAndSeamlessImpl(savedDirectSource, savedSeamlessUpgrade)
    fun setDirectSourceStream(value: Boolean)= setDirectSourceStreamImpl(value)
    fun setSeamlessQualityUpgrade(value: Boolean)= setSeamlessQualityUpgradeImpl(value)
    fun setSpatialAudio(value: Boolean)= setSpatialAudioImpl(value)
    fun setEqualizerEnabled(value: Boolean)= setEqualizerEnabledImpl(value)
    fun setEqualizerMode(value: EqualizerMode)= setEqualizerModeImpl(value)
    fun setEqualizerTone(x: Int, y: Int)= setEqualizerToneImpl(x, y)
    fun setEqualizerFocused(value: Boolean)= setEqualizerFocusedImpl(value)
    fun setEqualizerBalance(value: Float)= setEqualizerBalanceImpl(value)
    fun setEqualizerBands(values: List<Float>)= setEqualizerBandsImpl(values)
    fun setEqualizerPreampDb(value: Float)= setEqualizerPreampDbImpl(value)
    fun setEqualizerAutoPreamp(value: Boolean)= setEqualizerAutoPreampImpl(value)
    fun setEqualizerLimiter(value: Boolean)= setEqualizerLimiterImpl(value)
    fun setEqualizerPreset(preset: EqualizerPreset)= setEqualizerPresetImpl(preset)
    fun saveCustomEqualizerPreset(name: String, bands: List<Float> = equalizerBands.value, preampDb: Float = equalizerPreampDb.value): com.music.bitchord.playback.CustomEqualizerPreset? = saveCustomEqualizerPresetImpl(name, bands, preampDb)
    fun renameCustomEqualizerPreset(id: String, newName: String)= renameCustomEqualizerPresetImpl(id, newName)
    fun deleteCustomEqualizerPreset(id: String)= deleteCustomEqualizerPresetImpl(id)
    fun applyCustomEqualizerPreset(preset: com.music.bitchord.playback.CustomEqualizerPreset)= applyCustomEqualizerPresetImpl(preset)
    fun activePeqProfile(): com.music.bitchord.playback.PeqProfile? = activePeqProfileImpl()
    fun importPeqProfiles(incoming: List<com.music.bitchord.playback.PeqProfile>): com.music.bitchord.playback.PeqProfile? = importPeqProfilesImpl(incoming)
    fun setActivePeqProfile(id: String?)= setActivePeqProfileImpl(id)
    fun renamePeqProfile(id: String, newName: String)= renamePeqProfileImpl(id, newName)
    fun deletePeqProfile(id: String)= deletePeqProfileImpl(id)
    fun setEqualizerAutoSwitchByDevice(value: Boolean)= setEqualizerAutoSwitchByDeviceImpl(value)
    fun bindPeqProfileToDevice(device: AudioDeviceIdentity, peqProfileId: String)= bindPeqProfileToDeviceImpl(device, peqProfileId)
    fun unbindDevicePeqProfile(deviceKey: String)= unbindDevicePeqProfileImpl(deviceKey)
    fun importAndBindPeqProfile(profile: com.music.bitchord.playback.PeqProfile, device: AudioDeviceIdentity?): com.music.bitchord.playback.PeqProfile? = importAndBindPeqProfileImpl(profile, device)
    fun setPlaybackSpeed(value: Float)= setPlaybackSpeedImpl(value)
    fun setPlaybackPitchSemitones(value: Float)= setPlaybackPitchSemitonesImpl(value)
    fun setConcertTuning(value: com.music.bitchord.playback.ConcertTuning)= setConcertTuningImpl(value)
    fun resetPlaybackTuning()= resetPlaybackTuningImpl()
    fun effectivePlaybackPitch(): Float = effectivePlaybackPitchImpl()
    fun setShowNerdStats(value: Boolean)= setShowNerdStatsImpl(value)
    fun setSecureDnsMode(mode: SecureDnsMode)= setSecureDnsModeImpl(mode)
    fun setSecureDns(mode: SecureDnsMode, customUrl: String)= setSecureDnsImpl(mode, customUrl)
    fun setShowBestPart(value: Boolean)= setShowBestPartImpl(value)
    fun setShowListenTogetherButton(value: Boolean)= setShowListenTogetherButtonImpl(value)
    fun setThemeMode(value: ThemeMode)= setThemeModeImpl(value)
    fun setAppFont(value: AppFont)= setAppFontImpl(value)
    fun setKeepScreenOn(value: KeepScreenOnMode)= setKeepScreenOnImpl(value)
    fun setReduceAnimation(value: Boolean)= setReduceAnimationImpl(value)
    fun setOnboardingComplete()= setOnboardingCompleteImpl()
    fun setStopOnTaskRemoved(value: Boolean)= setStopOnTaskRemovedImpl(value)
    fun setPlayAlongsideOtherApps(value: Boolean)= setPlayAlongsideOtherAppsImpl(value)
    fun setHideVolumeBar(value: Boolean)= setHideVolumeBarImpl(value)
    fun setHideStatusBarInPlayer(value: Boolean)= setHideStatusBarInPlayerImpl(value)
    fun setHideSongStatus(value: Boolean)= setHideSongStatusImpl(value)
    fun setHideLyricsPreview(value: Boolean)= setHideLyricsPreviewImpl(value)
    fun setLyricsCardLogo(value: Boolean)= setLyricsCardLogoImpl(value)
    fun setShowQueueHistory(value: Boolean)= setShowQueueHistoryImpl(value)
    fun setSwipeToPlayNext(value: Boolean)= setSwipeToPlayNextImpl(value)
    fun setDontRepeatSuggestions(value: Boolean)= setDontRepeatSuggestionsImpl(value)
    fun setPreferMusicOnly(value: Boolean)= setPreferMusicOnlyImpl(value)
    fun setHideRecents(value: Boolean)= setHideRecentsImpl(value)
    fun setAutoplayMode(mode: com.music.bitchord.data.model.AutoplayMode)= setAutoplayModeImpl(mode)
    fun setHideHomeVideos(value: Boolean)= setHideHomeVideosImpl(value)
    fun setHomeSectionVisible(key: String, visible: Boolean)= setHomeSectionVisibleImpl(key, visible)
    fun setHomeSectionOrder(order: List<String>)= setHomeSectionOrderImpl(order)
    fun resetHomeSectionOrder()= setHomeSectionOrderImpl(com.music.bitchord.data.model.HomeSections.DEFAULT_ORDER)
    fun rememberHomeShelves(shelves: Map<String, String>)= rememberHomeShelvesImpl(shelves)
    fun clearHiddenDynamicHomeShelves()= clearHiddenDynamicHomeShelvesImpl()
    fun setHideTopPicks(value: Boolean)= setHideTopPicksImpl(value)
    fun setHideHomeMoods(value: Boolean)= setHideHomeMoodsImpl(value)
    fun setSquareVideoThumbnails(value: Boolean)= setSquareVideoThumbnailsImpl(value)
    fun setVideoSquareAspect(square: Boolean)= setVideoSquareAspectImpl(square)
    fun setSmartVersionAlignment(value: Boolean)= setSmartVersionAlignmentImpl(value)
    fun setDisableBlendEffects(value: Boolean)= setDisableBlendEffectsImpl(value)
    fun setReduceDynamicBlur(value: Boolean)= setReduceDynamicBlurImpl(value)
    fun setLiquidGlass(value: Boolean)= setLiquidGlassImpl(value)
    fun setGlassPerformance(value: Boolean)= setGlassPerformanceImpl(value)
    fun setProgressiveBlur(value: Boolean)= setProgressiveBlurImpl(value)
    fun setHighPerformanceMode(value: Boolean)= setHighPerformanceModeImpl(value)
    fun setPerformanceRefreshRate(value: Int)= setPerformanceRefreshRateImpl(value)
    fun setLyricsBlur(value: Boolean)= setLyricsBlurImpl(value)
    fun setGraphicsShadows(value: Boolean)= setGraphicsShadowsImpl(value)
    fun setDetailedTextures(value: Boolean)= setDetailedTexturesImpl(value)
    fun setMotionFrameRate(value: MotionFrameRate)= setMotionFrameRateImpl(value)
    fun setAuroraBackdrop(value: Boolean)= setAuroraBackdropImpl(value)
    fun setAmbientChrome(value: Boolean)= setAmbientChromeImpl(value)
    fun setColoredShadows(value: Boolean)= setColoredShadowsImpl(value)
    fun setAudioVisualizer(value: Boolean)= setAudioVisualizerImpl(value)
    @Volatile
    var onVisualAppearanceChanged: (() -> Unit)? = null

    fun setAccentStyle(value: AccentStyle)= setAccentStyleImpl(value)
    fun setAppBackdropStyle(value: AppBackdropStyle)= setAppBackdropStyleImpl(value)
    fun applyGraphicsEffects(effects: GraphicsEffects)= applyGraphicsEffectsImpl(effects)
    fun setLyricsOffsetMs(value: Int)= setLyricsOffsetMsImpl(value)
    fun effectiveLyricsOffsetFor(songId: String): Int = effectiveLyricsOffsetForImpl(songId)
    fun setTranslationLanguage(value: String)= setTranslationLanguageImpl(value)
    fun setAutoTranslateLyrics(value: Boolean)= setAutoTranslateLyricsImpl(value)
    fun setAutoRomanizeLyrics(value: Boolean)= setAutoRomanizeLyricsImpl(value)
    fun setSwapTranslatedLyrics(value: Boolean)= setSwapTranslatedLyricsImpl(value)
    fun setSyncedLyrics(value: Boolean)= setSyncedLyricsImpl(value)
    fun setLyricsSources(value: Set<LyricsSource>)= setLyricsSourcesImpl(value)
    fun setLyricsSourceOrder(value: List<LyricsSource>)= setLyricsSourceOrderImpl(value)
    fun resetLyricsSourceSettings()= resetLyricsSourceSettingsImpl()
    fun setAnimatedCanvas(value: Boolean)= setAnimatedCanvasImpl(value)
    fun setCanvasOverCellular(value: Boolean)= setCanvasOverCellularImpl(value)
    fun setDisableSpotifyCanvas(value: Boolean)= setDisableSpotifyCanvasImpl(value)
    fun setSpotifyCanvasAutoHide(value: Boolean)= setSpotifyCanvasAutoHideImpl(value)
    fun setPrioritizeSpotifyCanvas(value: Boolean)= setPrioritizeSpotifyCanvasImpl(value)
    fun setSignatureApiEnabled(value: Boolean)= setSignatureApiEnabledImpl(value)
    fun setSignatureApiUrl(value: String)= setSignatureApiUrlImpl(value)
    fun setFullBleedArtwork(value: Boolean)= setFullBleedArtworkImpl(value)
    fun setNativeAspectArtwork(value: Boolean)= setNativeAspectArtworkImpl(value)
    fun setFullBleedDetailArtwork(value: Boolean)= setFullBleedDetailArtworkImpl(value)
    fun setDetailMeshBackground(value: Boolean)= setDetailMeshBackgroundImpl(value)
    fun applyNowPlayingLayoutSettings(layout: NowPlayingLayout, defaultHideVolume: Boolean, vinylHideVolume: Boolean, posterHideVolume: Boolean, fullBleed: Boolean, theme: PlayerTheme, coverOverCellular: Boolean, canvasAutoHide: Boolean, tapeDeckHideVolume: Boolean = hideTapeDeckVolumeBar.value, speakerHideVolume: Boolean = hideSpeakerVolumeBar.value, nativeAspect: Boolean = nativeAspectArtwork.value, seekbarStyle: SeekbarStyle = this.seekbarStyle.value, vinylTheme: PlayerTheme = vinylPlayerTheme.value, posterTheme: PlayerTheme = posterPlayerTheme.value, tapeDeckTheme: PlayerTheme = tapeDeckPlayerTheme.value, speakerTheme: PlayerTheme = speakerPlayerTheme.value, extensionLayout: String? = null, extensionHideVolume: Map<String, Boolean> = extensionLayoutHideVolume.value, spectrumHideVolume: Boolean = hideSpectrumVolumeBar.value, spectrumTheme: PlayerTheme = spectrumPlayerTheme.value)= applyNowPlayingLayoutSettingsImpl(layout, defaultHideVolume, vinylHideVolume, posterHideVolume, fullBleed, theme, coverOverCellular, canvasAutoHide, tapeDeckHideVolume, speakerHideVolume, nativeAspect, seekbarStyle, vinylTheme, posterTheme, tapeDeckTheme, speakerTheme, extensionLayout, extensionHideVolume, spectrumHideVolume, spectrumTheme)
    fun setSeekbarStyle(value: SeekbarStyle)= setSeekbarStyleImpl(value)
    fun setNowPlayingLayout(value: NowPlayingLayout)= setNowPlayingLayoutImpl(value)
    fun setNowPlayingExtensionLayout(key: String)= setNowPlayingExtensionLayoutImpl(key)
    fun setPosterVisualizer(enabled: Boolean)= setPosterVisualizerImpl(enabled)
    fun setPosterInteractiveLyrics(enabled: Boolean)= setPosterInteractiveLyricsImpl(enabled)
    fun setPosterWordZoom(enabled: Boolean) = setPosterWordZoomImpl(enabled)
    fun setPosterAnimatedArtwork(enabled: Boolean)= setPosterAnimatedArtworkImpl(enabled)
    fun setTapeDeckWholeReels(enabled: Boolean)= setTapeDeckWholeReelsImpl(enabled)
    fun setTapeDeckReelsLevel(enabled: Boolean)= setTapeDeckReelsLevelImpl(enabled)
    fun setTapeDeckAppearance(value: TapeDeckAppearance)= setTapeDeckAppearanceImpl(value)
    fun setSpeakerAppearance(value: SpeakerAppearance)= setSpeakerAppearanceImpl(value)
    fun setSpectrumAppearance(value: SpectrumAppearance)= setSpectrumAppearanceImpl(value)
    fun setVinylLandscapeFullDisc(enabled: Boolean)= setVinylLandscapeFullDiscImpl(enabled)
    fun setLyricsOffsetFor(songId: String, offsetMs: Int)= setLyricsOffsetForImpl(songId, offsetMs)
    fun setVinylAppearance(value: VinylAppearance)= setVinylAppearanceImpl(value)
    fun setLyricsStyle(value: LyricsStyle)= setLyricsStyleImpl(value)
    fun setShowTotalDuration(value: Boolean)= setShowTotalDurationImpl(value)
    fun setPlayerTheme(value: PlayerTheme)= setPlayerThemeImpl(value)
    fun setPlayerThemeFor(layout: NowPlayingLayout, value: PlayerTheme)= setPlayerThemeForImpl(layout, value)
    fun setExtensionLayoutTheme(key: String, value: PlayerTheme) = setExtensionLayoutThemeImpl(key, value)
    fun setLastPlayerScreen(value: LastPlayerScreen)= setLastPlayerScreenImpl(value)
    fun setAudioCacheLimitBytes(value: Long)= setAudioCacheLimitBytesImpl(value)
    fun setShowCacheFolder(value: Boolean)= setShowCacheFolderImpl(value)
    fun setSpotifySpdcToken(value: String)= setSpotifySpdcTokenImpl(value)
    fun setOutputPcmMode(value: OutputPcmMode)= setOutputPcmModeImpl(value)
    fun setBitPerfectMode(value: BitPerfectMode)= setBitPerfectModeImpl(value)
    fun setBitPerfectEnabled(enabled: Boolean)= setBitPerfectEnabledImpl(enabled)
    fun setUsbBitPerfectDriver(driver: BitPerfectMode)= setUsbBitPerfectDriverImpl(driver)
    fun setWiredHiResDriver(value: WiredHiResDriver)= setWiredHiResDriverImpl(value)
    fun setBuiltInDacMode(value: BuiltInDacMode)= setBuiltInDacModeImpl(value)
    fun setUsbSoftwareVolume(value: Boolean)= setUsbSoftwareVolumeImpl(value)
    fun setUsbAllowFixedVolume(value: Boolean)= setUsbAllowFixedVolumeImpl(value)
    fun setConvertForLimitedDac(value: Boolean)= setConvertForLimitedDacImpl(value)
    fun setUsbDsdMode(value: UsbDsdMode)= setUsbDsdModeImpl(value)
    fun setUsbCompatibilityMode(value: UsbCompatibilityMode)= setUsbCompatibilityModeImpl(value)
    fun setUsbStrictClockVerification(value: Boolean)= setUsbStrictClockVerificationImpl(value)
    fun setUsbBufferProfile(value: UsbBufferProfile)= setUsbBufferProfileImpl(value)
    fun setLoudnessOffOnSpeaker(value: Boolean)= setLoudnessOffOnSpeakerImpl(value)
    fun setLoudnessNormalization(value: Boolean)= setLoudnessNormalizationImpl(value)
    fun setReplayGainMode(mode: ReplayGainMode)= setReplayGainModeImpl(mode)
    fun setReplayGainPreampDb(db: Float)= setReplayGainPreampDbImpl(db)
    fun setReplayGainPreventClipping(value: Boolean)= setReplayGainPreventClippingImpl(value)
    fun setExportDownloads(value: Boolean)= setExportDownloadsImpl(value)
    fun setDownloadSaveMode(mode: DownloadSaveMode)= setDownloadSaveModeImpl(mode)
    fun setDownloadFolderUri(uri: String?)= setDownloadFolderUriImpl(uri)
    fun setDownloadTemplate(template: String)= setDownloadTemplateImpl(template)
    fun setDownloadPlaylistTemplate(template: String)= setDownloadPlaylistTemplateImpl(template)
    internal fun resolveDownloadSaveMode(storedMode: String?, hasLegacyExportKey: Boolean, legacyExportValue: Boolean, folderUri: String?): DownloadSaveMode = resolveDownloadSaveModeImpl(storedMode, hasLegacyExportKey, legacyExportValue, folderUri)
    fun setSyncDownloadedPlaylists(value: Boolean)= setSyncDownloadedPlaylistsImpl(value)
    fun setDownloadLikedSongs(value: Boolean)= setDownloadLikedSongsImpl(value)
    fun setListenBrainzEnabled(value: Boolean)= setListenBrainzEnabledImpl(value)
    fun setListenBrainzToken(value: String)= setListenBrainzTokenImpl(value)
    fun setListenBrainzPrimaryArtistOnly(value: Boolean)= setListenBrainzPrimaryArtistOnlyImpl(value)
    fun setDiscordToken(value: String)= setDiscordTokenImpl(value)
    fun setDiscordOAuthSession(accessToken: String, refreshToken: String?, expiresAtMs: Long)= setDiscordOAuthSessionImpl(accessToken, refreshToken, expiresAtMs)
    fun updateDiscordOAuthTokensInPlace(accessToken: String, refreshToken: String?, expiresAtMs: Long): Boolean = updateDiscordOAuthTokensInPlaceImpl(accessToken, refreshToken, expiresAtMs)
    fun getDiscordOAuthRefreshToken(): String? = getDiscordOAuthRefreshTokenImpl()
    fun saveDiscordOAuthPending(codeVerifier: String, state: String, createdAtMs: Long)= saveDiscordOAuthPendingImpl(codeVerifier, state, createdAtMs)
    fun consumeDiscordOAuthPendingIfStateMatches(returnedState: String, nowMs: Long, ttlMs: Long)= consumeDiscordOAuthPendingIfStateMatchesImpl(returnedState, nowMs, ttlMs)
    fun clearDiscordOAuthPending()= clearDiscordOAuthPendingImpl()
    fun setDiscordAccount(username: String, name: String, avatar: String?)= setDiscordAccountImpl(username, name, avatar)
    fun setDiscordRpcEnabled(value: Boolean)= setDiscordRpcEnabledImpl(value)
    fun setDiscordUseDetails(value: Boolean)= setDiscordUseDetailsImpl(value)
    fun setDiscordShowAudioQuality(value: Boolean)= setDiscordShowAudioQualityImpl(value)
    fun setDiscordShowOutputDevice(value: Boolean)= setDiscordShowOutputDeviceImpl(value)
    fun setDiscordArtworkSource(value: String)= setDiscordArtworkSourceImpl(value)
    fun setDiscordAdvancedMode(value: Boolean)= setDiscordAdvancedModeImpl(value)
    fun setDiscordStatus(value: String)= setDiscordStatusImpl(value)
    fun setDiscordActivityType(value: String)= setDiscordActivityTypeImpl(value)
    fun setDiscordActivityName(value: String)= setDiscordActivityNameImpl(value)
    fun setDiscordButton1Text(value: String)= setDiscordButton1TextImpl(value)
    fun setDiscordButton1Visible(value: Boolean)= setDiscordButton1VisibleImpl(value)
    fun setDiscordButton2Text(value: String)= setDiscordButton2TextImpl(value)
    fun setDiscordButton2Visible(value: Boolean)= setDiscordButton2VisibleImpl(value)
    fun setDiscordInfoDismissed(value: Boolean)= setDiscordInfoDismissedImpl(value)
    fun setReplayGenres(value: Boolean)= setReplayGenresImpl(value)
    fun setFilterNonMusicAudio(value: Boolean)= setFilterNonMusicAudioImpl(value)
    fun setLocalMusicSort(value: LocalMusicSort)= setLocalMusicSortImpl(value)
    fun setDownloadedMusicSort(value: LocalMusicSort)= setDownloadedMusicSortImpl(value)
    fun setLibrarySort(value: LibrarySort)= setLibrarySortImpl(value)
    fun setLibrarySortForShelf(shelfTitle: String?, value: LibrarySort)= setLibrarySortForShelfImpl(shelfTitle, value)
    fun setDetailSongSort(browseId: String, value: SongSort)= setDetailSongSortImpl(browseId, value)
    fun setLocalMusicViewType(value: LibraryViewType)= setLocalMusicViewTypeImpl(value)
    fun setDownloadedMusicViewType(value: LibraryViewType)= setDownloadedMusicViewTypeImpl(value)
    fun setLibraryViewType(value: LibraryViewType)= setLibraryViewTypeImpl(value)
    fun setLibraryViewTypeForShelf(shelfTitle: String?, value: LibraryViewType)= setLibraryViewTypeForShelfImpl(shelfTitle, value)
    fun setArtistShelfViewType(value: LibraryViewType)= setArtistShelfViewTypeImpl(value)
    fun setLocalMusicFolderUri(value: String)= setLocalMusicFolderUriImpl(value)
    fun setLocalMusicScanMode(value: LocalMusicScanMode)= setLocalMusicScanModeImpl(value)
    fun setLibraryScrollStyle(value: LibraryScrollStyle)= setLibraryScrollStyleImpl(value)
    fun setLocalMusicLayout(value: LocalMusicLayout)= setLocalMusicLayoutImpl(value)
    fun setLocalIgnoreArticles(value: LocalIgnoreArticles)= setLocalIgnoreArticlesImpl(value)
    fun setAppMode(value: AppMode)= setAppModeImpl(value)
    fun setLocalMusicRespectNomedia(value: Boolean)= setLocalMusicRespectNomediaImpl(value)
    fun setLocalHubCategoryVisible(tabName: String, visible: Boolean, totalCategories: Int = 12)= setLocalHubCategoryVisibleImpl(tabName, visible, totalCategories)
    fun resetLocalHubCategories()= resetLocalHubCategoriesImpl()
    fun setLocalMusicFolders(folders: List<LocalScanFolder>)= setLocalMusicFoldersImpl(folders)
    fun setLocalMusicExcludedFolders(folders: List<LocalScanFolder>)= setLocalMusicExcludedFoldersImpl(folders)
    fun addLocalMusicExcludedFolder(folder: LocalScanFolder)= addLocalMusicExcludedFolderImpl(folder)
    fun setLocalLegacyScanMode(value: LocalLegacyScanMode)= setLocalLegacyScanModeImpl(value)
    fun setLocalMusicMinDurationSec(seconds: Int)= setLocalMusicMinDurationSecImpl(seconds)
    fun addIgnoredLocalSongUris(uris: Collection<String>)= addIgnoredLocalSongUrisImpl(uris)
    fun removeIgnoredLocalSongUri(uri: String)= removeIgnoredLocalSongUriImpl(uri)
    fun clearIgnoredLocalSongUris()= clearIgnoredLocalSongUrisImpl()
    fun setLocalTagOverride(uri: String, override: LocalTagOverride)= setLocalTagOverrideImpl(uri, override)
    fun removeLocalTagOverrides(uris: Collection<String>)= removeLocalTagOverridesImpl(uris)
    fun markLocalAllFilesPromptShown()= markLocalAllFilesPromptShownImpl()
    fun setLocalCheckDuplicatesOnScan(value: Boolean)= setLocalCheckDuplicatesOnScanImpl(value)
    fun dismissLocalDuplicateSignatures(signatures: Collection<String>)= dismissLocalDuplicateSignaturesImpl(signatures)
    fun resetLocalMusicConfig()= resetLocalMusicConfigImpl()
    internal fun normalizeLocalMinDurationSec(seconds: Int): Int = normalizeLocalMinDurationSecImpl(seconds)
    fun setWebDavUrl(value: String)= setWebDavUrlImpl(value)
    fun setWebDavUsername(value: String)= setWebDavUsernameImpl(value)
    fun setWebDavPassword(value: String)= setWebDavPasswordImpl(value)
    fun clearWebDav()= clearWebDavImpl()
    fun setSmbHost(value: String)= setSmbHostImpl(value)
    fun setSmbShare(value: String)= setSmbShareImpl(value)
    fun setSmbBasePath(value: String)= setSmbBasePathImpl(value)
    fun setSmbUsername(value: String)= setSmbUsernameImpl(value)
    fun setSmbPassword(value: String)= setSmbPasswordImpl(value)
    fun clearSmb()= clearSmbImpl()
    fun saveJellyfinSession(url: String, username: String, userId: String, token: String)= saveJellyfinSessionImpl(url, username, userId, token)
    fun clearJellyfin()= clearJellyfinImpl()
    fun saveSubsonicSession(url: String, username: String, password: String)= saveSubsonicSessionImpl(url, username, password)
    fun clearSubsonic()= clearSubsonicImpl()
    fun togglePinnedPlaylist(browseId: String): Boolean = togglePinnedPlaylistImpl(browseId)
    fun unpinPlaylist(browseId: String)= unpinPlaylistImpl(browseId)
    fun togglePinnedSpeedDial(
        song: com.music.bitchord.data.model.Song,
        localOnly: Boolean = appMode.value == AppMode.LOCAL_ONLY,
    ): Boolean = togglePinnedSpeedDialImpl(song, localOnly)
    internal fun serializeLibraryShelfSorts(map: Map<String, LibrarySort>): String = serializeLibraryShelfSortsImpl(map)
    internal fun parseLibraryShelfSorts(raw: String?): Map<String, LibrarySort> = parseLibraryShelfSortsImpl(raw)
    internal fun serializeLibraryShelfViewTypes(map: Map<String, LibraryViewType>): String = serializeLibraryShelfViewTypesImpl(map)
    internal fun parseLibraryShelfViewTypes(raw: String?): Map<String, LibraryViewType> = parseLibraryShelfViewTypesImpl(raw)
    internal fun serializeDetailSongSorts(map: Map<String, SongSort>): String = serializeDetailSongSortsImpl(map)
    internal fun parseDetailSongSorts(raw: String?): Map<String, SongSort> = parseDetailSongSortsImpl(raw)
    fun toggleFavoriteLocalArtist(artist: FavoriteLocalArtist): Boolean = toggleFavoriteLocalArtistImpl(artist)
    fun isFavoriteLocalArtist(browseId: String): Boolean = isFavoriteLocalArtistImpl(browseId)
    fun clearDiscordAccount()= clearDiscordAccountImpl()
    fun exportPrefs(): Map<String, Any?> = exportPrefsImpl()
    fun importPrefs(values: Map<String, Any?>)= importPrefsImpl(values)

    const val DEFAULT_LOCAL_MIN_DURATION_SEC = 30
    const val MAX_LOCAL_MIN_DURATION_SEC = 60
    const val LOCAL_MIN_DURATION_STEP_SEC = 5

    const val DEFAULT_CACHE_LIMIT_BYTES = 512L * 1024 * 1024
    const val MAX_CACHE_LIMIT_BYTES = 10L * 1024 * 1024 * 1024

    /** The cache limit with no ceiling: only free storage bounds it. */
    const val UNLIMITED_CACHE_LIMIT_BYTES = Long.MAX_VALUE

    const val MIN_LYRICS_OFFSET_MS = -5_000
    const val MAX_LYRICS_OFFSET_MS = 5_000

    const val DEFAULT_UPGRADE_LENGTH_SLACK_SECONDS = 5
    const val MIN_UPGRADE_LENGTH_SLACK_SECONDS = 0
    const val MAX_UPGRADE_LENGTH_SLACK_SECONDS = 10


    fun normalizeSignatureApiUrl(raw: String): String =
        raw.trim().trimEnd('/').take(500)

}
