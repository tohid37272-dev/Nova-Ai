package com.nova.ai;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.view.Gravity;
import android.view.View;
import android.view.animation.Animation;
import android.view.animation.ScaleAnimation;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * v3.4: Full-screen Voice Conversation mode — a voice call with NOVA.
 *
 * Big breathing red planet/orb (NOVA's own identity), animated waveform,
 * live transcript (what you said + what NOVA said), and a hands-free loop:
 * listen -> Gemini -> speak -> listen again. Tap the orb while NOVA is
 * speaking to interrupt her and talk. Buttons: Camera, Mic mute, Chat,
 * Briefing, End call. Opens with a time-based spoken greeting.
 *
 * Personality mode (Friend/Boss/Care/Teacher) shapes both the answers
 * and the voice pitch/speed. Say "বন্ধু মোড" / "শিক্ষক মোড" to switch,
 * "কথা শেষ" / "bye nova" to end the call.
 */
public class VoiceConversationActivity extends Activity
        implements RecognitionListener {

    private static final int MIC_REQUEST = 341;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private TextToSpeech tts;
    private boolean ttsReady = false;

    private ImageView orb;
    private WaveView wave;
    private TextView statusText, youText, novaText, modeText;
    private ScrollView transcriptScroll;
    private LinearLayout transcriptBox;
    private Button muteBtn;

    private boolean active = false;       // call in progress
    private boolean muted = false;
    private boolean listening = false;
    private boolean speaking = false;
    private boolean thinking = false;
    private boolean greeted = false;
    private int silentRounds = 0;
    private String lastSpoken = "";       // v4.2 "আবার বলো"
    private int speakGen = 0;             // v4.2 watchdog generation
    private boolean watchdogNotice = false;
    private boolean userPaused = false; // orb tap pause (v3.8)
    private float rmsLevel = 0f;
    private final List<String> contextLines = new ArrayList<>();

    // ---------- UI ----------

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(color);
        Ui.styleLabel(t, size, bold);
        return t;
    }

    private Button roundBtn(String text) {
        Button b = Ui.button(this, text, false);
        b.setTextSize(14);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(56), 1f);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        b.setLayoutParams(lp);
        return b;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundResource(R.drawable.nova_bg);
        root.setPadding(dp(20), dp(18), dp(20), dp(16));

        TextView title = label("NOVA AI", 24, Color.WHITE, true);
        title.setGravity(Gravity.CENTER);
        root.addView(title);
        modeText = label("", 14, 0xFFFF5A6A, true);
        modeText.setGravity(Gravity.CENTER);
        root.addView(modeText);
        statusText = label("🎙 Voice Conversation", 15, 0xFFD9B8BF, false);
        statusText.setGravity(Gravity.CENTER);
        root.addView(statusText);

        orb = new ImageView(this);
        orb.setImageResource(R.drawable.nova_planet);
        orb.setContentDescription("NOVA orb — tap to interrupt");
        LinearLayout.LayoutParams orbLp = new LinearLayout.LayoutParams(dp(240), dp(240));
        orbLp.setMargins(0, dp(10), 0, dp(2));
        orb.setLayoutParams(orbLp);
        orb.setOnClickListener(v -> onOrbTap());
        root.addView(orb);
        startBreathing();

        wave = new WaveView();
        LinearLayout.LayoutParams waveLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56));
        wave.setLayoutParams(waveLp);
        root.addView(wave);

        youText = label("তুমি: —", 15, 0xFFFFC9CF, false);
        youText.setBackgroundResource(R.drawable.glass_card);
        youText.setPadding(dp(18), dp(14), dp(18), dp(14));
        youText.setElevation(dp(3));
        LinearLayout.LayoutParams yLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        yLp.setMargins(0, dp(8), 0, dp(6));
        youText.setLayoutParams(yLp);
        root.addView(youText);

        novaText = label("NOVA: —", 15, Color.WHITE, false);
        novaText.setBackgroundResource(R.drawable.glass_card);
        novaText.setPadding(dp(18), dp(14), dp(18), dp(14));
        novaText.setElevation(dp(3));
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        nLp.setMargins(0, 0, 0, dp(8));
        novaText.setLayoutParams(nLp);
        root.addView(novaText);

        transcriptBox = new LinearLayout(this);
        transcriptBox.setOrientation(LinearLayout.VERTICAL);
        transcriptScroll = new ScrollView(this);
        transcriptScroll.addView(transcriptBox);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        transcriptScroll.setLayoutParams(tLp);
        root.addView(transcriptScroll);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        Button camBtn = roundBtn("📷 Camera");
        camBtn.setOnClickListener(v -> openMain("vision"));
        row1.addView(camBtn);
        muteBtn = roundBtn("🔇 Mic বন্ধ");
        muteBtn.setOnClickListener(v -> toggleMute());
        row1.addView(muteBtn);
        Button chatBtn = roundBtn("💬 Chat");
        chatBtn.setOnClickListener(v -> openMain("chat"));
        row1.addView(chatBtn);
        root.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        Button briefingBtn = roundBtn("☀️ ব্রিফিং শোনাও");
        briefingBtn.setOnClickListener(v -> speakBriefing());
        row2.addView(briefingBtn);
        Button endBtn = Ui.button(this, "📴 কথা শেষ", true);
        LinearLayout.LayoutParams endLp = new LinearLayout.LayoutParams(0, dp(56), 1f);
        endLp.setMargins(dp(4), dp(4), dp(4), dp(4));
        endBtn.setLayoutParams(endLp);
        endBtn.setOnClickListener(v -> endCall(true));
        row2.addView(endBtn);
        root.addView(row2);

        Ui.polishTree(root);
        setContentView(root);
        Ui.animateIn(root);
        updateModeLabel();

        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int r = tts.setLanguage(new Locale("bn", "BD"));
                if (r == TextToSpeech.LANG_MISSING_DATA
                        || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(Locale.US);
                }
                ttsReady = true;
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { }
                    @Override public void onError(String id) {
                        runOnUiThread(() -> {
                            if (id != null && id.equals(
                                    "nova_call_" + speakGen)) {
                                onSpeakDone();
                            }
                        });
                    }
                    @Override public void onDone(String id) {
                        runOnUiThread(() -> {
                            if (id != null && id.equals(
                                    "nova_call_" + speakGen)) {
                                onSpeakDone();
                            }
                        });
                    }
                });
                maybeStart();
            }
        });
        // If TTS init is slow, still start (ElevenLabs may be the voice).
        handler.postDelayed(this::maybeStart, 1200);
    }

    private void startBreathing() {
        ScaleAnimation breathe = new ScaleAnimation(1.0f, 1.07f, 1.0f, 1.07f,
                Animation.RELATIVE_TO_SELF, 0.5f,
                Animation.RELATIVE_TO_SELF, 0.5f);
        breathe.setDuration(2400);
        breathe.setRepeatMode(Animation.REVERSE);
        breathe.setRepeatCount(Animation.INFINITE);
        orb.startAnimation(breathe);
    }

    private void updateModeLabel() {
        String mode = Personality.current(this);
        modeText.setText(Personality.label(mode) + " মোড");
    }

    private void setStatus(String s) {
        statusText.setText(s);
    }

    private void addTranscript(String who, String text, boolean isUser) {
        TextView t = label(who + ": " + text, 14,
                isUser ? 0xFFFFC9CF : Color.WHITE, false);
        t.setPadding(dp(14), dp(10), dp(14), dp(10));
        t.setBackgroundResource(isUser
                ? R.drawable.bubble_user : R.drawable.bubble_ai);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.gravity = isUser ? Gravity.END : Gravity.START;
        tlp.setMargins(dp(4), dp(4), dp(4), dp(4));
        t.setLayoutParams(tlp);
        transcriptBox.addView(t);
        while (transcriptBox.getChildCount() > 80) transcriptBox.removeViewAt(0);
        contextLines.add(who + ": " + text);
        while (contextLines.size() > 12) contextLines.remove(0);
        transcriptScroll.post(() ->
                transcriptScroll.fullScroll(ScrollView.FOCUS_DOWN));
    }

    // ---------- Call flow ----------

    private void maybeStart() {
        if (active || greeted) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},
                    MIC_REQUEST);
            return;
        }
        active = true;
        greeted = true;
        WakeWordService.setAppBusy(true);
        speak(greetingText());
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 461) {
            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) startVoiceNote();
            else speak("Mic permission Allow না করলে voice note রেকর্ড করতে পারব না।");
        }
        if (requestCode == MIC_REQUEST) {
            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                maybeStart();
            } else {
                // v4.2: clear Bengali explanation before closing.
                String msg = "Mic permission বন্ধ আছে, তাই শুনতে পারছি না। "
                        + "ফোনের Settings → Apps → NOVA AI → Permissions "
                        + "→ Microphone → Allow করে আবার Voice Call খোলো।";
                setStatus("🎙 Mic permission নেই");
                novaText.setText("NOVA: " + msg);
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                handler.postDelayed(this::finish, 4000);
            }
        }
    }

    /** v3.4 mood greeting: time of day + name + a hint of the day. */
    private String greetingText() {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        String part = hour < 5 ? "এত রাতে জেগে আছো"
                : hour < 12 ? "সুপ্রভাত"
                : hour < 17 ? "শুভ দুপুর"
                : hour < 20 ? "শুভ বিকেল" : "শুভ রাত";
        String name = getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE)
                .getString(SettingsActivity.KEY_USER_NAME, "").trim();
        StringBuilder sb = new StringBuilder();
        sb.append(part);
        if (!name.isEmpty()) sb.append(" ").append(name);
        sb.append("! আমি NOVA, ");
        sb.append(Personality.label(Personality.current(this))
                .replaceAll("^\\S+\\s", "")).append(" মোডে আছি। ");
        int pending = Store.pendingTasks(this);
        if (pending > 0) {
            sb.append("আজ তোমার ").append(pending).append("টা কাজ বাকি আছে। ");
        }
        sb.append("বলো, কী নিয়ে কথা বলব?");
        return sb.toString();
    }

    private void speakBriefing() {
        if (speaking || thinking) return;
        stopListening();
        StringBuilder sb = new StringBuilder();
        sb.append(new SimpleDateFormat("EEEE, dd MMMM", new Locale("bn", "BD"))
                .format(new Date()));
        sb.append(", এখন ").append(new SimpleDateFormat("hh:mm a", Locale.US)
                .format(new Date())).append("। ");
        int pending = Store.pendingTasks(this);
        sb.append(pending > 0
                ? "বাকি কাজ " + pending + "টা। "
                : "কোনো কাজ বাকি নেই। ");
        org.json.JSONObject next = Store.nextReminder(this);
        if (next != null) {
            sb.append("পরের reminder: ").append(next.optString("text"))
                    .append(", ").append(new SimpleDateFormat("hh:mm a", Locale.US)
                            .format(new Date(next.optLong("when")))).append("। ");
        } else {
            sb.append("কোনো reminder নেই। ");
        }
        sb.append("আর কিছু জানতে চাইলে বলো।");
        speak(sb.toString());
    }

    private void onOrbTap() {
        if (!active) return;
        if (speaking) {
            // Interrupt NOVA and talk.
            stopSpeaking();
            setStatus("🎙 শুনছি... থামাতে বলো 'থামো'");
            userPaused = false;
            startListening();
        } else if (listening) {
            userPaused = true;
            stopListening();
            setStatus("⏸ থামলাম — orb-এ চাপ দিলে আবার শুনব");
        } else if (thinking) {
            thinking = false;
            userPaused = false;
            setStatus("🎙 শুনছি... থামাতে বলো 'থামো'");
            startListening();
        } else if (!muted) {
            userPaused = false;
            startListening();
        }
    }

    private void toggleMute() {
        muted = !muted;
        muteBtn.setText(muted ? "🎙 Mic চালু" : "🔇 Mic বন্ধ");
        if (muted) {
            stopListening();
            setStatus("🔇 Mic বন্ধ আছে");
        } else {
            setStatus("🎙 শুনছি... থামাতে বলো 'থামো'");
            userPaused = false;
            if (!speaking && !thinking) startListening();
        }
    }

    private void openMain(String action) {
        endCall(false);
        Intent i = new Intent(this, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        i.putExtra("nova_action", action);
        startActivity(i);
        finish();
    }

    /** v4.2: hand a command to MainActivity (e.g. screenshot vision). */
    private void openMainCommand(String command) {
        endCall(false);
        Intent i = new Intent(this, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        i.putExtra("nova_action", "message");
        i.putExtra("nova_message", command);
        startActivity(i);
        finish();
    }

    private void endCall(boolean sayBye) {
        active = false;
        stopListening();
        if (sayBye) {
            String name = getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE)
                    .getString(SettingsActivity.KEY_USER_NAME, "").trim();
            novaText.setText("NOVA: ঠিক আছে" + (name.isEmpty() ? "" : " " + name)
                    + ", আবার কথা হবে। 👋");
            speakFinal("ঠিক আছে, আবার কথা হবে।");
            handler.postDelayed(this::finish, 1600);
        } else {
            stopSpeaking();
            finish();
        }
    }

    // ---------- Listening ----------

    private void ensureRecognizer() {
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(this);
        }
    }

    private void startListening() {
        if (!active || muted || speaking || thinking || listening || userPaused) return;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            setStatus("এই ফোনে speech recognition নেই");
            return;
        }
        ensureRecognizer();
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        try {
            recognizer.startListening(i);
            listening = true;
            setStatus("🎙 শুনছি... থামাতে বলো 'থামো'");
        } catch (Exception e) {
            listening = false;
            handler.postDelayed(this::startListening, 800);
        }
    }

    private void stopListening() {
        listening = false;
        if (recognizer != null) {
            try { recognizer.cancel(); } catch (Exception ignored) { }
        }
    }

    @Override
    public void onReadyForSpeech(Bundle params) { }

    @Override
    public void onBeginningOfSpeech() { }

    @Override
    public void onRmsChanged(float rmsdB) {
        rmsLevel = Math.max(0f, Math.min(1f, (rmsdB + 2f) / 12f));
        if (wave != null) wave.invalidate();
    }

    @Override
    public void onBufferReceived(byte[] buffer) { }

    @Override
    public void onEndOfSpeech() {
        listening = false;
    }

    @Override
    public void onError(int error) {
        listening = false;
        if (!active || muted || speaking || thinking || userPaused) return;
        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
            setStatus("🎙 Mic permission নেই");
            novaText.setText("NOVA: Mic permission বন্ধ আছে। Settings → "
                    + "Apps → NOVA AI → Permissions → Microphone → "
                    + "Allow করে আবার এসো।");
            return;
        }
        // v3.8: silence / no-match / busy / network — keep listening
        // silently until Md says stop. Never exit after one round.
        silentRounds++;
        setStatus("🎙 শুনছি... থামাতে বলো 'থামো'");
        long delay = (error == SpeechRecognizer.ERROR_NO_MATCH
                || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                ? Math.min(5000L, 350L << Math.min(3, silentRounds / 4))
                : error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ? 1500
                : Math.min(8000L, 900L << Math.min(3, silentRounds / 3));
        handler.postDelayed(this::startListening, delay);
    }

    @Override
    public void onResults(Bundle results) {
        listening = false;
        ArrayList<String> list = results == null ? null
                : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (list == null || list.isEmpty() || list.get(0).trim().isEmpty()) {
            handler.postDelayed(this::startListening, 350);
            return;
        }
        silentRounds = 0;
        handleSpoken(list.get(0).trim());
    }

    @Override
    public void onPartialResults(Bundle partialResults) {
        if (partialResults == null) return;
        ArrayList<String> list = partialResults.getStringArrayList(
                SpeechRecognizer.RESULTS_RECOGNITION);
        if (list != null && !list.isEmpty()) {
            youText.setText("তুমি: " + list.get(0) + "…");
        }
    }

    @Override
    public void onEvent(int eventType, Bundle params) { }

    // ---------- Thinking / speaking ----------

    private void handleSpoken(String text) {
        youText.setText("তুমি: " + text);
        addTranscript("তুমি", text, true);
        String cmd = text.toLowerCase(Locale.ROOT);

        // v4.2: only a BARE stop phrase ends the call —
        // "টর্চ বন্ধ করো" / "গান বন্ধ করো" are device commands.
        if (VoiceNotes.isRecording()) {
            if (VoiceSafety.isStopPhrase(text)) {
                stopListening();
                VoiceNotes.stopAndSave(this);
            } else {
                VoiceNotes.setRecognizerTranscript(text);
                setStatus("🎙 Voice note রেকর্ড হচ্ছে... থামাতে বলো 'থামো'");
            }
            return;
        }
        if (VoiceSafety.isStopPhrase(text) || cmd.equals("বাই")) {
            CommandRoutines.stop();
            PowerCommands.stopFindRing(this);
            VoiceNotes.cancelPending();
            VoiceNotes.stopPlayback();
            NovaAccessibilityService.cancelTask();
            BigTaskEngine.cancel();
            MessageAssistant.cancelPending();
            TwoStranger.stopSession();
            PhoneControl.cancelPending();
            MusicControl.cancelPending();
            PowerCommands.cancelPending();
            endCall(true);
            return;
        }
        // v4.2: repeat last reply
        if (cmd.contains("আবার বলো") || cmd.contains("আবার শোনাও")
                || cmd.contains("কী বললে") || cmd.contains("কি বললে")) {
            speak(lastSpoken.isEmpty()
                    ? "আগে তো কিছু বলিনি। বলো, কী করতে হবে?"
                    : lastSpoken);
            return;
        }
        String mode = Personality.parseCommand(text);
        if (mode != null) {
            Personality.set(this, mode);
            updateModeLabel();
            String name = getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE)
                    .getString(SettingsActivity.KEY_USER_NAME, "").trim();
            speak(Personality.switchedText(mode, name));
            return;
        }
        // v4.2: screenshot explain needs MainActivity's vision flow.
        if (cmd.contains("screenshot বুঝিয়ে")
                || cmd.contains("স্ক্রিনশট বুঝিয়ে")
                || cmd.contains("screenshot বোঝাও")
                || cmd.contains("স্ক্রিনশট বোঝাও")) {
            openMainCommand("screenshot বুঝিয়ে বলো");
            return;
        }
        AppControl.Reply speakReply = t -> runOnUiThread(() -> {
            if (active) speak(t);
        });
        if (VoiceNotes.hasPending() || CommandRoutines.hasPending()) {
            if (VoiceNotes.handle(this, text, speakReply,
                    () -> startVoiceNote())) return;
            if (CommandRoutines.handle(this, text, speakReply,
                    this::routeCanonical, this::hasAnyPending)) return;
        }
        // v3.7: App Control commands also work in Voice Call
        if (AppControl.handle(this, text, speakReply)) return;
        if (VoiceNotes.handle(this, text, speakReply,
                () -> startVoiceNote())) return;
        if (CommandRoutines.handle(this, text, speakReply,
                this::routeCanonical, this::hasAnyPending)) return;
        // v4.2: same full command list as normal voice — torch,
        // music, volume, lock, notes, reminders, weather, expenses,
        // prayer, briefing, time/date/battery, আস্তে বলো ...
        if (SharedCommands.handle(this, text, speakReply)) return;
        if (IntentFallback.tryHandle(this, text,
                command -> routeCanonical(command, speakReply),
                () -> { thinking = false; askGemini(text); })) {
            thinking = true;
            setStatus("🤔 বুঝছি...");
            return;
        }
        askGemini(text);
    }

    private boolean hasAnyPending() {
        return AppControl.hasPending() || MessageAssistant.hasPending()
                || TwoStranger.hasPending() || PhoneControl.hasPending()
                || MusicControl.hasPending() || PowerCommands.hasPendingDelete()
                || VoiceNotes.hasPending() || CommandRoutines.hasPending()
                || BigTaskEngine.isWaitingConfirm() || BigTaskEngine.isWaitingAnswer();
    }

    private boolean routeCanonical(String command, AppControl.Reply reply) {
        thinking = false;
        if (AppControl.handle(this, command, reply)) return true;
        if (VoiceNotes.handle(this, command, reply, () -> startVoiceNote())) return true;
        if (CommandRoutines.handle(this, command, reply,
                this::routeCanonical, this::hasAnyPending)) return true;
        if (SharedCommands.handle(this, command, reply)) return true;
        askGemini(command);
        return true;
    }

    private void startVoiceNote() {
        stopListening();
        stopSpeaking();
        setStatus("🎙 Voice note রেকর্ড হচ্ছে... থামাতে বলো 'থামো'");
        novaText.setText("NOVA: 🎙 রেকর্ড হচ্ছে...");
        VoiceNotes.start(this, (state, message, note) -> {
            if (!active) return;
            if (state == VoiceNotes.State.RECORDING) {
                setStatus("🎙 Voice note রেকর্ড হচ্ছে... থামাতে বলো 'থামো'");
                novaText.setText("NOVA: " + message);
            } else if (state == VoiceNotes.State.SAVED
                    || state == VoiceNotes.State.ERROR) {
                speak(message);
            }
        });
    }

    private void askGemini(String question) {
        SharedPreferences sp = getSharedPreferences(
                SettingsActivity.PREFS, MODE_PRIVATE);
        final String key = sp.getString(SettingsActivity.KEY_GEMINI, "").trim();
        if (key.isEmpty()) {
            speak("আসল AI উত্তরের জন্য Settings-এ তোমার Gemini key বসাও। "
                    + "ততক্ষণে আমি সময়, ব্রিফিং আর মোড বদলাতে পারি।");
            return;
        }
        thinking = true;
        setStatus("🤔 ভাবছি...");
        handler.postDelayed(() -> {
            if (thinking && active) {
                thinking = false;
                speak("দুঃখিত, উত্তর আসতে দেরি হচ্ছে। আবার বলো।");
            }
        }, 60000);
        final String model = SettingsActivity.resolveModel(this);
        String name = sp.getString(SettingsActivity.KEY_USER_NAME, "").trim();
        StringBuilder sys = new StringBuilder(
                "You are NOVA, a personal AI companion in a voice call "
                        + "on the user's phone. ");
        if (!name.isEmpty()) sys.append("The user's name is ").append(name).append(". ");
        sys.append(Personality.prompt(Personality.current(this)));
        List<String> memories = Store.memoryTexts(this);
        if (!memories.isEmpty()) {
            sys.append(" Things you remember: ");
            for (String m : memories) sys.append("[").append(m).append("] ");
        }
        sys.append(" Reply in the same language the user used. "
                + "This is spoken aloud: keep it short, natural, "
                + "no lists, no markdown, no emoji.");
        StringBuilder ctx = new StringBuilder();
        for (String line : contextLines) ctx.append(line).append("\n");
        final String system = sys.toString();
        final String full = (ctx.length() > 0
                ? "Recent conversation:\n" + ctx + "\nNow answer: " : "") + question;
        new Thread(() -> {
            try {
                String answer = GeminiClient.ask(this, key, model, system, full);
                runOnUiThread(() -> {
                    thinking = false;
                    if (active) speak(answer);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    thinking = false;
                    if (active) speak("দুঃখিত, উত্তর আনতে পারিনি। "
                            + "ইন্টারনেট বা key-টা দেখো।");
                });
            }
        }).start();
    }

    private void speak(String text) {
        speakInternal(text, false);
    }

    private void speakInternal(String text, boolean isWatchdogNotice) {
        if (!active) return;
        if (!isWatchdogNotice) {
            lastSpoken = text;
            watchdogNotice = false;
        }
        stopListening();
        speaking = true;
        setStatus("🔊 NOVA বলছে... (থামাতে orb-এ চাপ দাও)");
        novaText.setText("NOVA: " + text);
        addTranscript("NOVA", text, false);
        final int gen = ++speakGen;
        // v4.2 watchdog: TTS/ElevenLabs hang must not kill the call.
        long timeout = Math.min(60000L, 9000L + text.length() * 160L);
        handler.postDelayed(() -> {
            if (gen != speakGen || !speaking || !active) return;
            speaking = false;
            stopSpeaking();
            if (!watchdogNotice) {
                watchdogNotice = true;
                speakInternal("শুনতে সমস্যা হচ্ছে, আবার বলো।", true);
            } else {
                onSpeakDone();
            }
        }, timeout);
        speakOut(text, false, gen);
    }

    private void speakFinal(String text) {
        speaking = true;
        speakOut(text, true, ++speakGen);
    }

    private void speakOut(String text, boolean isFinal, final int gen) {
        SharedPreferences sp = getSharedPreferences(
                SettingsActivity.PREFS, MODE_PRIVATE);
        String elevenKey = sp.getString(SettingsActivity.KEY_ELEVEN, "").trim();
        String engine = sp.getString(SettingsActivity.KEY_ENGINE, "auto");
        boolean useEleven = engine.equals("eleven")
                || (engine.equals("auto") && !elevenKey.isEmpty());
        int pitch = Personality.effectivePitch(this);
        float rate = Personality.effectiveRate(this);
        if (useEleven && !elevenKey.isEmpty()) {
            VoiceOut.eleven(this, elevenKey,
                    sp.getString(SettingsActivity.KEY_VOICE, ""),
                    pitch, rate, text,
                    () -> runOnUiThread(() -> {
                        if (!isFinal && gen == speakGen) onSpeakDone();
                    }),
                    () -> runOnUiThread(() -> {
                        if (gen == speakGen) builtinSpeak(text, isFinal, gen);
                    }));
        } else {
            builtinSpeak(text, isFinal, gen);
        }
    }

    private void builtinSpeak(String text, boolean isFinal, int gen) {
        if (tts != null && ttsReady) {
            VoiceOut.applyFemaleVoice(tts);
            tts.setPitch(Math.max(1.15f, Personality.effectivePitch(this) / 100f));
            tts.setSpeechRate(Personality.effectiveRate(this));
            int r = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null,
                    isFinal ? "nova_final" : "nova_call_" + gen);
            if (r == TextToSpeech.ERROR && !isFinal) {
                speaking = false;
                onSpeakDone();
            }
            if (isFinal) speaking = false;
        } else {
            // No voice ready: show text and keep the loop going.
            handler.postDelayed(() -> { if (!isFinal) onSpeakDone(); }, 600);
        }
    }

    private void onSpeakDone() {
        speaking = false;
        if (!active || userPaused || muted) return;
        // v3.8: reply done -> listen again, until Md says stop.
        // (Settings toggle off = one exchange, tap orb to talk again.)
        if (AppControl.isBusy() || BigTaskEngine.isBusy()) {
            // App task running in another app: wait, then listen again.
            setStatus("🖐 অ্যাপে কাজ করছি... থামাতে বলো 'থামো'");
            handler.postDelayed(this::onSpeakDone, 2000);
            return;
        }
        if (!SettingsActivity.continuousVoice(this)) {
            setStatus("⏸ উত্তর শেষ — আবার বলতে orb-এ চাপ দাও");
            return;
        }
        setStatus("🎙 শুনছি... থামাতে বলো 'থামো'");
        handler.postDelayed(this::startListening, 350);
    }

    private void stopSpeaking() {
        speaking = false;
        VoiceOut.stop();
        if (tts != null) {
            try { tts.stop(); } catch (Exception ignored) { }
        }
    }

    // ---------- Lifecycle ----------

    @Override
    protected void onResume() {
        super.onResume();
        WakeWordService.setAppBusy(true);
        updateModeLabel();
        if (active && !muted && !userPaused && !speaking && !thinking && !listening) {
            handler.postDelayed(this::startListening, 500);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopListening();
        // Leaving the call screen: background listening may resume.
        if (!speaking) WakeWordService.setAppBusy(false);
    }

    @Override
    protected void onDestroy() {
        active = false;
        handler.removeCallbacksAndMessages(null);
        if (VoiceNotes.isRecording()) VoiceNotes.cancelRecording();
        if (orb != null) orb.clearAnimation();
        stopListening();
        stopSpeaking();
        if (recognizer != null) {
            try { recognizer.destroy(); } catch (Exception ignored) { }
            recognizer = null;
        }
        if (tts != null) {
            try { tts.stop(); tts.shutdown(); } catch (Exception ignored) { }
        }
        WakeWordService.setAppBusy(false);
        super.onDestroy();
    }

    /** Red waveform that dances while listening/speaking. */
    private class WaveView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private long start = System.currentTimeMillis();

        WaveView() {
            super(VoiceConversationActivity.this);
            paint.setColor(0xFFFF1E2D);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w == 0 || h == 0) return;
            int bars = 36;
            float gap = w / (float) bars;
            paint.setStrokeWidth(Math.max(3f, gap * 0.45f));
            double t = (System.currentTimeMillis() - start) / 180.0;
            float amp = speaking ? 0.85f
                    : listening ? 0.25f + rmsLevel * 0.75f : 0.12f;
            for (int i = 0; i < bars; i++) {
                double s = Math.sin(t + i * 0.55)
                        * Math.sin(t * 0.7 + i * 0.23);
                float bh = (float) (h * 0.5f * amp * (0.25 + Math.abs(s)));
                float x = gap * i + gap / 2f;
                canvas.drawLine(x, h / 2f - bh, x, h / 2f + bh, paint);
            }
            if (active) postInvalidateDelayed(60);
        }
    }
}
