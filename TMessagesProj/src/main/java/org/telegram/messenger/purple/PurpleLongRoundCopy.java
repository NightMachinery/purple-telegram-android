package org.telegram.messenger.purple;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;

final class PurpleLongRoundCopy {
    private static final long PART_US = PurpleLongRoundPlan.PART_MS * 1000;
    private static final long MAX_PART_US = (PurpleLongRoundPlan.CIRCLE_MS - 200) * 1000;
    private static final long MIN_PART_US = 800_000;
    private static final long MAX_VIDEO_FRAME_US = 1_000_000;
    private static final int BUFFER_SIZE = 2 * 1024 * 1024;

    private PurpleLongRoundCopy() { }

    static long[] boundaries(File source, PurpleLongRoundSelection selection, int count,
            PurpleLongRoundMedia.Work work) throws IOException {
        final long[] cuts = new long[count + 1];
        cuts[0] = selection.startUs;
        cuts[count] = selection.endUs;
        if (count == 1) return cuts;

        final ArrayList<Long> sync = new ArrayList<>();
        final MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(source.getAbsolutePath());
            extractor.selectTrack(videoTrack(extractor));
            for (long pts; (pts = extractor.getSampleTime()) >= 0 && pts < selection.endUs; extractor.advance()) {
                work.check();
                if (pts > selection.startUs && (extractor.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    sync.add(pts);
                }
            }
        } finally {
            extractor.release();
        }

        for (int i = 1; i < count; i++) {
            final long start = cuts[i - 1];
            final long remaining = count - i;
            final long lower = Math.max(start + MIN_PART_US, selection.endUs - remaining * MAX_PART_US);
            final long upper = Math.min(start + MAX_PART_US, selection.endUs - remaining * MIN_PART_US);
            final long target = Math.min(start + PART_US, start + (selection.endUs - start) / (remaining + 1));
            long best = -1;
            for (long pts : sync) {
                if (pts < lower) continue;
                if (pts > upper) break;
                if (best >= 0 && pts > target) break;
                best = pts;
                if (pts >= target) break;
            }
            cuts[i] = best >= 0 ? best : Math.max(lower, target);
        }
        return cuts;
    }

    static long write(File source, File file, PurpleLongRoundMedia.Facts facts, long start, long end,
            PurpleLongRoundMedia.Work work) throws IOException {
        final MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(source.getAbsolutePath());
            final int video = videoTrack(extractor);
            extractor.selectTrack(video);
            extractor.seekTo(start, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            final long first = extractor.getSampleTime();
            if ((first != start && (start != 0 || first < 0 || first > 100_000))
                    || (extractor.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) == 0) {
                throw new IOException("copy sync");
            }

            final MediaMuxer muxer = new MediaMuxer(file.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            try {
                muxer.setOrientationHint(facts.rotation);
                final MediaFormat videoFormat = extractor.getTrackFormat(video);
                final int outputVideo = muxer.addTrack(videoFormat);
                final int audio = facts.audioTrack;
                final int outputAudio = audio < 0 ? -1 : muxer.addTrack(extractor.getTrackFormat(audio));
                final ByteBuffer buffer = ByteBuffer.allocateDirect(BUFFER_SIZE);
                muxer.start();
                final long videoEnd = copyTrack(extractor, muxer, outputVideo, buffer, start, end,
                        work, videoFormat, true);
                if (audio >= 0) {
                    extractor.unselectTrack(video);
                    extractor.selectTrack(audio);
                    extractor.seekTo(start, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                    while (extractor.getSampleTime() >= 0 && extractor.getSampleTime() < start) {
                        work.check();
                        extractor.advance();
                    }
                    copyTrack(extractor, muxer, outputAudio, buffer, start, end, work,
                            extractor.getTrackFormat(audio), false);
                }
                muxer.stop();
                return videoEnd;
            } finally {
                muxer.release();
            }
        } finally {
            extractor.release();
        }
    }

    private static int videoTrack(MediaExtractor extractor) throws IOException {
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            if ("video/avc".equals(extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME))) return i;
        }
        throw new IOException("copy tracks");
    }

    private static long copyTrack(MediaExtractor extractor, MediaMuxer muxer, int destination,
            ByteBuffer buffer, long start, long end, PurpleLongRoundMedia.Work work,
            MediaFormat format, boolean video) throws IOException {
        final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long last = -1, interval = -1;
        long pts = extractor.getSampleTime();
        while (pts >= 0 && pts < end) {
            work.check();
            final int flags = extractor.getSampleFlags();
            if (pts < start || pts <= last || (flags & ~MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                throw new IOException("copy timestamps");
            }
            buffer.clear();
            final int size = extractor.readSampleData(buffer, 0);
            if (size <= 0 || size > buffer.capacity()) throw new IOException("copy sample");
            info.set(0, size, pts - start, (flags & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                    ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
            muxer.writeSampleData(destination, buffer, info);
            if (last >= 0) interval = pts - last;
            last = pts;
            extractor.advance();
            pts = extractor.getSampleTime();
        }
        if (last < 0) throw new IOException("copy empty track");

        final long declared = format.containsKey(MediaFormat.KEY_DURATION) ? format.getLong(MediaFormat.KEY_DURATION) : -1;
        final long next = pts >= end ? pts : declared > last ? declared : last + interval;
        final long videoEnd = pts < 0 && interval > 0 && end <= last + interval ? end : Math.min(next, end);
        final long trackEnd = video ? videoEnd : next;
        if (trackEnd <= last || video && (trackEnd - last > MAX_VIDEO_FRAME_US || end - trackEnd > 200_000)
                || trackEnd - start > PurpleLongRoundPlan.CIRCLE_MS * 1000) {
            throw new IOException("copy coverage");
        }
        info.set(0, 0, trackEnd - start, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
        buffer.clear();
        muxer.writeSampleData(destination, buffer, info);
        return trackEnd - start;
    }
}
