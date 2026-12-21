package com.nova.ai;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

/** Schedules reminder alarms + the notification channel. */
public class Reminders {

    public static final String CHANNEL_ID = "nova_reminders";

    public static void ensureChannel(Context ctx) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID, "NOVA Reminders", NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("NOVA AI reminder notifications");
                nm.createNotificationChannel(ch);
            }
        }
    }

    private static PendingIntent pending(Context ctx, long id, String text) {
        Intent i = new Intent(ctx, ReminderReceiver.class);
        i.putExtra("id", id);
        i.putExtra("text", text);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(ctx, (int) (id & 0x7fffffff), i, flags);
    }

    public static void schedule(Context ctx, long id, String text, long when) {
        if (when <= System.currentTimeMillis()) return;
        ensureChannel(ctx);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = pending(ctx, id, text);
        try {
            boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
            if (exact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
            } else {
                // No exact-alarm permission: still fire, may be a few minutes late.
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
            }
        } catch (Exception e) {
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi); }
            catch (Exception ignored) { }
        }
    }

    public static void cancel(Context ctx, long id) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(pending(ctx, id, ""));
    }

    /** Re-arm every future reminder (after boot or import). */
    public static void rescheduleAll(Context ctx) {
        JSONArray arr = Store.list(ctx, Store.REMINDERS);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) schedule(ctx, o.optLong("id"), o.optString("text"), o.optLong("when"));
        }
    }
}
