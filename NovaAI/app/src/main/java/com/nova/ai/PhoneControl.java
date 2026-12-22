package com.nova.ai;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.provider.Telephony;
import android.service.notification.StatusBarNotification;
import android.telecom.TelecomManager;
import android.telephony.SmsManager;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v4.3 — কল আর মেসেজ পুরোপুরি মুখে (hands-free calling / SMS /
 * notifications / DND / brightness / Wi-Fi-Bluetooth panel).
 *
 * Routed through SharedCommands, so normal voice, Voice Call and
 * background "Hey Nova" (which opens MainActivity) all share it.
 *
 * Safeguards: a call is dialled, an SMS is sent and notifications
 * are dismissed ONLY after Md's explicit spoken confirmation,
 * checked negation-first through VoiceSafety ("না" anywhere =
 * cancel). OTP/bank SMS and notifications are masked, never read
 * aloud. Incoming calls are never auto-answered — only Md's
 * spoken "কল ধরো" answers, and only where Android allows it.
 */
public class PhoneControl {

    // ---------- pending confirmation state ----------
    private static final int ST_NONE = 0;
    private static final int ST_CONFIRM_CALL = 1;
    private static final int ST_CHOOSE = 2;
    private static final int ST_DICTATE_SMS = 3;
    private static final int ST_CONFIRM_SMS = 4;
    private static final int ST_CONFIRM_DISMISS = 5;
    private static final int ST_AWAIT_NAME = 6;
    private static final int ST_AWAIT_NUMBER = 7;

    private static int state = ST_NONE;
    private static long stateAt = 0;
    private static String pendingPurpose = ""; // "call" | "sms"
    private static String pendingName = "";
    private static String pendingNumber = "";
    private static String pendingBody = "";
    private static String pendingDismissQuery = ""; // "" = all
    private static String pendingDismissLabel = "";
    private static List<Contact> choices = new ArrayList<>();

    private static String ringingCaller = "";
    private static long ringingAt = 0;

    public static void cancelPending() {
        state = ST_NONE;
        pendingPurpose = "";
        pendingName = "";
        pendingNumber = "";
        pendingBody = "";
        pendingDismissQuery = "";
        pendingDismissLabel = "";
        choices = new ArrayList<>();
    }

    public static boolean hasPending() {
        if (state != ST_NONE && System.currentTimeMillis() - stateAt > 180000) cancelPending();
        return state != ST_NONE;
    }

    private static class Contact {
        final String name;
        final String number;
        final int score;
        Contact(String name, String number, int score) {
            this.name = name;
            this.number = number;
            this.score = score;
        }
    }

    private static boolean any(String cmd, String... words) {
        for (String w : words) if (cmd.contains(w)) return true;
        return false;
    }

    // ---------- permissions ----------
    public static boolean hasPerm(Context ctx, String perm) {
        try {
            return ctx.checkSelfPermission(perm)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Exception e) {
            return false;
        }
    }

    /** Ask for a runtime permission if ctx is an Activity. */
    private static boolean requestPerm(Context ctx, String perm, int code) {
        if (ctx instanceof Activity) {
            try {
                ((Activity) ctx).requestPermissions(
                        new String[]{perm}, code);
                return true;
            } catch (Exception ignored) { }
        }
        return false;
    }

    private static void needPerm(Context ctx, AppControl.Reply reply,
                                 String perm, int code, String what) {
        boolean asked = requestPerm(ctx, perm, code);
        reply.reply("এর জন্য " + what + " permission লাগবে। "
                + (asked
                        ? "Screen-এ Allow চাপ দাও, তারপর আবার একই "
                                + "কথাটা বলো। "
                        : "Menu → 🎙 Hands-free control থেকে Allow করো, "
                                + "তারপর আবার বলো। ")
                + "Permission ছাড়া আমি এটা করতে পারব না।");
    }

    // ---------- entry point (via SharedCommands) ----------
    /** Returns true if this was a v4.3 phone command. */
    public static boolean handle(Context ctx, String raw,
                                 AppControl.Reply reply) {
        String cmd = raw.toLowerCase(Locale.ROOT).trim();

        if (handlePending(ctx, raw, reply)) return true;

        // --- incoming call: answer / reject / silence ---
        if (any(cmd, "কল ধরো", "কল রিসিভ", "কলটা ধরো", "answer call",
                "answer the call", "receive call")) {
            answerCall(ctx, reply);
            return true;
        }
        if (any(cmd, "কল কেটে দাও", "কল কাটো", "কলটা কেটে", "কল reject",
                "reject call", "কল ধরব না", "কল ধরবো না")) {
            endCall(ctx, reply);
            return true;
        }
        if (any(cmd, "কল চুপ", "রিং বন্ধ", "রিংটোন বন্ধ", "silence call",
                "silence the call")
                || (cmd.equals("চুপ করো") && isRinging(ctx))) {
            silenceCall(ctx, reply);
            return true;
        }

        // --- read last SMS (before SMS-send detection) ---
        if ((any(cmd, "sms", "এসএমএস", "টেক্সট মেসেজ")
                && any(cmd, "পড়ো", "পড়ো", "শোনাও", "read"))
                || any(cmd, "শেষ sms", "শেষ এসএমএস")) {
            readLastSms(ctx, reply);
            return true;
        }

        // --- notifications read / dismiss ---
        if (any(cmd, "notification", "নোটিফিকেশন")
                && !cmd.contains("reader")) {
            if (any(cmd, "মুছ", "পরিষ্কার", "clear", "dismiss",
                    "সরিয়ে দাও", "সরিয়ে দাও")) {
                askDismiss(ctx, raw, cmd, reply);
                return true;
            }
            if (any(cmd, "পড়ো", "পড়ো", "কী কী", "কি কি", "দেখাও",
                    "বলো", "আছে", "শোনাও", "list", "read")) {
                reply.reply(notificationListText(ctx));
                return true;
            }
        }

        // --- Do Not Disturb ---
        if (any(cmd, "বিরক্ত করো না", "do not disturb", "dnd")) {
            handleDnd(ctx, cmd, reply);
            return true;
        }

        // --- brightness ---
        if (any(cmd, "brightness", "ব্রাইটনেস")
                || (cmd.contains("আলো")
                        && any(cmd, "বাড়াও", "কমাও", "অর্ধেক", "বেশি",
                                "কম করো", "full", "ফুল"))) {
            reply.reply(brightness(ctx, cmd));
            return true;
        }

        // --- Wi-Fi / Bluetooth panel (Android forbids direct toggle) ---
        if (any(cmd, "wifi", "wi-fi", "ওয়াইফাই", "ওয়াইফাই")
                && any(cmd, "বন্ধ", "চালু", "খোলো", "খুলো", "on", "off",
                        "panel")) {
            openWifiPanel(ctx, reply);
            return true;
        }
        if (any(cmd, "bluetooth", "ব্লুটুথ")
                && any(cmd, "বন্ধ", "চালু", "খোলো", "খুলো", "on", "off")) {
            openBluetooth(ctx, reply);
            return true;
        }

        // --- send SMS by voice ---
        if (any(cmd, "sms", "এসএমএস")
                && any(cmd, "পাঠাও", "পাঠিয়ে", "পাঠিয়ে", "লিখো",
                        "লেখো", "send")) {
            startSms(ctx, raw, cmd, reply);
            return true;
        }

        // --- call by name / number (never "ভয়েস কল" = Voice Call) ---
        if (!any(cmd, "ভয়েস কল", "voice call")
                && (any(cmd, "কল করো", "কল দাও", "কল লাগাও",
                        "ফোন করো", "ফোন দাও", "call করো", "call দাও")
                        || cmd.startsWith("call "))) {
            startCall(ctx, raw, cmd, reply);
            return true;
        }
        return false;
    }

