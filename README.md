<div align="center">
  <img src="docs/screenshots/rechord-banner.jpg" alt="ReChord" width="880" />
  <p>
    <a href="https://github.com/dabestakoh/ReChord/releases"><img src="https://img.shields.io/github/v/release/dabestakoh/ReChord?style=flat-square&color=8B5CF6" alt="Latest Release" /></a>
    <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-F43F5E?style=flat-square" alt="License GPL-3.0" /></a>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-1F2937?style=flat-square" alt="Android 8.0+" />
    <a href="https://github.com/dabestakoh/ReChord/actions/workflows/preview-apk.yml"><img src="https://img.shields.io/badge/Preview-Develop%20APK-374151?style=flat-square" alt="Develop Preview APK" /></a>
    <a href="https://buymeacoffee.com/dabestakoh"><img src="https://img.shields.io/badge/Buy%20Me%20a%20Coffee-Support-FFDD00?style=flat-square&logo=buymeacoffee&logoColor=000000" alt="Buy Me a Coffee" /></a>
  </p>
  <p>
    <a href="https://github.com/dabestakoh/ReChord/releases">Releases</a> ·
    <a href="https://github.com/dabestakoh/ReChord/actions/workflows/preview-apk.yml">Preview Builds</a> ·
    <a href="https://github.com/dabestakoh/ReChord/issues">Issues</a> ·
    <a href="docs/RECHORD-STANDARDS.md">Engineering Standards</a> ·
    <a href="https://buymeacoffee.com/dabestakoh">Buy Me a Coffee</a>
  </p>
</div>

