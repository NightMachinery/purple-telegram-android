# Longer local round recording

The Media recording settings screen offers a per-account local recording length
of 1, 3, 5 or 10 minutes. The default is five minutes. An explicitly saved duration still applies. This changes recording length,
not Telegram's circle format: circles remain at most one minute. Local does not
mean offline: the delivered native recorder already uploads temporary file parts
while recording, before message-send approval. This feature does not redesign
that transport behavior.

The local preference uses the account's existing main SharedPreferences. It does
not change the shared core settings schema. UniversalFragment UItem buttons,
AlertDialog item choosers and the stock Minutes plural supply settings UI. New
explanatory text lives in purple_strings.xml.

Telegram 13.4.4 uses Camera2 for round recording. `InstantCameraView2` passes
its account's selected limit to `RoundVideoSession` when opening a take. The
session owns the immutable duration cap, deadline, preview and resume admission.
The progress ring reads the session's maximum. The composer captures the same
limit and keeps its half-second stop margin. Native encoders stream to disk and
remuxing uses a bounded 2 MiB sample buffer. Longer takes use more disk space and
processing time with the same capture codec and resolution. When navigation
pauses a running take, the camera controller and GL processor stop writing to
the departing preview surface while the recorder drains the segment. The
encoder uses its own surface. During this stop, an in-flight EGL error for a
destroyed preview window does not abort the take. Unexpected preview failures
during capture and encoder errors still follow native recovery.

Host fixtures cover preference isolation, the composer stop boundary, Camera2
resume eligibility and original-file retention. Device checks cover camera and
audio startup, capture past one minute, the playable preview, and recovery of
its file through the Recording bin.

For recordings longer than 58 seconds, Send starts preparing circle parts
in the background. The native Stars confirmation covers the planned message
count in paid chats. The Recording bin also offers an explicit one-video send.
That option preserves the full source bytes. SendMessagesHelper uses the
prepared video's track metadata and queues it without edit instructions so
the uploader reads the finished file. Camera2 materializes a preview selection
before delivery. Purple keeps a separate copy of the full original.

The splitter balances consecutive intervals around a 58-second planning
ceiling and uses AVC sync samples for the boundaries. It copies encoded video
samples and whole AAC packets to MP4 and rebases them to the same part timeline.
A muted capture keeps its video-only track. Camera2 requests a one-second
keyframe interval and requests an extra sync frame when encoder output
timestamps show that interval has passed. This covers low capture rates where
the codec can interpret its configured interval as a number of frames.
Older or damaged media can fall back to the existing converter for a part that
cannot be copied. Before queueing, Purple checks each part's dimensions, opening
sync sample, measured duration and track coverage and verifies the source hash.
Conversion keeps the existing selected PCM trim and clean-EOS tail policy.

A non-modal stock progress bulletin offers Cancel while the user moves around
the app. Every prepared part becomes eligible for send immediately. The next
part can be prepared while the current one is sent, and delivery waits for
local storage acknowledgement before starting the next enqueue. Account, peer,
topic, reply and send-as arguments stay tied to the original request. If a
send is cancelled or fails after an enqueue attempt, the app reports the
number acknowledged and asks the user to check the chat before retrying.
Cancellation frees only owned, unhanded derived files. The retained original
follows the Recording bin's normal retention policy.

Before V2 exposes a completed long preview or finishes a long active take, its
serialized file worker reserves that exact full source in the existing Recording
bin manifest. The reservation captures account, user, generation, pathname,
device and inode before copying. The worker syncs an independent bin copy,
checks original and copy hashes, then atomically commits the bin entry. Native
trim and resume require that acknowledgment. A copy or final-manifest failure
leaves the source reservation discoverable at startup, without depending on an
open descriptor or a pending callback. Repeated callbacks reuse the reservation.

The native erase hook defers its usual truncate-before-unlink operation only for
an independently protected long original or writer. Cancel, destroy and native
error cleanup can release hardware while preserving those source bytes. The
registered writer's existing snapshot reservation also keeps its full take when
this feature owns it, even with keep-discarded disabled. If a new reservation
cannot be committed, that existing writer reservation remains the recovery
fallback. Initial reservation failure aborts active finalization before remux,
completion or ordinary-entry rebinding, including cap trimming and audio removal.
A completed durable reservation with a failed copy is different: its recorded
source may coexist with the derived result until startup or a later retry saves
it. Repeated native capture callbacks must obtain the same durable admission,
including when a previous attempt failed. A failed new reservation never counts
as a saved original.

