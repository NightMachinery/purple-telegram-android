# Bluetooth play/pause diagnostics

To capture a missed press, play music in Purple, try the headset button, then
try play/pause in Android's media controls. Open **Purple Settings >
Diagnostics > Export diagnostic log** and share the exported
`purple-diagnostic-*.txt`. The capture runs automatically with all logging
toggles off. Note the approximate time of the missed press and whether the
system control worked. The relevant records begin with `PurpleMediaKeys:`.

The records identify the notification session (`player`, tagged
`telegramAudioPlayer`) and the browser session (`browser`, tagged
`TelegramMediaSession`). They show creation, activation, release, state and
action-mask changes, button code, down/up action and repeat count, and the
transport callback when one follows. Notification and legacy broadcast
controls appear as `music_receiver`. The call receiver logs whether the
VoIP service was present. A browser connection logs known Android media
client packages, including System UI and Android Auto. Other package names
are recorded as `other`. The browser service can be destroyed while its
process-wide session still exists. Sleep timer records distinguish a Play
deferred for preparation, redirected to a prepared item, or dropped after
its receipt expired. Records contain no media names or identifiers.

## What selects the recipient

Tapping a notification control targets the notification's session token or
uses its explicit broadcast. Media keys dispatched by Android go to the
system's selected session. The browser session publishes `STATE_NONE` and
the notification session publishes the current player state. AOSP Android 11
and 16 choose the first same-UID session whose playback activity matches
Android's audio playback monitor, then fall back to the highest-priority
same-UID session. A stably playing notification session matches active audio.
If the browser session does receive a single toggle, its state maps the toggle
to Play even when Purple's player is already playing. Code establishes that
failure path conditional on delivery. The logs show whether it occurred on
the device. [Android 11 routing](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-11.0.0_r1/services/core/java/com/android/server/media/MediaSessionStack.java)
[Android 16 routing](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-16.0.0_r1/services/core/java/com/android/server/media/MediaSessionStack.java)
[Android 11 browser resumption](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-11.0.0_r1/packages/SystemUI/src/com/android/systemui/media/ResumeMediaBrowser.java)

A single tap on `HEADSETHOOK` or `MEDIA_PLAY_PAUSE` waits for the double-tap
window. Playback state selects Play or Pause, and the session must advertise
the corresponding action or `ACTION_PLAY_PAUSE`. A double tap needs
`ACTION_SKIP_TO_NEXT` to call Next. Framework handling takes over from the
AndroidX callback on API 27 and newer. Android 6 uses a different, active
session priority list. The legacy `RemoteControlClient` branch runs only on
MIUI or HyperOS below Android 10 (see below); the music broadcast receiver
still handles notification actions. [AndroidX callback](https://developer.android.com/reference/android/support/v4/media/session/MediaSessionCompat.Callback#onMediaButtonEvent(android.content.Intent))
[Android 16 callback](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-16.0.0_r1/media/java/android/media/session/MediaSession.java)
[Android 6 routing](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-6.0.1_r81/services/core/java/com/android/server/media/MediaSessionStack.java)

## MIUI and HyperOS: the legacy session took the button

Upstream also turned the `RemoteControlClient` branch on for every MIUI or
HyperOS device. On a HyperOS phone (Android 14), that client and
`registerMediaButtonEventReceiver` made Android create two framework
`MediaSessionHelper` sessions for Purple, beside `telegramAudioPlayer`. The
legacy client set its playing state last, so Android chose it as the
media-button session. A live capture showed Bluetooth's `MEDIA_PAUSE` sent to
that session twice with no playback change, and Purple's diagnostic log of a
missed press had no `music_receiver` record: the press was dropped. Upstream 13.3.0 limits the MIUI case to Android 9 and
older, and Purple takes that line, so on Android 10 and newer
`telegramAudioPlayer` receives the keys.

## Source hooks

`MusicPlayerService` and `TelegramMediaSession` delegate session publication
and key logging to `PurpleMediaKeys`, which passes each key to the original
AndroidX handler. Their transport callbacks log before their normal work.
`MusicBrowserService`, `MusicPlayerReceiver` and `VoIPMediaButtonReceiver`
record events at their existing entry points. The existing diagnostic
export includes these ordered records, including repeated key receipts,
within the same bounded storage and write queue.

For device investigation, compare `adb shell dumpsys media_session` with
`adb shell cmd media_session dispatch headsethook` and `play-pause` while
playing and paused, before and after a media browser connection. Use a test
account and keep dumps private because Android may include media titles and
details from other apps.
