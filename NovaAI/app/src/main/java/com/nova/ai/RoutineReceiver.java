package com.nova.ai;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.speech.tts.TextToSpeech;

import org.json.JSONObject;

import java.util.List;
import java.util.Locale;

/**
 * v3.2: fires a daily routine — briefing / speak text / open app / reminder.
 * Always posts a notification; speak also tries phone TTS right away.
 * Opening another app from background is restricted by Android, so the
 * notification tap opens it (honest limit, noted in FEATURES).
 */
public class RoutineReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context ctx, Intent intent) {
        long id = intent.getLongExtra("id", 0);
        JSONObject o = Routines.findById(ctx, id);
        if (o == null) return;
        // Re-arm for tomorrow first.
        Routines.schedule(ctx, o);

        String action = o.optString("action", "briefing");
        String payload = o.optString("payload", "");
        String label = o.optString("text", "Routine");

        String title;
        String body;
        Intent tap = new Intent(ctx, MainActivity.class);
        tap.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);

        if ("speak".equals(action)) {
            title = "🔊 NOVA Routine";
            body = payload.isEmpty() ? label : payload;
            tap.putExtra("routine_text", body);
            speakNow(ctx, body);
        } else if ("open".equals(action)) {
            title = "📱 NOVA Routine";
            body = payload + " খুলতে চাপ দাও";
            Intent launch = launchIntentFor(ctx, payload);
            if (launch != null) tap = launch;
        } else if ("reminder".equals(action)) {
            title = "⏰ NOVA Routine Reminder";
            body = payload.isEmpty() ? label : payload;
            tap.putExtra("routine_text", body);
        } else {
            title = "☀️ NOVA Daily Briefing";
            body = "আজকের briefing শুনতে চাপ দাও";
            tap.putExtra("nova_action", "briefing");
        }

        Reminders.ensureChannel(ctx);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(ctx,
                910000 + (int) (id & 0x3ffff), tap, flags);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, Reminders.CHANNEL_ID)
                : new Notification.Builder(ctx);
        b.setSmallIcon(R.drawable.nova_icon)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setContentIntent(pi);
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_HIGH);
        NotificationManager nm = (NotificationManager)
                ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(910000 + (int) (id & 0x3ffff), b.build());
    }

    private Intent launchIntentFor(Context ctx, String name) {
        if (name == null || name.isEmpty()) return null;
        PackageManager pm = ctx.getPackageManager();
        Intent direct = pm.getLaunchIntentForPackage(name);
        if (direct != null) return direct;
        String want = name.toLowerCase(Locale.ROOT);
        List<ApplicationInfo> apps = pm.getInstalledApplications(PackageManager.GET_META_DATA);
        for (ApplicationInfo app : apps) {
            String label = pm.getApplicationLabel(app).toString().toLowerCase(Locale.ROOT);
            if (label.contains(want) || want.contains(label)) {
                Intent i = pm.getLaunchIntentForPackage(app.packageName);
                if (i != null) return i;
            }
        }
        return null;
    }

    private void speakNow(Context ctx, String text) {
        final PendingResult pending = goAsync();
        try {
            final TextToSpeech[] holder = new TextToSpeech[1];
            holder[0] = new TextToSpeech(ctx.getApplicationContext(), status -> {
                if (status == TextToSpeech.SUCCESS && holder[0] != null) {
                    int r = holder[0].setLanguage(new Locale("bn", "BD"));
                    if (r == TextToSpeech.LANG_MISSING_DATA
                            || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                        holder[0].setLanguage(Locale.US);
                    }
                    holder[0].speak(text, TextToSpeech.QUEUE_FLUSH, null, "routine");
                    // Give it time to speak, then release.
                    new android.os.Handler(android.os.Looper.getMainLooper())
                            .postDelayed(() -> {
                                try { holder[0].stop(); holder[0].shutdown(); }
                                catch (Exception ignored) { }
                                pending.finish();
                            }, 12000);
                } else {
                    pending.finish();
                }
            });
        } catch (Exception e) {
            pending.finish();
        }
    }
}