    // ---------- pending answers ----------
    private static boolean handlePending(Context ctx, String raw,
                                         AppControl.Reply reply) {
        if (!hasPending()) return false;
        String norm = VoiceSafety.normalize(raw);

        if (state == ST_DICTATE_SMS) {
            if (norm.equals("না") || norm.equals("বাতিল")
                    || VoiceSafety.isStopPhrase(raw)) {
                cancelPending();
                reply.reply("বাতিল করলাম, SMS পাঠাইনি।");
                return true;
            }
            pendingBody = raw.trim();
            state = ST_CONFIRM_SMS; stateAt = System.currentTimeMillis();
            reply.reply(smsConfirmText());
            return true;
        }

        if (state == ST_AWAIT_NAME) {
            if (norm.equals("না") || norm.equals("বাতিল")
                    || VoiceSafety.isStopPhrase(raw)) {
                cancelPending();
                reply.reply("বাতিল করলাম।");
                return true;
            }
            String name = cleanName(raw);
            String purpose = pendingPurpose;
            String body = pendingBody;
            cancelPending();
            resolveRecipient(ctx, name, purpose, body, reply);
            return true;
        }

        if (state == ST_AWAIT_NUMBER) {
            String num = extractNumber(raw);
            if (num.isEmpty()) {
                if (VoiceSafety.isNo(raw)
                        || VoiceSafety.isStopPhrase(raw)) {
                    cancelPending();
                    reply.reply("বাতিল করলাম।");
                    return true;
                }
                reply.reply("নম্বরটা বুঝলাম না। পুরো নম্বরটা আস্তে "
                        + "আস্তে বলো, যেমন ০১৭...। বাতিল করতে বলো: না");
                return true;
            }
            String purpose = pendingPurpose;
            String body = pendingBody;
            cancelPending();
            confirmRecipient(ctx, "", num, purpose, body, reply);
            return true;
        }

        if (state == ST_CHOOSE) {
            if (VoiceSafety.isNo(raw) || VoiceSafety.isStopPhrase(raw)) {
                cancelPending();
                reply.reply("বাতিল করলাম।");
                return true;
            }
            Contact picked = pickChoice(raw);
            if (picked == null) {
                reply.reply("বুঝলাম না কোনজন। নম্বর বলো — "
                        + choiceListText()
                        + " বাতিল করতে বলো: না");
                return true;
            }
            String purpose = pendingPurpose;
            String body = pendingBody;
            cancelPending();
            confirmRecipient(ctx, picked.name, picked.number,
                    purpose, body, reply);
            return true;
        }

        // Confirmation states: negation anywhere = cancel, always.
        if (VoiceSafety.isNo(raw) || VoiceSafety.isStopPhrase(raw)) {
            int was = state;
            cancelPending();
            reply.reply(was == ST_CONFIRM_SMS
                    ? "বাতিল করলাম, SMS পাঠাইনি।"
                    : was == ST_CONFIRM_CALL
                            ? "বাতিল করলাম, কল করিনি।"
                            : "বাতিল করলাম, notification মোছিনি।");
            return true;
        }
        if (!VoiceSafety.isYes(raw)) {
            reply.reply(state == ST_CONFIRM_SMS
                    ? "পাঠাব কিনা বুঝলাম না। " + smsConfirmText()
                    : state == ST_CONFIRM_CALL
                            ? "কল করব কিনা বুঝলাম না। "
                                    + callConfirmText(ctx)
                            : "মুছব কিনা বুঝলাম না। হ্যাঁ বললে মুছব, "
                                    + "না বললে বাতিল।");
            return true;
        }
        int was = state;
        String name = pendingName;
        String number = pendingNumber;
        String body = pendingBody;
        String query = pendingDismissQuery;
        cancelPending();
        if (was == ST_CONFIRM_CALL) dial(ctx, name, number, reply);
        else if (was == ST_CONFIRM_SMS) sendSms(ctx, name, number, body, reply);
        else if (was == ST_CONFIRM_DISMISS) {
            int n = dismissNotifications(ctx, query);
            reply.reply(n < 0
                    ? "Notification access নেই বলে মুছতে পারলাম না। "
                            + "Menu → 🎙 Hands-free control থেকে Allow করো।"
                    : n == 0
                            ? "মোছার মতো notification পেলাম না।"
                            : "🗑 " + n + "টা notification মুছে দিলাম।");
        }
        return true;
    }

    // ---------- call by name / number ----------
    private static void startCall(Context ctx, String raw, String cmd,
                                  AppControl.Reply reply) {
        String num = extractNumber(raw);
        if (!num.isEmpty()) {
            confirmRecipient(ctx, "", num, "call", "", reply);
            return;
        }
        String name = raw;
        String[] verbs = {"কল করো", "কল দাও", "কল লাগাও", "ফোন করো",
                "ফোন দাও", "call করো", "call দাও",
                "প্লিজ", "please", "নম্বরে", "নাম্বারে"};
        for (String v : verbs) {
            name = name.replaceAll("(?i)" + Pattern.quote(v), " ");
        }
        StringBuilder kept = new StringBuilder();
        for (String tok : name.trim().split("\\s+")) {
            String low = tok.toLowerCase(Locale.ROOT);
            if (low.equals("কল") || low.equals("ফোন")
                    || low.equals("call")) {
                continue;
            }
            if (kept.length() > 0) kept.append(' ');
            kept.append(tok);
        }
        name = cleanName(kept.toString());
        if (name.isEmpty()) {
            state = ST_AWAIT_NAME; stateAt = System.currentTimeMillis();
            pendingPurpose = "call";
            pendingBody = "";
            reply.reply("কাকে কল করব? নামটা বলো।");
            return;
        }
        if (name.equals("নোভা") || name.equalsIgnoreCase("nova")) {
            reply.reply("আমাকে কল করতে বলো: ভয়েস কল। অন্য কাউকে "
                    + "কল করতে বলো যেমন: রহিমকে কল করো");
            return;
        }
        resolveRecipient(ctx, name, "call", "", reply);
    }

