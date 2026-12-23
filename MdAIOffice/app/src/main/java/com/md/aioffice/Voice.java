package com.md.aioffice;

import android.content.Context;
import android.content.Intent;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;

/** Per-agent voices: ElevenLabs if Md added his key, else phone TTS preset. */
public final class Voice {
    private final Context ctx;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private MediaPlayer player;
    private final Handler main = new Handler(Looper.getMainLooper());
    public interface Done { void onDone(); }

    public Voice(Context c) {
        ctx = c.getApplicationContext();
        tts = new TextToSpeech(ctx, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int r = tts.setLanguage(new Locale("bn", "BD"));
                if (r == TextToSpeech.LANG_MISSING_DATA
                        || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(new Locale("bn", "IN"));
                }
                ttsReady = true;
            }
        });
    }

    public void speak(int agent, String text, Done done) {
        stop();
        String key = Store.elevenKey(ctx);
        if (!key.isEmpty()) {
            speakEleven(agent, text, key, done);
        } else {
            speakPhone(agent, text, done);
        }
    }

    private void speakPhone(int agent, String text, Done done) {
        if (!ttsReady || tts == null) {
            // TTS not ready yet: retry briefly, else finish silently.
            main.postDelayed(() -> {
                if (ttsReady) speakPhone(agent, text, done);
                else if (done != null) done.onDone();
            }, 600);
            return;
        }
        tts.setPitch(Agents.VOICE_PRESET[agent][0]);
        tts.setSpeechRate(Agents.VOICE_PRESET[agent][1]);
        String id = "utt" + System.currentTimeMillis();
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String u) {}
            @Override public void onDone(String u) {
                if (done != null) main.post(done::onDone);
            }
            @Override public void onError(String u) {
                if (done != null) main.post(done::onDone);
            }
        });
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id);
    }

    private void speakEleven(int agent, String text, String key, Done done) {
        new Thread(() -> {
            try {
                URL url = new URL("https://api.elevenlabs.io/v1/text-to-speech/"
                        + Agents.ELEVEN_VOICES[agent]);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(45000);
                conn.setDoOutput(true);
                conn.setRequestProperty("xi-api-key", key.trim());
                conn.setRequestProperty("Content-Type", "application/json");
                String body = "{\"text\":" + org.json.JSONObject.quote(text)
                        + ",\"model_id\":\"eleven_multilingual_v2\"}";
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(body.getBytes(StandardCharsets.UTF_8));
                }
                if (conn.getResponseCode() < 200 || conn.getResponseCode() >= 300) {
                    main.post(() -> speakPhone(agent, text, done));
                    return;
                }
                File f = new File(ctx.getCacheDir(), "voice.mp3");
                try (InputStream in = conn.getInputStream();
                     FileOutputStream out = new FileOutputStream(f)) {
                    byte[] buf = new byte[8192]; int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                main.post(() -> {
                    try {
                        player = new MediaPlayer();
                        player.setDataSource(f.getAbsolutePath());
                        player.setOnCompletionListener(mp -> {
                            if (done != null) done.onDone();
                        });
                        player.prepare();
                        player.start();
                    } catch (Exception e) {
                        speakPhone(agent, text, done);
                    }
                });
            } catch (Exception e) {
                main.post(() -> speakPhone(agent, text, done));
            }
        }).start();
    }

    public void stop() {
        if (tts != null) tts.stop();
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            player.release();
            player = null;
        }
    }

    public void shutdown() {
        stop();
        if (tts != null) tts.shutdown();
    }

    // ---------- recognizer (in-app, Bengali) ----------
    public interface Heard { void onHeard(String text); void onError(String msg); }

    public static final class Listener {
        private SpeechRecognizer rec;
        private boolean active = false;
        private final Context ctx;
        private Heard cb;

        public Listener(Context c) { ctx = c; }

        public boolean available() {
            return SpeechRecognizer.isRecognitionAvailable(ctx);
        }

        public void start(Heard heard) {
            cb = heard;
            if (!available()) {
                heard.onError("এই ফোনে voice শোনার ব্যবস্থা নাই। লিখে বলুন Boss।");
                return;
            }
            stop();
            rec = SpeechRecognizer.createSpeechRecognizer(ctx);
            rec.setRecognitionListener(new RecognitionListener() {
                @Override public void onResults(Bundle b) {
                    active = false;
                    ArrayList<String> r = b.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION);
                    if (r != null && !r.isEmpty()) cb.onHeard(r.get(0));
                    else cb.onError("শুনতে পাই নাই Boss, আবার বলুন।");
                }
                @Override public void onError(int e) {
                    active = false;
                    if (e == SpeechRecognizer.ERROR_NO_MATCH
                            || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        cb.onError("শুনতে পাই নাই Boss, আবার বলুন।");
                    } else if (e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        cb.onError("Mic-এর permission লাগবে Boss।");
                    } else {
                        cb.onError("Voice-এ সমস্যা হলো Boss, আবার চেষ্টা করুন।");
                    }
                }
                @Override public void onReadyForSpeech(Bundle p) {}
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float v) {}
                @Override public void onBufferReceived(byte[] b) {}
                @Override public void onEndOfSpeech() {}
                @Override public void onPartialResults(Bundle b) {}
                @Override public void onEvent(int t, Bundle p) {}
            });
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD");
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
            active = true;
            rec.startListening(i);
        }

        public void stop() {
            active = false;
            if (rec != null) {
                try { rec.cancel(); } catch (Exception ignored) {}
                rec.destroy();
                rec = null;
            }
        }
        public boolean isActive() { return active; }
    }
}
