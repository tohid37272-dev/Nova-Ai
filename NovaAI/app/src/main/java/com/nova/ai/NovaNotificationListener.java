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
        if (tts != null) {
            try { tts.stop(); tts.shutdown(); } catch (Exception ignored) { }
        }
        super.onDestroy();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (!isEnabled(this) || sbn == null) return;
            String say = MessageAssistant.capture(this, sbn);
            if (say == null || say.isEmpty()) return;
            long now = System.currentTimeMillis();
            if (say.equals(lastSay) && now - lastAt < 15000) return;
            lastSay = say;
            lastAt = now;
            if (tts != null) {
                tts.speak(say, TextToSpeech.QUEUE_ADD, null, "nova_msg");
            }
        } catch (Exception ignored) { }
    }
}
