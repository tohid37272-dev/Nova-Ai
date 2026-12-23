package com.nova.ai;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * v4.7 — on-phone MP4 assembly for the AI Video Generator.
 *
 * Pipeline (background thread, cancellable): Gemini script (template
 * fallback) → scene images (Gemini image model, drawn-card fallback)
 * → Bengali phone-TTS narration per scene → MediaCodec AVC + AAC
 * encode with burned subtitles and Ken Burns motion → Movies/NOVA
 * via MediaStore, thumbnail + upload-notes beside it.
 *
 * Byte-buffer YUV420Flexible input is used instead of a Surface so
 * every frame carries an explicit presentation timestamp (offline
 * rendering is faster than real time; surface timestamps would lie).
 */
public class VideoMaker {

    public interface Listener {
        void onProgress(String stepBn, int percent);
        void onDone(Result result);
        void onError(String messageBn);
    }

    public static class Result {
        public String videoUri = "";
        public String thumbUri = "";
        public String notesUri = "";
        public String title = "";
        public String description = "";
        public List<String> tags = new ArrayList<>();
        public long durationSec = 0;
        public boolean fromTemplate = false;
        public int aiImages = 0;
        public int scenes = 0;
        public boolean ttsOk = false;
    }

    private static final int FPS = 24; // smoother Ken Burns; bitrate caps file size
    private static final int SAMPLE_RATE = 44100;
    private static volatile boolean running = false;
    private static volatile boolean cancelFlag = false;

    public static boolean isRunning() { return running; }
    public static void cancel() { cancelFlag = true; }

