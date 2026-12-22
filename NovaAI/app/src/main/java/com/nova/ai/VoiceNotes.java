package com.nova.ai;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.util.Locale;

/**
 * v4.6 voice notes. Audio stays in app-private storage. Metadata is in
 * Store.VOICE_NOTES and is deliberately excluded from export. Recording
 * pauses the caller's recognizer (caller owns that) to avoid mic fights.
 */
public class VoiceNotes {
    public enum State { IDLE, RECORDING, TRANSCRIBING, SAVED, ERROR }
    public interface Listener {
        void onState(State state, String message, JSONObject note);
    }

    private static State state = State.IDLE;
    private static MediaRecorder recorder;
    private static MediaPlayer player;
    private static File currentFile;
    private static long startedAt;
    private static long lastLoudAt;
    private static Handler handler;
    private static Listener listener;
    private static String recognizerTranscript = "";
    private static long pendingDeleteId = 0;
    private static long pendingDeleteAt = 0;

    public static State state() { return state; }
    public static boolean isRecording() { return state == State.RECORDING; }
    public static boolean isBusy() {
        return state == State.RECORDING || state == State.TRANSCRIBING;
    }
    public static void setRecognizerTranscript(String text) {
        recognizerTranscript = text == null ? "" : text.trim();
    }

    private static Handler mainHandler() {
        if (handler == null) handler = new Handler(Looper.getMainLooper());
        return handler;
    }

    private static void emit(State s, String msg, JSONObject note) {
        state = s;
        Listener l = listener;
        if (l != null) mainHandler().post(() -> l.onState(s, msg, note));
    }

