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
    private static MediaPlayer current;

    public interface Done { void run(); }

    public static void eleven(Context ctx, String apiKey, String voiceId, int pitchPercent, String text, Done onDone, Done onFail) {
        eleven(ctx, apiKey, voiceId, pitchPercent, 1.0f, text, onDone, onFail);
    }

    /** v3.4: pitch + speed (personality voice style). */
    public static void eleven(Context ctx, String apiKey, String voiceId, int pitchPercent,
                              float speed, String text, Done onDone, Done onFail) {
        final String spoken = text.length() > 500 ? text.substring(0, 500) : text;
        final String vid = (voiceId == null || voiceId.isEmpty()) ? DEFAULT_VOICE_ID : voiceId;
        new Thread(() -> {
            try {
                URL url = new URL("https://api.elevenlabs.io/v1/text-to-speech/" + vid + "?output_format=mp3_44100_128");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("xi-api-key", apiKey);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);
                JSONObject body = new JSONObject()
                        .put("text", spoken)
                        .put("model_id", "eleven_multilingual_v2")
                        .put("voice_settings", new JSONObject().put("stability", 0.5).put("similarity_boost", 0.75));
                OutputStream os = conn.getOutputStream();
                os.write(body.toString().getBytes("UTF-8"));
                os.close();
                if (conn.getResponseCode() != 200) throw new Exception("ElevenLabs " + conn.getResponseCode());
                File out = new File(ctx.getCacheDir(), "nova_reply.mp3");
                InputStream in = conn.getInputStream();
                FileOutputStream fos = new FileOutputStream(out);
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                fos.close();
                in.close();

                android.os.Handler main = new android.os.Handler(ctx.getMainLooper());
                main.post(() -> {
                    try {
                        stop();
                        current = new MediaPlayer();
                        current.setDataSource(out.getAbsolutePath());
                        current.setOnPreparedListener(mp -> {
                            try {
                                PlaybackParams pp = new PlaybackParams();
                                pp.setPitch(pitchPercent / 100f);
                                pp.setSpeed(Math.max(0.5f, Math.min(1.6f, speed)));
                                mp.setPlaybackParams(pp);
                            } catch (Exception ignored) { }
                            mp.start();
                        });
                        current.setOnCompletionListener(mp -> { stop(); if (onDone != null) onDone.run(); });
                        current.prepareAsync();
                    } catch (Exception e) { if (onFail != null) onFail.run(); }
                });
            } catch (Exception e) {
                new android.os.Handler(ctx.getMainLooper()).post(() -> { if (onFail != null) onFail.run(); });
            }
        }).start();
    }

    public static void stop() {
        try {
            if (current != null) { current.stop(); current.release(); current = null; }
        } catch (Exception ignored) { }
    }
}