    private static void startSms(Context ctx, String raw, String cmd,
                                 AppControl.Reply reply) {
        if (!hasPerm(ctx, Manifest.permission.SEND_SMS)) {
            needPerm(ctx, reply, Manifest.permission.SEND_SMS, 434,
                    "SMS পাঠানোর");
            return;
        }
        // "<name>কে SMS পাঠাও <body>" — split at the sms keyword.
        int idx = indexOfSms(cmd);
        String before = idx > 0 ? raw.substring(0, idx).trim() : "";
        String after = idx >= 0
                ? raw.substring(idx + smsKeywordLen(cmd, idx)).trim() : raw;
        after = stripSmsVerbs(after);
        String body = after;
        String recipient = cleanName(before);
        if (recipient.isEmpty()) {
            state = ST_AWAIT_NAME; stateAt = System.currentTimeMillis();
            pendingPurpose = "sms";
            pendingBody = body;
            reply.reply("কাকে SMS পাঠাব? নামটা বলো।");
            return;
        }
        String num = extractNumber(before);
        if (!num.isEmpty()) {
            confirmRecipient(ctx, "", num, "sms", body, reply);
            return;
        }
        resolveRecipient(ctx, recipient, "sms", body, reply);
    }

    private static int indexOfSms(String cmd) {
        int a = cmd.indexOf("sms");
        int b = cmd.indexOf("এসএমএস");
        if (a < 0) return b;
        if (b < 0) return a;
        return Math.min(a, b);
    }

    private static int smsKeywordLen(String cmd, int idx) {
        return cmd.startsWith("এসএমএস", idx) ? "এসএমএস".length() : 3;
    }

    private static String stripSmsVerbs(String s) {
        String out = s.trim();
        String[] verbs = {"পাঠিয়ে দাও", "পাঠিয়ে দাও", "পাঠাও",
                "পাঠিয়ে", "পাঠিয়ে", "লিখো", "লেখো", "বলো", "send"};
        boolean changed = true;
        while (changed) {
            changed = false;
            String low = out.toLowerCase(Locale.ROOT);
            for (String v : verbs) {
                if (low.startsWith(v)) {
                    out = out.substring(v.length()).trim()
                            .replaceFirst("^[:\\-–—]\\s*", "").trim();
                    changed = true;
                    break;
                }
            }
        }
        return out;
    }

    /** Find the contact, then confirm / choose / offer a number. */
    private static void resolveRecipient(Context ctx, String name,
                                         String purpose, String body,
                                         AppControl.Reply reply) {
        if (!hasPerm(ctx, Manifest.permission.READ_CONTACTS)) {
            needPerm(ctx, reply, Manifest.permission.READ_CONTACTS, 430,
                    "contacts পড়ার");
            return;
        }
        List<Contact> found = searchContacts(ctx, name);
        if (found.isEmpty()) {
            state = ST_AWAIT_NUMBER; stateAt = System.currentTimeMillis();
            pendingPurpose = purpose;
            pendingBody = body;
            reply.reply("'" + name + "' নামে contacts-এ কাউকে "
                    + "পেলাম না। নম্বরটা মুখে বললে সেটাতেই "
                    + ("sms".equals(purpose) ? "SMS পাঠাতে" : "কল করতে")
                    + " পারি — নম্বর বলো, নয়তো বলো: না");
            return;
        }
        Contact top = found.get(0);
        boolean clear = found.size() == 1
                || top.score >= found.get(1).score + 15;
        if (clear) {
            confirmRecipient(ctx, top.name, top.number, purpose, body,
                    reply);
            return;
        }
        List<Contact> shortList = new ArrayList<>();
        for (Contact c : found) {
            if (c.score >= top.score - 20 && shortList.size() < 5) {
                shortList.add(c);
            }
        }
        state = ST_CHOOSE; stateAt = System.currentTimeMillis();
        pendingPurpose = purpose;
        pendingBody = body;
        choices = shortList;
        reply.reply("এক নামে কয়েকজন পেলাম। কোনজন? "
                + choiceListText() + " নম্বরটা বলো, যেমন: ১");
    }

