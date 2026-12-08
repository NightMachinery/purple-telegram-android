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

For recordings longer than 58 seconds, normal Send prepares circle parts by
default and opens a single review with the part count and retained-original
notice. The primary button sends those parts. A secondary button prepares one
ordinary full-length video instead and returns to review. Neither path sends
until the final review and any stock paid-message confirmation are approved.
The Recording bin marks these entries as long local recordings and offers the
same default. The retained file's measured duration decides whether the long-output review is
needed. An estimate alone never defines a selection. Camera2 materializes the
selected preview range and clears its offsets. Purple retains the full original
separately before it prepares send outputs.

Circle preparation balances consecutive source intervals with a 58-second
planning ceiling, avoiding a tiny final tail. All parts are prepared and checked
before enqueue. Each has independently encoded H.264 video and AAC audio,
measured duration at most 60 seconds, square dimensions, an opening video sync
sample, and bounded timestamps. A scoped MediaCodecVideoConvertor extension
accepts an owned AudioInput and its microsecond duration. PurpleLongRoundAudioInput
excludes fully preceding decoded blocks and uses the native decoder's partial
PCM trim, so prior-sync AAC packets are not blindly copied across a boundary.
The owned audio input emits exactly the selected-range sample budget. If the
selected source audio ends early, it preserves every decoded sample and fills
only the uncovered tail after an observed clean codec EOS. A decoder stop
without EOS, codec failure, timeout or cancellation cannot become silence.
Validation
and trim bounds remain unchanged. The caught missing-output-duration diagnostic
in native AudioDecoder falls back to extractor duration; it alone is not a
conversion failure.

Ordinary video preserves all original bytes and carries roundVideo=false.
Prepared files bypass another conversion; native send code reads their actual
media attributes. No longer-than-one-minute circle metadata is emitted.

Preparation runs on one worker, checks available disk space with a reserve,
limits duration and source size, honors cancellation and a deadline, and hashes
the source before and after. Only individually owned derived files are removed
on cancellation or failure. The bin original remains under the existing retention
policy, including after successful send. User deletion and normal retention
expiry still apply. A failed preparation can be retried from that original. If circle encoding
fails, its error dialog also offers the full ordinary-video alternative without
requiring a successful circle encode first.

Each request captures account, user, target, topic, reply and send-as arguments
before asynchronous work. Each output gets a separate copy of the same frozen
send identity. Delivery queues one part at a time and advances only after local
storage acknowledgement. This proves local queueing, not server delivery. A
timeout or identity change stops the sequence; a partial or uncertain queue
result tells the user to check the chat before retrying, rather than silently
resending potentially queued parts. No durable outbox or automatic retry is
introduced. Existing short recordings retain their prior send path.

Host tests execute the production interval plan, preparation, output attributes,
queue state and owned audio adapter over inert Android ports. A synthetic long
H.264/AAC source is split through a FFmpeg converter port, then every part is
probed and decoded. This checks the preparation contract and independently
playable synthetic outputs; it does not execute Android MediaCodec, UI rendering,
physical capture or real message sending, and does not establish sample-perfect
continuity on a device. Production delivery and preview tests cover captured
identity, delayed lookup, queue acknowledgement and original retention. Device
qualification checks Camera2, boundary audio and video,
cancellation, storage pressure, partial sends and the stock AlertDialog review
beside a stock confirmation in light, dark, long text and RTL layouts.

The owned stock AlertDialog review, preparation-error dialog and spinner attach
cleanup to the builder's internal pre-dismiss hook. BaseFragment and its shown
StoryViewer or PremiumPreviewBottomSheet may replace Android's dismissal
listener; that native listener remains available for playback, visual and fragment
cleanup. The internal hook runs independently and closes the active request on
cancellation, back, outside dismissal or unexpected spinner dismissal, allowing
the same bin entry to be reviewed again. A refused show closes the request too.
A deliberately replaced review marks its format choice before opening the next
spinner, and completed preparation clears that spinner's ownership before
intentional dismissal. Late worker results cannot reopen a closed request.

Host regressions execute the actual review, preparation and cleanup methods,
all three BaseFragment.showDialog overloads, both native sheet showDialog
implementations, AlertDialog.dismiss and its internal pre-dismiss setter.
Exact-parent controls reproduce lost cleanup for review, preparation error and
spinner in each sheet. Corrected code preserves both owned request cleanup and
native sheet cleanup, permits same-entry retry and keeps neutral/fallback work
alive. Circles remain the default, cancellation enqueues nothing, paid approval
covers the prepared count, and duplicate or late approval cannot restart or abort
an accepted sequence. Android window and button dispatch, handlers, workers,
media preparation, playback and texture surfaces remain ports. This source
ordering evidence does not attribute the observed device retry to an exact
runtime callback, or replace a device cancellation/retry and decoded-media pass.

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

Muted Camera2 results may contain video only. Sending one ordinary video
preserves that track set and the selected range. Circle parts encode explicit
AAC silence when the selected source has no audio, without opening a decoder
for the retained unmuted original. Every derived track set and duration is
checked before review. Synthetic host decode covers silent outputs; Android
codec behavior still needs device qualification.

After cancelling native paid approval or its Stars sheet, an explicit Send can
replace only that same account owner’s payment request with zero enqueue attempts.
The old generation closes before the new review opens; late payment callbacks
cannot send or revoke the replacement. An approved or attempted send remains
protected against replacement and blind retry.

A native-audio host regression executes the converter audio-initialization block,
complete AudioDecoder/AudioRecoder and PCM conversion methods, and native Track
sample timing with the production part validator. Short AAC tails
reproduce a parent coverage rejection. Corrected checks retain selected PCM,
fill the clean-EOS residual budget, reset on retry and propagate failed or
interrupted decoding. Codec, extractor/metadata, AAC packet bytes and video/GL
remain ports; this does not identify the exact device terminal failure or prove
Android encoded output, decoded continuity or physical codec progress.

Preparation failures record their local stage, part index, native converter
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
