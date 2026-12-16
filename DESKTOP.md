# BitChord Desktop

The desktop app is a Compose Multiplatform application for Windows, Linux and
macOS. It shares the `:shared` module with Android (catalogue, streaming
resolution, lyrics, queue rules) and draws its player and pages from its own
`:desktopUi` module, so desktop redesigns never reach the phone. Playback runs
through the desktop audio engine (FFmpeg decode, Java Sound output, with an
optional native Windows output when its bridge library is built).

## Run it from source

Requirements: a **Java 21** JDK (`JAVA_HOME` pointing at it, or a Java 21
`java` first on `PATH`). The build targets the host operating system; pass
`-Pbitchord.target=<windows|linux|macos>` to build for another one.

```bash
./gradlew :desktopApp:run
```

On Windows use `gradlew.bat` from a shell that has the Java 21 JDK selected.

The app logs to `desktop.log` in its state directory
(`~/.local/state/bitchord/` on every platform) — check there first when
playback or sign-in misbehaves. Closing the window hides it to the tray and
playback continues; quit it from the tray icon.

## Test and compile

```bash
./gradlew :desktopApp:compileKotlin
./gradlew :desktopApp:test :desktopUi:jvmTest
```

## Portable Windows build

```bash
./gradlew :desktopApp:windowsPortable
```

This assembles `BitChord-<version>-windows-portable.zip` under
`desktopApp/build/distributions/`: the app jars, Windows natives and a
`BitChord.bat` launcher. The target machine needs a Java 21+ runtime on
`PATH` or in `JAVA_HOME`. Installer/package workflows (MSI/Exe, DMG, DEB/RPM,
AppImage) are not restored yet — run from source or use the portable zip.

## Optional native parts

Two small C++ bridges are built with CMake when it (and, on Windows, a MinGW
C++ compiler and Ninja) are on `PATH`:

- the Automix analyser library (`bitchord_analysis`), which feeds the desktop
  Automix transitions, and
- the Windows frame/media-controls bridges (`bitchord_window`,
  `bitchord_smtc`).

Without them the build logs a line saying so and skips them: audio still plays
through Java Sound, the window uses the standard frame, and Automix stays off.
Nothing else has to be installed first — FFmpeg, JavaCV and the ONNX runtime
ride in as build dependencies.