Native error handling arms the active writer before invalidating output, changing
state or publishing the stop callback, while elapsed recording time is still
available. The existing error snapshot handoff then retains the full writer even
with keep-discarded disabled; camera, writer and executor cleanup still proceeds.
Ordinary unprotected erase and the short-take discard policy remain unchanged.

Startup reconstructs ownership from the real manifest, validates source identity,
and retries the full copy before retiring its reserved pathname. A replacement
inode is refused without adopting or deleting another capture. The runtime bin
retry never sends a message. Once a synced copy and manifest are acknowledged,
native cleanup may erase the old source; the separately marked full-original bin
entry remains under normal retention. This uses the existing synced-file and
atomic-manifest contract, without a stronger claim about directory durability,
power loss, or recovery when the underlying storage itself is unavailable. Only
newly recorded media is retained. Host regressions execute the actual native
erase, native error and active-finalization methods, store and manifest code with
controlled I/O failures and reconstructed stores. Camera, handler and executor
ports check admission and cleanup ordering; Android filesystem behavior, real
executor timing and hardware release still require device checks.

A native-audio host regression executes the converter audio-initialization block,
complete AudioDecoder/AudioRecoder and PCM conversion methods, and native Track
sample timing with the production part validator. Short AAC tails
reproduce a parent coverage rejection. Corrected checks retain selected PCM,
fill the clean-EOS residual budget, reset on retry and propagate failed or
interrupted decoding. Codec, extractor/metadata, AAC packet bytes and video/GL
remain ports; this does not identify the exact device terminal failure or prove
Android encoded output, decoded continuity or physical codec progress.

Preparation timing records copy, converter fallback, readiness and local queueing.
Failures record their local stage, part index, native converter
result and exact existing rejection in the bounded Purple diagnostic log.
Track summaries include MIME class, duration, first/last/current timestamp,
sample count, sync and monotonicity facts. Times use seconds, fractional
milliseconds and fractional microseconds. Values saturate at 606 seconds, one
second beyond the source limit. Part indices run from 0 to 10 for up to eleven
circles. Fixed vocabulary and bounded fields exclude media paths, account or
chat identifiers and exception messages. Logging failures do not change
validation, returned exceptions, cancellation or cleanup. Generated copies
are still removed by the existing owner; diagnostics do not retain media.

The diagnostic host cases execute the changed production inspector, prepare
method, request catch and log sanitizer over media/codec ports. A variable-rate
589-frame timing vector exercises the coverage boundary and its reported facts.
These checks do not encode Android parts or establish successful device output.

Part coverage distinguishes the last sample start from its presentation end.
A final interval is credited only when a positive observed sample spacing of at
most 200ms and the declared track end both support it. The smallest positive
spacing caps that credit; a distant sample or arbitrary duration cannot supply
it. The existing 200ms coverage tolerance still applies to the resulting end,
and missing track duration receives no inferred extension. A declared end before
the last sample is rejected. Start, sync, order, sample-count, 60-second and
selected-duration bounds remain in force. This is a conservative tail check,
not proof of every decoded frame or sample-boundary continuity.

The host cases run complete native Track timing and production inspection with
the observed low-frame-rate sample count, timestamps and per-track durations.
They preserve the accepted first part and reject real missing tails and malformed
tracks. The timing model and observed format end differ by 44 microseconds from
90 kHz quantization; the fixture keeps those facts separate. Actual failed-part
bytes were unavailable, so native encoding and decoded continuity remain device
checks.

A drag that starts on the floating camera reserves its gesture through release
or cancellation. Chat swipe-back stays available for touches outside the
camera and for subsequent gestures.

Host fixtures exercise the production copy planner and muxer calls with
FFmpeg-backed media ports, including low-frame-rate and video-only sources.
The send fixture checks all-parts Stars confirmation, pipelined preparation,
serial local acknowledgement and cancellation with a send still pending.
