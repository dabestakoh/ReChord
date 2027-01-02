package com.music.bitchord.data.settings

/**
 * Preferences an export must not carry — credentials, not configuration.
 * See [exportPrefs].
 */
internal val SECRETS = setOf(
    // Legacy keys kept excluded from backups so old credentials are never exported.
    "lastfm_session_key",
    "lastfm_api_key",
    "lastfm_secret",
    KEY_LISTENBRAINZ_TOKEN,
    KEY_SPOTIFY_SPDC_TOKEN,
)

/**
 * Preferences that describe *this device* rather than this configuration,
 * and so are neither exported nor overwritten by an import.
 *
 * [Downloads][com.music.bitchord.download.Downloads] keeps its record of
 * what is saved in this same preference file, and that record is a list of
 * files on this phone's storage. Carrying it into a backup would restore a
 * folder full of tracks that are not here; clearing it on import would leave
 * the files on disk with nothing pointing at them, which is worse — the
 * Downloads page would read as empty while the space stayed used.
 */
internal val DEVICE_LOCAL = setOf(
    "downloaded_tracks",
    "downloaded_tracks_metadata",
    "downloaded_track_copies",
    "downloaded_collections",
    "pending_download_jobs_v1",
    KEY_DOWNLOAD_FOLDER_URI,
    KEY_DOWNLOAD_LIKED_SONGS,
    KEY_LOCAL_MUSIC_FOLDER_URI,
    KEY_LOCAL_MUSIC_SCAN_MODE,
    KEY_LOCAL_MUSIC_FOLDERS,
    KEY_LOCAL_MUSIC_EXCLUDED_FOLDERS,
    KEY_LAST_VERSION_CODE,
    KEY_ONBOARDING_COMPLETE,
    "unlock_fingerprint",
    "unlock_checked_at",
    "unlock_device_id",
    "telemetry_last_ping_ms",
    "telemetry_retry_after_ms",
    "telemetry_fallback_id",
    KEY_FORCE_DOLBY_ATMOS,
    KEY_BUILT_IN_DAC_MODE,
    KEY_LOCAL_ALL_FILES_PROMPT_SHOWN,
    KEY_LOCAL_DISMISSED_DUPLICATE_SIGNATURES,
    KEY_JELLYFIN_DEVICE_ID,
)


internal const val DEFAULT_PERFORMANCE_REFRESH_RATE = 120

internal fun normalizePerformanceRefreshRate(value: Int): Int =
    value.takeIf { it in 50..240 } ?: DEFAULT_PERFORMANCE_REFRESH_RATE


