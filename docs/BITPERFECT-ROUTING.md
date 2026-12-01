# Bit-perfect output routing

Start here before changing which output a track uses. Code lives in `app/src/main/java/com/music/bitchord/playback/audio/bitperfect/`.

## Owners

| Piece | Job |
|---|---|
| `route/OutputRoutePlanner` | Pure function: device, settings and stream format become an ordered plan. The only place that decides eligibility. |
| `route/RouteMemory` | Failures learned while the app runs. |
| `route/OutputSupervisor` | One per sink: walks the plan, never retries a failed candidate within a stream. |
| `route/DeviceProfiles` | Per-device quirks as data (depth order, progress timeout). |
| `BitPerfectOutput` | Gathers device facts, opens the chosen candidate, publishes status and volume. |
| `BitPerfectAudioSink` | Holds decoded PCM until the device confirms it; replays it into the next candidate. |
| `BitPerfectRoutingSink` | Hands the retained PCM to normal output once no candidate is left. |

Transports open exactly the candidate they are given. Add no fallback inside one.

## Matrix

Normal output is always the last resort. **Exact** outputs keep the track's sample rate and depth (padding into a wider container is lossless). **Converting** outputs follow all exact ones, and only with "Convert for limited DAC" on.

| Active output | Setting | Exact, in order | Then converting |
|---|---|---|---|
| USB DAC, permission granted | Direct USB | Direct USB → Android mixer (Android 14+) → Direct PCM on the DAC | Direct USB |
| USB DAC, no permission or unapproved fixed volume | Direct USB | Android mixer (Android 14+) → Direct PCM on the DAC | none |
| USB DAC | Android USB (Android 14+) | Android mixer → Direct PCM on the DAC | Android mixer |
| Wired DAP output | Wired driver Auto | AAudio exclusive (Android 8.1+) → Direct PCM (Android 10+) | AAudio exclusive → Direct PCM |
| Wired DAP output | Wired driver Standard | none | none |
| Bluetooth, speaker, HDMI, other | any | none | none |
| any | Off | none | none |

- The output picker chooses the active device, else the newest connection (`OutputArrivals`, `AudioPathPlanner.resolveEffectiveBitPerfectMode`). With the order unknown at start, a USB DAC leads. A new connection drops an earlier pick. A DAC held by Direct USB counts as connected and stays in the picker. Android USB below Android 14 behaves as Direct USB.
- A converting step is offered only where that driver has no exact format to offer (AAudio, which cannot be asked, skips the exact format instead).
- A USB fallback from Direct USB, and Direct PCM on USB, never convert.
- Direct PCM needs Android to report direct support for the format; it needs no bit-perfect profile from the DAC.
- Software volume on Direct USB is reported as 100 / 100 Bit-Perfect at any level above silence.

## Direct PCM depth ladder

Exact: every supported depth that holds the source, at the track's rate, narrowest first (a 24-bit track tries 24, then 32). Converting (wired only): narrower depths at that rate, widest first, then up to three ranked sample rates in turn.

Steering (`DirectRouting`):

- **USB on its own:** no preferred device (a HiBy never plays a forced track); the route must be reported as USB.
- **USB with Bluetooth or a picked output:** pinned to the DAC.
- **Wired jack, no USB DAC attached:** no preferred device; the playback head proves progress even when Android reports no routed device.
- **Wired jack, USB DAC attached:** the jack is requested (a refusal is tolerated) and the output is accepted only once Android reports a wired route.

## Recovery

1. A candidate that refuses to open is recorded and the next one is tried in the same call.
2. Each transport's watchdog requires real playback progress (1.5 s for AudioTrack and AAudio). Written but unplayed audio does not count.
3. On a fault the sink closes the device at its last confirmed frame and replays the rest into the next candidate, waiting for Android to reclaim a released USB DAC (`UsbHandback`, at most 3 s).
   A Direct USB open that fails after claiming the DAC also waits, at least 500 ms, before the next candidate. A track that starts during a handback waits too.
4. With no candidate left, normal output takes the same retained audio.
5. A revoked policy (settings or permission changed under an open Direct USB stream) skips the ladder and goes to normal output.

## Memory

| Failure | Blocked until |
|---|---|
| Format rejected | a routing setting changes, the device is re-attached, or the app restarts |
| Stalled once | 5 minutes |
| Stalled again | as for a rejected format |
| Anything else | 30 seconds (and never again within the same stream) |

A failure blocked "as for a rejected format" is also saved for that DAC (`DacMemory`), until an app or Android update or **Reset saved DAC settings**. One-off failures are never saved. The probed capabilities of a built-in output are cached in `rechord_dac_capabilities`.

## DAC volume and saved settings

ReChord's volume applies to Direct USB and to the Android bit-perfect mixer, which ignores media volume. Every other Android output (USB Direct PCM, built-in jacks, AAudio, normal output) follows Android's media volume, and the app scales no samples there.

`DacMemory` keeps, per DAC (USB: vendor, product, serial; Android outputs: type, product name, address): ReChord volume, USB driver choice and lasting failures.

- The listener's saved level comes first, however loud or quiet. With none saved, Direct USB and the bit-perfect mixer start at 40%, raising a quieter DAC. Only levels the listener sets are saved; silence is not.
- Hardware volume is set before audio. A saved level the DAC refuses is replaced once by 40%. If that fails too, or the volume cannot be read, the app's volume applies at 40%.
- On close Direct USB opens the DAC's own volume fully, so the media volume alone sets the loudness afterwards.
- After Direct USB closes, and for a USB DAC new to Android's outputs (bit-perfect on or off), the media volume is lowered to at most 60% once Android drives the DAC. It is never raised. It is one request: if Android ignores it, playback carries on at the current volume. A DAC being unplugged is left alone. Built-in jacks are left alone.
- Not covered: an app killed during Direct USB cannot lower the media volume, and an output that ignores it without saying so plays at the DAC's full level.
- A USB output opening for a new DAC, driver, rate or depth, or after the DAC was released while idle or given to normal output, first plays silence (**Lead-in silence**, saved per DAC: off, 0.5 s by default, 1 s or 2 s). Position and verification start with the music. Same-format track changes and seeks add none.
- **Sample rate switching** (Direct USB, saved per DAC). **Keep DAC**, the default, parks a stopped stream at a seek, skip or format change: the interfaces stay claimed for up to 1.5 s and the next open only retunes them, confirming the volume first. Normal output, a policy change, detach, idle release, faults and the timeout close it fully. A failed retune claims the DAC afresh and is not saved as a failure. **Reconnect** always releases the DAC.
- A DAC without a saved driver uses the default driver.
- Until the DAC's serial number is readable, its settings are read under the model's name, where the latest choice is. A choice made while it is connected belongs to it.
- A declined USB permission is not saved.
- **Reset saved DAC settings** forgets everything and puts a connected DAC at 40% at once, without saving it. It is listed only while a USB DAC or wired output is attached.

## Ready indicator

Bit-perfect is reported not ready when the last stereo plan had no candidate. Other channel counts do not change it.

## Explaining a route

Why an output was passed over is written to the log, never to the screen. The Audio Pipeline's **Transport** row shows the path in use.

## Screen wording

Route and output texts stay positive; an ordinary fallback uses the existing labels. Say something negative only when it is really bad, such as nothing being able to play or muted output.
