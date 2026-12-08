package org.telegram.messenger.purple;

import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.os.SystemClock;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.VideoEditedInfo;
import org.telegram.messenger.video.MediaCodecVideoConvertor;
import org.telegram.messenger.video.audio_input.AudioInput;
import org.telegram.messenger.video.audio_input.BlankAudioInput;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.security.MessageDigest;

public final class PurpleLongRoundMedia {
    private static final long RESERVE = 64L * 1024 * 1024;
    public static final class Facts {
        public final long durationMs;
        public final int width, height, rotation, audioTrack;
        Facts(long durationMs, int width, int height, int rotation, int audioTrack) {
            this.durationMs = durationMs; this.width = width; this.height = height;
            this.rotation = rotation; this.audioTrack = audioTrack;
        }
    }
    private static final class PreparedInfo extends VideoEditedInfo {
        @Override public boolean needConvert() { return false; }
    }

    public static VideoEditedInfo infoForQueue(VideoEditedInfo info) {
        return info instanceof PreparedInfo && !info.roundVideo ? null : info;
    }

    public static final class Output {
        public final File file;
        public final Facts facts;
        public final boolean circle;
        Output(File file, Facts facts, boolean circle) { this.file = file; this.facts = facts; this.circle = circle; }
        public VideoEditedInfo info() {
            final VideoEditedInfo result = new PreparedInfo();
            result.startTime = result.endTime = -1;
            result.roundVideo = circle; result.muted = facts.audioTrack < 0;
            result.estimatedSize = file.length(); result.estimatedDuration = facts.durationMs;
            result.resultWidth = result.originalWidth = facts.width;
            result.resultHeight = result.originalHeight = facts.height;
            result.rotationValue = facts.rotation; result.framerate = 30;
            result.originalPath = file.getAbsolutePath();
            return result;
        }
    }
    public static final class Work {
        public final AtomicBoolean cancelled = new AtomicBoolean();
        private final PurpleMediaTrace.Take trace = PurpleMediaTrace.operation("split");
        private final List<File> owned = new ArrayList<>();
        private final long deadline = SystemClock.elapsedRealtime() + 30 * 60_000L;
        void check() throws IOException {
            final boolean cancelledNow = cancelled.get();
            final boolean expired = !cancelledNow && SystemClock.elapsedRealtime() > deadline;
            if (cancelledNow || expired) {
                trace.event(PurpleMediaTrace.Step.SPLIT_CANCELLED, !expired);
                PurpleLongRoundDiagnostics.work(cancelledNow, expired);
                throw new IOException("cancelled");
            }
        }
        private synchronized File create(File directory) throws IOException {
            check();
            final File file = File.createTempFile("purple-long-", ".mp4", directory);
            owned.add(file);
            return file;
        }
        public synchronized void discard() {
            boolean cleared = true;
            for (File file : owned) if (file.exists() && !file.delete()) {
                cleared = false;
                PurpleDiagLog.event("recordings", "long_copy_cleanup", PurpleDiagLog.reason("io_failed"));
            }
            trace.event(PurpleMediaTrace.Step.SPLIT_CLEANUP, cleared);
            owned.clear();
        }
        public synchronized void handed(File file) { owned.remove(file); }
    }
    private PurpleLongRoundMedia() { }

    public static Facts inspect(File file, boolean part) throws Exception {
        return inspect(file, part, -1, -1);
    }

