package com.nova.ai;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Locale;

/**
 * NOVA AI v3.1 — Background listening ("Hey Nova" outside the app).
 *
 * A foreground Service (microphone type on Android 14+) with a persistent
 * notification. It keeps Android's SpeechRecognizer running in a restart
 * loop and watches for the wake phrases "hey nova" / "nova" / "হেই নোভা" /
 * "নোভা". On wake it vibrates, beeps, brings NOVA to the front on the
 * Listening screen (plus a full-screen-intent notification as backup,
 * because Android may block activity launches from the background), and
 * then the normal voice-command flow takes over. "Sleep nova" / "ঘুমাও"
 * stops background listening.
 *
 * The service pauses its own recognizer while the app itself is in front,
 * listening, or speaking (see setAppBusy), so the two never fight for the
 * microphone. After a command finishes and the user leaves the app, the
 * loop resumes by itself as long as the Settings toggle stays on.
 *
 * Honest limits: the persistent notification and the system mic dot are
 * always visible while this is on (Android requires it), it uses extra
 * battery, wake accuracy depends on the phone's speech recognizer, and
 * some phones kill background apps unless autostart / unrestricted
 * battery is allowed for NOVA AI.
 */
public class WakeWordService extends Service implements RecognitionListener {

    public static final String ACTION_STOP = "com.nova.ai.action.STOP_LISTENING";
    public static final String EXTRA_WAKE = "wake";
    /** v3.4: command spoken in the same breath after "Hey Nova". */
    public static final String EXTRA_COMMAND = "wake_command";
    public static final String EXTRA_START_BG = "start_bg";

    private static final String CHANNEL_ID = "nova_wake";
    private static final String ALERT_CHANNEL_ID = "nova_wake_alert";
    private static final int NOTIF_ID = 42;
    private static final int WAKE_NOTIF_ID = 43;
    private static final int RESUME_NOTIF_ID = 44;

    /** True while the service process-side instance is alive. */
    private static volatile boolean running = false;
    /** True while the app UI is foreground / listening / speaking. */
    private static volatile boolean appBusy = false;
    /** True only while MainActivity is actually resumed (in front). */
    private static volatile boolean appForeground = false;
    /** v4.2 watchdog: when appBusy last turned true. */
    private static volatile long busySince = 0;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private TextToSpeech tts;
    private boolean listening = false;
    private boolean triggered = false;
    // v3.4: brief wait after a partial wake match so a command spoken
    // in the same breath ("Hey Nova, YouTube খোলো") can arrive.
    private String pendingCommand = "";
    private final Runnable pendingWakeRunnable = () -> {
        if (!triggered) {
            triggered = true;
            onWakePhrase(pendingCommand);
        }
    };
    private int errorBackoffMs = 1000;

    private final Runnable restartRunnable = this::tryStartListening;

    // ---------- Static helpers used by Settings / Main / Boot ----------

    public static boolean isRunning() {
        return running;
    }

    /** MainActivity calls this so the service never fights the app for the mic. */
    public static void setAppBusy(boolean busy) {
        if (busy && !appBusy) busySince = System.currentTimeMillis();
        appBusy = busy;
    }

    public static void setAppForeground(boolean foreground) {
        appForeground = foreground;
    }

    public static boolean isEnabled(Context ctx) {
        return ctx.getSharedPreferences(SettingsActivity.PREFS, Context.MODE_PRIVATE)
                .getBoolean(SettingsActivity.KEY_BG_LISTEN, false);
    }