internal const val KEY_QUALITY_LEGACY = "audio_quality"
internal const val KEY_QUALITY_WIFI = "audio_quality_wifi"
internal const val KEY_QUALITY_CELLULAR = "audio_quality_cellular"
internal const val KEY_UPGRADE_LENGTH_SLACK_SECONDS = "upgrade_length_slack_seconds"
internal const val KEY_QUALITY_DOWNLOAD = "audio_quality_download"
internal const val KEY_WIFI_ONLY_DOWNLOADS = "wifi_only_downloads"
internal const val KEY_EXPORT_DOWNLOADS = "export_downloads"
internal const val KEY_DOWNLOAD_SAVE_MODE = "download_save_mode"
internal const val KEY_DOWNLOAD_FOLDER_URI = "download_folder_uri"
internal const val KEY_DOWNLOAD_TEMPLATE = "download_template"
internal const val KEY_DOWNLOAD_PLAYLIST_TEMPLATE = "download_playlist_template"
internal const val KEY_SYNC_DOWNLOADED_PLAYLISTS = "sync_downloaded_playlists"
internal const val KEY_DOWNLOAD_LIKED_SONGS = "download_liked_songs"
internal const val KEY_CROSSFADE = "crossfade_seconds"
internal const val KEY_PLAYBACK_FADE_MS = "playback_fade_ms"
internal const val KEY_SMART_FADE = "smart_fade_enabled"
internal const val KEY_AUTOMIX_ART_TRANSITION = "automix_art_transition"
internal const val KEY_AUTOMIX_MINI_ART_TRANSITION = "automix_mini_art_transition"
internal const val KEY_SLEEP_TIMER_FADE_OUT = "sleep_timer_fade_out"
internal const val KEY_AUTOMIX_PERFORMANCE_MODE = "automix_performance_mode"
internal const val KEY_AUTOMIX_STYLE_PRESET = "automix_style_preset"
internal const val KEY_AUTOMIX_LOUDNESS_MATCH = "automix_loudness_match"
internal const val KEY_AUTOMIX_HARMONIC_AWARE = "automix_harmonic_aware"
internal const val KEY_AUTOMIX_LIVE_BADGE = "automix_live_badge"
internal const val KEY_AUTOMIX_SMART_QUEUE_ORDER = "automix_smart_queue_order"
internal const val KEY_SKIP_SILENCE = "skip_silence"
internal const val KEY_OUTPUT_PCM_MODE = "output_pcm_mode"
internal const val KEY_BIT_PERFECT_MODE = "bit_perfect_mode"
internal const val KEY_LAST_USB_DRIVER = "last_usb_bit_perfect_driver"
internal const val KEY_WIRED_HIRES_DRIVER = "wired_hires_driver"
internal const val KEY_BUILT_IN_DAC_MODE = "built_in_dac_mode"
internal const val KEY_USB_ALLOW_FIXED_VOLUME = "usb_allow_fixed_volume"
internal const val KEY_TV_COMPANION_VOLUME_CONTROL = "tv_companion_volume_control"
internal const val KEY_CONVERT_FOR_LIMITED_DAC = "convert_for_limited_dac"
internal const val KEY_USB_DSD_MODE = "usb_dsd_mode"
internal const val KEY_USB_COMPATIBILITY_MODE = "usb_compatibility_mode"
internal const val KEY_USB_STRICT_CLOCK_VERIFICATION = "usb_strict_clock_verification"
internal const val KEY_USB_BUFFER_PROFILE = "usb_buffer_profile"
internal const val KEY_LOUDNESS_NORMALIZATION = "loudness_normalization"
internal const val KEY_REPLAYGAIN_MODE = "replaygain_mode"
internal const val KEY_REPLAYGAIN_PREAMP_DB = "replaygain_preamp_db"
internal const val KEY_REPLAYGAIN_PREVENT_CLIPPING = "replaygain_prevent_clipping"
internal const val KEY_LOUDNESS_OFF_ON_SPEAKER = "loudness_off_on_speaker"
internal const val KEY_DOLBY_ATMOS = "dolby_atmos"
internal const val KEY_FORCE_DOLBY_ATMOS = "force_dolby_atmos"
internal const val KEY_ATMOS_FOLDED_MIGRATED = "dolby_atmos_folded_v1"
internal const val KEY_DIRECT_SOURCE_STREAM = "direct_source_stream"
internal const val KEY_SEAMLESS_QUALITY_UPGRADE = "seamless_quality_upgrade"
internal const val KEY_SPATIAL_AUDIO = "spatial_audio"
internal const val KEY_EQ_ENABLED = "equalizer_enabled"
internal const val KEY_EQ_MODE = "equalizer_mode"
internal const val KEY_EQ_TONE_X = "equalizer_tone_x"
internal const val KEY_EQ_TONE_Y = "equalizer_tone_y"
internal const val KEY_EQ_FOCUSED = "equalizer_focused"
internal const val KEY_EQ_BALANCE = "equalizer_balance"
internal const val KEY_EQ_BANDS = "equalizer_bands"
internal const val KEY_EQ_BANDS_LEGACY_7 = "equalizer_bands_legacy_7"
internal const val KEY_EQ_PREAMP_DB = "equalizer_preamp_db"
internal const val KEY_EQ_AUTO_PREAMP = "equalizer_auto_preamp"
internal const val KEY_EQ_LIMITER = "equalizer_limiter"
internal const val KEY_EQ_CUSTOM_PRESETS = "equalizer_custom_presets"
internal const val KEY_EQ_PEQ_PROFILES = "equalizer_peq_profiles"
internal const val KEY_EQ_ACTIVE_PEQ_ID = "equalizer_active_peq_id"
internal const val KEY_EQ_AUTO_SWITCH_BY_DEVICE = "equalizer_auto_switch_by_device"
internal const val KEY_EQ_DEVICE_PROFILES = "equalizer_device_profiles"
internal const val KEY_SPEED = "playback_speed"
internal const val KEY_PITCH_SEMITONES = "playback_pitch_semitones"
internal const val KEY_TUNING_432HZ = "playback_tuning_432hz"
internal const val KEY_CONCERT_TUNING = "playback_concert_tuning"
internal const val KEY_THEME = "theme_mode"
internal const val KEY_ACCENT_STYLE = "accent_style"
internal const val KEY_APP_BACKDROP_STYLE = "app_backdrop_style"
internal const val KEY_APP_FONT = "app_font"
internal const val KEY_AUTOPLAY = "autoplay"
internal const val KEY_FILTER_AI_MUSIC = "filter_ai_music"
internal const val KEY_AI_FILTER_ALLOWLIST = "ai_filter_allowlist"
internal const val KEY_SHUFFLE_ENABLED = "shuffle_enabled"
internal const val KEY_PLAY_RESETS_SHUFFLE = "play_resets_shuffle"
internal const val KEY_CONTINUE_NEXT_ALBUM = "continue_next_album"
internal const val KEY_REPEAT_MODE = "repeat_mode"
internal const val KEY_NERD_STATS = "show_nerd_stats"
internal const val KEY_SECURE_DNS_MODE = "secure_dns_mode"
internal const val KEY_SECURE_DNS_CUSTOM_URL = "secure_dns_custom_url"
internal const val KEY_BEST_PART = "show_best_part"
internal const val KEY_LISTEN_TOGETHER_BUTTON = "show_listen_together_button"
internal const val KEY_CACHE_LIMIT = "audio_cache_limit_bytes"
internal const val KEY_REDUCE_ANIMATION = "reduce_animation"
internal const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
internal const val KEY_ONBOARDING_COMPLETE = "onboarding_complete"
internal const val KEY_HIGH_PERFORMANCE_MODE = "high_performance_mode"
internal const val KEY_PERFORMANCE_REFRESH_RATE = "performance_refresh_rate"
internal const val KEY_STOP_ON_TASK_REMOVED = "stop_on_task_removed"
internal const val KEY_PLAY_ALONGSIDE_OTHER_APPS = "play_alongside_other_apps"
internal const val KEY_HIDE_VOLUME_BAR = "hide_volume_bar"
internal const val KEY_HIDE_VINYL_VOLUME_BAR = "hide_vinyl_volume_bar"
internal const val KEY_HIDE_POSTER_VOLUME_BAR = "hide_poster_volume_bar"
internal const val KEY_HIDE_TAPE_DECK_VOLUME_BAR = "hide_tape_deck_volume_bar"
internal const val KEY_HIDE_SPEAKER_VOLUME_BAR = "hide_speaker_volume_bar"
internal const val KEY_HIDE_SPECTRUM_VOLUME_BAR = "hide_spectrum_volume_bar"
internal const val KEY_POSTER_VISUALIZER = "poster_visualizer"
internal const val KEY_POSTER_INTERACTIVE_LYRICS = "poster_interactive_lyrics"
internal const val KEY_POSTER_WORD_ZOOM = "poster_word_zoom"
internal const val KEY_POSTER_ANIMATED_ARTWORK = "poster_animated_artwork"
internal const val KEY_VINYL_LANDSCAPE_FULL_DISC = "vinyl_landscape_full_disc"
internal const val KEY_TAPE_DECK_WHOLE_REELS = "tape_deck_whole_reels"
internal const val KEY_TAPE_DECK_REELS_LEVEL = "tape_deck_reels_level"
internal const val KEY_PER_SONG_LYRICS_OFFSETS = "per_song_lyrics_offsets"
internal const val KEY_HIDE_STATUS_BAR_IN_PLAYER = "hide_status_bar_in_player"
internal const val KEY_HIDE_SONG_STATUS = "hide_song_status"
internal const val KEY_HIDE_LYRICS_PREVIEW = "hide_lyrics_preview"
internal const val KEY_LYRICS_CARD_LOGO = "lyrics_card_logo"
internal const val KEY_SHOW_QUEUE_HISTORY = "show_queue_history"
internal const val KEY_SWIPE_TO_PLAY_NEXT = "swipe_to_play_next"
internal const val KEY_DONT_REPEAT_SUGGESTIONS = "dont_repeat_suggestions"
internal const val KEY_PREFER_MUSIC_ONLY = "prefer_music_only"
internal const val KEY_HIDE_RECENTS = "hide_recents"
internal const val KEY_HIDE_HOME_VIDEOS = "hide_home_videos"
internal const val KEY_HIDE_TOP_PICKS = "hide_top_picks"
internal const val KEY_HIDE_HOME_MOODS = "hide_home_moods"
internal const val KEY_SQUARE_VIDEO_THUMBNAILS = "square_video_thumbnails"
internal const val KEY_VIDEO_SQUARE_ASPECT = "video_square_aspect"
internal const val KEY_SMART_VERSION_ALIGNMENT = "smart_version_alignment"
internal const val KEY_REDUCE_BLUR = "reduce_dynamic_blur"
internal const val KEY_DISABLE_BLEND_EFFECTS = "disable_blend_effects"
internal const val KEY_LIQUID_GLASS = "liquid_glass"
internal const val KEY_GLASS_PERFORMANCE = "glass_performance"
internal const val KEY_PROGRESSIVE_BLUR = "progressive_blur"
internal const val KEY_LYRICS_BLUR = "lyrics_blur"
internal const val KEY_LYRICS_OFFSET_MS = "lyrics_offset_ms"
internal const val KEY_TRANSLATION_LANGUAGE = "translation_language"
internal const val KEY_AUTO_TRANSLATE_LYRICS = "auto_translate_lyrics"
internal const val KEY_AUTO_ROMANIZE_LYRICS = "auto_romanize_lyrics"
internal const val KEY_SWAP_TRANSLATED_LYRICS = "swap_translated_lyrics"
internal const val KEY_ANIMATED_CANVAS = "animated_canvas"
internal const val KEY_GRAPHICS_SHADOWS = "graphics_shadows"
internal const val KEY_DETAILED_TEXTURES = "detailed_textures"
internal const val KEY_MOTION_FRAME_RATE = "motion_frame_rate"
internal const val KEY_AURORA_BACKDROP = "graphics_aurora_backdrop"
internal const val KEY_AMBIENT_CHROME = "graphics_ambient_chrome"
internal const val KEY_COLORED_SHADOWS = "graphics_colored_shadows"
internal const val KEY_AUDIO_VISUALIZER = "graphics_audio_visualizer"
internal const val KEY_CANVAS_OVER_CELLULAR = "canvas_over_cellular"
internal const val KEY_DISABLE_SPOTIFY_CANVAS = "disable_spotify_canvas"
internal const val KEY_SPOTIFY_CANVAS_AUTO_HIDE = "spotify_canvas_auto_hide"
internal const val KEY_PRIORITIZE_SPOTIFY_CANVAS = "prioritize_spotify_canvas"
internal const val KEY_SIGNATURE_API_ENABLED = "signature_api_enabled"
internal const val KEY_SIGNATURE_API_URL = "signature_api_url"
internal const val KEY_FULL_BLEED_ARTWORK = "full_bleed_artwork"
internal const val KEY_NATIVE_ASPECT_ARTWORK = "native_aspect_artwork"
internal const val KEY_FULL_BLEED_DETAIL_ARTWORK = "full_bleed_detail_artwork"
internal const val KEY_DETAIL_MESH_BACKGROUND = "detail_mesh_background"
internal const val KEY_NOW_PLAYING_LAYOUT = "now_playing_layout"
internal const val KEY_NOW_PLAYING_EXTENSION_LAYOUT = "now_playing_extension_layout"
internal const val KEY_EXTENSION_LAYOUT_THEMES = "extension_layout_themes"
internal const val KEY_EXTENSION_LAYOUT_HIDE_VOLUME = "extension_layout_hide_volume"
internal const val KEY_LYRICS_STYLE = "lyrics_style"
internal const val KEY_SHOW_TOTAL_DURATION = "show_total_duration"
internal const val KEY_SEEKBAR_STYLE = "seekbar_style"
internal const val KEY_PLAYER_THEME = "player_theme"
internal const val KEY_VINYL_PLAYER_THEME = "vinyl_player_theme"
internal const val KEY_POSTER_PLAYER_THEME = "poster_player_theme"
internal const val KEY_TAPE_DECK_PLAYER_THEME = "tape_deck_player_theme"
internal const val KEY_SPEAKER_PLAYER_THEME = "speaker_player_theme"
internal const val KEY_SPECTRUM_PLAYER_THEME = "spectrum_player_theme"
internal const val KEY_LEGACY_MESH_GRADIENT = "legacy_mesh_gradient"
internal const val KEY_LAST_PLAYER_SCREEN = "last_player_screen"
internal const val KEY_SYNCED_LYRICS = "synced_lyrics"
internal const val KEY_LYRICS_SOURCES = "lyrics_sources"
internal const val KEY_LYRICS_SOURCES_SEEN = "lyrics_sources_seen"
internal const val KEY_LYRICS_SOURCE_ORDER = "lyrics_source_order"
internal const val KEY_PAXSENIX_API_KEY = "paxsenix_api_key"
internal const val KEY_REPLAY_GENRES = "replay_genres"
internal const val KEY_FILTER_NON_MUSIC_AUDIO = "filter_non_music_audio"
internal const val KEY_SHOW_CACHE_FOLDER = "show_cache_folder"
internal const val KEY_LOCAL_MUSIC_SORT = "local_music_sort"
internal const val KEY_DOWNLOADED_MUSIC_SORT = "downloaded_music_sort"
internal const val KEY_LIBRARY_SORT = "library_sort"
internal const val KEY_LIBRARY_SHELF_SORTS = "library_shelf_sorts"
internal const val KEY_DETAIL_SONG_SORTS = "detail_song_sorts"
internal const val KEY_LOCAL_MUSIC_VIEW_TYPE = "local_music_view_type"
internal const val KEY_DOWNLOADED_MUSIC_VIEW_TYPE = "downloaded_music_view_type"
internal const val KEY_LIBRARY_VIEW_TYPE = "library_view_type"
internal const val KEY_LIBRARY_SHELF_VIEW_TYPES = "library_shelf_view_types"
internal const val KEY_ARTIST_SHELF_VIEW_TYPE = "artist_shelf_view_type"
internal const val KEY_LOCAL_MUSIC_FOLDER_URI = "local_music_folder_uri"
internal const val KEY_LOCAL_MUSIC_SCAN_MODE = "local_music_scan_mode"
internal const val KEY_LOCAL_MUSIC_FOLDERS = "local_music_folders"
internal const val KEY_LOCAL_MUSIC_EXCLUDED_FOLDERS = "local_music_excluded_folders"
internal const val KEY_LOCAL_LEGACY_SCAN_MODE = "local_legacy_scan_mode"
internal const val KEY_LOCAL_MUSIC_MIN_DURATION_SEC = "local_music_min_duration_sec"
internal const val KEY_LOCAL_MUSIC_IGNORED_URIS = "local_music_ignored_uris"
internal const val KEY_LOCAL_MUSIC_TAG_OVERRIDES = "local_music_tag_overrides"
internal const val KEY_LOCAL_ALL_FILES_PROMPT_SHOWN = "local_all_files_prompt_shown"
internal const val KEY_WEBDAV_URL = "webdav_url"
internal const val KEY_WEBDAV_USERNAME = "webdav_username"
internal const val KEY_SMB_HOST = "smb_host"
internal const val KEY_SMB_SHARE = "smb_share"
internal const val KEY_SMB_BASE_PATH = "smb_base_path"
internal const val KEY_SMB_USERNAME = "smb_username"
internal const val KEY_JELLYFIN_URL = "jellyfin_url"
internal const val KEY_JELLYFIN_USERNAME = "jellyfin_username"
internal const val KEY_JELLYFIN_USER_ID = "jellyfin_user_id"
internal const val KEY_JELLYFIN_DEVICE_ID = "jellyfin_device_id"
internal const val KEY_SUBSONIC_URL = "subsonic_url"
internal const val KEY_SUBSONIC_USERNAME = "subsonic_username"
internal const val KEY_PINNED_PLAYLISTS = "pinned_playlists"
internal const val KEY_PINNED_SPEED_DIAL = "pinned_speed_dial"
internal const val KEY_FAVORITE_LOCAL_ARTISTS = "favorite_local_artists_json"