    private static Facts inspect(File file, boolean part, int partIndex, long copiedVideoEndUs) throws Exception {
        String stage = "media";
        try {
            if (!file.isFile() || file.length() == 0 || file.length() > 256L * 1024 * 1024) {
                PurpleLongRoundDiagnostics.reject(stage, partIndex, "media");
                throw new IOException("media");
            }
            stage = "metadata";
            final MediaMetadataRetriever metadata = new MediaMetadataRetriever();
            long duration;
            int width, height, rotation;
            try {
                metadata.setDataSource(file.getAbsolutePath());
                duration = Long.parseLong(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                width = Integer.parseInt(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                height = Integer.parseInt(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                final String value = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
                rotation = value == null ? 0 : Integer.parseInt(value);
            } finally {
                final String previousStage = stage; stage = "metadata_release";
                metadata.release(); stage = previousStage;
            }
            PurpleLongRoundDiagnostics.metadata(partIndex, duration, width, height, rotation);
            if (width <= 0 || width != height || width > 1440 || duration <= 0 || duration > PurpleLongRoundPlan.MAX_MS) {
                PurpleLongRoundDiagnostics.reject(stage, partIndex, "format");
                throw new IOException("format");
            }
            stage = "extractor_open";
            final MediaExtractor extractor = new MediaExtractor();
            int audio = -1, video = -1;
            long audioDurationUs = -1, videoDurationUs = -1;
            try {
                extractor.setDataSource(file.getAbsolutePath());
                for (int i = 0; i < extractor.getTrackCount(); i++) {
                    stage = "track_format";
                    final MediaFormat format = extractor.getTrackFormat(i);
                    final String mime = format.getString(MediaFormat.KEY_MIME);
                    if ("video/avc".equals(mime)) video = i;
                    if ("audio/mp4a-latm".equals(mime)) audio = i;
                    else if (mime != null && mime.startsWith("audio/")) {
                        PurpleLongRoundDiagnostics.reject(stage, partIndex, "audio_format");
                        throw new IOException("audio format");
                    }
                    long trackDurationUs = -1;
                    if (format.containsKey(MediaFormat.KEY_DURATION)) {
                        trackDurationUs = format.getLong(MediaFormat.KEY_DURATION);
                        duration = Math.max(duration, (trackDurationUs + 999) / 1000);
                    }
                    if (i == video) videoDurationUs = trackDurationUs;
                    if (i == audio) audioDurationUs = trackDurationUs;
                    PurpleLongRoundDiagnostics.format(partIndex, i, "video/avc".equals(mime) ? "avc"
                            : "audio/mp4a-latm".equals(mime) ? "aac" : "other", trackDurationUs);
                }
                if (video < 0) {
                    PurpleLongRoundDiagnostics.reject(stage, partIndex, "tracks");
                    throw new IOException("tracks");
                }
                if (part) {
                    for (int track : audio < 0 ? new int[]{video} : new int[]{video, audio}) {
                        stage = "track_scan";
                        final String kind = track == video ? "avc" : "aac";
                        extractor.selectTrack(track);
                        extractor.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                        final long first = extractor.getSampleTime();
                        int sync = -1;
                        if (first < 0 || first > 100_000 || track == video &&
                                (sync = extractor.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) == 0) {
                            PurpleLongRoundDiagnostics.track(partIndex, track, kind, "start", duration, first, -1, first, 0, sync, true);
                            throw new IOException("start");
                        }
                        final long trackDurationUs = track == video ? videoDurationUs : audioDurationUs;
                        long previous = -1, intervalUs = Long.MAX_VALUE;
                        int count = 0;
                        while (extractor.getSampleTime() >= 0) {
                            final long pts = extractor.getSampleTime();
                            if (pts < previous || pts > 60_000_000L || ++count > 100_000) {
                                PurpleLongRoundDiagnostics.track(partIndex, track, kind, "timestamps", duration, first, previous, pts, count, sync, pts >= previous);
                                throw new IOException("timestamps");
                            }
                            if (previous >= 0 && pts > previous) intervalUs = Math.min(intervalUs, pts - previous);
                            previous = pts;
                            if (!extractor.advance()) break;
                        }
                        long endUs = previous;
                        if (intervalUs <= 200_000 && trackDurationUs >= previous && trackDurationUs <= 60_000_000L) {
                            endUs = Math.min(trackDurationUs, previous + intervalUs);
                        }
                        if (track == video && copiedVideoEndUs >= 0
                                && Math.abs(trackDurationUs - copiedVideoEndUs) <= 1000) {
                            endUs = trackDurationUs;
                        }
                        if ((trackDurationUs >= 0 && trackDurationUs < previous) || endUs - first < (duration - 200) * 1000) {
                            PurpleLongRoundDiagnostics.track(partIndex, track, kind, "missing_samples", duration, first, previous, previous, count, sync, true);
                            throw new IOException("missing samples");
                        }
                        PurpleLongRoundDiagnostics.track(partIndex, track, kind, "ok", duration, first, previous, previous, count, sync, true);
                        stage = "track_unselect";
                        extractor.unselectTrack(track);
                    }
                }
            } finally {
                final String previousStage = stage; stage = "extractor_release";
                extractor.release(); stage = previousStage;
            }
            stage = "inspect_duration";
            PurpleLongRoundDiagnostics.duration(stage, partIndex, duration, part ? PurpleLongRoundPlan.CIRCLE_MS : PurpleLongRoundPlan.MAX_MS);
            if (duration > PurpleLongRoundPlan.MAX_MS || part && duration > PurpleLongRoundPlan.CIRCLE_MS) {
                PurpleLongRoundDiagnostics.reject(stage, partIndex, "duration");
                throw new IOException("duration");
            }
            return new Facts(duration, width, height, rotation, audio);
        } catch (Exception failure) {
            PurpleLongRoundDiagnostics.failure(stage, partIndex, failure);
            throw failure;
        }
    }

    public static List<Output> prepare(File source, File directory, boolean circles, Work work) throws Exception {
        return prepare(source, directory, circles, -1, -1, work);
    }

    public static List<Output> prepare(File source, File directory, boolean circles,
            long requestedStartUs, long requestedEndUs, Work work) throws Exception {
        final List<Output> outputs = new ArrayList<>();
        prepare(source, directory, circles, requestedStartUs, requestedEndUs, work, count -> { }, outputs::add);
        return outputs;
    }

    public static void prepare(File source, File directory, boolean circles,
            long requestedStartUs, long requestedEndUs, Work work, IntConsumer planned,
            Consumer<Output> ready) throws Exception {
        PurpleMediaTrace.Take previousTrace = PurpleMediaTrace.enter(work.trace);
        work.trace.event(PurpleMediaTrace.Step.SPLIT_CREATED);
        final long began = SystemClock.elapsedRealtime();
        String stage = "source_inspect";
        int partIndex = -1;
        try {
            work.check();
            final Facts facts = inspect(source, false);
            stage = "selection";
            final PurpleLongRoundSelection selection = new PurpleLongRoundSelection(facts.durationMs, requestedStartUs, requestedEndUs);
            final int count = circles ? new PurpleLongRoundPlan(selection.durationMs()).count : 1;
            planned.accept(count);

            stage = "space";
            final long budget = source.length() + selection.durationMs() * 1_500_000L / 8000;
            if (directory.getUsableSpace() < RESERVE + budget * 2) throw new IOException("space");
            stage = "source_digest";
            final byte[] before = digest(source, work);
            stage = "copy_plan";
            long[] cuts = null;
            if (circles) {
                try {
                    cuts = PurpleLongRoundCopy.boundaries(source, selection, count, work);
                } catch (Exception failure) {
                    work.check();
                    PurpleLongRoundDiagnostics.failure(stage, -1, failure);
                }
            }
            PurpleLongRoundDiagnostics.timing("source_ready", -1, began);

            for (int i = 0; i < count; i++) {
                partIndex = i;
                final long partBegan = SystemClock.elapsedRealtime();
                stage = "space";
                if (directory.getUsableSpace() < RESERVE + budget) throw new IOException("space");
                stage = "create";
                final File file = work.create(directory);
                final long start = cuts == null ? selection.startUs(i, count) : cuts[i];
                final long end = cuts == null ? selection.endUs(i, count) : cuts[i + 1];
                final long expectedMs = (end - start + 999) / 1000;
                PurpleLongRoundDiagnostics.range(i, start, end);

                Facts actual = null;
                if (cuts != null) {
                    stage = "stream_copy";
                    try {
                        final long videoEnd = PurpleLongRoundCopy.write(source, file, facts, start, end, work);
                        actual = validateOutput(file, circles, i, expectedMs, facts.audioTrack >= 0, videoEnd);
                        PurpleLongRoundDiagnostics.timing("stream_copy", i, partBegan);
                    } catch (Exception failure) {
                        work.check();
                        PurpleLongRoundDiagnostics.failure(stage, i, failure);
                        if (!file.delete()) throw new IOException("copy cleanup");
                    }
                }
                if (!circles && selection.full(facts.durationMs)) {
                    stage = "copy";
                    PurpleRecordingFiles.copy(source, file);
                    stage = "copy_digest";
                    if (!Arrays.equals(before, digest(file, work))) throw new IOException("copy");
                    actual = inspect(file, false);
                } else if (actual == null) {
                    stage = "reencode";
                    PurpleLongRoundDiagnostics.timing(stage, i, partBegan);
                    convert(source, file, facts, circles, start, end, i, work);
                    stage = "part_duration";
                    actual = validateOutput(file, circles, i, expectedMs, facts.audioTrack >= 0 || circles, -1);
                }

                stage = "final_digest";
                if (!Arrays.equals(before, digest(source, work))) {
                    PurpleLongRoundDiagnostics.reject(stage, i, "source_changed");
                    throw new IOException("source changed");
                }
                stage = "final_check";
                work.check();
                PurpleLongRoundDiagnostics.timing("part_ready", i, began);
                ready.accept(new Output(file, actual, circles));
            }
        } catch (Exception failure) {
            PurpleLongRoundDiagnostics.failure(stage, partIndex, failure);
            throw failure;
        } finally {
            PurpleMediaTrace.leave(previousTrace);
        }
    }

    private static Facts validateOutput(File file, boolean circle, int index, long expectedMs,
            boolean hasAudio, long copiedVideoEndUs) throws Exception {
        final Facts actual = inspect(file, circle, index, copiedVideoEndUs);
        if ((actual.audioTrack >= 0) != hasAudio) {
            PurpleLongRoundDiagnostics.reject("output_audio", index, "output_audio");
            throw new IOException("output audio");
        }
        PurpleLongRoundDiagnostics.duration("part_duration", index, actual.durationMs, expectedMs);
        if (Math.abs(actual.durationMs - expectedMs) > 150) {
            throw new IllegalArgumentException(circle ? "part duration" : "selected duration");
        }
        return actual;
    }

    private static void convert(File source, File file, Facts facts, boolean circles, long start,
            long end, int part, Work work) throws Exception {
        final VideoEditedInfo info = new VideoEditedInfo();
        info.roundVideo = circles; info.muted = facts.audioTrack < 0 && !circles;
        final MediaCodecVideoConvertor.ConvertVideoParams params = MediaCodecVideoConvertor.ConvertVideoParams.of(
                source.getAbsolutePath(), file, 0, facts.rotation, false, facts.width, facts.height,
                facts.width, facts.height, 30, 1_200_000, 0, start, end, -1, true,
                (end - start + 999) / 1000, new MediaController.VideoConvertorListener() {
                    @Override public boolean checkConversionCanceled() {
                        return work.cancelled.get() || SystemClock.elapsedRealtime() > work.deadline;
                    }
                    @Override public void didWriteData(long size, float progress) { }
                }, info);
        final AudioInput audio = facts.audioTrack >= 0
                ? new PurpleLongRoundAudioInput(source.getAbsolutePath(), facts.audioTrack)
                : circles ? new BlankAudioInput(end - start) : null;
        params.purpleAudioInput = audio; params.purpleAudioDurationUs = end - start;
        try {
            final boolean error = new MediaCodecVideoConvertor().convertVideo(params);
            PurpleLongRoundDiagnostics.conversion(part, error);
            if (error) throw new IOException("conversion");
        } finally {
            if (audio != null) audio.release();
        }
        work.check();
    }

    private static byte[] digest(File file, Work work) throws Exception {
        final MessageDigest digest = MessageDigest.getInstance("SHA-256");
        final byte[] bytes = new byte[64 * 1024];
        try (FileInputStream input = new FileInputStream(file)) {
            int count;
            while ((count = input.read(bytes)) != -1) { work.check(); digest.update(bytes, 0, count); }
        }
        return digest.digest();
    }
}
