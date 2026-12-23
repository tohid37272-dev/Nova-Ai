package com.nova.ai;

import android.Manifest;
import android.app.AlarmManager;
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
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Locale;

/**
 * NOVA AI v5.0 — ALWAYS-ON voice outside the app.
 *
 * Md's demand (2026-12-23): leave the app and a notification stays on
 * top, voice stays ON all time, whatever he says NOVA listens — no
 * wake word, no re-entering the app to turn voice on again.
 *
 * Why v3.1–v4.9 failed him (root causes, fixed here):
 *  1. The toggle defaulted OFF and nothing auto-started it — leaving
 *     the app meant no service, no notification, no voice.
 *  2. It only listened for "Hey Nova"; every other sentence was
 *     ignored, so direct commands outside the app did nothing.
 *  3. On wake it tried to launch MainActivity from the background,
 *     which Android blocks — the mic was handed to an app that never
 *     came forward, and listening stayed paused.
 *  4. Missing mic permission / no recognizer permanently switched
 *     the feature off instead of saying so and retrying.
 *  5. No onTaskRemoved / watchdog restart, so a swipe-away or an
 *     OEM kill ended voice until Md re-entered the app.
 *
 * Now: a microphone foreground service with a persistent notification
 * (🔴 NOVA শুনছে) runs a continuous recognizer loop, routes clear
 * commands/questions through the same handlers as in-app voice
 * (AppControl + SharedCommands + PowerCommands + IntentFallback +
 * Gemini chat), speaks replies aloud, and never writes messenger
 * bubbles or chat history. Ambient fragments/statements are ignored
 * (see AlwaysOn). Safeguards unchanged: nothing is sent/paid/deleted
 * without explicit পাঠাও/হ্যাঁ (negation cancels), bank/password
 * screens are never automated, bare থামো stops speech/task and
 * listening continues, "voice বন্ধ করো" turns always-on off.
 *
 * Honest limits: notification + mic indicator always visible
 * (Android rule), more battery use, force-stop / phone restart needs
 * one tap on the resume notification or opening NOVA once (Android
 * forbids a mic foreground service auto-starting from boot), some
 * phones need battery-unrestricted / autostart allowed.
 */
public class WakeWordService extends Service implements RecognitionListener {

    public static final String ACTION_STOP = "com.nova.ai.action.STOP_LISTENING";
    public static final String ACTION_PAUSE = "com.nova.ai.action.PAUSE_LISTENING";
    public static final String ACTION_RESUME = "com.nova.ai.action.RESUME_LISTENING";
    public static final String ACTION_RESTART = "com.nova.ai.action.RESTART_LISTENING";
    public static final String EXTRA_WAKE = "wake";
    public static final String EXTRA_COMMAND = "wake_command";
    public static final String EXTRA_START_BG = "start_bg";

    private static final String CHANNEL_ID = "nova_wake";
    private static final int NOTIF_ID = 42;
    private static final int RESUME_NOTIF_ID = 44;

    private static final String KEY_ALWAYS_ON = "always_on_voice_v5";
    private static final String KEY_PAUSED = "always_on_paused";
    private static final String KEY_WAKE_ONLY = "always_on_wake_only";

    private static volatile boolean running = false;
    private static volatile boolean appBusy = false;
    private static volatile boolean appForeground = false;
    private static volatile long busySince = 0;
    private static volatile AlwaysOn.State state = AlwaysOn.State.OFF;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private boolean listening = false;
    private boolean speaking = false;
    private boolean working = false;
    private int speakGen = 0;
    private int errorBackoffMs = 800;
    private int consecutiveErrors = 0;
    private long lastHeardAt = 0;
    private String lastCommand = "";
    private long lastCommandAt = 0;

    private final Runnable restartRunnable = this::tryStartListening;
    private final Runnable watchdogRunnable = new Runnable() {
        @Override public void run() {
            // Never silently die: if we should be listening and are
            // not, kick the loop. Also refresh the notification state.
            if (running && isEnabled(WakeWordService.this)
                    && !isPaused(WakeWordService.this)
                    && !listening && !speaking && !working) {
                scheduleRestart(300);
            }
            if (running) handler.postDelayed(this, 20000);
        }
    };

