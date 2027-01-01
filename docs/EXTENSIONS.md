# Extensions

An extension is compiled Android code that runs inside ReChord and can add to it, change it or replace parts of it. It is an ordinary APK file that is given to ReChord, never installed in Android.

Extensions are off until someone turns them on in **Settings → Extensions**. While they are off, none of their code is loaded and nothing in the app changes.

## For users

1. Open **Settings → Extensions** and turn on **Use extensions**.
2. Choose **Add from link** (an `https://` address of the APK) or **Add from file**.
3. Check the name, version, where it came from and its signature, then choose **Add**.

**An extension can do anything ReChord can.** That includes reading the accounts you are signed in to. Nothing checks what an extension does, so only add ones from people you trust.

- A file is checked again every time ReChord starts, and doesn't run if it has changed.
- An update has to be signed by whoever signed the version you have.
- A player layout from an extension is picked with the others, in the player or in **Settings → Appearance**. While its extension is off or missing, the layout you had before is shown, and yours comes back along with the extension.
- An extension that crashes ReChord is turned off. If ReChord closes twice in a row as it opens and it isn't clear why, all of them are.
- Extensions, and what they save, are not part of a backup.
- Turning one off takes effect at once. Its code leaves memory the next time ReChord starts.

## Writing one

[`samples/extension-hello`](../samples/extension-hello) is a complete extension: a card on Home, a page, a song menu action, a count that is kept, and one changed method. [`samples/extension-layout`](../samples/extension-layout) is a player layout. Copy the one closer to what you want and start from there.

### Build the sample

```bash
./gradlew :app:extensionSdkJar          # ReChord's classes, to compile against
./gradlew -p samples/extension-hello assembleRelease
./gradlew -p samples/extension-layout assembleRelease
```

The release APK has to be signed; the debug one already is, with your debug key. Keep the key: an update signed with another one is refused.

### The manifest

```xml
<application android:label="Hello">
    <meta-data android:name="rechord.extension.entry" android:value=".HelloExtension" />
    <meta-data android:name="rechord.extension.api" android:value="1" />
</application>
```

| Name | Meaning |
|---|---|
| `rechord.extension.entry` | The class to start. Required. It is public, has an empty constructor and implements `RechordExtension`. |
| `rechord.extension.api` | The API version it was written for. Required. The current one is 2, which added player layouts. Use the lowest that has what you need: a ReChord older than it refuses the extension. |
| `rechord.extension.minApp` | The oldest ReChord version code it works with. |
| `rechord.extension.maxApp` | The newest ReChord version code it works with. |

The package name is the extension's identity. Its label and version name are what the user sees. The file can be up to 64 MB.

### The versions have to match

An extension uses ReChord's own copy of Kotlin, coroutines, Compose and Media3, so declare all of them `compileOnly` and don't package your own. Use the versions ReChord is built with; the sample's `build.gradle.kts` has them.

ReChord's release build removes library code that nothing uses. Everything in ReChord itself is kept, along with Kotlin's standard library, coroutines, Compose (runtime, UI, foundation, animation and Material 3) and the Media3 `Player`: see [`app/proguard-extensions.pro`](../app/proguard-extensions.pro). A `NoSuchMethodError` or `NoClassDefFoundError` for a class of another library means it isn't there: package a library of your own under another name, or ask for the class to be added. Test against a release build of ReChord, because a debug build removes nothing.

### What the host gives you

`onLoad` gets an `ExtensionHost`. Everything added through it is taken away by itself when the extension is turned off; use `onUnload` for anything you changed another way.

