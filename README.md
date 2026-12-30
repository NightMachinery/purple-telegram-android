## Purple Telegram

A personal fork of Telegram for Android that adds **Work Mode**. The desktop
counterpart lives at https://github.com/NightMachinery/tdesktop and the shared
logic both clients build on lives at https://github.com/NightMachinery/purple-core.

Purple Telegram installs **alongside** official Telegram: it ships under its own
application id, `org.purple.telegram`, with its own contacts account type and its
own launcher entry, so both apps can be signed in at the same time.

### Test infrastructure

Private build-machine notes live in the private purple-build repo; when it is cloned at ~/.purple-build, see ~/.purple-build/readme.md.

Android app-specific adapters and product tests remain here.

### Pinned music

Open a chat or forum topic's menu and choose **Download all pinned songs**. The
dialog starts with one music song before and one after each pinned song; each
number can be set from 0 to 20. It also includes the other songs in a pinned
album by default. The action searches all pinned messages, including those not
yet loaded in the chat. In an ordinary migrated group it also searches the old
group. Repeated songs are queued once into Telegram's managed document media
directory, which the chat player recognizes, rather than the phone's public
Music or Downloads folders. Complete files left in Telegram's general cache
by older versions of this action are moved into that media directory safely.
Downloads continue after
the dialog or chat closes. The download job limits itself to two concurrent
tracks and retries server rate-limit failures after a cooldown. Its completed
count reflects complete files at the path the chat player uses,
including songs already downloaded by another chat action. Partial transfer
files do not count. Failed tracks can be retried without fetching completed
ones again. Completed tracks are checked again when a job is viewed, so removed
files become cache-only entries or retryable failures. A download that stops
without a callback is retried after its loading operation disappears. The
progress row and job state last only until the app process ends. Starting the
action again after an app restart searches again and reuses complete cached files.

While a job exists for the open chat or topic, a progress row sits in the
chat's top panel, below the pinned message. It shows the job's state
(searching, downloading, paused, rate-limited with a countdown, or finished),
how many songs are downloaded out of those selected, and the active and failed
counts. Its buttons pause or resume the job (pausing only stops new songs from
starting), retry failed songs or a failed search, and dismiss a finished job.
A song whose message carries no downloadable file counts as failed but cannot
be retried: Retry appears only while a failed search or at least one failed
download can be tried again, and leaves such songs failed.
The row reappears when the chat is reopened, for as long as the app process
keeps the job. Files found only in the older general cache count as incomplete
until moved to the path the chat player uses.

Tap the progress row to open **Pinned song files**, a page listing every
selected song with its title (or filename), artist, and either its duration
once downloaded or its transfer state, progress and failure reason. The search
button filters by title, artist and original file name; clearing or closing
the search shows every song again, and live download updates keep the query
and scroll position. Tapping a song closes the page and scrolls the chat to
that song's message, in the old group's history for a migrated group; it
never starts playback. The round button plays or pauses a downloaded song
through Telegram's normal player, and the next and previous controls then move
through the downloaded songs the page showed when playback started, in the
chat's message order rather than the page's order. Songs that are queued,
downloading, failed or only in the older cache show a progress ring instead
and cannot be played. Each retryable failed song has its own Retry button; the
row's Retry button still retries all failed songs.

Selection uses Telegram's music classification: non-voice audio document
attributes and its MIME fallbacks for FLAC, OGG, and Opus. Generic audio
documents without those attributes can be excluded even when named MP3 or M4A.

### Media playback

Choose **Add to playlist** on a music message to save it to an existing
playlist or create one with the selected songs. [Playlists](docs/playlists.md)
covers Undo, sync and offline storage.

In the audio player, open **⋮ → Show only pinned songs** to search and play
the chat’s pinned tracks. **Show all songs** restores the chat queue.

Sleep timer behavior and current qualification limits are documented in
[Sleep timer](docs/sleep-timer.md).

The design is [docs/media-design.md](docs/media-design.md) (F1-F3 on Android).

**Double-tap restarts.** Double-tap a playing or paused voice message's play
button, or a round video message's circle, to play it again from 0:00. The
first tap still does what it always did (pause, resume or play), so a playing
message pauses for a moment and then restarts; waiting on every single tap for a
possible second one would slow down the common case. A message that is not the
one playing, one still downloading and a view-once message are left to
Telegram's own handling. Double-tap to react still works outside the circle and
the button. `PurpleMediaRestart` decides; `ChatMessageCell` has one early return
at the top of `didClickedImage` (the round's circle) and one at the top of
`didPressButton` (the voice play button), each declining unless it handles that
kind of tap, so a tap that the first hands on to the second is counted once.

**The floating round.** A round video message that leaves the chat keeps
playing in Telegram's floating round (`RoundVideoPip` and `FloatingHost`), over the chat list,
other chats and Settings. A single tap on it still pauses or resumes, and
dragging it still moves or dismisses it. A double tap restarts it from 0:00,
like a double tap on the round in the chat and a double click on the Desktop
floating player (restart wins the double gesture on both clients). A long press
(held without moving far enough to drag, acting on release) opens the message:
the chat scrolls to it when it is on top, otherwise it opens at the message, by
the same route the player bar at the top of a screen uses, so Work Mode's
chat-open policy applies as it does there. A deleted message, a chat of another
account on top, or a round played from a channel's admin log leaves the long
press as upstream's plain tap. `PurpleRoundPip` decides; the PiP's
`onTouchEvent` has one line in its `ACTION_UP` tap branch that passes the press
length and clears the playing message when Purple handled the tap, so upstream's
toggle is skipped while its drag reset and edge snap still run.

When the voice queue starts a round that is not on screen, the chat no longer
jumps to it after you scrolled away. Upstream floats a starting round only when
your finger scrolled the previous one away or a floating round already exists;
otherwise, when the queue advanced to a round within five messages, it scrolled
the chat to that round even if you had scrolled elsewhere (for example while a
voice message played), and a round starting farther away played with its
picture off screen. Now a starting round goes to the floating round, except that
an automatic advance still scrolls while you are reading the queue (a message
within those five is on screen). The next voice message never scrolled the chat
upstream, and still does not. Ordinary videos keep upstream's behaviour. This
decision is made only when a round starts playing; a reply-quote, search or
scroll-to-bottom jump while a round already plays is left to upstream (which
floats it only if the list is measured again after the jump's scroll animation)
and is on the device checklist.
This is the one hook that widens an existing upstream line instead of adding
one: `ChatActivity.updateTextureViewPosition`'s condition
`checkTextureViewPosition || MediaController.getInstance().isPiPShown()` gains
`|| purple.roundLeavesToPip(messageObject, needScroll)`. The PiP-or-scroll
choice is a single if/else-if, so there is no place for an early return that
would not change the branch around it.

**Private-chat voice queue.** Purple Settings > Media playback > **Keep the
voice queue to the other person** (on by default) is `[playback]
private_chat_queue_p` in settings.toml, app-wide, so it syncs with the file. In
a one-to-one chat (a user, a bot or a secret chat; not Saved Messages or a
service chat), when you start playing the other person's voice or round
message, the automatic "play next" plays only their messages and skips yours,
including a voice message you record while listening. Starting on your own
message, in Saved Messages, in a group or in a channel plays everything as
before. "Theirs" is Telegram's direction: a message they forwarded to you is
theirs. The setting is read when you start playing, so changing it applies
from the next manual play. The rule is purple-core's (`purple_playback.h`),
reached through `PurpleCore.voiceQueueKeeps`; `PurpleVoiceQueue` keeps what the
last manual play decided. Hooks: one guarded `continue` in
`ChatActivity.createVoiceMessagesPlaylist`'s loop (through `PurpleChatHooks`),
which every manual play goes through, and one in the `didReceiveNewMessages`
append loop of `MediaController.didReceivedNotification`, the first Purple line
in `MediaController`. Known limit: a voice playlist started from a profile's
shared-media Voice tab is built elsewhere, so while an earlier confined queue
of the same chat is still the remembered one, your own new messages are not
appended to it live.

The after-voice queue and music-return choices are described in
[voice and round continuation](docs/voice-continuation.md).

### Media recording

**Send voice and text.** With live transcription enabled, the microphone button
beside Send as text sends the recording with the displayed transcript as its
caption. It works in the live transcript overlay and the field, including
edits made in the field and the paused voice preview. Long-press for silent or
scheduled sending where those options are available. The button waits for text
to appear and is disabled while an enhancement is pending.

When a caption cannot hold the transcript, Purple sends the voice first and
replies to it with the text. Long transcripts split at paragraph, line, or word
boundaries where possible. If the transcript needs more than three parts, the
reply carries it in a text file. Chats with active slow mode require the
transcript to fit in the caption for immediate sending. The action is hidden
when text or voice sending is restricted or the recording is view-once.

The VoiceLive views add the action beside Telegram's text-send control.
`ChatActivityEnterView` routes it through the ordinary voice preview send,
including audio trimming and send options. Acknowledgement hooks in
`SendMessagesHelper` and `SecretChatHelper` let the fallback reply to the voice
after delivery and chain subsequent parts.


The design is [docs/media-recording-design.md](docs/media-recording-design.md)
(F6-F11 and extras). Android carries the voice continuity dock (F7/F8), the
in-chat round bubble fallback (F6), F9 and F10. See
[recording continuity](docs/recording-continuity.md) for round-compose typing,
strip controls, recipient replacement and device qualification. Cross-chat round
capture remains unshipped.

Round Send waits for the encoder's ready boundary before completed-bin handoff.
A timed-out or failed finalization preserves a recovered or raw Recording bin
item. Bin retries keep the account identity selected at action start through
all delayed send steps; replacing that account slot leaves the recovery item
owned. V2 error/discard snapshots now reserve their recovery paths before
renaming and bind delayed work to the original capture, so restart and a newer
recording preserve separate owners.

**Floating video message size (F4).** A video message floating outside its chat
uses the in-chat diameter by default. Purple Settings > Media playback >
**Floating video message size** offers **Same as in chat** and **Custom**.
Custom sets 20% through 95% of the screen’s short side. The preview shows
what fits with screen margins and marks Telegram’s 120 dp diameter. The
setting syncs with `settings.toml`. See the [playback settings](docs/media-design.md#f4-the-floating-round-keeps-its-in-chat-size).

**Seek back and forward (F9).** The audio player strip at the top of a screen
(`FragmentContextView`, where a playing voice, round or music message shows)
gains two buttons left of the speed button, "−10" and "+10", that jump the
playing message back or forward. The step is chosen in Purple Settings > Media
playback > **Seek step** (5, 10, 15 or 30 s), which is `[playback] seek_step`
in settings.toml: `"5s"`, `"10s"` (the default), `"15s"` or `"30s"`; anything
else warns and keeps 10 s. It is app-wide and syncs with the file. Choosing a
step in the row relabels every open strip at once, and a press always uses the
current step. A seek starts from the player's live position and uses the
player's own duration, so a paused round moves on every press and a music file
with a wrong duration tag still steps by the full step. A seek before the start goes to 0:00; a
seek forward stops one second before the end, so the queue does not advance by
surprise, and inside that last second it stays put. Headsets, car systems and
watches get the same step: the media session now advertises rewind and fast
forward, and the session's default media-button handling maps the headset's
rewind and fast-forward keys to them. The session also carries two custom
actions, "Back N s" and "Forward N s" at the current step, which the system
media controls (the notification and lock screen on Android 13 and later) draw
as seek buttons; for a voice or round message they take the empty previous and
next slots. Music has no seek buttons in the system controls: its previous,
next, shuffle and repeat stay as upstream shows them, and the strip buttons and
headset keys still seek. Older Android versions build the notification's buttons from
upstream's own action list, so they show no seek buttons. The expanded player
keeps upstream's long-press rewinding. Keyboard shortcut commands for seeking
are Desktop only; on Android, hardware media keys (a keyboard's or headset's
rewind and fast-forward) do the same through the media session. `PurpleSeek`
computes the target and seeks through `MediaController.seekToProgressMs`;
`PurpleCore.seekStepSeconds` reads the step from purple-core.
`PurpleRecordingStrip` is the strip's per-instance helper (the recording dock
will share it); its buttons take their colour from the theme on each draw, so
they follow a day and night switch. The 48dp player row gives each seek button
a 48dp square target, using the player title color. Titles end before the seek
controls, including when speed, close or play controls are absent, in LTR and
RTL. See [player strip layout](docs/player-strip-layout.md).

Upstream files it touches, and why:

- `FragmentContextView`: a per-instance helper, a style visibility hook, a
  measurement hook after upstream's title and speed decisions, and a height
  hook for 48dp audio rows. The helper owns physical control and title bounds;
  it restores stock bounds when leaving the audio style.
- `MusicPlayerService`: one `actions |= PurpleSeek.sessionActions(playbackState)`
  line at each of the two places that build the session's state (the
  notification and `updatePlaybackState`), which adds the rewind and
  fast-forward actions and the two seek custom actions; `onRewind` and
  `onFastForward` in the session callback, each a one-line call to
  `PurpleSeek.step`; and one early return at the top of `onCustomAction` for
  the seek custom actions. The file calls `PurpleSeek` five times, so it imports
  it once.

The media-playback host suite pins these hooks and runs the seek targets and
the real `seekStepSeconds` bridge over the host core library.

**Crash-safe recordings and the Recording bin (F10).** A voice or video
message that was being recorded when the app crashed, or was killed, is found
at the next start and put in the **Recording bin** (Purple Settings > Media
recording), together with recordings you discarded. From the bin you can play
an item, send it to its original chat or another one, save it to Downloads, or
delete it; Clear bin empties it. Items are deleted automatically after
`[recording] bin_keep` (12 h, 24 h, 48 h by default, 7 days, or never:
`"12h"`, `"24h"`, `"48h"`, `"7d"`, `"off"`), at start and once an hour.
`keep_discarded_p` (default on) is what sends a discarded recording to the bin
instead of deleting it. Both are rows of Purple Settings > Media recording.
Completed rounds waiting for payment or queueing stay in the Recording bin.
If you dismiss payment confirmation or the Stars sheet, use the bin to retry
or save the recording. The camera is released once the bin owns a synced copy.

**Longer local rounds.** Media recording settings offer a local 1, 3 or 5 minute
limit, defaulting to one minute. Longer takes prepare circle parts by default;
review shows the part count before sending. One ordinary full-length video is a
secondary option. The full original stays in the bin under its retention policy.
See [long-round-recording.md](docs/long-round-recording.md) for format limits and
verification scope.

- **The registry.** `PurpleRecordingRegistry` keeps
  `files/purple-recordings/recordings.json`, one entry per recording (account
  slot, chat, topic and reply ids, kind, start, the file, and a state:
  recording, unsent, recovered or unrecoverable). Every change is written
  atomically (a synced temporary file, then a rename). The chat comes from the
  chat screen's `PurpleChatHooks`, which registers its class guid; the entry is
  written on upstream's `recordStarted`. The ids stay in Purple's directory and
  never reach the diag log, which gets counts and states only.
- **Voice needs no upstream hook.** Upstream's recorders already write voice to
  disk as they record; what a crash loses is the file's link to a chat, and V2
  deletes its temporary file on a clean release. One second after
  `recordStarted` the registry takes the newest recorder-named file in
  `MEDIA_DIR_AUDIO` (V2's `audio_recording_voice_*.ogg`, legacy's
  `<time>_*.ogg`) and holds it open. `audioDidSent` without a draft means it was
  sent, and the entry goes; with a draft it paused into upstream's voice draft.
  A stop followed by upstream deleting the file is a discard: the bytes are
  still readable through the held descriptor and are copied into the bin.
- **Recovery.** At start, an entry still recording belongs to a crash. A file
  that is already a finished recording (an Ogg stream that ended) ended cleanly
  and is left to upstream; a missing one is dropped; any other moves into
  `files/purple-recordings/bin/` (out of Telegram's cache, which "Clear cache"
  empties) and is finalised by purple-core's Ogg finaliser (`FinaliseOggFile`:
  cut after the last good page, end-of-stream flag, duration from the granule).
  What cannot be made playable is kept raw as "Could not be recovered" until
  auto-clear, so it can still be saved.
- **The orphan scan** runs once per install, for recordings that crashed
  before Purple kept a registry: V2's temporary voice files and unfinished
  `.ogg` recordings in `MEDIA_DIR_AUDIO`, and recorder-named `.mp4` files with
  `ftyp` and `mdat` but no `moov` in `MEDIA_DIR_DOCUMENT`, `files/cache` and
  the files directory, become "Unknown chat" items. Finished files are never
  touched. The marker is device-local.
