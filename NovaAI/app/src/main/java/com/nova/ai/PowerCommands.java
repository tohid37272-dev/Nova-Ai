package com.nova.ai;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.provider.AlarmClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v4.4 — everyday power by voice (plan v4.4 items that fit safely):
 * voice lists, notes/tasks/reminders read aloud, timer + alarm
 * dismiss/snooze, navigation, today's news, and routing unmatched
 * multi-step speech ("X করে তারপর Y") to the big-task planner
 * instead of plain Gemini chat.
 *
 * Deferred honestly: voice-note record+transcribe (mic conflicts
 * with continuous listening — needs its own careful version).
 * Camera photo already exists ("ছবি তোলো" via AppControl).
 * Delete always asks first; negation cancels (VoiceSafety).
 */
public class PowerCommands {

    // Pending delete confirmation: key + index + label.
    private static String pendingDeleteKey = "";
    private static int pendingDeleteIndex = -1;
    private static String pendingDeleteLabel = "";
    private static long pendingDeleteId = -1;
    private static long pendingDeleteAt = 0;
    private static Ringtone findRing;
    private static int savedAlarmVolume = -1;
    private static Handler ringHandler;
    private static Handler ringHandler() { if (ringHandler == null) ringHandler = new Handler(Looper.getMainLooper()); return ringHandler; }

    public static boolean hasPendingDelete() {
        if (pendingDeleteIndex >= 0
                && System.currentTimeMillis() - pendingDeleteAt > 120000) cancelPending();
        return pendingDeleteIndex >= 0;
    }

    public static String batteryStorageText(Context ctx) {
        Intent b = ctx.registerReceiver(null,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int level = -1; boolean charging = false;
        if (b != null) {
            int raw = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            if (raw >= 0 && scale > 0) level = Math.round(raw * 100f / scale);
            int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            charging = st == BatteryManager.BATTERY_STATUS_CHARGING
                    || st == BatteryManager.BATTERY_STATUS_FULL;
        }
        String storage = "";
        try {
            StatFs fs = new StatFs(ctx.getFilesDir().getAbsolutePath());
            double free = fs.getAvailableBytes() / 1073741824.0;
            double total = fs.getTotalBytes() / 1073741824.0;
            storage = String.format(Locale.US,
                    " Storage ফাঁকা %.1f GB, মোট %.1f GB।", free, total);
        } catch (Exception ignored) { }
        return (level >= 0 ? "ব্যাটারি " + level + "%"
                + (charging ? ", চার্জ হচ্ছে।" : ", চার্জ হচ্ছে না।")
                : "ব্যাটারির তথ্য পেলাম না।") + storage;
    }

    public static void stopFindRing(Context ctx) {
        if (ringHandler != null) ringHandler.removeCallbacksAndMessages(null);
        try { if (findRing != null) findRing.stop(); } catch (Exception ignored) { }
        findRing = null;
        if (savedAlarmVolume >= 0) {
            try {
                AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                if (am != null) am.setStreamVolume(AudioManager.STREAM_ALARM,
                        savedAlarmVolume, 0);
            } catch (Exception ignored) { }
            savedAlarmVolume = -1;
        }
    }

    public static String startFindRing(Context ctx) {
        stopFindRing(ctx);
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                savedAlarmVolume = am.getStreamVolume(AudioManager.STREAM_ALARM);
                am.setStreamVolume(AudioManager.STREAM_ALARM,
                        am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
            }
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            findRing = RingtoneManager.getRingtone(ctx, uri);
            if (findRing == null) return "দুঃখিত, ring বাজাতে পারলাম না।";
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                findRing.setAudioAttributes(new android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
            }
            findRing.play();
            final Context app = ctx.getApplicationContext();
            ringHandler().postDelayed(() -> stopFindRing(app), 30000);
            return "🔔 ফোন বাজাচ্ছি ৩০ সেকেন্ড। থামাতে বলো: ring বন্ধ করো";
        } catch (Exception e) {
            stopFindRing(ctx);
            return "দুঃখিত, ring বাজাতে পারলাম না।";
        }
    }

