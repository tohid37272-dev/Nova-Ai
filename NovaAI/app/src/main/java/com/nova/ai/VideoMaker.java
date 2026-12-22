package com.nova.ai;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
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

    private static final int FPS = 15;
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

    private static final int[][] CARD_GRADIENTS = {
        {0xFF2B0008, 0xFF7A0E1E}, {0xFF050A24, 0xFF123A6D},
        {0xFF00181C, 0xFF0B4F4A}, {0xFF160A2E, 0xFF4B1D6B},
        {0xFF1C0A00, 0xFF6B3410}, {0xFF0A0A12, 0xFF33334D},
        {0xFF20040F, 0xFF8A1030}, {0xFF04140A, 0xFF14532D},
    };

    /** Drawn cinematic card fallback when no AI image is available. */
    static Bitmap drawSceneCard(int width, int height, VideoGen.Scene scene,
                                int index, VideoGen.Options o) {
        Bitmap bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        int[] g = CARD_GRADIENTS[index % CARD_GRADIENTS.length];
        Paint bg = new Paint();
        bg.setShader(new LinearGradient(0, 0, width, height,
                g[0], g[1], Shader.TileMode.CLAMP));
        c.drawRect(0, 0, width, height, bg);
        // Decorative rings + red planet motif (NOVA design language).
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setColor(0x55FF2A3C);
        float cx = width * 0.82f, cy = height * 0.20f;
        float baseR = Math.min(width, height) * 0.16f;
        for (int i = 0; i < 3; i++) {
            ring.setStrokeWidth(3 + i * 2);
            c.drawCircle(cx, cy, baseR * (1f + i * 0.45f), ring);
        }
        Paint planet = new Paint(Paint.ANTI_ALIAS_FLAG);
        planet.setShader(new LinearGradient(cx - baseR, cy - baseR,
                cx + baseR, cy + baseR, 0xFFFF5A6A, 0xFF8A0E1E,
                Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, baseR * 0.72f, planet);
        // Big scene number watermark.
        Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
        num.setColor(0x22FFFFFF);
        num.setTextSize(Math.min(width, height) * 0.42f);
        num.setTypeface(Typeface.DEFAULT_BOLD);
        c.drawText(String.valueOf(index + 1), width * 0.05f, height * 0.46f, num);
        // Centre subtitle, large.
        drawCenteredText(c, scene.subtitle, width, height * 0.56f,
                Math.min(width, height) * 0.062f, Color.WHITE, true);
        drawCenteredText(c, o.topic, width, height * 0.56f
                        + Math.min(width, height) * 0.10f,
                Math.min(width, height) * 0.034f, 0xFFFFC9CF, false);
        return bmp;
    }

    private static void drawCenteredText(Canvas c, String text, int width,
                                         float y, float textSize,
                                         int color, boolean bold) {
        if (text == null || text.trim().isEmpty()) return;
        int maxChars = Math.max(10, (int) (width / (textSize * 0.52f)));
        List<String> lines = VideoGen.wrapSubtitle(text, maxChars);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setTextSize(textSize);
        p.setTextAlign(Paint.Align.CENTER);
        if (bold) p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setShadowLayer(textSize * 0.08f, 0, textSize * 0.04f, 0xCC000000);
        float lineH = textSize * 1.25f;
        float startY = y - (lines.size() - 1) * lineH / 2f;
        for (int i = 0; i < lines.size(); i++) {
            c.drawText(lines.get(i), width / 2f, startY + i * lineH, p);
        }
    }

    /** Pre-rendered transparent subtitle/title overlay for one scene. */
    private static Bitmap subtitleOverlay(int width, int height,
                                          VideoGen.Scene scene,
                                          String title, boolean first,
                                          boolean cardScene) {
        Bitmap bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        // Bottom dark gradient for readability.
        Paint grad = new Paint();
        float gradTop = height * 0.68f;
        grad.setShader(new LinearGradient(0, gradTop, 0, height,
                0x00000000, 0xB3000000, Shader.TileMode.CLAMP));
        c.drawRect(0, gradTop, width, height, grad);
        if (!cardScene) {
            float size = Math.min(width, height) * 0.048f;
            drawCenteredText(c, scene.subtitle, width, height * 0.88f,
                    size, Color.WHITE, true);
        }
        if (first) {
            Paint top = new Paint();
            top.setShader(new LinearGradient(0, 0, 0, height * 0.30f,
                    0x99000000, 0x00000000, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, width, height * 0.30f, top);
            drawCenteredText(c, title, width, height * 0.13f,
                    Math.min(width, height) * 0.055f, 0xFFFFE14D, true);
        }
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
        Paint grad = new Paint();
        grad.setShader(new LinearGradient(0, h * 0.45f, 0, h,
                0x00000000, 0xD9000000, Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.45f, w, h, grad);
        drawCenteredText(c, title, w, h * 0.80f,
                Math.min(w, h) * 0.085f, 0xFFFFE14D, true);
        // Red badge.
        String badge = o.format == VideoGen.FORMAT_SHORTS ? "SHORTS" : "পুরা ভিডিও";
        Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
        bp.setColor(0xFFE0112B);
        float bw = Math.min(w, h) * 0.34f, bh = Math.min(w, h) * 0.085f;
        c.drawRoundRect(w - bw - 24, 24, w - 24, 24 + bh, bh / 2, bh / 2, bp);
        Paint bt = new Paint(Paint.ANTI_ALIAS_FLAG);
        bt.setColor(Color.WHITE);
        bt.setTextSize(bh * 0.55f);
        bt.setTextAlign(Paint.Align.CENTER);
        bt.setTypeface(Typeface.DEFAULT_BOLD);
        c.drawText(badge, w - 24 - bw / 2f, 24 + bh * 0.72f, bt);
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
                width > height ? 5_000_000 : 4_500_000);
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
                    zoomIn = sceneIdx % 2 == 0;
                }

                // Ken Burns: crop window shrinks (zoom in) or grows.
                double sceneT = sceneMs[curScene] <= 0 ? 0
                        : (double) (tMs - sceneStartMs[curScene]) / sceneMs[curScene];
                sceneT = Math.max(0, Math.min(1, sceneT));
                double zoom = zoomIn ? 1.0 + 0.10 * sceneT : 1.10 - 0.10 * sceneT;
                int cropW = (int) (sceneBase.getWidth() / zoom);
                int cropH = (int) (sceneBase.getHeight() / zoom);
                cropW = Math.min(cropW, sceneBase.getWidth());
                cropH = Math.min(cropH, sceneBase.getHeight());
                int panX = (int) ((sceneBase.getWidth() - cropW)
                        * (zoomIn ? sceneT : 1 - sceneT));
                int panY = (sceneBase.getHeight() - cropH) / 2;
                Canvas c = new Canvas(frame);
                c.drawBitmap(sceneBase,
                        new Rect(panX, panY, panX + cropW, panY + cropH),
                        new Rect(0, 0, width, height), null);
                c.drawBitmap(overlay, 0, 0, null);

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