    public static File dir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "voice_notes");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static JSONArray list(Context ctx) {
        return Store.list(ctx, Store.VOICE_NOTES);
    }

    public static JSONObject find(Context ctx, long id) {
        JSONArray arr = list(ctx);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && o.optLong("id") == id) return o;
        }
        return null;
    }

    public static boolean start(Context ctx, Listener l) {
        if (isBusy()) return false;
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            if (ctx instanceof Activity) {
                ((Activity) ctx).requestPermissions(
                        new String[]{Manifest.permission.RECORD_AUDIO}, 461);
            }
            emit(State.ERROR,
                    "Voice note-এর জন্য mic permission লাগবে। Screen-এ Allow চাপ দাও, তারপর আবার বলো: voice note রাখো",
                    null);
            return false;
        }
        listener = l;
        try {
            stopPlayback();
            currentFile = new File(dir(ctx), "note_" + Store.newId() + ".m4a");
            recorder = Build.VERSION.SDK_INT >= 31
                    ? new MediaRecorder(ctx) : new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioEncodingBitRate(64000);
            recorder.setAudioSamplingRate(44100);
            recorder.setMaxDuration(120000);
            recorder.setMaxFileSize(8L * 1024 * 1024);
            recorder.setOutputFile(currentFile.getAbsolutePath());
            recorder.setOnInfoListener((mr, what, extra) -> {
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED
                        || what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED) {
                    stopAndSave(ctx);
                }
            });
            recorder.prepare();
            recorder.start();
            startedAt = System.currentTimeMillis();
            lastLoudAt = startedAt;
            emit(State.RECORDING,
                    "🎙 Voice note রেকর্ড হচ্ছে। শেষ হলে থামো বলো, চুপ থাকলেও নিজে থামবে, সর্বোচ্চ ২ মিনিট।",
                    null);
            scheduleSilenceCheck(ctx.getApplicationContext());
            return true;
        } catch (Exception e) {
            cleanupRecorder();
            if (currentFile != null) currentFile.delete();
            emit(State.ERROR,
                    "দুঃখিত, voice note রেকর্ড শুরু করতে পারলাম না। Mic অন্য app ব্যবহার করছে কিনা দেখে আবার চেষ্টা করো।",
                    null);
            return false;
        }
    }

    private static void scheduleSilenceCheck(Context app) {
        mainHandler().postDelayed(() -> {
            if (state != State.RECORDING || recorder == null) return;
            long now = System.currentTimeMillis();
            try {
                int amp = recorder.getMaxAmplitude();
                if (amp > 900) lastLoudAt = now;
            } catch (Exception ignored) { }
            if (now - startedAt >= 120000
                    || (now - startedAt > 4000 && now - lastLoudAt > 4500)) {
                stopAndSave(app);
            } else {
                scheduleSilenceCheck(app);
            }
        }, 700);
    }

    public static void stopAndSave(Context ctx) {
        if (state != State.RECORDING) return;
        long duration = Math.max(0, System.currentTimeMillis() - startedAt);
        File file = currentFile;
        try {
            if (recorder != null) recorder.stop();
        } catch (Exception ignored) {
            // Very short recordings can throw; file check below decides.
        }
        cleanupRecorder();
        if (file == null || !file.exists() || file.length() < 1024) {
            if (file != null) file.delete();
            emit(State.ERROR,
                    "দুঃখিত, voice note-এ শোনার মতো শব্দ পেলাম না। আবার বলো: voice note রাখো",
                    null);
            return;
        }
        emit(State.TRANSCRIBING, "Voice note সেভ করছি, লেখায় বদলাচ্ছি...", null);
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            String transcript = recognizerTranscript;
            recognizerTranscript = "";
            String noteText;
            if (!transcript.isEmpty()) {
                noteText = transcript;
            } else {
                transcript = transcribeWithGemini(app, file);
                noteText = transcript;
            }
            JSONObject item = new JSONObject();
            try {
                item.put("id", Store.newId());
                item.put("text", noteText.isEmpty()
                        ? "Voice note (লেখা পাওয়া যায়নি)" : noteText);
                item.put("transcript", noteText);
                item.put("file", file.getName());
                item.put("durationMs", duration);
                item.put("ts", System.currentTimeMillis());
                item.put("done", false);
                item.put("when", 0);
            } catch (Exception ignored) { }
            JSONArray arr = list(app);
            arr.put(item);
            while (arr.length() > 100) {
                JSONObject old = arr.optJSONObject(0);
                if (old != null) new File(dir(app), old.optString("file")).delete();
                arr.remove(0);
            }
            Store.save(app, Store.VOICE_NOTES, arr);
            String msg = noteText.isEmpty()
                    ? "🎙 Voice note সেভ হলো। লেখায় বদলাতে পারিনি — Gemini key থাকলে transcript পাওয়া যেত; audio Menu → 🎙 Voice Notes থেকে শুনতে পারবে।"
                    : "🎙 Voice note সেভ হলো: \"" + noteText + "\"";
            emit(State.SAVED, msg, item);
            state = State.IDLE;
        }).start();
    }

    public static void cancelRecording() {
        if (state != State.RECORDING) return;
        try { if (recorder != null) recorder.stop(); } catch (Exception ignored) { }
        cleanupRecorder();
        if (currentFile != null) currentFile.delete();
        emit(State.IDLE, "Voice note বাতিল করলাম, সেভ করিনি।", null);
    }

    private static void cleanupRecorder() {
        if (recorder != null) {
            try { recorder.reset(); } catch (Exception ignored) { }
            try { recorder.release(); } catch (Exception ignored) { }
            recorder = null;
        }
    }

    private static String transcribeWithGemini(Context ctx, File file) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(
                    SettingsActivity.PREFS, Context.MODE_PRIVATE);
            String key = sp.getString(SettingsActivity.KEY_GEMINI, "");
            if (key == null || key.trim().isEmpty() || file.length() > 8_000_000) return "";
            byte[] bytes = new byte[(int) file.length()];
            FileInputStream in = new FileInputStream(file);
            int off = 0;
            try {
                while (off < bytes.length) {
                    int n = in.read(bytes, off, bytes.length - off);
                    if (n <= 0) break;
                    off += n;
                }
            } finally { in.close(); }
            String out = GeminiClient.askWithAudio(ctx, key.trim(),
                    SettingsActivity.resolveModel(ctx),
                    "Transcribe this Bengali/English voice note exactly. Reply only the transcript.",
                    Base64.encodeToString(bytes, 0, off, Base64.NO_WRAP),
                    "audio/mp4");
            return out == null ? "" : out.trim();
        } catch (Exception e) {
            return "";
        }
    }

    public static boolean play(Context ctx, long id, AppControl.Reply reply) {
        JSONObject o = find(ctx, id);
        if (o == null) { reply.reply("Voice note-টা পেলাম না।"); return false; }
        File f = new File(dir(ctx), o.optString("file"));
        if (!f.exists()) { reply.reply("Voice note-এর audio file পেলাম না।"); return false; }
        try {
            stopPlayback();
            player = new MediaPlayer();
            player.setDataSource(f.getAbsolutePath());
            player.setOnCompletionListener(mp -> stopPlayback());
            player.setOnErrorListener((mp, what, extra) -> {
                stopPlayback();
                reply.reply("দুঃখিত, voice note চালাতে পারলাম না।");
                return true;
            });
            player.prepare();
            player.start();
            reply.reply("▶ Voice note চালাচ্ছি। থামাতে বলো: voice note বন্ধ করো");
            return true;
        } catch (Exception e) {
            stopPlayback();
            reply.reply("দুঃখিত, voice note চালাতে পারলাম না।");
            return false;
        }
    }

    public static void stopPlayback() {
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) { }
            try { player.release(); } catch (Exception ignored) { }
            player = null;
        }
    }

    public static boolean delete(Context ctx, long id) {
        JSONObject o = find(ctx, id);
        if (o == null) return false;
        new File(dir(ctx), o.optString("file")).delete();
        Store.removeById(ctx, Store.VOICE_NOTES, id);
        return true;
    }

    public static void clearAll(Context ctx) {
        cancelRecording();
        stopPlayback();
        File[] files = dir(ctx).listFiles();
        if (files != null) for (File f : files) f.delete();
        Store.save(ctx, Store.VOICE_NOTES, new JSONArray());
    }

    public static String listText(Context ctx) {
        JSONArray arr = list(ctx);
        if (arr.length() == 0) return "কোনো voice note নেই। বলো: voice note রাখো";
        StringBuilder sb = new StringBuilder("🎙 Voice notes:\n");
        int shown = 0;
        for (int i = arr.length() - 1; i >= 0 && shown < 10; i--, shown++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String t = o.optString("transcript");
            sb.append(shown + 1).append(". ")
                    .append(t.isEmpty() ? o.optString("text") : t)
                    .append(" (").append(Math.max(1, o.optLong("durationMs") / 1000))
                    .append(" সেকেন্ড)\n");
        }
        sb.append("শেষটা শুনতে বলো: শেষ voice note চালাও");
        return sb.toString().trim();
    }

    private static boolean any(String s, String... words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    /** Voice routing. Host starts recording so it can pause recognizer. */
    public static boolean handle(Context ctx, String raw,
                                 AppControl.Reply reply,
                                 Runnable startRecording) {
        String cmd = raw == null ? "" : raw.toLowerCase(Locale.ROOT).trim();
        if (pendingDeleteId != 0) {
            if (System.currentTimeMillis() - pendingDeleteAt > 120000) {
                pendingDeleteId = 0;
            } else {
                if (VoiceSafety.isNo(raw) || VoiceSafety.isStopPhrase(raw)) {
                    pendingDeleteId = 0;
                    reply.reply("বাতিল করলাম, voice note মুছিনি।");
                    return true;
                }
                if (VoiceSafety.isYes(raw)) {
                    long id = pendingDeleteId;
                    pendingDeleteId = 0;
                    reply.reply(delete(ctx, id)
                            ? "Voice note মুছে দিলাম।"
                            : "Voice note-টা পেলাম না।");
                    return true;
                }
                reply.reply("Voice note মুছব কিনা বুঝলাম না। হ্যাঁ বললে মুছব, না বললে বাতিল।");
                return true;
            }
        }
        boolean mentions = any(cmd, "voice note", "ভয়েস নোট", "ভয়েস নোট",
                "voice notes", "ভয়েস নোটগুলো");
        if (!mentions) return false;
        if (any(cmd, "বন্ধ", "থামাও", "stop") && player != null) {
            stopPlayback();
            reply.reply("Voice note বন্ধ করলাম।");
            return true;
        }
        if (any(cmd, "রাখো", "রেকর্ড", "record", "নাও", "তৈরি")) {
            startRecording.run();
            return true;
        }
        if (any(cmd, "মুছ", "delete")) {
            JSONArray arr = list(ctx);
            if (arr.length() == 0) { reply.reply("মোছার মতো voice note নেই।"); return true; }
            JSONObject last = arr.optJSONObject(arr.length() - 1);
            pendingDeleteId = last == null ? 0 : last.optLong("id");
            pendingDeleteAt = System.currentTimeMillis();
            reply.reply("শেষ voice note মুছে দেব? হ্যাঁ বললে মুছব, না বললে বাতিল।");
            return true;
        }
        if (any(cmd, "চালাও", "শোনাও", "play")) {
            JSONArray arr = list(ctx);
            if (arr.length() == 0) { reply.reply("কোনো voice note নেই।"); return true; }
            JSONObject last = arr.optJSONObject(arr.length() - 1);
            play(ctx, last == null ? 0 : last.optLong("id"), reply);
            return true;
        }
        if (any(cmd, "পড়ো", "পড়ো", "কী কী", "কি কি", "লিস্ট", "list", "আছে")) {
            reply.reply(listText(ctx));
            return true;
        }
        reply.reply(listText(ctx));
        return true;
    }

    public static boolean hasPending() { return pendingDeleteId != 0; }
    public static void cancelPending() { pendingDeleteId = 0; }
}
