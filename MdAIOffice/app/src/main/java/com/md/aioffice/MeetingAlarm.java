package com.md.aioffice;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Day-end meeting alarm: exact when allowed, inexact otherwise. */
public final class MeetingAlarm {

    private static final int REQUEST_CODE = 7201;

    private MeetingAlarm() {}

    public static boolean canExact(Context ctx) {
        if (Build.VERSION.SDK_INT < 31) return true;
        try {
            AlarmManager am = (AlarmManager)
                    ctx.getSystemService(Context.ALARM_SERVICE);
            return am != null && am.canScheduleExactAlarms();
        } catch (Exception e) {
            return false;
        }
    }

    public static void schedule(Context ctx) {
        try {
            if (!Store.meetingEnabled(ctx)) {
                cancel(ctx);
                return;
            }
            AlarmManager am = (AlarmManager)
                    ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            long trigger = Social.nextAlarmMillis(
                    System.currentTimeMillis(),
                    Store.meetingHour(ctx), Store.meetingMinute(ctx));
            PendingIntent pi = pendingIntent(ctx);
            if (canExact(ctx)) {
                try {
                    am.setExactAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP, trigger, pi);
                    return;
                } catch (SecurityException ignored) {
                    // permission revoked between check and set: fall through
                }
            }
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi);
        } catch (Exception ignored) {}
    }

    public static void cancel(Context ctx) {
        try {
            AlarmManager am = (AlarmManager)
                    ctx.getSystemService(Context.ALARM_SERVICE);
            if (am != null) am.cancel(pendingIntent(ctx));
        } catch (Exception ignored) {}
    }

    private static PendingIntent pendingIntent(Context ctx) {
        Intent i = new Intent(ctx, DayEndReceiver.class);
        return PendingIntent.getBroadcast(ctx, REQUEST_CODE, i,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
    }
}
