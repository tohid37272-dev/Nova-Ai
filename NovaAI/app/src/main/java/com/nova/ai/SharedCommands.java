package com.nova.ai;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v4.2 — one command list for Voice Call and normal voice.
 *
 * Voice Call used to fall through to Gemini for torch / notes /
 * reminders / weather etc. Now it routes through here (plus
 * AppControl + DeviceControl), the same commands normal voice has.
 * Replies go through the caller's Reply callback, so Voice Call
 * speaks them and stays in the call.
 */
public class SharedCommands {

    private static boolean any(String cmd, String... words) {
        for (String w : words) if (cmd.contains(w)) return true;
        return false;
    }

    private static String stripCmd(String raw, String... prefixes) {
        String out = raw.trim();
        String low = out.toLowerCase(Locale.ROOT);
        for (String pre : prefixes) {
            int i = low.indexOf(pre);
            if (i >= 0) {
                out = out.substring(i + pre.length()).trim();
                low = out.toLowerCase(Locale.ROOT);
            }
        }
        return out.replaceFirst("^[:\\-–—]\\s*", "").trim();
    }

    private static String bnToEn(String t) {
        String bn = "০১২৩৪৫৬৭৮৯";
        StringBuilder sb = new StringBuilder();
        for (char c : t.toCharArray()) {
            int i = bn.indexOf(c);
            sb.append(i >= 0 ? (char) ('0' + i) : c);
        }
        return sb.toString();
    }

    /** Speech-rate commands shared by both voice modes. */
    public static boolean handleRate(Context ctx, String raw,
                                     AppControl.Reply reply) {
        String cmd = raw.toLowerCase(Locale.ROOT).trim();
        SharedPreferences sp = ctx.getSharedPreferences(
                SettingsActivity.PREFS, Context.MODE_PRIVATE);
        float rate = sp.getFloat(SettingsActivity.KEY_RATE, 1.0f);
        if (any(cmd, "আস্তে বলো", "ধীরে বলো", "আস্তে আস্তে বলো",
                "speak slowly", "slow down")) {
            float next = Math.max(0.5f, rate * 0.85f);
            sp.edit().putFloat(SettingsActivity.KEY_RATE, next).apply();
            reply.reply("ঠিক আছে, এখন থেকে আস্তে বলছি। "
                    + "আরো আস্তে চাইলে আবার বলো: আস্তে বলো");
            return true;
        }
        if (any(cmd, "জোরে বলো", "তাড়াতাড়ি বলো", "দ্রুত বলো",
                "speak faster")) {
            float next = Math.min(1.6f, rate * 1.15f);
            sp.edit().putFloat(SettingsActivity.KEY_RATE, next).apply();
            reply.reply("ঠিক আছে, এখন থেকে একটু তাড়াতাড়ি বলছি।");
            return true;
        }
        if (any(cmd, "স্বাভাবিক গতিতে বলো", "আগের গতিতে বলো",
                "normal speed")) {
            sp.edit().putFloat(SettingsActivity.KEY_RATE, 1.0f).apply();
            reply.reply("ঠিক আছে, স্বাভাবিক গতিতে বলছি।");
            return true;
        }
        return false;
    }

    /**
     * v4.3 phone commands (call/SMS/notifications/DND/brightness).
     * MainActivity calls this directly (its own richer handlers for
     * notes/weather/etc. stay), Voice Call reaches it through
     * handle() below, and background "Hey Nova" opens MainActivity —
     * so all three flows share the same phone commands.
     */
    public static boolean handlePhone(Context ctx, String raw,
                                      AppControl.Reply reply) {
        return PhoneControl.handle(ctx, raw, reply);
    }