    // ---------- static state / prefs ----------

    public static boolean isRunning() { return running; }
    public static AlwaysOn.State state() { return state; }

    public static void setAppBusy(boolean busy) {
        if (busy && !appBusy) busySince = System.currentTimeMillis();
        appBusy = busy;
    }

    public static void setAppForeground(boolean foreground) {
        appForeground = foreground;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(SettingsActivity.PREFS,
                Context.MODE_PRIVATE);
    }

    /**
     * v5.0: ON by default. One-time mic+notification permission is the
     * only gate; Md never has to find a toggle. Only an explicit
     * "voice বন্ধ করো" / toggle off / notification বন্ধ করো turns
     * it off, and that choice is remembered.
     */
    public static boolean isEnabled(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        if (sp.contains(KEY_ALWAYS_ON)) return sp.getBoolean(KEY_ALWAYS_ON, true);
        return true;
    }

    public static void setEnabled(Context ctx, boolean on) {
        prefs(ctx).edit()
                .putBoolean(KEY_ALWAYS_ON, on)
                .putBoolean(SettingsActivity.KEY_BG_LISTEN, on)
                .apply();
    }

    public static boolean isPaused(Context ctx) {
        return prefs(ctx).getBoolean(KEY_PAUSED, false);
    }

    public static void setPaused(Context ctx, boolean paused) {
        prefs(ctx).edit().putBoolean(KEY_PAUSED, paused).apply();
    }

    /** Optional wake-word-only mode. Default OFF = direct listening. */
    public static boolean isWakeOnly(Context ctx) {
        return prefs(ctx).getBoolean(KEY_WAKE_ONLY, false);
    }

    public static void setWakeOnly(Context ctx, boolean wakeOnly) {
        prefs(ctx).edit().putBoolean(KEY_WAKE_ONLY, wakeOnly).apply();
    }

