package com.nova.ai;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * NOVA AI v4.0 — 💬 মেসেজ সহকারী (Message Assistant).
 * Md: "আমি যে অ্যাপস মন চায় সে অ্যাপস এর মেসেজ পড়া, আমি উত্তর বলে
 * সেটা লেখে দেও আর অনেক কিছু।"
 *
 * - Reads incoming messages from the apps Md chooses (notification
 *   listener, MessagingStyle included) and announces them by voice,
 *   then asks "উত্তর দেবে?".
 * - Md dictates the reply; NOVA types it into that app's chat
 *   (Accessibility) or prepares a notification quick-reply, reads it
 *   back, and sends ONLY after Md says "পাঠাও / হ্যাঁ".
 * - Inbox in Menu, unread summary, read current chat, translate,
 *   summarise, remind-to-reply, compose new, optional auto-reply
 *   template (off by default, Md's own words only).
 *
 * Safety: never sends without confirmation (except an auto-reply rule
 * Md explicitly enabled), OTP/bank messages are masked and never read
 * aloud by default, messages are stored only on this phone and are
 * excluded from backup export.
 */
public class MessageAssistant {

    // ---------- preference keys (nova_prefs) ----------
    public static final String KEY_ON = "msg_assistant";
    public static final String KEY_READ_FULL = "msg_read_full";
    public static final String KEY_ASK_REPLY = "msg_ask_reply";
    public static final String KEY_QUIET_ON = "msg_quiet_on";
    public static final String KEY_QUIET_FROM = "msg_quiet_from";
    public static final String KEY_QUIET_TO = "msg_quiet_to";
    public static final String KEY_MASK_OTP = "msg_mask_otp";
    public static final String KEY_AUTO = "msg_auto_reply";
    public static final String KEY_AUTO_TEXT = "msg_auto_text";
    public static final String KEY_APP_ALL = "msg_app_all";
    public static String appKey(String key) { return "msg_app_" + key; }

    public static final String DEFAULT_AUTO_TEXT =
            "আমি এখন ব্যস্ত আছি, পরে উত্তর দেব।";

    /** key, label, package hints (comma separated substrings). */
    public static final String[][] APPS = {
            {"whatsapp", "WhatsApp", "com.whatsapp"},
            {"messenger", "Messenger", "com.facebook.orca"},
            {"telegram", "Telegram", "org.telegram"},
            {"imo", "imo", "com.imo"},
            {"facebook", "Facebook", "com.facebook.katana"},
            {"sms", "SMS", "messaging,mms,com.google.android.apps.messaging"},
    };

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(SettingsActivity.PREFS,
                Context.MODE_PRIVATE);
    }

    public static boolean isOn(Context ctx) {
        return prefs(ctx).getBoolean(KEY_ON, false);
    }

    public static boolean readFull(Context ctx) {
        return prefs(ctx).getBoolean(KEY_READ_FULL, true);
    }

    public static boolean askReply(Context ctx) {
        return prefs(ctx).getBoolean(KEY_ASK_REPLY, true);
    }

    public static boolean maskOtp(Context ctx) {
        return true; // v4.6: OTP/bank masking can never be turned off.
    }

    public static boolean autoReplyOn(Context ctx) {
        return prefs(ctx).getBoolean(KEY_AUTO, false);
    }

    public static String autoText(Context ctx) {
        String t = prefs(ctx).getString(KEY_AUTO_TEXT, DEFAULT_AUTO_TEXT);
        return t == null || t.trim().isEmpty() ? DEFAULT_AUTO_TEXT : t.trim();
    }

    public static boolean appAllowed(Context ctx, String key) {
        return prefs(ctx).getBoolean(appKey(key), true);
    }

    /** Which known app a package belongs to, or "" if none. */
    public static String appKeyForPackage(String pkg) {
        if (pkg == null) return "";
        String p = pkg.toLowerCase(Locale.ROOT);
        for (String[] a : APPS) {
            for (String hint : a[2].split(",")) {
                if (p.contains(hint)) return a[0];
            }
        }
        return "";
    }

    public static String labelForKey(String key) {
        for (String[] a : APPS) if (a[0].equals(key)) return a[1];
        return "মেসেজ অ্যাপ";
    }

    public static String packageForKey(String key) {
        switch (key) {
            case "whatsapp": return "com.whatsapp";
            case "messenger": return "com.facebook.orca";
            case "telegram": return "org.telegram.messenger";
            case "imo": return "com.imo.android.imoim";
            case "facebook": return "com.facebook.katana";
            default: return "";
        }
    }

    private static boolean isMessagingPackage(String pkg,
                                              StatusBarNotification sbn) {
        String p = pkg.toLowerCase(Locale.ROOT);
        if (!appKeyForPackage(p).isEmpty()) return true;
        if (p.contains("viber") || p.contains("signal")
                || p.contains("instagram") || p.contains("snapchat")
                || p.contains("discord")) return true;
        Notification n = sbn == null ? null : sbn.getNotification();
        return n != null && Notification.CATEGORY_MESSAGE.equals(n.category);
    }

    public static boolean inQuietHours(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        if (!sp.getBoolean(KEY_QUIET_ON, false)) return false;
        int from = sp.getInt(KEY_QUIET_FROM, 23);
        int to = sp.getInt(KEY_QUIET_TO, 7);
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (from == to) return false;
        if (from < to) return h >= from && h < to;
        return h >= from || h < to;
    }

    public static boolean onCall(Context ctx) {
        try {
            AudioManager am = (AudioManager)
                    ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return false;
            int mode = am.getMode();
            return mode == AudioManager.MODE_IN_CALL
                    || mode == AudioManager.MODE_IN_COMMUNICATION;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- sensitive (OTP / bank) ----------
    public static boolean isSensitive(String sender, String text) {
        String joined = (sender == null ? "" : sender) + " "
                + (text == null ? "" : text);
        StringBuilder norm = new StringBuilder();
        for (char c : joined.toCharArray()) {
            int i = "০১২৩৪৫৬৭৮৯".indexOf(c);
            norm.append(i >= 0 ? (char) ('0' + i) : c);
        }
        String s = norm.toString().toLowerCase(Locale.ROOT);
        String[] words = {"otp", "one-time", "one time password",
                "verification code", "verify code", "security code",
                "password", "পাসওয়ার্ড", "গোপন কোড", "ভেরিফিকেশন",
                "bkash", "বিকাশ", "nagad", "নগদ", "rocket", "রকেট",
                "upay", "bank", "ব্যাংক", "balance", "ব্যালেন্স",
                "cash out", "ক্যাশ আউট", "pin code", "পিন কোড",
                "transaction", "debit", "credit", "withdraw", "deposit",
                "লেনদেন", "টাকা কেটে", "টাকা জমা", "dutch-bangla", "dbbl",
                "brac bank", "city bank", "islami bank", "sonali bank",
                "janata bank", "agrani bank", "pubali bank", "trust bank",
                "ucb", "ebl", "mtb", "wise", "revolut"};
        for (String w : words) if (s.contains(w)) return true;
        // A bare 4-8 digit code with "code/কোড" nearby.
        return (s.contains("code") || s.contains("কোড"))
                && s.matches(".*\\b\\d{4,8}\\b.*");
    }

    // ---------- inbox (phone only, excluded from export) ----------
    public static JSONArray inbox(Context ctx) {
        return Store.list(ctx, Store.MESSAGES);
    }

    private static void saveInbox(Context ctx, JSONArray arr) {
        while (arr.length() > 100) arr.remove(0);
        Store.save(ctx, Store.MESSAGES, arr);
    }

    public static JSONObject findById(Context ctx, long id) {
        JSONArray arr = inbox(ctx);
        for (int i = arr.length() - 1; i >= 0; i--) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && o.optLong("id") == id) return o;
        }
        return null;
    }

    public static JSONObject lastMessage(Context ctx) {
        JSONArray arr = inbox(ctx);
        for (int i = arr.length() - 1; i >= 0; i--) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) return o;
        }
        return null;
    }

    public static int unreadCount(Context ctx) {
        int n = 0;
        JSONArray arr = inbox(ctx);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && !o.optBoolean("read")) n++;
        }
        return n;
    }

    private static void markField(Context ctx, long id, String field) {
        JSONArray arr = inbox(ctx);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && o.optLong("id") == id) {
                try { o.put(field, true); } catch (Exception ignored) { }
            }
        }
        saveInbox(ctx, arr);
    }

    public static void clearInbox(Context ctx) {
        Store.save(ctx, Store.MESSAGES, new JSONArray());
        remoteActions.clear();
    }

    // Notification quick-reply actions (in memory only; they die with
    // the notification, which is fine — Accessibility is the fallback).
    private static final Map<Long, Object[]> remoteActions = new HashMap<>();

    private static void rememberRemoteAction(long id, Notification n) {
        try {
            if (n.actions == null) return;
            for (Notification.Action a : n.actions) {
                RemoteInput[] inputs = a.getRemoteInputs();
                if (inputs != null && inputs.length > 0
                        && a.actionIntent != null) {
                    if (remoteActions.size() >= 50) remoteActions.clear();
                    remoteActions.put(id, new Object[]{a.actionIntent, inputs});
                    return;
                }
            }
        } catch (Exception ignored) { }
    }

    private static boolean sendRemoteReply(Context ctx, long id, String text) {
        Object[] ra = remoteActions.get(id);
        if (ra == null) return false;
        try {
            PendingIntent pi = (PendingIntent) ra[0];
            RemoteInput[] inputs = (RemoteInput[]) ra[1];
            Intent fillIn = new Intent();
            Bundle results = new Bundle();
            for (RemoteInput ri : inputs) {
                results.putCharSequence(ri.getResultKey(), text);
            }
            RemoteInput.addResultsToIntent(inputs, fillIn, results);
            pi.send(ctx, 0, fillIn);
            remoteActions.remove(id);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- capture from a notification ----------
    /**
     * Called by NovaNotificationListener. Returns text to announce by
     * voice, or "" to stay silent (still captured when appropriate).
     */
    public static String capture(Context ctx, StatusBarNotification sbn) {
        try {
            if (sbn == null) return "";
            String pkg = sbn.getPackageName();
            if (pkg == null || pkg.equals(ctx.getPackageName())) return "";
            Notification n = sbn.getNotification();
            if (n == null) return "";
            boolean assistant = isOn(ctx);
            boolean readerOnly = !assistant && NovaNotificationListener
                    .isReaderOn(ctx);
            if (!assistant && !readerOnly) return "";
            if (!isMessagingPackage(pkg, sbn)) return "";

            String key = appKeyForPackage(pkg);
            if (assistant) {
                if (!key.isEmpty() && !appAllowed(ctx, key)) return "";
                if (key.isEmpty()
                        && !prefs(ctx).getBoolean(KEY_APP_ALL, false)) {
                    return "";
                }
            }

            Bundle ex = n.extras;
            String sender = "";
            String text = "";
            if (ex != null) {
                CharSequence title = ex.getCharSequence(Notification.EXTRA_TITLE);
                if (title != null) sender = title.toString().trim();
                // MessagingStyle, parsed manually from the extras.
                // (extractMessagingStyleFromNotification is AndroidX
                // NotificationCompat only — not in the framework, and
                // this app uses no external libraries. The framework
                // stores the same data as a Parcelable[] of Bundles
                // under "android.messages", each with "sender"/"text",
                // plus "android.conversationTitle".)
                try {
                    android.os.Parcelable[] rawMsgs =
                            ex.getParcelableArray("android.messages");
                    if (rawMsgs != null && rawMsgs.length > 0) {
                        Object lastObj = rawMsgs[rawMsgs.length - 1];
                        if (lastObj instanceof Bundle) {
                            Bundle last = (Bundle) lastObj;
                            CharSequence lt = last.getCharSequence("text");
                            if (lt != null) text = lt.toString().trim();
                            CharSequence ls = last.getCharSequence("sender");
                            if (ls != null
                                    && !ls.toString().trim().isEmpty()) {
                                sender = ls.toString().trim();
                            } else if (Build.VERSION.SDK_INT >= 28) {
                                Object person = last.getParcelable(
                                        "sender_person");
                                if (person instanceof android.app.Person) {
                                    CharSequence pn = ((android.app.Person)
                                            person).getName();
                                    if (pn != null && !pn.toString()
                                            .trim().isEmpty()) {
                                        sender = pn.toString().trim();
                                    }
                                }
                            }
                        }
                    }
                    CharSequence conv = ex.getCharSequence(
                            "android.conversationTitle");
                    if (conv != null && !conv.toString().trim().isEmpty()
                            && !conv.toString().trim().equals(sender)) {
                        sender = sender + " (" + conv.toString().trim() + ")";
                    }
                } catch (Exception ignored) {
                    // Fall through to EXTRA_BIG_TEXT/TEXT below.
                }
                if (text.isEmpty()) {
                    CharSequence big = ex.getCharSequence(
                            Notification.EXTRA_BIG_TEXT);
                    CharSequence normal = ex.getCharSequence(
                            Notification.EXTRA_TEXT);
                    CharSequence chosen = big != null && big.length() > 0
                            ? big : normal;
                    if (chosen != null) text = chosen.toString().trim();
                }
                if (text.isEmpty()) {
                    CharSequence[] lines = ex.getCharSequenceArray(
                            Notification.EXTRA_TEXT_LINES);
                    if (lines != null && lines.length > 0
                            && lines[lines.length - 1] != null) {
                        text = lines[lines.length - 1].toString().trim();
                    }
                }
            }
            if (sender.isEmpty() && text.isEmpty()) return "";
            if (sender.isEmpty()) sender = "কেউ একজন";
            if (sender.length() > 60) sender = sender.substring(0, 60);
            if (text.length() > 500) text = text.substring(0, 500);
            // Skip group-summary noise like "5 new messages".
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0
                    && text.matches("(?i).*\\d+\\s+(new\\s+)?messages?.*")) {
                return "";
            }

            String appLabel = key.isEmpty() ? appLabel(ctx, pkg)
                    : labelForKey(key);
            boolean sensitive = isSensitive(sender, text);
            boolean mask = sensitive && maskOtp(ctx);

            if (readerOnly) {
                // Old behaviour: sender only, nothing stored.
                if (inQuietHours(ctx) || onCall(ctx)) return "";
                return appLabel + " থেকে " + sender + " মেসেজ পাঠিয়েছে";
            }

            // Dedupe: same app+sender+text within a minute.
            long now = System.currentTimeMillis();
            JSONArray arr = inbox(ctx);
            for (int i = arr.length() - 1; i >= 0 && i >= arr.length() - 5; i--) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && pkg.equals(o.optString("pkg"))
                        && sender.equals(o.optString("sender"))
                        && (mask ? "•••" : text).equals(
                                o.optString("text").startsWith("•••")
                                        ? "•••" : o.optString("text"))
                        && now - o.optLong("ts") < 60000) {
                    return "";
                }
            }

            JSONObject item = new JSONObject();
            long id = Store.newId();
            item.put("id", id);
            item.put("appKey", key);
            item.put("appLabel", appLabel);
            item.put("pkg", pkg);
            item.put("sender", sender);
            item.put("text", mask
                    ? "••• গোপন মেসেজ (OTP/ব্যাংক) — পড়া হয়নি •••" : text);
            item.put("ts", now);
            item.put("read", false);
            item.put("replied", false);
            item.put("sensitive", sensitive);
            arr.put(item);
            saveInbox(ctx, arr);
            rememberRemoteAction(id, n);
            NovaAccessibilityService.log(ctx, "মেসেজ এলো: " + appLabel);

            // Silent cases: quiet hours, on a call, or Md is already
            // looking at that app.
            NovaAccessibilityService svc = NovaAccessibilityService.get();
            boolean lookingAtIt = svc != null
                    && pkg.equals(svc.currentPackage());
            if (lookingAtIt) markField(ctx, id, "read");
            if (inQuietHours(ctx) || onCall(ctx) || lookingAtIt) return "";

            // Auto-reply rule Md explicitly enabled (never for OTP/bank).
            if (autoReplyOn(ctx) && !sensitive && !text.isEmpty()) {
                maybeAutoReply(ctx, item);
                return appLabel + "-এ " + sender + " মেসেজ পাঠিয়েছে"
                        + (readFull(ctx) && !text.isEmpty()
                                ? ": " + text : "")
                        + "। ব্যস্ত মোড চালু আছে — তোমার লেখা উত্তরটা "
                        + "পাঠিয়ে দিচ্ছি।";
            }

            if (mask) {
                return appLabel + "-এ " + sender + " একটা গোপন মেসেজ "
                        + "পাঠিয়েছে, OTP বা ব্যাংকের হতে পারে — "
                        + "নিরাপত্তার জন্য পড়ছি না।";
            }
            StringBuilder say = new StringBuilder();
            say.append(appLabel).append("-এ ").append(sender)
                    .append(" মেসেজ পাঠিয়েছে");
            if (readFull(ctx) && !text.isEmpty()) {
                say.append(": ").append(text);
            }
            if (askReply(ctx)) {
                beginAskedReply(id);
                say.append("। উত্তর দেবে? বলো হ্যাঁ, বা সরাসরি বলো: "
                        + "বলো আসছি");
            }
            return say.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String appLabel(Context ctx, String pkg) {
        try {
            CharSequence label = ctx.getPackageManager()
                    .getApplicationLabel(ctx.getPackageManager()
                            .getApplicationInfo(pkg, 0));
            if (label != null) return label.toString();
        } catch (Exception ignored) { }
        return "একটা অ্যাপ";
    }

    // Auto-reply rate limit per sender (avoid loops).
    private static final Map<String, Long> autoSentAt = new HashMap<>();

    private static void maybeAutoReply(final Context ctx,
                                       final JSONObject item) {
        final String who = item.optString("pkg") + "|"
                + item.optString("sender");
        long now = System.currentTimeMillis();
        Long last = autoSentAt.get(who);
        if (last != null && now - last < 10 * 60 * 1000) return;
        autoSentAt.put(who, now);
        final long id = item.optLong("id");
        final String text = autoText(ctx);
        new Thread(() -> {
            boolean sent = sendRemoteReply(ctx, id, text);
            if (!sent) {
                NovaAccessibilityService svc =
                        NovaAccessibilityService.get();
                if (svc != null && NovaAccessibilityService.isEnabled(ctx)) {
                    sent = openChatAndType(ctx, svc, item, text, true);
                }
            }
            if (sent) {
                markField(ctx, id, "replied");
                markField(ctx, id, "read");
                NovaAccessibilityService.log(ctx,
                        "ব্যস্ত মোডে উত্তর পাঠালাম: "
                                + item.optString("sender"));
            }
        }).start();
    }

    // ---------- reply state machine ----------
    // 0 none | 1 announced, asked "উত্তর দেবে?" | 2 waiting dictation
    // 3 typed/prepared, waiting "পাঠাও"
    private static int state = 0;
    private static long stateAt = 0;
    private static long targetId = 0;
    private static String targetPkg = "";
    private static String targetApp = "";
    private static String targetSender = "";
    private static String draft = "";
    private static boolean draftTyped = false;   // visible in the app
    private static boolean draftRemote = false;  // quick-reply ready

    private static void setState(int s) {
        state = s;
        stateAt = System.currentTimeMillis();
    }

    public static boolean hasPending() { return state != 0; }
    public static void cancelPending() {
        state = 0;
        draft = "";
        draftTyped = false;
        draftRemote = false;
    }

    private static boolean stateFresh() {
        if (state == 0) return false;
        long limit = state == 3 ? 5 * 60 * 1000 : 3 * 60 * 1000;
        if (System.currentTimeMillis() - stateAt > limit) {
            cancelPending();
            return false;
        }
        return true;
    }

    private static void beginAskedReply(long id) {
        targetId = id;
        setState(1);
    }

    /** Menu inbox tap-to-reply: next spoken text becomes the reply. */
    public static void beginReply(Context ctx, long id) {
        JSONObject o = findById(ctx, id);
        if (o == null) return;
        targetId = id;
        targetPkg = o.optString("pkg");
        targetApp = o.optString("appLabel");
        targetSender = o.optString("sender");
        setState(2);
    }

    private static boolean any(String cmd, String... words) {
        for (String w : words) if (cmd.contains(w)) return true;
        return false;
    }

    /**
     * Exact-ish "no" — contains() would match নামাজ/থাকব etc.
     * v4.2: also "করো না" / "পাঠাও না" — checked before any yes.
     */
    private static boolean isNo(String cmd) {
        return cmd.equals("না") || cmd.startsWith("না ")
                || cmd.startsWith("না,") || cmd.equals("থাক")
                || cmd.equals("বাদ দাও") || cmd.equals("বাতিল")
                || cmd.equals("cancel") || cmd.contains("পাঠিও না")
                || cmd.contains("পাঠাবে না") || cmd.contains("বাতিল করো")
                || cmd.contains("করো না") || cmd.contains("পাঠাও না")
                || cmd.contains("করবে না") || cmd.contains("দিও না")
                || cmd.contains("চাই না");
    }


    /**
     * v4.2: while dictating, the words are the message itself —
     * "তুমি এটা করো না" is text to write, not a cancel. Only a
     * bare no cancels dictation.
     */
    private static boolean isDictationCancel(String cmd) {
        return cmd.equals("না") || cmd.startsWith("না ")
                || cmd.equals("থাক") || cmd.equals("বাদ দাও")
                || cmd.equals("বাতিল") || cmd.equals("cancel")
                || cmd.equals("থামো") || cmd.equals("stop")
                || cmd.equals("করো না") || cmd.equals("পাঠাও না");
    }

    private static void replyMain(AppControl.Reply reply, String text) {
        NovaAccessibilityService.postMain(() -> reply.reply(text));
    }

    /**
     * Pending reply flow. Checked before every other command so Md's
     * dictation / "পাঠাও" is never swallowed by something else.
     */
    public static boolean handlePending(Context ctx, String raw,
                                        AppControl.Reply reply) {
        if (!stateFresh()) return false;
        String cmd = raw.toLowerCase(Locale.ROOT).trim();

        if (state == 3) {
            // v4.2: negation first — "পাঠাও না" must never send.
            if (isNo(cmd) || VoiceSafety.hasNegation(raw)) {
                boolean wasTyped = draftTyped;
                cancelPending();
                reply.reply("ঠিক আছে, পাঠালাম না।"
                        + (wasTyped
                                ? " লেখাটা অ্যাপে লেখা আছে, তুমি চাইলে "
                                        + "মুছে দিও।" : ""));
                return true;
            }
            if (VoiceSafety.isYes(raw)) {
                final String text = draft;
                setState(4); // sending: repeated yes cannot double-send
                reply.reply("পাঠাচ্ছি...");
                new Thread(() -> doSend(ctx, text, reply)).start();
                return true;
            }
            if (cmd.contains("সুন্দর করে")) {
                String extra = afterMarker(raw, "সুন্দর করে লিখো");
                if (extra.isEmpty()) extra = afterMarker(raw, "সুন্দর করে");
                final String base = extra.isEmpty() ? draft : extra;
                reply.reply("সুন্দর করে সাজিয়ে আবার লিখছি...");
                new Thread(() -> polishAndPrepare(ctx, base, reply)).start();
                return true;
            }
            if (any(cmd, "বদলে লিখো", "আবার লিখো", "বদলে দাও")) {
                String text = afterMarker(raw, "বদলে লিখো");
                if (text.isEmpty()) text = afterMarker(raw, "আবার লিখো");
                if (text.isEmpty()) text = afterMarker(raw, "বদলে দাও");
                if (!text.isEmpty()) {
                    final String t = text;
                    reply.reply("বদলে লিখছি...");
                    new Thread(() -> prepareDraft(ctx, t, reply)).start();
                    return true;
                }
            }
            reply.reply("মেসেজটা তৈরি: \"" + draft + "\" — পাঠাব? "
                    + "বলো: পাঠাও / না / বদলে লিখো ... / সুন্দর করে লিখো");
            return true;
        }

        if (state == 2) {
            if (isDictationCancel(cmd)) {
                cancelPending();
                reply.reply("ঠিক আছে, উত্তর দিলাম না। পরে দিতে চাইলে "
                        + "বলো: পরে উত্তর দেব — মনে করিয়ে দেব।");
                return true;
            }
            boolean polish = cmd.contains("সুন্দর করে");
            String text = dictationText(raw);
            if (text.isEmpty()) {
                reply.reply("কী উত্তর লিখব? মুখে বলো, আমি লিখে দেব।");
                return true;
            }
            final String t = text;
            reply.reply(polish ? "সুন্দর করে সাজিয়ে লিখছি..."
                    : "লিখছি: \"" + t + "\"");
            new Thread(() -> {
                if (polish) polishAndPrepare(ctx, t, reply);
                else prepareDraft(ctx, t, reply);
            }).start();
            return true;
        }

        // state == 1: announced, waiting yes / direct dictation
        // v4.2: "না, উত্তর দেব না" must not match "উত্তর দেব".
        if (isNo(cmd) || VoiceSafety.hasNegation(raw)) {
            cancelPending();
            reply.reply("ঠিক আছে। পরে উত্তর দিতে চাইলে বলো: "
                    + "পরে উত্তর দেব।");
            return true;
        }
        if ((VoiceSafety.isYes(raw) || cmd.equals("উত্তর দেব")
                || cmd.equals("উত্তর দাও") || cmd.equals("উত্তর দিব")
                || cmd.equals("দাও"))
                && !VoiceSafety.hasNegation(raw)) {
            JSONObject o = findById(ctx, targetId);
            if (o != null) {
                targetPkg = o.optString("pkg");
                targetApp = o.optString("appLabel");
                targetSender = o.optString("sender");
            }
            setState(2);
            reply.reply("বলো, কী উত্তর লিখব? আমি লিখে দেখিয়ে "
                    + "তোমার অনুমতি নিয়ে পাঠাব।");
            return true;
        }
        if (cmd.startsWith("বলো ") || cmd.startsWith("লিখো ")
                || cmd.startsWith("লেখো ") || cmd.contains("সুন্দর করে")) {
            JSONObject o = findById(ctx, targetId);
            if (o != null) {
                targetPkg = o.optString("pkg");
                targetApp = o.optString("appLabel");
                targetSender = o.optString("sender");
            }
            boolean polish = cmd.contains("সুন্দর করে");
            String text = dictationText(raw);
            if (text.isEmpty()) return false;
            final String t = text;
            reply.reply("লিখছি: \"" + t + "\"");
            new Thread(() -> {
                if (polish) polishAndPrepare(ctx, t, reply);
                else prepareDraft(ctx, t, reply);
            }).start();
            return true;
        }
        if (isNo(cmd) || cmd.equals("পরে")
                || cmd.startsWith("পরে ")) {
            cancelPending();
            reply.reply("ঠিক আছে। পরে উত্তর দিতে চাইলে বলো: "
                    + "পরে উত্তর দেব।");
            return true;
        }
        // Unrelated command: drop the pending question, let it run.
        cancelPending();
        return false;
    }

    private static String afterMarker(String raw, String marker) {
        int i = raw.toLowerCase(Locale.ROOT).indexOf(marker);
        if (i < 0) return "";
        return raw.substring(i + marker.length()).trim()
                .replaceFirst("^[:\\-–—]\\s*", "").trim();
    }

    private static String dictationText(String raw) {
        String t = raw.trim();
        String low = t.toLowerCase(Locale.ROOT);
        String[] prefixes = {"সুন্দর করে লিখো", "সুন্দর করে লেখো",
                "সুন্দর করে", "উত্তর লিখো", "উত্তর:", "বলো", "লিখো",
                "লেখো", "reply"};
        for (String p : prefixes) {
            if (low.startsWith(p)) {
                t = t.substring(p.length()).trim()
                        .replaceFirst("^[:\\-–—]\\s*", "").trim();
                break;
            }
        }
        return t.replaceAll("^[\"'“”]|[\"'“”]$", "").trim();
    }

    private static void polishAndPrepare(Context ctx, String base,
                                         AppControl.Reply reply) {
        String key = prefs(ctx).getString(SettingsActivity.KEY_GEMINI, "")
                .trim();
        if (key.isEmpty()) {
            replyMain(reply, "সুন্দর করে সাজাতে Gemini key লাগবে "
                    + "(Settings)। তোমার কথাটাই লিখছি।");
            prepareDraft(ctx, base, reply);
            return;
        }
        try {
            JSONObject o = findById(ctx, targetId);
            String incoming = o == null ? "" : o.optString("text");
            String out = GeminiClient.ask(ctx, key,
                    SettingsActivity.resolveModel(ctx),
                    "You polish a short chat reply for a Bengali user. "
                            + "Keep the same meaning and language, make it "
                            + "natural and polite, 1-2 sentences. Reply "
                            + "ONLY the polished message, nothing else.",
                    "Incoming message: " + incoming
                            + "\nMy reply draft: " + base);
            String polished = out == null ? "" : out.trim();
            if (polished.isEmpty()) polished = base;
            prepareDraft(ctx, polished, reply);
        } catch (Exception e) {
            prepareDraft(ctx, base, reply);
        }
    }

    /**
     * Type the draft into the target chat (Accessibility) or prepare a
     * notification quick-reply, read it back, wait for "পাঠাও".
     * Runs on a worker thread.
     */
    private static void prepareDraft(Context ctx, String text,
                                     AppControl.Reply reply) {
        draft = text;
        draftTyped = false;
        draftRemote = false;
        JSONObject item = findById(ctx, targetId);
        if (item == null && !targetPkg.isEmpty()) {
            try {
                item = new JSONObject();
                item.put("id", targetId);
                item.put("pkg", targetPkg);
                item.put("appLabel", targetApp);
                item.put("sender", targetSender);
            } catch (Exception ignored) { }
        }
        NovaAccessibilityService svc = NovaAccessibilityService.get();
        boolean canType = svc != null
                && NovaAccessibilityService.isEnabled(ctx)
                && item != null && !item.optString("pkg").isEmpty();
        if (canType) {
            boolean typed = openChatAndType(ctx, svc, item, text, false);
            if (typed) {
                draftTyped = true;
                setState(3);
                replyMain(reply, "✍ " + targetApp + "-এ "
                        + (targetSender.isEmpty() ? ""
                                : targetSender + "-কে ")
                        + "লিখলাম: \"" + text + "\"\nপাঠাব? বলো: "
                        + "পাঠাও / না / বদলে লিখো ...");
                return;
            }
        }
        if (targetId != 0 && remoteActions.containsKey(targetId)) {
            draftRemote = true;
            setState(3);
            replyMain(reply, "✍ উত্তর তৈরি: \"" + text + "\"\n"
                    + targetApp + "-এ " + targetSender + "-কে পাঠাব? "
                    + "বলো: পাঠাও / না");
            return;
        }
        cancelPending();
        if (!NovaAccessibilityService.isEnabled(ctx)) {
            replyMain(reply, "অ্যাপের ভিতরে লিখতে অ্যাপ কন্ট্রোল "
                    + "(Accessibility) চালু করতে হবে — Menu → "
                    + "💬 মেসেজ সহকারী থেকে চালু করো। তারপর আবার "
                    + "বলো: উত্তর দাও");
            NovaAccessibilityService.openSettings(ctx);
        } else {
            replyMain(reply, "chat-টা খুলে লিখতে পারলাম না। তুমি "
                    + targetApp + "-এ " + targetSender
                    + "-এর chat খুলে বলো: লিখো " + text);
        }
    }

    /** Public entry for Menu inbox typed reply. */
    public static void prepareReplyText(Context ctx, long id, String text,
                                        AppControl.Reply reply) {
        beginReply(ctx, id);
        new Thread(() -> prepareDraft(ctx, text, reply)).start();
    }

    private static void doSend(Context ctx, String text,
                               AppControl.Reply reply) {
        boolean sent = false;
        boolean typed = draftTyped;
        if (typed) {
            NovaAccessibilityService svc = NovaAccessibilityService.get();
            if (svc != null && !svc.isBankingApp()
                    && (targetPkg.isEmpty() || targetPkg.equals(svc.currentPackage()))
                    && (targetSender.isEmpty() || svc.hasText(targetSender))) {
                sent = svc.clickSendButton();
            }
            // If typed click is uncertain, never also remote-send:
            // that could deliver the same message twice.
        } else if (targetId != 0) {
            sent = sendRemoteReply(ctx, targetId, text);
        }
        if (sent) {
            if (targetId != 0) {
                markField(ctx, targetId, "replied");
                markField(ctx, targetId, "read");
            }
            NovaAccessibilityService.log(ctx, "মেসেজ পাঠালাম: " + targetApp);
            cancelPending();
            replyMain(reply, "মেসেজ পাঠিয়ে দিলাম ✓");
        } else {
            setState(3);
            replyMain(reply, "Send বাটনটা পেলাম না — মেসেজ লেখা আছে, "
                    + "তুমি Send-এ চাপ দাও। বা আবার বলো: পাঠাও");
        }
    }

    /**
     * Open the app, find the sender's chat, type the text.
     * sendNow=true also presses Send (auto-reply rule only).
     * Worker thread. Returns true when typed (and sent, if asked).
     */
    private static boolean openChatAndType(Context ctx,
                                           NovaAccessibilityService svc,
                                           JSONObject item, String text,
                                           boolean sendNow) {
        try {
            String pkg = item.optString("pkg");
            String sender = item.optString("sender");
            // Strip group suffix "Name (Group)" for searching.
            String searchName = sender;
            int paren = searchName.indexOf(" (");
            if (paren > 0) searchName = searchName.substring(0, paren);
            if (svc.isBankingApp()) return false;
            boolean alreadyThere = pkg.equals(svc.currentPackage())
                    && svc.hasEditable()
                    && (searchName.isEmpty() || svc.hasText(searchName));
            if (!alreadyThere) {
                android.content.pm.PackageManager pm =
                        ctx.getPackageManager();
                Intent launch = pm.getLaunchIntentForPackage(pkg);
                if (launch == null) return false;
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(launch);
                NovaAccessibilityService.sleep(2800);
                if (NovaAccessibilityService.isCancelled()) return false;
                // In a different chat? Back out before searching, so
                // the reply never lands in the wrong conversation.
                if (!searchName.isEmpty() && svc.hasEditable()
                        && !svc.hasText(searchName)) {
                    svc.goBack();
                    NovaAccessibilityService.sleep(1400);
                }
                if (!searchName.isEmpty() && !svc.hasEditable()) {
                    if (!svc.waitForText(searchName, 4000)) {
                        // Search inside the app.
                        String r = svc.clickByText("Search", false);
                        if (!r.equals("ok")) {
                            r = svc.clickByText("খুঁজুন", false);
                        }
                        if (r.equals("ok")) {
                            NovaAccessibilityService.sleep(1100);
                            svc.setTextExact(searchName);
                            NovaAccessibilityService.sleep(1600);
                        }
                    }
                    if (NovaAccessibilityService.isCancelled()) return false;
                    String r = svc.clickByText(searchName, false);
                    if (!r.equals("ok")) return false;
                    NovaAccessibilityService.sleep(1600);
                }
            }
            if (NovaAccessibilityService.isCancelled()) return false;
            String tr = svc.setTextExact(text);
            if (!tr.equals("ok")) return false;
            if (sendNow) {
                NovaAccessibilityService.sleep(700);
                return svc.clickSendButton();
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- voice / chat commands ----------
    private static final String[][] ALIASES = {
            {"whatsapp", "whatsapp", "হোয়াটসঅ্যাপ", "হোয়াটসঅ্যাপ"},
            {"messenger", "messenger", "মেসেঞ্জার"},
            {"telegram", "telegram", "টেলিগ্রাম"},
            {"imo", "imo", "ইমো"},
            {"facebook", "facebook", "ফেসবুক", "ফেইসবুক"},
            {"sms", "sms", "এসএমএস"},
    };

    private static String aliasKey(String cmd) {
        for (String[] row : ALIASES) {
            for (int i = 1; i < row.length; i++) {
                if (cmd.contains(row[i])) return row[0];
            }
        }
        return "";
    }

    /** Returns true if this was a message-assistant command. */
    public static boolean handleCommand(Context ctx, String raw,
                                        AppControl.Reply reply) {
        String cmd = raw.toLowerCase(Locale.ROOT).trim();

        // Open the Message Assistant screen.
        if (any(cmd, "মেসেজ সহকারী", "message assistant", "মেসেজের পেজ",
                "মেসেজ inbox", "message inbox")) {
            Intent i = new Intent(ctx, FeaturesActivity.class);
            i.putExtra("screen", "messages");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            ctx.startActivity(i);
            int unread = unreadCount(ctx);
            reply.reply("💬 মেসেজ সহকারী খুললাম"
                    + (unread > 0 ? " — " + unread + "টা নতুন মেসেজ আছে।"
                            : "।"));
            return true;
        }

        // Busy / auto-reply mode by voice.
        if (any(cmd, "ব্যস্ত মোড", "auto reply", "অটো রিপ্লাই",
                "নিজে উত্তর দাও")) {
            boolean off = any(cmd, "বন্ধ", "off", "থামাও");
            prefs(ctx).edit().putBoolean(KEY_AUTO, !off).apply();
            if (!off) prefs(ctx).edit().putBoolean(KEY_ON, true).apply();
            reply.reply(off
                    ? "ব্যস্ত মোড বন্ধ — এখন আর নিজে থেকে উত্তর যাবে না।"
                    : "⚠ ব্যস্ত মোড চালু — মেসেজ এলেই তোমার লেখা উত্তর \""
                            + autoText(ctx) + "\" নিজে থেকে পাঠিয়ে দেব। "
                            + "বন্ধ করতে বলো: ব্যস্ত মোড বন্ধ");
            return true;
        }

        // Read mode by voice.
        if (any(cmd, "পুরো মেসেজ পড়ো", "পুরো মেসেজ পড়ো",
                "মেসেজ পড়ে শোনাও")) {
            prefs(ctx).edit().putBoolean(KEY_READ_FULL, true)
                    .putBoolean(KEY_ON, true).apply();
            reply.reply("ঠিক আছে — এখন থেকে পুরো মেসেজ পড়ে শোনাব।");
            return true;
        }
        if (any(cmd, "শুধু কে পাঠালো", "মেসেজ পড়ো না",
                "মেসেজ পড়ো না")) {
            prefs(ctx).edit().putBoolean(KEY_READ_FULL, false).apply();
            reply.reply("ঠিক আছে — এখন শুধু কে পাঠালো বলব, "
                    + "মেসেজের লেখা পড়ব না।");
            return true;
        }

        // Unread summary.
        if (any(cmd, "কোন কোন মেসেজ", "নতুন মেসেজ কী", "নতুন মেসেজ কি",
                "মেসেজ এসেছে", "কে কে মেসেজ", "unread",
                "কী কী মেসেজ", "কি কি মেসেজ")) {
            reply.reply(unreadSummary(ctx, true));
            return true;
        }

        // Read last message again.
        if (any(cmd, "শেষ মেসেজটা আবার", "শেষ মেসেজ আবার",
                "শেষ মেসেজ পড়ো", "শেষ মেসেজ পড়ো",
                "আগের মেসেজটা পড়ো")) {
            JSONObject o = lastMessage(ctx);
            if (o == null) {
                reply.reply("এখনো কোনো মেসেজ আসেনি। মেসেজ সহকারী "
                        + "চালু আছে কিনা Menu → 💬 মেসেজ সহকারীতে দেখো।");
            } else {
                markField(ctx, o.optLong("id"), "read");
                reply.reply(o.optString("appLabel") + "-এ "
                        + o.optString("sender") + ": "
                        + o.optString("text")
                        + "\nউত্তর দিতে বলো: উত্তর দাও");
                beginAskedReply(o.optLong("id"));
            }
            return true;
        }

        // Read / summarise / translate the chat on screen.
        if (any(cmd, "এই চ্যাটের মেসেজ পড়ো", "এই চ্যাটের মেসেজ পড়ো",
                "চ্যাট পড়ো", "চ্যাট পড়ো", "এই চ্যাটে কী",
                "read this chat")) {
            return readChatScreen(ctx, reply, false);
        }
        if (any(cmd, "চ্যাটের সারাংশ", "চ্যাটটা বুঝিয়ে", "চ্যাট বুঝিয়ে",
                "লম্বা চ্যাট", "summarise chat", "summarize chat")) {
            return readChatScreen(ctx, reply, true);
        }
        if (any(cmd, "মেসেজটা অনুবাদ", "মেসেজ অনুবাদ", "অনুবাদ করো",
                "translate")) {
            JSONObject o = lastMessage(ctx);
            if (o == null || o.optString("text").isEmpty()
                    || o.optBoolean("sensitive")) {
                reply.reply("অনুবাদ করার মতো মেসেজ পেলাম না।");
                return true;
            }
            final String text = o.optString("text");
            final String who = o.optString("sender");
            reply.reply("অনুবাদ করছি...");
            new Thread(() -> translate(ctx, who, text, reply)).start();
            return true;
        }

        // Remind to reply later.
        if (any(cmd, "পরে উত্তর দেব", "পরে উত্তর দিব",
                "উত্তর দিতে মনে করিয়ে", "পরে মনে করিয়ে")) {
            JSONObject o = lastMessage(ctx);
            int minutes = parseMinutes(cmd);
            long when = System.currentTimeMillis()
                    + minutes * 60L * 1000L;
            String who = o == null ? "" : o.optString("appLabel") + "-এ "
                    + o.optString("sender") + "-কে ";
            JSONObject item = Store.add(ctx, Store.REMINDERS,
                    who + "উত্তর দাও 💬", when);
            Reminders.schedule(ctx, item.optLong("id"),
                    who + "উত্তর দাও 💬", when);
            reply.reply("ঠিক আছে — " + minutes + " মিনিট পরে "
                    + "মনে করিয়ে দেব: " + who + "উত্তর দিতে।");
            return true;
        }

        // Reply to the last message.
        if (any(cmd, "উত্তর দাও", "উত্তর দেব", "উত্তর দিব", "reply দাও")) {
            JSONObject o = lastMessage(ctx);
            if (o == null) {
                reply.reply("উত্তর দেওয়ার মতো মেসেজ নেই এখনো।");
                return true;
            }
            String inline = afterMarker(raw, "উত্তর লিখো");
            if (inline.isEmpty()) inline = afterMarker(raw, "উত্তর দাও");
            beginReply(ctx, o.optLong("id"));
            if (!inline.isEmpty()
                    && !any(inline.toLowerCase(Locale.ROOT),
                            "বলো", "শোনো")) {
                final String t = inline;
                reply.reply("লিখছি: \"" + t + "\"");
                new Thread(() -> prepareDraft(ctx, t, reply)).start();
            } else {
                reply.reply(o.optString("appLabel") + "-এ "
                        + o.optString("sender")
                        + "-কে কী উত্তর লিখব? মুখে বলো।");
            }
            return true;
        }
        if (cmd.contains("উত্তর লিখো") || cmd.contains("উত্তর লেখো")) {
            JSONObject o = lastMessage(ctx);
            String text = afterMarker(raw, "উত্তর লিখো");
            if (text.isEmpty()) text = afterMarker(raw, "উত্তর লেখো");
            if (o != null && !text.isEmpty()) {
                beginReply(ctx, o.optLong("id"));
                final String t = text;
                reply.reply("লিখছি: \"" + t + "\"");
                new Thread(() -> prepareDraft(ctx, t, reply)).start();
                return true;
            }
        }

        // Quick reply right after a message: "বলো আসছি",
        // "ধন্যবাদ লিখো" — only when a message arrived recently.
        JSONObject recent = lastMessage(ctx);
        boolean recentMsg = recent != null
                && System.currentTimeMillis() - recent.optLong("ts")
                        < 15 * 60 * 1000
                && !recent.optBoolean("replied");
        if (recentMsg && cmd.startsWith("বলো ")) {
            String text = raw.trim().substring(4).trim();
            if (!text.isEmpty()) {
                beginReply(ctx, recent.optLong("id"));
                final String t = text;
                reply.reply("লিখছি: \"" + t + "\"");
                new Thread(() -> prepareDraft(ctx, t, reply)).start();
                return true;
            }
        }
        if (recentMsg && (cmd.endsWith("লিখো") || cmd.endsWith("লেখো"))
                && raw.trim().length() < 40
                && aliasKey(cmd).isEmpty()) {
            String text = raw.trim()
                    .replaceAll("(লিখো|লেখো)\\s*$", "").trim();
            if (!text.isEmpty()) {
                beginReply(ctx, recent.optLong("id"));
                final String t = text;
                reply.reply("লিখছি: \"" + t + "\"");
                new Thread(() -> prepareDraft(ctx, t, reply)).start();
                return true;
            }
        }

        // Compose new: "WhatsApp-এ রহিমকে লিখো আমি আসছি"
        String key = aliasKey(cmd);
        boolean composeVerb = any(cmd, "লিখো", "লেখো", "মেসেজ পাঠাও",
                "message পাঠাও", "মেসেজ দাও");
        if (!key.isEmpty() && composeVerb) {
            return composeNew(ctx, raw, cmd, key, reply);
        }
        return false;
    }

    private static int parseMinutes(String cmd) {
        String t = cmd;
        String bn = "০১২৩৪৫৬৭৮৯";
        StringBuilder sb = new StringBuilder();
        for (char c : t.toCharArray()) {
            int i = bn.indexOf(c);
            sb.append(i >= 0 ? (char) ('0' + i) : c);
        }
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d+)\\s*(মিনিট|minute|min)").matcher(sb);
        if (m.find()) {
            try {
                int v = Integer.parseInt(m.group(1));
                if (v > 0 && v <= 24 * 60) return v;
            } catch (Exception ignored) { }
        }
        if (cmd.contains("এক ঘণ্টা") || cmd.contains("১ ঘণ্টা")) return 60;
        return 30;
    }

    public static String unreadSummary(Context ctx, boolean markRead) {
        JSONArray arr = inbox(ctx);
        List<JSONObject> unread = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && !o.optBoolean("read")) unread.add(o);
        }
        if (unread.isEmpty()) {
            JSONObject last = lastMessage(ctx);
            if (last == null) {
                return "কোনো মেসেজ আসেনি এখনো। মেসেজ সহকারী চালু "
                        + "করতে Menu → 💬 মেসেজ সহকারী।";
            }
            return "নতুন মেসেজ নেই। শেষ মেসেজ: "
                    + last.optString("appLabel") + "-এ "
                    + last.optString("sender") + ": "
                    + last.optString("text");
        }
        StringBuilder sb = new StringBuilder();
        sb.append(unread.size()).append("টা নতুন মেসেজ এসেছে:\n");
        int shown = 0;
        for (JSONObject o : unread) {
            if (shown++ >= 10) {
                sb.append("...আরো আছে, Menu → 💬 মেসেজ সহকারীতে দেখো।");
                break;
            }
            sb.append("• ").append(o.optString("appLabel")).append(" — ")
                    .append(o.optString("sender")).append(": ")
                    .append(o.optString("text")).append("\n");
            if (markRead) markField(ctx, o.optLong("id"), "read");
        }
        sb.append("উত্তর দিতে বলো: উত্তর দাও");
        return sb.toString().trim();
    }

    private static boolean readChatScreen(Context ctx,
                                          AppControl.Reply reply,
                                          boolean summarise) {
        NovaAccessibilityService svc = NovaAccessibilityService.get();
        if (svc == null || !NovaAccessibilityService.isEnabled(ctx)) {
            reply.reply("চ্যাট পড়তে অ্যাপ কন্ট্রোল (Accessibility) "
                    + "চালু করতে হবে — Menu → 💬 মেসেজ সহকারী থেকে "
                    + "চালু করো, তারপর চ্যাট খুলে বলো: এই চ্যাটের "
                    + "মেসেজ পড়ো");
            NovaAccessibilityService.openSettings(ctx);
            return true;
        }
        if (svc.isBankingApp()) {
            reply.reply("এটা ব্যাংক/টাকার অ্যাপ — এখানে চ্যাট পড়ব না।");
            return true;
        }
        List<String> texts = svc.readChatTexts(30);
        if (texts.isEmpty()) {
            reply.reply("স্ক্রিনে চ্যাটের মেসেজ পেলাম না। চ্যাটটা খুলে "
                    + "আবার বলো।");
            return true;
        }
        if (!summarise) {
            StringBuilder sb = new StringBuilder("💬 এই চ্যাটে যা আছে:\n");
            for (String t : texts) sb.append("• ").append(t).append("\n");
            reply.reply(sb.toString().trim());
            return true;
        }
        reply.reply("চ্যাটটা পড়ে সারাংশ বানাচ্ছি...");
        final List<String> copy = new ArrayList<>(texts);
        new Thread(() -> {
            String key = prefs(ctx).getString(
                    SettingsActivity.KEY_GEMINI, "").trim();
            StringBuilder joined = new StringBuilder();
            for (String t : copy) joined.append(t).append("\n");
            if (key.isEmpty()) {
                replyMain(reply, "সারাংশ বানাতে Gemini key লাগবে "
                        + "(Settings)। চ্যাটের লেখা:\n"
                        + joined.toString().trim());
                return;
            }
            try {
                String out = GeminiClient.ask(ctx, key,
                        SettingsActivity.resolveModel(ctx),
                        "Summarise this chat screen in simple Bengali, "
                                + "3-5 short lines: who is talking, main "
                                + "points, anything the user must reply "
                                + "or do. Ignore UI labels.",
                        joined.toString());
                replyMain(reply, out);
            } catch (Exception e) {
                replyMain(reply, "সারাংশ বানাতে পারলাম না। চ্যাটের "
                        + "লেখা:\n" + joined.toString().trim());
            }
        }).start();
        return true;
    }

    private static void translate(Context ctx, String who, String text,
                                  AppControl.Reply reply) {
        String key = prefs(ctx).getString(SettingsActivity.KEY_GEMINI, "")
                .trim();
        if (key.isEmpty()) {
            replyMain(reply, "অনুবাদ করতে Gemini key লাগবে (Settings)।");
            return;
        }
        try {
            String out = GeminiClient.ask(ctx, key,
                    SettingsActivity.resolveModel(ctx),
                    "Translate the message into simple Bengali. If it is "
                            + "already Bengali, translate into simple "
                            + "English. Reply ONLY the translation.",
                    text);
            replyMain(reply, who + "-এর মেসেজের অনুবাদ: " + out.trim());
        } catch (Exception e) {
            replyMain(reply, "অনুবাদ করতে পারলাম না।");
        }
    }

    private static boolean composeNew(Context ctx, String raw, String cmd,
                                      String key, AppControl.Reply reply) {
        String marker = "";
        for (String m : new String[]{"মেসেজ পাঠাও", "message পাঠাও",
                "মেসেজ দাও", "লিখো", "লেখো"}) {
            if (cmd.contains(m)) { marker = m; break; }
        }
        if (marker.isEmpty()) return false;
        int idx = cmd.indexOf(marker);
        String head = raw.substring(0, idx).trim();
        String text = raw.substring(idx + marker.length()).trim()
                .replaceFirst("^[:\\-–—]\\s*", "").trim();
        // Strip app name + filler from head to get the contact.
        String contact = head;
        for (String[] row : ALIASES) {
            for (int i = 1; i < row.length; i++) {
                contact = contact.replaceAll("(?i)" + row[i], " ");
            }
        }
        contact = contact.replaceAll(
                "খুলে|খোলো|খুলো|খোল|open|-এ|তে|মেসেজ|message", " ")
                .replaceAll("\\s+", " ").trim();
        if (contact.endsWith("কে")) {
            contact = contact.substring(0, contact.length() - 2).trim();
        }
        if (contact.endsWith(" কে")) {
            contact = contact.substring(0, contact.length() - 3).trim();
        }
        contact = contact.trim();
        if (contact.length() > 40) contact = "";
        String pkg = packageForKey(key);
        String label = labelForKey(key);
        if (pkg.isEmpty()) {
            reply.reply(label + "-এ নতুন মেসেজ আমি এখনো লিখতে পারি "
                    + "না — মেসেজ এলে উত্তর দিতে পারব।");
            return true;
        }
        targetId = 0;
        targetPkg = pkg;
        targetApp = label;
        targetSender = contact;
        if (text.isEmpty()) {
            setState(2);
            reply.reply(label + "-এ "
                    + (contact.isEmpty() ? "কাকে" : contact + "-কে")
                    + " কী লিখব? মুখে বলো, লিখে অনুমতি নিয়ে পাঠাব।");
            return true;
        }
        final String t = text;
        reply.reply(label + " খুলে "
                + (contact.isEmpty() ? "" : contact + "-কে ")
                + "লিখছি: \"" + t + "\" — পাঠানোর আগে জিজ্ঞেস করব।");
        new Thread(() -> prepareDraft(ctx, t, reply)).start();
        return true;
    }

    public static String timeText(long ts) {
        return new SimpleDateFormat("hh:mm a", Locale.US)
                .format(new Date(ts));
    }
}
