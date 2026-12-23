package com.md.aioffice;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Edi: reel editing on-device. Trim, speed, caption overlay, watermark.
 * Frames decoded with MediaMetadataRetriever, re-encoded AVC (YUV420Flexible,
 * explicit PTS — pattern proven in NOVA VideoMaker). Original audio is
 * passed through when speed is 1x; at other speeds audio is dropped and the
 * UI says so honestly. Export to Movies/MdAIOffice.
 */
public final class Editor {
    private Editor() {}
    private static final int FPS = 24;
    public static volatile boolean cancelled = false;

    public interface Listener {
        void onProgress(String msg, int pct);
        void onDone(Uri uri, String note);
        void onError(String msg);
    }

    public static final class Options {
        public Uri source;
        public long startMs = 0, endMs = 0;
        public float speed = 1f;
        public String caption = "";
        public String watermark = "";
    }

    public static long durationMs(Context ctx, Uri uri) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(ctx, uri);
            String d = r.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION);
            return d == null ? 0 : Long.parseLong(d);
        } catch (Exception e) {
            return 0;
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
    }

    public static void export(Context ctx, Options o, Listener l) {
        cancelled = false;
        new Thread(() -> {
            try {
                Uri uri = doExport(ctx, o, l);
                String note = Math.abs(o.speed - 1f) < 0.01f
                        ? "Boss, reel ready! আসল sound-সহ।"
                        : "Boss, reel ready! Speed বদলানোয় sound রাখা যায় নাই, শুধু video।";
                l.onDone(uri, note);
            } catch (Exception e) {
                l.onError(cancelled ? "Boss, edit বন্ধ করা হয়েছে।"
                        : "Boss, edit করা গেল না: " + e.getMessage());
            }
        }).start();
    }

    private static class AudioSample {
        byte[] data; long ptsUs; int flags;
    }

    private static Uri doExport(Context ctx, Options o, Listener l) throws Exception {
        long dur = durationMs(ctx, o.source);
        if (dur <= 0) throw new Exception("video-টা পড়া গেল না।");
        long[] range = Agents.trimRange(dur, o.startMs, o.endMs, o.speed);
        long startMs = range[0], endMs = range[1], outMs = range[2];
        if (outMs > 180_000) throw new Exception("Reel ৩ মিনিটের বেশি হলে edit করা যাবে না Boss। ছোট করে কাটুন।");

        MediaMetadataRetriever ret = new MediaMetadataRetriever();
        ret.setDataSource(ctx, o.source);
        Bitmap probe = ret.getFrameAtTime(startMs * 1000,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
        if (probe == null) throw new Exception("video frame পাওয়া গেল না।");
        int rot = 0;
        try {
            String rs = ret.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (rs != null) rot = Integer.parseInt(rs);
        } catch (Exception ignored) {}
        int sw = probe.getWidth(), sh = probe.getHeight();
        if (rot == 90 || rot == 270) { int t = sw; sw = sh; sh = t; }
        float scale = Math.min(720f / sw, 1280f / sh);
        if (scale > 1f) scale = 1f;
        int width = Math.max(2, (int) (sw * scale) / 2 * 2);
        int height = Math.max(2, (int) (sh * scale) / 2 * 2);
        probe.recycle();

        // Original audio passthrough (only at 1x speed).
        List<AudioSample> audio = new ArrayList<>();
        MediaFormat audioFormat = null;
        if (Math.abs(o.speed - 1f) < 0.01f) {
            try {
                MediaExtractor ex = new MediaExtractor();
                ex.setDataSource(ctx, o.source, null);
                for (int i = 0; i < ex.getTrackCount(); i++) {
                    MediaFormat f = ex.getTrackFormat(i);
                    String mime = f.getString(MediaFormat.KEY_MIME);
                    if (mime != null && mime.startsWith("audio/")
                            && MediaFormat.MIMETYPE_AUDIO_AAC.equals(mime)) {
                        ex.selectTrack(i);
                        audioFormat = f;
                        ex.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
                        ByteBuffer buf = ByteBuffer.allocate(256 * 1024);
                        while (true) {
                            int size = ex.readSampleData(buf, 0);
                            if (size < 0) break;
                            long pts = ex.getSampleTime();
                            if (pts > endMs * 1000) break;
                            if (pts >= startMs * 1000 - 100_000) {
                                AudioSample s = new AudioSample();
                                s.data = new byte[size];
                                buf.position(0);
                                buf.get(s.data);
                                s.ptsUs = Math.max(0, pts - startMs * 1000);
                                s.flags = ex.getSampleFlags();
                                audio.add(s);
                            }
                            ex.advance();
                        }
                        break;
                    }
                }
                ex.release();
            } catch (Exception ignored) {
                audio.clear();
                audioFormat = null;
            }
        }

        File outFile = new File(ctx.getCacheDir(),
                "edi-reel-" + System.currentTimeMillis() + ".mp4");
        MediaFormat vFormat = MediaFormat.createVideoFormat(
                MediaFormat.MIMETYPE_VIDEO_AVC, width, height);
        vFormat.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
        vFormat.setInteger(MediaFormat.KEY_BIT_RATE, 4_500_000);
        vFormat.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
        vFormat.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);

        MediaCodec codec = MediaCodec.createEncoderByType(
                MediaFormat.MIMETYPE_VIDEO_AVC);
        MediaMuxer muxer = new MediaMuxer(outFile.getAbsolutePath(),
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        boolean muxerStarted = false;
        int videoTrack = -1, audioTrack = -1;
        List<Object[]> pending = new ArrayList<>(); // {Boolean video, byte[], BufferInfo}
        List<AudioSample> audioQueue = new ArrayList<>(audio);
        try {
            codec.configure(vFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            int totalFrames = Math.max(1, (int) Math.ceil(outMs * FPS / 1000.0));
            Bitmap frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            int[] pixels = new int[width * height];
            Bitmap lastSrc = null;

            for (int f = 0; f < totalFrames; f++) {
                if (cancelled) throw new Exception("cancelled");
                long outT = f * 1000L / FPS;
                long srcT = startMs + (long) (outT * o.speed);
                if (srcT > endMs) srcT = endMs;
                Bitmap src = ret.getFrameAtTime(srcT * 1000,
                        MediaMetadataRetriever.OPTION_CLOSEST);
                if (src == null) src = lastSrc;
                if (src == null) continue;
                Canvas c = new Canvas(frame);
                c.drawColor(Color.BLACK);
                Matrix m = new Matrix();
                float sScale = Math.max((float) width / src.getWidth(),
                        (float) height / src.getHeight());
                if (rot != 0) {
                    m.postTranslate(-src.getWidth() / 2f, -src.getHeight() / 2f);
                    m.postRotate(rot);
                    float rs = Math.max((float) width / (rot % 180 == 0
                                    ? src.getWidth() : src.getHeight()),
                            (float) height / (rot % 180 == 0
                                    ? src.getHeight() : src.getWidth()));
                    m.postScale(rs, rs);
                    m.postTranslate(width / 2f, height / 2f);
                } else {
                    m.postScale(sScale, sScale);
                    m.postTranslate((width - src.getWidth() * sScale) / 2,
                            (height - src.getHeight() * sScale) / 2);
                }
                c.drawBitmap(src, m, new Paint(Paint.FILTER_BITMAP_FLAG));
                drawOverlays(c, width, height, o);
                if (lastSrc != null && lastSrc != src) lastSrc.recycle();
                lastSrc = src;

                feedFrame(codec, frame, pixels, outT * 1000L);

                // drain
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                while (true) {
                    int idx = codec.dequeueOutputBuffer(info, 10000);
                    if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) break;
                    if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        videoTrack = muxer.addTrack(codec.getOutputFormat());
                        if (audioFormat != null && !audio.isEmpty()) {
                            audioTrack = muxer.addTrack(audioFormat);
                        }
                        muxer.start();
                        muxerStarted = true;
                        for (Object[] p : pending) {
                            write(muxer, (Boolean) p[0] ? videoTrack : audioTrack,
                                    ByteBuffer.wrap((byte[]) p[1]),
                                    (MediaCodec.BufferInfo) p[2]);
                        }
                        pending.clear();
                    } else if (idx >= 0) {
                        ByteBuffer buf = codec.getOutputBuffer(idx);
                        boolean config = (info.flags
                                & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
                        if (buf != null && info.size > 0 && !config) {
                            buf.position(info.offset);
                            buf.limit(info.offset + info.size);
                            if (muxerStarted) {
                                write(muxer, videoTrack, buf, info);
                            } else {
                                byte[] data = new byte[info.size];
                                buf.get(data);
                                MediaCodec.BufferInfo copy =
                                        new MediaCodec.BufferInfo();
                                copy.set(0, info.size, info.presentationTimeUs,
                                        info.flags);
                                pending.add(new Object[]{Boolean.TRUE, data, copy});
                            }
                        }
                        codec.releaseOutputBuffer(idx, false);
                    } else break;
                }
                // interleave audio up to this frame time
                if (muxerStarted && audioTrack >= 0) {
                    while (!audioQueue.isEmpty()
                            && audioQueue.get(0).ptsUs <= outT * 1000L + 200_000) {
                        AudioSample s = audioQueue.remove(0);
                        MediaCodec.BufferInfo ai = new MediaCodec.BufferInfo();
                        ai.set(0, s.data.length, s.ptsUs, s.flags);
                        write(muxer, audioTrack, ByteBuffer.wrap(s.data), ai);
                    }
                }
                if (f % 12 == 0 || f == totalFrames - 1) {
                    l.onProgress("✂️ Edi edit করছে... " + (outT / 1000)
                            + "/" + (outMs / 1000) + "s",
                            (int) (100.0 * f / totalFrames));
                }
            }
            // EOS + final drain
            int idx = codec.dequeueInputBuffer(10000);
            if (idx >= 0) {
                codec.queueInputBuffer(idx, 0, 0, outMs * 1000L,
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            }
            long deadline = System.currentTimeMillis() + 30000;
            boolean eos = false;
            while (!eos && System.currentTimeMillis() < deadline) {
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                int oi = codec.dequeueOutputBuffer(info, 10000);
                if (oi >= 0) {
                    ByteBuffer buf = codec.getOutputBuffer(oi);
                    boolean config = (info.flags
                            & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
                    if (buf != null && info.size > 0 && !config && muxerStarted) {
                        buf.position(info.offset);
                        buf.limit(info.offset + info.size);
                        write(muxer, videoTrack, buf, info);
                    }
                    eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    codec.releaseOutputBuffer(oi, false);
                } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED
                        && !muxerStarted) {
                    videoTrack = muxer.addTrack(codec.getOutputFormat());
                    if (audioFormat != null && !audio.isEmpty()) {
                        audioTrack = muxer.addTrack(audioFormat);
                    }
                    muxer.start();
                    muxerStarted = true;
                }
            }
            if (muxerStarted && audioTrack >= 0) {
                for (AudioSample s : audioQueue) {
                    MediaCodec.BufferInfo ai = new MediaCodec.BufferInfo();
                    ai.set(0, s.data.length, s.ptsUs, s.flags);
                    write(muxer, audioTrack, ByteBuffer.wrap(s.data), ai);
                }
            }
            if (lastSrc != null) lastSrc.recycle();
            frame.recycle();
        } finally {
            try { codec.stop(); } catch (Exception ignored) {}
            try { codec.release(); } catch (Exception ignored) {}
            if (muxerStarted) {
                try { muxer.stop(); } catch (Exception ignored) {}
            }
            try { muxer.release(); } catch (Exception ignored) {}
            try { ret.release(); } catch (Exception ignored) {}
        }
        if (!outFile.exists() || outFile.length() < 5000) {
            throw new Exception("encoder video বানাতে পারল না।");
        }
        String name = Agents.safeFileName(
                o.caption.isEmpty() ? "edi-reel" : o.caption, "mp4");
        Uri uri = saveVideo(ctx, outFile, name);
        outFile.delete();
        return uri;
    }

    private static void drawOverlays(Canvas c, int w, int h, Options o) {
        if (o.caption != null && !o.caption.trim().isEmpty()) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(w * 0.072f);
            p.setTextAlign(Paint.Align.CENTER);
            List<String> lines = Thumb.wrap(p, o.caption.trim(), w - 70);
            float lineH = p.getTextSize() * 1.25f;
            float boxH = lineH * lines.size() + 36;
            Paint box = new Paint(Paint.ANTI_ALIAS_FLAG);
            box.setColor(0xAA000000);
            c.drawRoundRect(new RectF(28, h - boxH - 92, w - 28, h - 92),
                    28, 28, box);
            Paint stroke = new Paint(p);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(7);
            stroke.setColor(Color.BLACK);
            p.setColor(0xFFFFE600);
            float y = h - 92 - boxH + lineH * 0.92f + 8;
            for (String line : lines) {
                c.drawText(line, w / 2f, y, stroke);
                c.drawText(line, w / 2f, y, p);
                y += lineH;
            }
        }
        if (o.watermark != null && !o.watermark.trim().isEmpty()) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(w * 0.042f);
            p.setTextAlign(Paint.Align.RIGHT);
            p.setColor(0xDDFFFFFF);
            p.setShadowLayer(8, 0, 3, 0xAA000000);
            c.drawText(o.watermark.trim(), w - 30, 64, p);
        }
    }

    private static void feedFrame(MediaCodec codec, Bitmap frame,
                                  int[] pixels, long ptsUs) throws Exception {
        int idx = codec.dequeueInputBuffer(20000);
        int tries = 0;
        while (idx < 0 && tries++ < 50) {
            Thread.sleep(10);
            idx = codec.dequeueInputBuffer(20000);
        }
        if (idx < 0) throw new Exception("video encoder আটকে গেছে।");
        android.media.Image image = codec.getInputImage(idx);
        if (image == null) throw new Exception("encoder frame নিচ্ছে না।");
        int w = frame.getWidth(), h = frame.getHeight();
        frame.getPixels(pixels, 0, w, 0, 0, w, h);
        android.media.Image.Plane[] planes = image.getPlanes();
        ByteBuffer yBuf = planes[0].getBuffer();
        ByteBuffer uBuf = planes[1].getBuffer();
        ByteBuffer vBuf = planes[2].getBuffer();
        int yRow = planes[0].getRowStride();
        int uRow = planes[1].getRowStride(), uPix = planes[1].getPixelStride();
        int vRow = planes[2].getRowStride(), vPix = planes[2].getPixelStride();
        for (int y = 0; y < h; y++) {
            int rowOff = y * w, yOff = y * yRow;
            for (int x = 0; x < w; x++) {
                int px = pixels[rowOff + x];
                int r = (px >> 16) & 0xff, g = (px >> 8) & 0xff, b = px & 0xff;
                int yv = ((66 * r + 129 * g + 25 * b + 128) >> 8) + 16;
                yBuf.put(yOff + x, (byte) clamp(yv));
                if ((x & 1) == 0 && (y & 1) == 0) {
                    int u = ((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128;
                    int v = ((112 * r - 94 * g - 18 * b + 128) >> 8) + 128;
                    uBuf.put((y / 2) * uRow + (x / 2) * uPix, (byte) clamp(u));
                    vBuf.put((y / 2) * vRow + (x / 2) * vPix, (byte) clamp(v));
                }
            }
        }
        codec.queueInputBuffer(idx, 0, 0, ptsUs, 0);
    }

    private static int clamp(int v) { return v < 0 ? 0 : Math.min(255, v); }

    private static void write(MediaMuxer muxer, int track, ByteBuffer buf,
                              MediaCodec.BufferInfo info) {
        if (track < 0) return;
        try { muxer.writeSampleData(track, buf, info); }
        catch (Exception ignored) {}
    }

    private static Uri saveVideo(Context ctx, File src, String name) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Video.Media.DISPLAY_NAME, name);
            v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            v.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/MdAIOffice");
            v.put(MediaStore.Video.Media.IS_PENDING, 1);
            Uri uri = ctx.getContentResolver().insert(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new Exception("Gallery-তে সেভ করা গেল না।");
            try (OutputStream out = ctx.getContentResolver().openOutputStream(uri);
                 InputStream in = new FileInputStream(src)) {
                byte[] buf = new byte[65536]; int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            }
            v.clear();
            v.put(MediaStore.Video.Media.IS_PENDING, 0);
            ctx.getContentResolver().update(uri, v, null, null);
            return uri;
        }
        File dir = new File(ctx.getExternalFilesDir(
                Environment.DIRECTORY_MOVIES), "MdAIOffice");
        if (!dir.exists()) dir.mkdirs();
        File dst = new File(dir, name);
        try (OutputStream out = new FileOutputStream(dst);
             InputStream in = new FileInputStream(src)) {
            byte[] buf = new byte[65536]; int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        }
        return Uri.fromFile(dst);
    }
}
