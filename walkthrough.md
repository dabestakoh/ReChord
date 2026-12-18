# Cassette Now Playing verification

The PR #49 fixes were applied on `feat/cassette-now-playing` and rebased onto the latest upstream `develop` available during this run. These images are binary screenshots captured from the original visible `Pixel_10_Pro` emulator with `adb shell screencap -p` and `adb pull`, after each screen had settled. The installed debug APK was rebuilt after the last source edit.

## Settings and layout picker

Searching for “cassette” exposes the layout, appearance, reel, and volume settings. Cassette's volume choice stays independent of Vinyl's. A long press on the live reel opens the layout picker.

![Cassette settings search](docs/qa/cassette/cassette_search_settled.png)

![Cassette layout selected in the picker](docs/qa/cassette/cassette_picker.png)

![Vinyl volume setting remains off after Cassette's was enabled](docs/qa/cassette/vinyl_volume_independent.png)

![Whole reels enabled in Cassette settings](docs/qa/cassette/whole_reels_enabled_settings.png)

![Long press on the live reel opens the picker](docs/qa/cassette/cassette_long_press_picker.png)

## Live player and appearance

The live player was inspected with the default centered cover, a gold full cover, and a gold whole reel cover. The narrow appearance editor uses two columns and its options scroll.

![Portrait Cassette with centered cover](docs/qa/cassette/cassette_live_portrait.png)

![Gold full-cover appearance](docs/qa/cassette/cassette_appearance_gold_full_rtl.png)

![Gold whole-reel cover on the live player](docs/qa/cassette/cassette_gold_whole_cover_live.png)

![Appearance editor at 560 by 360 dp](docs/qa/cassette/cassette_appearance_narrow_560x360.png)

## Landscape and right-to-left layout

The cropped and whole-reel landscape modes were checked on the phone. The cropped transport was also checked at a 560×360 dp display size. Hebrew right-to-left mode keeps artwork on the spindles and the Cassette controls clear of the reels in portrait and both landscape modes.

![Landscape cropped reels](docs/qa/cassette/cassette_landscape_cropped.png)

![Landscape whole reels](docs/qa/cassette/cassette_landscape_whole.png)

![Cropped landscape at 560 by 360 dp](docs/qa/cassette/cassette_narrow_560x360_cropped.png)

![Hebrew portrait with controls clear of the lower reel](docs/qa/cassette/cassette_rtl_portrait_final.png)

![Hebrew landscape cropped reels](docs/qa/cassette/cassette_rtl_landscape_cropped_final.png)

![Hebrew landscape whole reels](docs/qa/cassette/cassette_rtl_landscape_whole.png)

The cached Cassette screen also remained intact with Wi-Fi and mobile data disabled.

![Cassette player while offline](docs/qa/cassette/cassette_rtl_portrait_offline.png)

## Checks and limits

- Passed: `:shared:jvmTest`, `:sharedUi:jvmTest`, `:app:testDevDebugUnitTest`, `:app:assembleDevDebug`, `:tv:compileDevDebugKotlin`, and unsigned `:app:assembleDevRelease`.
- On the original emulator, track skip buttons, rapid double skip, settings persistence, long press, rotation, RTL, narrow landscape, and offline display were exercised. The user also confirmed horizontal swiping works.
- `adb shell cmd package compile -m verify -f com.rechord.preview` succeeded. The log check found zero `AndroidRuntime` or `dex2oat` errors and zero `Verification error` or fatal exception lines.
- The original emulator is Android 37.1; the requested `rechord_api36` image is unavailable locally. No physical hardware was tested. The signed arm64 release task requires the CI keystore, which is unavailable locally; the unsigned release build passed. Multi-turn reel seeking is covered by JVM tests; a live multi-turn gesture and the scrub timestamp pill were not confirmed through ADB input.
