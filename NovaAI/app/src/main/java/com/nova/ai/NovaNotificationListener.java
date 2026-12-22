package com.nova.ai;

import android.content.Context;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.speech.tts.TextToSpeech;

import java.util.Locale;

/**
 * v3.3 notification reader + v4.0 💬 মেসেজ সহকারী.
 * Only when Md turned it on AND granted Notification access.
 * MessageAssistant.capture() decides what (if anything) to announce:
 * full message + "উত্তর দেবে?", sender only, or silence (quiet hours,
 * on a call, OTP/bank masked, app not chosen). Messages are stored
 * only on this phone.
 */
public class NovaNotificationListener extends NotificationListenerService {

    private TextToSpeech tts;
    private long lastAt = 0;
    private String lastSay = "";
    private long lastCallAt = 0;

    /** v4.3: live instance so PhoneControl can list/dismiss. */
    private static NovaNotificationListener instance;

    public static NovaNotificationListener getInstance() {
        return instance;
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        instance = this;
    }

    @Override
    public void onListenerDisconnected() {
        if (instance == this) instance = null;
        super.onListenerDisconnected();
    }

    /** Legacy v3.3 sender-only reader toggle. */
    public static boolean isReaderOn(Context ctx) {
        return ctx.getSharedPreferences(SettingsActivity.PREFS,
                Context.MODE_PRIVATE)
                .getBoolean(SettingsActivity.KEY_NOTIF_READER, false);
    }

    public static boolean isEnabled(Context ctx) {
        return isReaderOn(ctx) || MessageAssistant.isOn(ctx);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS && tts != null) {
                try {
                    tts.setLanguage(new Locale("bn", "BD"));
                    VoiceOut.applyFemaleVoice(tts);
                    int pitch = getSharedPreferences(
                            SettingsActivity.PREFS, MODE_PRIVATE)
                            .getInt(SettingsActivity.KEY_PITCH,
                                    SettingsActivity.DEFAULT_PITCH);
                    tts.setPitch(Math.max(1.15f, pitch / 100f));
                } catch (Exception ignored) { }
            }
        });
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        if (tts != null) {
            try { tts.stop(); tts.shutdown(); } catch (Exception ignored) { }
        }
        super.onDestroy();
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        try {
            if (PhoneControl.isCallNotification(sbn)) {
                PhoneControl.clearRinging();
            }
        } catch (Exception ignored) { }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn == null) return;
            // v4.3: incoming call announce — only while background
            // listening ("Hey Nova") is active, so Md can answer by
            // voice. Never auto-answers; he must say "কল ধরো".
            if (PhoneControl.isCallNotification(sbn)) {
                String caller = PhoneControl.callerFromNotification(sbn);
                PhoneControl.noteRinging(caller);
                long now = System.currentTimeMillis();
                if (WakeWordService.isRunning()
                        && now - lastCallAt > 20000 && tts != null) {
                    lastCallAt = now;
                    tts.speak("কল আসছে"
                                    + (caller.isEmpty() ? "" : ": " + caller)
                                    + "। ধরতে বলো: Hey Nova, কল ধরো। "
                                    + "কেটে দিতে বলো: কল কেটে দাও।",
                            TextToSpeech.QUEUE_FLUSH, null, "nova_call");
                }
                return;
            }
            if (!isEnabled(this)) return;
            String say = MessageAssistant.capture(this, sbn);
            if (say == null || say.isEmpty()) return;
            long now = System.currentTimeMillis();
            if (say.equals(lastSay) && now - lastAt < 15000) return;
            lastSay = say;
            lastAt = now;
            if (tts != null) {
                tts.speak(say, TextToSpeech.QUEUE_FLUSH, null, "nova_msg");
            }
        } catch (Exception ignored) { }
    }
}
