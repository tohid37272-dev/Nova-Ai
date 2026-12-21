package com.nova.ai;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;

/**
 * v3.2 time-based routines/triggers, stored locally in Store.ROUTINES.
 * Item: {id, text(label), hour, minute, action, payload, enabled}
 * action: briefing | speak | open | reminder. Repeats daily.
 */
public class Routines {

    private static PendingIntent pending(Context ctx, JSONObject o) {
        Intent i = new Intent(ctx, RoutineReceiver.class);
        i.putExtra("id", o.optLong("id"));
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(ctx,
                900000 + (int) (o.optLong("id") & 0x3ffff), i, flags);
    }

    public static long nextTime(int hour, int minute) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, hour);
        cal.set(Calendar.MINUTE, minute);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        if (cal.getTimeInMillis() <= System.currentTimeMillis()) {
            cal.add(Calendar.DAY_OF_MONTH, 1);
        }
        return cal.getTimeInMillis();
    }

    public static void schedule(Context ctx, JSONObject o) {
        if (!o.optBoolean("enabled", true)) return;
        long when = nextTime(o.optInt("hour", 7), o.optInt("minute", 0));
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = pending(ctx, o);
        try {
            boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
        } catch (Exception e) {
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi); }
            catch (Exception ignored) { }
        }
    }

    public static void cancel(Context ctx, JSONObject o) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(pending(ctx, o));
    }

    public static void rescheduleAll(Context ctx) {
        JSONArray arr = Store.list(ctx, Store.ROUTINES);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) schedule(ctx, o);
        }
    }

    public static JSONObject add(Context ctx, String label, int hour, int minute,
                                 String action, String payload) {
        JSONArray arr = Store.list(ctx, Store.ROUTINES);
        JSONObject o = new JSONObject();
        try {
            o.put("id", System.currentTimeMillis());
            o.put("text", label);
            o.put("hour", hour);
            o.put("minute", minute);
            o.put("action", action);
            o.put("payload", payload == null ? "" : payload);
            o.put("enabled", true);
            o.put("ts", System.currentTimeMillis());
            o.put("done", false);
            o.put("when", nextTime(hour, minute));
        } catch (Exception ignored) { }
        arr.put(o);
        Store.save(ctx, Store.ROUTINES, arr);
        schedule(ctx, o);
        return o;
    }

    public static JSONObject findById(Context ctx, long id) {
        JSONArray arr = Store.list(ctx, Store.ROUTINES);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && o.optLong("id") == id) return o;
        }
        return null;
    }

    public static String actionLabel(String action) {
        if ("speak".equals(action)) return "🔊 কথা বলবে";
        if ("open".equals(action)) return "📱 অ্যাপ খুলবে";
        if ("reminder".equals(action)) return "⏰ Reminder";
        return "☀️ Daily briefing";
    }
}