    public static void generate(Context ctx, VideoGen.Options options, Listener listener) {
        if (running) {
            listener.onError("একটা ভিডিও এখনো তৈরি হচ্ছে। শেষ হলে আবার চেষ্টা করো, "
                    + "বা Cancel চাপ দাও।");
            return;
        }
        running = true;
        cancelFlag = false;
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            try {
                Result r = runPipeline(app, options, listener);
                post(() -> listener.onDone(r));
            } catch (CancelledException e) {
                post(() -> listener.onError("ভিডিও বানানো থামিয়ে দিলাম।"));
            } catch (Exception e) {
                String msg = e.getMessage() == null ? "" : e.getMessage();
                post(() -> listener.onError("ভিডিও বানানো গেল না। " + msg));
            } finally {
                running = false;
            }
        }).start();
    }

    private static class CancelledException extends Exception { }

    private static void checkCancel() throws CancelledException {
        if (cancelFlag) throw new CancelledException();
    }

    private static void post(Runnable r) {
        new Handler(Looper.getMainLooper()).post(r);
    }

    private static void progress(Listener l, String step, int pct) {
        post(() -> l.onProgress(step, Math.max(0, Math.min(100, pct))));
    }

    // ---------------------------------------------------------------

    private static Result runPipeline(Context ctx, VideoGen.Options o,
                                      Listener listener) throws Exception {
        SharedPreferences sp = ctx.getSharedPreferences(
                SettingsActivity.PREFS, Context.MODE_PRIVATE);
        String key = sp.getString(SettingsActivity.KEY_GEMINI, "");
        boolean hasKey = key != null && !key.trim().isEmpty();

        // 1) Script -------------------------------------------------
        progress(listener, "✍️ Script লিখছি...", 4);
        VideoGen.Script script = null;
        if (hasKey) {
            String model = SettingsActivity.resolveModel(ctx);
            for (int attempt = 0; attempt < 2 && script == null; attempt++) {
                checkCancel();
                try {
                    String prompt = VideoGen.scriptPrompt(o)
                            + (attempt == 1
                            ? "\nIMPORTANT: reply with ONLY the JSON object, nothing else."
                            : "");
                    String out = GeminiClient.ask(ctx, key.trim(), model,
                            "Reply only with strict JSON.", prompt);
                    script = VideoGen.parseScript(out, o);
                } catch (Exception ignored) {
                    script = null;
                }
            }
        }
        if (script == null) script = VideoGen.templateScript(o);
        checkCancel();

        int width = o.format == VideoGen.FORMAT_SHORTS ? 1080 : 1920;
        int height = o.format == VideoGen.FORMAT_SHORTS ? 1920 : 1080;
        int sceneTotal = script.scenes.size();

        // 2) Scene images -------------------------------------------
        List<Bitmap> sceneImages = new ArrayList<>();
        List<Boolean> sceneIsCard = new ArrayList<>();
        int aiImages = 0;
        boolean imageApiDead = !hasKey;
        for (int i = 0; i < sceneTotal; i++) {
            checkCancel();
            progress(listener, "🖼 Scene " + (i + 1) + "/" + sceneTotal
                    + " ছবি বানাচ্ছি...", 6 + (int) (28.0 * i / sceneTotal));
            Bitmap bmp = null;
            if (!imageApiDead) {
                try {
                    GeminiClient.ImageResult img = GeminiClient.generateImage(
                            key.trim(), script.scenes.get(i).visualPrompt
                            + ", cinematic, detailed, no text, no watermark");
                    if (img != null && img.bytes != null) {
                        bmp = BitmapFactory.decodeByteArray(img.bytes, 0, img.bytes.length);
                    }
                    if (bmp != null) aiImages++;
                    else imageApiDead = true;
                } catch (Exception e) {
                    // Quota/model/access: stop trying, cards for the rest.
                    imageApiDead = true;
                    bmp = null;
                }
            }
            boolean card = bmp == null;
            if (card) {
                bmp = drawSceneCard(width, height, script.scenes.get(i), i, o);
            }
            sceneImages.add(bmp);
            sceneIsCard.add(card);
        }

        // 3) Narration (phone TTS → WAV → PCM) ----------------------
        progress(listener, "🎙 বাংলা গলায় narration তৈরি করছি...", 36);
        Narration narration = synthesizeNarration(ctx, script, listener);
        checkCancel();

        // Scene durations from real audio (+ tail), min 3s.
        long[] sceneMs = new long[sceneTotal];
        long totalMs = 0;
        for (int i = 0; i < sceneTotal; i++) {
            long audioMs = narration.scenePcm.get(i).length / 2 * 1000L / SAMPLE_RATE;
            sceneMs[i] = Math.max(3000, audioMs + 350);
            totalMs += sceneMs[i];
        }
        byte[] fullPcm = joinPcmWithPadding(narration.scenePcm, sceneMs);

        // 4) Encode --------------------------------------------------
        File temp = new File(ctx.getCacheDir(),
                "nova_video_" + System.currentTimeMillis() + ".mp4");
        try {
            encode(ctx, script, sceneImages, sceneIsCard, sceneMs, totalMs, fullPcm,
                    width, height, temp, listener);
            checkCancel();

            // 5) Save video + thumbnail + notes ----------------------
            progress(listener, "💾 Movies/NOVA-তে সেভ করছি...", 96);
            String base = VideoGen.sanitizeFilename(script.title);
            String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmm",
                    Locale.US).format(new java.util.Date());
            String videoName = base + "-" + stamp + ".mp4";
            Uri videoUri = saveToMediaStore(ctx, temp, videoName,
                    "video/mp4", MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    Environment.DIRECTORY_MOVIES + "/NOVA");

            Bitmap thumb = makeThumbnail(sceneImages.get(0), script.title, o);
            Uri thumbUri = saveBitmap(ctx, thumb, base + "-" + stamp + "-thumbnail.jpg");
            if (thumb != null && !thumb.isRecycled()) thumb.recycle();

            Uri notesUri = saveText(ctx, VideoGen.uploadNotes(script),
                    base + "-" + stamp + "-upload-notes.txt");

            Result r = new Result();
            r.videoUri = videoUri == null ? "" : videoUri.toString();
            r.thumbUri = thumbUri == null ? "" : thumbUri.toString();
            r.notesUri = notesUri == null ? "" : notesUri.toString();
            r.title = script.title;
            r.description = script.description;
            r.tags = script.tags;
            r.durationSec = totalMs / 1000;
            r.fromTemplate = script.fromTemplate;
            r.aiImages = aiImages;
            r.scenes = sceneTotal;
            r.ttsOk = narration.ttsOk;
            saveHistory(ctx, r, o);
            progress(listener, "✅ ভিডিও তৈরি!", 100);
            return r;
        } finally {
            try { if (temp.exists()) temp.delete(); } catch (Exception ignored) { }
            for (Bitmap b : sceneImages) {
                try { if (b != null && !b.isRecycled()) b.recycle(); }
                catch (Exception ignored) { }
            }
        }
    }

    // ---------------------------------------------------------------
    // Narration
    // ---------------------------------------------------------------

    private static class Narration {
        List<byte[]> scenePcm = new ArrayList<>();
        boolean ttsOk = false;
    }

    private static Narration synthesizeNarration(Context ctx,
                                                 VideoGen.Script script,
                                                 Listener listener) {
        Narration out = new Narration();
        int n = script.scenes.size();
        TextToSpeech tts = null;
        try {
            final CountDownLatch initLatch = new CountDownLatch(1);
            final boolean[] initOk = {false};
            // TTS callbacks arrive on a binder thread; init from here is fine.
            tts = new TextToSpeech(ctx, status -> {
                initOk[0] = status == TextToSpeech.SUCCESS;
                initLatch.countDown();
            });
            if (!initLatch.await(10, TimeUnit.SECONDS) || !initOk[0]) {
                throw new Exception("tts init");
            }
            int lang = tts.setLanguage(new Locale("bn", "BD"));
            if (lang == TextToSpeech.LANG_MISSING_DATA
                    || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
                lang = tts.setLanguage(new Locale("bn", "IN"));
            }
            if (lang == TextToSpeech.LANG_MISSING_DATA
                    || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts.setLanguage(Locale.US);
            }
            // v4.8: narration uses the কণ্ঠ স্টুডিও persona voice.
            VoiceOut.applyGenderVoice(tts, VoiceStudio.personaIsFemale(ctx));
            tts.setPitch(Math.max(0.5f, Math.min(2.0f,
                    VoiceStudio.personaPitchPercent(ctx) / 100f)));
            tts.setSpeechRate(Math.max(0.5f, Math.min(1.6f,
                    VoiceStudio.personaRate(ctx))));

            final CountDownLatch[] current = new CountDownLatch[1];
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) {
                    if (current[0] != null) current[0].countDown();
                }
                @Override public void onError(String id) {
                    if (current[0] != null) current[0].countDown();
                }
            });

            int okCount = 0;
            for (int i = 0; i < n; i++) {
                checkCancel();
                progress(listener, "🎙 Narration " + (i + 1) + "/" + n + "...",
                        36 + (int) (14.0 * i / n));
                File wav = new File(ctx.getCacheDir(), "nova_scene_" + i + ".wav");
                byte[] pcm = null;
                try {
                    current[0] = new CountDownLatch(1);
                    Bundle params = new Bundle();
                    int r = tts.synthesizeToFile(script.scenes.get(i).narration,
                            params, wav, "nova_scene_" + i);
                    if (r == TextToSpeech.SUCCESS
                            && current[0].await(40, TimeUnit.SECONDS)
                            && wav.exists() && wav.length() > 1000) {
                        pcm = readWavAs44100Mono(wav);
                    }
                } catch (Exception ignored) {
                    pcm = null;
                } finally {
                    try { if (wav.exists()) wav.delete(); } catch (Exception ignored) { }
                }
                if (pcm != null && pcm.length > 2000) {
                    okCount++;
                    out.scenePcm.add(pcm);
                } else {
                    out.scenePcm.add(silencePcm(
                            VideoGen.estimateSceneMs(script.scenes.get(i).narration)));
                }
            }
            out.ttsOk = okCount > 0;
        } catch (CancelledException e) {
            // rethrow as runtime marker handled by caller via flag check
            cancelFlag = true;
            fillSilence(out, script);
        } catch (Exception e) {
            fillSilence(out, script);
        } finally {
            if (tts != null) {
                try { tts.stop(); tts.shutdown(); } catch (Exception ignored) { }
            }
        }
        while (out.scenePcm.size() < n) {
            out.scenePcm.add(silencePcm(VideoGen.estimateSceneMs(
                    script.scenes.get(out.scenePcm.size()).narration)));
        }
        return out;
    }

    private static void fillSilence(Narration out, VideoGen.Script script) {
        out.scenePcm.clear();
        out.ttsOk = false;
        for (VideoGen.Scene s : script.scenes) {
            out.scenePcm.add(silencePcm(VideoGen.estimateSceneMs(s.narration)));
        }
    }

    private static byte[] silencePcm(long ms) {
        return new byte[(int) (SAMPLE_RATE * ms / 1000) * 2];
    }

    /** Join scene PCM, padding each scene with silence to its duration. */
    private static byte[] joinPcmWithPadding(List<byte[]> scenes, long[] sceneMs) {
        long totalBytes = 0;
        for (long ms : sceneMs) totalBytes += SAMPLE_RATE * ms / 1000 * 2;
        byte[] out = new byte[(int) Math.min(totalBytes, Integer.MAX_VALUE - 8)];
        int pos = 0;
        for (int i = 0; i < scenes.size(); i++) {
            int slot = (int) (SAMPLE_RATE * sceneMs[i] / 1000 * 2);
            byte[] pcm = scenes.get(i);
            int copy = Math.min(pcm.length, slot);
            copy = Math.min(copy, out.length - pos);
            if (copy > 0) System.arraycopy(pcm, 0, out, pos, copy);
            pos += slot;
            if (pos > out.length) break;
        }
        return out;
    }

    /** Parse a TTS WAV (PCM16) and convert to 44.1kHz mono 16-bit. */
    static byte[] readWavAs44100Mono(File wav) throws Exception {
        byte[] all;
        try (InputStream in = new FileInputStream(wav)) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
            all = bos.toByteArray();
        }
        if (all.length < 44) return null;
        int channels = 1;
        int rate = 22050;
        int bits = 16;
        int dataOff = -1;
        int dataLen = 0;
        // Walk RIFF chunks.
        int p = 12;
        while (p + 8 <= all.length) {
            String id = new String(all, p, 4, "US-ASCII");
            long size = (all[p + 4] & 0xffL) | ((all[p + 5] & 0xffL) << 8)
                    | ((all[p + 6] & 0xffL) << 16) | ((all[p + 7] & 0xffL) << 24);
            if (id.equals("fmt ") && size >= 16 && p + 8 + 16 <= all.length) {
                channels = (all[p + 10] & 0xff) | ((all[p + 11] & 0xff) << 8);
                rate = (all[p + 12] & 0xff) | ((all[p + 13] & 0xff) << 8)
                        | ((all[p + 14] & 0xff) << 16) | ((all[p + 15] & 0xff) << 24);
                bits = (all[p + 22] & 0xff) | ((all[p + 23] & 0xff) << 8);
            } else if (id.equals("data")) {
                dataOff = p + 8;
                dataLen = (int) Math.min(size, all.length - dataOff);
                break;
            }
            p += 8 + size + (size % 2);
        }
        if (dataOff < 0 || bits != 16 || channels < 1 || rate <= 0) return null;
        int frames = dataLen / (2 * channels);
        if (frames <= 0) return null;
        // Downmix to mono float samples.
        float[] mono = new float[frames];
        for (int i = 0; i < frames; i++) {
            int sum = 0;
            for (int c = 0; c < channels; c++) {
                int off = dataOff + (i * channels + c) * 2;
                sum += (short) ((all[off] & 0xff) | (all[off + 1] << 8));
            }
            mono[i] = sum / (float) channels;
        }
        // Linear resample to 44100.
        int outFrames = (int) ((long) frames * SAMPLE_RATE / rate);
        byte[] out = new byte[outFrames * 2];
        for (int i = 0; i < outFrames; i++) {
            double src = (double) i * rate / SAMPLE_RATE;
            int i0 = (int) src;
            int i1 = Math.min(i0 + 1, frames - 1);
            double frac = src - i0;
            double v = mono[i0] * (1 - frac) + mono[i1] * frac;
            int s = Math.max(-32768, Math.min(32767, (int) Math.round(v)));
            out[i * 2] = (byte) (s & 0xff);
            out[i * 2 + 1] = (byte) ((s >> 8) & 0xff);
        }
        return out;
    }

    // ---------------------------------------------------------------
    // Scene drawing
    // ---------------------------------------------------------------

    // v4.9 beauty: every fallback stays in the NOVA red/black family
    // (deep maroon / wine / charcoal-red), varied per scene but never
    // the old garish blue/teal/green/purple/orange cards.
    private static final int[][] CARD_GRADIENTS = {
        {0xFF050103, 0xFF4A0814}, {0xFF0D0208, 0xFF5C0E1E},
        {0xFF12030A, 0xFF38060F}, {0xFF050103, 0xFF6B1224},
        {0xFF0A0106, 0xFF47101F}, {0xFF050103, 0xFF2B0710},
        {0xFF10020B, 0xFF57101F}, {0xFF080104, 0xFF3D0A18},
    };

    /** Deterministic starfield so cards feel cosmic, not flat. */
    private static void drawStars(Canvas c, int width, int height, int seed) {
        Paint star = new Paint(Paint.ANTI_ALIAS_FLAG);
        java.util.Random rnd = new java.util.Random(1234L + seed * 7919L);
        int count = Math.max(70, width * height / 26000);
        for (int i = 0; i < count; i++) {
            float x = rnd.nextFloat() * width;
            float y = rnd.nextFloat() * height;
            float r = 0.8f + rnd.nextFloat() * 2.1f;
            int a = 36 + rnd.nextInt(120);
            star.setColor(rnd.nextInt(4) == 0
                    ? (a << 24) | 0xFF8A96 : (a << 24) | 0xFFFFFF);
            c.drawCircle(x, y, r, star);
        }
    }

    /** Vignette: clear centre, deep black-red edges (cinematic). */
    private static void drawVignette(Canvas c, int width, int height) {
        Paint v = new Paint();
        float r = Math.max(width, height) * 0.78f;
        v.setShader(new RadialGradient(width / 2f, height / 2f, r,
                new int[]{0x00000000, 0x00000000, 0x8C02000A},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, width, height, v);
    }

    /** Red planet + orbit rings — the NOVA motif, drawn not faked. */
    private static void drawPlanetMotif(Canvas c, float cx, float cy, float r) {
        Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        glow.setShader(new RadialGradient(cx, cy, r * 2.6f,
                new int[]{0x59FF2B40, 0x00FF2B40},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r * 2.6f, glow);
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        c.save();
        c.rotate(-14f, cx, cy);
        for (int i = 0; i < 3; i++) {
            ring.setColor(i == 1 ? 0x99FF5A6A : 0x4DFF2B40);
            ring.setStrokeWidth(Math.max(2f, r * 0.022f) + i);
            float rw = r * (1.55f + i * 0.42f), rh = r * (0.52f + i * 0.15f);
            c.drawOval(new RectF(cx - rw, cy - rh, cx + rw, cy + rh), ring);
        }
        c.restore();
        Paint planet = new Paint(Paint.ANTI_ALIAS_FLAG);
        planet.setShader(new RadialGradient(cx - r * 0.35f, cy - r * 0.4f, r * 1.7f,
                new int[]{0xFFFF7A88, 0xFFC40E26, 0xFF3D020C},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, planet);
        Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        rim.setStyle(Paint.Style.STROKE);
        rim.setColor(0xCCFF5A6A);
        rim.setStrokeWidth(Math.max(2f, r * 0.03f));
        c.drawCircle(cx, cy, r, rim);
    }

    /** "NOVA" silver + "AI" red wordmark, centred on cx. */
    private static void drawWordmark(Canvas c, float cx, float y, float size) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(size);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setLetterSpacing(0.14f);
        float wNova = p.measureText("NOVA ");
        float wAi = p.measureText("AI");
        float x = cx - (wNova + wAi) / 2f;
        p.setColor(0xFFE8E8EE);
        c.drawText("NOVA ", x, y, p);
        p.setColor(0xFFFF2B40);
        c.drawText("AI", x + wNova, y, p);
    }

    /** Drawn cinematic card fallback when no AI image is available. */
    static Bitmap drawSceneCard(int width, int height, VideoGen.Scene scene,
                                int index, VideoGen.Options o) {
        Bitmap bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        int[] g = CARD_GRADIENTS[index % CARD_GRADIENTS.length];
        Paint bg = new Paint();
        bg.setShader(new LinearGradient(0, 0, width * 0.7f, height,
                g[0], g[1], Shader.TileMode.CLAMP));
        c.drawRect(0, 0, width, height, bg);
        drawStars(c, width, height, index);
        float min = Math.min(width, height);
        boolean wide = width > height;
        // Planet sits high; text block owns the lower centre.
        drawPlanetMotif(c, width * (wide ? 0.80f : 0.72f),
                height * (wide ? 0.30f : 0.20f), min * 0.145f);
        // Elegant scene label, top-left: SCENE 01 with a thin red rule.
        Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
        label.setColor(0xFFFF5A6A);
        label.setTextSize(min * 0.030f);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setLetterSpacing(0.30f);
        float lx = width * 0.07f, ly = height * (wide ? 0.14f : 0.09f);
        c.drawText("SCENE " + (index + 1 < 10 ? "0" : "") + (index + 1), lx, ly, label);
        Paint rule = new Paint(Paint.ANTI_ALIAS_FLAG);
        rule.setColor(0xFFFF2B40);
        c.drawRoundRect(new RectF(lx, ly + min * 0.022f,
                lx + min * 0.11f, ly + min * 0.022f + Math.max(4f, min * 0.006f)),
                4f, 4f, rule);
        // Real subtitle large; topic quieter beneath its own rule.
        float subY = height * (wide ? 0.60f : 0.54f);
        drawCenteredText(c, scene.subtitle, width, subY, min * 0.066f,
                Color.WHITE, true);
        if (o.topic != null && !o.topic.trim().isEmpty()
                && !o.topic.trim().equals(scene.subtitle == null ? "" : scene.subtitle.trim())) {
            float ty = subY + min * 0.115f;
            c.drawRoundRect(new RectF(width / 2f - min * 0.055f, ty - min * 0.052f,
                    width / 2f + min * 0.055f, ty - min * 0.052f + Math.max(4f, min * 0.006f)),
                    4f, 4f, rule);
            drawCenteredText(c, o.topic, width, ty, min * 0.036f, 0xFFD9B8BF, false);
        }
        drawWordmark(c, width / 2f, height * 0.945f, min * 0.032f);
        drawVignette(c, width, height);
        return bmp;
    }

    private static class LaidOut {
        List<String> lines;
        float size;
    }

    /**
     * Wrap with VideoGen.wrapSubtitle, then shrink the type until every
     * line fits the safe width (88%) and the line cap — long Bengali
     * subtitles get smaller, never clipped at the frame edge.
     */
    private static LaidOut layoutText(String text, int width, float size,
                                      boolean bold, int maxLines) {
        LaidOut out = new LaidOut();
        out.lines = new ArrayList<>();
        out.size = size;
        if (text == null || text.trim().isEmpty()) return out;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (bold) p.setTypeface(Typeface.DEFAULT_BOLD);
        float s = size;
        for (int attempt = 0; attempt < 12; attempt++) {
            int maxChars = Math.max(8, (int) (width * 0.88f / (s * 0.50f)));
            List<String> lines = VideoGen.wrapSubtitle(text, maxChars);
            p.setTextSize(s);
            boolean fits = lines.size() <= maxLines;
            for (String ln : lines) {
                if (p.measureText(ln) > width * 0.88f) { fits = false; break; }
            }
            out.lines = lines;
            out.size = s;
            if (fits || s <= size * 0.55f) break;
            s *= 0.92f;
        }
        if (out.lines.size() > maxLines) {
            out.lines = new ArrayList<>(out.lines.subList(0, maxLines));
            int last = maxLines - 1;
            out.lines.set(last, out.lines.get(last) + "…");
        }
        return out;
    }

    /** Stroke-under-fill text: readable on any scene, no boxy backing. */
    private static void drawLaidOut(Canvas c, LaidOut lo, float x, float centerY,
                                    int color, boolean bold, boolean centred) {
        if (lo.lines.isEmpty()) return;
        float lineH = lo.size * 1.34f;
        float startY = centerY - (lo.lines.size() - 1) * lineH / 2f;
        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeWidth(Math.max(3f, lo.size * 0.16f));
        stroke.setColor(0xE6020005);
        stroke.setTextSize(lo.size);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(color);
        fill.setTextSize(lo.size);
        fill.setShadowLayer(lo.size * 0.10f, 0, lo.size * 0.045f, 0xB3000000);
        if (bold) {
            stroke.setTypeface(Typeface.DEFAULT_BOLD);
            fill.setTypeface(Typeface.DEFAULT_BOLD);
        }
        if (centred) {
            stroke.setTextAlign(Paint.Align.CENTER);
            fill.setTextAlign(Paint.Align.CENTER);
        }
        for (int i = 0; i < lo.lines.size(); i++) {
            float y = startY + i * lineH;
            c.drawText(lo.lines.get(i), x, y, stroke);
            c.drawText(lo.lines.get(i), x, y, fill);
        }
    }

    private static void drawCenteredText(Canvas c, String text, int width,
                                         float y, float textSize,
                                         int color, boolean bold) {
        drawLaidOut(c, layoutText(text, width, textSize, bold, 3),
                width / 2f, y, color, bold, true);
    }

    /** Pre-rendered transparent subtitle overlay for one scene. */
    private static Bitmap subtitleOverlay(int width, int height,
                                          VideoGen.Scene scene,
                                          String title, boolean first,
                                          boolean cardScene) {
        Bitmap bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        // Deep multi-stop bottom scrim: subtitles sit in cinema black.
        Paint grad = new Paint();
        float gradTop = height * 0.56f;
        grad.setShader(new LinearGradient(0, gradTop, 0, height,
                new int[]{0x00000000, 0x66020005, 0xE6020005},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, gradTop, width, height, grad);
        if (!cardScene) {
            // Larger, mobile-readable; anchored so 3 lines keep a safe
            // bottom margin instead of running off the frame.
            float size = Math.min(width, height) * 0.058f;
            LaidOut lo = layoutText(scene.subtitle, width, size, true, 3);
            float lineH = lo.size * 1.34f;
            float bottom = height - Math.min(width, height) * 0.055f;
            float centerY = bottom - (lo.lines.size() - 1) * lineH / 2f;
            // Thin red rule above the subtitle block.
            Paint rule = new Paint(Paint.ANTI_ALIAS_FLAG);
            rule.setColor(0xFFFF2B40);
            float ry = centerY - (lo.lines.size() - 1) * lineH / 2f - lo.size * 0.95f;
            c.drawRoundRect(new RectF(width / 2f - lo.size * 0.9f, ry,
                    width / 2f + lo.size * 0.9f, ry + Math.max(4f, lo.size * 0.09f)),
                    4f, 4f, rule);
            drawLaidOut(c, lo, width / 2f, centerY, Color.WHITE, true, true);
        }
        return bmp;
    }

    /**
     * First-scene title card, drawn on its own overlay so the frame
     * loop can fade it in, hold, and fade it out over the opening.
     */
    private static Bitmap titleOverlay(int width, int height, String title) {
        Bitmap bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float min = Math.min(width, height);
        Paint top = new Paint();
        top.setShader(new LinearGradient(0, 0, 0, height * 0.46f,
                new int[]{0xC4020005, 0x59020005, 0x00000000},
                new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, width, height * 0.46f, top);
        drawWordmark(c, width / 2f, height * 0.085f + min * 0.03f, min * 0.034f);
        Paint rule = new Paint(Paint.ANTI_ALIAS_FLAG);
        rule.setColor(0xFFFF2B40);
        float ry = height * 0.085f + min * 0.075f;
        c.drawRoundRect(new RectF(width / 2f - min * 0.07f, ry,
                width / 2f + min * 0.07f, ry + Math.max(4f, min * 0.007f)),
                4f, 4f, rule);
        LaidOut lo = layoutText(title, width, min * 0.068f, true, 2);
        float lineH = lo.size * 1.30f;
        drawLaidOut(c, lo, width / 2f,
                ry + min * 0.055f + (lo.lines.size() - 1) * lineH / 2f + lo.size * 0.5f,
                Color.WHITE, true, true);
        return bmp;
    }

    /** Centre-crop scale a bitmap to cover w×h (Ken Burns base). */
    private static Bitmap coverScale(Bitmap src, int w, int h) {
        // Always return an owned bitmap the caller may recycle.
        if (src.getWidth() == w && src.getHeight() == h) {
            return src.copy(Bitmap.Config.ARGB_8888, false);
        }
        float scale = Math.max((float) w / src.getWidth(),
                (float) h / src.getHeight());
        int sw = Math.max(1, Math.round(src.getWidth() * scale));
        int sh = Math.max(1, Math.round(src.getHeight() * scale));
        Bitmap scaled = Bitmap.createScaledBitmap(src, sw, sh, true);
        int x = Math.max(0, (sw - w) / 2);
        int y = Math.max(0, (sh - h) / 2);
        Bitmap out = Bitmap.createBitmap(scaled, x, y,
                Math.min(w, sw), Math.min(h, sh));
        if (scaled != src && scaled != out) scaled.recycle();
        return out;
    }

    static Bitmap makeThumbnail(Bitmap firstScene, String title,
                                VideoGen.Options o) {
        int w = o.format == VideoGen.FORMAT_SHORTS ? 720 : 1280;
        int h = o.format == VideoGen.FORMAT_SHORTS ? 1280 : 720;
        Bitmap base = coverScale(firstScene, w, h);
        Bitmap out = base.copy(Bitmap.Config.ARGB_8888, true);
        if (base != firstScene && base != out) base.recycle();
        Canvas c = new Canvas(out);
        float min = Math.min(w, h);
        // Dark scrim rising from the bottom + vignette for contrast.
        Paint grad = new Paint();
        grad.setShader(new LinearGradient(0, h * 0.34f, 0, h,
                new int[]{0x00000000, 0x73020005, 0xF2020005},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.34f, w, h, grad);
        drawVignette(c, w, h);
        // Planet motif + wordmark, top-left; badge top-right. No clutter.
        drawPlanetMotif(c, min * 0.13f, min * 0.14f, min * 0.062f);
        Paint wm = new Paint(Paint.ANTI_ALIAS_FLAG);
        wm.setTextSize(min * 0.042f);
        wm.setTypeface(Typeface.DEFAULT_BOLD);
        wm.setLetterSpacing(0.12f);
        float wx = min * 0.23f, wy = min * 0.155f;
        wm.setColor(0xFFE8E8EE);
        c.drawText("NOVA ", wx, wy, wm);
        wm.setColor(0xFFFF2B40);
        c.drawText("AI", wx + wm.measureText("NOVA "), wy, wm);
        // Big bold title, bottom-left, measured to fit.
        LaidOut lo = layoutText(title, (int) (w * 0.94f), min * 0.115f, true, 3);
        float lineH = lo.size * 1.28f;
        float margin = w * 0.055f;
        float bottom = h - min * 0.075f;
        float centerY = bottom - (lo.lines.size() - 1) * lineH / 2f;
        Paint rule = new Paint(Paint.ANTI_ALIAS_FLAG);
        rule.setColor(0xFFFF2B40);
        float ry = centerY - (lo.lines.size() - 1) * lineH / 2f - lo.size * 1.02f;
        c.drawRoundRect(new RectF(margin, ry, margin + min * 0.16f,
                ry + Math.max(5f, min * 0.011f)), 5f, 5f, rule);
        drawLaidOut(c, lo, margin, centerY, Color.WHITE, true, false);
        // Red gradient badge, sized to its real text.
        String badge = o.format == VideoGen.FORMAT_SHORTS ? "SHORTS" : "পুরা ভিডিও";
        Paint bt = new Paint(Paint.ANTI_ALIAS_FLAG);
        bt.setColor(Color.WHITE);
        bt.setTextSize(min * 0.052f);
        bt.setTextAlign(Paint.Align.CENTER);
        bt.setTypeface(Typeface.DEFAULT_BOLD);
        float bw = bt.measureText(badge) + min * 0.11f;
        float bh = min * 0.098f;
        float bx1 = w - min * 0.045f, by0 = min * 0.045f;
        Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
        bp.setShader(new LinearGradient(bx1 - bw, by0, bx1, by0 + bh,
                0xFFFF2B40, 0xFF8A0014, Shader.TileMode.CLAMP));
        bp.setShadowLayer(min * 0.02f, 0, min * 0.008f, 0x99000000);
        c.drawRoundRect(new RectF(bx1 - bw, by0, bx1, by0 + bh), bh / 2, bh / 2, bp);
        Paint brim = new Paint(Paint.ANTI_ALIAS_FLAG);
        brim.setStyle(Paint.Style.STROKE);
        brim.setColor(0xFFFF8A96);
        brim.setStrokeWidth(2.5f);
        c.drawRoundRect(new RectF(bx1 - bw, by0, bx1, by0 + bh), bh / 2, bh / 2, brim);
        c.drawText(badge, bx1 - bw / 2f, by0 + bh * 0.68f, bt);
        return out;
    }

    // ---------------------------------------------------------------
    // Encoder (AVC + AAC, explicit timestamps)
    // ---------------------------------------------------------------

    private static class PendingSample {
        boolean video;
        byte[] data;
        MediaCodec.BufferInfo info;
    }

    private static void encode(Context ctx, VideoGen.Script script,
                               List<Bitmap> sceneImages, List<Boolean> sceneIsCard, long[] sceneMs,
                               long totalMs, byte[] pcm,
                               int width, int height, File outFile,
                               Listener listener) throws Exception {
        MediaFormat vFormat = MediaFormat.createVideoFormat(
                MediaFormat.MIMETYPE_VIDEO_AVC, width, height);
        vFormat.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
        vFormat.setInteger(MediaFormat.KEY_BIT_RATE,
                width > height ? 5_500_000 : 5_000_000);
        vFormat.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
        vFormat.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);

        MediaFormat aFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1);
        aFormat.setInteger(MediaFormat.KEY_AAC_PROFILE,
                MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        aFormat.setInteger(MediaFormat.KEY_BIT_RATE, 96_000);
        aFormat.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);

        MediaCodec vCodec = MediaCodec.createEncoderByType(
                MediaFormat.MIMETYPE_VIDEO_AVC);
        MediaCodec aCodec = MediaCodec.createEncoderByType(
                MediaFormat.MIMETYPE_AUDIO_AAC);
        MediaMuxer muxer = new MediaMuxer(outFile.getAbsolutePath(),
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        boolean muxerStarted = false;
        try {
            vCodec.configure(vFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            aCodec.configure(aFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            vCodec.start();
            aCodec.start();

            EncoderState state = new EncoderState();
            state.muxer = muxer;

            long[] sceneStartMs = new long[sceneMs.length];
            long acc = 0;
            for (int i = 0; i < sceneMs.length; i++) {
                sceneStartMs[i] = acc;
                acc += sceneMs[i];
            }
            int totalFrames = Math.max(1, (int) Math.ceil(totalMs * FPS / 1000.0));

            Bitmap frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            int[] pixels = new int[width * height];
            int audioPos = 0;
            boolean audioEosSent = false;

            int curScene = -1;
            Bitmap sceneBase = null;    // 1.12x cover for Ken Burns crop
            Bitmap overlay = null;
            Bitmap titleCard = null;    // first-scene title, faded in loop
            Paint framePaint = new Paint(Paint.FILTER_BITMAP_FLAG
                    | Paint.ANTI_ALIAS_FLAG);
            Paint fadePaint = new Paint();
            boolean zoomIn = true;

            for (int f = 0; f < totalFrames; f++) {
                checkCancel();
                long tMs = f * 1000L / FPS;
                // Feed audio up to a little ahead of this frame.
                audioPos = feedAudio(aCodec, pcm, audioPos, tMs + 200);
                if (audioPos >= pcm.length && !audioEosSent) {
                    audioEosSent = sendAudioEos(aCodec, pcm.length);
                }

                int sceneIdx = sceneAt(sceneStartMs, sceneMs, tMs);
                if (sceneIdx != curScene) {
                    curScene = sceneIdx;
                    if (sceneBase != null) sceneBase.recycle();
                    if (overlay != null) overlay.recycle();
                    int bw = (int) (width * 1.12f), bh = (int) (height * 1.12f);
                    sceneBase = coverScale(sceneImages.get(sceneIdx), bw, bh);
                    boolean card = sceneIdx < sceneIsCard.size()
                            && Boolean.TRUE.equals(sceneIsCard.get(sceneIdx));
                    overlay = subtitleOverlay(width, height,
                            script.scenes.get(sceneIdx), script.title,
                            sceneIdx == 0, card);
                    if (titleCard != null) { titleCard.recycle(); titleCard = null; }
                    if (sceneIdx == 0) {
                        titleCard = titleOverlay(width, height, script.title);
                    }
                    zoomIn = sceneIdx % 2 == 0;
                }

                // Ken Burns: smootherstep-eased, sub-pixel crop rect with
                // bitmap filtering — no linear crawl, no 1px jitter.
                double sceneT = sceneMs[curScene] <= 0 ? 0
                        : (double) (tMs - sceneStartMs[curScene]) / sceneMs[curScene];
                sceneT = Math.max(0, Math.min(1, sceneT));
                double e = sceneT * sceneT * sceneT
                        * (sceneT * (sceneT * 6 - 15) + 10); // smootherstep
                double zoom = zoomIn ? 1.0 + 0.085 * e : 1.085 - 0.085 * e;
                float cropW = (float) Math.min(sceneBase.getWidth(),
                        sceneBase.getWidth() / zoom);
                float cropH = (float) Math.min(sceneBase.getHeight(),
                        sceneBase.getHeight() / zoom);
                float panX = (float) ((sceneBase.getWidth() - cropW)
                        * (zoomIn ? e : 1 - e));
                float panY = (float) ((sceneBase.getHeight() - cropH)
                        * (zoomIn ? 0.35 + 0.30 * e : 0.65 - 0.30 * e));
                Canvas c = new Canvas(frame);
                // No drawBitmap(Bitmap,RectF,RectF,Paint) overload exists;
                // a Matrix gives the same sub-pixel crop+scale.
                Matrix kb = new Matrix();
                float sx = width / cropW, sy = height / cropH;
                kb.setScale(sx, sy);
                kb.postTranslate(-panX * sx, -panY * sy);
                c.drawBitmap(sceneBase, kb, framePaint);
                c.drawBitmap(overlay, 0, 0, null);
                // Title card: fade in 0-0.45s, hold, out by 3.1s.
                if (titleCard != null && tMs < 3100) {
                    int alpha;
                    if (tMs < 450) alpha = (int) (255 * tMs / 450.0);
                    else if (tMs < 2300) alpha = 255;
                    else alpha = (int) (255 * (3100 - tMs) / 800.0);
                    fadePaint.setAlpha(Math.max(0, Math.min(255, alpha)));
                    c.drawBitmap(titleCard, 0, 0, fadePaint);
                }
                // Gentle fade from/to black at the very ends.
                long fadeMs = 420;
                int black = 0;
                if (tMs < fadeMs) black = (int) (255 * (1 - (double) tMs / fadeMs));
                else if (totalMs - tMs < fadeMs) {
                    black = (int) (255 * (1 - (double) (totalMs - tMs) / fadeMs));
                }
                if (black > 0) {
                    fadePaint.setAlpha(Math.max(0, Math.min(255, black)));
                    fadePaint.setColor(Color.BLACK);
                    c.drawRect(0, 0, width, height, fadePaint);
                    fadePaint.setColor(Color.WHITE);
                }

                feedVideoFrame(vCodec, frame, pixels, tMs * 1000L);
                drain(vCodec, true, state, 10000);
                drain(aCodec, false, state, 0);
                muxerStarted = state.muxerStarted;

                if (f % 15 == 0 || f == totalFrames - 1) {
                    progress(listener, "🎬 ভিডিও সাজাচ্ছি... "
                            + (tMs / 1000) + "/" + (totalMs / 1000) + "s",
                            50 + (int) (45.0 * f / totalFrames));
                }
            }

            // EOS both, drain to completion.
            if (!audioEosSent) {
                while (audioPos < pcm.length) {
                    int before = audioPos;
                    audioPos = feedAudio(aCodec, pcm, audioPos, Long.MAX_VALUE / 2);
                    drain(aCodec, false, state, 10000);
                    if (audioPos == before) break;
                }
                sendAudioEos(aCodec, pcm.length);
            }
            sendVideoEos(vCodec);
            long deadline = System.currentTimeMillis() + 60000;
            while ((!state.videoEos || !state.audioEos)
                    && System.currentTimeMillis() < deadline) {
                checkCancel();
                drain(vCodec, true, state, 10000);
                drain(aCodec, false, state, 10000);
            }
            muxerStarted = state.muxerStarted;
            if (sceneBase != null) sceneBase.recycle();
            if (overlay != null) overlay.recycle();
            if (titleCard != null) titleCard.recycle();
            frame.recycle();
        } finally {
            try { vCodec.stop(); } catch (Exception ignored) { }
            try { vCodec.release(); } catch (Exception ignored) { }
            try { aCodec.stop(); } catch (Exception ignored) { }
            try { aCodec.release(); } catch (Exception ignored) { }
            if (muxerStarted) {
                try { muxer.stop(); } catch (Exception ignored) { }
            }
            try { muxer.release(); } catch (Exception ignored) { }
        }
        if (!outFile.exists() || outFile.length() < 10000) {
            throw new Exception("Encoder ভিডিও তৈরি করতে পারল না। "
                    + "ফোনের storage খালি আছে কিনা দেখো।");
        }
    }

    private static class EncoderState {
        MediaMuxer muxer;
        boolean muxerStarted = false;
        int videoTrack = -1;
        int audioTrack = -1;
        boolean videoEos = false;
        boolean audioEos = false;
        List<PendingSample> pending = new ArrayList<>();
    }

    private static int sceneAt(long[] starts, long[] durations, long tMs) {
        for (int i = starts.length - 1; i >= 0; i--) {
            if (tMs >= starts[i]) return i;
        }
        return 0;
    }

    private static int feedAudio(MediaCodec codec, byte[] pcm, int pos,
                                 long upToMs) {
        while (pos < pcm.length) {
            long ptsMs = (long) pos / 2 * 1000L / SAMPLE_RATE;
            if (ptsMs > upToMs) break;
            int idx = codec.dequeueInputBuffer(0);
            if (idx < 0) break;
            ByteBuffer buf = codec.getInputBuffer(idx);
            if (buf == null) break;
            buf.clear();
            int chunk = Math.min(buf.capacity(), pcm.length - pos);
            // Keep chunks frame-aligned (16-bit samples).
            chunk -= chunk % 2;
            if (chunk <= 0) break;
            buf.put(pcm, pos, chunk);
            codec.queueInputBuffer(idx, 0, chunk, ptsMs * 1000L, 0);
            pos += chunk;
        }
        return pos;
    }

    private static boolean sendAudioEos(MediaCodec codec, int totalBytes) {
        int idx = codec.dequeueInputBuffer(10000);
        if (idx < 0) return false;
        long ptsUs = (long) totalBytes / 2 * 1000000L / SAMPLE_RATE;
        codec.queueInputBuffer(idx, 0, 0, ptsUs,
                MediaCodec.BUFFER_FLAG_END_OF_STREAM);
        return true;
    }

    private static void sendVideoEos(MediaCodec codec) {
        int idx = codec.dequeueInputBuffer(10000);
        if (idx >= 0) {
            codec.queueInputBuffer(idx, 0, 0, 0,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
        }
    }

    private static void feedVideoFrame(MediaCodec codec, Bitmap frame,
                                       int[] pixels, long ptsUs) throws Exception {
        int idx = codec.dequeueInputBuffer(20000);
        int tries = 0;
        while (idx < 0 && tries++ < 50) {
            Thread.sleep(10);
            idx = codec.dequeueInputBuffer(20000);
        }
        if (idx < 0) throw new Exception("Video encoder আটকে গেছে।");
        android.media.Image image = codec.getInputImage(idx);
        if (image == null) throw new Exception("Video encoder frame নিচ্ছে না।");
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
            int rowOff = y * w;
            int yOff = y * yRow;
            for (int x = 0; x < w; x++) {
                int px = pixels[rowOff + x];
                int r = (px >> 16) & 0xff;
                int g = (px >> 8) & 0xff;
                int b = px & 0xff;
                int yv = ((66 * r + 129 * g + 25 * b + 128) >> 8) + 16;
                yBuf.put(yOff + x, (byte) clamp255(yv));
                if ((x & 1) == 0 && (y & 1) == 0) {
                    int u = ((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128;
                    int v = ((112 * r - 94 * g - 18 * b + 128) >> 8) + 128;
                    uBuf.put((y / 2) * uRow + (x / 2) * uPix, (byte) clamp255(u));
                    vBuf.put((y / 2) * vRow + (x / 2) * vPix, (byte) clamp255(v));
                }
            }
        }
        codec.queueInputBuffer(idx, 0, 0, ptsUs, 0);
    }

    private static int clamp255(int v) {
        return v < 0 ? 0 : Math.min(255, v);
    }

    private static void drain(MediaCodec codec, boolean video,
                              EncoderState state, long timeoutUs) {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (true) {
            int idx = codec.dequeueOutputBuffer(info, timeoutUs);
            if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                return;
            } else if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                MediaFormat format = codec.getOutputFormat();
                if (video) state.videoTrack = state.muxer.addTrack(format);
                else state.audioTrack = state.muxer.addTrack(format);
                if (state.videoTrack >= 0 && state.audioTrack >= 0
                        && !state.muxerStarted) {
                    state.muxer.start();
                    state.muxerStarted = true;
                    for (PendingSample ps : state.pending) {
                        writeSample(state, ps.video,
                                ByteBuffer.wrap(ps.data), ps.info);
                    }
                    state.pending.clear();
                }
            } else if (idx >= 0) {
                ByteBuffer buf = codec.getOutputBuffer(idx);
                boolean codecConfig = (info.flags
                        & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
                if (buf != null && info.size > 0 && !codecConfig) {
                    buf.position(info.offset);
                    buf.limit(info.offset + info.size);
                    if (state.muxerStarted) {
                        writeSample(state, video, buf, info);
                    } else {
                        PendingSample ps = new PendingSample();
                        ps.video = video;
                        ps.data = new byte[info.size];
                        buf.get(ps.data);
                        ps.info = new MediaCodec.BufferInfo();
                        ps.info.set(0, info.size, info.presentationTimeUs,
                                info.flags);
                        state.pending.add(ps);
                    }
                }
                boolean eos = (info.flags
                        & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                codec.releaseOutputBuffer(idx, false);
                if (eos) {
                    if (video) state.videoEos = true;
                    else state.audioEos = true;
                    return;
                }
            } else {
                return;
            }
        }
    }

    private static void writeSample(EncoderState state, boolean video,
                                    ByteBuffer buf, MediaCodec.BufferInfo info) {
        int track = video ? state.videoTrack : state.audioTrack;
        if (track < 0) return;
        try {
            state.muxer.writeSampleData(track, buf, info);
        } catch (Exception ignored) {
            // A single bad sample must not kill the whole render.
        }
    }

    // ---------------------------------------------------------------
    // Saving (MediaStore, no dangerous permission on API 29+)
    // ---------------------------------------------------------------

    private static Uri saveToMediaStore(Context ctx, File src, String name,
                                        String mime, Uri collection,
                                        String relativePath) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath);
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri uri = ctx.getContentResolver().insert(collection, values);
            if (uri == null) throw new Exception("Gallery-তে সেভ করা গেল না।");
            try (OutputStream out = ctx.getContentResolver().openOutputStream(uri);
                 InputStream in = new FileInputStream(src)) {
                if (out == null) throw new Exception("Gallery-তে সেভ করা গেল না।");
                byte[] buf = new byte[65536];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            ctx.getContentResolver().update(uri, values, null, null);
            return uri;
        }
        File dir = new File(ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES),
                "NOVA");
        if (!dir.exists()) dir.mkdirs();
        File dst = new File(dir, name);
        try (OutputStream out = new FileOutputStream(dst);
             InputStream in = new FileInputStream(src)) {
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        }
        return Uri.fromFile(dst);
    }

    private static Uri saveBitmap(Context ctx, Bitmap bmp, String name) {
        if (bmp == null) return null;
        try {
            File tmp = new File(ctx.getCacheDir(), name);
            try (OutputStream out = new FileOutputStream(tmp)) {
                bmp.compress(Bitmap.CompressFormat.JPEG, 90, out);
            }
            Uri uri = saveToMediaStore(ctx, tmp, name, "image/jpeg",
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    Environment.DIRECTORY_PICTURES + "/NOVA");
            tmp.delete();
            return uri;
        } catch (Exception e) {
            return null;
        }
    }

    private static Uri saveText(Context ctx, String text, String name) {
        try {
            File tmp = new File(ctx.getCacheDir(), name);
            try (OutputStream out = new FileOutputStream(tmp)) {
                out.write(text.getBytes("UTF-8"));
            }
            Uri uri;
            if (Build.VERSION.SDK_INT >= 29) {
                uri = saveToMediaStore(ctx, tmp, name, "text/plain",
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        Environment.DIRECTORY_DOWNLOADS + "/NOVA");
            } else {
                uri = saveToMediaStore(ctx, tmp, name, "text/plain",
                        MediaStore.Files.getContentUri("external"),
                        Environment.DIRECTORY_DOWNLOADS + "/NOVA");
            }
            tmp.delete();
            return uri;
        } catch (Exception e) {
            return null;
        }
    }

    private static void saveHistory(Context ctx, Result r, VideoGen.Options o) {
        try {
            JSONArray arr = Store.list(ctx, Store.VIDEOS);
            JSONObject item = new JSONObject();
            item.put("id", Store.newId());
            item.put("text", r.title);
            item.put("ts", System.currentTimeMillis());
            item.put("uri", r.videoUri);
            item.put("thumb", r.thumbUri);
            item.put("notes", r.notesUri);
            item.put("description", r.description);
            JSONArray tags = new JSONArray();
            for (String t : r.tags) tags.put(t);
            item.put("tags", tags);
            item.put("topic", o.topic);
            item.put("format", o.format);
            item.put("duration", r.durationSec);
            JSONArray out = new JSONArray();
            out.put(item);
            for (int i = 0; i < arr.length() && out.length() < 50; i++) {
                out.put(arr.get(i));
            }
            Store.save(ctx, Store.VIDEOS, out);
        } catch (Exception ignored) { }
    }
}