**ReChord** is an Android music player for YouTube Music, local Hi-Res libraries, and open custom audio sources, forked from [BitChord](https://github.com/kushagrasinghx/BitChord).

ReChord is not affiliated with or endorsed by YouTube, Google, Spotify, Apple, Qobuz, or other music services.

---

## Screenshots

### Now Playing Skins

<table width="100%">
  <tr>
    <th align="center" width="33%">Default</th>
    <th align="center" width="33%">Vinyl</th>
    <th align="center" width="33%">Poster</th>
  </tr>
  <tr>
    <td align="center" width="33%"><img src="docs/screenshots/now-playing-default.jpg" alt="Now Playing Default skin" width="230" /></td>
    <td align="center" width="33%"><img src="docs/screenshots/now-playing-vinyl.jpg" alt="Now Playing Vinyl skin" width="230" /></td>
    <td align="center" width="33%"><img src="docs/screenshots/now-playing-poster.jpg" alt="Now Playing Poster skin" width="230" /></td>
  </tr>
</table>

### Landscape

<table width="100%">
  <tr>
    <th align="center" width="33%">Default</th>
    <th align="center" width="33%">Vinyl</th>
    <th align="center" width="33%">Poster</th>
  </tr>
  <tr>
    <td align="center" width="33%"><img src="docs/screenshots/landscape-default.jpg" alt="Now Playing Default Landscape" width="280" /></td>
    <td align="center" width="33%"><img src="docs/screenshots/landscape-vinyl.jpg" alt="Now Playing Vinyl Landscape" width="280" /></td>
    <td align="center" width="33%"><img src="docs/screenshots/landscape-poster.jpg" alt="Now Playing Poster Landscape" width="280" /></td>
  </tr>
</table>

### Home, Queue &amp; Vinyl Studio

<table width="100%">
  <tr>
    <th align="center" width="33%">Home</th>
    <th align="center" width="33%">Queue (Familiar / Discovery)</th>
    <th align="center" width="33%">Vinyl Studio</th>
  </tr>
  <tr>
    <td align="center" width="33%"><img src="docs/screenshots/home.jpg" alt="ReChord Home screen" width="230" /></td>
    <td align="center" width="33%"><img src="docs/screenshots/queue-autoplay.jpg" alt="Queue with Familiar and Discovery Autoplay" width="230" /></td>
    <td align="center" width="33%"><img src="docs/screenshots/vinyl-studio.jpg" alt="Vinyl Studio 16 finishes" width="230" /></td>
  </tr>
</table>

### Audio Pipeline &amp; Local Hi-Res

<table width="100%">
  <tr>
    <th align="center" width="33%">Fidelity Score</th>
    <th align="center" width="33%">USB DAC Pipeline</th>
    <th align="center" width="33%">Local Music</th>
  </tr>
  <tr>
    <td align="center" width="33%"><img src="docs/screenshots/audio-pipeline-fidelity.jpg" alt="Audio Pipeline Fidelity Score" width="230" /></td>
    <td align="center" width="33%"><img src="docs/screenshots/audio-pipeline-dac.jpg" alt="Audio Pipeline USB DAC Output" width="230" /></td>
    <td align="center" width="33%"><img src="docs/screenshots/local-music.jpg" alt="Local Music Hi-Res library" width="230" /></td>
  </tr>
</table>

---

## How ReChord Differs from BitChord

ReChord is synced with upstream **BitChord 1.10.1** and builds on it with dedicated audiophile playback, custom downloads, redesigned Now Playing skins, and DAP/car head-unit optimizations.

| Area | ReChord Improvements &amp; Additions |
| --- | --- |
| **Bit-Perfect Audio &amp; USB DACs** | Automatic bit-perfect path planning across built-in hi-res jacks, DAP Direct Hi-Res PCM, HDMI eARC / Digital Line Out, Android 14+ USB, and **Direct USB (`libusb 1.0.30`)** up to 32-bit/384 kHz (with instant packet-time software volume for DACs without hardware volume). Gapless bit-perfect &amp; sample-rate switching with configurable **Lead-in silence**, per-DAC volume memory with safe caps, DAC hot-swap persistence, fast DAC release for other apps, **Force Dolby Atmos** override, accurate OEM Bluetooth codec labels (**LHDC**, **Samsung SSC**, **aptX**), **Fidelity Score** &amp; live Source → Decoder → DSP → Output pipeline badges (**Bit-Perfect** / **Original Quality**), 3-track lossless look-ahead, verified cached FLAC replay, and **Seamless Quality Upgrade** (OPUS → FLAC). |
| **Equalizer, ReplayGain &amp; Playback** | Upgraded **12-band manual Equalizer** with Preamp, Limiter, and custom saved presets; **ReplayGain** engine (**Off** / **Track** / **Album** / **Smart**) with preamp and clipping prevention; smooth **Fade on play, pause &amp; skip** with duration slider; and **Continue to next album** (local &amp; online). |
| **Downloads &amp; Path Templates** | Saves to public `Music/ReChord` by default, or pick any internal/SD card folder (SAF) or **Private (hidden)**. Customize song/album and playlist folder/file templates with tap-to-insert tag chips and live previews, per-playlist folders and storage-scoped copies, automatic cross-folder download deduplication, Album Artist tagging (M4A/FLAC/WebM), and SD unmount safety. |
| **Now Playing Skins &amp; Touch** | **Default**, **Vinyl** (16 finishes, machined tonearm with headshell-only seeking across phones/DAPs/car/foldables, landscape cropped vs. full-disc toggle, continuous spin with lyrics/queue open and fade enabled), and **Poster** (word-by-word lyrics, 60 fps curved rim visualizer, multi-line lyrics preview without Extras unlocked). Redesigned portrait &amp; landscape layout picker, full-width landscape headers, pre-warmed zero-flash cover/gradient transitions, smooth Vinyl record drop on DAPs, and real-time floating volume bar. |
| **Lyrics &amp; Romanization** | **Auto-romanize lyrics** (Japanese, Korean, Chinese, Hindi, Thai, Russian, Arabic, etc.), **lyrics share cards &amp; videos unlocked for everyone**, 4 Expanded Lyrics animation styles (*Rise and glow*, *Shimmer sweep*, *Word lift*, *Plain sweep*), per-song saved lyrics offset, one-tap **Auto-sync** with Undo, and multi-provider timing/language matching. |
| **Discovery &amp; Queue** | **Familiar vs. Discovery** Autoplay, **Rediscover** picks, **Search Add-ons Radio**, durable per-account taste memory, queue add/remove learning with Undo, **Play keeps shuffle** by default, and **Best Part** off by default. |
| **Local Music &amp; Playlists** | Dedicated bottom-bar **Local Music** (Explore moved into Home) with customizable 2-column glass **Menu** grid or classic **Tabs** layouts and optional **Local-only** app mode. Multi-folder indexing (internal, SD, USB drives) with automatic scan-time multi-side **`.cue` album splitting** (UTF-8 + legacy CJK/Cyrillic/European encodings), `.m3u`/`.m3u8`/`.pls`/`.xspf`/`.wpl` auto-import, drag-to-reorder playlists, and `.m3u8` export. Includes **Album Artists**, nested **Folders**, multi-disc grouping, **Recently Added**, **Recently Played**, **Most Played**, Hi-Res filter, 5-tier local artwork + optional moving cover art/logos, embedded tag editor, hide/restore/delete, compact contextual sorting, universal fast scroll bar / A–Z rail, WebDAV &amp; SMB streaming artwork, Apple Music / Spotify / YouTube Music link import, real-time playlist sync, and Liked Music reordering. |
| **Audio-First Video, Parties &amp; Cast** | Watch synchronized music videos in the Default skin without downgrading lossless FLAC audio, backed by resilient HLS + NewPipe video fallback, low-RAM fast-sync buffering, consistent *Prefer music-only* rules, and automatic resume. Cleaner manual-only Listen Together party queues, automatic joiner recovery after output errors or track end, Direct USB mid-track protection in parties, Wear OS / smartwatch playback controls, and hardened Cast/media session handling. |
| **DAP, Car &amp; Performance** | Adaptive car head-unit &amp; compact DAP layouts (side-by-side nav + mini-player, centered landscape drawers, height-capped dialogs, quick **Rotate** toggle), **Keep screen on** (**Off** / **Now Playing** / **Always**), and Android 13+ notification permission prompt. Faster cold start &amp; local library scanning, OOM &amp; low-memory cache hardening, shared shimmer skeletons, fade/slide navigation, smoother scrolling, true-black AMOLED &amp; Light themes, **Disable Blend Effects**, **Reduce Dynamic Blur**, and **Reduce Animation**. |
| **Open Add-Ons &amp; Privacy** | Compatible third-party add-on servers with **no device attestation gate**, structured title/artist matching (Qobuz &amp; MusicBrainz), and bulk URL import. **Reset listening stats** (with optional Local Music play history reset) and cross-fork compatible **Export / Import Data** (BitChord &amp; forks). **Intentional omissions vs. BitChord:** Last.fm scrobbling removed, local-only diagnostic log export (no report uploads), local backups (no Google Drive sync), offline-bundled AutoMix models, clean bottom tabs (no Radio tab), and no seasonal overlays. |

---

## Installation

Download a signed build from [Releases](https://github.com/dabestakoh/ReChord/releases), or grab an R8-optimized testing build from the [Develop Preview workflow](https://github.com/dabestakoh/ReChord/actions/workflows/preview-apk.yml).

| Build | Android Package | Purpose |
| --- | --- | --- |
| **Release** (`prodRelease`) | `com.music.rechord` | Daily listening (signed production builds) |
| **Preview** (`devRelease`) | `com.rechord.preview` | R8-optimized testing builds with CI build numbers and persistent signing key; installs side-by-side with Release |

Preview and Release use separate app data. In-place updates require a matching signing certificate.

---

## Build from Source

1. Clone this repository and open it in Android Studio (Android SDK, NDK 27, JDK 17).
2. Configure signing in `keystore.properties` (see `keystore.properties.example`) for release builds.
3. Build `:app:assembleDevRelease` (or `:app:assembleDevDebug`) for Preview, or `:app:assembleProdRelease` for Release.

See [ReChord Engineering Standards](docs/RECHORD-STANDARDS.md) and [Contributing Guide](CONTRIBUTING.md).

---

## Support ReChord

ReChord is free, open-source, and built with care for music lovers and audiophiles. If it makes your daily listening better, consider supporting development on [Buy Me a Coffee](https://buymeacoffee.com/dabestakoh) — it helps cover testing hardware and ongoing updates.

<a href="https://buymeacoffee.com/dabestakoh"><img src="https://img.shields.io/badge/Buy%20Me%20a%20Coffee-Support%20ReChord-FFDD00?style=for-the-badge&logo=buymeacoffee&logoColor=000000" alt="Buy Me a Coffee" /></a>

---

## Credits &amp; License

Based on [BitChord](https://github.com/kushagrasinghx/BitChord), with inspiration from [Auris](https://github.com/OreoMuncher45/Auris) and [Mochy Music](https://github.com/realidkroo/Mochy-Music).

Licensed under **GNU GPL-3.0**. See [LICENSE](LICENSE).