    /** Returns true if this was a shared command. */
    public static boolean handle(Context ctx, String raw,
                                 AppControl.Reply reply) {
        String cmd = raw.toLowerCase(Locale.ROOT).trim();

        // v5.0: always-on commands (সবসময় শুনো চালু করো / শোনা
        // বন্ধ করো / তুমি কি শুনছো) on every voice surface.
        if (AlwaysOn.handleCommand(ctx, raw, reply)) return true;
        // v4.5: "setup ঠিক আছে কিনা বলো"
        if (SetupCheck.handle(ctx, raw, reply)) return true;
        if (handlePhone(ctx, raw, reply)) return true;
        // v4.8: কণ্ঠ স্টুডিও voice commands
        if (VoiceStudio.handle(ctx, raw, reply)) return true;
        // v4.7: AI Video Generator voice command
        if (VideoGen.handle(ctx, raw, reply)) return true;
        // v4.4: smart music/YouTube + lists/timer/news/navigation
        if (MusicControl.handle(ctx, raw, reply)) return true;
        if (PowerCommands.handle(ctx, raw, reply)) return true;
        if (DeviceControl.handle(ctx, raw, reply)) return true;
        if (PowerCommands.handleStatus(ctx, raw, reply)) return true;
        if (handleRate(ctx, raw, reply)) return true;
        if (handleExtra(ctx, raw, cmd, reply)) return true;

        // --- briefing / time / date / battery ---
        if (any(cmd, "ব্রিফিং", "briefing")) {
            reply.reply(briefingText(ctx));
            return true;
        }
        if (any(cmd, "সময় কত", "কয়টা বাজে", "what time")) {
            reply.reply("এখন সময় " + new SimpleDateFormat(
                    "hh:mm a", Locale.US).format(new Date()));
            return true;
        }
        if (any(cmd, "তারিখ কত", "আজ কত তারিখ", "what date")) {
            reply.reply("আজ " + new SimpleDateFormat(
                    "dd MMMM yyyy, EEEE",
                    new Locale("bn", "BD")).format(new Date()));
            return true;
        }
        if (any(cmd, "ব্যাটারি কত", "battery কত", "চার্জ কত", "ব্যাটারি দেখো")) {
            int level = batteryLevel(ctx);
            reply.reply(level >= 0
                    ? "ব্যাটারিতে এখন " + level + "% চার্জ আছে।"
                    : "ব্যাটারির তথ্য পেলাম না।");
            return true;
        }

        // --- memory ---
        if (any(cmd, "কি মনে আছে", "কী মনে আছে", "মেমোরি দেখাও",
                "what do you remember")) {
            List<String> mem = Store.memoryTexts(ctx);
            if (mem.isEmpty()) {
                reply.reply("এখনো কিছু মনে রাখিনি। বলো: মনে রাখো ...");
            } else {
                StringBuilder sb = new StringBuilder("যা যা মনে রেখেছি: ");
                for (int i = 0; i < mem.size(); i++) {
                    sb.append(i + 1).append(". ")
                            .append(mem.get(i)).append(" ");
                }
                reply.reply(sb.toString().trim());
            }
            return true;
        }
        if (any(cmd, "মনে রাখো", "মনে রেখো", "remember")) {
            String fact = stripCmd(raw, "মনে রাখো", "মনে রেখো",
                    "remember that", "remember");
            if (fact.isEmpty()) {
                reply.reply("কী মনে রাখব? বলো: মনে রাখো ...");
                return true;
            }
            Store.add(ctx, Store.MEMORIES, fact, 0);
            reply.reply("মনে রাখলাম: " + fact);
            return true;
        }

        // --- reminders (before notes: "মনে করিয়ে দিও") ---
        if (any(cmd, "মনে করিয়ে দিও", "মনে করিয়ে দিও", "remind me",
                "reminder দাও", "রিমাইন্ডার")) {
            setReminder(ctx, raw, cmd, reply);
            return true;
        }

        // --- notes ---
        if (any(cmd, "নোট লেখো", "নোট করো", "note লেখো",
                "take a note", "write a note")) {
            String note = stripCmd(raw, "নোট লেখো", "নোট করো",
                    "note লেখো", "take a note", "write a note");
            if (note.isEmpty()) {
                reply.reply("কী নোট লিখব? বলো: নোট লেখো ...");
                return true;
            }
            Store.add(ctx, Store.NOTES, note, 0);
            reply.reply("নোট সেভ হলো: " + note);
            return true;
        }
        if (any(cmd, "নোটগুলো পড়ো", "নোট পড়ো", "আমার নোট",
                "নোট দেখাও", "my notes")) {
            JSONArray arr = Store.list(ctx, Store.NOTES);
            if (arr.length() == 0) {
                reply.reply("কোনো নোট নেই। বলো: নোট লেখো ...");
                return true;
            }
            StringBuilder sb = new StringBuilder("তোমার নোট: ");
            int from = Math.max(0, arr.length() - 5);
            for (int i = from; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) {
                    sb.append(i - from + 1).append(". ")
                            .append(o.optString("text")).append(" ");
                }
            }
            reply.reply(sb.toString().trim());
            return true;
        }

