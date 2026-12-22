package com.nova.ai;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * NOVA AI v4.1 — 👋 Two Stranger চ্যাট (assisted chat only).
 * Md asked for a separate option to talk on Two Strangers
 * (twostrangers.bd): introduce himself, ask the stranger's name
 * first, and continue the conversation.
 *
 * SAFETY DESIGN — this is NOT autonomous impersonation:
 *  - NOVA only opens the site, reads incoming messages aloud,
 *    suggests a reply (Gemini) or takes Md's dictated words,
 *    types the draft, reads it back, and sends ONLY after Md
 *    explicitly says "পাঠাও" / taps the পাঠাও button.
 *  - No auto-chat loop: every single message needs Md's approval.
 *  - Md himself taps "Start chatting" and confirms 18+ / site
 *    rules on the site. No CAPTCHA bypass, no rule evasion; if
 *    the site blocks automation, it simply stays open in the
 *    browser for Md to use himself.
 *  - Drafts containing a phone number / email / link / payment
 *    details are refused (site rules also mask personal info).
 *  - NOVA cannot know the stranger's gender and does not try to
 *    detect or filter by it: Md asks the name politely and Md
 *    decides whether to continue or press Next.
 */
public class TwoStranger {

    public static final String SITE_URL = "https://twostrangers.bd";
    public static final String KEY_NAME = "ts_name";
    public static final String KEY_INTRO = "ts_intro";
    public static final String KEY_OPENING = "ts_opening";

    public static final String DEFAULT_OPENING =
            "হাই, আমি {নাম}। তোমার নাম কী?";