| | |
|---|---|
| `host.ui.wrap(slot) { … }` | Draws your content in a slot. `Original()` puts back what was there; leave it out to replace it. |
| `host.ui.songAction(title, icon) { song -> … }` | A row in every song's menu. |
| `host.ui.page(id, title) { padding -> … }` | A page, listed in Settings → Extensions. Open it with `host.ui.openPage(id)`. The title is for that list; draw a heading of your own. |
| `host.ui.playerLayout(layout)` | A whole Now Playing layout. See below. |
| `host.ui.replacePlayerLayout(target, layout)` | The same, in place of one of ReChord's own. |
| `host.playback.listen(…)` | Song changed, playing or paused, song listened to, queue ended. |
| `host.playback.player` | The Media3 `Player`, on the main thread. |
| `host.hooks.intercept(method) { call -> … }` | Changes any method. See below. |
| `host.dataDir` | A folder of your own, kept through updates and deleted with the extension. |
| `host.context` | Your own resources. Inside your composables `stringResource` and the like already use them. |
| `host.scope` | A main-thread coroutine scope, cancelled when the extension is turned off. |

The slots are in [`UiSlot`](../sharedUi/src/jvmSharedMain/kotlin/com/rechord/extension/UiSlot.kt): the whole app, the top of Home, the player's seek bar, transport buttons, volume and actions, the bottom bar, the song menu and the main Settings page. The player slots are shared by every player layout. They have little room to spare, so keep additions there short, and check a small phone on its side. A phone on its side and a wide tablet have no bottom bar: the tabs move to the left edge and the mini player to the top bar, so nothing in that slot is drawn.

`onLoad` runs on the main thread before the first screen, so do slow work in `host.scope` on another dispatcher. If it throws, the extension is turned off and the error is shown on the Extensions page.

### Player layouts

A [`PlayerLayout`](../sharedUi/src/jvmSharedMain/kotlin/com/rechord/extension/PlayerLayout.kt) is offered next to ReChord's own layouts on phones and tablets. It draws:

- the **stage**, where the artwork goes. Upright it fills the whole player and goes on behind the controls; keep what matters inside `stagePadding`. On its side it has a half of its own that goes on to the edges of the screen, and `stagePadding` is what the camera cutout and navigation bar take of it.
- the **background**, if you replace it. Otherwise it is the usual one, coloured from the cover, in the player theme the user picks for your layout. To draw over it, call `StandardBackground()` in yours.
- the **controls**, if you replace them: the title, seek bar and buttons. `Title`, `SeekBar`, `Buttons` and `LyricsLine` are there to put them together from.

ReChord keeps everything else working: opening and closing, the lyrics and queue, swiping to another song, video, volume and the buttons at the bottom.

- **Seeking.** The standard controls have a seek bar. Set `seeksOnStage` if the stage can be used to seek, and they leave it out. If you replace the controls, one of the two has to be there. Consume the touches you seek with, or ReChord swipes to another song with them.
- **The buttons.** The standard controls have them in a row under the title. Set `buttonsInColumn` for a column at the right instead, as in Vinyl and Tape deck. `stagePadding` then ends at the title, so the stage reaches down beside the buttons; keep its right side clear of them. On its side the player always has the row.
- **What moves.** `progress()`, `swipeOffset()`, `openFraction()` and `coverAlpha()` change on every frame. Read them while drawing or in `graphicsLayer { }`, never straight in a composable.
- **The cover.** Put `Modifier.coverTarget(corner)` on it, and it flies there from the mini player as the player opens. Draw it with `coverAlpha()`, or it is seen twice on the way. Without a target it flies to the middle of the stage. If it is turned, or not a rounded square, give `coverTarget(corner) { open -> }` too: that runs on every frame of the flight, after ReChord has set the rounded shape, clip and opacity, so `rotationZ`, `scaleX`, `shape` or `alpha` set there win. Have it do nothing at 0, where the cover is the mini player's, and match the stage at 1. It isn't used for the small cover beside the lyrics or queue. If it throws, the cover flies as usual and the extension is turned off.
- **Resting.** Stop animations while `active` is false, keep still what doesn't have to move with `reduceAnimation`, and follow `graphics`, which is what the user's graphics quality allows.
- **Views.** One that draws by itself has to be a `TextureView`. A `SurfaceView` doesn't move or fade along with the player.
- **The preview.** `preview` is a drawable of yours, best a screenshot of the layout. None of your code runs in the picker for it.
- **A live preview.** To show the song that is playing, and how the user has set the layout up, give a `pictureKey` and draw the stage in `picture()`. ReChord puts it between its own background and controls. It keeps the finished cards, so `pictureKey` has to change with everything of yours that changes the picture, and what `LayoutPicture` says is the rest of it. It is called once the card is in front, on the main thread: do the work on another, and stop when it is cancelled. With null or an exception the card shows `preview`, so have one too.
- **Appearance.** With `hasAppearance`, the layout's options in Settings have a row that opens your `Appearance` page. ReChord draws the title; the rest is yours, scrolling included. Keep inside `contentPadding`, and save what the user picks in `host.dataDir`.
- **Theme and volume.** Settings has a player theme and **Hide volume bar** for each layout. ReChord applies both, and your layout in place of a built-in one has that one's. The theme changes only the standard background.
- **In place of a built-in one.** `replacePlayerLayout` shows a layout wherever the user has picked `target`. That one keeps its name in the picker, with your preview on its card, and is back as soon as the extension is off. Of several extensions replacing the same one, the one added last is shown. Widgets and Android TV keep the built-in one.
- **The id.** The user's choice is saved as your package name and the layout's `id`, so don't change either.