        // --- tasks ---
        if (any(cmd, "কাজ যোগ করো", "টাস্ক যোগ", "task যোগ",
                "add task", "কাজের লিস্টে")) {
            String task = stripCmd(raw, "কাজ যোগ করো",
                    "টাস্ক যোগ করো", "task যোগ করো", "add task",
                    "কাজের লিস্টে যোগ করো", "কাজের লিস্টে");
            if (task.isEmpty()) {
                reply.reply("কী কাজ যোগ করব? বলো: কাজ যোগ করো ...");
                return true;
            }
            Store.add(ctx, Store.TASKS, task, 0);
            reply.reply("কাজ যোগ হলো: " + task);
            return true;
        }
        if (any(cmd, "কাজের লিস্ট", "আমার কাজ", "কি কি কাজ",
                "কী কী কাজ", "my tasks")) {
            JSONArray arr = Store.list(ctx, Store.TASKS);
            StringBuilder sb = new StringBuilder();
            int n = 0;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && !o.optBoolean("done")) {
                    n++;
                    if (n <= 5) {
                        sb.append(n).append(". ")
                                .append(o.optString("text")).append(" ");
                    }
                }
            }
            reply.reply(n == 0 ? "কোনো কাজ বাকি নেই।"
                    : "বাকি কাজ " + n + "টা: " + sb.toString().trim());
            return true;
        }

        // --- prayer / expenses ---
        if (any(cmd, "নামাজের সময়", "নামাজ কয়টায়", "নামাজ কখন",
                "prayer time", "নামাজের ওয়াক্ত", "ওয়াক্ত কখন")) {
            reply.reply(PrayerTimes.summary(ctx));
            return true;
        }
        if (any(cmd, "এই মাসের খরচ", "খরচ কত", "খরচ দেখাও",
                "মোট খরচ", "expense summary")) {
            reply.reply(Expenses.summary(ctx));
            return true;
        }
        if (any(cmd, "খরচ", "expense", "spent")
                && cmd.matches(".*[0-9০-৯].*")) {
            JSONObject o = Expenses.parseAndAdd(ctx, raw);
            if (o != null) {
                reply.reply("খরচ সেভ হলো: "
                        + Expenses.fmt(o.optDouble("amount"))
                        + " টাকা — " + o.optString("category")
                        + "। " + Expenses.summary(ctx));
            } else {
                reply.reply("খরচটা বুঝলাম না। বলো যেমন: খরচ ৫০০ বাজার");
            }
            return true;
        }

        // --- weather (async, reply when ready) ---
        if (any(cmd, "আবহাওয়া কেমন", "আবহাওয়া কেমন", "আবহাওয়া কী",
                "আবহাওয়া বলো", "weather কেমন", "আজকের আবহাওয়া")) {
            weather(ctx, cmd, reply);
            return true;
        }
        // v4.4: unmatched multi-step speech -> big-task planner,
        // not plain Gemini chat. Simple questions fall through.
        if (PowerCommands.handleComplex(ctx, raw, reply)) return true;
        return false;
    }

    /** Commands Voice Call previously missed: forget/translate/calc/email/clipboard/open app. */
    private static boolean handleExtra(Context ctx, String raw, String cmd,
                                       AppControl.Reply reply) {
        if (any(cmd, "ভুলে যাও", "forget")) {
            String what = stripCmd(raw, "ভুলে যাও", "forget that", "forget");
            if (what.isEmpty()) { reply.reply("কী ভুলে যাব? বলো: ভুলে যাও ..."); return true; }
            JSONArray arr = Store.list(ctx, Store.MEMORIES);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && o.optString("text").toLowerCase(Locale.ROOT)
                        .contains(what.toLowerCase(Locale.ROOT))) {
                    Store.removeById(ctx, Store.MEMORIES, o.optLong("id"));
                    reply.reply("ভুলে গেলাম: " + o.optString("text"));
                    return true;
                }
            }
            reply.reply("ওই কথাটা মনে রাখা নেই।");
            return true;
        }
        if (cmd.contains("হিসাব") || cmd.matches(".*[0-9০-৯].*[+\\-*/x×÷].*")) {
            String expr = raw.replaceAll("(?i)হিসাব করো|হিসাব|calculate|কত হয়|কত", " ").trim();
            try {
                double v = Calc.eval(expr);
                reply.reply("🧮 " + expr + " = " + Calc.pretty(v)); return true;
            } catch (Exception ignored) { }
        }
        if (any(cmd, "clipboard পড়ো", "কপি করা লেখা পড়ো", "clipboard বলো")) {
            try {
                android.content.ClipboardManager cm = (android.content.ClipboardManager)
                        ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                CharSequence t = cm != null && cm.hasPrimaryClip()
                        && cm.getPrimaryClip().getItemCount() > 0
                        ? cm.getPrimaryClip().getItemAt(0).coerceToText(ctx) : null;
                if (t == null || t.toString().trim().isEmpty()) reply.reply("Clipboard খালি।");
                else if (MessageAssistant.isSensitive("clipboard", t.toString()))
                    reply.reply("Clipboard-এর লেখাটা গোপন মনে হচ্ছে, পড়ছি না।");
                else reply.reply("📋 Clipboard: " + t.toString().trim());
            } catch (Exception e) { reply.reply("Clipboard পড়তে পারলাম না।"); }
            return true;
        }
        if (any(cmd, "email খোলো", "ইমেইল খোলো", "gmail খোলো")) {
            return openPackage(ctx, "com.google.android.gm", "Gmail", reply);
        }
        // Generic "<app> খোলো/open" with exact label/token match only.
        if ((cmd.contains("খোলো") || cmd.contains("খুলো") || cmd.contains(" open")
                || cmd.startsWith("open ")) && !cmd.contains("না")
                && !cmd.contains("?") && !IntentGuard.isYouTuberStatement(raw)) {
            String name = raw.replaceAll("(?i)খোলো|খুলো|open|অ্যাপ|app|করো|please", " ")
                    .replaceAll("\\s+", " ").trim();
            if (name.length() >= 2) return openAppByName(ctx, name, reply);
        }
        return false;
    }

    private static boolean openPackage(Context ctx, String pkg, String label,
                                       AppControl.Reply reply) {
        try {
            Intent i = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) { reply.reply(label + " অ্যাপটা পেলাম না।"); return true; }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            reply.reply(label + " খুললাম।");
        } catch (Exception e) { reply.reply(label + " খুলতে পারলাম না।"); }
        return true;
    }

    public static boolean openAppByName(Context ctx, String name,
                                        AppControl.Reply reply) {
        String want = VoiceSafety.normalize(name);
        try {
            Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            java.util.List<android.content.pm.ResolveInfo> apps =
                    ctx.getPackageManager().queryIntentActivities(main, 0);
            android.content.pm.ResolveInfo exact = null, token = null;
            for (android.content.pm.ResolveInfo ri : apps) {
                String label = String.valueOf(ri.loadLabel(ctx.getPackageManager()));
                String norm = VoiceSafety.normalize(label);
                if (norm.equals(want)) { exact = ri; break; }
                if (token == null && (" " + norm + " ").contains(" " + want + " ")) token = ri;
            }
            android.content.pm.ResolveInfo pick = exact != null ? exact : token;
            if (pick == null) {
                reply.reply("'" + name + "' নামে অ্যাপ পেলাম না। ঠিক নামটা বলো।");
                return true;
            }
            Intent i = ctx.getPackageManager()
                    .getLaunchIntentForPackage(pick.activityInfo.packageName);
            if (i == null) { reply.reply("অ্যাপটা খুলতে পারলাম না।"); return true; }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            reply.reply(String.valueOf(pick.loadLabel(ctx.getPackageManager())) + " খুললাম।");
        } catch (Exception e) { reply.reply("অ্যাপ খুলতে পারলাম না।"); }
        return true;
    }

    private static int batteryLevel(Context ctx) {
        Intent battery = ctx.registerReceiver(null,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery == null) return -1;
        int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        return level >= 0 && scale > 0 ? Math.round(level * 100f / scale) : -1;
    }

    public static String briefingText(Context ctx) {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        String part = hour < 12 ? "সুপ্রভাত" : hour < 17 ? "শুভ দুপুর"
                : hour < 20 ? "শুভ বিকেল" : "শুভ রাত";
        StringBuilder sb = new StringBuilder();
        sb.append(part).append("! আজ ")
                .append(new SimpleDateFormat("EEEE, dd MMMM",
                        new Locale("bn", "BD")).format(new Date()))
                .append(", এখন ")
                .append(new SimpleDateFormat("hh:mm a", Locale.US)
                        .format(new Date())).append("। ");
        int bat = batteryLevel(ctx);
        if (bat >= 0) sb.append("ব্যাটারি ").append(bat).append("%। ");
        int pending = Store.pendingTasks(ctx);
        sb.append(pending > 0
                ? "বাকি কাজ " + pending + "টা। "
                : "কোনো কাজ বাকি নেই। ");
        JSONObject next = Store.nextReminder(ctx);
        if (next != null) {
            sb.append("পরের reminder: ").append(next.optString("text"))
                    .append(", ").append(new SimpleDateFormat(
                            "hh:mm a", Locale.US)
                            .format(new Date(next.optLong("when"))))
                    .append("।");
        } else {
            sb.append("কোনো reminder নেই।");
        }
        return sb.toString();
    }

    private static void weather(Context ctx, String cmd,
                                AppControl.Reply replyIn) {
        AppControl.Reply reply = t -> new Handler(Looper.getMainLooper())
                .post(() -> replyIn.reply(t));
        String city = cmd.replace("আবহাওয়া", "").replace("আবহাওয়া", "")
                .replace("weather", "").replace("কেমন", "")
                .replace("আজকের", "").replace("এখন", "")
                .replace("বলো", "").replace("জানাও", "")
                .replace(" কি ", " ").replace("?", "").trim();
        city = city.replaceAll("^(এর|তে|র)\\s+", "")
                .replaceAll("\\s+(এর|তে|র)$", "").trim();
        final String c = city;
        new Thread(() -> {
            try {
                Weather.Place p;
                String note = "";
                if (c.length() >= 2 && !c.equals("আজ")) {
                    p = Weather.searchCity(c);
                    if (p == null) {
                        reply.reply("'" + c + "' জায়গাটা খুঁজে পেলাম না। "
                                + "ইংরেজিতে শহরের নাম বলো, যেমন: "
                                + "Dhaka weather");
                        return;
                    }
                } else {
                    p = Weather.dhaka();
                    note = " (ঢাকার আবহাওয়া দেখালাম)";
                }
                reply.reply(Weather.forecastText(p) + note);
            } catch (Exception e) {
                reply.reply("আবহাওয়া আনতে পারলাম না — ইন্টারনেট দেখো।");
            }
        }).start();
    }

    /** Same time parsing as normal voice: "১০ মিনিট পরে", "সকাল ৯টা". */
    private static void setReminder(Context ctx, String raw, String cmd,
                                    AppControl.Reply reply) {
        String text = stripCmd(raw, "মনে করিয়ে দিও", "মনে করিয়ে দিও",
                "remind me to", "remind me", "reminder দাও",
                "রিমাইন্ডার দাও", "রিমাইন্ডার");
        String en = bnToEn(cmd);
        long when = -1;
        Matcher rel = Pattern.compile(
                "(\\d{1,7})\\s*(মিনিট|minute|min|ঘণ্টা|ঘন্টা|hour|সেকেন্ড|second)")
                .matcher(en);
        if (rel.find()) {
            long nLong = Long.parseLong(rel.group(1));
            if (nLong <= 0 || nLong > 525600) { reply.reply("Reminder-এর সময়টা ঠিক বুঝলাম না।"); return; }
            int n = (int) nLong;
            String unit = rel.group(2);
            long mult = unit.contains("ঘ") || unit.contains("hour")
                    ? 3600000L
                    : unit.contains("সেকেন্ড") || unit.contains("second")
                            ? 1000L : 60000L;
            when = System.currentTimeMillis() + n * mult;
        } else {
            Matcher clock = Pattern.compile(
                    "(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm)?").matcher(en);
            boolean hasClockHint = en.contains("টা") || en.contains("am")
                    || en.contains("pm") || en.contains(":")
                    || any(en, "সকাল", "দুপুর", "বিকেল", "সন্ধ্যা", "রাত");
            if (hasClockHint && clock.find()) {
                int hh = Integer.parseInt(clock.group(1));
                int mm = clock.group(2) != null
                        ? Integer.parseInt(clock.group(2)) : 0;
                String ap = clock.group(3);
                if ("pm".equals(ap) && hh < 12) hh += 12;
                if ("am".equals(ap) && hh == 12) hh = 0;
                if (ap == null
                        && any(en, "দুপুর", "বিকেল", "সন্ধ্যা", "রাত")
                        && hh < 12) {
                    hh += 12;
                }
                Calendar cal = Calendar.getInstance();
                cal.set(Calendar.HOUR_OF_DAY, hh % 24);
                cal.set(Calendar.MINUTE, Math.max(0, Math.min(59, mm)));
                cal.set(Calendar.SECOND, 0);
                if (any(en, "কালকে", "আগামীকাল", "tomorrow")
                        || cal.getTimeInMillis()
                                <= System.currentTimeMillis()) {
                    cal.add(Calendar.DAY_OF_MONTH, 1);
                }
                when = cal.getTimeInMillis();
            }
        }
        if (when < 0) when = System.currentTimeMillis() + 3600000L;
        text = text.replaceAll(
                        "([0-9]+|[০-৯]+)\\s*(মিনিট|ঘণ্টা|ঘন্টা|সেকেন্ড)\\s*পরে",
                        "")
                .replaceAll("(সকাল|দুপুর|বিকেল|সন্ধ্যা|রাত)\\s*"
                        + "([0-9]+|[০-৯]+)([:.][0-9০-৯]+)?\\s*টা(য়|য়)?", "")
                .replaceAll("কালকে|আগামীকাল", "")
                .trim();
        if (text.isEmpty()) text = "Reminder";
        JSONObject item = Store.add(ctx, Store.REMINDERS, text, when);
        Reminders.schedule(ctx, item.optLong("id"), text, when);
        reply.reply("ঠিক আছে! " + new SimpleDateFormat(
                "dd MMM, hh:mm a", Locale.US).format(new Date(when))
                + " সময় মনে করিয়ে দেব: " + text);
    }
}