    private static String choiceListText() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < choices.size(); i++) {
            Contact c = choices.get(i);
            sb.append(i + 1).append(") ").append(c.name)
                    .append(" — ").append(c.number).append("। ");
        }
        return sb.toString().trim();
    }

    private static Contact pickChoice(String raw) {
        String en = bnDigitsToEn(raw.toLowerCase(Locale.ROOT));
        String[] ordinals = {"প্রথম", "দ্বিতীয়", "দ্বিতীয়", "তৃতীয়",
                "তৃতীয়", "চতুর্থ", "পঞ্চম"};
        for (int i = 0; i < ordinals.length && i < choices.size(); i++) {
            if (en.contains(ordinals[i])) return choices.get(i);
        }
        String[] numWords = {"এক", "দুই", "তিন", "চার", "পাঁচ",
                "one", "two", "three", "four", "five"};
        Matcher m = Pattern.compile("\\b([1-5])\\b").matcher(en);
        if (m.find()) {
            int n = Integer.parseInt(m.group(1));
            if (n >= 1 && n <= choices.size()) return choices.get(n - 1);
        }
        String norm = VoiceSafety.normalize(raw);
        for (int i = 0; i < numWords.length; i++) {
            int idx = i % 5;
            if (idx < choices.size()
                    && (" " + norm + " ").contains(" " + numWords[i] + " ")) {
                return choices.get(idx);
            }
        }
        for (Contact c : choices) {
            String cn = VoiceSafety.normalize(c.name);
            if (!cn.isEmpty() && (norm.contains(cn) || cn.contains(norm))) {
                return c;
            }
        }
        return null;
    }

    private static void confirmRecipient(Context ctx, String name,
                                         String number, String purpose,
                                         String body,
                                         AppControl.Reply reply) {
        pendingName = name == null ? "" : name;
        pendingNumber = number;
        pendingBody = body == null ? "" : body;
        if ("sms".equals(purpose)) {
            if (pendingBody.isEmpty()) {
                state = ST_DICTATE_SMS; stateAt = System.currentTimeMillis();
                reply.reply("📩 " + whoText() + " — কী লিখব? "
                        + "মেসেজটা বলো। বাতিল করতে বলো: না");
                return;
            }
            state = ST_CONFIRM_SMS; stateAt = System.currentTimeMillis();
            reply.reply(smsConfirmText());
        } else {
            state = ST_CONFIRM_CALL; stateAt = System.currentTimeMillis();
            reply.reply(callConfirmText(ctx));
        }
    }

    private static String whoText() {
        return pendingName.isEmpty()
                ? "নম্বর " + pendingNumber
                : pendingName + " (" + pendingNumber + ")";
    }

    private static String callConfirmText(Context ctx) {
        String base = "📞 " + whoText() + " — নম্বরটা শোনো: "
                + spokenDigits(pendingNumber) + "। ";
        return base + (hasPerm(ctx, Manifest.permission.CALL_PHONE)
                ? "হ্যাঁ বললেই কল যাবে। না বললে বাতিল।"
                : "হ্যাঁ বললে dialer খুলবে, কল বাটনে তোমাকে চাপ "
                        + "দিতে হবে। সরাসরি কলের জন্য Menu → "
                        + "🎙 Hands-free control থেকে কল permission "
                        + "Allow করো। না বললে বাতিল।");
    }

    private static String smsConfirmText() {
        return "📩 " + whoText() + "-কে SMS পাঠাব: \""
                + pendingBody + "\"। পাঠাও বা হ্যাঁ বললেই পাঠাব, "
                + "না বললে বাতিল। SMS-এ operator অনুযায়ী টাকা "
                + "কাটতে পারে।";
    }

    private static void dial(Context ctx, String name, String number,
                             AppControl.Reply reply) {
        try {
            boolean direct = hasPerm(ctx, Manifest.permission.CALL_PHONE);
            Intent i = new Intent(direct
                    ? Intent.ACTION_CALL : Intent.ACTION_DIAL,
                    Uri.parse("tel:" + Uri.encode(number)));
            if (!(ctx instanceof Activity)) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            ctx.startActivity(i);
            reply.reply(direct
                    ? "📞 কল করছি: "
                            + (name.isEmpty() ? number : name)
                    : "📞 Dialer খুললাম " + number
                            + " নম্বরসহ — কল বাটনে চাপ দাও।");
        } catch (Exception e) {
            reply.reply("কল শুরু করতে পারলাম না। নম্বরটা দেখে "
                    + "নিজে dial করো: " + number);
        }
    }

    private static void sendSms(Context ctx, String name, String number,
                                String body, AppControl.Reply reply) {
        if (!hasPerm(ctx, Manifest.permission.SEND_SMS)) {
            needPerm(ctx, reply, Manifest.permission.SEND_SMS, 434,
                    "SMS পাঠানোর");
            return;
        }
        try {
            SmsManager sm = Build.VERSION.SDK_INT >= 31
                    ? ctx.getSystemService(SmsManager.class)
                    : SmsManager.getDefault();
            if (sm == null) throw new IllegalStateException("no sms");
            ArrayList<String> parts = sm.divideMessage(body);
            if (parts.size() > 1) {
                sm.sendMultipartTextMessage(number, null, parts,
                        null, null);
            } else {
                sm.sendTextMessage(number, null, body, null, null);
            }
            reply.reply("📩 SMS পাঠানোর জন্য দিলাম: "
                    + (name.isEmpty() ? number : name) + " ✓");
        } catch (Exception e) {
            reply.reply("SMS পাঠাতে পারলাম না। ফোনে network/SIM "
                    + "আছে কিনা দেখো, নয়তো SMS app থেকে নিজে পাঠাও।");
        }
    }

    private static void readLastSms(Context ctx, AppControl.Reply reply) {
        if (!hasPerm(ctx, Manifest.permission.READ_SMS)) {
            needPerm(ctx, reply, Manifest.permission.READ_SMS, 435,
                    "SMS পড়ার");
            return;
        }
        Cursor cur = null;
        try {
            cur = ctx.getContentResolver().query(
                    Telephony.Sms.Inbox.CONTENT_URI,
                    new String[]{"address", "body", "date"},
                    null, null, "date DESC");
            if (cur == null || !cur.moveToFirst()) {
                reply.reply("Inbox-এ কোনো SMS পেলাম না।");
                return;
            }
            String address = cur.getString(0);
            String body = cur.getString(1);
            long date = cur.getLong(2);
            if (address == null) address = "";
            if (body == null) body = "";
            if (MessageAssistant.isSensitive(address, body)) {
                reply.reply("শেষ SMS-টা OTP/ব্যাংকের মতো গোপন মনে "
                        + "হচ্ছে, তাই মুখে পড়ছি না। নিজে SMS "
                        + "app-এ দেখে নাও।");
                return;
            }
            String sender = contactNameForNumber(ctx, address);
            String when = date > 0
                    ? new SimpleDateFormat("dd MMM, hh:mm a",
                            Locale.US).format(new Date(date))
                    : "";
            reply.reply("📩 শেষ SMS — "
                    + (sender.isEmpty() ? address
                            : sender + " (" + address + ")")
                    + (when.isEmpty() ? "" : ", " + when)
                    + ":\n\"" + body + "\"");
        } catch (Exception e) {
            reply.reply("SMS পড়তে পারলাম না — permission Allow "
                    + "আছে কিনা Menu → 🎙 Hands-free control-এ দেখো।");
        } finally {
            if (cur != null) cur.close();
        }
    }

    private static String contactNameForNumber(Context ctx, String number) {
        if (number == null || number.isEmpty()
                || !hasPerm(ctx, Manifest.permission.READ_CONTACTS)) {
            return "";
        }
        Cursor cur = null;
        try {
            Uri uri = Uri.withAppendedPath(
                    ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                    Uri.encode(number));
            cur = ctx.getContentResolver().query(uri,
                    new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME},
                    null, null, null);
            if (cur != null && cur.moveToFirst()) {
                String name = cur.getString(0);
                return name == null ? "" : name;
            }
        } catch (Exception ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        return "";
    }

    // ---------- contacts search ----------
    private static List<Contact> searchContacts(Context ctx, String query) {
        List<Contact> out = new ArrayList<>();
        List<String> terms = aliasTerms(query);
        Cursor cur = null;
        try {
            cur = ctx.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                            ContactsContract.CommonDataKinds.Phone.NUMBER},
                    null, null, null);
            if (cur == null) return out;
            List<String> seen = new ArrayList<>();
            int scanned = 0;
            while (cur.moveToNext() && scanned++ < 5000 && out.size() < 20) {
                String name = cur.getString(0);
                String number = cur.getString(1);
                if (name == null || number == null) continue;
                number = number.trim();
                if (number.isEmpty()) continue;
                int score = 0;
                for (String term : terms) {
                    score = Math.max(score, matchScore(name, term));
                }
                if (score < 55) continue;
                String key = name.toLowerCase(Locale.ROOT) + "|"
                        + number.replaceAll("[^0-9+]", "");
                if (seen.contains(key)) continue;
                seen.add(key);
                out.add(new Contact(name.trim(), number, score));
            }
        } catch (Exception ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        Collections.sort(out, (a, b) -> Integer.compare(b.score, a.score));
        return out;
    }

    private static List<String> aliasTerms(String query) {
        List<String> terms = new ArrayList<>();
        String q = query.trim();
        terms.add(q);
        String low = q.toLowerCase(Locale.ROOT);
        if (any(low, "আম্মু", "আম্মা") || low.equals("মা")) {
            addAll(terms, "ammu", "amma", "mom", "mother",
                    "আম্মু", "আম্মা", "মা");
        } else if (any(low, "আব্বু", "আব্বা", "বাবা")) {
            addAll(terms, "abbu", "abba", "baba", "dad", "father",
                    "আব্বু", "বাবা");
        } else if (any(low, "ভাইয়া", "ভাইয়া") || low.equals("ভাই")) {
            addAll(terms, "bhaiya", "bhai", "ভাইয়া", "ভাই");
        } else if (low.equals("আপু") || low.equals("বোন")) {
            addAll(terms, "apu", "bon", "sister", "আপু", "বোন");
        } else if (any(low, "স্ত্রী", "বউ")) {
            addAll(terms, "wife", "স্ত্রী", "বউ");
        } else if (any(low, "স্বামী", "জামাই")) {
            addAll(terms, "husband", "স্বামী", "জামাই");
        } else if (low.equals("বন্ধু")) {
            addAll(terms, "friend", "বন্ধু");
        }
        return terms;
    }

    private static void addAll(List<String> list, String... items) {
        for (String s : items) if (!list.contains(s)) list.add(s);
    }

    private static int matchScore(String contactName, String term) {
        String name = VoiceSafety.normalize(contactName);
        String t = VoiceSafety.normalize(term);
        if (name.isEmpty() || t.isEmpty()) return 0;
        if (name.equals(t)) return 100;
        String[] tokens = name.split(" ");
        for (String tok : tokens) {
            if (tok.equals(t)) return 88;
        }
        if (t.length() <= 2) return 0; // "মা"/"ma": exact token only
        if (name.startsWith(t)) return 85;
        if (t.startsWith(name)) return 80;
        if (name.contains(t)) return 72;
        if (t.contains(name)) return 68;
        if (isAscii(name) && isAscii(t) && t.length() >= 4) {
            int best = 99;
            for (String tok : tokens) {
                best = Math.min(best, levenshtein(tok, t));
            }
            if (best == 1) return 66;
            if (best == 2) return 58;
        }
        return 0;
    }

    private static boolean isAscii(String s) {
        for (char c : s.toCharArray()) if (c > 127) return false;
        return true;
    }

    private static int levenshtein(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] curr = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            curr[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1,
                        prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[b.length()];
    }

    // ---------- name / number parsing ----------
    /** "রহিমকে" -> "রহিম", "রহিমের কাছে" -> "রহিম", trim junk. */
    private static String cleanName(String raw) {
        String s = raw == null ? "" : raw.trim();
        s = s.replaceAll("[।.!?,;:\"]", " ").replaceAll("\\s+", " ").trim();
        StringBuilder kept = new StringBuilder();
        for (String tok : s.split(" ")) {
            String low = tok.toLowerCase(Locale.ROOT);
            if (low.equals("নোভা") || low.equals("nova")
                    || low.equals("হেই") || low.equals("hey")) {
                continue;
            }
            if (kept.length() > 0) kept.append(' ');
            kept.append(tok);
        }
        s = kept.toString().trim();
        String[] tails = {"এর কাছে", "কাছে", "নম্বরে", "নাম্বারে",
                "কে", "এর"};
        boolean changed = true;
        while (changed && !s.isEmpty()) {
            changed = false;
            for (String tail : tails) {
                if (s.endsWith(" " + tail)) {
                    s = s.substring(0, s.length() - tail.length() - 1)
                            .trim();
                    changed = true;
                } else if (s.endsWith(tail) && s.length() > tail.length() + 1
                        && (tail.equals("কে") || tail.equals("এর"))) {
                    s = s.substring(0, s.length() - tail.length()).trim();
                    changed = true;
                }
            }
        }
        return s.trim();
    }

    private static String bnDigitsToEn(String t) {
        String bn = "০১২৩৪৫৬৭৮৯";
        StringBuilder sb = new StringBuilder();
        for (char c : t.toCharArray()) {
            int i = bn.indexOf(c);
            sb.append(i >= 0 ? (char) ('0' + i) : c);
        }
        return sb.toString();
    }

    /** Spoken/written phone number, or "" if none is clear. */
    private static String extractNumber(String raw) {
        String en = bnDigitsToEn(raw);
        Matcher m = Pattern.compile("\\+?\\d[\\d\\s\\-]{5,}\\d").matcher(en);
        while (m.find()) {
            String digits = m.group().replaceAll("[\\s\\-]", "");
            String only = digits.replace("+", "");
            if (only.length() >= 7 && only.length() <= 15) return digits;
        }
        // Digit words: "শূন্য এক সাত ..." (need a long run).
        String[] bnWords = {"শূন্য", "এক", "দুই", "তিন", "চার", "পাঁচ",
                "ছয়", "ছয়", "সাত", "আট", "নয়", "নয়"};
        int[] bnVals = {0, 1, 2, 3, 4, 5, 6, 6, 7, 8, 9, 9};
        String[] enWords = {"zero", "one", "two", "three", "four",
                "five", "six", "seven", "eight", "nine"};
        String[] tokens = VoiceSafety.normalize(raw).split(" ");
        StringBuilder run = new StringBuilder();
        String best = "";
        for (String tok : tokens) {
            int v = -1;
            for (int i = 0; i < bnWords.length; i++) {
                if (tok.equals(bnWords[i])) v = bnVals[i];
            }
            for (int i = 0; i < enWords.length; i++) {
                if (tok.equals(enWords[i])) v = i;
            }
            if (v >= 0) {
                run.append(v);
                if (run.length() > best.length()) best = run.toString();
            } else {
                run.setLength(0);
            }
        }
        return best.length() >= 7 && best.length() <= 15 ? best : "";
    }

    private static String spokenDigits(String number) {
        String[] words = {"শূন্য", "এক", "দুই", "তিন", "চার", "পাঁচ",
                "ছয়", "সাত", "আট", "নয়"};
        StringBuilder sb = new StringBuilder();
        for (char c : bnDigitsToEn(number).toCharArray()) {
            if (c >= '0' && c <= '9') {
                if (sb.length() > 0) sb.append(' ');
                sb.append(words[c - '0']);
            } else if (c == '+') {
                if (sb.length() > 0) sb.append(' ');
                sb.append("প্লাস");
            }
        }
        return sb.toString();
    }

    // ---------- incoming call ----------
    public static boolean isCallNotification(StatusBarNotification sbn) {
        try {
            if (sbn == null || sbn.getNotification() == null) return false;
            String cat = sbn.getNotification().category;
            if (Notification.CATEGORY_CALL.equals(cat)) return true;
            String pkg = sbn.getPackageName() == null
                    ? "" : sbn.getPackageName().toLowerCase(Locale.ROOT);
            return sbn.isOngoing()
                    && (pkg.contains("dialer") || pkg.contains("incallui")
                            || pkg.contains("telecom"));
        } catch (Exception e) {
            return false;
        }
    }

    /** Caller text from a call notification (name and/or number). */
    public static String callerFromNotification(
            StatusBarNotification sbn) {
        try {
            android.os.Bundle ex = sbn.getNotification().extras;
            String title = charSeq(ex, Notification.EXTRA_TITLE);
            String text = charSeq(ex, Notification.EXTRA_TEXT);
            StringBuilder sb = new StringBuilder();
            if (!title.isEmpty()) sb.append(title);
            if (!text.isEmpty()
                    && !text.toLowerCase(Locale.ROOT)
                            .contains("incoming")
                    && !text.contains("কল আসছে")) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(text);
            }
            return sb.toString().trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static String charSeq(android.os.Bundle ex, String key) {
        if (ex == null) return "";
        CharSequence cs = ex.getCharSequence(key);
        return cs == null ? "" : cs.toString().trim();
    }

    public static void noteRinging(String caller) {
        ringingCaller = caller == null ? "" : caller;
        ringingAt = System.currentTimeMillis();
    }

    public static void clearRinging() {
        ringingCaller = "";
        ringingAt = 0;
    }

    public static boolean isRinging(Context ctx) {
        if (ringingAt > 0
                && System.currentTimeMillis() - ringingAt < 90000) {
            return true;
        }
        try {
            AudioManager am = (AudioManager)
                    ctx.getSystemService(Context.AUDIO_SERVICE);
            return am != null
                    && am.getMode() == AudioManager.MODE_RINGTONE;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean inCallOrRinging(Context ctx) {
        if (isRinging(ctx)) return true;
        try {
            AudioManager am = (AudioManager)
                    ctx.getSystemService(Context.AUDIO_SERVICE);
            int mode = am == null ? AudioManager.MODE_NORMAL : am.getMode();
            return mode == AudioManager.MODE_IN_CALL
                    || mode == AudioManager.MODE_IN_COMMUNICATION;
        } catch (Exception e) {
            return false;
        }
    }

    private static void answerCall(Context ctx, AppControl.Reply reply) {
        if (Build.VERSION.SDK_INT < 26) {
            reply.reply("এই ফোনের Android পুরোনো — মুখে বলে কল "
                    + "ধরা যাবে না। স্ক্রিনে চাপ দিয়ে ধরো।");
            return;
        }
        if (!isRinging(ctx)) {
            reply.reply("এখন কোনো কল বাজছে বলে বুঝছি না। কল এলে "
                    + "বলো: কল ধরো");
            return;
        }
        if (!hasPerm(ctx, Manifest.permission.ANSWER_PHONE_CALLS)) {
            needPerm(ctx, reply, Manifest.permission.ANSWER_PHONE_CALLS,
                    432, "কল ধরার");
            return;
        }
        try {
            TelecomManager tm = (TelecomManager)
                    ctx.getSystemService(Context.TELECOM_SERVICE);
            if (tm == null) throw new IllegalStateException("no telecom");
            tm.acceptRingingCall();
            clearRinging();
            reply.reply("📞 কল ধরলাম। কথা বলো।");
        } catch (Exception e) {
            reply.reply("কল ধরতে পারলাম না — এই ফোনে হয়তো "
                    + "default dialer ছাড়া মুখে কল ধরা যায় না। "
                    + "স্ক্রিনে চাপ দিয়ে ধরো।");
        }
    }

    private static void endCall(Context ctx, AppControl.Reply reply) {
        if (Build.VERSION.SDK_INT < 28) {
            reply.reply("এই ফোনের Android পুরোনো — মুখে বলে কল "
                    + "কাটা যাবে না। স্ক্রিনে চাপ দাও।");
            return;
        }
        if (!inCallOrRinging(ctx)) {
            reply.reply("এখন কোনো কল চলছে বা বাজছে বলে বুঝছি না।");
            return;
        }
        if (!hasPerm(ctx, Manifest.permission.ANSWER_PHONE_CALLS)) {
            needPerm(ctx, reply, Manifest.permission.ANSWER_PHONE_CALLS,
                    432, "কল কাটার");
            return;
        }
        try {
            TelecomManager tm = (TelecomManager)
                    ctx.getSystemService(Context.TELECOM_SERVICE);
            boolean ok = tm != null && tm.endCall();
            clearRinging();
            reply.reply(ok ? "📞 কল কেটে দিলাম।"
                    : "কল কাটতে পারলাম না — স্ক্রিনে চাপ দিয়ে কাটো।");
        } catch (Exception e) {
            reply.reply("কল কাটতে পারলাম না — এই ফোনে হয়তো "
                    + "default dialer ছাড়া হয় না। স্ক্রিনে চাপ দাও।");
        }
    }

    private static void silenceCall(Context ctx, AppControl.Reply reply) {
        if (!isRinging(ctx)) {
            reply.reply("এখন কোনো কল বাজছে বলে বুঝছি না।");
            return;
        }
        boolean done = false;
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                TelecomManager tm = (TelecomManager)
                        ctx.getSystemService(Context.TELECOM_SERVICE);
                if (tm != null) {
                    tm.silenceRinger();
                    done = true;
                }
            } catch (Exception ignored) { }
        }
        if (!done) {
            try {
                AudioManager am = (AudioManager)
                        ctx.getSystemService(Context.AUDIO_SERVICE);
                am.adjustStreamVolume(AudioManager.STREAM_RING,
                        AudioManager.ADJUST_MUTE, 0);
                done = true;
            } catch (Exception ignored) { }
        }
        reply.reply(done
                ? "🔇 রিং চুপ করিয়ে দিলাম। কলটা এখনো বাজছে — "
                        + "ধরতে বলো: কল ধরো, কাটতে বলো: কল কেটে দাও"
                : "রিং চুপ করাতে পারলাম না — Volume বাটনে চাপ দাও।");
    }

    // ---------- notifications ----------
    private static List<StatusBarNotification> activeNotifications(
            Context ctx) {
        List<StatusBarNotification> out = new ArrayList<>();
        NovaNotificationListener svc = NovaNotificationListener.getInstance();
        if (svc == null) return out;
        try {
            StatusBarNotification[] all = svc.getActiveNotifications();
            if (all == null) return out;
            for (StatusBarNotification sbn : all) {
                if (sbn == null) continue;
                if (ctx.getPackageName().equals(sbn.getPackageName())) {
                    continue;
                }
                if (sbn.getNotification() != null
                        && (sbn.getNotification().flags
                                & Notification.FLAG_GROUP_SUMMARY) != 0) {
                    continue;
                }
                out.add(sbn);
            }
        } catch (Exception ignored) { }
        Collections.sort(out, (a, b) ->
                Long.compare(b.getPostTime(), a.getPostTime()));
        return out;
    }

    public static String notificationListText(Context ctx) {
        if (!DeviceControl.hasNotificationAccess(ctx)
                || NovaNotificationListener.getInstance() == null) {
            return "Notification পড়তে Notification access Allow "
                    + "লাগবে। Menu → 🎙 Hands-free control থেকে "
                    + "Allow করে আবার বলো: notification পড়ো";
        }
        List<StatusBarNotification> list = activeNotifications(ctx);
        if (list.isEmpty()) return "এখন কোনো notification নেই।";
        StringBuilder sb = new StringBuilder();
        sb.append("মোট ").append(list.size()).append("টা notification");
        if (list.size() > 8) sb.append(", প্রথম ৮টা পড়ছি");
        sb.append(":\n");
        int n = Math.min(8, list.size());
        for (int i = 0; i < n; i++) {
            StatusBarNotification sbn = list.get(i);
            String app = appLabel(ctx, sbn.getPackageName());
            android.os.Bundle ex = sbn.getNotification() == null
                    ? null : sbn.getNotification().extras;
            String title = charSeq(ex, Notification.EXTRA_TITLE);
            String text = charSeq(ex, Notification.EXTRA_TEXT);
            if (text.isEmpty()) {
                text = charSeq(ex, Notification.EXTRA_BIG_TEXT);
            }
            sb.append(i + 1).append(". ").append(app);
            if (MessageAssistant.isSensitive(app + " " + title, text)) {
                sb.append(" — গোপন মেসেজ (OTP/ব্যাংক হতে পারে), "
                        + "পড়ছি না।\n");
            } else {
                if (!title.isEmpty()) sb.append(" — ").append(title);
                if (!text.isEmpty()) {
                    sb.append(": ").append(truncate(text, 140));
                }
                sb.append("\n");
            }
        }
        sb.append("মুছতে চাইলে বলো: notification মুছে দাও");
        return sb.toString().trim();
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    private static void askDismiss(Context ctx, String raw, String cmd,
                                   AppControl.Reply reply) {
        if (!DeviceControl.hasNotificationAccess(ctx)
                || NovaNotificationListener.getInstance() == null) {
            reply.reply("Notification মুছতে Notification access "
                    + "Allow লাগবে। Menu → 🎙 Hands-free control "
                    + "থেকে Allow করে আবার বলো।");
            return;
        }
        String query = dismissQuery(cmd);
        List<StatusBarNotification> list = activeNotifications(ctx);
        int count = 0;
        for (StatusBarNotification sbn : list) {
            if (sbn.isClearable() && matchesApp(ctx, sbn, query)) count++;
        }
        if (count == 0) {
            reply.reply(query.isEmpty()
                    ? "মোছার মতো notification নেই।"
                    : "'" + query + "'-এর মোছার মতো notification "
                            + "পেলাম না।");
            return;
        }
        state = ST_CONFIRM_DISMISS; stateAt = System.currentTimeMillis();
        pendingDismissQuery = query;
        pendingDismissLabel = query.isEmpty() ? "সব" : query;
        reply.reply("🗑 " + (query.isEmpty()
                        ? "সব " + count + "টা notification"
                        : query + "-এর " + count + "টা notification")
                + " মুছে দেব? হ্যাঁ বললে মুছব, না বললে বাতিল।");
    }

    private static String dismissQuery(String cmd) {
        String q = cmd.replace("notification", " ")
                .replace("নোটিফিকেশন", " ")
                .replace("মুছে দাও", " ").replace("মুছো", " ")
                .replace("মুছে", " ").replace("পরিষ্কার করো", " ")
                .replace("পরিষ্কার", " ").replace("সরিয়ে দাও", " ")
                .replace("সরিয়ে দাও", " ").replace("clear", " ")
                .replace("dismiss", " ").replace("সবগুলো", " ")
                .replace("সব", " ").replace("দাও", " ")
                .replaceAll("\\s+", " ").trim();
        q = q.replaceAll("(-এর|এর)$", "").trim();
        return q;
    }

    private static boolean matchesApp(Context ctx,
                                      StatusBarNotification sbn,
                                      String query) {
        if (query == null || query.isEmpty()) return true;
        String pkg = sbn.getPackageName() == null
                ? "" : sbn.getPackageName().toLowerCase(Locale.ROOT);
        String label = appLabel(ctx, sbn.getPackageName())
                .toLowerCase(Locale.ROOT);
        String q = query.toLowerCase(Locale.ROOT).trim();
        String aliasPkg = "";
        if (any(q, "whatsapp", "হোয়াটসঅ্যাপ")) aliasPkg = "com.whatsapp";
        else if (any(q, "messenger", "মেসেঞ্জার")) {
            aliasPkg = "com.facebook.orca";
        } else if (any(q, "facebook", "ফেসবুক")) {
            aliasPkg = "com.facebook.katana";
        } else if (any(q, "telegram", "টেলিগ্রাম")) {
            aliasPkg = "org.telegram.messenger";
        } else if (any(q, "imo", "ইমো")) aliasPkg = "com.imo.android.imoim";
        else if (any(q, "youtube", "ইউটিউব")) {
            aliasPkg = "com.google.android.youtube";
        } else if (any(q, "gmail", "জিমেইল")) {
            aliasPkg = "com.google.android.gm";
        }
        if (!aliasPkg.isEmpty()) return pkg.equals(aliasPkg);
        return label.contains(q) || pkg.contains(q.replace(" ", ""));
    }

    /** Dismiss clearable notifications. -1 = no listener/access. */
    public static int dismissNotifications(Context ctx, String query) {
        NovaNotificationListener svc = NovaNotificationListener.getInstance();
        if (svc == null || !DeviceControl.hasNotificationAccess(ctx)) {
            return -1;
        }
        int n = 0;
        try {
            for (StatusBarNotification sbn : activeNotifications(ctx)) {
                if (sbn.isClearable() && matchesApp(ctx, sbn, query)) {
                    svc.cancelNotification(sbn.getKey());
                    n++;
                }
            }
        } catch (Exception ignored) { }
        return n;
    }

    private static String appLabel(Context ctx, String pkg) {
        try {
            if (pkg == null || pkg.isEmpty()) return "অন্য app";
            CharSequence label = ctx.getPackageManager()
                    .getApplicationLabel(ctx.getPackageManager()
                            .getApplicationInfo(pkg, 0));
            return label == null ? pkg : label.toString();
        } catch (Exception e) {
            return pkg == null ? "অন্য app" : pkg;
        }
    }

    // ---------- Do Not Disturb ----------
    public static boolean dndAccess(Context ctx) {
        try {
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            return nm != null && nm.isNotificationPolicyAccessGranted();
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean dndOn(Context ctx) {
        try {
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            return nm != null
                    && nm.getCurrentInterruptionFilter()
                            != NotificationManager.INTERRUPTION_FILTER_ALL;
        } catch (Exception e) {
            return false;
        }
    }

    public static void openDndSettings(Context ctx) {
        try {
            Intent i = new Intent(
                    Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
            if (!(ctx instanceof Activity)) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            ctx.startActivity(i);
        } catch (Exception ignored) { }
    }

    /** Returns spoken result; assumes access checked by caller. */
    public static String setDnd(Context ctx, boolean on) {
        if (!dndAccess(ctx)) {
            return "বিরক্ত করো না (Do Not Disturb) চালাতে একবার "
                    + "Settings থেকে Allow লাগবে।";
        }
        try {
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            // PRIORITY: calls/notifications quiet, alarms still ring.
            nm.setInterruptionFilter(on
                    ? NotificationManager.INTERRUPTION_FILTER_PRIORITY
                    : NotificationManager.INTERRUPTION_FILTER_ALL);
            return on
                    ? "🔕 বিরক্ত করো না চালু করলাম — কল আর "
                            + "notification চুপ থাকবে, alarm বাজবে। "
                            + "বন্ধ করতে বলো: বিরক্ত করো না বন্ধ করো"
                    : "🔔 বিরক্ত করো না বন্ধ করলাম — এখন কল আর "
                            + "notification স্বাভাবিকভাবে আসবে।";
        } catch (Exception e) {
            return "বিরক্ত করো না বদলাতে পারলাম না।";
        }
    }

    private static void handleDnd(Context ctx, String cmd,
                                  AppControl.Reply reply) {
        if (any(cmd, "কিনা", "আছে কিনা", "অবস্থা", "status")) {
            reply.reply(dndOn(ctx)
                    ? "🔕 বিরক্ত করো না এখন চালু আছে।"
                    : "🔔 বিরক্ত করো না এখন বন্ধ আছে।");
            return;
        }
        boolean off = any(cmd, "বন্ধ", "off", "খুলে দাও", "চালু করো না");
        if (!dndAccess(ctx)) {
            openDndSettings(ctx);
            reply.reply("বিরক্ত করো না (Do Not Disturb) চালাতে "
                    + "একবার Allow লাগবে। Settings-এর পেজ খুলে "
                    + "দিলাম — NOVA AI খুঁজে Allow/On করো, তারপর "
                    + "ফিরে এসে আবার বলো: বিরক্ত করো না "
                    + (off ? "বন্ধ করো" : "চালু করো"));
            return;
        }
        reply.reply(setDnd(ctx, !off));
    }

    // ---------- brightness ----------
    public static boolean canWriteSettings(Context ctx) {
        try {
            return Settings.System.canWrite(ctx);
        } catch (Exception e) {
            return false;
        }
    }

    public static void openWriteSettings(Context ctx) {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    Uri.parse("package:" + ctx.getPackageName()));
            if (!(ctx instanceof Activity)) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            ctx.startActivity(i);
        } catch (Exception ignored) { }
    }

    /** action words come from the spoken command. */
    public static String brightness(Context ctx, String cmd) {
        if (!canWriteSettings(ctx)) {
            openWriteSettings(ctx);
            return "পুরো ফোনের brightness বদলাতে একবার Allow "
                    + "লাগবে। Settings-এর পেজ খুলে দিলাম — "
                    + "\"Modify system settings\" Allow/On করো, "
                    + "তারপর আবার বলো: brightness বাড়াও";
        }
        try {
            int current = Settings.System.getInt(
                    ctx.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, 128);
            int target;
            String en = bnDigitsToEn(cmd);
            Matcher pct = Pattern.compile("(\\d{1,3})\\s*(%|শতাংশ|percent)")
                    .matcher(en);
            if (pct.find()) {
                int p = Math.max(1, Math.min(100,
                        Integer.parseInt(pct.group(1))));
                target = Math.max(1, p * 255 / 100);
            } else if (any(cmd, "অর্ধেক", "half")) {
                target = 128;
            } else if (any(cmd, "full", "ফুল", "সবচেয়ে বেশি", "পুরো")) {
                target = 255;
            } else if (any(cmd, "কমাও", "কম করো", "down", "less")) {
                target = current - 51;
            } else {
                target = current + 51;
            }
            target = Math.max(1, Math.min(255, target));
            Settings.System.putInt(ctx.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(ctx.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, target);
            int percent = Math.round(target * 100f / 255f);
            return "🔆 Brightness এখন " + percent + "% করে দিলাম।";
        } catch (Exception e) {
            return "Brightness বদলাতে পারলাম না।";
        }
    }

    // ---------- Wi-Fi / Bluetooth (panel only, honest limit) ----------
    private static void openWifiPanel(Context ctx, AppControl.Reply reply) {
        try {
            Intent i;
            if (Build.VERSION.SDK_INT >= 29) {
                i = new Intent(Settings.Panel.ACTION_WIFI);
            } else {
                i = new Intent(Settings.ACTION_WIFI_SETTINGS);
            }
            if (!(ctx instanceof Activity)) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            ctx.startActivity(i);
            reply.reply("📶 Wi-Fi panel খুলে দিলাম। সত্যি কথা: "
                    + "Android কোনো app-কেই সরাসরি Wi-Fi on/off "
                    + "করতে দেয় না — switch-টায় তোমাকে একটা "
                    + "চাপ দিতে হবে।");
        } catch (Exception e) {
            reply.reply("Wi-Fi panel খুলতে পারলাম না। ওপর থেকে "
                    + "টেনে Quick Settings থেকে Wi-Fi বদলাও।");
        }
    }

    private static void openBluetooth(Context ctx, AppControl.Reply reply) {
        try {
            Intent i = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
            if (!(ctx instanceof Activity)) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            ctx.startActivity(i);
            reply.reply("🔵 Bluetooth settings খুলে দিলাম। সত্যি "
                    + "কথা: Android কোনো app-কেই সরাসরি Bluetooth "
                    + "on/off করতে দেয় না — switch-টায় তোমাকে "
                    + "একটা চাপ দিতে হবে।");
        } catch (Exception e) {
            reply.reply("Bluetooth settings খুলতে পারলাম না।");
        }
    }
}