    public static boolean hasMicPermission(Context ctx) {
        return ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Live status line for Menu / Setup চেক. */
    public static String statusText(Context ctx) {
        if (!hasMicPermission(ctx)) return "⛔ Mic permission নেই — Allow করলেই চালু হবে";
        if (!isEnabled(ctx)) return "⛔ বন্ধ — চালু করতে toggle on করো";
        if (isPaused(ctx)) return "⏸ সাময়িক থামানো — notification থেকে আবার শুনো";
        if (running) return "🔴 চালু — অ্যাপের বাইরেও শুনছি, সরাসরি বললেই হবে";
        return "🟡 চালু করা আছে — NOVA খুললেই আবার শুরু হবে";
    }

    // ---------- start / stop / pause ----------

    /**
     * Start the foreground service. False when Android refuses
     * (boot/background mic-FGS rules) — caller posts tap-to-resume.
     */
    public static boolean start(Context ctx) {
        if (!isEnabled(ctx) || !hasMicPermission(ctx)) return false;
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

    /** Turn always-on OFF (remembered) and stop the service. */
    public static void stop(Context ctx) {
        setEnabled(ctx, false);
        setPaused(ctx, false);
        try {
            ctx.stopService(new Intent(ctx, WakeWordService.class));
        } catch (Exception ignored) { }
    }

    public static void pause(Context ctx) {
        setPaused(ctx, true);
        sendAction(ctx, ACTION_PAUSE);
    }

    public static void resume(Context ctx) {
        setPaused(ctx, false);
        if (!start(ctx)) sendAction(ctx, ACTION_RESUME);
    }

    private static void sendAction(Context ctx, String action) {
        try {
            Intent i = new Intent(ctx, WakeWordService.class);
            i.setAction(action);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(i);
            } else {
                ctx.startService(i);
            }
        } catch (Exception ignored) { }
    }

    /** Tap-to-resume after reboot / blocked background start. */
    public static void notifyResume(Context ctx) {
        try {
            createChannels(ctx);
            Intent open = new Intent(ctx, MainActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            open.putExtra(EXTRA_START_BG, true);
            PendingIntent pi = PendingIntent.getActivity(ctx, 7, open,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = builder(ctx)
                    .setContentTitle("🔴 NOVA আবার শুনতে চায়")
                    .setContentText("একবার tap করো — তারপর অ্যাপের বাইরেও "
                            + "সরাসরি বললেই NOVA শুনবে")
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .setOngoing(true);
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(RESUME_NOTIF_ID, b.build());
        } catch (Exception ignored) { }
    }

    private static Notification.Builder builder(Context ctx) {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            b = new Notification.Builder(ctx, CHANNEL_ID);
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
                "NOVA সবসময় শুনছে", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("অ্যাপের বাইরেও NOVA তোমার কথা শুনছে — "
                + "notification থেকেই থামানো/বন্ধ করা যায়");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    // ---------- lifecycle ----------

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        state = AlwaysOn.next(state, AlwaysOn.Event.START);
        createChannels(this);
        tts = new TextToSpeech(this, status -> {
            ttsReady = status == TextToSpeech.SUCCESS;
            if (ttsReady && tts != null) {
                try {
                    tts.setLanguage(new Locale("bn", "BD"));
                    VoiceOut.applyFemaleVoice(tts);
                    tts.setPitch(Math.max(1.15f,
                            Personality.effectivePitch(this) / 100f));
                    tts.setSpeechRate(Personality.effectiveRate(this));
                    tts.setOnUtteranceProgressListener(
                            new UtteranceProgressListener() {
                        @Override public void onStart(String id) { }
                        @Override public void onDone(String id) {
                            handler.post(() -> onSpeechDone());
                        }
                        @Override public void onError(String id) {
                            handler.post(() -> onSpeechDone());
                        }
                    });
                } catch (Exception ignored) { }
            }
        });
        handler.postDelayed(watchdogRunnable, 20000);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            setEnabled(this, false);
            setPaused(this, false);
            shutdown();
            return START_NOT_STICKY;
        }
        // Foreground first, promptly (startForegroundService contract).
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(NOTIF_ID, buildNotification(),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTIF_ID, buildNotification());
            }
        } catch (Exception e) {
            if (isEnabled(this)) notifyResume(this);
            running = false;
            state = AlwaysOn.State.OFF;
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        if (!isEnabled(this)) {
            shutdown();
            return START_NOT_STICKY;
        }
        if (ACTION_PAUSE.equals(action)) {
            setPaused(this, true);
            stopListeningLoop();
            state = AlwaysOn.next(state, AlwaysOn.Event.PAUSE);
            updateNotification();
            return START_STICKY;
        }
        if (ACTION_RESUME.equals(action)) setPaused(this, false);
        if (!hasMicPermission(this)) {
            // Do NOT permanently disable (old bug). Stay visible,
            // say what is missing, retry when permission appears.
            state = AlwaysOn.next(state, AlwaysOn.Event.PERMISSION_LOST);
            updateNotification();
            handler.postDelayed(() -> {
                if (running && isEnabled(this) && hasMicPermission(this)) {
                    state = AlwaysOn.next(state, AlwaysOn.Event.PERMISSION_OK);
                    updateNotification();
                    scheduleRestart(300);
                }
            }, 15000);
            return START_STICKY;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            state = AlwaysOn.next(state, AlwaysOn.Event.ERROR);
            updateNotification();
            handler.postDelayed(() -> {
                if (running && isEnabled(this)) scheduleRestart(1000);
            }, 30000);
            return START_STICKY;
        }
        ensureRecognizer();
        updateNotification();
        scheduleRestart(300);
        return START_STICKY;
    }

    /** Swipe-away must not kill voice: schedule a restart. */
    @Override
    public void onTaskRemoved(Intent rootIntent) {
        if (isEnabled(this) && hasMicPermission(this)) {
            scheduleServiceRestart(1000);
        }
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        boolean shouldRestart = isEnabled(this) && hasMicPermission(this);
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
        VoiceOut.stop();
        if (shouldRestart) scheduleServiceRestart(2000);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    private void shutdown() {
        state = AlwaysOn.next(state, AlwaysOn.Event.STOP);
        running = false;
        stopListeningLoop();
        stopForeground(true);
        stopSelf();
    }

    /** Alarm restart — survives task removal / OEM kill where allowed. */
    private void scheduleServiceRestart(long delayMs) {
        try {
            Intent i = new Intent(this, BootReceiver.class);
            i.setAction(ACTION_RESTART);
            PendingIntent pi = PendingIntent.getBroadcast(this, 99, i,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            AlarmManager am = (AlarmManager)
                    getSystemService(Context.ALARM_SERVICE);
            if (am != null) {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        SystemClock.elapsedRealtime() + delayMs, pi);
            }
        } catch (Exception ignored) { }
    }

    // ---------- notification ----------

    private String stateLine() {
        if (!hasMicPermission(this)) return "Mic permission নেই — NOVA খুলে Allow করো";
        if (isPaused(this)) return "⏸ সাময়িক থামানো আছে";
        if (speaking) return "🔊 বলছি...";
        if (working) return "⚙ কাজ করছি...";
        if (inCall()) return "📞 কলে আছো — শেষ হলেই আবার শুনব";
        if (appForeground) return "🔴 শুনছি — অ্যাপের ভিতরেও, বাইরেও";
        return "বলো, আমি শুনছি — Hey Nova বলতে হবে না";
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        boolean paused = isPaused(this);
        Notification.Builder b = builder(this)
                .setContentTitle(paused ? "⏸ NOVA থামানো" : "🔴 NOVA শুনছে")
                .setContentText(stateLine())
                .setContentIntent(openPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .addAction(new Notification.Action.Builder(
                        null, "খোলো", openPi).build())
                .addAction(new Notification.Action.Builder(null,
                        paused ? "আবার শুনো" : "সাময়িক থামো",
                        actionPi(paused ? ACTION_RESUME : ACTION_PAUSE,
                                paused ? 22 : 21)).build())
                .addAction(new Notification.Action.Builder(
                        null, "বন্ধ করো", actionPi(ACTION_STOP, 23)).build());
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            b.setPriority(Notification.PRIORITY_LOW);
        }
        return b.build();
    }

    private PendingIntent actionPi(String action, int requestCode) {
        Intent i = new Intent(this, WakeWordService.class);
        i.setAction(action);
        return PendingIntent.getService(this, requestCode, i,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
    }

    private void updateNotification() {
        if (!running) return;
        try {
            NotificationManager nm = (NotificationManager)
                    getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, buildNotification());
        } catch (Exception ignored) { }
    }

    // ---------- recognizer loop ----------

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
        listening = false;
        if (recognizer != null) {
            try { recognizer.cancel(); } catch (Exception ignored) { }
        }
    }

    private boolean inCall() {
        try {
            AudioManager am = (AudioManager)
                    getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return false;
            int mode = am.getMode();
            return mode == AudioManager.MODE_IN_CALL
                    || mode == AudioManager.MODE_IN_COMMUNICATION;
        } catch (Exception e) {
            return false;
        }
    }

    private void tryStartListening() {
        if (!running || !isEnabled(this)) return;
        if (isPaused(this)) {
            state = AlwaysOn.next(state, AlwaysOn.Event.PAUSE);
            updateNotification();
            return;
        }
        if (!hasMicPermission(this)) {
            state = AlwaysOn.next(state, AlwaysOn.Event.PERMISSION_LOST);
            updateNotification();
            handler.postDelayed(this::tryStartListening, 15000);
            return;
        }
        if (speaking || working) { scheduleRestart(700); return; }
        if (inCall()) {
            state = AlwaysOn.next(state, AlwaysOn.Event.CALL_BEGIN);
            updateNotification();
            scheduleRestart(2000);
            return;
        }
        if (appBusy) {
            // In-app Listening/Voice Call/speaking owns the mic.
            // Watchdog: a stuck busy flag must not mute always-on
            // forever once the app is no longer in front.
            if (!appForeground && busySince > 0
                    && System.currentTimeMillis() - busySince > 120000) {
                appBusy = false;
            } else {
                state = AlwaysOn.next(state, AlwaysOn.Event.APP_BUSY);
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
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 700L);
        try {
            recognizer.startListening(i);
            listening = true;
            state = AlwaysOn.next(state, AlwaysOn.Event.READY);
            updateNotification();
        } catch (Exception e) {
            listening = false;
            state = AlwaysOn.next(state, AlwaysOn.Event.ERROR);
            scheduleRestart(errorBackoffMs);
            errorBackoffMs = Math.min(errorBackoffMs * 2, 10000);
        }
    }

    // ---------- hearing + routing ----------

    private boolean hasAnyPending() {
        try {
            return AppControl.hasPending() || MessageAssistant.hasPending()
                    || PhoneControl.hasPending() || MusicControl.hasPending()
                    || PowerCommands.hasPendingDelete();
        } catch (Exception e) {
            return false;
        }
    }

    private void onHeard(String raw) {
        if (raw == null || raw.trim().isEmpty()) return;
        lastHeardAt = System.currentTimeMillis();
        AlwaysOn.Decision d = AlwaysOn.classify(raw, isWakeOnly(this));
        // A pending confirmation owns the next utterance (হ্যাঁ/পাঠাও/
        // না), unless Md clearly stops or turns always-on off.
        if (hasAnyPending()
                && d.kind != AlwaysOn.Kind.TURN_OFF
                && d.kind != AlwaysOn.Kind.STOP_TASK
                && d.kind != AlwaysOn.Kind.PAUSE) {
            route(raw.trim());
            return;
        }
        switch (d.kind) {
            case IGNORE:
                scheduleRestart(250);
                break;
            case STOP_TASK:
                stopCurrentWork();
                speak("ঠিক আছে, থামলাম। আমি শুনছি, বলো।");
                break;
            case TURN_OFF:
                speak("ঠিক আছে, সবসময় শোনা বন্ধ করলাম। আবার চালু করতে "
                        + "NOVA খুলে বলো: সবসময় শুনো চালু করো।");
                handler.postDelayed(() -> {
                    setEnabled(this, false);
                    setPaused(this, false);
                    shutdown();
                }, 3500);
                break;
            case PAUSE:
                setPaused(this, true);
                stopListeningLoop();
                state = AlwaysOn.next(state, AlwaysOn.Event.PAUSE);
                speak("সাময়িক থামলাম। আবার শুনতে notification-এর "
                        + "আবার শুনো চাপ দাও।");
                break;
            case TURN_ON:
                setPaused(this, false);
                speak("আমি শুনছি ✓ বলো, কী করতে হবে?");
                break;
            case ARE_YOU_LISTENING:
            case WAKE:
                speak("হ্যাঁ, শুনছি ✓ বলো, কী করতে হবে?");
                break;
            case COMMAND:
            default:
                // De-dupe recognizer repeats of the same command.
                long now = System.currentTimeMillis();
                if (d.command.equalsIgnoreCase(lastCommand)
                        && now - lastCommandAt < 4000) {
                    scheduleRestart(300);
                    break;
                }
                lastCommand = d.command;
                lastCommandAt = now;
                route(d.command);
                break;
        }
    }

    private void stopCurrentWork() {
        try { VoiceOut.stop(); } catch (Exception ignored) { }
        if (tts != null) {
            try { tts.stop(); } catch (Exception ignored) { }
        }
        speaking = false;
        working = false;
        try { NovaAccessibilityService.cancelTask(); } catch (Exception ignored) { }
        try { BigTaskEngine.cancel(); } catch (Exception ignored) { }
        try { CommandRoutines.stop(); } catch (Exception ignored) { }
        try { MessageAssistant.cancelPending(); } catch (Exception ignored) { }
        updateNotification();
    }

    /**
     * Same router family as in-app voice. Replies are spoken; nothing
     * is written to messenger/chat history (voice/messenger split).
     */
    private void route(String command) {
        working = true;
        state = AlwaysOn.next(state, AlwaysOn.Event.WORK_BEGIN);
        updateNotification();
        final AppControl.Reply reply = text -> handler.post(() -> {
            working = false;
            speak(text);
        });
        try {
            if (AlwaysOn.handleCommand(this, command, reply)) return;
            if (AppControl.handle(this, command, reply)) return;
            if (MessageAssistant.hasPending()
                    && MessageAssistant.handlePending(this, command, reply)) return;
            if (SharedCommands.handle(this, command, reply)) return;
            if (PowerCommands.handleComplex(this, command, reply)) return;
            if (IntentFallback.tryHandle(this, command,
                    canonical -> {
                        // Canonical command re-enters the same gates.
                        if (AppControl.handle(this, canonical, reply)) return true;
                        if (SharedCommands.handle(this, canonical, reply)) return true;
                        return PowerCommands.handleComplex(this, canonical, reply);
                    },
                    () -> geminiChat(command, reply))) {
                return; // async: reply/chat callback speaks
            }
            geminiChat(command, reply);
        } catch (Exception e) {
            working = false;
            speak("কাজটা করতে পারলাম না। আরেকবার বলো তো।");
        }
    }

    private void geminiChat(String command, AppControl.Reply reply) {
        SharedPreferences sp = prefs(this);
        String key = sp.getString(SettingsActivity.KEY_GEMINI, "");
        if (key == null || key.trim().isEmpty()) {
            working = false;
            speak("বুঝতে পারলাম না। আরেকভাবে বলো, বা NOVA খুলে "
                    + "Settings-এ Gemini key বসাও।");
            return;
        }
        final String apiKey = key.trim();
        final String model = SettingsActivity.resolveModel(this);
        new Thread(() -> {
            String answer;
            try {
                answer = GeminiClient.ask(this, apiKey, model,
                        "তুমি NOVA, Md-এর personal AI। সবসময় ভদ্র তুমি করে, "
                                + "ছোট করে বাংলায় উত্তর দাও। কাজ ব্যর্থ হলে "
                                + "joke নয়, সমাধান বলো। কখনো বলবে না যে "
                                + "তুমি screen ছুঁতে পারো না।",
                        command);
            } catch (Exception e) {
                answer = "এখন উত্তর দিতে পারছি না। internet আছে কিনা "
                        + "দেখে আবার বলো।";
            }
            final String a = answer;
            handler.post(() -> {
                working = false;
                speak(a);
            });
        }).start();
    }

    // ---------- speaking (mic paused while NOVA talks) ----------

    private void speak(String text) {
        if (text == null || text.trim().isEmpty()) {
            working = false;
            scheduleRestart(300);
            return;
        }
        stopListeningLoop();
        speaking = true;
        state = AlwaysOn.next(state, AlwaysOn.Event.SPEAK_BEGIN);
        updateNotification();
        final int gen = ++speakGen;
        // Watchdog: a hung TTS/ElevenLabs must not mute listening.
        long timeout = Math.min(60000L, 9000L + text.length() * 160L);
        handler.postDelayed(() -> {
            if (gen == speakGen && speaking) onSpeechDone();
        }, timeout);
        SharedPreferences sp = prefs(this);
        String elevenKey = sp.getString(SettingsActivity.KEY_ELEVEN, "");
        String engine = sp.getString(SettingsActivity.KEY_ENGINE, "auto");
        boolean useEleven = !"builtin".equals(engine)
                && elevenKey != null && !elevenKey.trim().isEmpty();
        if (useEleven) {
            VoiceOut.eleven(this, elevenKey.trim(),
                    sp.getString(SettingsActivity.KEY_VOICE, ""),
                    Personality.effectivePitch(this),
                    Personality.effectiveRate(this), text,
                    () -> handler.post(() -> {
                        if (gen == speakGen) onSpeechDone();
                    }),
                    () -> handler.post(() -> {
                        if (gen == speakGen) builtinSpeak(text, gen);
                    }));
        } else {
            builtinSpeak(text, gen);
        }
    }

    private void builtinSpeak(String text, int gen) {
        if (tts != null && ttsReady) {
            try {
                VoiceOut.applyFemaleVoice(tts);
                tts.setPitch(Math.max(1.15f,
                        Personality.effectivePitch(this) / 100f));
                tts.setSpeechRate(Personality.effectiveRate(this));
                int r = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null,
                        "nova_always_" + gen);
                if (r == TextToSpeech.ERROR) onSpeechDone();
            } catch (Exception e) {
                onSpeechDone();
            }
        } else {
            // No voice ready: brief pause, then keep listening.
            handler.postDelayed(this::onSpeechDone, 600);
        }
    }

    private void onSpeechDone() {
        if (!speaking && !working) {
            scheduleRestart(300);
            return;
        }
        speaking = false;
        working = false;
        state = AlwaysOn.next(state, AlwaysOn.Event.SPEAK_END);
        updateNotification();
        if (running && isEnabled(this) && !isPaused(this)) {
            scheduleRestart(350);
        }
    }

    // ---------- RecognitionListener ----------

    @Override
    public void onReadyForSpeech(Bundle params) {
        errorBackoffMs = 800;
        consecutiveErrors = 0;
    }

    @Override public void onBeginningOfSpeech() { }
    @Override public void onRmsChanged(float rmsdB) { }
    @Override public void onBufferReceived(byte[] buffer) { }

    @Override
    public void onEndOfSpeech() { listening = false; }

    @Override
    public void onError(int error) {
        listening = false;
        if (!running || !isEnabled(this) || isPaused(this)
                || speaking || working) return;
        consecutiveErrors++;
        state = AlwaysOn.next(state, AlwaysOn.Event.ERROR);
        switch (error) {
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                scheduleRestart(250);
                break;
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                // Another recognizer (in-app) may own the mic briefly.
                scheduleRestart(1500);
                break;
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                // Never permanently disable (old bug): stay visible,
                // tell Md, retry — permission may come back.
                state = AlwaysOn.next(state,
                        AlwaysOn.Event.PERMISSION_LOST);
                updateNotification();
                if (consecutiveErrors == 1) {
                    Toast.makeText(this,
                            "NOVA: mic permission নেই — NOVA খুলে Allow করো, "
                                    + "তাহলেই বাইরেও শুনব",
                            Toast.LENGTH_LONG).show();
                }
                handler.postDelayed(this::tryStartListening, 15000);
                break;
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
            case SpeechRecognizer.ERROR_SERVER:
            case SpeechRecognizer.ERROR_CLIENT:
            case SpeechRecognizer.ERROR_AUDIO:
            default:
                // Recreate the recognizer after repeated failures —
                // a wedged recognizer must not end always-on.
                if (consecutiveErrors >= 5 && recognizer != null) {
                    try { recognizer.destroy(); } catch (Exception ignored) { }
                    recognizer = null;
                    consecutiveErrors = 0;
                }
                scheduleRestart(errorBackoffMs);
                errorBackoffMs = Math.min(errorBackoffMs * 2, 8000);
                break;
        }
        updateNotification();
    }

    @Override
    public void onResults(Bundle results) {
        listening = false;
        errorBackoffMs = 800;
        consecutiveErrors = 0;
        ArrayList<String> list = results != null
                ? results.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION)
                : null;
        if (list != null && !list.isEmpty()) {
            // First clear command wins; otherwise first result is
            // classified (and usually ignored as ambient).
            String chosen = list.get(0);
            for (String r : list) {
                if (r != null && AlwaysOn.classify(r, isWakeOnly(this)).kind
                        == AlwaysOn.Kind.COMMAND) {
                    chosen = r;
                    break;
                }
            }
            onHeard(chosen);
        } else if (running && isEnabled(this) && !isPaused(this)
                && !speaking && !working) {
            scheduleRestart(250);
        }
    }

    @Override
    public void onPartialResults(Bundle partialResults) { }

    @Override
    public void onEvent(int eventType, Bundle params) { }
}