If a layout, its picture or its appearance page crashes ReChord, its extension is turned off, even when the crash was in native code or the app stopped responding. ReChord still closes that one time: an extension shares its process. Nothing says whose native code it was, so a native crash of ReChord's own while a layout is showing turns that layout's extension off too. It can be turned back on from the Extensions page.

### Native libraries

Package them in the APK, uncompressed, which is the default from `minSdk` 23. `System.loadLibrary` finds them. ReChord is built for `arm64-v8a`, `armeabi-v7a` and `x86_64`, and yours has to have the one that is running.

Android lets a library be loaded only once in a process, so your classes stay as they were when the extension is turned off and on again, along with whatever is in their static fields and in `object`s. Let go of everything in `onUnload`, and expect `onLoad` to be called again.

### Calling the rest of ReChord

Every class in ReChord can be used directly. Only `com.rechord.extension` is kept the same between versions: things are added to it, never changed or taken away. If you use anything else, expect to rebuild after an update, and set `maxApp` to the newest version you have tried.

### Changing methods

```kotlin
val formatTime = host.application.classLoader
    .loadClass("com.music.bitchord.ui.player.controls.PlayerControlsKt")
    .getDeclaredMethod("formatTime", Long::class.javaPrimitiveType)

host.hooks.intercept(formatTime) { call ->
    (call.proceed() as String).replace(":", "m ") + "s"
}
```

`call.args` can be changed before `proceed()`, and leaving `proceed()` out replaces the method. When several extensions change the same method, the one added last runs first.

Good to know:

- Check `host.hooks.isAvailable` first. Where Android doesn't allow it, `intercept` throws.
- Android copies short methods into the methods that call them. ReChord finds those callers in its own code and makes them notice the change. For callers in another extension, use `host.hooks.deoptimize(caller)`.
- Methods of Android itself can be changed, but calls made from inside Android may not notice.
- A method that only ever throws can be refused if too many places call it.
- A changed method is slower. Avoid ones that run for every frame or audio buffer.
- Changing a composable is fragile, because the Compose compiler adds parameters to it. Use a slot where there is one.
- The interceptor runs on whichever thread made the call. An exception in it goes to the caller.

### The hooking library

Hooks are made by [LSPlant](https://github.com/LSPosed/LSPlant), built from source in `extension-hook/` into a library of its own, `librechord_hook.so`. It supports Android 8 and later in ReChord. It needs CMake 3.31.6 from the SDK manager. Licences are in [NOTICE](../NOTICE).

> Part of the ReChord docs: see the [Documentation Map](../AGENTS.md#documentation-map).