    // state: 0 none | 2 waiting for Md's dictation | 3 draft typed,
    // waiting for Md's "পাঠাও" confirmation
    private static int state = 0;
    private static long stateAt = 0;
    private static boolean active = false;
    private static long activeAt = 0;
    private static String draft = "";
    private static boolean draftTyped = false;
    private static final List<String> lastSeen = new ArrayList<>();

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(SettingsActivity.PREFS,
                Context.MODE_PRIVATE);
    }

    public static String myName(Context ctx) {
        String n = prefs(ctx).getString(KEY_NAME, "");
        if (n == null || n.trim().isEmpty()) {
            n = prefs(ctx).getString(SettingsActivity.KEY_USER_NAME, "");
        }
        return n == null ? "" : n.trim();
    }

    public static String myIntro(Context ctx) {
        String t = prefs(ctx).getString(KEY_INTRO, "");
        return t == null ? "" : t.trim();
    }

    public static String openingTemplate(Context ctx) {
        String t = prefs(ctx).getString(KEY_OPENING, DEFAULT_OPENING);
        return (t == null || t.trim().isEmpty())
                ? DEFAULT_OPENING : t.trim();
    }

    public static void saveProfile(Context ctx, String name,
                                   String intro, String opening) {
        prefs(ctx).edit()
                .putString(KEY_NAME, name == null ? "" : name.trim())
                .putString(KEY_INTRO, intro == null ? "" : intro.trim())
                .putString(KEY_OPENING,
                        opening == null || opening.trim().isEmpty()
                                ? DEFAULT_OPENING : opening.trim())
                .apply();
    }

    public static boolean isActive() {
        if (active && System.currentTimeMillis() - activeAt > 30 * 60 * 1000) stopSession();
        return active;
    }
    private static void touchActive() { touchActive(); activeAt = System.currentTimeMillis(); }
    private static boolean onSite(NovaAccessibilityService svc) {
        if (svc == null || svc.isBankingApp()) return false;
        String p = svc.currentPackage().toLowerCase(Locale.ROOT);
        boolean browser = p.contains("chrome") || p.contains("browser")
                || p.contains("firefox") || p.contains("opera") || p.contains("brave");
        return browser && (svc.hasText("twostrangers") || svc.hasText("Two Strangers")
                || svc.hasText("Start chatting") || svc.hasText("Type a message"));
    }
    public static boolean hasDraft() { return state == 3; }
    public static String currentDraft() { return draft; }

    public static boolean hasPending() { return state != 0; }
    public static void cancelPending() {
        state = 0;
        draft = "";
        draftTyped = false;
    }

    /** Stop the whole assisted session ("থামো"). Nothing is sent. */
    public static void stopSession() {
        cancelPending();
        active = false;
        lastSeen.clear();
    }

    private static void setState(int s) {
        state = s;
        stateAt = System.currentTimeMillis();
    }

    private static boolean stateFresh() {
        if (state == 0) return false;
        if (System.currentTimeMillis() - stateAt > 5 * 60 * 1000) {
            cancelPending();
            return false;
        }
        return true;
    }

    private static boolean any(String cmd, String... words) {
        for (String w : words) if (cmd.contains(w)) return true;
        return false;
    }

    private static boolean isNo(String cmd) {
        // v4.2: "করো না" / "পাঠাও না" too — checked before any yes.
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
                || cmd.equals("করো না") || cmd.equals("পাঠাও না");
    }

    private static void replyMain(AppControl.Reply reply, String text) {
        NovaAccessibilityService.postMain(() -> reply.reply(text));
    }

    // ---------- opening lines (Md's own words / templates) ----------

    public static String openingText(Context ctx) {
        String name = myName(ctx);
        String text = openingTemplate(ctx)
                .replace("{নাম}", name.isEmpty() ? "আমি" : name)
                .replace("{name}", name.isEmpty() ? "আমি" : name);
        return text.trim();
    }

    public static String introText(Context ctx) {
        String intro = myIntro(ctx);
        if (!intro.isEmpty()) return intro;
        String name = myName(ctx);
        return name.isEmpty()
                ? "হাই, আমি বাংলাদেশ থেকে বলছি। তোমার নাম কী?"
                : "হাই, আমি " + name + ", বাংলাদেশ থেকে বলছি। "
                        + "তোমার নাম কী?";
    }

    public static String askNameText() {
        return "তোমার নাম কী? আমি পরিচিত হতে চাই।";
    }

    public static String byeText() {
        return "ভালো লাগলো কথা বলে। ভালো থেকো, বিদায়! 👋";
    }

    // ---------- personal-info guard ----------

    /** Returns a Bengali reason, or "" if the draft looks safe. */
    public static String personalInfoProblem(String text) {
        if (text == null) return "";
        StringBuilder norm = new StringBuilder();
        for (char c : text.toCharArray()) {
            int i = "০১২৩৪৫৬৭৮৯".indexOf(c);
            norm.append(i >= 0 ? (char) ('0' + i) : c);
        }
        String t = norm.toString().toLowerCase(Locale.ROOT);
        String digits = t.replaceAll("[^0-9]", "");
        if (t.matches(".*@[a-z0-9_.]{3,}.*")
                || any(t, "facebook.com", "instagram", "whatsapp number",
                        "telegram id", "আমার ঠিকানা", "বাসা নম্বর",
                        "road no", "house no")) {
            return "নিজের পরিচয়/ঠিকানা দেওয়া যাবে না";
        }
        if (t.contains("@") && t.contains(".")) {
            return "ইমেইল দেওয়া যাবে না";
        }
        if (t.contains("http") || t.contains("www.")
                || t.contains(".com") || t.contains(".bd/")) {
            return "লিংক দেওয়া যাবে না";
        }
        if (digits.length() >= 10) {
            return "ফোন নম্বর বা টাকার নম্বর দেওয়া যাবে না";
        }
        if (any(t, "bkash", "বিকাশ", "nagad", "নগদ", "rocket",
                "রকেট", "টাকা পাঠা", "recharge", "রিচার্জ")) {
            return "টাকা-পয়সার কথা বলা যাবে না";
        }
        return "";
    }

    // ---------- open the site ----------

    public static void openSite(Context ctx, AppControl.Reply reply) {
        touchActive();
        cancelPending();
        lastSeen.clear();
        boolean opened = false;
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(SITE_URL));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            // Prefer Chrome when present; otherwise the default browser.
            Intent chrome = new Intent(i);
            chrome.setPackage("com.android.chrome");
            if (chrome.resolveActivity(ctx.getPackageManager()) != null) {
                ctx.startActivity(chrome);
            } else {
                ctx.startActivity(i);
            }
            opened = true;
        } catch (Exception ignored) { }
        boolean a11y = NovaAccessibilityService.isEnabled(ctx);
        if (!opened) {
            reply.reply("Browser খুলতে পারলাম না। নিজে browser-এ "
                    + "twostrangers.bd লিখে খোলো।");
            return;
        }
        reply.reply("👋 Two Strangers খুললাম (twostrangers.bd)।\n"
                + "তুমি নিজে \"Start chatting\" চাপ দাও আর 18+ / "
                + "নিয়মের confirm-টা নিজে করো — ওটা আমি করব না।\n"
                + "চ্যাট শুরু হলে বলো: \"নাম জিজ্ঞেস করো\" বা "
                + "\"পরিচয় দাও\" — আমি লিখে দেখাব, তুমি \"পাঠাও\" "
                + "বললেই শুধু পাঠাব। মেসেজ এলে বলো: \"মেসেজ পড়ো\"।"
                + (a11y ? "" : "\n⚠ মেসেজ পড়া/লেখার জন্য অ্যাপ "
                        + "কন্ট্রোল (Accessibility) চালু লাগবে — "
                        + "Menu → 👋 Two Stranger চ্যাট থেকে চালু করো।"));
        NovaAccessibilityService.log(ctx, "Two Strangers খুললাম");
    }

    // ---------- read incoming chat ----------

    private static boolean isSiteJunk(String s) {
        String low = s.toLowerCase(Locale.ROOT);
        return low.contains("two strangers")
                || low.contains("twostrangers")
                || low.equals("next") || low.equals("start chatting")
                || low.contains("type a message")
                || low.contains("মেসেজ লিখুন")
                || low.contains("strangers online")
                || low.contains("online now")
                || low.contains("is typing")
                || low.contains("typing...")
                || low.equals("you") || low.equals("stranger")
                || low.contains("report") || low.contains("block")
                || low.contains("18+") || low.contains("agree")
                || low.contains("sponsor") || low.length() < 2;
    }

    /** Visible chat lines, oldest first, site UI filtered out. */
    public static List<String> chatLines() {
        List<String> out = new ArrayList<>();
        NovaAccessibilityService svc = NovaAccessibilityService.get();
        if (svc == null) return out;
        for (String t : svc.readChatTexts(40)) {
            if (!isSiteJunk(t) && !out.contains(t)) out.add(t);
        }
        return out;
    }

    public static void readChat(Context ctx, AppControl.Reply reply) {
        touchActive();
        NovaAccessibilityService svc = NovaAccessibilityService.get();
        if (svc == null || !NovaAccessibilityService.isEnabled(ctx)) {
            reply.reply("মেসেজ পড়তে অ্যাপ কন্ট্রোল (Accessibility) "
                    + "চালু করতে হবে। Menu → 👋 Two Stranger চ্যাট → "
                    + "চালু করো বাটন।");
            NovaAccessibilityService.openSettings(ctx);
            return;
        }
        if (!onSite(svc)) {
            reply.reply("Two Strangers site-টা screen-এ দেখছি না, তাই অন্য screen পড়লাম না। Site খুলে আবার বলো: মেসেজ পড়ো");
            return;
        }
        List<String> lines = chatLines();
        if (lines.isEmpty()) {
            reply.reply("চ্যাটে এখনো মেসেজ দেখছি না। চ্যাট শুরু হয়েছে "
                    + "কিনা দেখো, তারপর আবার বলো: মেসেজ পড়ো। "
                    + "নিজে শুরু করতে বলো: নাম জিজ্ঞেস করো।");
            return;
        }
        List<String> fresh = new ArrayList<>();
        for (String t : lines) if (!lastSeen.contains(t)) fresh.add(t);
        lastSeen.clear();
        lastSeen.addAll(lines);
        List<String> show = fresh.isEmpty()
                ? lines.subList(Math.max(0, lines.size() - 4), lines.size())
                : fresh;
        StringBuilder sb = new StringBuilder();
        sb.append(fresh.isEmpty() ? "💬 শেষ মেসেজগুলো:\n"
                : "💬 নতুন মেসেজ এসেছে:\n");
        for (String t : show) sb.append("• ").append(t).append("\n");
        sb.append("উত্তর দিতে নিজে বলো, বা বলো: \"উত্তর সাজাও\" — "
                + "আমি সাজিয়ে লিখে দেখাব, পাঠানো তোমার অনুমতিতে।");
        reply.reply(sb.toString().trim());
    }

    // ---------- draft -> typed -> Md confirms -> send ----------

    /**
     * Prepare a draft: guard personal info, type it into the chat
     * box (if visible), read it back, wait for Md's "পাঠাও".
     * Worker thread.
     */
    public static void prepareDraft(Context ctx, String text,
                                    AppControl.Reply reply) {
        touchActive();
        String clean = text == null ? "" : text.trim();
        if (clean.isEmpty()) {
            replyMain(reply, "কী লিখব? মুখে বলো, আমি লিখে দেখাব।");
            setState(2);
            return;
        }
        String problem = personalInfoProblem(clean);
        if (!problem.isEmpty()) {
            cancelPending();
            replyMain(reply, "⚠ এই মেসেজটা পাঠানো যাবে না: "
                    + problem + "। অপরিচিত মানুষকে নিজের নম্বর/ঠিকানা "
                    + "দিও না — সাইটের নিয়মেও এটা নিষেধ। "
                    + "অন্য কিছু বলো, লিখে দিচ্ছি।");
            setState(2);
            return;
        }
        draft = clean;
        draftTyped = false;
        NovaAccessibilityService svc = NovaAccessibilityService.get();
        if (svc != null && NovaAccessibilityService.isEnabled(ctx) && onSite(svc)) {
            String r = svc.setTextExact(clean);
            draftTyped = "ok".equals(r);
        }
        setState(3);
        replyMain(reply, "✍ লিখলাম: \"" + clean + "\"\n"
                + (draftTyped
                        ? "চ্যাটের বাক্সে লেখা আছে। "
                        : "চ্যাটের লেখার বাক্সটা পেলাম না — সাইটে "
                                + "চ্যাট খুলে বাক্সে চাপ দিয়ে আবার "
                                + "বলো, লিখে দেব। ")
                + "পাঠাব? বলো: পাঠাও / না / বদলে লিখো ...");
    }

    private static void prepareAsync(Context ctx, String text,
                                     AppControl.Reply reply) {
        new Thread(() -> prepareDraft(ctx, text, reply)).start();
    }

    /** Send ONLY after Md's explicit approval. Worker thread. */
    public static void confirmSend(Context ctx, AppControl.Reply reply) {
        if (!stateFresh() || state != 3 || draft.isEmpty()) {
            reply.reply("পাঠানোর মতো তৈরি মেসেজ নেই। আগে বলো কী "
                    + "লিখব, আমি লিখে দেখালে তারপর \"পাঠাও\" বলো।");
            return;
        }
        final String text = draft;
        setState(4); // sending: repeated approval cannot double-send
        reply.reply("পাঠাচ্ছি...");
        new Thread(() -> {
            boolean sent = false;
            NovaAccessibilityService svc = NovaAccessibilityService.get();
            if (svc != null && NovaAccessibilityService.isEnabled(ctx) && onSite(svc)) {
                if (!draftTyped) {
                    // Try typing once more now that Md approved.
                    draftTyped = "ok".equals(svc.setTextExact(text));
                    NovaAccessibilityService.sleep(600);
                }
                if (draftTyped) sent = svc.clickSendButton();
            }
            if (sent) {
                cancelPending();
                NovaAccessibilityService.log(ctx,
                        "Two Stranger মেসেজ পাঠালাম (Md অনুমতি দিয়েছে)");
                replyMain(reply, "মেসেজ পাঠিয়ে দিলাম ✓ "
                        + "উত্তর এলে বলো: মেসেজ পড়ো");
            } else {
                setState(3);
                replyMain(reply, "Send বাটনটা পেলাম না — মেসেজ লেখা "
                        + "আছে, তুমি নিজে Send-এ চাপ দাও। "
                        + "বা আবার বলো: পাঠাও");
            }
        }).start();
    }

    public static void discardDraft(Context ctx, AppControl.Reply reply) {
        boolean wasTyped = draftTyped;
        cancelPending();
        if (wasTyped) {
            new Thread(() -> {
                NovaAccessibilityService svc =
                        NovaAccessibilityService.get();
                if (svc != null) svc.setTextExact("");
            }).start();
        }
        reply.reply("ঠিক আছে, পাঠালাম না। অন্য কিছু বলো, লিখে দেব।");
    }

    // ---------- Gemini suggested reply (still needs approval) ----------

    public static void suggestReply(Context ctx, AppControl.Reply reply) {
        touchActive();
        reply.reply("উত্তর সাজাচ্ছি...");
        new Thread(() -> {
            List<String> lines = onSite(NovaAccessibilityService.get())
                    ? chatLines() : new ArrayList<>();
            String key = prefs(ctx)
                    .getString(SettingsActivity.KEY_GEMINI, "").trim();
            String suggestion = "";
            if (!key.isEmpty()) {
                try {
                    StringBuilder chat = new StringBuilder();
                    int from = Math.max(0, lines.size() - 10);
                    for (int i = from; i < lines.size(); i++) {
                        chat.append(lines.get(i)).append("\n");
                    }
                    String out = GeminiClient.ask(ctx, key,
                            SettingsActivity.resolveModel(ctx),
                            "You help a Bengali user reply in an anonymous "
                                    + "stranger text chat (twostrangers.bd). "
                                    + "Write ONE short, friendly, respectful "
                                    + "reply in Bengali (Bangla script), "
                                    + "1-2 sentences, as the user himself. "
                                    + "If the chat just started or the "
                                    + "stranger's name is unknown, politely "
                                    + "introduce the user by his name and "
                                    + "ask the stranger's name. NEVER include "
                                    + "phone numbers, email, address, social "
                                    + "handles, links or money talk. Never "
                                    + "be romantic, sexual, rude or pushy; "
                                    + "respect a no. Reply ONLY the "
                                    + "message text, nothing else.",
                            "My name: " + myName(ctx)
                                    + "\nMy intro: " + myIntro(ctx)
                                    + "\nChat so far (oldest first):\n"
                                    + (chat.length() == 0
                                            ? "(no messages yet)" : chat));
                    suggestion = out == null ? "" : out.trim();
                } catch (Exception ignored) { }
            }
            if (suggestion.isEmpty()
                    || !personalInfoProblem(suggestion).isEmpty()) {
                suggestion = lines.isEmpty()
                        ? openingText(ctx)
                        : "ভালো লাগলো তোমার সাথে কথা বলে। "
                                + "তুমি কোথা থেকে বলছো?";
                if (key.isEmpty()) {
                    replyMain(reply, "Gemini key নেই (Settings), তাই "
                            + "তৈরি লাইন দিলাম।");
                }
            }
            prepareDraft(ctx, suggestion, reply);
        }).start();
    }

    // ---------- quick actions ----------

    /** Md explicitly asked for a new chat: tap Next (site: twice). */
    public static void nextChat(Context ctx, AppControl.Reply reply) {
        touchActive();
        cancelPending();
        lastSeen.clear();
        NovaAccessibilityService svc = NovaAccessibilityService.get();
        if (svc == null || !NovaAccessibilityService.isEnabled(ctx)) {
            reply.reply("নতুন চ্যাটের জন্য অ্যাপ কন্ট্রোল চালু লাগবে, "
                    + "নয়তো সাইটে নিজে Next বাটনে দুইবার চাপ দাও।");
            return;
        }
        if (!onSite(svc)) {
            reply.reply("Two Strangers site screen-এ নেই, তাই Next চাপলাম না। Site খুলে আবার বলো।");
            return;
        }
        reply.reply("নতুন চ্যাট খুঁজছি...");
        new Thread(() -> {
            String r = svc.clickExactText("Next") ? "ok" : "notfound";
            NovaAccessibilityService.sleep(1200);
            if ("ok".equals(r)) {
                // Site asks to tap Next again to confirm leaving.
                if (!svc.clickExactText("Next")) svc.clickExactText("নতুন চ্যাট");
                NovaAccessibilityService.sleep(2500);
                replyMain(reply, "নতুন চ্যাটের জন্য তৈরি। কেউ এলে "
                        + "বলো: নাম জিজ্ঞেস করো — আমি লিখে দেখাব, "
                        + "তুমি \"পাঠাও\" বললেই পাঠাব।");
            } else {
                replyMain(reply, "Next বাটনটা পেলাম না — সাইটে "
                        + "নিজে Next-এ দুইবার চাপ দাও।");
            }
        }).start();
    }

    // ---------- voice / chat command routing ----------

    /**
     * Pending draft/dictation wins over other commands, so Md's
     * "পাঠাও" is never swallowed. Checked first in AppControl.
     */
    public static boolean handlePending(Context ctx, String raw,
                                        AppControl.Reply reply) {
        if (!stateFresh()) return false;
        String cmd = raw.toLowerCase(Locale.ROOT).trim();

        if (state == 3) {
            // v4.2: negation first — "পাঠাও না" must never send.
            if (isNo(cmd) || VoiceSafety.hasNegation(raw)) {
                discardDraft(ctx, reply);
                return true;
            }
            if (VoiceSafety.isYes(raw)) {
                confirmSend(ctx, reply);
                return true;
            }
            if (any(cmd, "বদলে লিখো", "আবার লিখো", "বদলে দাও")) {
                String text = afterMarker(raw, "বদলে লিখো");
                if (text.isEmpty()) text = afterMarker(raw, "আবার লিখো");
                if (text.isEmpty()) text = afterMarker(raw, "বদলে দাও");
                if (!text.isEmpty()) {
                    prepareAsync(ctx, text, reply);
                    return true;
                }
                setState(2);
                reply.reply("বলো, নতুন করে কী লিখব?");
                return true;
            }
            reply.reply("মেসেজটা তৈরি: \"" + draft + "\" — পাঠাব? "
                    + "বলো: পাঠাও / না / বদলে লিখো ...");
            return true;
        }

        // state == 2: Md's next words are the message itself.
        if (isDictationCancel(cmd)) {
            cancelPending();
            reply.reply("ঠিক আছে, কিছু লিখলাম না।");
            return true;
        }
        String text = dictationText(raw);
        if (text.isEmpty()) {
            reply.reply("কী লিখব? মুখে বলো, লিখে দেখিয়ে অনুমতি "
                    + "নিয়ে পাঠাব।");
            return true;
        }
        prepareAsync(ctx, text, reply);
        return true;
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
        String[] prefixes = {"উত্তর লিখো", "বলো", "লিখো", "লেখো",
                "reply"};
        for (String p : prefixes) {
            if (low.startsWith(p)) {
                t = t.substring(p.length()).trim()
                        .replaceFirst("^[:\\-–—]\\s*", "").trim();
                break;
            }
        }
        return t.replaceAll("^[\"'“”]|[\"'“”]$", "").trim();
    }

    /** Returns true if this was a Two Stranger command. */
    public static boolean handleCommand(Context ctx, String raw,
                                        AppControl.Reply reply) {
        String cmd = raw.toLowerCase(Locale.ROOT).trim();
        boolean named = any(cmd, "two stranger", "twostranger",
                "টু স্ট্রেঞ্জার", "টুস্ট্রেঞ্জার", "stranger চ্যাট",
                "স্ট্রেঞ্জার চ্যাট", "অপরিচিতের সাথে কথা",
                "অপরিচিত মানুষের সাথে");
        if (named) {
            if (any(cmd, "বন্ধ", "থামো", "stop")) {
                stopSession();
                reply.reply("Two Stranger চ্যাট বন্ধ করলাম। "
                        + "কিছু পাঠাইনি।");
                return true;
            }
            if (any(cmd, "মেনু", "screen", "সেটিং", "পরিচয় বসাও",
                    "নাম বসাও")) {
                Intent i = new Intent(ctx, FeaturesActivity.class);
                i.putExtra("screen", "twostranger");
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                ctx.startActivity(i);
                reply.reply("👋 Two Stranger চ্যাটের screen খুললাম — "
                        + "নিজের নাম আর পরিচয় বসিয়ে নাও।");
                return true;
            }
            openSite(ctx, reply);
            return true;
        }
        if (!isActive()) return false;

        if (any(cmd, "মেসেজ পড়ো", "মেসেজ পড়ো", "কী লিখেছে",
                "কি লিখেছে", "উত্তর এসেছে", "নতুন মেসেজ")) {
            readChat(ctx, reply);
            return true;
        }
        if (any(cmd, "নাম জিজ্ঞেস করো", "নাম জিজ্ঞাসা করো",
                "নাম জিজ্ঞেস", "ask name")) {
            prepareAsync(ctx, openingText(ctx), reply);
            return true;
        }
        if (any(cmd, "পরিচয় দাও", "পরিচয় দাও", "আমার পরিচয়",
                "introduce")) {
            prepareAsync(ctx, introText(ctx), reply);
            return true;
        }
        if (any(cmd, "উত্তর সাজাও", "সাজিয়ে দাও", "সাজিয়ে দাও",
                "কী উত্তর দেব", "কি উত্তর দেব", "suggest")) {
            suggestReply(ctx, reply);
            return true;
        }
        if (any(cmd, "বিদায় বলো", "বিদায় বলো", "বিদায় দাও")) {
            prepareAsync(ctx, byeText(), reply);
            return true;
        }
        if (any(cmd, "নতুন চ্যাট", "পরের জন", "next chat",
                "আরেকজন", "অন্য কেউ")) {
            nextChat(ctx, reply);
            return true;
        }
        if (cmd.startsWith("লিখো") || cmd.startsWith("লেখো")
                || cmd.startsWith("বলো ")) {
            String text = dictationText(raw);
            if (!text.isEmpty()) {
                prepareAsync(ctx, text, reply);
                return true;
            }
        }
        return false;
    }
}
