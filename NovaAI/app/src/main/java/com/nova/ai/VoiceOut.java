package com.nova.ai;

import android.content.Context;
import android.media.MediaPlayer;
import android.media.PlaybackParams;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** ElevenLabs text-to-speech: fetches MP3, plays it with pitch applied. */
public class VoiceOut {

    public static final String DEFAULT_VOICE_ID = "EXAVITQu4vr4xnSDxMaL"; // Rachel — female (মেয়ে গলা, v3.6 default)

    /**
     * v3.6: make the phone TTS sound female — pick a female voice from
     * the engine's voice list when one exists. Caller sets pitch >=1.15.
     */
    public static void applyFemaleVoice(android.speech.tts.TextToSpeech tts) {
        if (tts == null) return;
        try {
            java.util.Set<android.speech.tts.Voice> voices = tts.getVoices();
            if (voices == null) return;
            android.speech.tts.Voice best = null;
            for (android.speech.tts.Voice v : voices) {
                String n = v.getName() == null ? "" : v.getName().toLowerCase();
                boolean female = n.contains("female") || n.contains("woman")
                        || n.contains("-f-") || n.contains("_f_") || n.contains("sfg")
                        || n.contains("zira") || n.contains("samantha");
                if (female) {
                    if (best == null || v.getQuality() > best.getQuality()) best = v;
                }
            }
            if (best != null) tts.setVoice(best);
        } catch (Exception ignored) { }
    }
    /** v4.8: male counterpart for কণ্ঠ স্টুডিও personas. */
    public static void applyMaleVoice(android.speech.tts.TextToSpeech tts) {
        if (tts == null) return;
        try {
            java.util.Set<android.speech.tts.Voice> voices = tts.getVoices();
            if (voices == null) return;
            android.speech.tts.Voice best = null;
            for (android.speech.tts.Voice v : voices) {
                String n = v.getName() == null ? "" : v.getName().toLowerCase();
                boolean male = n.contains("male") || n.contains("man")
                        || n.contains("-m-") || n.contains("_m_")
                        || n.contains("david") || n.contains("daniel");
                if (male && !n.contains("female")) {
                    if (best == null || v.getQuality() > best.getQuality()) best = v;
                }
            }
            if (best != null) tts.setVoice(best);
        } catch (Exception ignored) { }
    }

    /** v4.8: pick phone-TTS voice by persona gender. */
    public static void applyGenderVoice(android.speech.tts.TextToSpeech tts, boolean female) {
        if (female) applyFemaleVoice(tts); else applyMaleVoice(tts);
    }

    private static MediaPlayer current;
    private static int generation = 0;

    public interface Done { void run(); }

    public static void eleven(Context ctx, String apiKey, String voiceId, int pitchPercent, String text, Done onDone, Done onFail) {
        eleven(ctx, apiKey, voiceId, pitchPercent, 1.0f, text, onDone, onFail);
    }

    /** v3.4: pitch + speed (personality voice style). */
    public static void eleven(Context ctx, String apiKey, String voiceId, int pitchPercent,
                              float speed, String text, Done onDone, Done onFail) {
        final String safeText = text == null ? "" : text;
        if (safeText.trim().isEmpty() || apiKey == null || apiKey.trim().isEmpty()) { if (onFail != null) onFail.run(); return; }
        final String spoken = safeText.length() > 500 ? safeText.substring(0, 500) : safeText;
        final int gen = ++generation;
        final String vidRaw = (voiceId == null || voiceId.trim().isEmpty()) ? DEFAULT_VOICE_ID : voiceId.trim();
        final String vid = vidRaw.matches("[A-Za-z0-9_-]{3,80}") ? vidRaw : DEFAULT_VOICE_ID;
        new Thread(() -> {
            try {
                URL url = new URL("https://api.elevenlabs.io/v1/text-to-speech/" + vid + "?output_format=mp3_44100_128");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("xi-api-key", apiKey);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);
                conn.setConnectTimeout(12000);
                conn.setReadTimeout(30000);
                JSONObject body = new JSONObject()
                        .put("text", spoken)
                        .put("model_id", "eleven_multilingual_v2")
                        .put("voice_settings", new JSONObject().put("stability", 0.5).put("similarity_boost", 0.75));
                OutputStream os = conn.getOutputStream();
                os.write(body.toString().getBytes("UTF-8"));
                os.close();
                if (conn.getResponseCode() != 200) throw new Exception("ElevenLabs " + conn.getResponseCode());
                File out = File.createTempFile("nova_reply_", ".mp3", ctx.getCacheDir());
                InputStream in = conn.getInputStream();
                FileOutputStream fos = new FileOutputStream(out);
                byte[] buf = new byte[8192];
                int n;
                long total = 0;
                while ((n = in.read(buf)) > 0) { total += n; if (total > 8_000_000) throw new Exception("voice too large"); fos.write(buf, 0, n); }
                fos.close();
                in.close();
                conn.disconnect();
                if (gen != generation) { out.delete(); return; }

                android.os.Handler main = new android.os.Handler(ctx.getMainLooper());
                main.post(() -> {
                    try {
                        if (gen != generation) { out.delete(); return; }
                        stopPlayer();
                        current = new MediaPlayer();
                        current.setDataSource(out.getAbsolutePath());
                        current.setOnPreparedListener(mp -> {
                            if (gen != generation) { try { mp.release(); } catch (Exception ignored) { } out.delete(); return; }
                            try {
                                PlaybackParams pp = new PlaybackParams();
                                pp.setPitch(pitchPercent / 100f);
                                pp.setSpeed(Math.max(0.5f, Math.min(1.6f, speed)));
                                mp.setPlaybackParams(pp);
                            } catch (Exception ignored) { }
                            mp.start();
                        });
                        current.setOnCompletionListener(mp -> { if (gen == generation) { stopPlayer(); out.delete(); if (onDone != null) onDone.run(); } });
                        current.setOnErrorListener((mp, what, extra) -> { if (gen == generation) { stopPlayer(); out.delete(); if (onFail != null) onFail.run(); } return true; });
                        current.prepareAsync();
                    } catch (Exception e) { if (onFail != null) onFail.run(); }
                });
            } catch (Exception e) {
                new android.os.Handler(ctx.getMainLooper()).post(() -> { if (onFail != null) onFail.run(); });
            }
        }).start();
    }

    private static void stopPlayer() {
        try {
            if (current != null) {
                try { current.stop(); } catch (Exception ignored) { }
                current.release(); current = null;
            }
        } catch (Exception ignored) { }
    }

    public static void stop() {
        generation++;
        stopPlayer();
    }
}