    public static void setEnabled(Context ctx, boolean on) {
        ctx.getSharedPreferences(SettingsActivity.PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(SettingsActivity.KEY_BG_LISTEN, on).apply();
    }

    /**
     * Start the foreground service. Returns false when Android refuses
     * (e.g. started from boot/background on Android 12+/14) — the caller
     * can then post a tap-to-resume notification instead.
     */
    public static boolean start(Context ctx) {
        try {
            Intent i = new Intent(ctx, WakeWordService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(i);
            } else {
                ctx.startService(i);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static void stop(Context ctx) {
        setEnabled(ctx, false);
        try {
            ctx.stopService(new Intent(ctx, WakeWordService.class));
        } catch (Exception ignored) { }
    }

    /**
     * Posted when Android would not let the service restart by itself
     * (typically after a reboot): one tap opens NOVA, which then starts
     * background listening again from the foreground.
     */
    public static void notifyResume(Context ctx) {
        try {
            createChannels(ctx);
            Intent open = new Intent(ctx, MainActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            open.putExtra(EXTRA_START_BG, true);
            PendingIntent pi = PendingIntent.getActivity(ctx, 7, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = builder(ctx, CHANNEL_ID)
                    .setContentTitle("NOVA AI")
                    .setContentText("Background listening আবার চালু করতে tap করো — তারপর \"Hey Nova\" বললেই হবে")
                    .setContentIntent(pi)
                    .setAutoCancel(true);
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(RESUME_NOTIF_ID, b.build());
        } catch (Exception ignored) { }
    }

    private static Notification.Builder builder(Context ctx, String channelId) {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            b = new Notification.Builder(ctx, channelId);
        } else {
            b = new Notification.Builder(ctx);
        }
        return b.setSmallIcon(R.drawable.nova_icon);
    }

    private static void createChannels(Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = (NotificationManager)
                ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                "NOVA background listening", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("\"Hey Nova\" শোনার জন্য NOVA চালু আছে");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
        NotificationChannel alert = new NotificationChannel(ALERT_CHANNEL_ID,
                "NOVA wake up", NotificationManager.IMPORTANCE_HIGH);
        alert.setDescription("\"Hey Nova\" শুনলে NOVA জেগে ওঠে");
        nm.createNotificationChannel(alert);
    }

    // ---------- Service lifecycle ----------

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        createChannels(this);
        // v4.2: voice for the "ঘুমাও" acknowledgement + way back.
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS && tts != null) {
                try {
                    tts.setLanguage(new Locale("bn", "BD"));
                    VoiceOut.applyFemaleVoice(tts);
                    tts.setPitch(1.25f);
                } catch (Exception ignored) { }
            }
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            setEnabled(this, false);
            stopListeningLoop();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        // startForegroundService() contract: go foreground first, promptly,
        // before any checks that might stop us again.
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                // Android 11+ typed foreground service; Android 14 requires
                // the microphone type + FOREGROUND_SERVICE_MICROPHONE.
                startForeground(NOTIF_ID, buildNotification(),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTIF_ID, buildNotification());
            }
        } catch (Exception e) {
            // Android refused (background start / missing permission).
            // Keep the toggle on; MainActivity / resume notification retries.
            if (isEnabled(this)) notifyResume(this);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (!isEnabled(this)) {
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            setEnabled(this, false);
            Toast.makeText(this, "NOVA: mic permission নেই — Settings থেকে Background listening চালু করো",
                    Toast.LENGTH_LONG).show();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            setEnabled(this, false);
            Toast.makeText(this, "NOVA: এই ফোনে speech recognition নেই, background listening চলবে না",
                    Toast.LENGTH_LONG).show();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        ensureRecognizer();
        scheduleRestart(300);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        stopListeningLoop();
        if (recognizer != null) {
            try { recognizer.destroy(); } catch (Exception ignored) { }
            recognizer = null;
        }
        if (tts != null) {
            try { tts.stop(); tts.shutdown(); } catch (Exception ignored) { }
            tts = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(this, WakeWordService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 2, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = builder(this, CHANNEL_ID)
                .setContentTitle("NOVA is listening")
                .setContentText("Say \"Hey Nova\" — অ্যাপের বাইরেও NOVA শুনছে")
                .setContentIntent(openPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                // v3.4 quick actions: Voice call / Chat / Camera / Stop
                .addAction(new Notification.Action.Builder(
                        null, "🎙 Voice", quickPi("voicecall", 11)).build())
                .addAction(new Notification.Action.Builder(
                        null, "💬 Chat", quickPi("chat", 12)).build())
                .addAction(new Notification.Action.Builder(
                        null, "📷 Camera", quickPi("vision", 13)).build())
                .addAction(new Notification.Action.Builder(
                        null, "Stop", stopPi).build());
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            b.setPriority(Notification.PRIORITY_LOW);
        }
        return b.build();
    }

    /** Notification quick-action PendingIntent into MainActivity. */
    private PendingIntent quickPi(String action, int requestCode) {
        Intent i = new Intent(this, MainActivity.class);
        i.setAction("com.nova.ai.action.QUICK_" + action);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        i.putExtra("nova_action", action);
        return PendingIntent.getActivity(this, requestCode, i,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
    }

    // ---------- Recognizer loop ----------

    private void ensureRecognizer() {
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(this);
        }
    }

    private void scheduleRestart(long delayMs) {
        handler.removeCallbacks(restartRunnable);
        handler.postDelayed(restartRunnable, delayMs);
    }

    private void stopListeningLoop() {
        handler.removeCallbacks(restartRunnable);
        handler.removeCallbacks(pendingWakeRunnable);
        listening = false;
        if (recognizer != null) {
            try { recognizer.cancel(); } catch (Exception ignored) { }
        }
    }

    private void tryStartListening() {
        if (!running || !isEnabled(this)) return;
        if (appBusy) {
            // v4.2 watchdog: a stuck appBusy (TTS hang, app killed
            // mid-command) must not mute "Hey Nova" forever. The app
            // re-asserts busy while it is really in front.
            if (!appForeground && busySince > 0
                    && System.currentTimeMillis() - busySince > 180000) {
                appBusy = false;
            } else {
                // App is in front / listening / speaking — wait, retry.
                scheduleRestart(1000);
                return;
            }
        }
        if (listening) return;
        ensureRecognizer();
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1000L);
        try {
            triggered = false;
            recognizer.startListening(i);
            listening = true;
        } catch (Exception e) {
            listening = false;
            scheduleRestart(errorBackoffMs);
            errorBackoffMs = Math.min(errorBackoffMs * 2, 10000);
        }
    }

    private static final String[] WAKE_PHRASES = {
            "hey nova", "হেই নোভা", "হে নোভা", "নোভা", "nova"};

    /**
     * v3.4 wake + command in one breath: "Hey Nova, YouTube খোলো"
     * returns "YouTube খোলো" so MainActivity runs it directly, with no
     * second listening step. Partial results wait ~1s for the rest of
     * the sentence; final results fire at once.
     */
    private void checkPhrases(ArrayList<String> results, boolean isFinal) {
        if (results == null || triggered) return;
        for (String r : results) {
            if (r == null) continue;
            String s = r.toLowerCase(Locale.ROOT).trim();
            if (s.equals("sleep nova") || s.startsWith("sleep nova ")
                    || s.equals("ঘুমাও") || s.equals("ঘুমাও নোভা")
                    || s.equals("নোভা ঘুমাও")) {
                handler.removeCallbacks(pendingWakeRunnable);
                triggered = true;
                onSleepPhrase();
                return;
            }
            for (String phrase : WAKE_PHRASES) {
                int idx = -1;
                int from = 0;
                while (true) {
                    int hit = s.indexOf(phrase, from);
                    if (hit < 0) break;
                    boolean leftOk = hit == 0 || !Character.isLetterOrDigit(s.charAt(hit - 1));
                    int end = hit + phrase.length();
                    boolean rightOk = end >= s.length()
                            || !Character.isLetterOrDigit(s.charAt(end));
                    if (leftOk && rightOk) { idx = hit; break; }
                    from = hit + 1;
                }
                if (idx < 0) continue;
                String rest = r.substring(Math.min(r.length(),
                        idx + phrase.length())).trim();
                rest = rest.replaceFirst("^[\\s,।.!?\u2013\u2014-]+", "").trim();
                if (isFinal) {
                    handler.removeCallbacks(pendingWakeRunnable);
                    triggered = true;
                    onWakePhrase(rest);
                } else {
                    // Partial: remember the command so far and give the
                    // rest of the sentence a moment to arrive.
                    pendingCommand = rest;
                    handler.removeCallbacks(pendingWakeRunnable);
                    handler.postDelayed(pendingWakeRunnable,
                            rest.isEmpty() ? 1100 : 800);
                }
                return;
            }
        }
    }

    private void onWakePhrase(String command) {
        // Pause our own loop; the app takes the mic for the command.
        setAppBusy(true);
        stopListeningLoop();
        vibrateAndBeep();

        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        open.putExtra(EXTRA_WAKE, true);
        if (command != null && command.trim().length() >= 2) {
            open.putExtra(EXTRA_COMMAND, command.trim());
        }

        // Backup: full-screen-intent notification, in case Android blocks
        // the direct activity launch from the background. Auto-expires.
        try {
            PendingIntent fullPi = PendingIntent.getActivity(this, 3, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = builder(this, ALERT_CHANNEL_ID)
                    .setContentTitle("NOVA জেগে গেছে 🎙")
                    .setContentText("বলো, কী করতে হবে? (tap করো)")
                    .setContentIntent(fullPi)
                    .setFullScreenIntent(fullPi, true)
                    .setAutoCancel(true)
                    .setCategory(Notification.CATEGORY_CALL);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                b.setTimeoutAfter(15000);
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                b.setPriority(Notification.PRIORITY_HIGH);
            }
            NotificationManager nm = (NotificationManager)
                    getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(WAKE_NOTIF_ID, b.build());
        } catch (Exception ignored) { }

        try {
            startActivity(open);
        } catch (Exception ignored) { }

        // If the app never came forward (launch blocked and notification
        // ignored), resume background listening after a while instead of
        // staying paused forever. MainActivity re-asserts busy on resume.
        handler.postDelayed(() -> {
            if (running && isEnabled(this) && appBusy && !appForeground) {
                // App never came forward: unpause and listen again.
                // (If the app IS in front, MainActivity clears busy
                // itself when the user leaves / command finishes.)
                appBusy = false;
                scheduleRestart(1000);
            }
        }, 60000);
    }

    private void onSleepPhrase() {
        vibrateAndBeep();
        setEnabled(this, false);
        stopListeningLoop();
        // v4.2: no one-way trap — say how to wake her again, then stop.
        String msg = "ঠিক আছে, ঘুমাচ্ছি। আবার জাগাতে NOVA app খুলে "
                + "আমাকে ডাকো, বা Menu থেকে Hands-free control-এ "
                + "Background listening চালু করো।";
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        if (tts != null) {
            try {
                tts.speak(msg, TextToSpeech.QUEUE_FLUSH, null, "nova_sleep");
            } catch (Exception ignored) { }
        }
        handler.postDelayed(() -> {
            stopForeground(true);
            stopSelf();
        }, 6000);
    }

    private void vibrateAndBeep() {
        try {
            Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(VibrationEffect.createOneShot(180,
                            VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    v.vibrate(180);
                }
            }
        } catch (Exception ignored) { }
        try {
            final ToneGenerator tone = new ToneGenerator(
                    AudioManager.STREAM_NOTIFICATION, 80);
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 200);
            handler.postDelayed(() -> {
                try { tone.release(); } catch (Exception ignored) { }
            }, 400);
        } catch (Exception ignored) { }
    }

    // ---------- RecognitionListener ----------

    @Override
    public void onReadyForSpeech(Bundle params) {
        errorBackoffMs = 1000;
    }

    @Override
    public void onBeginningOfSpeech() { }

    @Override
    public void onRmsChanged(float rmsdB) { }

    @Override
    public void onBufferReceived(byte[] buffer) { }

    @Override
    public void onEndOfSpeech() {
        listening = false;
    }

    @Override
    public void onError(int error) {
        listening = false;
        if (!running || !isEnabled(this) || triggered) return;
        switch (error) {
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                scheduleRestart(300);
                break;
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                scheduleRestart(1500);
                break;
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                setEnabled(this, false);
                Toast.makeText(this, "NOVA: mic permission বন্ধ — background listening থামল",
                        Toast.LENGTH_LONG).show();
                stopForeground(true);
                stopSelf();
                break;
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
            case SpeechRecognizer.ERROR_SERVER:
                scheduleRestart(errorBackoffMs);
                errorBackoffMs = Math.min(errorBackoffMs * 2, 10000);
                break;
            default:
                scheduleRestart(1000);
                break;
        }
    }

    @Override
    public void onResults(Bundle results) {
        listening = false;
        errorBackoffMs = 1000;
        if (results != null) {
            checkPhrases(results.getStringArrayList(
                    SpeechRecognizer.RESULTS_RECOGNITION), true);
        }
        if (!triggered && running && isEnabled(this)) {
            scheduleRestart(300);
        }
    }

    @Override
    public void onPartialResults(Bundle partialResults) {
        if (partialResults != null) {
            checkPhrases(partialResults.getStringArrayList(
                    SpeechRecognizer.RESULTS_RECOGNITION), false);
        }
    }

    @Override
    public void onEvent(int eventType, Bundle params) { }
}
