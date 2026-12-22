package com.nova.ai;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.provider.AlarmClock;
import android.provider.MediaStore;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * NOVA AI v3.7 — App Control commands.
 * "অ্যাপের ভিতরে ঢুকে কাজ" — read screen, click by text, type, scroll,
 * back/home, and multi-step tasks (YouTube search, WhatsApp message,
 * Settings navigation) through NovaAccessibilityService.
 *
 * Safety: Send / pay / delete / confirm is NEVER pressed without Md
 * saying yes first. Banking apps and password fields are refused.
 * "থামো" cancels a running task.
 */
public class AppControl {

    public interface Reply { void reply(String text); }

    private static Runnable pendingAction;
    private static String pendingDesc = "";
    private static long pendingAt = 0;
    private static volatile boolean busy = false; // multi-step task running

    /** True while a multi-step app task runs (voice waits, v3.8). */
    public static boolean isBusy() { return busy; }
    public static boolean hasPending() {
        if (pendingAction != null && System.currentTimeMillis() - pendingAt > 120000) {
            pendingAction = null; pendingDesc = "";
        }
        return pendingAction != null;
    }

    private static void runTask(Runnable r) {
        new Thread(() -> {
            busy = true;
            try { r.run(); } finally { busy = false; }
        }).start();
    }

    private static boolean any(String cmd, String... words) {
        for (String w : words) if (cmd.contains(w)) return true;
        return false;
    }

    private static String after(String raw, String marker) {
        int i = raw.toLowerCase(Locale.ROOT).indexOf(marker);
        if (i < 0) return "";
        return raw.substring(i + marker.length()).trim()
                .replaceFirst("^[:\\-–—]\\s*", "").trim();
    }

    private static String before(String raw, String marker) {
        int i = raw.toLowerCase(Locale.ROOT).indexOf(marker);
        if (i < 0) return raw.trim();
        return raw.substring(0, i).trim();
    }

    private static void replyMain(Reply reply, String text) {
        NovaAccessibilityService.postMain(() -> reply.reply(text));
    }

    private static void needService(Context ctx, Reply reply) {
        reply.reply("অ্যাপের ভিতরে কাজ করতে হলে আগে অ্যাপ কন্ট্রোল "
                + "(Accessibility) চালু করতে হবে — এখন বন্ধ আছে। "
                + "ধাপ: Menu → 🖐 অ্যাপ কন্ট্রোল → চালু করো → "
                + "Installed apps → NOVA AI → On → Allow। "
                + "Accessibility settings খুলে দিলাম।");
        NovaAccessibilityService.openSettings(ctx);
    }

    private static void askConfirm(String desc, Runnable action, Reply reply) {
        pendingAction = action;
        pendingDesc = desc;
        pendingAt = System.currentTimeMillis();
        reply.reply("⚠ " + desc + " — এটা করার আগে তোমার অনুমতি লাগবে। "
                + "করব? বলো: হ্যাঁ / না");
    }