- **Sending from the bin** uses upstream's routes: a voice document with the
  waveform and duration through `SendMessagesHelper`, as
  `MediaController.stopRecordingInternal` builds it. The file first moves out
  of the bin into the directory upstream sends from. A reply whose message no
  longer exists is dropped. A chat the running Work Mode preset hides is shown
  as "Hidden chat" and opened through the stock route instead of sent to;
  secret-chat items are never offered "Send to another chat" or "Save to
  Downloads".
- **Ending from preview.** Upstream announces nothing when a paused recording
  is sent or discarded from its preview. `PurpleRecordingSessions` ends it at
  the next recording in that chat; a missing file is not taken for a discard
  (a V2 round sent after a trim is remuxed and its old file erased). A voice
  discard from preview is detected positively instead: upstream clears the
  chat's voice draft (`2voicedrafts_<account>` preferences, watched with a
  listener, no upstream line), and a cleared draft whose file is deleted is a
  discard, kept in the bin; with the file still there it was sent. A legacy voice resume records
  into a new segment and keeps the joined file before it as its own entry, so
  a crash after a resume recovers both parts as separate items. A voice stop counts as a discard only if upstream deleted the file and
  sent nothing within 15 s. A send queued just before a crash leaves a clean
  Ogg file, which the next start leaves to upstream.
- **Ids.** Besides the settings rows (0x70750501-0x70750506), the bin uses
  0x70750510 for its Clear bin item and 0x70750600-0x707506ff for its rows.

`PurpleRecordingStore` holds the rules and is plain Java over purple-core
(`PurpleRecordingCore`: the Ogg finaliser and page walker, and `BinItemExpired`
for auto-clear), so the recording host suite runs it on real Opus files that
ffmpeg encodes at test time. F10 voice touches no upstream file.

**Round videos (F10 round).** The sent file keeps upstream's `MP4Builder`
layout; crash safety is a sidecar journal, `<file>.pjr`, written by
`PurpleRoundJournal`. Its config header (track formats and the codec
configuration) is written once at the start; then the samples are appended as
one batch every `[recording] round_journal` interval (Purple Settings > Media
recording > **Video message crash safety**: Off, 1 s by default, 2 s or 5 s),
from the muxer's own thread. Off still writes the config header, so repair
works. Every record is encoded by purple-core, and the journal is synced every
5 s only where the recorder's `MP4Builder` syncs too. A write that fails (a
full disk) stops the journal quietly, with one `journal_stopped` diag line; the
recording continues.