internal const val KEY_LISTENBRAINZ_ENABLED = "listenbrainz_enabled"
internal const val KEY_LISTENBRAINZ_TOKEN = "listenbrainz_token"
internal const val KEY_LISTENBRAINZ_PRIMARY_ARTIST_ONLY = "listenbrainz_primary_artist_only"
internal const val KEY_SPOTIFY_SPDC_TOKEN = "spotify_spdc_token"
internal const val KEY_SPOTIFY_LIKED_SYNC_AUTO_ENABLED = "spotify_liked_sync_auto_enabled"
internal const val KEY_SPOTIFY_LIKED_SYNC_WIFI_ONLY = "spotify_liked_sync_wifi_only"
internal const val KEY_SPOTIFY_VIEW_TYPE = "spotify_view_type"
internal const val KEY_SPOTIFY_SORT = "spotify_sort"
internal const val KEY_SPOTIFY_PINNED_ITEMS = "spotify_pinned_items"

internal const val KEY_DISCORD_USERNAME = "discord_username"
internal const val KEY_DISCORD_NAME = "discord_name"
internal const val KEY_DISCORD_AVATAR = "discord_avatar"
internal const val KEY_DISCORD_RPC_ENABLED = "discord_rpc_enabled"
internal const val KEY_DISCORD_USE_DETAILS = "discord_use_details"
internal const val KEY_DISCORD_SHOW_AUDIO_QUALITY = "discord_show_audio_quality"
internal const val KEY_DISCORD_SHOW_OUTPUT_DEVICE = "discord_show_output_device"
internal const val KEY_DISCORD_ARTWORK_SOURCE = "discord_artwork_source"
internal const val KEY_DISCORD_ADVANCED_MODE = "discord_advanced_mode"
internal const val KEY_DISCORD_STATUS = "discord_status"
internal const val KEY_DISCORD_ACTIVITY_TYPE = "discord_activity_type"
internal const val KEY_DISCORD_ACTIVITY_NAME = "discord_activity_name"
internal const val KEY_DISCORD_BUTTON_1_TEXT = "discord_button_1_text"
internal const val KEY_DISCORD_BUTTON_1_VISIBLE = "discord_button_1_visible"
internal const val KEY_DISCORD_BUTTON_2_TEXT = "discord_button_2_text"
internal const val KEY_DISCORD_BUTTON_2_VISIBLE = "discord_button_2_visible"
internal const val KEY_DISCORD_INFO_DISMISSED = "discord_info_dismissed"
internal const val KEY_LAST_VERSION_CODE = "last_version_code"
internal const val KEY_LIBRARY_SCROLL_STYLE = "library_scroll_style"
internal const val KEY_LOCAL_MUSIC_LAYOUT = "local_music_layout"
internal const val KEY_LOCAL_IGNORE_ARTICLES = "local_ignore_articles"
internal const val KEY_LOCAL_HUB_HIDDEN_CATEGORIES = "local_hub_hidden_categories"
internal const val KEY_APP_MODE = "app_mode"
internal const val KEY_LOCAL_MUSIC_RESPECT_NOMEDIA = "local_music_respect_nomedia"
internal const val KEY_LOCAL_CHECK_DUPLICATES_ON_SCAN = "local_check_duplicates_on_scan"
internal const val KEY_LOCAL_DISMISSED_DUPLICATE_SIGNATURES = "local_dismissed_duplicate_signatures"
internal const val KEY_HOME_SECTION_ORDER = "home_section_order"
internal const val TAPE_DECK_REEL_FINISH = "tape_deck_reel_finish"
internal const val TAPE_DECK_COLOR_MODE = "tape_deck_color_mode"
internal const val TAPE_DECK_CUSTOM_COLOR = "tape_deck_custom_color"
internal const val TAPE_DECK_TAPE_COLOR = "tape_deck_tape_color"
internal const val TAPE_DECK_ALBUM_COVER = "tape_deck_album_cover"
internal const val SPEAKER_CONE_FINISH = "speaker_cone_finish"
internal const val SPEAKER_COLOR_MODE = "speaker_color_mode"
internal const val SPEAKER_CUSTOM_COLOR = "speaker_custom_color"
internal const val SPEAKER_FULL = "speaker_full"
internal const val SPEAKER_MOVE_WITH_MUSIC = "speaker_move_with_music"
internal const val SPECTRUM_COLOR_MODE = "spectrum_color_mode"
internal const val SPECTRUM_STYLE = "spectrum_style"
internal const val SPECTRUM_CUSTOM_COLOR = "spectrum_custom_color"
internal const val SPECTRUM_SHOW_PEAK_HOLD = "spectrum_show_peak_hold"
internal const val VINYL_COLOR_MODE = "vinyl_color_mode"
internal const val VINYL_FINISH = "vinyl_finish"
internal const val VINYL_CUSTOM_COLOR = "vinyl_custom_color"
internal const val VINYL_SECONDARY_COLOR = "vinyl_secondary_color"
internal const val KEY_SEEK_INCREMENT_SECONDS = "seek_increment_seconds"
internal const val KEY_DOUBLE_TAP_ARTWORK_TO_SEEK = "double_tap_artwork_to_seek"
const val MIN_SEEK_INCREMENT_SECONDS = 1
const val MAX_SEEK_INCREMENT_SECONDS = 20
const val DEFAULT_SEEK_INCREMENT_SECONDS = 10



