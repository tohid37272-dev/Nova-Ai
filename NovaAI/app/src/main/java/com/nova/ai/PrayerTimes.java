package com.nova.ai;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;

import java.util.Calendar;

/**
 * v3.3 prayer times, calculated on the phone (solar math, MWL angles:
 * Fajr 18°, Isha 17°). No internet, no key. Uses coarse location when
 * available, otherwise Dhaka. Note: Asr here uses shadow factor 1
 * (Shafi'i); Hanafi Asr in local calendars may be later.
 */
public class PrayerTimes {

    public static final String[] NAMES = {"ফজর", "সূর্যোদয়", "যোহর", "আসর", "মাগরিব", "এশা"};
    public static final double DHAKA_LAT = 23.8103, DHAKA_LNG = 90.4125;

    /** Returns 6 times (millis) for today: Fajr, Sunrise, Dhuhr, Asr, Maghrib, Isha. */
    public static long[] today(Context ctx) {
        double[] ll = location(ctx);
        return compute(Calendar.getInstance(), ll[0], ll[1],
                Calendar.getInstance().getTimeZone().getOffset(System.currentTimeMillis()) / 3600000.0);
    }

    public static double[] location(Context ctx) {
        try {
            LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            if (lm != null && ctx.checkSelfPermission(
                    android.Manifest.permission.ACCESS_COARSE_LOCATION)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Location best = null;
                for (String p : lm.getProviders(true)) {
                    try {
                        Location l = lm.getLastKnownLocation(p);
                        if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
                    } catch (Exception ignored) { }
                }
                if (best != null && System.currentTimeMillis() - best.getTime() < 7L*24*3600000) return new double[]{best.getLatitude(), best.getLongitude()};
            }
        } catch (Exception ignored) { }
        return new double[]{DHAKA_LAT, DHAKA_LNG};
    }