Recovery (`PurpleRoundRecovery`) asks purple-core's `RecoverRound`: the
journal's exact samples, then a scan of the media data for the rest, timed on
the audio clock. Raw AAC frames carry no length, so the scan measures them with
the AAC measure shim (FFmpeg's decoder, `purple_jni/aac_measure.cpp`), which is
compiled with the recovery bridge into upstream's native library because that
library links avcodec. The result is rebuilt through upstream's own
`MP4Builder` (`createMovie`, `addTrack`, `writeSampleData(..., false)`,
`finishMovie`), so it has the layout upstream sends; the H.264 profile and
level for the avcC box are read from the recorded SPS. A partial result is
marked "Partly recovered"; a round with no config header (no journal) is kept
raw. Rounds are sent from the bin through the standard round-video send path: a
`VideoEditedInfo` with `roundVideo` and no trim, through
`SendMessagesHelper.prepareSendingVideo`.

The registry handles rounds like voice, except that the file comes from the
journal's registration instead of a directory listing. The Camera2 recorder
registers once per output generation. The registry tracks the newest file and
flushes its journal on preview. Cancel snapshots the file before native erase.
Send keeps the entry in `sending` until the file has its index.

Checked against the source: `MP4Builder` writes a split `mdat`'s 16-byte
header in place before that box's first sample (`writeSampleData`,
`writeNewMdat`) as a placeholder (size 16, `mdat`, eight zero bytes) that
`flushCurrentMdat` patches later, so a crash never leaves a reserved header the scanner cannot read. Still
to confirm on a device: whether a resumed V2 generation contains the retained
prefix (the design's spike), and the planned corpus check of real rounds
truncated at random offsets.

Upstream files it touches, and why:

- `Mp4Movie`: one call at the top of `addTrack` and one at the top of
  `addSample` into `PurpleRoundJournal`, which returns at once for any movie
  that was not registered (video conversions, the camera screen, stories).
  `MP4Builder` keeps the sample table only in memory, and these two methods
  are where every sample's offset and time pass.
- `RoundVideoMp4Writer` registers each Camera2 output after `movie.setCacheFile`,
  passing the writer's split and sync flags.

The recording host suite pins these hooks, runs the journal from real
`Mp4Movie` calls and reads it back with purple-core, and recovers rounds
recorded through the real `MP4Builder` (synthetic H.264-shaped video and real
AAC frames ffmpeg encodes at test time, at a camera rate that drops from 30 to
15 fps), comparing the rebuilt sample tables byte for byte with what
`finishMovie` wrote. It needs ffmpeg (with libopus) and libavcodec's
pkg-config files on the host; `android.media.MediaFormat` and
`MediaCodec.BufferInfo` come from small host stand-ins in
`tests/recording/host_stubs`.

**Crash capture into the diagnostic log (F11).** Crashes, Purple's or
upstream's, land in the always-on diagnostic log, so exporting it after a crash
replaces asking for a device log. `PurpleCrashCapture.start` runs right after
`super.onCreate()` in `ApplicationLoader.onCreate`, the one upstream line this
adds, so a crash in the rest of start-up is captured too. It installs an
uncaught exception handler that chains to the one set before it (upstream's
`BuildVars` installs one only when its logs are on; whichever comes second
calls the other), and on API 30 and later reads the exit reasons Android kept
since the last start (`ApplicationExitInfo`, at most 16).

- A Java crash is written at crash time, synchronously with an fsync, to
  `files/purple-diagnostics/pending-crash.log` (bounded at 64 KB), because the
  log's writer thread dies with the process. The next start first renames it
  to `pending-crash.log.taken-<time>`, so a crash during collection goes to a
  fresh pending file, then moves the taken records into the log; a
  `REASON_CRASH` exit within 10 s of one joins the same record. The taken
  files are deleted, and the last handled exit time is remembered, only when
  every line was written, so a full disk loses nothing (at most four taken
  files wait for a retry). A death between the write and the delete logs the
  records again on the next start: a duplicate over a lost record.
- The collector thread starts before `ApplicationLoader.onCreate` has set up
  `AndroidUtilities`, so it never touches `FileLog`, `AndroidUtilities` or
  `ApplicationLoader`, and crash lines are not mirrored to `FileLog`. It first
  preloads the handler's classes, so the handler runs on loaded code in a
  dying process.
- A native crash (API 31 and later) is read from its tombstone, the protobuf
  that `getTraceInputStream()` returns, by a small reader without
  dependencies, from at most its first 1 MB (the threads come before the
  memory maps, logs and open files): signal and code names, the class of the abort message (such
  as `jni_error` or `fortify`, never its text), a memory error's tool and type,
  and the crashing thread's top 12 frames. Frames in the app's own libraries
  (`libtmessages.*`, `libpurplecore*`, `libQt6Core*`) keep the library's base
  name and the relative pc in hex, and the record names each such library's
  build id once, so the frames can be symbolised against the build's
  unstripped libraries. Any other library is `system`, without a pc.
- An ANR keeps the main thread's state and its top 12 frames; lock lines and
  other threads are skipped. Its trace is streamed and reading stops at the end
  of the main thread's block (at most 1 MB). Each exit's record is built as its
  trace is read, so start-up never holds more than one trace.
- Every other exit reason (low memory, a user stop and the others) is one
  `crash exit` line: reason, status, importance, whether it was the main
  process, and PSS and RSS in MB.

A record reads `crash start reason=... signal=...`, its `crash exit` line,
`crash library` lines, one `crash frame n=3 at=org.telegram.ui.ChatActivity.onPause line=30303`
line per frame (and `crash cause` lines with three frames each for a Java
exception's causes), then `crash end frames=12`. Exception messages are dropped
entirely; a class outside `org.telegram`, `android`, `androidx`, `java`,
`javax`, `kotlin` and `com.google` is `other`, in Java frames and in the
native frames of compiled or JIT Java code alike; names that are not ASCII Java
identifiers are `invalid`; synthetic lambda suffixes are dropped and line
numbers are clamped counts. At most five records are written per start, and
the rest are counted in one `crash repeated count=n` line. The factories that
build these lines (`frame`, `nativeFrame`, `library`, `signal`, `codeName`) are
in `PurpleDiagLogStore`, and the host suite `crash-capture`
(`TMessagesProj/jni/purple_jni/tests/recording/`) runs the scrubbing, a
synthetic tombstone (and every truncation of it), an ANR trace, the pending
file, the merge and the limit on the AGP-compiled classes, and pins the hook.
Each section prints its own counter with its own floor.

Known follow-ups from the F11 review (`docs/review-f11.md` on `review-f11`),
not yet done:

- Collection is not atomic across a death: the lines are written, then the
  taken files deleted, then the cursor saved, so a death in between logs the
  same records again (chosen: a duplicate over a lost record).
- Both caps keep the oldest records: the five-record limit and the 64 KB
  pending file. Keeping the newest would suit a crash loop better.
- A Java crash and its `REASON_CRASH` exit are joined only within 10 s; the
  system can record the death later, which splits one crash in two.
- Parsing details: an ANR `native:` frame of `memfd:jit-cache (deleted)` gives
  `fn=deleted`; a tombstone without the crashing thread's id falls back to the
  first thread without marking it; a native crash without a tombstone prints
  `abort=none` where the abort is unknown.
- Release Java frames are R8-renamed and have no line table: archive each
  release's `mapping.txt` next to its unstripped libraries.

### Keep Media per chat

The chat menu shows how long this chat's cached media is kept, for example
**Keep Media: 1 week (default)** or **Keep Media: Forever (this chat)**. Tapping
it offers the same choices as Settings, and sets or deletes an exception for
this chat alone; the setting for all chats of its type is never changed from
here. Cache cleanup applies the per-chat choice to files whose download
recorded this chat as their owner. Older or shared files without that record
follow general retention instead. The cache size limit can remove files with
finite retention earlier; an explicit Forever exception protects files
attributed to that chat from that limit. Cleanup classifies supergroups as
channels. A supergroup follows the Channels setting, and its exception is
stored in the Channels list even though Settings lists supergroups under
Groups. The entry is also offered inside forum topics, where it controls the
whole chat, including all its topics, since Keep Media has no per-topic
setting. It is not offered in secret chats, channel comment threads, scheduled
messages, or other special chat modes.

### Storage used by a chat

**Storage used by this chat**, next to Keep Media in the chat menu, opens
Telegram's Storage Usage screen and, once its scan finishes, the existing
per-chat sheet with this chat's files by type and its cleanup controls. In a
group migrated to a supergroup, the sheet also includes files attributed to
the old group, and clearing them updates both chats' rows on the Storage Usage
screen. Only files whose download recorded one of these chats as their owner
are counted, so older files and files shared with other chats may be missing.
When no files are attributed to the chat, a message says so instead of showing
an empty sheet. The screen behind the sheet still shows storage for all chats.
The entry appears in the same chats as Keep Media.


Per-chat opening is coordinated by one `PurpleChatStorage` per Storage screen.
It reads the original dialog and migration arguments, waits for the original
parent, pause and transition conditions, and handles the request once before
showing a sheet or the existing empty-cache alert. The stock Settings screen,
sheet creation, avatar action and cleanup stay in CacheControlActivity.

CacheControlActivity keeps the helper field, argument read, entity publication,
transition and resume hooks. Its stock void sheet method also captures a small
attempt receipt for the delegate and reports the original single `showDialog`
return. A sheet-stack success may leave `visibleDialog` unchanged, so that
field cannot establish whether the sheet opened. The receipt retains the
original combined entity and own/migrated parts for cleanup after the stock
mutation; a later entity publication cannot replace those references. The
no-argument row update and sheet method have package access for this helper.

After a merge, verify cached-chat opening, merged migrated-chat cleanup of both
parts, the zero-cache alert, showing once across a transition, and unchanged
manual Settings storage actions on the actual application.

### Upstream hook maintenance

Purple behavior lives in its own helpers. Retained upstream hooks and their
longer rationale are tracked in the [merge checklist](docs/upstream-merge.md#retained-upstream-rationale)
and the hook baseline. Run `purple/upstream-hooks.sh report --lines` after a
refactor to find remaining comments and review the affected feature checks.

Native Purple build definitions live in `TMessagesProj/jni/purple_jni/purple.cmake`.
The upstream CMake entry point includes them in its existing directory context,
so relative source paths and target settings keep their original meaning.

### Settings document imports

`PurpleSettingsImport` owns opening a settings document or starting its download.
`ChatActivity` delegates its message, instant-button and menu hooks through
`PurpleChatHooks`. The helper also labels the existing apply action for settings
documents, while theme and language files continue through their upstream paths.

### Send receipt ownership

`PurpleSendReceipt` and the per-account `PurpleSendReceipts` own sync send
completion. A new send registers its unique staged path before enqueueing preparation;
message creation transfers that receipt to the local message id. Registration,
lookup, transfer and removal use the same account lock. Preparation captures
that account's generation before it is queued. Account cleanup advances the
generation, cancels old receipts and clears bound ids, so a later login can
reuse local ids. Old pending entries remain as invalidation markers until their
owner's queued cleanup removes them; the UI handoff rejects those old entries.
A duplicate pending path is refused without replacing the earlier receipt.
The existing FIFO UI handoff consumes a live registration before its preparation
cleanup runs.
Retries already have a local id and register directly under that id, so a
retry cannot consume an unrelated pending preparation. Finish removes a receipt
before invoking it outside the lock. Terminal delivery also requires the exact
originating message object captured by that send, so a late callback or storage
continuation cannot consume a new lifetime's reused local id. Internal
`processSentMessage` callers pass that captured owner through a thin overload;
the original id-only bookkeeping entry point cannot select a Purple receipt.
UI cancellation can receive a message deserialized from history, so it matches
that logical send by account, negative local id, dialog and the unique staged
attachment path retained at bind or retry. It never falls back to a bare id;
asynchronous completion still requires the exact originating object.
Cancellation and errors report id zero;
confirmed sends report the server id. The MIME override is account-specific and
applies only while a Purple preparation owns that path.

`SendMessagesHelper.prepareSendingDocumentInternal` and its four live upstream
call sites retain the upstream signature. Only the thin Purple preparation call
needs to follow future signature changes. `PurpleSyncTelegramClient` forwards
the same absolute staged path and adapts its receipt to the public interface.
Native send, cancel, retry, startup resend and ordinary document/GIF/music MIME
cases remain required; host checks do not establish device behavior.

### Delete my messages

Open **Delete my messages…** in a group's menu to preview and delete your own
messages for everyone. Combine date, content, origin, replies and pinned
protection, then check the newest matches before confirming. Follow progress
or cancel from the dock. [Details](docs/delete-my-messages.md).

### Building

Compile where the required toolchain is available.

Private build-machine notes live in the private purple-build repo; when it is cloned at ~/.purple-build, see ~/.purple-build/readme.md.

Install Android SDK 36 with build-tools 36.0.0, Android NDK 27.2.12479018, a
compatible JDK/Gradle environment, and Qt 6 for Android arm64 before building.
Keep enough free disk space for the SDK, NDK, Qt, Gradle caches, native
intermediates, and APK outputs.

Create a `local.properties` at the repository root — it is gitignored and must
never be committed:

```properties
sdk.dir=/path/to/Android/sdk
TELEGRAM_APP_ID=1234567
TELEGRAM_APP_HASH=0123456789abcdef0123456789abcdef
PURPLE_QT_ANDROID=/path/to/qt/6.7.3/android_arm64_v8a
```

`PURPLE_QT_ANDROID` points at a Qt 6 for Android (arm64) prefix: the Work Mode
core is the same C++ the desktop fork uses (the `purple-core` submodule under
`TMessagesProj/jni/purple`) and links Qt Core, which ships inside the APK. The
official binaries come without an account through
[aqtinstall](https://github.com/miurahr/aqtinstall):
`aqt install-qt mac android 6.7.3 android_arm64_v8a -O /path/to/qt` on macOS.
On an optional Linux worker, use the `all_os` host instead, because the `linux`
host lists no Android archive for 6.7.3:
`aqt install-qt all_os android 6.7.3 android_arm64_v8a -O /path/to/qt`.

Get the `api_id` / `api_hash` pair from https://my.telegram.org/apps. They are
injected into `BuildConfig` at build time, so no credential is ever hardcoded in
the source. A standalone build without them fails immediately with a message
saying so.

The native tree, jlatexmath and purple-core are git submodules, so after
cloning run `git submodule update --init --depth 1` (a plain shallow clone
leaves them empty and Gradle fails resolving `:jlatexmath`). If this checkout
uses sparse checkout, tracked gitlink directories outside the sparse patterns
may be absent even after that command. Add every native submodule required by
the build to the sparse set first, then initialize them. Add the parent paths
rather than maintaining a partial list of their gitlinks:

```bash
git sparse-checkout add \
  TMessagesProj/jni \
  TMessagesProj/lib/jlatexmath
git submodule update --init --depth 1
```

This includes the standalone build's current native dependencies, such as
ffmpeg, tlottie, xiph, libyuv, and Purple core, without copying generated or
vendored files into the checkout.

Then build the standalone flavor:

```bash
./gradlew :TMessagesProj_AppStandalone:assembleAfatStandalone
```

The output APK is **unsigned** and arm64-v8a only — sign it yourself with
`apksigner` before installing.

### Purple version

Purple has a version of its own, separate from Telegram's. The bottom of
Settings shows it on a line under Telegram's version, and the bottom of
Settings → Purple shows it again, in the form
`Purple 1.0.0 (10b3b45a7, core 337829e)`: the Purple version, the short commit
of this repository the APK was built from, and the short commit of the
purple-core submodule (`TMessagesProj/jni/purple`) it compiled. A tap or a
long press on the Purple line copies it, in Settings and on the Purple screen.
Telegram's version line above it keeps its own text and behaviour.

The version is `PurpleVersion.VERSION` in `org.telegram.messenger.purple`,
starting at 1.0.0. It is bumped when a build is delivered: the minor number
when the delivery adds a feature, the patch number when it only fixes things.

The two commits are read when Gradle configures the build, by
`purple/version.gradle`, which `purple/gradle/library.gradle` applies to
`TMessagesProj`, and they reach the app as `BuildConfig.PURPLE_GIT_HASH` and
`BuildConfig.PURPLE_CORE_HASH`.
The app commit gets `+dirty` when a tracked file of this repository differs
from that commit, staged or not, so a build made from a commit with a patch
applied on top says so. Changes inside submodules do not count, since the
build worker's submodule checkouts are known to differ from their commits, and
untracked files do not count either, so a patch that only adds new files
still shows a clean commit. When git is missing or fails, or the directory is
not the top of a checkout of its own (an uninitialized submodule, or a source
tree copied into some other repository), that commit shows as `unknown` and
the build goes on. `TMessagesProj/jni/purple_jni/tests/run_build_version.sh`
runs the script under Gradle against scratch repositories for each of these
cases. It needs a Gradle 7.5 or later launcher (`GRADLE`, else `gradle` on
PATH, else the newest wrapper distribution under `~/.gradle`) and JDK 21
(`GRADLE_JAVA_HOME` overrides it).

### Night mode

To follow the phone's dark mode, open **Chat Settings**, tap the words
**Auto-Night Mode** (not its switch) and choose **System Default**.

**Adaptive** uses the light sensor. Purple adds **Always dark in system dark
mode** there, on by default: while the phone is in dark mode the night theme
stays on in bright light too. In light mode the sensor decides as before. The
choice stays on this device and needs Android 10 or later.

### News

Telegram can turn on a News feed for an account from its server. Its tab takes
the place of **Playlists**, so Purple never offers it. Channels stay in the chat
list and keep their usual Join and Mute buttons.

### Passcode keyboard layout

When unlocking with a passcode, Purple checks the text exactly as entered
first. If that fails, it checks one whole candidate converted from Persian
keyboard positions to their English equivalents by the shared `purple-core`
mapper. Latin characters and other unmapped characters stay as entered. The
two checks count as one unlock attempt. A passcode intentionally saved with
Persian characters still unlocks exactly, and setting or changing a passcode
stores the characters entered without conversion. The fallback also works for
older MD5 passcodes; after a successful unlock, migration to salted SHA-256
hashes the candidate that matched.

### Passcode auto-lock during calls

An established one-to-one call, group video chat or livestream pauses the
passcode auto-lock timer. Muted participants and reconnecting calls that
already connected count as active. When the call ends while Purple is paused,
the full auto-lock timeout starts again. Ringing and waiting to connect use
the ordinary timeout. You can still lock Purple manually during a call.

`VoIPService` forwards changes in connection state and service teardown to
`PurpleCallLock`. `AndroidUtilities.needShowPasscode()` consults the helper
for expired idle timers. Launch, Bubble and External Action activities use
the helper to schedule their background auto-lock checks.

### Work Mode

`DialogsActivity` keeps its existing Purple hooks at their original action and
lifecycle points. One `PurpleDialogsHooks` per fragment owns its Lists selection
row and strip comparison, so main, archive and picker instances do not share menu
state. The Lists row stays single-selection only; the avatar preview row remains
above Pin and opens the box after the same 300 ms dismissal delay. The selection
id is reserved in the helper, separate from upstream's community action id.

`PurpleStripWatch` compares the same preset, view names and folder flags. Preset
changes can select All chats, while unchanged strip membership across peek,
schedule and list reloads preserves the selected tab. Private page and tab views
stay in `DialogsActivity`, including the all-progress no-incoming-page guard.
`PurpleFolders.filterMain` receives the actual actor account and keeps main-list
filtering, whole archive lists and caller-owned unfiltered folder tabs. The
account-bearing facade still uses current shared app-wide policy. Drag, Reorder,
archive preference, unread tabs and the user's own mute reads keep their existing
semantics. First-list loading and the sync-offer call stay at fragment creation;
`PurpleGate` and `PurpleListMenu` are not changed.

A preset in `settings.toml` decides which chats are in the chat list and which
may interrupt you. Pick one from the chat list's overflow menu, which is
labelled with the running preset, or from Settings; both open the same box,
which also shows whatever the file got wrong. The rules, the keys and the reasoning are the desktop fork's
`docs/purple/work_mode.md`, and the same file means the same thing here: both
apps compile the same core, so a `settings.toml` moved across through Saved
Messages behaves identically.

Temporary Work Mode chat rows draw their mark through one `PurpleRowMark`
per `DialogCell`. The cell snapshots the mark during update with its own
account, looking up the dialog only for a real chat-list row outside the
Archive and forum topics. Fake picker rows clear it at the same point when
the cell is reused. Drawing does not query temporary membership again;
the style and theme color are still read at their original frame decisions.
A held show-until uses the green theme key, while the recent close buffer
uses the unread-counter accent. The helper owns its lazy antialiased paint
and rectangle, separate from the rectangle stock counters rewrite before use.

The stripe stays on the leading edge in RTL and LTR, after the row background
and inside its swipe translation. The ring keeps the original badge else-if
slot, after errors, counts, mentions and the open-bot button. The pin stays
beside the date. Expired or nonpositive spans do not draw a timer; successful
draws preserve elapsed-realtime arithmetic, clamping, inset stroke, rounded
cap, anticlockwise arc and fill-style reset.

Only a successful unexpired ring draw cancels and rearms its same cell's
invalidation callback, once a second. Clear and rebind do not add immediate
repainting, cancellation or scheduling. A per-cell attach listener does
nothing on attach and cancels that pending callback on detach. The listener
runs just after the old `onDetachedFromWindow` hook; that timing change still
needs device qualification, along with recycling, colors and RTL/LTR drawing.

The swipe mute cache remains in `DialogCell`: the label follows the user's
own mute, while the bell and grey counter still show the effective mute,
including a preset's additional silencing. Moving the row mark does not move
the stock swipe action or change what Mute and Unmute offer.

**Peek** is the temporary look past the running preset, and it sits in the same
box, under the preset it suspends. `[peek] tap_mobile` is how long a tap on it
lasts here, and **five minutes** when the file does not write that key - not
`tap` and not `auto_off`, which is the one place these keys break their own
pattern. A phone has no `settings.toml` of its own: it reads one written at a
keyboard and carried over through Saved Messages, so falling back would mean
every phone tapping for a length nobody chose for it, and a tap on the list in
your hand is a longer look than a shortcut fired mid-sentence. Write
`tap_mobile = "off"` for a peek that runs until you turn it off. `tap`,
`auto_off`, `hotkey` and `hotkey_length` are read and ignored here: the first
two are what a keyboard taps for, and there is no key to bind on a phone.

Global **Work Mode settings > Peek** contains **Start delay (seconds)** beside
**Peek duration**, and **Exit hidden chats when peek ends**, enabled by default.
The shared `[peek] start_delay_seconds` accepts a nonnegative integer. When it
is absent Android waits ten seconds and desktop waits zero; an explicit zero
wins on either client. These choices apply across presets.

The row, chips and dial all open the same full-screen countdown, with large
remaining seconds and an **Abort Peek** button. Chats stay hidden until the
person confirms the Ready action; the requested Peek duration starts at that
press. Back, Abort, another start/toggle, leaving the app, or changing the captured
account or preset cancels a pending start. Screen-off and device/passcode lock
preserve a current wait under the [Ready presence rules](docs/peek-ready.md).
Pending requests are never restored after process restart.
Choosing a new duration while Peek is active keeps that Peek running during
the countdown and replaces it only after confirmation. The slashed-eye **End Peek**
button appears beside the chat-list lock only while Peek is active and no countdown
is running. Tapping it ends Peek immediately.

Increasing the start delay is instant; decreasing it waits with the current delay.
Abort leaves the old value intact, and applying the setting does not start Peek.
The shared exit switch is `[peek] exit_hidden_chats_p`. When Peek actually ends,
its enabled default closes the open conversation only when the restored view
hides it, including its current overrides and reachable folder tabs. Turning the
switch off leaves the conversation open. Visible chats and Normal stay open.

The delay comes from the same fresh settings bytes that guard completion and
setting changes. External changes cancel a pending operation; missing or unusable
settings do not start Peek. Deliberate hidden-chat exit bypasses recent/open grace
and prevents that close from granting fresh grace. Ordinary navigation retains its
close buffer.

The same countdown covers Work Mode preset changes, account Own/Follow/Stock
changes, and long-press Peek extension. Leaving Normal or Stock for a
restrictive state, ending Peek, and no-ops are instant; other switches wait,
including between two restrictive presets even when the new one is stricter.
Incoming sync, manual settings transfers, and schedule/Focus automation are
exempt. See [Work Mode waits](docs/work-mode-wait.md) for cancellation,
account targeting, direct-writer checks and test coverage. Positive waits end at
[Ready](docs/peek-ready.md), requiring a fresh action-button press. Screen-off
and lock can preserve them; app switching cancels. The Peek ready timeout
editor lowers immediately and waits before raising the shared timeout.

Tapping the row starts a peek of `tap_mobile`, and **tapping it again ends it**,
the way the desktop's checkbox does: a checkbox that will not uncheck is broken
however good the reason. A **long press extends** the running peek by another
`tap_mobile`, measured from the deadline it already has rather than from now, so
two long presses buy two lengths; while a peek is running a grey line under the
row, the dial and the chips says `Long press to extend`, since that is the one
gesture here nothing about the control's own shape suggests. Extending is the
phone's share of what the desktop gives its hotkey, which has no key to be bound
to here. It stops at an hour - past that it is not a peek any more, it is the
preset off, and there is a plainer way to say that. A long press that finds the
cap already spent ends the peek after the countdown and says so, and so does a
long press on a peek with no clock on it, which has no deadline to extend.

Under the row is a row of **chips** - one minute to an hour, and `until I stop`
one position past the end of them. Tapping one starts a peek of that length, or
restarts a running one at it rather than adding to it: a chip that says `5 min`
and leaves eleven is a chip lying about what it did. The lit chip follows what
is *left*, not what was asked for, so a five-minute peek with ninety seconds on
it lights `2 min` - nothing anywhere remembers the length a peek was started
with, since `state.toml` holds a deadline and that is all. The lengths and the
rounding that picks the lit one are both the core's, so the phone's chips and
the desktop's row cannot drift apart.

Above the chips the same stops are a **dial**: a ring with a tick per length,
the selection drawn as a filled arc from the first stop round to it, and the
length - or the countdown, while a peek is running - written in the middle. It
does not take a touch just because a finger landed on it. A press on the ring is
watched rather than claimed, and the gesture becomes the dial's only on a
**press-and-hold** or on movement **along** the ring, so a mis-aimed swipe still
scrolls the sheet instead of starting a peek. Once it has the gesture there is a
haptic tick per stop crossed, the peek starts on the release, and releasing away
from the ring abandons it and leaves the peek as it was. A plain tap on a tick
starts that length outright, the way a chip does. It snaps to the same stops,
`until I stop` included, one position past the last; it never reads a continuous
angle, and between two stops it takes the nearer one with a tie going to the
shorter, because a control that quietly rounds a peek up reveals more than was
asked for. The chips stay: a row of words is the discoverable path and the dial
is the quick one once you know it is there.

Under Normal the whole thing - row, dial and chips - is dimmed and inert,
beneath the line that says why: nothing is hidden there to peek at. The grey
line about the long press is not drawn there, or at any other time no peek is
running, because there would be nothing for it to lengthen.

A peek ends at its deadline or when you end it, and on a phone that is very
nearly all there is to it. The device's **screen lock never ends a peek** and
there is no key to make it: a phone's screen locks all day by itself - a
timeout, a pocket, a glance away - and a peek that could not survive that would
be no use on the one device where the screen is always going off.
`[peek] end_on_app_lock_mobile_p` is the single exception and it is **off**
unless the file turns it on; with it on, Telegram's own passcode lock ends a
running peek. Off by default because that lock is usually on a short timer too,
so on by default would end a peek every few minutes for most people - somebody
who locks the app by hand can switch it on.

The desktop has both `end_on_screen_lock_p` and `end_on_app_lock_p` and turns
them **on** by default. That is one rule applied to two machines rather than an
inconsistency to be tidied away: a desktop locks because somebody got up, and a
machine nobody is sitting at should not be left showing what the preset hides,
while a phone's locks say nothing at all about where its owner is. Nothing
anywhere tries to tell a lock you performed from one a timer fired - that would
be a guess, made twice, on two platforms, and wrong quietly. The keys say it out
loud instead.

A chat can be filed into a list from the chat list itself: select it, then
**Work Mode lists** in the overflow. Every live list is offered, ticked where the
chat is already a member, and a tap adds or removes it. The write goes through
the same splice the desktop uses, so your comments, ordering and blank lines
survive, and the line carries the chat's name as a trailing comment. This
exists because the ids in `members` are not shown anywhere in Telegram's UI, so
building a list otherwise means reading a number off a profile and typing it in
by hand. The box stays open across a tick, since filing a chat is usually more
than one decision, and its rows and verdict line are re-read from the file
after each one. A **New list…** row at the bottom makes one from a name
and puts the chat straight into it, so the first member of a list no longer has
to be typed into the file by hand; the core refuses an empty name, one starting
with `*` and one already taken, and says which. The app's own writes to `settings.toml` do not come back
through the file watcher as a second reload: the watcher compares the file
against the bytes the app is already running on, the way the desktop does.

While a non-Normal preset keeps filtering from saved list definitions, **Work
Mode lists** stays available in the chat preview and single-chat selection
menus even when the current file defines no lists. The box shows the chat's
verdict, naming a saved list when it decides the chat, and keeps the temporary
overrides, **New list…** and **Close**. Checkboxes come only from the current
file; New list explicitly creates a live definition. The refresh after a tick
or a new list also keeps zero rows while filtering continues. Opening the box
does not select Normal. Under Normal with no live lists, the entry is omitted.

**Show until** lets a chat through Work Mode's visibility and notification rules
for the selected time. Telegram's own mute setting still applies. The decision
is stored on the device and resumes after an app restart for the preset in
which it was made. **Notify until** lifts Work Mode notification suppression on
its own, while **Hide until** takes the chat out of view and silences it.

When the box cannot write, it still shows the chat's lists, dimmed and
read-only, from the files the running preset uses. The commonest cause is a
phone with two or more accounts where no account has been chosen yet to own
`settings.toml`. A red line says why the lists can't be edited, with a short
code in brackets that a bug report can quote, and the button under it does
what can fix it: **Choose settings owner**, **Open Purple settings** or **Try
again**. Tapping a read-only row or **New list…** gives the same reason
instead of doing nothing. When the account's own settings file has to be
recovered or can't be read, the box lists the names without checkmarks and
says so, rather than showing membership from another file. Every refusal is
also written to the diagnostic log.

Every other settings change held for the same reason answers the same way:
the Purple settings switches, peek start delay, Name this device, the Work
Mode choice (its row now stays visible with the reason), schedules, rulesets
and screen time. They show the reason and the same button when tapped, before
any dialog is filled in, instead of doing nothing or saying `settings.toml` is
missing.

The settings and state files live in the app's private storage, at
`/data/data/org.purple.telegram/files/purple/`. `settings.toml` is yours,
imported from Saved Messages. `state.toml` is the app's: the active preset,
and the last resolution that worked, so a `settings.toml` that stops
describing the running preset leaves the chat list exactly as it was rather
than falling back to defaults. Defaulting would unhide every chat you had
hidden, which is the one outcome Work Mode must never produce by accident.

Two mechanisms cover the two ways the lists behind the running preset can
disappear:

- **The file is missing or does not parse.** `settings.toml.good` is a copy of
  the last `settings.toml` the app accepted, and the app runs from it instead.
  Presets and lists both come from the copy, and the preset picker says it is
  running from it.
- **The file parses but no longer defines the running preset or its lists.**
  An import from Saved Messages, a sync Apply, a History restore or a hand
  edit can each do this. The new file is valid, so it replaces
  `settings.toml.good` as well, and the preset keeps running on the cached
  resolution in `state.toml`. That cache also keeps a copy of every list the
  running preset and its views name (title, members and kinds, as
  `[[resolved_cache.list_defs]]`). A list the file still defines, or defines
  again, answers with its live members; the copy answers only for a list the
  file dropped. Without the copy, the cached order would name lists nothing
  can look up, and every chat would be hidden and silenced. The preset picker
  names the lists running from the copy, and choosing Normal, or a preset the
  new file defines, ends it. A file with no presets at all still opens the
  picker while the dropped preset runs, with Normal as its only row.

The copy is rewritten on every reload, so a chat added to a list from the
chat list reaches it. It makes `state.toml` grow with the named lists, about
16 bytes a member, so the app reads a `state.toml` of up to twice the 4 MiB
cap on `settings.toml`: a state file refused for its size would read as
Normal. A `state.toml` written by an older build restores names only, as
before, and gains the copy at the next reload that can still see the lists.

In the same directory, `settings.toml.bak` keeps the file from
before the latest whole-file write, including an editor save, while
`settings.toml.import.bak` keeps the file from before the latest import that
replaced an existing settings file. Each backup has one slot: another import
replaces the import backup when a current file exists, but local saves leave it
alone. An import writes that required import backup before the ordinary one,
and stops without replacing `settings.toml` or touching `settings.toml.bak` if
it cannot. If the ordinary backup then fails, the import stops as well, with
the import backup already holding the current file.
`TMessagesProj/jni/purple_jni/tests/run_settings_backups.sh` tests this order.
`screentime.log` appears there only once `[screen_time]` is switched on - see
**Screen time** below.

A preset only ever *adds* a mute: a chat you muted by hand stays muted whichever
entry claims it, and switching presets never un-silences anything. So every
Mute/Unmute control still acts on your own mute, while the bell and the grey
unread counter show the effective one. A chat no entry claims is hidden *and*
silenced, because a chat you are not looking at has no business interrupting
you. While a Work Mode peek is active, the preset's added silencing is
suspended, so notification status follows Telegram's own per-dialog, topic and
global settings; it resumes when the peek ends. Starting or ending a peek also
refreshes the launcher badge for each active account, so its count follows the
chats currently shown and counted by the preset.

A hidden chat does not notify and does not light the app icon: the preset is
consulted by the same gate a mute goes through, so the message is never
collected into a notification at all. Nor does it put a number on the in-app
"All chats" tab, which used to disagree with the list right underneath it - a
badge of 1 over a list with nothing unread in it. That tab is the preset's own
view, so its counter is now summed only from the chats the preset is showing. A
folder tab still counts every chat it holds, because what a folder tab draws is
deliberately unfiltered, so there its badge and its rows already agree.

What the counter dropped goes to logcat, meant to be read next to the line the
chat list logs about its rows:

    Purple: 12 of 40 dialogs hidden, 0 unread-gated (0 showing), 12 silenced.
    Purple: All chats counter 3 of 5, 2 unread chats hidden by the preset left out.

Both are throttled to one a second. The second appears only while a preset is
actually costing the badge something, so an account with nothing hidden never
sees it - and the two lines together are how you check the fix on a phone,
without a debugger.

Between those rebuilds the total is not recounted but nudged: a message arriving
adds one, a chat being read takes one off. That arithmetic has two halves
separated in time, and a preset can change its mind about a chat in between - a
peek reveals one that was hidden when its message landed, a `show_mode` watching
unread hides one the moment you read it - so a badge kept in step that way drifts
in both directions and does not come back. While a preset is filtering, a nudge
that involves a chat it is not showing is therefore not applied to "All chats" at
all; the tab keeps the number its last rebuild gave it and one is scheduled, a
second and a half later, so that a burst of messages costs one rebuild rather
than one each. Every other tab is nudged as before, since those count what they
draw. This too says so in logcat:

    Purple: All chats delta held back, 2 unread chats the preset hides were in it; recount in 1500ms.

A preset also picks which folder tabs are on the strip, in the order it names
them. `"*ALL"` is every folder it does not name elsewhere, expanded where you
wrote it, and a preset that says nothing about folders shows no tabs at all -
`"*ALL"` is how you ask for them back. "All chats" always leads: it is already
the preset's own view, because the hiding happens in the list itself. A folder
named slightly wrong is skipped and logged rather than guessed at.

Reordering folders is refused while the strip is restricted - the drag, the
Reorder menu entry and the order upload all - because Telegram replaces the
whole server-side folder order with exactly the list it is handed, so dragging
a restricted strip would drop every hidden folder from the account rather than
from the view. A preset whose whole selection is `"*ALL"` leaves dragging alone.
The same reasoning refuses pin dragging inside a filtered chat list.

A folder can silence its chats, with `notify_p = false`. A list can already do
that for a hand-picked set of ids, and for those the list is the simpler tool;
what a list cannot do is track a folder defined by a *rule* - "all groups",
"non-contacts", "everything except these three" - whose membership moves on its
own as chats arrive. The rule a preset only ever *adds* a mute holds here too,
so a chat you muted by hand stays muted whichever folder it is in, and a folder
that silences a chat does not take it out of an "exclude muted" folder:
membership is decided as though the preset silenced nothing.

A folder can also be left out of the counts, with `badge_p = false`: no number
on its own tab, and its chats left out of the launcher badge. It is a third
axis, independent of the other two - a folder can be silenced without being
uncounted and uncounted without being silenced. What it deliberately does not
touch is the "All chats" counter, because that tab counts what is on screen in
front of you, which is a different question from whether the icon should light
up.

`NotificationsController` passes each badge loop's account and that account's
controller-owned `pushDialogs` to `PurpleBadge`. When muted chats count, the
existing dialog loops require a chat to be shown and then counted for the
badge, in that order. When muted chats do not count, a requested rebuild walks
`pushDialogs` and applies only the count rule, preserving the forum and
community handling. Otherwise it uses the original unread total or dialog
count. Rebuilding from the owned collection avoids subtraction drift when
folder membership changes. The account reaches every chat decision; the
legacy `badgeRebuilt` policy flag remains shared until the separate account
policy work changes it. The controller retains its activated-account,
selected-account, badge-setting, stock chat-exclusion and exception handling.

The recent-chat grace hook remains in `setOpenedDialogId`, before the
notification-queue post. It therefore runs on the caller's thread, where the
chat-list eligibility it reads belongs.

A folder can also pull its chats *into* the preset's view with
`include_in_main_view`, whatever the lists decided - `"all"` for everything in
it, `"pinned"` for the chats pinned inside that folder. A folder that names no
`show_mode` leaves them to the default for what each one is: it chose which
chats come in, and the kind still decides when they show. Two things it does
not do. A chat pulled in that no list claims arrives visible but silenced,
because the notify half still comes from the list - `notify_p` on the folder is
the separate lever.

Whatever a folder lets in comes in **even when the chat is archived**. Archiving
is how visibility gets controlled in stock Telegram; under a preset the preset
controls it, by name, so a folder that asked for its chats gets them wherever
they are filed - otherwise you would have to unarchive things to make a preset
work, which is editing the account to change a view. The chats stay archived:
they are still in the Archive, and a pin they carry there stays a pin there
rather than jumping them to the top of the main list.

**Settings → Purple** is the fork's own screen: Work Mode with the running
preset as its subtitle, the schedule, the Local Premium switch, the
hide-from-suggestions switch, this device's name and id, and a section for the
settings file - an editor,
Sync across devices (below), Send to Saved Messages (the desktop's shape and
caption, so either client can import it), Import from a file, Share the file,
and the path with a tap to copy.
Its last line is the Purple version (see **Purple version** above).
Import from a file reads the picked file through the picker's grant whenever
the app may not open its path itself, such as a file another app saved in
Download and picked through the device's storage root. It reads the bytes
straight into memory, so no copy of the file is written anywhere, even when
the read fails partway.
Every switch on it is written into `settings.toml` through the same splice the
desktop uses and read back from it, so a refused write leaves the switch where
the file is.

**Diagnostics** at the end of the screen has **Export diagnostic log** and
**Clear diagnostic log**. Purple features record why they did or refused
something in a small always-on log in app-private storage
(`files/purple-diagnostics/`, at most 256 KB plus one rotated file). Export
writes a `.txt` with a header (app version, Purple build commit, Purple core
commit, Android version and the number of signed-in accounts) followed by the
lines to `files/logs/purple-diagnostics/`, replacing the previous export, and
opens the share sheet through the same FileProvider upstream's "Send logs"
uses, so a bug report needs no USB debugging. Clear deletes the log and the
exported copy. Both folders are excluded from Android backup and device
transfer, and a full write queue drops log lines but never an Export or a
Clear. An identical line is written at most three times in ten minutes; the
copies it drops are counted and reported once as
`diag repeated area=<area> event=<event> count=<n>`, when the ten minutes end,
when the line falls out of the 64 most recent ones, or at the next Export, so
one failure that repeats thousands of times cannot push every other line out.
Headset button receipts and media session state changes are captured
automatically. See [Bluetooth play/pause diagnostics](docs/bluetooth-media-buttons.md).
Crashes and other process exits are recorded there too, as code names and
codes only (see **Media recording** above).

Export also includes **Frequent contacts**, an anonymous snapshot for each signed-in account (index and selected flag only). It shows raw slot order, ratings, current visibility and user flags, sync/anchor ages and timestamps, clock offset, decay and loading state. Local read-only queries use captured server time for outgoing windows and ages, and compute the next increment from the same MAX(mid), MAX(date) and anchor inputs as Telegram. Deferred reads are bound to the opening login in RAM and revalidated before/after reads and before formatting; changed accounts are replaced with a fixed note. Visibility sampling uses the quiet folder projection. Missing DB reads are marked unavailable; local retention is not a lifetime total, and a future send can change the increment. Up to 50 numeric hint events across accounts stay in memory since process start or Clear, never in the always-on log. No peer identifiers, names, phones, text or hashes enter this section; it makes no requests and changes no ratings, database rows or config. The existing user-triggered export file is its only durable output.

Each line holds a UTC time, an area, an event and typed fields: account slot
indexes, modes, versions, clamped counts, flags, words from a fixed vocabulary
(areas, events, field names, reason codes), and an exception's class with a
scrubbed message. Scrubbing replaces quoted text, paths, email addresses,
`@handles`, hex runs of eight or more characters, phone-like numbers and runs
of three or more digits; other words of an exception message stay, so Purple
logs only exceptions whose messages are its own constant text. Lines are
mirrored to the FileLog as `Purple: ...`. Host cases for the bounds, rotation,
line format, scrubbing, export header and the full-queue path are in
`TMessagesProj/jni/purple_jni/tests/diag_log/`.

The typed sync-chat bridge, discovery and record I/O are described in
[Sync-chat discovery and I/O](docs/sync-chat.md), including [transient request waits](docs/rpc-retry.md), scoped readback and
ledger matching, silent modern sends, restricted ownership and the source/host
JNI validation boundary.

**Sync across devices** is manual settings sync for the account the settings
screen belongs to. It names that account at the top; to sync another account,
switch to it with Telegram's own account switcher first. **Check Saved
Messages** reads every sync record in that account's Saved Messages and ends
in one status line and at most one action, decided by the same shared core as
the desktop's Sync across devices box: **Publish settings** when the account
has no settings records yet, **Join sync** when another device already has
exactly these settings, **Review update** when a newer version from another
device is ready, **Choose settings** when devices disagree or their histories
are unrelated, **Publish changes** after this device's settings changed, and
**Finish sending** when an earlier post from this device may not have
finished. A device that already syncs records a matching version silently.
Nothing changes on the phone without a review that names the source device
and its time, summarizes the change by TOML table and, on request, shows the
line diff (up to 400 lines). Nothing is sent without a check taken on that tap
and a confirmation that repeats the cloud disclosure: the file may contain
chat IDs and names, and Saved Messages is a Telegram cloud chat that every
signed-in session can read. Before sync replaces `settings.toml`, the old file
goes to **History**. An update that wrote the file offers Undo, both in the
notice that says so and as an **Undo last update** row, after a confirmation;
when a share follows the update, only the row offers it, once the share ends.
History restores any kept copy after a confirmation. Undo and restore stay on
this device until you publish them, even with **Send to Saved Messages after
every save** on. While the app runs from
`settings.toml.good` because `settings.toml` is missing or does not load, a
check says so, and sync changes nothing until you fix the file or restore a
version from History. The check judges this from the file it has just read as
well as from the app's state, so a check made in the moment between a bad save
and the app's reload refuses too. The one exception is a post this device had
already started: the check still offers Finish sending for it, as it would
with a working file. Leaving the screen cancels a running check; a post
already handed to Telegram stays in Telegram's queue, and a later check offers
Finish sending, which confirms that post rather than sending it again. The
older Send, Check and Import rows and the auto-send switch below work as
before.

The shared core now includes config version and remote-head classification,
strict JSON canonicalization, validated uncompressed sync envelopes, and
config payload inspection that checks ancestry, fingerprints, and TOML schema.
The shared core also derives sync status, attention tier, and recovery action
from engine facts; Android does not yet feed it runtime facts or show account
sync status.
The bridge now returns validated space, stream, writer, sequence, and time
for future-stream or unsupported-encoding records without treating their
payloads as usable config. Such records remain non-valid inspection outcomes.
Android exposes config record inspection and construction, local-state parsing
and sequence reservation, own-record clone checks, and version-aware config
confirmation through a raw-byte JNI bridge. Confirmation requires canonical
staged bytes matching the pending state and a validated own server read-back;
the read-back bytes must equal the staged canonical record exactly. It advances
the config base and lineage only for that record. A successful present
confirmation takes a positive server message ID and records it in the same
returned state. Clone verdicts remain available when a read-back differs.
The bridge returns a new state but does not persist it or call
the account transport. `initializeBoundLocalState` creates validated canonical
state bytes from install, device and space identifiers and binds them to the
currently active Telegram account. Java generates 16 secure random bytes for
a new binding and stores the returned token synchronously in that account's
private preferences under a key derived from its positive user ID. If that
user already has a valid token, initialization reuses it so a crash after the
preference write can be retried.
It refuses a malformed or differing stored token and discards the returned
state if the account changes or the token cannot be stored. The user ID is not
written into the state. `checkAccountBinding` reports the core's named binding
verdict for the active account and state, including missing and malformed
preference tokens. The older unbound `initializeLocalState` remains only for
legacy bridge tests.
`reserveConfigRecord` requires the current account number, reads its binding
token, and verifies that the same positive user remains active before and after
the native call. Native code validates that token along with the canonical own
config record and current state, reserves its sequence and payload hash, stores
its version key as pending in the returned state bytes, and appends the exact
canonical record hash to the issued log in that same returned state. The
platform stages the exact record and durably persists the returned state before
uploading. `appendIssuedConfigRecord` is
also exposed for an already reserved sequence and its canonical staged record.
The older account-bound `reserveConfigSeq` helper only reserves a counter and
hash; it does not set the pending version key. It uses the same preference
token and active-account checks. None of these bridge calls writes files or
sends messages.
`recordConfirmedOwnConfigMessage` also stores validated duplicate posts and
in-place edits of an own server record in the returned state.
`adoptIssuedOwnConfigMessage` adds a late duplicate post after confirmation
only when its fresh canonical read-back exactly matches an issued record. It
accepts records from an earlier space after a space move. The caller persists
the returned ledger state; adoption does not delete Telegram messages.
`checkOwnConfigMessageDeletion`
requires a fresh canonical server read-back for that same ID and permits
deletion only after a newer sequence is confirmed. Duplicate posts at the
current confirmed sequence stay protected. `removeAbsentOwnConfigMessage`
removes an older ledger entry only when the caller supplies
`PRESENCE_ABSENT` after an authoritative absence check. These calls return
state bytes for the platform to persist; none performs Telegram I/O.
`PurpleAccountSyncCore.buildConfigAcknowledgement` takes
an inspected remote record's canonical bytes and the exact local settings bytes.
JNI validates the remote envelope, config payload, space, and text again, then
publishes the same version key, parents, and lineage under this install's writer
metadata and sequence. It does not send or persist the record. Run
`TMessagesProj/jni/purple_jni/tests/run_account_sync_acknowledgement.sh` on
macOS to exercise that JNI path with Qt Core and a host JVM. The platform must
stage a built record before persisting
its reserved state and uploading it. The bridge formats install and space IDs
from exactly 16 caller-supplied bytes; platform code supplies randomness.
Shared core now also constructs time-ordered space IDs from a server-time
estimate and 10 secure random bytes, and compares valid IDs by decoded bytes.
Android exposes these through `PurpleAccountSyncCore.formatTimeOrderedSpaceId`
and `compareSpaceIds`. The formatter takes an explicit Telegram server-time
estimate in milliseconds, draws 10 bytes with Java `SecureRandom`, and
rejects zero or values outside the core's 48-bit range. It never substitutes
the device clock. The comparison result reports -1, 0 or 1 in `comparison`;
invalid IDs return an invalid result. Joining sync from the sync screen
calls the formatter when it starts a new space; nothing calls the comparison
yet. The core also validates device-local sync state and checks for
cloned or rewound installs. Its pure directory resolver groups candidates by
space, stream and install, and marks duplicate or ambiguous heads without
Telegram I/O. The pure publish planner selects the next action only after
account binding, complete discovery, and own-record reconciliation.
`PurpleSyncCore` reaches the core's whole settings sync flow through
a stateless JNI bridge: history page classification, review with its wording
and choices, diff, apply planning and completion, the config data commit
check, and publish planning with the send-queue check. `PurpleSyncInventory`
carries one check's candidates to it, and `PurpleSyncTransport` defines the
Telegram side (scan, read, post, cancel) and its main-thread callback
contract. `PurpleSyncTelegramTransport` implements it:
it scans Saved Messages with the core's candidate rule, reads every
candidate again, downloads records only into Telegram's private cache
(Telegram's own auto-download skips any document named
`Purple settings sync.json` or `Purple playlists sync.json`, so opening Saved
Messages does not copy records into Telegram Files; a tap still downloads one),
reports whether an unsent or failed record post still sits in Saved
Messages, and posts a record as `Purple settings sync.json` with
`#purplesync` and `application/json`, then reads that message back. It is
described in `docs/account-sync-transport.md` and tested by
`TMessagesProj/jni/purple_jni/tests/run_sync_transport.sh`. The bridge and
the contract are described in
`docs/account-sync-store.md`, and
`TMessagesProj/jni/purple_jni/tests/run_config_sync_bridge.sh` holds the
bridge to the core's flow tests on macOS. The JNI-only `RawReply` constructors
in `PurpleAccountSyncCore` and `PurpleSyncCore` carry AndroidX `@Keep`.
The annotation dependency packages constructor consumer rules, but the measured
shrinking build still removed both JNI-only constructors. Purple therefore
keeps their exact signatures in `purple/proguard-purple.pro`.
`purple/gradle/library.gradle` applies this file to library shrinking and exports
it as consumer rules for application shrinking. Preserve both uses: an
application rule cannot restore a constructor already removed from the library.
The shared upstream ProGuard rules file has no Purple additions. Verify both
constructor signatures in fresh library and application `seeds.txt` reports and
ensure neither `usage.txt` removes them. The Java host scripts compile a
constructor-only `Keep` annotation fixture from `tests/java_binding`, outside
Android production sources. It lets host tests compile the same bridge classes;
Android retention still needs the actual shrinking output.
The bridge host test also runs its missing-constructor stripped-replies case.

`PurpleAccountSyncStore` keeps bound state and canonical pending config
records under the app-private `purple/sync` directory, with exclusive ownership
and fail-closed crash recovery. It also commits the config data an apply
adopts, after the core's commit check, and tells an unjoined check whether any
sync state exists without creating the directory. Its exact operations and
recovery verdicts are documented in `docs/account-sync-store.md`. Compressed envelopes remain
future work.

Beside that store sits `PurpleSyncHistory`, which keeps copies of
`settings.toml` in the app-private `purple/sync-history` directory before a
sync update, choice, restore or undo replaces the file. It follows the
desktop's rules: each entry is the exact bytes plus JSON metadata, named by
creation milliseconds and a random suffix; an entry is valid only while both
files are owner-only regular files and the bytes still match the recorded
size and the core's settings fingerprint; at most 30 are kept, and the entry
a restore names is always among them. The fingerprint and the config version key
check come from the core through the settings sync flow bridge.
`PurpleSyncSettingsFile` reads `settings.toml` the way sync must: present only
as a regular file of at most 256 KiB, never through a symlink, and invalid
rather than absent when it breaks either rule. Each read also says whether the
app runs from `settings.toml.good`: when the gate says so, and when the file
just read is missing or does not parse while `settings.toml.good` does, so a
check made before the gate's reload has noticed a bad save refuses to sync
too. It writes through the editor's own replacement, so the usual backup and
reload happen, then reads the file back. An apply is stored as an import,
which the auto-send never posts back; a restore or undo skips the auto-send
entirely, as on the desktop.

Modern sync uses the opening account throughout Join, Apply, Publish, Finish,
History/Undo and binding recovery, including schema-2 account files. See
[account-modern-sync.md](docs/account-modern-sync.md) for replacement impacts,
per-file fallback and the headless production-class test route.

Each account can opt into safe automatic checks and publication after manual
setup. It defaults off and keeps conflicts or destructive changes for manual
review. Open that account’s Settings sync screen to enable it; see
[Automatic settings sync](docs/sync-auto.md) for triggers, retries and recovery.

`PurpleSyncRunner` drives manual settings sync for one account
over any `PurpleSyncTransport`. It runs one step at a time, drops callbacks
from a cancelled or superseded step, and checks before every write that the
account still has the user it started with. `PurpleSyncApply` joins, applies,
adopts, restores and undoes with the desktop's rules, writing History first,
then `settings.toml` on the main thread only if the file still holds the bytes
the user reviewed and the app has not fallen back to `settings.toml.good`
since, then the account's sync state. `PurpleSyncPublisher` posts only when
the user asks, confirms a record Saved Messages already holds instead of
posting it again, and does not post while an earlier sync post is still in
Telegram's send queue. The threading, write order and Undo rules are in
`docs/account-sync-store.md`, and
`TMessagesProj/jni/purple_jni/tests/run_sync_executors.sh` tests all three on
macOS against the real core and a fake transport. The Sync across devices
screen (`PurpleSyncActivity`, with `PurpleSyncReviewDialog` and
`PurpleSyncHistoryActivity`) holds one runner and one Telegram transport per
visit and closes both when it closes. Which sentence it shows comes from the
core; the wording is in `purple_strings.xml`, through `PurpleSyncText`. The screen is
described in `docs/account-sync-store.md`.

**Send to Saved Messages after every save** on the same screen is `[sync]
send_after_save_p`, off until you turn it on because sending is a message in a
real chat: with it on, every change the app makes to `settings.toml`, other
than a sync restore or undo, posts the file five seconds after the last one, so
a run of checkbox taps is one document rather than six. A file that arrived
from Saved Messages is never sent back.
It posts only while the first account is the selected one. The first account
is the signed-in account in the lowest of the app's four account slots: on a
phone where no account has signed out it is the account that signed in first,
which the account switcher also lists first. The two can differ after an
account signs out and another signs in, because a new sign-in takes the
highest free slot while the switcher orders accounts by when they signed in.
When the five seconds run out while another account is selected, that save is
not posted, and the log says it was skipped because the selected account is
not the first account; the next save made with the first account selected
posts as usual. This keeps a test account signed in beside the daily one from
receiving the daily settings. The manual Send button is unchanged: it posts
from the account whose settings screen it is on.
`TMessagesProj/jni/purple_jni/tests/run_auto_send.sh` tests the rule.
`state.toml` remembers fingerprints for the last imported file and the last
confirmed send, suppressing repeated sends of the same bytes. The manual Send
button reports when the upload is queued. After server confirmation, the send
fingerprint advances only if those sent bytes still match the local file; this
keeps an older send that finishes last from marking a newer snapshot as sent.
The account's last-offered message ID advances for every confirmed own send.
Failed uploads can therefore be sent again after another save or a manual
tap. Each attempt stages its own `settings.toml`, keeping the filename intact even when
sends overlap. It is staged in the app's own external files directory
(`Android/data/org.purple.telegram/files/purple-sync/<UUID>/`, next to a
`.nomedia` file) rather than in Telegram's cache, because Telegram moves a sent
attachment out of its cache into Telegram Documents, which is shared storage on
Android 10 and lower. Without that directory (external storage not mounted)
the send is refused with the same error as any other staging failure; it never
falls back to the cache. A failed local message can still need that file for
Telegram's Retry action, so failed attempts stay there for up to 30 days. A
confirmed send keeps its staged file too, since Telegram keeps using that path
as the local attachment. Old staging directories, including ones left empty,
are pruned on the next send, both there and in the cache's `purple-sync/`,
where earlier builds staged; that cache directory is removed once it is empty.
Telegram's Retry action also records server confirmation for a failed
Purple settings send. So does Telegram's automatic resend, at the next app
start, of a send the app was closed during. Either one counts only for an
outgoing document in that
account's own Saved Messages whose attachment is a valid `settings.toml` in a
`purple-sync/<UUID>/` staging directory, under the external files directory
or, for a send an earlier build staged, under the cache, without a symlink
inside that directory. `TMessagesProj/jni/purple_jni/tests/run_settings_staging.sh`
tests these path rules. After confirmation, the sent fingerprint advances only
when the current settings file still matches the staged bytes; the offered
message ID advances for every confirmed retry or resend. Another failed
attempt leaves both unchanged. A process exit between server acceptance and
its callback can also leave them unchanged. The Saved Messages check searches up to
100 recent documents. An import tapped from its
offer waits up to five minutes for the download.

The offer to import a newer `settings.toml` from Saved Messages, made once per
message when an account's chat list first appears after the app starts, or
again when you tap the check on the settings screen, looks only at the active
account, the one whose chats are on screen. A file in the Saved Messages of
another signed-in account, a test account for example, is never offered. If
you switch accounts while the search runs, its answer is dropped without being
remembered as offered, so that account is checked again the next time it is
active. The offer names the account by its name and public username, never its
phone number, together with the date the file was sent, and the import
confirmation names both as well, including the confirmation reached from a
`settings.toml` message's menu in Saved Messages. If that account is no longer
the active one when the confirmation would appear or when you confirm it, for
example because the download finished after a switch, nothing is imported and
the app says why. Before an import replaces `settings.toml`, the previous file
is kept as `settings.toml.import.bak`, as described above.
`TMessagesProj/jni/purple_jni/tests/run_sync_offer.sh` tests these rules.

The message-level import affordances use `PurpleSettingsMessage.is`: a
`settings.toml` document no larger than `PurpleSettings.MAX_SIZE`, in Saved
Messages for the message's own account. `MessageObject` keeps no Purple
classification code. `ChatActivity` forwards import and menu-label hooks
through its existing per-chat `PurpleChatHooks`. `PurpleSettingsImport` owns
file opening, download fallback and relabeling; `PurpleSettings` retains the
account checks and import confirmation callback. `ChatMessageCell` keeps the two layout
hooks and a guarded draw hook, passing its private geometry, selector and
themed text color to `PurpleImportButton`. The selector creation stays in the
cell because it owns the selector's mask, theme and drawable callback; it
does not read the helper's paint or button rectangle. The helper preserves
the selector, rounded background and text paint order and owns the reserved
import-button id. The button uses the gap `createInstantViewButton` already
reserves between the document row and the caption, reactions and timestamp.
These hooks keep the
feature's classification and painting out of upstream's message and cell
implementations without changing settings transport.

The **editor** is the only way to change a line on a phone without root: a
monospace field parsed as you type, with a status line that says OK, how many
warnings, or the line and column of a syntax error - tap it to go there. Save
refuses a file that does not parse or is over 4 MiB, refuses when the file on
disk moved since it was opened, backs up to `settings.toml.bak` and reloads
once. Warnings are listed after a save; the import path only counts them.

The **schedule screen** is the list of rulesets, with the master switch, the
pause, and a line saying what the schedule is doing now - "now: work until
17:00, then home" inside a window, "now: home until 09:00" outside one, and
"Mon 09:00" rather than a bare time for a window that is not today. Which of
those sentences it is comes from the core, along with every part of it; only
the wording is here, because it lives in `purple_strings.xml` and goes through the
usual translation pipeline. The schedule tick and the focus policy went the
same way: they were written once here in the bridge and once in the desktop
fork, in C++ both times, and are now one tested function each. What
happens between the windows is a key rather than a constant: `[schedule]
outside` names the preset in force whenever no rule covers the moment, and a
window ending is a move to that, which still only undoes a preset the schedule
itself put there. The row shows that key as the file spells it, not what this
device works out from it: a ruleset may override the key, and when one does the
row says which ruleset is winning rather than showing its answer and then
saving over a key nobody here reads.

**Pausing** takes a date. "Pause the schedule" with no date is what it always
was, held off until you lift it; give it a date and the tick lifts it itself at
midnight of that day and catches up on the windows it missed in the same pass.
The pause lives in `state.toml`, so it never touches the file you edit.

A **ruleset** is a named group of rules and the devices it is for -
`any`, a class (`mobile`, `desktop`), a platform (`android`, `ios`, `macos`,
`windows`, `linux`) or one device's id - and what it does about them: disabled,
enabled, or always. Only the most specific *enabled* ruleset that applies to
this device runs, so a ruleset naming this phone replaces the one for mobiles
rather than piling on top of it; every applicable *always* ruleset runs
alongside whichever that is. A ruleset may name its own `outside`. One
settings.toml therefore describes every device you carry it to, and the phone
lists - and edits - the laptop's rulesets as well as its own. Rules written
before rulesets existed still work: they are shown as "Rules" and run
everywhere.

Tapping a ruleset opens its rules, with Mode and Applies to above them. A rule
is edited in a dialog: days, from and to, the preset (Normal first, since a
window has to be able to turn Work Mode off), enabled, delete. Rules have no
name; the app addresses one by its ruleset and its position in that ruleset and
hands the core the window and preset it read, so an outside edit landing under
an open dialog is refused rather than misapplied. Rules and rulesets the parser
refused are listed with its reason.

**This device** on the settings screen shows what this install calls itself -
`android-` and eight hex digits of a hash of the OS's own identifier, so the id
survives clearing the app's data and the raw identifier never lands in a file
you send anywhere. Tap it to give the device a name; the name goes into
`[devices]` in `settings.toml` and travels with the file, so the laptop calls
this one the same thing.

**Follow Do Not Disturb** on the same settings screen is `[focus_sync]`, the
key the desktop reads on macOS: turning any Do Not Disturb mode on puts
`enter_preset` in force, and turning it off goes back to `exit_preset` -
`previous`, the default, meaning whatever was running before. Android needs no
permission to read the interruption filter, so this is a switch and not a
prompt; the switch reflects what the parser did rather than the key, since a
`[focus_sync]` naming no `enter_preset` is turned off for you. A preset chosen
by hand during a focus session stands, and outlives it. If a schedule window
opens or closes while focus is holding the preset, leaving hands the chat list
to the schedule rather than to the preset the session started with - a window
missed for the length of a focus mode was the one case where the two features
disagreed.

Three keys new to the file, shared with the desktop. `[suggestions]
hide_invisible_p` (default true) keeps a chat the preset hides - and no extra
view or shown folder tab reaches - out of the frequent-contact strip, the
recent searches, the quick-share row, the gift and boost pickers and the OS
share sheet's direct targets. The Channels tab of global search follows the
same rule - your own channels are filtered by it, and the "similar channels"
the server suggests are left out of the tab entirely while a preset filters,
since they are the one strip not assembled out of your own chats, until
`[suggestions] recommended_channels_p = true` (default false) asks for them
back. Typed search and the forward picker still find it.

Four more surfaces are covered by the same key, each because it is a list the
app filled for you rather than one you wrote. The share sheet's own **Recent
chats** section keeps a second copy of the recent-search table instead of
reading the search screen's, so it is filtered where it loads that copy; its
top frequent-contacts row already went through the shared one. The **stories
notification exceptions** on both Notifications screens seed themselves with
the top five or six peers, and those seeded rows are the frequent strip under
another name - an exception you made by hand is yours and is left alone. The
**Contacts tab keeps its full address book by default**; its More menu offers
the optional, in-session Last Seen visibility filter described below. The
compose button opens that screen with no frequent row of its own. The **contacts
home-screen widget** is not filtered either: with no chats
picked it falls back to the top four read straight out of SQLite on the storage
thread, before the users and chats are loaded, which is the same place and the
same reason the push-eligibility mirror is left alone.

A preset's `hide_archive_p` (default true) takes the archive out of the way
while it runs: no pull-down, no row, the state of an account that never
archived anything; archiving still works, search and the Archive settings
screen still reach it, and `hide_archive_p = false` on the preset keeps the
pull. Under Normal all three are stock.

`hide_add_story_p` (default true) is the same shape for the **add-a-story
button**, your own row at the head of the stories strip: a preset that has
already named what gets through has no reason to leave a way in standing
there. Say `hide_add_story_p = false` on the preset to keep the button. A peek
puts it back, and under Normal it is untouched.

The **stories strip** above the chat list follows the preset as well, through
`stories` on the preset. `"all"` leaves it alone, `"all_unseen"` keeps whoever
still has something unwatched, `"follow"` - the default - hides whoever the
preset excludes outright and keeps whoever it is merely holding back for being
quiet, `"follow_unseen"` is both, and `"none"` turns the strip off. A
`list_order` entry or a folder overrides that for its own people with
`"always"`, `"unseen"` or `"never"`; a folder beats an entry and both beat the
policy, which is the order hiding already uses. A peek reveals stories along
with the chats they belong to. Your own row is the one none of that reaches:
it is `hide_add_story_p` and nothing else - not the `stories` policy, not a
list, not a folder - because a door to posting is not a chat the preset is
judging, and tying it to whether some list happens to name Saved Messages was
tying it to a chat it has nothing to do with. Hidden by default while a preset
filters, back under Normal and back for a peek, and the strip goes with it when
nothing is left to draw.

Three things follow the filter with it: the collapsed strip, the count in its
title, and the chain a swipe walks onward along, so swiping past the last
person shown cannot land on somebody the preset hid. Two deliberately do not.
The archive's hidden-stories strip is Telegram's own idea of hidden - the
people you moved there yourself - and has nothing to do with a preset. And the
story counters the rest of the app keeps are left alone, because filtering them
would be lying to code that never asked about a work mode.

**Last seen** is `[last_seen]`, and it answers a question the app normally
leaves hanging. Hide your own last seen and Telegram stops showing you other
people's - the server says so, in a `by_me` flag on the coarse status, and this
fork passes that on instead of printing a bare "last seen recently". With
`reasons_p` (default true) and `trade_p` (also default true), the chat header
and the profile append *Last Seen Peek* to a status that is coarse **because of
your own privacy settings**,
collapsing to an eye in a header too narrow for the sentence. Nothing is
appended when the other person hid theirs - that is their setting, and there is
no Last Seen Peek to perform - and nothing at all to "a long time ago": the server
does not say whether that is inactivity or a block, and the fork does not guess.

The words are for the two places with room for them and somewhere to put a
second tap: the chat header and the profile. Everywhere else the fork draws the
eye alone after the status - the contacts tab and the generic user rows, search
results, the group-create and add-participant pickers, the member lists on a
chat's Members screen, and the share and boost selectors. Those rows are
informational on purpose and not for want of trying: a row has exactly one
click and it belongs to the row, opening that person or ticking them, and a row
that sometimes opens a sheet instead would be worse than one that always does
the one thing. So the mark there says the fork has something to add about this
last seen, and the header and the profile are where you act on it. A remembered
read is different: it replaces the phrase underneath in every one of those
places, because what a Last Seen Peek read is a fact about that person, and a
member list still saying "last seen recently" beside a profile saying "last
seen 14:32" would be the fork disagreeing with itself in two windows of the same
app.

The Contacts page's **More** menu has **Visible or peekable last seen**.
It is an in-session filter, never a saved preference, and it applies to the
main list and Contacts search, including server and phone matches. Search keeps
only Telegram users that meet the same rule; phonebook-only contacts and other
non-user results are omitted. It keeps an ordinary exact or online status, a
remembered exact Peek that the status row currently displays, or a coarse
`by_me` status that an enabled Last Seen Peek could reveal. It leaves out
yourself, bots and deleted accounts. Turning `trade_p` off removes only the
coarse Peek candidates; exact and remembered results remain. If no contacts
match, the list explains that the filter is active and hides the New Contact
action; turning the filter off restores the ordinary empty-address-book state.

Some status lines are deliberately left alone. The chat list writes its own
subtitles, and a chat list row is the one row in the app whose whole job is to
be scanned - a mark there would be noise in the place that most needs to stay
quiet. The preview header at the top of that screen shows your *own* last seen,
where there is by definition nothing of yours in the way. The popup
notification, the add-contact screen, the phonebook share sheet and the
limit-reached sheet are each a single-purpose box where the status is context
rather than a subject. `DialogObject`'s helper is left alone for a
different reason: it is a generic formatter with no idea who is asking, so
hooking it would reach every one of those places blind. And `ProfileActivity2`
is unreachable in this build - nothing constructs it - so hooking it would be
hooking dead code.

Tapping the profile's last-seen text or the chat-header mark opens **Last Seen
Peek**. **Peek Last Seen** also appears in the chat menu and in the profile's
**More** menu. The profile text and both menu actions use the central
eligibility check: Last Seen Peeks are enabled and the server has sent a coarse
status with `by_me`. The other person therefore shares their last seen in
principle, but Telegram is withholding it because you do not share yours with
them. The first Last Seen access loads those settings before either decorating
the status or deciding whether its tap and menus are available, so a cold start
cannot leave a visible Peek action with nowhere to go. The chat menu also reads
the current user status when it opens, so a `by_me` update cannot leave it out
of step with the header. The chat-header mark is display-aware: its own
shared-core predicate requires either the explanatory tail or a remembered
read to be visible, then the peek itself rechecks central eligibility before
it starts. Actions stay
absent when the other person hid their own status, when an exact status is
already visible, for bots and deleted accounts, and when Last Seen Peeks are
disabled.

Starting a Last Seen Peek adds only that person to your last-seen allow list,
asks the server for their exact status, and restores your original privacy rules
after a success, a timeout (`trade_hold`, ten seconds by default), or an error.
Before opening the rule, the app synchronously saves the original server rules
in a private journal for that account. A deadline starts as soon as the open
request is sent, so a stalled status reply cannot extend the hold. Restoration
is checked against the server's rules before the journal is cleared. If the
app restarts with a pending journal, it retries restoration when that account
is active; a failed restore remains pending and blocks another Peek on that
account. While the app is force-stopped or offline it cannot send a restore,
so the temporary exception may remain open past the hold until it runs online
again. If the account is logged out and never reactivated on this device, this
client cannot complete the recovery; check Telegram's Last Seen privacy
settings from another active client in that case. A different account taking
the same app slot cannot use Peek while that slot holds the previous account's
pending journal; the app never applies those old rules to the new account.
The setting is labeled **Allow Last Seen Peeks**; its existing schema key remains
`trade_p` and defaults to true. The confirmation checkbox is labeled **Skip
confirmation for all future peeks on this device**. That one saved choice skips
the confirmation for every future peek on this device. Every peek still requires
a tap, still shares with only the selected person, and still ends after the short
hold. **Skip Last Seen Peek confirmation** in Purple settings reflects the same
device choice; turning it off makes the confirmation appear again. This switch
is independent of `trade_p`: it never enables or disables Last Seen Peeks.

What came back is remembered for `trade_remember` (a day) and shown in place of
whatever the status says, as "last seen 14:32 · as of 3 min ago". Another peek
with the same person has to wait out `trade_cooldown` (five minutes), so a tap
cannot become a standing subscription. Every read is listed under **Last Seen
Peeks** on the Purple settings screen. A peek that returned nothing is listed
too, because the seconds of exposure happened either way.

That read survives their status going quiet. If they stop being merely coarse
and become **a long time ago** - they went inactive, or shut you out - the
remembered line stays, for as long as `trade_remember` keeps it: what gates it
is the age of the memory, not the shape of the status underneath, and a read
does not stop being a real moment that was really read because they moved since.
If anything that is when it is worth the most, because it is now the only moment
anybody has. The only thing that takes its place is a fresher one: the server
handing over a real time again. The line is not tappable there, because your
privacy setting is no longer what hides their status, and "a long time ago" is
still never *explained*, since the server is
not withholding a moment and there is nobody to attribute it to.

With `trade_p` enabled, the remembered line is a link too, and that is a repair
rather than a flourish. The tail used to be the only door into the sheet, so the
first peek replaced the door with the read and the next peek was unreachable for
a whole `trade_remember` unless the record happened to expire first. Tapping the
remembered line now opens the same sheet, which says what was last read and
counts the wait down - *You can peek again in 3:12*, recomputed from the clock
every second rather than decremented, so a box left open across a suspend does
not go on counting time that has already been spent. The button beside it is
held disabled until the wait runs out and then becomes **Peek Again** without
the box having to be closed and opened again. The line stops being a link when
their last seen is no longer coarse because of *your* rules: they have changed
their own privacy since, and a Last Seen Peek is no longer eligible.

The other refusals are still toasts, because none of them is a wait: Last Seen
Peeks being disabled, a last seen that is not coarse because of your own rules,
and a peek already running are each a "no" that will not turn into a "yes" while
the box sits there. A remembered exact read is shown whatever `reasons_p` says.
That switch governs the fork *explaining* a status; a read the user asked for out
loud is an answer to their own question, and turning the explanations off should
not hide it. Turning `trade_p` off removes the suffix and every Peek action,
including the remembered line's tap, but keeps that valid remembered result
visible and inert.

The same Last Seen Peek also replaces Telegram's permanent-sharing button in a
message's *seen by* sheet. Its hidden-status row stays clickable for an eligible
Peek target on every account tier and opens the Peek version of the sheet rather
than the read-receipt version. With `trade_p = false` there is no button there;
the sheet explains where to enable Last Seen Peeks and where Telegram's own
Privacy settings live if the user deliberately wants to share with everybody.
This button requires `trade_p`; the explanatory suffix requires both `trade_p`
and `reasons_p`.

`PurpleLastSeenSheet` adapts only the last-seen half of the stock sheet. Its
button guard always consumes that case, including disabled or ineligible peeks,
so the stock permanent AllowAll request stays unreachable. The read-time branch
and Premium section remain upstream except the retained empty name for an
unresolved positive dialog id: the stock lookup keeps its null guard, so
UserObject.getFirstName(null) cannot replace that empty name with "DELETED". `bindReadRow` runs inside the restored
request callback and gives an eligible user the Peek sheet without changing the
read request or its completion. Last-seen labels and button removal stay
independent of Premium availability; a missing safe fragment never falls back
to permanent sharing.

`PurpleSubtitleTrade` owns only the drawn target and its touch sequence. It uses
the header's public subtitle and avatar views for the original hit rectangle
and available width. The container retains its private pressed, bounce and
long-press resets and runs them before opening the trade. Clearing the drawn
target does not reset an in-progress touch; title taps, stock profile navigation
and long presses follow the same paths. The six user cells keep one decoration
around the original status expression, avoiding an extra layout or scroll-delay
reset. The profile's status button and right-drawable tap remain replacements,
with menu ownership in `PurpleLastSeenTrade` and its reserved id.

`PurpleLastSeenTrade.start` runs once at the existing main-thread application
initialization point. Calls from an existing off-thread initialization path
post start to the main looper before touching the started flag or registering
observers. Main-thread calls retain the original deferred recover dispatch; a
missing application handler stays a no-op.
An idempotent startup hook immediately after `LaunchActivity.super.onResume()`
ensures a handler-ready resume retries recovery registration if early
initialization reached `start()` before the handler existed. Its per-account
observers consult the event
account and the selected account when the event arrives. Only a selected-account
Connected event recovers pending privacy restoration. Once registered, the
application lifecycle callback recovers when a LaunchActivity resumes during `super.onResume()`, before
the rest of that activity's resume body. Existing restore journals, owner checks,
requests, retries and trade lifetime remain in `recover` unchanged.

The Settings entry stays between Folders and Devices and opens the complete
Purple settings screen. `PurpleSettingsRow` owns its reserved row id and subtitle;
`SettingsActivity` passes the row owner's `currentAccount` for the label contract.
The current policy and subtitle still read shared app-wide state. Loading that
state in the helper preserves the label when Settings is the first screen opened.
`PurpleSettingsActivity` is unchanged by this extraction.

Screen-time hooks stay in `ChatActivityEnterView` at the original voice,
attachment, text-change, reply, send and edit points. `PurpleScreenTime` owns the
three action guards; draft restoration, reply clear and repeated-object edits
keep their exclusions. `LaunchActivity` keeps the app-lock and foreground hooks:
foreground resume stays after `onResumeStaticCallback` and before
`actionBarLayout.onResume()` so Foreground precedes the chat's Open. Activity
pause differs from fragment pause during navigation. `ScreenReceiver` ends
foreground time on screen-off; screen-on alone does not restart it.

**Time pulse** reminds you how long you have actively used Purple with a
touch-through glow. See [time-pulse settings](docs/time-pulse.md).

**Screen time** is `[screen_time]`, and it is off until `enabled_p = true` says
otherwise - it is a record of what you looked at and for how long, and nothing
should start keeping one of those because a version number moved. With it on,
the app appends raw events to `screentime.log` beside `settings.toml`: a chat
coming to the front and leaving it, the app entering and leaving the
foreground, the screen locking, the preset changing, a peek starting and
ending, and the send actions - a
composer edit, a send, a voice recording started, an attachment picked, a reply
or an edit begun. Time that is not in a chat - the list, search, settings - is
its own bucket, "elsewhere", so the splits add up to foreground time rather
than to something smaller with no name. Nothing is ever sent anywhere: the file
lives in the app's private storage, it is not part of the Saved Messages
exchange, and two devices would double-count nothing useful anyway.

What the log does *not* hold is a single total. Sessions, the active-versus-
reading split and every number on the screen are derived by the shared core at
read time, out of the raw lines and the thresholds in force when you look - so
changing one re-reads the history you already have instead of only shaping what
happens next. `action_span` (3 s) is how long one send action counts as active,
and also the throttle on composer edits, so a burst of typing is one event and
not one per key. `active_gap` (30 s) is how close two actions have to be for
the whole gap between them to count as well, which is what makes a conversation
read as active time rather than a row of three-second spikes. `idle_after`
(60 s) without a touch, scroll or send pauses the session, stamped back to
where the input actually stopped. `retention_days` (90) is how much is kept;
the log is walked for expired lines once a day, and 0 keeps everything.

Settings → Purple → **Screen time** draws it, with last week's line as the
row's own subtitle. A period switcher (Today, Week, Month, or a custom range
from two date pickers), a headline with the total, the active share and the
change against the period before, a bar chart stacked by chat kind - hours for
Today, days otherwise - and the chats ranked with proportional bars and each
one's active share. Tapping a chat opens its own page: the same chart and the
same hour-of-day profile for that chat alone. Chips filter it: active only,
one kind, one preset. Under that, **Reading load** folds every day in the
period onto one clock, which is what a schedule window gets placed by;
**Hidden while peeking** is the time spent in chats the running preset was
hiding; **Peeked** is how often a peek was started in the period and how long
the peeks ran; and a month gets an hour-by-weekday heat map. Export writes a
CSV to the app's cache and hands it to the share sheet.

Those last two are not the same number. Hidden-while-peeking is time spent *in*
the chats the preset hides, and most peeks are a look at the chat list itself -
they reveal the list, nothing on it gets opened, and that use shows up in
**Peeked** and nowhere else. Peek is the way out of the preset, so how much it
is used is how much of the period the preset was not being kept to, which is the
figure worth having. The log gains a line when a peek starts and another when it
ends, and one more whenever a running peek's deadline moves - that last is what
lets a peek that outlived the process be counted as the minutes it really ran
rather than as every hour until the app was next opened.

Every length on that screen is written by the shared core, so both clients
spell one the same way: `1 d 3 h 2 m`, `1 h`, `59 m`, `48 s`, and `0 s` for
nothing at all. The day unit is new here - a chat with twenty-seven hours in it
used to read as `27 h` - and an empty bar now says `0 s` rather than a bare
`0`.

Day boundaries are decided in the device's own local time, read from the C
library, which knows the whole daylight-saving rule - so a range that straddles
a change still has days of the right length. Java measures the offset in force
and the bridge checks its answer against it before trusting it; if the two ever
disagree the offset wins, which is an hour out across a change and right the
rest of the year. Qt's named zones are never asked for: resolving one needs a
JavaVM this library deliberately never installs, and asking crashed the process.

**Budgets** are `[[screen_time.budgets]]`, each with a `target` (`all`,
`chat:<id>`, `kind:<kind>`, `preset:<name>`), a `per_day`, and a `mode`. A
`soft` budget shows a bulletin at the limit, once per chat per day, and does
nothing else. A `hard` one puts a cover over the message list and the composer
naming the budget, with one `snooze` (5 m by default, at most `snoozes_per_day`
= 2; either at 0 disables it and makes the cap absolute). A hard cap never
touches messages or notifications - the chat still receives, still notifies,
is still in the list and still searchable - and the session keeps recording
behind the cover, counted as reading, so time spent sitting on it still shows
in the total. The Screen time screen lists the budgets with what each has spent
today and edits them in place - Add budget, or tap one, for a dialog over the
target, the allowance, the mode and the two snooze numbers - writing through the
core's budget splices, so a block keeps its comments and only the keys you
changed are rewritten.

The live chat's cover checks take an in-memory snapshot through the recorder's
queue, so queued events are included and a still-foreground open session is
bounded by the check's current time. This makes ordinary reading and touches
count toward a running budget without waiting for a later navigation or app
restart. The snapshot also respects the input idle deadline. Its temporary
boundary events are never appended to `screentime.log`; persisted history,
snooze preferences and the shared core's last-known-event rule stay unchanged.

When a chat's views are rebuilt, for example after changing the interface
language, its hard-budget cover is recreated in the current content view,
below the action bar. It is added after the existing content children so the
composer, which is added after the header, stays behind the cover too. The
header's Back action remains outside its bounds. The new view picks up the
current strings and colors; the day's used snoozes stay in the existing
preferences.

A hard cover also moves keyboard focus away from the composer and closes its
keyboard and emoji or bot panel, including a keyboard that was already open.
The current composer's descendants cannot regain focus while covered. The
cover reconciles the IME's served view after moving focus, without clearing or
rewriting the draft. A valid selection range is saved before focus and IME
reconciliation and restored afterward only to the same current composer,
editor and editable text buffer while both indices remain valid. Snoozing or
disabling Screen time restores that exact
composer's original focus policy; the next normal tap can open the keyboard.
The header remains accessible, and a repeated cover check leaves header focus
alone.

`PurpleFolders` carries the actor account through list and strip hooks while
preserving the current shared app-wide policy and view definitions. The fixed
Gate still exposes legacy accountless flag, shown-filter and pin-refill methods;
the facade delegates those unchanged rather than inventing per-account state.
MessagesController passes its own currentAccount, including a separate owner
argument for promo exclusion because its protected account field has no public
getter. isPromoDialog(id, false) preserves the original promo short circuit.
The promo row still reaches stock removal and reinsertion exactly once.

Collapsed community rows update the last-message date first, then skip uncounted
chats before the stock unread-count and mark block. The stock remainder and
side effects stay in their original order. Nothing follows either enclosing
collapsed block before the loop ends; future upstream statements there would
need an explicit decision about the continue.

`PurpleHints.visibleTopPeers` applies the existing shortcut predicates to the
owning account and preserves peer identity/order, returning the original hints
list when no filtering applies. The local hints variable is scoped inside the
passcode block and shadows the field for the restored stock capped loop. A
hidden target cannot consume a shortcut slot. Notification exceptions retain
the stock copy and the existing Gate visibility walk, mutating only that new
caller-owned list before storage-thread seeding. User-created exceptions,
loadHints timing, notifications defaults and mute toggles stay unchanged.

Mute toggles and notification exception labels ask mutedWithoutPreset, while
effective delivery and unread state still ask isDialogMuted. Folder membership
ignores a preset's added mute so Exclude muted cannot create a feedback loop.
FilterTabsView passes the same late selected account its own save/order requests
already use; the facade never takes a new global account snapshot.

Work Mode is ported, the launch-time offer of a settings import included. The
contents of a folder tab are deliberately unfiltered: a preset decides its own
view, a folder decides its own tab.

### Local Premium hooks

PurpleLocalPremium.on() delegates to the existing shared PurpleGate.localPremium()
decision, including its original lazy load and fallback. Local Premium remains
outside Work Mode account lists. TranslateController keeps its master switch and
stock account/autotranslation expressions, with the Local Premium early returns
at the two named seams. The existing language restriction term is unchanged.
VideoAds keeps its loading/loaded gate and stock Premium/settings guard; Local
Premium stops the request before its stock work.

MessagesController checks withholdSponsored(currentAccount, dialogId) before
any sponsored cache lookup. Cached ads cannot be returned while Local Premium
is on. ChatActivity keeps its exact stock premium/settings early return and
removes only the accepted A2 purple.withholdSponsored hook; PurpleChatHooks
loses only that sponsored method. Its other hooks and settings-import code
remain unchanged. The same two sponsored log messages now fire per controller
invocation, including cache hits. The Local Premium cache-only removal path
does not call this request policy or write its log. A "requested"
line records the existing policy answer, not proof of an actual network request.
The "(your setting)" log was removed in A2 and is not restored here.

addSponsoredMessages treats null as nothing to add. removeFromSponsored uses
a separate Purple removal helper: Local Premium on admits only the original
loading or unexpired cache hit without a request; off uses the original getter.
Its bot-message fast path, null handling and cached messages removal stay exact.
Missing or expired caches make no request while Local Premium is on.

Folder unlocking takes the real controller and its actor account explicitly.
The fixed controller accessors are protected; public UserConfig.getInstance(account)
and NotificationCenter.getInstance(account) resolve the same account-owned
instances as those accessors. Only Local Premium on for a non-Premium account
clears existing locked flags. The folder count limit enforced by the server
is unchanged. The same over-limit-only folder log follows the clear/stock
lock work and precedes the one changed-only dialogFiltersUpdated notification.
Helpers retain no owner, collection or asynchronous state.

### Storage unread counter hooks

MessagesStorage retains each stock collection and per-peer counter chain.
PurpleUnreadMirror starts with the real storage account after the existing
in-place reset and collection bookkeeping. Its six int[2][2] arrays and the
read pass's two int[2] mention arrays remain the original storage-owned objects.
Each after hook runs after the entire stock chain and before its trailing
usersDict/chatsDict put or encryptedChatsByUsersCount bookkeeping. Uncounted
user/chat classification and lazy community lookup are skipped; preceding and
trailing bookkeeping still run. Encrypted peers retain counter-cell rollback.
Every changed cell is handled, including a mention and a channel/group increment
for the same read-pass peer.

The full-pass shown-only arrays accumulate counted visible changes. The six
pick locals read those arrays only for the main tab; folders and Archive read
the original corrected counter arrays. The read pass instead counts unshown
counted peers and holds the main delta while requesting the same debounced
recount. Its chat hook passes !ChatObject.isCommunity(chat), preserving the
community no-op for unshown accounting. Mirrors belong to one pass on the
storage thread, re-snapshot after each item, and retain no cross-pass state.

PurpleCounters preserves the full-pass uncounted log before the filter loop,
the main stock-sum log after the main assignment, and the read-pass uncounted
log before the hold/recount decision. The public
updateAllFiltersCountersForPurple method remains a one-line compatibility hook
because the unchanged Gate calls it. The hook passes this explicitly, so even
a separately constructed storage keeps its own queue and reset receiver. The
account-only helper resolves the existing singleton for its own callers. The
owner-taking helper posts the same
resetAllUnreadCounters(false) work through that account's public storage queue.
User/chat classification captures one account-bound counted answer before any
collapsed-community lookup and uses that same answer for mirror accounting.
Uncounted children must not lazily admit their linked community into the folder
exception dictionary. Trailing user/chat dictionary and encrypted bookkeeping
remain outside that eligibility guard. No early collection or type-loop skip
replaces stock bookkeeping. The seven
existing exception-walk guards remain because collapsed-community queries
lazily populate chatsDict. The original audit names all eight adjacent counter
arrays; any added array must be mirrored explicitly before the refactor is safe.

#### Stories strip implementation

`PurpleStories` owns the shown-list, self-row, presence and title-count
policies. `StoriesController.hasStories()` and `hasOnlySelfStories()` retain
upstream bodies behind filtering guards. The raw controller list still feeds
counters and archive machinery. Every helper receives the invoking account
and the same controller instance, using its public raw-list getter instead
of exposing private fields or finding another controller.

The shown-list accessor returns the original list when filtering is off or
all peers are accepted. The first rejected peer creates a prefix copy; later
accepted peers are appended in their original order. It does not mutate,
sort, deduplicate or cache the controller list. Peer eligibility passes the
owner's unread answer to the existing Gate policy, including its self-id
special case. The account argument on the self-row facade is an ownership
seam; `addStoryShown` in `PurpleGate` remains the shared policy. It is true
outside filtering or during a peek, and otherwise follows `hide_add_story_p`.

The cell keeps its cached self-row answer, archive suppression and size
adjustment. Its collapsed row asks self eligibility before unread state,
then checks self stories and the shown-list size at most three. Presence asks
the shown list; the only-self helper computes that list before asking about
self stories. If every peer and the add-story row are hidden, neither
presence predicate keeps an empty strip visible. Hiding only the add-story
row does not hide other peers. The title evaluates the original server-count
getter first, then uses the visible size while filtering a non-archive strip.

`DialogStoriesCell`, the viewer's growing onward chain and the push-opening
tail use the same shown-list facade. Their archive branches keep the exact
unfiltered hidden-list route, including the viewer's `hiddedStories` flag.
The push-named prefix and existing copying behavior are unchanged. Changes
in these four upstream files are only the controller guards/import, cell
hooks/import and viewer/push accessor substitutions. Check Normal, all-hidden
plus hidden add-story, add-story-only hiding, viewer/push hidden peers and
title counts against the actual app after compiler qualification.

#### Hints and suggestions implementation

`PurpleHints.visibleHints(account)` supplies the same visible-list contract
to search counts and row binding, share binding and taps, quick share, the
boost selector and multi-contacts. It obtains that account's MediaDataController
hints once, reads hiding-everywhere before hiding-suggestions and returns the
original list when neither is active. Otherwise it takes one conditional
folder snapshot, allocates one result and retains the same accepted peer
objects in their original order. The everywhere test short-circuits first;
the suggestions predicate remains at its following call site even when the
captured suggestions switch is false. There is no sorting, mutation or cache.

Typed search uses only the everywhere policy, as the first filter guard.
The helper maps a User to its id, a Chat to the negative id, an EncryptedChat
to its encrypted dialog id, and all other objects, including null, to zero.
Even that zero goes through the existing Gate predicate. All picker
restrictions remain after the guard. When a local result is removed, its
matching name is removed at the same index before the loop index is adjusted,
so a hidden first hit cannot shift names onto the next avatar.

Recent search and the share sheet take a new suggestion-folder snapshot once
per invocation, before their loops and query branches. They reuse that same
snapshot for each row. No cross-pass cache is introduced: resolution
generation alone does not establish invalidation for mutable folder data or
clock/preset state. The share recent guard keeps its two original predicates
and short-circuit order; its dialog guard keeps the dialog-object overload,
without an eager id read. Typed searches stay separate from suggestions.

Recommended channels use the shared `recommendedChannelsShown()` policy:
Normal returns true; filtering reads the existing state and requires its
recommendedChannels flag. The channel adapter's collections, cached/loading
paths and collapse logic are unchanged, and the pager calls the policy at
the same request point. Its existing notification branch already rebuilds
on preset refresh, so no extra observer is needed. The seven upstream files
retain only imports and narrow helper calls; rationale lives here. Verify
hidden hints, taps under the finger, result/name/avatar alignment and the
recommendation switch in the actual app after compiler qualification.

#### Startup, defaults and app names

`PurpleBuildVars.apply()` runs first in BuildVars' existing static block. The
upstream mutable declarations remain intact; the helper assigns the same
BuildConfig.APP_ID and APP_HASH expressions and disables passkeys before the
original logging setup. BuildConfig values still come from the existing
build scripts, with no alternate identifiers or credential source.

`PurpleDefaults` keeps its existing compile-time constants and constructor.
Its ownAppName(key, res) handles only AppName and AppNameBeta, matched by
resource id or key, before LocaleController's getStringV2 consults the cloud
pack or the generated strings asset, both of which carry Telegram's name. It
reads the Android resource that the standalone overlay sets and logs any
failure. If no value is available it returns LOC_ERR, so an own-name error
cannot fall through to cloud names. Other strings return null from this helper
and follow upstream's cloud and asset path unchanged.

The keep-alive helper is deliberately only the existing pushService `else`
fallback, rather than an override after an eager upstream preference read.
The original contains/explicit getBoolean branch remains. KEEP_ALIVE_SERVICE
still short-circuits selected-account and main-settings lookup when true;
there is no second contains check, extra initialization or preference write.
ConnectionsManager's background default remains the same constant, and all
existing settings-screen and archive-default callers retain their behavior.

`PurplePasscode` uses a reentrancy flag around a plain SharedConfig check.
Recursive calls while the flag is set execute the exact restored upstream
hash/salt-migration body. A successful plain input returns before native
keyboard mapping. Only a failed plain check maps the input; a changed mapped
string is checked the same way, and finally always clears the flag. Correct
legacy passcodes still migrate once. A failed supported non-null input may
run one extra plain hash after the helper returns false. The actual callers
are passcode UI callbacks; their single-thread assumption does not establish
universal concurrency safety, null behavior or side-effect-free failure,
since the original exception paths can log. Keep native mapping exceptions
and existing caller retry/error handling intact and qualify cold/resumed
plain, Persian-layout and wrong-input cases in the actual app.

Launcher alias defaults, icon tint invalidation, provider paths and session
archive ignore patterns retain their executable/resource meaning; only fork
rationale was moved here. The stock icon stays available and Purple stays
the initially enabled alias. Google-services configuration is unchanged:
removing a conditional stub requires actual processGoogleServices proof on
the approved build host, and the standalone append must remain. Source
preparation alone does not qualify that removal or login/service behavior.


The optional Contacts Last Seen filter is owned by one
`PurpleContactsLastSeenFilter` per screen. Its menu and dialog-filter observer
retain the original screen lifecycle and account; status refresh stays after
visible row updates and before the stock sort. Picker menu eligibility is
unchanged. `PurpleContactsFilter` owns the filtered section, letter and online
snapshots, accepted-result counting and indexing, and backward removal of
rejected local users with their names. A null adapter helper selects the exact
ordinary collections. The filter still delegates to the shared
`PurpleLastSeen.canSeeOrPeek` policy.

The upstream seams are ContactsActivity's helper calls, ContactsAdapter's
predicate setter and collection accessors, and SearchAdapter's three protected
policy hooks and count/item swaps. ContactsEmptyView keeps its original setter
because it writes private final fields. ActionBarMenuItem keeps its stock drag-selection path and adds one guarded
Purple eligibility call for the filter row, so its reserved id remains usable
with both a separate tap and a press-drag-release gesture. Other reserved or
separator tags retain the original exclusion. The More container and its existing
filter action use helper-owned reserved ids; there is no extra peek action.

After an upstream merge, verify section letters and fast scroll, the online
list, local/phone/global search mappings and first/last global classification,
filtered empty text with no invite action, picker menus, and observer removal
on the actual application. Source extraction does not establish these runtime
contracts.

### Push notifications

`[notifications].preview_always` in `settings.toml` lets messages and reactions
from selected chats show their title, sender, content, and available media even
when Purple Telegram's preview settings or passcode screen would otherwise hide
them. Bots and channels are included by default. Set `preview_always = []` to
remove those defaults, or use typed entries such as `"private:123"` and
`"group:456"`. The full syntax is in
`TMessagesProj/jni/purple/docs/notifications.md`. This affects displayed
content only: Work Mode still controls delivery, passcode-locked replies stay
disabled, secret chats and unresolved peers stay hidden, and Android's
notification privacy settings still apply.

The preview decision lives in `PurpleNotify`. Direct message previews test
story push, story mention and story reaction flags before reading the dialog
id, because that getter can fill the message's cached id. A summary first
requires exactly one push dialog and uses its already computed id. The
grouped case remains different: it excludes story groups and story reactions,
allows the existing story-mention case, and takes the non-story group's last
message. These routes preserve the existing peer/account and secret-media
privacy decisions.

The group-summary avatar gate keeps `passcode && !previewAlways`. Grouped
notifications keep upstream's passcode block intact, saving the name and
photo before it and restoring them afterward only for the same preview
decision. Locked replies remain disabled. `PurpleNotify.silenced` loads the
gate before asking about the current account's mute, then the controller's
original override lookup runs when that early return does not apply. This
loads settings for background notifications even when no chat list has opened.

There is no FCM push in this fork, and no Firebase project of your own will
bring it back. Telegram's servers deliver pushes through Telegram's own Firebase
project only, so a token from any other project is unusable to them — and the
upstream `google-services.json` cannot be borrowed either: its API key is
locked to the official package names, and Firebase answers this app's
registration with a 403, "Requests from this Android client application
org.purple.telegram are blocked" (seen in logcat on first launch). The app
handles the failure quietly.

What works instead is the same thing that works on phones without Google
services: the background connection. **This fork turns it on by default**,
because without push it is the only way a notification ever arrives here and an
install that inherited upstream's "off" is silently unable to notify. The switch
is still there - Settings → Notifications and Sounds → **Background
Connection** - and turning it off is remembered.

**Keep-Alive Service**, next to it, is on by default too. It is a sticky
service and a relaunch broadcast, not a foreground service, so it costs no
permanent notification; what it buys is the process being asked back after the
OS kills it, which is the only thing standing in for push once the connection
is gone. Turning it off is remembered as well.

The launcher icon is the fork's own purple one from the first install. The
stock icon is still in Settings → Appearance → **App Icon**, as the first tile,
for whoever wants the app to look like Telegram on the home screen. The tint
of a notification's icon follows the choice, so the shade matches the home
screen.

See `docs/purple/defaults.md` in the desktop repository for this and the other
defaults this fork changes.

### Testing on an emulator

Private build-machine notes live in the private purple-build repo; when it is cloned at ~/.purple-build, see ~/.purple-build/readme.md.

---

### Localized app names

The standalone app owns `AppName` and `AppNameBeta` overrides in
`TMessagesProj_AppStandalone/src/main/res/values-*/purple_app_name.xml` for
Arabic, German, Spanish, Italian, Korean, Dutch, Brazilian Portuguese,
Russian and Ukrainian. Each file contains only `Purple Telegram` and
`Purple Telegram Beta`; the corresponding complete library translations
remain identical to upstream. The default names live in
`TMessagesProj_AppStandalone/src/main/res/values/purple_app_name.xml`.

The standalone application depends on `TMessagesProj` and uses its own
`src/main/res` resources for the same qualifiers. App resources are intended
to override library resources; confirm the actual merge and packaged names
in the default configuration and all nine locales after a build. When
upstream adds a locale or an `AppName` resource, check the matching standalone
qualifier and add both names there. Keep unrelated translation resources in
the library and compare the sorted packaged string pool before and after.

## Telegram messenger for Android

[Telegram](https://telegram.org) is a messaging app with a focus on speed and security. It’s superfast, simple and free.
This repo contains the official source code for [Telegram App for Android](https://play.google.com/store/apps/details?id=org.telegram.messenger).

## Creating your Telegram Application

We welcome all developers to use our API and source code to create applications on our platform.
There are several things we require from **all developers** for the moment.

1. [**Obtain your own api_id**](https://core.telegram.org/api/obtaining_api_id) for your application.
2. Please **do not** use the name Telegram for your app — or make sure your users understand that it is unofficial.
3. Kindly **do not** use our standard logo (white paper plane in a blue circle) as your app's logo.
3. Please study our [**security guidelines**](https://core.telegram.org/mtproto/security_guidelines) and take good care of your users' data and privacy.
4. Please remember to publish **your** code too in order to comply with the licences.

### API, Protocol documentation

Telegram API manuals: https://core.telegram.org/api

MTproto protocol manuals: https://core.telegram.org/mtproto

### Compilation Guide

**Note**: In order to support [reproducible builds](https://core.telegram.org/reproducible-builds), this repo contains dummy release.keystore,  google-services.json and filled variables inside BuildVars.java. Before publishing your own APKs please make sure to replace all these files with your own.

You will require Android Studio 2025.1.4, Android NDK 27.2.12479018 and Android SDK 36.

1. Clone the Telegram source code with its submodules:
   ```bash
   git clone --recursive --shallow-submodules https://github.com/DrKLO/Telegram.git Telegram
   ```
   In case you forgot the `--recursive` flag, change to the `Telegram` directory and run:
   ```bash
   git submodule init && git submodule update --init --recursive --depth=1
   ```
2. Copy your release.keystore into TMessagesProj/config
3. Fill out RELEASE_KEY_PASSWORD, RELEASE_KEY_ALIAS, RELEASE_STORE_PASSWORD in gradle.properties to access your  release.keystore
4.  Go to https://console.firebase.google.com/, create two android apps with application IDs org.telegram.messenger and org.telegram.messenger.beta, turn on firebase messaging and download google-services.json, which should be copied to the same folder as TMessagesProj.
5. Open the project in the Studio (note that it should be opened, NOT imported).
6. Fill out values in TMessagesProj/src/main/java/org/telegram/messenger/BuildVars.java – there’s a link for each of the variables showing where and which data to obtain.
7. You are ready to compile Telegram.

### Localization

We moved all translations to https://translations.telegram.org/en/android/. Please use it.

### Sponsored cache removal during Local Premium

The display/request hook refuses sponsored content before cache access while
Local Premium is enabled. The existing removal caller separately receives only
an already cached loading or unexpired result through the owning controller;
its original removal and bot-message fast path stay unchanged. This path makes
no sponsored request while Local Premium is enabled. With the switch off, it
uses the original getter. Missing or expired cached results under Local Premium
remain absent; this is an intentional request omission, not cache clearing.
Keep the original elapsedRealtime, absolute-difference and five-minute cache
eligibility together with this removal hook when merging upstream.

## Saving protected media and screenshots

Purple offers Save to gallery and Save to downloads for locally available media,
including protected chats and disappearing photos, videos and voice messages.
Open disappearing photos or videos and use their overflow menu to save while
available. The view-once voice and round-video player also has a save overflow
menu; the chat context menu offers downloads before playback.
If the file has not downloaded yet, download or open it before saving.

The existing automatic gallery-save preference also works for regular protected
chats. Disappearing media still requires an explicit save.

Content screens allow screenshots. Local passcode and payment-screen protection
keep their separate behavior. Server permissions, message timers and the
deletion of expired source media are unchanged. A save is an explicit export,
not an automatic archive of disappearing messages.

The content policy and export stream live in `PurpleContentPolicy` and
`PurpleMediaSave`. `ChatActivity` delegates menu rows and selection eligibility;
`PhotoViewer` exposes gallery saving; `SecretMediaViewer` delegates an overflow
menu; `AudioPlayerAlert` adds local downloads; `PeerStoriesView` exposes gallery
saving. Content-only screenshot hooks are in these viewers, `SecretVoicePlayer`,
`StoryViewer`, `ProfileActivity`, `ChatMessageCell` and `TranslateAlert2`.
`FileLoader` delegates only the protection-metadata gates for automatic saving.
See [the content saving notes](docs/content-saving.md) for export details.

## Forwarding from restricted chats

Telegram's server refuses to forward messages out of a chat that restricts
forwarding, and refuses its media when it is sent again by reference. Purple
sends **copies** instead: new messages from you with the same text, formatting
and files.

Forward works as usual, from a selection, a message's menu or a profile's shared
media. Pick a chat, and Purple says that it is sending copies. Each copy starts
with the sender's name in bold. **Hide sender's name** in the forward options
leaves the name out, and **Hide caption** leaves out captions.

What a copy keeps and loses:

- Text keeps its formatting, links and link preview. An album stays an album.
- Photos, videos, voice messages, round videos, music and files are downloaded
  if they are not on the phone yet, then uploaded again. The copies go out in
  the original order, so a large file holds back the ones after it. Closing the
  app before the last one is on its way drops the copies not sent yet.
- Stickers are sent from their own set. Stickers, round videos, contacts and
  places have no caption, so the name goes in a message before them. The same
  happens when the name would push a text over Telegram's length limit. A caption
  longer than your account may write follows as a text message.
- The "Forwarded from" header, the date, replies, reactions and bot buttons are
  not copied. A live photo is copied as a still photo.
- Polls, checklists, dice, live locations, paid and disappearing media and
  stories cannot be copied. They are skipped, and Purple says how many. Formatted
  articles are copied when they hold no media and your account has Premium.
- Where each message costs Stars or slow mode applies, Purple sends no extra
  messages: a name that needs its own message is left out, and media with an
  oversized caption is skipped.

The name is the one your app shows. For someone in your contacts, that is the
name you saved, and the people you send the copy to will read it.

Messages in one selection that are not restricted are forwarded normally, in
their place. The photo viewer and the share button beside a post still follow
Telegram's own rule.

`PurpleForwardCopies` does the work, and `PurpleForwardCopyPlan` places the name
and long texts (host suite `forward-copies`). `SendMessagesHelper.sendMessage`
hands it any forward that holds a restricted message, so every caller is covered
by one hook. `ChatActivity` and `SharedMediaLayout` ask it whether Forward stays
enabled, `ChatActivity` also for the menu row and the note under the menu, and
`MessagePreviewView` for the line that says how the messages will arrive and for
the Premium rule on hiding the name, which copies do not need.

## Unrestricted copying and Copy as Markdown

Purple allows local message copying in protected chats. Normal Copy and the new
Copy as Markdown row are offered for available message text and captions, even
when stock Telegram hides Copy. Text selection, multi-message copy and code-copy
controls follow this policy. Server permissions are not rewritten, and this does
not reveal content that has not been received.

Copy as Markdown exports the visible text, including an album caption or an
opened transcription, into the plain-text clipboard. Supported Android text spans
become bold, italic, strikethrough, links, inline/fenced code and blockquotes.
Underline uses inline HTML; unsupported visual formatting, including custom emoji
and spoiler presentation, keeps its visible text. Literal Markdown punctuation is
escaped, code fences adapt to embedded backticks, and invalid ranges are ignored.
Translation and restriction notices use the displayed text, not a hidden original.

ChatActivity adds one menu and one dispatch hook through PurpleChatHooks, with
small copy/selection policy calls. MessageObject delegates code-copy eligibility,
and MessagePreviewView allows selection copying in protected previews.
The exporter and menu logic live in PurpleMarkdown, PurpleMarkdownCopy and
PurpleCopyPolicy. These copy hooks leave screen-capture policy unchanged.

Article Copy as Markdown exports the complete displayed article block tree,
including closed details, nested/task lists, quote attributions, tables, code,
math source and media captions/credits. Merged tables and complex ordered lists
use escaped HTML when Markdown cannot represent them. Unavailable media retains
an explicit label and any supplied external link; no download or cache-path URL
is invented. An unsupported block refuses the complete action, so a successful
copy never silently ends with a placeholder.

A partial original article is resolved before copying and must preserve the
opening revision metadata and observed prefix blocks. Partial translated copies
refuse because the endpoint returns no source revision (D-M3B5-A1). Complete
displayed translations still copy without substituting original source. Requests belong to the originating chat/account and are cancelled when
the chat is destroyed or another Markdown copy starts. Deletion, replacement,
account changes, errors and still-partial replies leave the clipboard unchanged.
Album messages are composed together and copied only after every member is ready.
The multi-message selection toolbar also has a code-brackets icon, labelled
**Copy as Markdown** for accessibility. Actions use full 48dp targets. When they
do not fit beside the selected count, the remaining actions appear in the stock
More options menu. Tap More, then tap an action; this menu disables native
press-and-drag opening so every action uses its guarded tap handler. Widening the
window restores actions to the toolbar. Saved Messages keeps its native tag
availability regardless of overflow. It preserves
ordinary Copy alongside Markdown Copy,
orders migrated messages before current messages using Telegram's existing
message ordering, and resolves the complete selection before one clipboard
write. Identical numeric IDs in the two histories remain separate messages.
Genuine source is captured from new ordinary compose parts before Markdown
parsing and from verified, already acquired Markdown documents. It belongs to
the exact retained archive version and shares its purge and logout lifetime.
Received text/entities and rich-editor blocks do not establish original source.
Archive history and deleted-message viewers can copy their exact retained
version. Partial content stays explicitly partial; an unavailable structure is
retained as labelled, lossless JSON rather than fetched from a newer server body.
See [Markdown provenance](docs/markdown-provenance.md) for capture and copy rules.

The pure structural writer is PurpleArticleMarkdown. PurpleRichMessageMarkdown
adapts the received TL blocks without a UI layout; PurpleMarkdownCopy owns the
menu and guarded asynchronous action. ChatActivity's added constructor supplier
looks up the current primary/migrated message, keeping private maps private.

Inline-code and fallback link copying use the unrestricted local-copy policy.
Ordinary Markdown exports numeric and username mentions as Telegram links and
preserves styles carried by browser URL spans. Production API compilation and
host helpers do not establish native UI or clipboard acceptance; prepared cases
remain in docs/peek-controls-markdown-cases.md.

### Account settings foundation

The source-only M2 candidate and its held surfaces are described in
[docs/account-settings-m2.md](docs/account-settings-m2.md). It requires separate
Java/JNI qualification and independent review before integration.


Account-specific Last Seen reasons and Peek trade rows, file-local Send after save,
and long-press Reset for pinned non-global values are described in
[the account settings notes](docs/account-settings-m2.md#account-rows-and-reset).
The general editor, History and layered-file transfer gates remain conservative.


The Android app-wide account chooser now has actual source preview, confirmation
and guarded local-choice publication with commit-before-activation ordering.
See `docs/account-settings-m2.md` for current scope and qualification boundaries.


Explicit app-wide removal adds a source-labelled
confirmation and exact backup before changing a non-global account file to layered
settings. It reuses the shared removal registry and guarded writer. See
[the account settings notes](docs/account-settings-m2.md#explicit-removal-from-a-non-global-account-file)
for publication ordering, partial outcomes and qualified host coverage.


The account-targeted editor candidate and its guarded first-save directory
creation are described in [account settings](docs/account-settings-m2.md). Its
compiler, JNI/filesystem and UI qualification is still pending.

### Local Edit History

On Android 6 or newer, open a message menu and choose **View Edit History**.
History starts when this device observes content. The read-only pages distinguish
observations from accepted edits and show missing or unsupported content honestly.
Purple settings shows archive usage and retention gaps, plus explicit account
recovery. Logout deletes that account’s archive and dedicated keys.
A busy housekeeping queue preserves archive readiness; close and removal work
remain queued for retry. Capture gaps stay visible until recovered.
See [capture and history](docs/archive-capture.md) and
[archive storage](docs/archive-storage.md) for limits and recovery.

The per-account settings sync screen uses Magic Purple Sync: a private group found from the account's chat lists, with automatic sync, manual Check and one-time first-use choices. Dormant search, mark, setup and carry controllers have been removed. See [Magic Purple Sync](docs/sync-chat.md) and [automatic sync](docs/sync-auto.md) for scope and host qualification.

The [recording controls and bin player](docs/recording-continuity.md#recording-controls-and-bin-playback) use native media controls, inline round previews and source-preserving sends.

Settings sync picks up delivered chat updates while the app is open; see [pickup and delivery limits](docs/sync-chat.md).

Account-specific [media auto-reply](docs/media-auto-reply.md) supports voice and round notes with native controls and typed selected-chat sets.

Recorder and split failures can be investigated through the existing manual
[diagnostic log export](docs/recorder-diagnostics.md), including correlated
requests, native acknowledgements and typed track facts.