    /** v4.6 extra: battery/storage status + find-my-phone ring. */
    public static boolean handleStatus(Context ctx, String raw,
                                       AppControl.Reply reply) {
        if (raw == null) return false;
        String cmd = raw.toLowerCase(Locale.ROOT).trim();
        if (any(cmd, "ring বন্ধ", "বাজানো বন্ধ", "stop ring", "ring থামাও")) {
            stopFindRing(ctx);
            reply.reply("🔕 Ring বন্ধ করলাম।");
            return true;
        }
        if (any(cmd, "ফোন খুঁজে দাও", "আমার ফোন কোথায়", "find my phone",
                "ফোন বাজাও", "ring বাজাও")
                && !cmd.contains("না")) {
            reply.reply(startFindRing(ctx));
            return true;
        }
        if (any(cmd, "ব্যাটারি আর storage", "ব্যাটারি ও storage",
                "storage কত", "স্টোরেজ কত", "জায়গা কত ফাঁকা",
                "storage বলো", "স্টোরেজ বলো", "ফোনের অবস্থা বলো")) {
            reply.reply(batteryStorageText(ctx));
            return true;
        }
        return false;
    }

    /**
     * Phrases PowerCommands owns — AppControl defers these so its
     * open-any-app recipe cannot swallow them.
     */
    public static boolean isPowerIntent(String raw) {
        if (raw == null) return false;
        String cmd = raw.toLowerCase(Locale.ROOT).trim();
        return any(cmd, "আজকের খবর", "খবর বলো", "খবর শোনাও",
                "লিস্টে যোগ", "লিস্টে লেখো", "বাজারের লিস্ট",
                "লিস্ট পড়ো", "লিস্ট বলো", "লিস্ট শোনাও",
                "লিস্ট থেকে", "প্রথমটা শেষ", "প্রথম কাজটা শেষ",
                "নোটগুলো পড়ো", "নোট পড়ো", "নোট শোনাও",
                "শেষ নোটটা মুছে", "শেষ নোট মুছে",
                "কাজের তালিকা", "কাজের লিস্ট পড়ো",
                "কাজের লিস্ট বলো", "কাজগুলো পড়ো",
                "reminder কী কী", "reminder কি কি",
                "রিমাইন্ডার কী কী", "reminder পড়ো", "reminder বলো",
                "timer", "টাইমার", "alarm বন্ধ", "অ্যালার্ম বন্ধ",
                "alarm থামাও", "অ্যালার্ম থামাও", "আরো ঘুমাই",
                "আরও ঘুমাই", "snooze", "রাস্তা দেখাও",
                "নিয়ে চলো", "নিয়ে চলো", "navigate", "directions");
    }

    public static void cancelPending() {
        pendingDeleteKey = "";
        pendingDeleteIndex = -1;
        pendingDeleteLabel = "";
        pendingDeleteId = -1;
        pendingDeleteAt = 0;
    }