    static long[] compute(Calendar cal, double lat, double lng, double tzHours) {
        int year = cal.get(Calendar.YEAR), month = cal.get(Calendar.MONTH) + 1,
                day = cal.get(Calendar.DAY_OF_MONTH);
        double jd = julian(year, month, day) - lng / (15.0 * 24.0);
        double[] t = {5, 6, 12, 13, 18, 18};
        for (int iter = 0; iter < 2; iter++) {
            t[0] = sunAngle(jd, 18.0, t[0] / 24.0, lat, true);          // Fajr
            t[1] = sunAngle(jd, 0.833, t[1] / 24.0, lat, true);         // Sunrise
            t[2] = midDay(jd, t[2] / 24.0);                             // Dhuhr
            t[3] = asrTime(jd, 1.0, t[3] / 24.0, lat);                  // Asr (factor 1)
            t[4] = sunAngle(jd, 0.833, t[4] / 24.0, lat, false);        // Maghrib
            t[5] = sunAngle(jd, 17.0, t[5] / 24.0, lat, false);         // Isha
        }
        long[] out = new long[6];
        for (int i = 0; i < 6; i++) {
            double hours = t[i] + tzHours - lng / 15.0;
            Calendar c = (Calendar) cal.clone();
            c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0);
            c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
            out[i] = c.getTimeInMillis() + Math.round(hours * 3600000.0);
        }
        out[2] += 60000; // Dhuhr safety minute
        return out;
    }

    private static double julian(int y, int m, int d) {
        if (m <= 2) { y -= 1; m += 12; }
        double a = Math.floor(y / 100.0);
        double b = 2 - a + Math.floor(a / 4.0);
        return Math.floor(365.25 * (y + 4716)) + Math.floor(30.6001 * (m + 1)) + d + b - 1524.5;
    }

    private static double fixAngle(double a) { a = a % 360.0; return a < 0 ? a + 360.0 : a; }
    private static double fixHour(double h) { h = h % 24.0; return h < 0 ? h + 24.0 : h; }
    private static double dtr(double d) { return d * Math.PI / 180.0; }
    private static double rtd(double r) { return r * 180.0 / Math.PI; }

    /** Sun declination + equation of time for julian date. */
    private static double[] sunPos(double jd) {
        double d = jd - 2451545.0;
        double g = fixAngle(357.529 + 0.98560028 * d);
        double q = fixAngle(280.459 + 0.98564736 * d);
        double l = fixAngle(q + 1.915 * Math.sin(dtr(g)) + 0.020 * Math.sin(dtr(2 * g)));
        double e = 23.439 - 0.00000036 * d;
        double ra = fixHour(rtd(Math.atan2(Math.cos(dtr(e)) * Math.sin(dtr(l)),
                Math.cos(dtr(l)))) / 15.0);
        double decl = rtd(Math.asin(Math.sin(dtr(e)) * Math.sin(dtr(l))));
        double eqt = q / 15.0 - ra;
        return new double[]{decl, eqt};
    }

    private static double midDay(double jd, double t) {
        return fixHour(12.0 - sunPos(jd + t)[1]);
    }

    private static double sunAngle(double jd, double angle, double t, double lat, boolean morning) {
        double decl = sunPos(jd + t)[0];
        double noon = midDay(jd, t);
        double cosH = (-Math.sin(dtr(angle)) - Math.sin(dtr(decl)) * Math.sin(dtr(lat)))
                / (Math.cos(dtr(decl)) * Math.cos(dtr(lat)));
        cosH = Math.max(-1, Math.min(1, cosH));
        double h = rtd(Math.acos(cosH)) / 15.0;
        return morning ? noon - h : noon + h;
    }

    private static double asrTime(double jd, double factor, double t, double lat) {
        double decl = sunPos(jd + t)[0];
        double angle = -rtd(Math.atan(1.0 / (factor + Math.tan(dtr(Math.abs(lat - decl))))));
        return sunAngle(jd, angle, t, lat, false);
    }

    // ---------- Reminder (10 min before each waqt except sunrise) ----------
    public static boolean reminderOn(Context ctx) {
        return ctx.getSharedPreferences(SettingsActivity.PREFS, Context.MODE_PRIVATE)
                .getBoolean(SettingsActivity.KEY_PRAYER_REMIND, false);
    }

    public static void setReminder(Context ctx, boolean on) {
        SharedPreferences sp = ctx.getSharedPreferences(SettingsActivity.PREFS, Context.MODE_PRIVATE);
        sp.edit().putBoolean(SettingsActivity.KEY_PRAYER_REMIND, on).apply();
        if (on) reschedule(ctx); else cancelAll(ctx);
    }

    public static long[] tomorrow(Context ctx) {
        double[] ll = location(ctx);
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_MONTH, 1);
        return compute(cal, ll[0], ll[1],
                cal.getTimeZone().getOffset(cal.getTimeInMillis()) / 3600000.0);
    }

    public static void reschedule(Context ctx) {
        if (!reminderOn(ctx)) return;
        cancelAll(ctx);
        long[] times = today(ctx);
        long now = System.currentTimeMillis();
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        int[] idx = {0, 2, 3, 4, 5};
        for (int i : idx) {
            long at = times[i] - 10 * 60000L;
            long waqt = times[i];
            if (at <= now) {
                // Arm tomorrow's same waqt (important after Isha -> Fajr).
                waqt = tomorrow(ctx)[i];
                at = waqt - 10 * 60000L;
                if (at <= now) continue;
            }
            PendingIntent pi = pending(ctx, i, NAMES[i], waqt);
            try {
                if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                } else {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                }
            } catch (Exception e) {
                try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); }
                catch (Exception ignored) { }
            }
        }
    }

    private static PendingIntent pending(Context ctx, int i, String name, long waqtAt) {
        Intent intent = new Intent(ctx, PrayerReceiver.class);
        intent.putExtra("name", name);
        intent.putExtra("waqt_at", waqtAt);
        return PendingIntent.getBroadcast(ctx, 7000 + i, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    public static void cancelAll(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        for (int i = 0; i < 6; i++) {
            try { am.cancel(pending(ctx, i, NAMES[i], 0)); } catch (Exception ignored) { }
        }
    }

    public static String summary(Context ctx) {
        long[] t = today(ctx);
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("hh:mm a", java.util.Locale.US);
        long now = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder("🕌 আজকের নামাজের সময়");
        int next = -1;
        for (int i = 0; i < 6; i++) {
            sb.append("\n").append(NAMES[i]).append(": ").append(f.format(new java.util.Date(t[i])));
            if (next < 0 && t[i] > now && i != 1) next = i;
        }
        if (next < 0) {
            long[] tm = tomorrow(ctx);
            sb.append("\n\nপরের ওয়াক্ত: আগামীকাল ফজর (")
                    .append(f.format(new java.util.Date(tm[0]))).append(")");
        }
        if (next >= 0) {
            long mins = (t[next] - now) / 60000;
            sb.append("\n\nপরের ওয়াক্ত: ").append(NAMES[next])
                    .append(" (আর ").append(mins / 60).append(" ঘণ্টা ")
                    .append(mins % 60).append(" মিনিট বাকি)");
        }
        sb.append("\n\n(ফোনেই হিসাব করা — আসর হানাফি তালিকায় কিছুটা পরে হতে পারে।)");
        return sb.toString();
    }
}