    /** Returns true if this was an app-control command. */
    public static boolean handle(Context ctx, String raw, Reply reply) {
        String cmd = raw.toLowerCase(Locale.ROOT).trim();

        // --- v4.1: Two Stranger draft confirmation wins first ---
        if (TwoStranger.handlePending(ctx, raw, reply)) return true;

        // --- v4.0: Message Assistant pending reply (dictation /
        // "পাঠাও" confirmation) wins over everything else ---
        if (MessageAssistant.handlePending(ctx, raw, reply)) return true;

        // --- v4.4: song-title capture + delete confirmation ---
        // After dictation pendings, so a dictated message is never
        // eaten as a song title or a delete answer.
        if (MusicControl.handlePending(ctx, raw, reply)) return true;
        if (PowerCommands.hasPendingDelete()
                && PowerCommands.handle(ctx, raw, reply)) return true;

        // --- v3.9: Big Task agent ("বড় কাজ: ...") ---
        // v4.2: negation first — "করো না" must never mean yes.
        if (BigTaskEngine.isWaitingConfirm()
                && (VoiceSafety.isNo(raw) || VoiceSafety.isYes(raw))) {
            boolean yes = VoiceSafety.isYes(raw);
            BigTaskEngine.confirm(yes);
            reply.reply(yes ? "ঠিক আছে, করছি..." : "বাতিল করলাম, করিনি।");
            return true;
        }
        if (BigTaskEngine.isWaitingAnswer()
                && !cmd.equals("থামো") && !cmd.equals("stop")
                && !any(cmd, "কী করছো", "কি করছো", "কাজের অবস্থা")) {
            BigTaskEngine.provideAnswer(raw.trim());
            reply.reply("বুঝলাম, এগোচ্ছি...");
            return true;
        }
        if (any(cmd, "কী করছো", "কি করছো", "কী করছ", "কাজের অবস্থা",
                "big task status", "what are you doing")) {
            reply.reply(BigTaskEngine.statusText());
            return true;
        }
        if (BigTaskEngine.isRunning()
                && any(cmd, "কাজ pause", "pause করো", "একটু থামো")) {
            BigTaskEngine.pause();
            reply.reply("বড় কাজটা pause করলাম। আবার শুরু করতে বলো: resume");
            return true;
        }
        if (BigTaskEngine.isRunning()
                && any(cmd, "resume", "আবার শুরু করো", "চালিয়ে যাও")) {
            BigTaskEngine.resume();
            reply.reply("আবার শুরু করলাম ▶");
            return true;
        }
        if (any(cmd, "বড় কাজ", "বড় কাজ", "big task")) {
            String goalText = after(raw, "বড় কাজ");
            if (goalText.isEmpty()) goalText = after(raw, "বড় কাজ");
            if (goalText.isEmpty()) goalText = after(raw, "big task");
            if (goalText.isEmpty()
                    || any(goalText.toLowerCase(Locale.ROOT),
                            "খোলো", "দেখাও", "screen", "মেনু")) {
                Intent i = new Intent(ctx, BigTaskActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                ctx.startActivity(i);
                reply.reply("🎯 বড় কাজের screen খুললাম — লক্ষ্যটা লেখো, "
                        + "বা বলো: বড় কাজ: আজকের খবর জেনে ব্রিফিং বানাও");
                return true;
            }
            if (BigTaskEngine.isRunning()) {
                reply.reply("একটা বড় কাজ ইতিমধ্যে চলছে। অবস্থা জানতে "
                        + "বলো: কী করছো");
                return true;
            }
            BigTaskEngine.start(ctx, goalText);
            reply.reply("🎯 বড় কাজ শুরু করলাম: " + goalText
                    + "\nধাপে ধাপে করছি, progress শুনতে পাবে। "
                    + "থামাতে বলো: থামো");
            return true;
        }

        // --- confirmation answer for a pending dangerous action ---
        // v4.2: check negation BEFORE yes — "করো না" / "পাঠাও না"
        // must never execute the pending action.
        if (hasPending()) {
            if (VoiceSafety.isNo(raw)) {
                pendingAction = null;
                pendingDesc = "";
                NovaAccessibilityService.cancelTask();
                reply.reply("বাতিল করলাম, কিছু করিনি।");
                return true;
            }
            if (VoiceSafety.isYes(raw)) {
                Runnable action = pendingAction;
                String desc = pendingDesc;
                pendingAction = null;
                pendingDesc = "";
                NovaAccessibilityService.log(ctx, "Md অনুমতি দিল: " + desc);
                reply.reply("ঠিক আছে, করছি...");
                new Thread(action).start();
                return true;
            }
            // Any other command: drop the pending action and continue.
            pendingAction = null;
            pendingDesc = "";
        }

        // --- stop running task ---
        if (cmd.equals("থামো") || cmd.equals("stop") || cmd.contains("কাজ থামাও")
                || cmd.contains("stop task")) {
            NovaAccessibilityService.cancelTask();
            BigTaskEngine.cancel();
            PhoneControl.cancelPending();
            MusicControl.cancelPending();
            PowerCommands.cancelPending();
            reply.reply("থামিয়ে দিলাম।");
            return true;
        }

        // --- v4.1: Two Stranger assisted chat commands ---
        if (TwoStranger.handleCommand(ctx, raw, reply)) return true;

        // --- v4.0: Message Assistant commands ---
        if (MessageAssistant.handleCommand(ctx, raw, reply)) return true;

        // v4.5: talking ABOUT being a YouTuber is chat, not a command
        // ("আমি ইউটিউবার হতে চাই" must never open YouTube).
        if (IntentGuard.isYouTuberStatement(raw)) return false;

        // --- v4.4: music/YouTube play + power commands are owned
        // by MusicControl/PowerCommands (Main + Voice Call route
        // there next). Defer so open-any-app cannot swallow the
        // song title ("youtube open করে গান নাম X চালাও").
        if (MusicControl.isMusicIntent(raw)
                || PowerCommands.isPowerIntent(raw)) {
            return false;
        }

        boolean looksLikeControl =
                any(cmd, "স্ক্রিনে কী", "স্ক্রিনে কি", "স্ক্রিন পড়ো", "স্ক্রিন পড়ো",
                        "read screen", "what is on screen", "what's on screen")
                || any(cmd, "চাপ দাও", "click ", "tap ")
                || any(cmd, "স্ক্রল", "scroll")
                || any(cmd, "পিছনে যাও", "পেছনে যাও", "go back", "back যাও")
                || any(cmd, "হোমে যাও", "go home", "recent apps", "রিসেন্ট")
                || (cmd.startsWith("লিখো") || cmd.startsWith("লেখো")
                        || cmd.startsWith("type "))
                || any(cmd, "অ্যাপ কন্ট্রোল চালু", "accessibility চালু");
        boolean youtubeSearch = IntentGuard.mentionsYouTube(raw)
                && any(cmd, "search", "সার্চ", "খোঁজো", "খুঁজো", "খুজো");
        boolean whatsappMsg = IntentGuard.mentionsWhatsApp(raw)
                && any(cmd, "লিখো", "লেখো", "মেসেজ", "message", "পাঠাও");
        boolean settingsNav = any(cmd, "সেটিংসে", "settings-এ", "settings এ")
                && any(cmd, "খোলো", "খুলো", "যাও", "open");
        boolean playFirst = youtubeSearch
                && any(cmd, "চালাও", "play", "প্রথম ভিডিও", "first video");
        boolean screenSummary = any(cmd, "এই অ্যাপে কী", "এই অ্যাপে কি",
                "স্ক্রিন বোঝাও", "স্ক্রিন বুঝিয়ে", "summarise screen",
                "summarize screen", "what is in this app");
        boolean planner = any(cmd, "কাজ করো", "কাজটা করো", "নিজে করো",
                "task করো", "do this task");
        boolean fbSearch = IntentGuard.mentionsFacebook(raw)
                && any(cmd, "search", "সার্চ", "খোঁজো", "খুঁজো");
        boolean chromeSearch = any(cmd, "chrome", "ক্রোম", "google-এ",
                "google এ", "গুগলে", "গুগল-এ")
                && any(cmd, "search", "সার্চ", "খোঁজো", "খুঁজো", "খুজো");
        boolean playSearch = any(cmd, "play store", "প্লে স্টোর")
                && any(cmd, "search", "সার্চ", "খোঁজো", "খুঁজো", "ইনস্টল");
        boolean cameraPhoto = any(cmd, "ছবি তোলো", "ছবি তুলো",
                "take a photo", "take photo", "photo তোলো");
        boolean galleryOpen = any(cmd, "গ্যালারি", "gallery", "photos খোলো",
                "ছবির অ্যাপ");
        boolean alarmSet = any(cmd, "অ্যালার্ম", "alarm")
                && any(cmd, "দাও", "set", "বসাও", "লাগাও");
        boolean calcUse = any(cmd, "ক্যালকুলেটর", "calculator");
        boolean openAnyApp = any(cmd, "খোলো", "খুলো", "খোল", "open ")
                && !settingsNav;
        if (!looksLikeControl && !youtubeSearch && !whatsappMsg && !settingsNav
                && !screenSummary && !planner && !fbSearch && !chromeSearch
                && !playSearch && !cameraPhoto && !galleryOpen && !alarmSet
                && !calcUse && !openAnyApp) {
            return false;
        }

        // --- v3.8 recipes that need no Accessibility ---
        if (chromeSearch) {
            String q = extractQuery(raw, cmd);
            if (q.isEmpty()) { reply.reply("Google-এ কী খুঁজব?"); return true; }
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(
                        "https://www.google.com/search?q=" + Uri.encode(q)));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                reply.reply("Google-এ খুঁজছি: " + q);
            } catch (Exception e) { reply.reply("Browser খুলতে পারলাম না।"); }
            return true;
        }
        if (playSearch) {
            String q = extractQuery(raw, cmd);
            if (q.isEmpty()) q = raw.replaceAll("(?i)play store|প্লে স্টোর|search|সার্চ|খোঁজো|খুঁজো|ইনস্টল করো|খোলো", "").trim();
            if (q.isEmpty()) { reply.reply("Play Store-এ কোন অ্যাপ খুঁজব?"); return true; }
            try {
                Intent i = new Intent(Intent.ACTION_VIEW,
                        Uri.parse("market://search?q=" + Uri.encode(q)));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                reply.reply("Play Store-এ \"" + q + "\" খুঁজে দিলাম। "
                        + "Install আমি নিজে চাপ দেব না — তুমি দেখে Install করো, "
                        + "বা বলো: Install লেখাটায় চাপ দাও (আগে অনুমতি চাইব)।");
            } catch (Exception e) { reply.reply("Play Store খুলতে পারলাম না।"); }
            return true;
        }
        if (galleryOpen) {
            if (!openAppFuzzy(ctx, "gallery", reply)
                    && !openAppFuzzy(ctx, "photos", reply)) {
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW);
                    i.setType("image/*");
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(i);
                    reply.reply("গ্যালারি খুললাম।");
                } catch (Exception e) { reply.reply("গ্যালারি খুলতে পারলাম না।"); }
            }
            return true;
        }
        if (alarmSet) {
            return setAlarm(ctx, raw, cmd, reply);
        }
        if (calcUse && !any(cmd, "খোলো", "open")) {
            return calculator(ctx, raw, cmd, reply, false);
        }

        if (any(cmd, "অ্যাপ কন্ট্রোল চালু", "accessibility চালু")) {
            if (NovaAccessibilityService.isEnabled(ctx)) {
                reply.reply("অ্যাপ কন্ট্রোল আগেই চালু আছে ✓ এখন বলতে পারো: "
                        + "স্ক্রিনে কী আছে পড়ো / নিচে স্ক্রল করো / "
                        + "YouTube খুলে গান search করো।");
            } else {
                needService(ctx, reply);
            }
            return true;
        }

        if (calcUse) {
            return calculator(ctx, raw, cmd, reply, true);
        }
        if (openAnyApp && !youtubeSearch && !whatsappMsg && !fbSearch) {
            String name = extractAppName(raw, cmd);
            if (!name.isEmpty()
                    && !any(name, "মেনু", "menu", "সেটিং", "setting", "টর্চ",
                            "টাচ", "টস", "টচ")) {
                if (openAppFuzzy(ctx, name, reply)) return true;
                reply.reply("\"" + name + "\" নামে কোনো অ্যাপ ফোনে পেলাম না। "
                        + "অ্যাপের আসল নামটা বলো।");
                return true;
            }
            return false; // let MainActivity handle menu/settings/etc.
        }

        NovaAccessibilityService svc = NovaAccessibilityService.get();
        if (svc == null || !NovaAccessibilityService.isEnabled(ctx)) {
            needService(ctx, reply);
            return true;
        }
        NovaAccessibilityService.resetCancel();

        // --- v3.8: screen summary with Gemini ---
        if (screenSummary) {
            if (svc.isBankingApp()) {
                reply.reply("এটা ব্যাংক/টাকার অ্যাপ — এখানে স্ক্রিন পড়ব না।");
                return true;
            }
            List<String> texts = svc.readScreenTexts(40);
            if (texts.isEmpty()) {
                reply.reply("স্ক্রিনে পড়ার মতো লেখা পেলাম না।");
                return true;
            }
            reply.reply("স্ক্রিনটা দেখে বুঝিয়ে দিচ্ছি...");
            runTask(() -> summariseScreen(ctx, texts, reply));
            return true;
        }
        // --- v3.8: generic Gemini task planner ---
        if (planner) {
            String task = extractTask(raw, cmd);
            if (task.isEmpty()) {
                reply.reply("কী কাজ করব? বলো: কাজ করো: YouTube খুলে গান চালাও");
                return true;
            }
            reply.reply("ঠিক আছে, কাজটা ভেঙে ধাপে ধাপে করছি: " + task);
            runTask(() -> planAndRun(ctx, svc, task, reply));
            return true;
        }
        if (fbSearch) {
            String q = extractQuery(raw, cmd);
            if (q.isEmpty()) { reply.reply("Facebook-এ কী খুঁজব?"); return true; }
            reply.reply("Facebook খুলে \"" + q + "\" search করছি...");
            runTask(() -> appSearch(ctx, svc, "com.facebook.katana",
                    "Facebook", q, reply));
            return true;
        }
        if (cameraPhoto) {
            reply.reply("ক্যামেরা খুলে ছবি তুলছি...");
            runTask(() -> cameraPhoto(ctx, svc, reply));
            return true;
        }
        // --- multi-step: YouTube search ---
        if (youtubeSearch) {
            String query = extractQuery(raw, cmd);
            if (query.isEmpty()) {
                // v4.5: ask + capture next utterance (or last song),
                // never a format instruction dead end.
                if (!MusicControl.lastSong(ctx).isEmpty()
                        && IntentGuard.isSongSearchRequest(raw)) {
                    MusicControl.playOnYouTube(ctx,
                            MusicControl.lastSong(ctx), reply);
                } else {
                    MusicControl.askTitle(false, reply);
                }
                return true;
            }
            reply.reply("YouTube খুলে \"" + query + "\" search করছি...");
            final boolean play = playFirst;
            runTask(() -> youtubeSearch(ctx, svc, query, play, reply));
            return true;
        }

        // --- multi-step: WhatsApp message (confirm before send) ---
        if (whatsappMsg) {
            String message = extractMessage(raw, cmd);
            String contact = extractContact(raw, cmd);
            if (message.isEmpty()) {
                reply.reply("কী মেসেজ লিখব? বলো: WhatsApp খুলে নাম কে লিখো ...");
                return true;
            }
            reply.reply("WhatsApp খুলছি"
                    + (contact.isEmpty() ? "" : ", " + contact + "-কে খুঁজছি")
                    + "... মেসেজ পাঠানোর আগে তোমাকে জিজ্ঞেস করব।");
runTask(() -> whatsappMessage(ctx, svc, contact, message, reply));
            return true;
        }

        // --- settings navigation by text ---
        if (settingsNav) {
            String target = extractSettingsTarget(raw, cmd);
            reply.reply("Settings খুলছি" + (target.isEmpty() ? "" : ", \""
                    + target + "\"-এ যাচ্ছি") + "...");
            runTask(() -> settingsNav(ctx, svc, target, reply));
            return true;
        }

        // --- read screen ---
        if (any(cmd, "স্ক্রিনে কী", "স্ক্রিনে কি", "স্ক্রিন পড়ো", "স্ক্রিন পড়ো",
                "read screen", "what is on screen", "what's on screen")) {
            if (svc.isBankingApp()) {
                reply.reply("এটা ব্যাংক/টাকার অ্যাপ মনে হচ্ছে — নিরাপত্তার জন্য "
                        + "এখানে স্ক্রিন পড়ব না।");
                return true;
            }
            List<String> texts = svc.readScreenTexts(25);
            if (texts.isEmpty()) {
                reply.reply("স্ক্রিনে পড়ার মতো লেখা পেলাম না। অন্য অ্যাপে গিয়ে "
                        + "আবার বলো: স্ক্রিনে কী আছে পড়ো");
            } else {
                StringBuilder sb = new StringBuilder("📱 স্ক্রিনে যা আছে:\n");
                for (String t : texts) sb.append("• ").append(t).append("\n");
                NovaAccessibilityService.log(ctx, "স্ক্রিন পড়লাম ("
                        + texts.size() + "টা লেখা)");
                reply.reply(sb.toString().trim());
            }
            return true;
        }

        // --- scroll ---
        if (any(cmd, "স্ক্রল", "scroll", "নিচে যাও", "উপরে যাও")) {
            boolean down = !any(cmd, "উপরে", "up");
            reply.reply(svc.scroll(down)
                    ? (down ? "নিচে স্ক্রল করলাম।" : "উপরে স্ক্রল করলাম।")
                    : "স্ক্রল করতে পারলাম না।");
            return true;
        }

        // --- back / home / recents ---
        if (any(cmd, "পিছনে যাও", "পেছনে যাও", "go back", "back যাও")) {
            reply.reply(svc.goBack() ? "পিছনে গেলাম।" : "পিছনে যেতে পারলাম না।");
            return true;
        }
        if (any(cmd, "হোমে যাও", "go home")) {
            reply.reply(svc.goHome() ? "হোমে গেলাম।" : "হোমে যেতে পারলাম না।");
            return true;
        }
        if (any(cmd, "recent apps", "রিসেন্ট")) {
            reply.reply(svc.goRecents() ? "Recent apps খুললাম।"
                    : "Recent apps খুলতে পারলাম না।");
            return true;
        }

        // --- type text ---
        if (cmd.startsWith("লিখো") || cmd.startsWith("লেখো")
                || cmd.startsWith("type ")) {
            String text = raw.trim()
                    .replaceFirst("^(লিখো|লেখো|type)\\s*[:\\-]?\\s*", "").trim();
            if (text.isEmpty()) {
                reply.reply("কী লিখব? বলো: লিখো ...");
                return true;
            }
            String r = svc.typeText(text);
            reply.reply(typeResult(r, text));
            return true;
        }

        // --- click by text ---
        String target = extractClickTarget(raw, cmd);
        if (!target.isEmpty()) {
            String r = svc.clickByText(target, false);
            if (r.equals("ok")) {
                reply.reply("\"" + target + "\"-এ চাপ দিলাম।");
            } else if (r.equals("dangerous")) {
                final String t = target;
                askConfirm("\"" + t + "\" বাটনে চাপ দেওয়া", () -> {
                    String rr = svc.clickByText(t, true);
                    replyMain(reply, rr.equals("ok")
                            ? "\"" + t + "\"-এ চাপ দিলাম।"
                            : "চাপ দিতে পারলাম না।");
                }, reply);
            } else if (r.equals("banking")) {
                reply.reply("এটা ব্যাংক/টাকার অ্যাপ — নিরাপত্তার জন্য এখানে "
                        + "আমি চাপ দেব না। তুমি নিজে করো।");
            } else {
                reply.reply("\"" + target + "\" লেখাটা স্ক্রিনে পেলাম না। "
                        + "বলো: স্ক্রিনে কী আছে পড়ো — তাহলে যা যা আছে শুনিয়ে দেব।");
            }
            return true;
        }

        return false;
    }

    private static String typeResult(String r, String text) {
        switch (r) {
            case "ok": return "লিখলাম: " + text;
            case "password": return "এটা password-এর ঘর — নিরাপত্তার জন্য "
                    + "আমি এখানে লিখব না। তুমি নিজে লেখো।";
            case "banking": return "এটা ব্যাংক/টাকার অ্যাপ — এখানে আমি লিখব না।";
            default: return "লেখার ঘর পেলাম না। আগে লেখার জায়গাটায় চাপ দাও, "
                    + "তারপর বলো: লিখো ...";
        }
    }

    private static String extractClickTarget(String raw, String cmd) {
        String t = "";
        if (cmd.contains("লেখাটায় চাপ")) t = before(raw, "লেখাটায় চাপ");
        else if (cmd.contains("বাটনে চাপ")) t = before(raw, "বাটনে চাপ");
        else if (cmd.contains("-এ চাপ") || cmd.contains("এ চাপ দাও")) {
            t = before(raw, "চাপ দাও").replaceAll("(-এ|তে|য়)\\s*$", "");
        } else if (cmd.startsWith("click ")) t = after(raw, "click");
        else if (cmd.startsWith("tap ")) t = after(raw, "tap");
        else if (cmd.contains("চাপ দাও")) t = before(raw, "চাপ দাও");
        return t.replaceAll("^[\"'“”]|\"'“”$", "").trim();
    }

    private static String extractQuery(String raw, String cmd) {
        String q = "";
        if (cmd.contains("search করো")) q = before(raw, "search করো");
        else if (cmd.contains("সার্চ করো")) q = before(raw, "সার্চ করো");
        else if (cmd.contains("search")) q = after(raw, "search");
        else if (cmd.contains("খোঁজো")) q = after(raw, "খোঁজো");
        else if (cmd.contains("খুঁজো")) q = after(raw, "খুঁজো");
        q = q.replaceAll("(?i)youtube|ইউটিউব|facebook|ফেসবুক|chrome|ক্রোম|google|গুগল|খুলে|খোলো|খুলো", "").trim();
        return q.replaceAll("^[\"'“”]|\"'“”$", "").trim();
    }

    private static String extractMessage(String raw, String cmd) {
        String m = "";
        if (cmd.contains("লিখো")) m = after(raw, "লিখো");
        else if (cmd.contains("লেখো")) m = after(raw, "লেখো");
        else if (cmd.contains("মেসেজ")) m = after(raw, "মেসেজ");
        else if (cmd.contains("message")) m = after(raw, "message");
        return m.replaceAll("^[\"'“”]|\"'“”$", "").trim();
    }

    private static String extractContact(String raw, String cmd) {
        // "WhatsApp খুলে Rahim কে লিখো ..." -> Rahim
        String head = before(raw, "লিখো");
        if (head.equals(raw.trim())) head = before(raw, "লেখো");
        head = head.replaceAll("(?i)whatsapp|হোয়াটসঅ্যাপ|খুলে|খোলো|খুলো", "")
                .trim();
        if (head.endsWith("কে")) head = head.substring(0, head.length() - 2).trim();
        if (head.endsWith(" কে")) head = head.substring(0, head.length() - 3).trim();
        return head.length() > 40 ? "" : head;
    }

    private static String extractSettingsTarget(String raw, String cmd) {
        if (any(cmd, "wi-fi", "wifi", "ওয়াইফাই", "ওয়াই-ফাই")) return "Wi-Fi";
        if (any(cmd, "bluetooth", "ব্লুটুথ")) return "Bluetooth";
        if (any(cmd, "display", "ডিসপ্লে")) return "Display";
        if (any(cmd, "sound", "সাউন্ড")) return "Sound";
        if (any(cmd, "battery", "ব্যাটারি")) return "Battery";
        String t = after(raw, "সেটিংসে");
        if (t.isEmpty()) t = after(raw, "settings-এ");
        t = t.replaceAll("খোলো|খুলো|যাও|open", "").trim();
        return t.length() > 40 ? "" : t;
    }

    private static boolean openPackage(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent i = pm.getLaunchIntentForPackage(pkg);
            if (i == null) return false;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean cancelled() {
        return NovaAccessibilityService.isCancelled();
    }

    // ---------- multi-step tasks (worker thread, 60s budget) ----------
    private static void youtubeSearch(Context ctx, NovaAccessibilityService svc,
                                      String query, boolean playFirst, Reply reply) {
        long deadline = System.currentTimeMillis() + 60000;
        if (!openPackage(ctx, "com.google.android.youtube")) {
            replyMain(reply, "YouTube অ্যাপটা ফোনে পেলাম না।");
            return;
        }
        NovaAccessibilityService.log(ctx, "YouTube খুললাম, search: " + query);
        NovaAccessibilityService.sleep(2800);
        if (cancelled() || System.currentTimeMillis() > deadline) return;
        String r = svc.clickByText("Search", false);
        if (!r.equals("ok")) r = svc.clickByText("খুঁজুন", false);
        if (!r.equals("ok")) {
            replyMain(reply, "YouTube খুলেছি, কিন্তু Search বাটনটা পেলাম না। "
                    + "তুমি Search-এ চাপ দিয়ে বলো: লিখো " + query);
            return;
        }
        NovaAccessibilityService.sleep(1200);
        if (cancelled()) return;
        String tr = svc.typeText(query);
        if (!tr.equals("ok")) {
            replyMain(reply, "Search-এর ঘরে লিখতে পারলাম না। তুমি লিখো: " + query);
            return;
        }
        NovaAccessibilityService.sleep(600);
        if (!svc.pressEnter()) {
            // Tap first suggestion area / keyboard search is layout-dependent;
            // leave results on screen for Md.
            NovaAccessibilityService.sleep(800);
        }
        NovaAccessibilityService.log(ctx, "YouTube search হলো: " + query);
        if (playFirst) {
            NovaAccessibilityService.sleep(2800);
            if (cancelled()) return;
            String fr = svc.clickFirstResult();
            replyMain(reply, fr.equals("ok")
                    ? "\"" + query + "\" চালিয়ে দিলাম ▶ থামাতে বলো: থামো"
                    : "\"" + query + "\" search করে দিলাম, কিন্তু প্রথম "
                            + "ভিডিওটা নিজে চালাতে পারলাম না — তুমি চাপ দাও।");
            return;
        }
        replyMain(reply, "\"" + query + "\" search করে দিলাম। "
                + "পছন্দের ভিডিওতে তুমি চাপ দাও, বা বলো: নিচে স্ক্রল করো।");
    }

    private static void whatsappMessage(Context ctx, NovaAccessibilityService svc,
                                        String contact, String message,
                                        Reply reply) {
        long deadline = System.currentTimeMillis() + 60000;
        if (!openPackage(ctx, "com.whatsapp")) {
            replyMain(reply, "WhatsApp অ্যাপটা ফোনে পেলাম না।");
            return;
        }
        NovaAccessibilityService.log(ctx, "WhatsApp খুললাম");
        NovaAccessibilityService.sleep(2800);
        if (cancelled() || System.currentTimeMillis() > deadline) return;
        if (!contact.isEmpty()) {
            if (!svc.waitForText(contact, 6000)) {
                // Try WhatsApp search
                svc.clickByText("Search", false);
                NovaAccessibilityService.sleep(1000);
                svc.typeText(contact);
                NovaAccessibilityService.sleep(1500);
            }
            if (cancelled()) return;
            String r = svc.clickByText(contact, false);
            if (!r.equals("ok")) {
                replyMain(reply, "\"" + contact + "\"-কে WhatsApp-এ পেলাম না। "
                        + "তুমি chat-টা খুলে বলো: লিখো " + message);
                return;
            }
            NovaAccessibilityService.sleep(1500);
        }
        if (cancelled() || System.currentTimeMillis() > deadline) return;
        String tr = svc.typeText(message);
        if (!tr.equals("ok")) {
            replyMain(reply, "মেসেজের ঘরে লিখতে পারলাম না। chat খুলে আবার বলো।");
            return;
        }
        // NEVER auto-send: ask Md first (voice + on-screen via reply).
        NovaAccessibilityService.postMain(() -> askConfirm(
                "WhatsApp মেসেজ পাঠানো: \"" + message + "\""
                        + (contact.isEmpty() ? "" : " (" + contact + "-কে)"),
                () -> {
                    if (!"com.whatsapp".equals(svc.currentPackage())
                            || (!contact.isEmpty() && !svc.hasText(contact))) {
                        replyMain(reply, "WhatsApp chat বদলে গেছে বলে পাঠালাম না। ঠিক chat খুলে আবার বলো।");
                        return;
                    }
                    String r = svc.clickByText("Send", true);
                    if (!r.equals("ok")) r = svc.clickByText("পাঠান", true);
                    replyMain(reply, r.equals("ok")
                            ? "মেসেজ পাঠিয়ে দিলাম ✓"
                            : "Send বাটনটা পেলাম না — মেসেজ লেখা আছে, "
                                    + "তুমি Send-এ চাপ দাও।");
                }, reply));
    }

    private static void settingsNav(Context ctx, NovaAccessibilityService svc,
                                    String target, Reply reply) {
        try {
            Intent i;
            if (target.equals("Wi-Fi")) {
                i = new Intent(Settings.ACTION_WIFI_SETTINGS);
            } else if (target.equals("Bluetooth")) {
                i = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
            } else if (target.equals("Display")) {
                i = new Intent(Settings.ACTION_DISPLAY_SETTINGS);
            } else if (target.equals("Sound")) {
                i = new Intent(Settings.ACTION_SOUND_SETTINGS);
            } else {
                i = new Intent(Settings.ACTION_SETTINGS);
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception e) {
            replyMain(reply, "Settings খুলতে পারলাম না।");
            return;
        }
        NovaAccessibilityService.log(ctx, "Settings খুললাম: " + target);
        if (target.isEmpty() || target.equals("Wi-Fi")
                || target.equals("Bluetooth") || target.equals("Display")
                || target.equals("Sound")) {
            replyMain(reply, "Settings খুলে দিলাম"
                    + (target.isEmpty() ? "।" : " — " + target + " পেজে আছো।"));
            return;
        }
        NovaAccessibilityService.sleep(2000);
        if (cancelled()) return;
        if (svc.waitForText(target, 5000)) {
            String r = svc.clickByText(target, false);
            replyMain(reply, r.equals("ok")
                    ? "\"" + target + "\"-এ গেলাম।"
                    : "\"" + target + "\" দেখছি, কিন্তু চাপ দিতে পারলাম না।");
        } else {
            replyMain(reply, "Settings খুলেছি, কিন্তু \"" + target
                    + "\" লেখাটা পেলাম না। বলো: স্ক্রিনে কী আছে পড়ো");
        }
    }

    // ---------- v3.8: open any app by fuzzy name ----------
    private static String alias(String name) {
        String n = name.toLowerCase(Locale.ROOT).trim();
        if (any(n, "ইউটিউব")) return "youtube";
        if (any(n, "ফেসবুক", "ফেইসবুক")) return "facebook";
        if (any(n, "হোয়াটসঅ্যাপ", "হোয়াটসঅ্যাপ")) return "whatsapp";
        if (any(n, "মেসেঞ্জার")) return "messenger";
        if (any(n, "ক্রোম")) return "chrome";
        if (any(n, "গ্যালারি")) return "gallery";
        if (any(n, "ক্যামেরা")) return "camera";
        if (any(n, "ঘড়ি", "ঘড়ি")) return "clock";
        if (any(n, "ক্যালকুলেটর")) return "calculator";
        if (any(n, "জিমেইল")) return "gmail";
        if (any(n, "ম্যাপ")) return "maps";
        if (any(n, "প্লে স্টোর")) return "play store";
        if (any(n, "টিকটক")) return "tiktok";
        if (any(n, "ইনস্টাগ্রাম")) return "instagram";
        if (any(n, "টেলিগ্রাম")) return "telegram";
        if (any(n, "গান", "মিউজিক")) return "music";
        if (any(n, "ফাইল")) return "files";
        return n;
    }

    private static String extractAppName(String raw, String cmd) {
        String n = raw.trim();
        n = n.replaceAll("(?i)খোলো|খুলো|খোল|open|app|অ্যাপ|টা|please", " ").trim();
        n = n.replaceAll("\\s+", " ").trim();
        return n.length() > 40 ? "" : n;
    }

    /** Fuzzy-match installed launcher apps; launch best match. */
    static boolean openAppFuzzy(Context ctx, String name, Reply reply) {
        String want = alias(name);
        if (want.isEmpty()) return false;
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
            ResolveInfo best = null;
            int bestScore = 0;
            String bestLabel = "";
            for (ResolveInfo ri : apps) {
                String label = ri.loadLabel(pm).toString();
                String low = label.toLowerCase(Locale.ROOT);
                int score = 0;
                if (low.equals(want)) score = 100;
                else if (want.length() >= 3 && low.startsWith(want)) score = 80;
                else if (want.length() >= 4 && low.contains(want)) score = 60;
                else if (want.contains(low) && low.length() > 2) score = 40;
                if (score > bestScore) {
                    bestScore = score;
                    best = ri;
                    bestLabel = label;
                }
            }
            if (best == null || bestScore == 0) return false;
            Intent i = pm.getLaunchIntentForPackage(
                    best.activityInfo.packageName);
            if (i == null) return false;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            NovaAccessibilityService.log(ctx, "অ্যাপ খুললাম: " + bestLabel);
            if (reply != null) {
                reply.reply(bestLabel + " খুললাম। এখন বলো ভিতরে কী করব — "
                        + "যেমন: স্ক্রিনে কী আছে পড়ো / নিচে স্ক্রল করো / "
                        + "কাজ করো: ...");
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String bnDigits(String t) {
        String bn = "০১২৩৪৫৬৭৮৯";
        StringBuilder sb = new StringBuilder();
        for (char c : t.toCharArray()) {
            int i = bn.indexOf(c);
            sb.append(i >= 0 ? (char) ('0' + i) : c);
        }
        return sb.toString();
    }

    private static boolean setAlarm(Context ctx, String raw, String cmd,
                                    Reply reply) {
        String t = bnDigits(raw);
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d{1,2})\\s*[:.]\\s*(\\d{2})|(\\d{1,2})\\s*টা")
                .matcher(t);
        if (!m.find()) {
            try {
                Intent i = new Intent(AlarmClock.ACTION_SET_ALARM);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                reply.reply("অ্যালার্মের পেজ খুলছি — সময়টা বসিয়ে দাও।");
            } catch (Exception e) { reply.reply("ঘড়ির অ্যাপ খুলতে পারলাম না।"); }
            return true;
        }
        int hour = Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(3));
        int min = m.group(2) != null ? Integer.parseInt(m.group(2)) : 0;
        if (any(cmd, "বিকেল", "সন্ধ্যা", "রাত", "pm") && hour < 12) hour += 12;
        if (any(cmd, "দুপুর") && hour < 12) hour += 12;
        if (any(cmd, "সকাল", "am") && hour == 12) hour = 0;
        try {
            Intent i = new Intent(AlarmClock.ACTION_SET_ALARM);
            i.putExtra(AlarmClock.EXTRA_HOUR, hour % 24);
            i.putExtra(AlarmClock.EXTRA_MINUTES, min);
            i.putExtra(AlarmClock.EXTRA_MESSAGE, "NOVA AI");
            i.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            reply.reply("অ্যালার্ম দিলাম: "
                    + String.format(Locale.US, "%02d:%02d", hour % 24, min) + " ⏰");
            NovaAccessibilityService.log(ctx, "অ্যালার্ম: " + hour + ":" + min);
        } catch (Exception e) {
            reply.reply("অ্যালার্ম দিতে পারলাম না।");
        }
        return true;
    }

    private static boolean calculator(Context ctx, String raw, String cmd,
                                      Reply reply, boolean openFirst) {
        String expr = bnDigits(raw)
                .replaceAll("(?i)ক্যালকুলেটর|calculator|খোলো|open|হিসাব|করো", " ")
                .replace("যোগ", "+").replace("বিয়োগ", "-")
                .replace("গুণ", "*").replace("ভাগ", "/")
                .replaceAll("[^0-9+\\-*/(). ]", " ").trim();
        String answer = "";
        if (expr.matches(".*\\d.*[+\\-*/].*\\d.*")) {
            try { answer = Calc.pretty(Calc.eval(expr)); }
            catch (Exception ignored) { }
        }
        if (openFirst) openAppFuzzy(ctx, "calculator", null);
        final String ex = expr;
        final String ans = answer;
        NovaAccessibilityService svc = NovaAccessibilityService.get();
        if (svc != null && !ex.isEmpty() && NovaAccessibilityService.isEnabled(ctx)) {
            runTask(() -> {
                NovaAccessibilityService.sleep(1800);
                for (char c : ex.replace(" ", "").toCharArray()) {
                    if (cancelled()) return;
                    String key = String.valueOf(c);
                    if (c == '*') key = "×";
                    if (c == '/') key = "÷";
                    if (c == '-') key = "−";
                    svc.clickByText(key, false);
                    NovaAccessibilityService.sleep(250);
                }
                svc.clickByText("=", false);
                replyMain(reply, ans.isEmpty()
                        ? "ক্যালকুলেটরে হিসাব বসালাম: " + ex
                        : ex + " = " + ans + " ✓");
            });
            reply.reply("ক্যালকুলেটর খুলে হিসাব বসাচ্ছি...");
        } else {
            reply.reply(ans.isEmpty()
                    ? "ক্যালকুলেটর খুললাম। হিসাব বলো: ক্যালকুলেটরে ৫+৩"
                    : ex + " = " + ans + " ✓");
        }
        return true;
    }

    // ---------- v3.8: more in-app recipes ----------
    private static void appSearch(Context ctx, NovaAccessibilityService svc,
                                  String pkg, String label, String query,
                                  Reply reply) {
        if (!openPackage(ctx, pkg)) {
            replyMain(reply, label + " অ্যাপটা ফোনে পেলাম না।");
            return;
        }
        NovaAccessibilityService.log(ctx, label + " খুললাম, search: " + query);
        NovaAccessibilityService.sleep(3000);
        if (cancelled()) return;
        String r = svc.clickByText("Search", false);
        if (!r.equals("ok")) r = svc.clickByText("খুঁজুন", false);
        if (!r.equals("ok")) {
            replyMain(reply, label + " খুলেছি, Search বাটন পেলাম না। "
                    + "তুমি Search-এ চাপ দিয়ে বলো: লিখো " + query);
            return;
        }
        NovaAccessibilityService.sleep(1200);
        if (cancelled()) return;
        if (!svc.typeText(query).equals("ok")) {
            replyMain(reply, "Search-এর ঘরে লিখতে পারলাম না। তুমি লিখো: " + query);
            return;
        }
        NovaAccessibilityService.sleep(600);
        svc.pressEnter();
        replyMain(reply, label + "-এ \"" + query + "\" search করে দিলাম।");
    }

    private static void cameraPhoto(Context ctx, NovaAccessibilityService svc,
                                    Reply reply) {
        try {
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception e) {
            replyMain(reply, "ক্যামেরা খুলতে পারলাম না।");
            return;
        }
        NovaAccessibilityService.sleep(2800);
        if (cancelled()) return;
        String[] shutter = {"Capture", "Shutter", "Take photo", "Take picture",
                "ছবি তোলো", "Photo"};
        for (String s : shutter) {
            if (svc.clickByText(s, false).equals("ok")) {
                NovaAccessibilityService.log(ctx, "ছবি তুললাম");
                replyMain(reply, "ছবি তুলে দিলাম 📷 গ্যালারিতে পাবে।");
                return;
            }
        }
        replyMain(reply, "ক্যামেরা খুলেছি, কিন্তু ছবি তোলার বাটনটা পেলাম না — "
                + "তুমি বড় বাটনটায় চাপ দাও।");
    }

    private static void summariseScreen(Context ctx, List<String> texts,
                                        Reply reply) {
        String key = ctx.getSharedPreferences(SettingsActivity.PREFS,
                Context.MODE_PRIVATE)
                .getString(SettingsActivity.KEY_GEMINI, "").trim();
        StringBuilder sb = new StringBuilder();
        for (String t : texts) sb.append("• ").append(t).append("\n");
        if (key.isEmpty()) {
            replyMain(reply, "📱 স্ক্রিনে যা আছে:\n" + sb.toString().trim());
            return;
        }
        try {
            String out = GeminiClient.ask(ctx, key,
                    SettingsActivity.resolveModel(ctx),
                    "You are NOVA. Summarise this phone screen in simple "
                            + "Bengali, 3-5 short lines: which app/screen, "
                            + "main things visible, what the user can tap next. "
                            + "No markdown lists with asterisks.",
                    "Screen texts:\n" + sb);
            NovaAccessibilityService.log(ctx, "স্ক্রিন বুঝিয়ে দিলাম");
            replyMain(reply, out);
        } catch (Exception e) {
            replyMain(reply, "📱 স্ক্রিনে যা আছে:\n" + sb.toString().trim());
        }
    }

    // ---------- v3.8: Gemini task planner ----------
    private static String extractTask(String raw, String cmd) {
        String t = raw.trim();
        for (String marker : new String[]{"কাজ করো", "কাজটা করো",
                "নিজে করো", "task করো", "do this task"}) {
            int i = cmd.indexOf(marker);
            if (i >= 0) {
                t = raw.substring(i + marker.length()).trim();
                break;
            }
        }
        return t.replaceFirst("^[:\\-–—]\\s*", "").trim();
    }

    private static void planAndRun(Context ctx, NovaAccessibilityService svc,
                                   String task, Reply reply) {
        String key = ctx.getSharedPreferences(SettingsActivity.PREFS,
                Context.MODE_PRIVATE)
                .getString(SettingsActivity.KEY_GEMINI, "").trim();
        if (key.isEmpty()) {
            replyMain(reply, "নিজে কাজ করতে Gemini key লাগবে — "
                    + "Settings-এ key বসাও।");
            return;
        }
        if (svc.isBankingApp() || svc.screenHasPassword()) {
            replyMain(reply, "ব্যাংক/password screen-এ আমি কাজ বা screen পড়া করব না।");
            return;
        }
        List<String> screen = svc.readScreenTexts(30);
        StringBuilder sb = new StringBuilder();
        for (String t : screen) sb.append(t).append(" | ");
        JSONArray steps;
        try {
            String out = GeminiClient.ask(ctx, key,
                    SettingsActivity.resolveModel(ctx),
                    "You plan phone tasks for an accessibility assistant. "
                            + "Reply ONLY a JSON array, max 12 steps, each "
                            + "{\"action\":\"open_app|click|type|scroll|back|wait|done\","
                            + "\"value\":\"...\"}. open_app value=app name in "
                            + "English. click value=exact visible text. "
                            + "type value=text to type. scroll value=down|up. "
                            + "wait value=milliseconds. Never plan payments, "
                            + "passwords, deleting, or sending messages — "
                            + "end with done before those. Current screen "
                            + "texts: " + sb,
                    "Task: " + task);
            int a = out.indexOf('[');
            int b = out.lastIndexOf(']');
            if (a < 0 || b <= a) throw new Exception("no plan");
            JSONArray parsed = new JSONArray(out.substring(a, b + 1));
            steps = new JSONArray();
            for (int i = 0; i < parsed.length() && steps.length() < 12; i++) {
                JSONObject st = parsed.optJSONObject(i);
                if (st != null) steps.put(st);
            }
        } catch (Exception e) {
            replyMain(reply, "কাজটা ভাঙতে পারলাম না। ছোট করে বলো, "
                    + "যেমন: কাজ করো: YouTube খুলে গান search করো");
            return;
        }
        NovaAccessibilityService.log(ctx, "কাজ শুরু (" + steps.length() + " ধাপ)");
        runSteps(ctx, svc, steps, 0, task, reply,
                System.currentTimeMillis() + 90000);
    }

    private static void runSteps(Context ctx, NovaAccessibilityService svc,
                                 JSONArray steps, int index, String task,
                                 Reply reply, long deadline) {
        if (cancelled()) {
            replyMain(reply, "থামিয়ে দিলাম।");
            return;
        }
        if (index >= steps.length() || System.currentTimeMillis() > deadline) {
            NovaAccessibilityService.log(ctx, "কাজ শেষ");
            replyMain(reply, "কাজটা করে দিলাম ✓ আর কিছু করতে হলে বলো।");
            return;
        }
        JSONObject step = steps.optJSONObject(index);
        if (step == null) {
            runSteps(ctx, svc, steps, index + 1, task, reply, deadline);
            return;
        }
        String action = step.optString("action", "").trim();
        String value = step.optString("value", "").trim();
        NovaAccessibilityService.log(ctx, "ধাপ " + (index + 1) + ": " + action);
        switch (action) {
            case "open_app":
                if (!openAppFuzzy(ctx, value, null)) {
                    replyMain(reply, "\"" + value + "\" অ্যাপটা পেলাম না, "
                            + "কাজটা এখানেই থামল।");
                    return;
                }
                NovaAccessibilityService.sleep(2800);
                break;
            case "click": {
                if (svc.isBankingApp()) {
                    replyMain(reply, "ব্যাংক/টাকার অ্যাপে আমি কাজ করব না।");
                    return;
                }
                svc.waitForText(value, 5000);
                String r = svc.clickByText(value, false);
                if (r.equals("dangerous")) {
                    // Pause plan; continue only if Md says yes.
                    final int next = index + 1;
                    NovaAccessibilityService.postMain(() -> askConfirm(
                            "\"" + value + "\" বাটনে চাপ দেওয়া",
                            () -> {
                                busy = true;
                                try {
                                    svc.clickByText(value, true);
                                    NovaAccessibilityService.sleep(1200);
                                    runSteps(ctx, svc, steps, next, task,
                                            reply, deadline);
                                } finally { busy = false; }
                            }, reply));
                    return;
                }
                if (!r.equals("ok")) {
                    replyMain(reply, "\"" + value + "\" লেখাটা স্ক্রিনে "
                            + "পেলাম না, কাজটা এখানেই থামল। বলো: "
                            + "স্ক্রিনে কী আছে পড়ো");
                    return;
                }
                NovaAccessibilityService.sleep(1400);
                break;
            }
            case "type": {
                String r = svc.typeText(value);
                if (!r.equals("ok")) {
                    replyMain(reply, typeResult(r, value));
                    return;
                }
                NovaAccessibilityService.sleep(700);
                // No Enter in planner: Enter can send/submit. A later
                // click step (Search) is confirmation-gated if dangerous.
                NovaAccessibilityService.sleep(500);
                break;
            }
            case "scroll":
                svc.scroll(!value.equalsIgnoreCase("up"));
                NovaAccessibilityService.sleep(900);
                break;
            case "back":
                svc.goBack();
                NovaAccessibilityService.sleep(900);
                break;
            case "wait": {
                long ms = 1500;
                try { ms = Long.parseLong(value); } catch (Exception ignored) { }
                NovaAccessibilityService.sleep(Math.max(300, Math.min(ms, 8000)));
                break;
            }
            case "done":
                replyMain(reply, "কাজটা করে দিলাম ✓"
                        + (value.isEmpty() ? "" : " " + value));
                return;
            default:
                break;
        }
        runSteps(ctx, svc, steps, index + 1, task, reply, deadline);
    }
}
