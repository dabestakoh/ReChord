---
trigger: glob
globs: "app/src/main/cpp/**, native/**, rust/**, rustCore/**"
---
# Native Rust, C++17, JNI & NDK Rules

- **Rust Core First (`rust/`, `:rustCore` → `librechord_core.so`):** Rust is the sole source of truth for SQLite WAL+FTS5 storage & Replay aggregation (`rechord-store`), audio tags/art/lyrics/playlists (`rechord-tags`), library scanning/splitting/dedup (`rechord-library`), real-time DSP/DSD/PCM/offline analysis (`rechord-dsp`), and MP4/CMAF/DASH/HLS download tooling (`rechord-download`). Never add duplicate Kotlin or C++ fallbacks for migrated Rust engines.
- **UniFFI & Raw JNI Hygiene (`rechord-ffi`):** Wrap raw JNI entry points (`dsp_jni.rs`) in `catch_unwind` (never panic across FFI), validate DirectByteBuffer/array bounds and alignment, and check `ExceptionCheck()` after any JVM callback. UniFFI Kotlin bindings are auto-generated into `rustCore/build/generated/source/uniffi/main/kotlin` by `:rustCore` Gradle tasks — **never** commit or generate duplicate bindings under `rustCore/src/main/java`.
- **JNI Security Audit:** Load the `android-jni-security` skill before modifying or auditing JNI boundaries (`rust/crates/rechord-ffi/**`, `jni/*.cpp`, `bitperfect/*.cpp`, `dsd/dst/**`).
- **C++17 / JNI Boundary Safety (`app/src/main/cpp/`, `native/`):** Validate every `jbyteArray`/`jfloatArray`/direct buffer pointer, offset, and length before dereferencing; guard against integer overflow on frame/byte calculations; never hardcode secrets or keys in native code.
- **JVM Exceptions & Reference Lifecycle:** Call `env->ExceptionCheck()` after any JNI call that can throw before invoking further JNI functions. Release `Get*ArrayElements`/`GetStringUTFChars` on every exit path, call `DeleteLocalRef` inside loops, and pair `NewGlobalRef` with `DeleteGlobalRef` on teardown. Never use a `JNIEnv*` across threads without attaching/detaching cleanly.
- **Real-Time Audio Thread Discipline:** Oboe (`bitchord_exclusive`), Direct USB (`usbdac`), Rust `rechord-dsp` (`ReChordDspNative`), and LoopMix (`bitchord_loopmix`) audio callbacks must be strictly lock-free, allocation-free, and non-blocking (no `malloc`/`new`, no blocking mutexes, no disk/network/JNI calls on the audio thread).
- **Build, ABI & Symbol Hygiene:** Preserve `-Wl,-z,max-page-size=16384` (16 KB Android 15+ page alignment), `-fvisibility=hidden`, and `bitperfect/exports.map` on shared libs. Keep remaining C/C++ targets scoped to `bitchord_exclusive` (Oboe/AAudio), `bitchord_dst` (LGPL-2.1 DST decoder), and `bitchord_loopmix` (`signalsmith-stretch`, `-ffast-math` allowed).

> Part of the ReChord docs: see the [Documentation Map](../../AGENTS.md#documentation-map).