    private static boolean any(String cmd, String... words) {
        for (String w : words) if (cmd.contains(w)) return true;
        return false;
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

    /** Bengali/English number words for timer/list positions. */
    public static int parseNumberWord(String cmd) {
        String en = bnToEn(cmd);
        Matcher m = Pattern.compile("\\d{1,6}").matcher(en);
        if (m.find()) {
            try { return Integer.parseInt(m.group()); }
            catch (Exception ignored) { }
        }
        String[][] words = {
            {"এক", "1"}, {"দুই", "2"}, {"তিন", "3"}, {"চার", "4"},
            {"পাঁচ", "5"}, {"ছয়", "6"}, {"সাত", "7"}, {"আট", "8"},
            {"নয়", "9"}, {"দশ", "10"}, {"পনেরো", "15"},
            {"বিশ", "20"}, {"ত্রিশ", "30"}, {"আধা", "0"},
            {"one", "1"}, {"two", "2"}, {"three", "3"},
            {"five", "5"}, {"ten", "10"},
        };
        java.util.Set<String> tokens = new java.util.HashSet<>(
                java.util.Arrays.asList(cmd.split("[\\s,।?!]+")));
        for (String[] w : words) {
            if (tokens.contains(w[0])) return Integer.parseInt(w[1]);
        }
        return -1;
    }

    /**
     * Multi-step speech that no single recipe matched: several
     * action verbs or "করে ... তারপর ...". Simple questions stay
     * with Gemini chat. Pure function — harness-tested.
     */
    public static boolean isComplexCommand(String raw) {
        if (raw == null) return false;
        String cmd = raw.toLowerCase(Locale.ROOT).trim();
        if (cmd.length() < 12) return false;
        // Questions are chat, not tasks.
        if (cmd.startsWith("কী ") || cmd.startsWith("কি ")
                || cmd.startsWith("কেন") || cmd.startsWith("কীভাবে")
                || cmd.startsWith("কিভাবে") || cmd.startsWith("কখন")
                || cmd.startsWith("কোথায়") || cmd.startsWith("how ")
                || cmd.startsWith("what ") || cmd.startsWith("why ")
                || cmd.startsWith("when ") || cmd.startsWith("where ")) {
            return false;
        }
        if (any(cmd, "গল্প", "story", "কবিতা", "লিখে দাও গল্প")) return false;
        if (any(cmd, "তারপর", "এরপর", " then ", "তার পরে")
                && any(cmd, "খোলো", "খুলো", "open", "চালাও", "পাঠাও",
                        "লেখো", "খুঁজো", "search", "সার্চ", "দেখাও",
                        "বানাও", "যোগ করো", "করে দাও")) {
            return true;
        }
        String[] verbs = {"খুলে", "খোলো", "খুলো", "open", "search",
                "সার্চ", "খুঁজো", "খোঁজো", "খুঁজে", "চালাও", "লিখো",
                "লেখো", "লিখে", "পাঠাও", "পড়ো", "পড়ে", "শোনাও",
                "বানাও", "দেখাও", "নিয়ে", "করে দাও", "যোগ করো",
                "সেভ", "save", "জেনে", "বের করে"};
        int count = 0;
        for (String v : verbs) if (cmd.contains(v)) count++;
        return count >= 3 || (count >= 2 && cmd.contains("করে"));
    }

    /** Route an unmatched complex command to the big-task planner. */
    public static boolean handleComplex(Context ctx, String raw,
                                        AppControl.Reply reply) {
        if (!isComplexCommand(raw)) return false;
        if (BigTaskEngine.isRunning()) {
            reply.reply("একটা বড় কাজ ইতিমধ্যে চলছে। অবস্থা জানতে "
                    + "বলো: কী করছো");
            return true;
        }
        BigTaskEngine.start(ctx, raw.trim());
        reply.reply("🎯 ঠিক আছে, কাজটা করছি — ধাপে ধাপে করে "
                + "শেষে জানাব। থামাতে বলো: থামো");
        return true;
    }

    /** Returns true if this was a v4.4 power command. */
    public static boolean handle(Context ctx, String raw,
                                 AppControl.Reply reply) {
        String cmd = raw.toLowerCase(Locale.ROOT).trim();

        // --- pending delete confirmation (negation first) ---
        if (hasPendingDelete()) {
            if (VoiceSafety.isNo(raw) || VoiceSafety.isStopPhrase(raw)) {
                cancelPending();
                reply.reply("বাতিল করলাম, মুছিনি।");
                return true;
            }
            if (VoiceSafety.isYes(raw)) {
                if (pendingDeleteId > 0) {
                    Store.removeById(ctx, pendingDeleteKey, pendingDeleteId);
                } else {
                    Store.removeAt(ctx, pendingDeleteKey, pendingDeleteIndex);
                }
                String label = pendingDeleteLabel;
                cancelPending();
                reply.reply("🗑 মুছে দিলাম: " + label);
                return true;
            }
            cancelPending(); // other command: drop and continue
        }

        // --- today's news (real news via big-task search) ---
        if (any(cmd, "আজকের খবর", "খবর বলো", "খবর শোনাও",
                "news বলো", "today's news", "todays news")) {
            if (BigTaskEngine.isRunning()) {
                reply.reply("একটা বড় কাজ চলছে, শেষ হলে খবর শোনাব। "
                        + "অবস্থা জানতে বলো: কী করছো");
                return true;
            }
            BigTaskEngine.start(ctx,
                    "আজকের বাংলাদেশের প্রধান খবর জেনে বাংলায় ছোট "
                            + "ব্রিফিং বলো");
            reply.reply("📰 আজকের খবর খুঁজছি, একটু অপেক্ষা করো...");
            return true;
        }

        // --- voice list: add / read / complete / delete ---
        if (any(cmd, "লিস্টে যোগ", "লিস্টে লেখো", "বাজারের লিস্টে",
                "list-এ যোগ", "list এ যোগ")) {
            String item = raw
                    .replaceAll("(?i)বাজারের লিস্টে|লিস্টে যোগ করো|"
                            + "লিস্টে যোগ|লিস্টে লেখো|list-এ যোগ করো|"
                            + "list এ যোগ করো|যোগ করো", " ")
                    .replaceAll("\\s+", " ").trim();
            if (item.isEmpty()) {
                reply.reply("লিস্টে কী যোগ করব? বলো: লিস্টে যোগ করো চাল");
                return true;
            }
            Store.add(ctx, Store.LISTS, item, 0);
            reply.reply("🛒 লিস্টে যোগ হলো: " + item
                    + "। লিস্ট শুনতে বলো: লিস্ট পড়ো");
            return true;
        }
        if (any(cmd, "লিস্ট পড়ো", "লিস্ট বলো", "লিস্ট শোনাও",
                "বাজারের লিস্ট", "আমার লিস্ট", "my list")) {
            reply.reply(listText(ctx, Store.LISTS, "লিস্ট",
                    "লিস্ট খালি। বলো: লিস্টে যোগ করো চাল"));
            return true;
        }
        if (any(cmd, "লিস্ট থেকে") && any(cmd, "মুছে", "বাদ")) {
            String what = raw.replaceAll("লিস্ট থেকে|মুছে দাও|মুছো|বাদ দাও",
                    " ").replaceAll("\\s+", " ").trim();
            JSONArray arr = Store.list(ctx, Store.LISTS);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && !what.isEmpty()
                        && o.optString("text").contains(what)) {
                    askDelete(Store.LISTS, i, o.optLong("id"), o.optString("text"), reply);
                    return true;
                }
            }
            reply.reply("লিস্টে \"" + what + "\" পেলাম না। "
                    + "লিস্ট শুনতে বলো: লিস্ট পড়ো");
            return true;
        }
        if (any(cmd, "প্রথমটা শেষ", "প্রথম কাজটা শেষ",
                "এক নম্বর শেষ", "১ নম্বর শেষ")) {
            // First pending task, else first list item.
            JSONArray tasks = Store.list(ctx, Store.TASKS);
            for (int i = 0; i < tasks.length(); i++) {
                JSONObject o = tasks.optJSONObject(i);
                if (o != null && !o.optBoolean("done")) {
                    Store.setDone(ctx, Store.TASKS, i, true);
                    reply.reply("✅ শেষ করলাম: " + o.optString("text"));
                    return true;
                }
            }
            JSONArray arr = Store.list(ctx, Store.LISTS);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && !o.optBoolean("done")) {
                    Store.setDone(ctx, Store.LISTS, i, true);
                    reply.reply("✅ লিস্ট থেকে শেষ: "
                            + o.optString("text"));
                    return true;
                }
            }
            reply.reply("শেষ করার মতো কিছু বাকি নেই।");
            return true;
        }

        // --- notes / tasks / reminders read aloud ---
        if (any(cmd, "নোটগুলো পড়ো", "নোট পড়ো", "নোট শোনাও",
                "আমার নোটগুলো")) {
            reply.reply(listText(ctx, Store.NOTES, "নোট",
                    "কোনো নোট নেই। বলো: নোট লেখো ..."));
            return true;
        }
        if (any(cmd, "শেষ নোটটা মুছে", "শেষ নোট মুছে")) {
            JSONArray arr = Store.list(ctx, Store.NOTES);
            if (arr.length() == 0) {
                reply.reply("মোছার মতো নোট নেই।");
                return true;
            }
            int last = arr.length() - 1;
            JSONObject o = arr.optJSONObject(last);
            askDelete(Store.NOTES, last, o == null ? -1 : o.optLong("id"),
                    o == null ? "শেষ নোট" : o.optString("text"), reply);
            return true;
        }
        if (any(cmd, "কাজের তালিকা", "কাজের লিস্ট পড়ো",
                "কাজের লিস্ট বলো", "কাজগুলো পড়ো")) {
            reply.reply(listText(ctx, Store.TASKS, "কাজ",
                    "কোনো কাজ বাকি নেই।"));
            return true;
        }
        if (any(cmd, "reminder কী কী", "reminder কি কি",
                "রিমাইন্ডার কী কী", "reminder পড়ো",
                "reminder বলো", "কী কী reminder")) {
            JSONArray arr = Store.list(ctx, Store.REMINDERS);
            long now = System.currentTimeMillis();
            StringBuilder sb = new StringBuilder();
            int n = 0;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && o.optLong("when") > now) {
                    n++;
                    if (n <= 5) {
                        sb.append(n).append(". ")
                                .append(o.optString("text"))
                                .append(" — ")
                                .append(new SimpleDateFormat(
                                        "dd MMM, hh:mm a", Locale.US)
                                        .format(new Date(
                                                o.optLong("when"))))
                                .append("। ");
                    }
                }
            }
            reply.reply(n == 0 ? "সামনে কোনো reminder নেই।"
                    : "সামনে reminder " + n + "টা: "
                            + sb.toString().trim());
            return true;
        }

        // --- timer by voice ---
        if (any(cmd, "timer বন্ধ", "টাইমার বন্ধ", "timer থামাও",
                "টাইমার থামাও", "timer cancel")) {
            reply.reply(dismissClock(ctx,
                    "android.intent.action.DISMISS_TIMER",
                    "⏲ Timer বন্ধ করার signal পাঠালাম। Clock app "
                            + "ভেদে নাও হতে পারে — না হলে Clock "
                            + "খুলে বন্ধ করো।"));
            return true;
        }
        if (any(cmd, "timer", "টাইমার")) {
            int n = parseNumberWord(cmd);
            boolean seconds = any(cmd, "সেকেন্ড", "second");
            boolean hours = any(cmd, "ঘণ্টা", "ঘন্টা", "hour");
            if (n <= 0 || n > 1440) {
                reply.reply("কত মিনিটের timer দেব? বলো: "
                        + "৫ মিনিটের timer দাও");
                return true;
            }
            int secs = seconds ? n : hours ? n * 3600 : n * 60;
            try {
                Intent i = new Intent(AlarmClock.ACTION_SET_TIMER);
                i.putExtra(AlarmClock.EXTRA_LENGTH, secs);
                i.putExtra(AlarmClock.EXTRA_MESSAGE, "NOVA Timer");
                i.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                reply.reply("⏲ " + n + " "
                        + (seconds ? "সেকেন্ড" : hours ? "ঘণ্টা"
                                : "মিনিট")
                        + "ের timer দিলাম। শেষ হলে ঘড়ির alarm "
                        + "বাজবে। বন্ধ করতে বলো: timer বন্ধ করো");
            } catch (Exception e) {
                reply.reply("Timer দিতে পারলাম না — ঘড়ির app "
                        + "পেলাম না।");
            }
            return true;
        }

        // --- alarm dismiss / snooze ---
        if (any(cmd, "alarm বন্ধ", "অ্যালার্ম বন্ধ", "alarm থামাও",
                "অ্যালার্ম থামাও", "alarm cancel")) {
            reply.reply(dismissClock(ctx,
                    "android.intent.action.DISMISS_ALARM",
                    "⏰ Alarm বন্ধ করার signal পাঠালাম। Clock app "
                            + "ভেদে নাও হতে পারে — না হলে Clock "
                            + "খুলে বন্ধ করো।"));
            return true;
        }
        if (any(cmd, "আরো ঘুমাই", "আরও ঘুমাই", "snooze")) {
            int n = parseNumberWord(cmd);
            if (n <= 0) n = 10;
            Calendar cal = Calendar.getInstance();
            cal.add(Calendar.MINUTE, n);
            try {
                Intent i = new Intent(AlarmClock.ACTION_SET_ALARM);
                i.putExtra(AlarmClock.EXTRA_HOUR,
                        cal.get(Calendar.HOUR_OF_DAY));
                i.putExtra(AlarmClock.EXTRA_MINUTES,
                        cal.get(Calendar.MINUTE));
                i.putExtra(AlarmClock.EXTRA_MESSAGE, "NOVA AI");
                i.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                reply.reply("😴 ঠিক আছে, আরো " + n
                        + " মিনিট পর alarm বাজবে।");
            } catch (Exception e) {
                reply.reply("Alarm দিতে পারলাম না।");
            }
            return true;
        }

        // --- navigation ---
        if (any(cmd, "রাস্তা দেখাও", "নিয়ে চলো", "নিয়ে চলো",
                "navigate", "directions")) {
            String place = extractPlace(raw, cmd);
            if (place.isEmpty()) {
                reply.reply("কোথায় যাওয়ার রাস্তা দেখাব? বলো: "
                        + "ঢাকায় যাওয়ার রাস্তা দেখাও");
                return true;
            }
            boolean ok = false;
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(
                        "google.navigation:q=" + Uri.encode(place)));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                ok = true;
            } catch (Exception e) {
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(
                            "geo:0,0?q=" + Uri.encode(place)));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(i);
                    ok = true;
                } catch (Exception ignored) { }
            }
            reply.reply(ok
                    ? "📍 " + place + " যাওয়ার রাস্তা Maps-এ "
                            + "চালু করলাম। Start চাইলে একবার চাপ দিও।"
                    : "Maps খুলতে পারলাম না।");
            return true;
        }
        return false;
    }

    private static void askDelete(String key, int index, long id, String label,
                                  AppControl.Reply reply) {
        pendingDeleteKey = key;
        pendingDeleteIndex = index;
        pendingDeleteLabel = label;
        pendingDeleteId = id;
        pendingDeleteAt = System.currentTimeMillis();
        reply.reply("⚠ \"" + label + "\" মুছে দেব? বলো: হ্যাঁ / না");
    }

    private static String listText(Context ctx, String key,
                                   String label, String emptyText) {
        JSONArray arr = Store.list(ctx, key);
        StringBuilder sb = new StringBuilder();
        int n = 0;
        boolean skipDone = Store.TASKS.equals(key)
                || Store.LISTS.equals(key);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (skipDone && o.optBoolean("done")) continue;
            n++;
            if (n <= 8) {
                sb.append(n).append(". ")
                        .append(o.optString("text")).append("। ");
            }
        }
        if (n == 0) return emptyText;
        return "তোমার " + label + " " + n + "টা: "
                + sb.toString().trim()
                + (n > 8 ? " আরো আছে, প্রথম ৮টা শোনালাম।" : "");
    }

    private static String dismissClock(Context ctx, String action,
                                       String okText) {
        try {
            Intent i = new Intent(action);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return okText;
        } catch (Exception e) {
            return "ঘড়ির app-এ signal পাঠাতে পারলাম না — Clock "
                    + "খুলে নিজে বন্ধ করো।";
        }
    }

    /** "ঢাকায় যাওয়ার রাস্তা দেখাও" -> "ঢাকা"; "রাস্তা দেখাও সিলেট" -> "সিলেট" */
    public static String extractPlace(String raw, String cmd) {
        String place = "";
        int jaoyar = cmd.indexOf("যাওয়ার রাস্তা");
        if (jaoyar > 0) {
            place = raw.substring(0, jaoyar).trim();
        } else if (cmd.contains("নিয়ে চলো")
                || cmd.contains("নিয়ে চলো")) {
            int i = cmd.indexOf("নিয়ে চলো");
            if (i < 0) i = cmd.indexOf("নিয়ে চলো");
            place = raw.substring(0, i).trim();
        } else {
            place = raw.replaceAll("(?i)রাস্তা দেখাও|navigate to|"
                    + "navigate|directions to|directions", " ")
                    .replaceAll("\\s+", " ").trim();
        }
        place = place.replaceAll("(য়|তে|এ)$", "").trim();
        return place.length() > 60 ? "" : place;
    }
}
