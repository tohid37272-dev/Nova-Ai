package com.nova.ai;

import java.util.Locale;

/**
 * v4.5 — intent precision from Md's v4.4 phone test (2026-12-22).
 *
 * Substring matching caused real failures:
 *  - "আমি ইউটিউবার হতে চাই" opened YouTube (ইউটিউবার contains ইউটিউব).
 *  - "টাচ অন করো" / "টস অন কর" (speech-recognition variants of টর্চ)
 *    fell through to Gemini jokes instead of switching the torch.
 *  - Bare "চালাও" after a failed auto-tap went to Gemini chat,
 *    which claimed NOVA cannot touch the screen.
 *
 * Pure functions only — unit-tested by the v4.5 logic harness with
 * Md's exact utterances.
 */
public class IntentGuard {

    private static String norm(String raw) {
        return raw == null ? "" : raw.toLowerCase(Locale.ROOT).trim();
    }

    private static String[] tokens(String raw) {
        String c = norm(raw).replaceAll("[,।.!?;:\"'“”‘’()\\[\\]{}<>|/\\\\_-]+", " ");
        c = c.replaceAll("\\s+", " ").trim();
        return c.isEmpty() ? new String[0] : c.split(" ");
    }

    private static boolean any(String cmd, String... words) {
        for (String w : words) if (cmd.contains(w)) return true;
        return false;
    }

    /**
     * Word-boundary mention of an app name. Bengali suffixes that
     * keep the same app (ইউটিউবে, ইউটিউবের, ইউটিউবটা, ফেসবুকে) count;
     * different words built on the same stem (ইউটিউবার, ইউটিউবিং,
     * youtuber) do NOT.
     */
    public static boolean mentionsApp(String raw, String... names) {
        for (String tok : tokens(raw)) {
            for (String name : names) {
                String n = name.toLowerCase(Locale.ROOT);
                if (tok.equals(n)) return true;
                if (tok.startsWith(n)) {
                    String suffix = tok.substring(n.length());
                    if (suffix.equals("ে") || suffix.equals("তে")
                            || suffix.equals("এর") || suffix.equals("র")
                            || suffix.equals("টা") || suffix.equals("টি")
                            || suffix.equals("থেকে") || suffix.equals("'s")
                            || suffix.equals("s")) {
                        // "youtubes" is not an app mention either.
                        if (!(n.equals("youtube") && suffix.equals("s"))) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    public static boolean mentionsYouTube(String raw) {
        return mentionsApp(raw, "youtube", "ইউটিউব");
    }

    public static boolean mentionsFacebook(String raw) {
        return mentionsApp(raw, "facebook", "ফেসবুক", "ফেইসবুক");
    }

    public static boolean mentionsWhatsApp(String raw) {
        return mentionsApp(raw, "whatsapp", "হোয়াটসঅ্যাপ", "হোয়াটসঅ্যাপ");
    }

    /** True when he is talking ABOUT being a YouTuber, not commanding. */
    public static boolean isYouTuberStatement(String raw) {
        String cmd = norm(raw);
        boolean about = any(cmd, "ইউটিউবার", "youtuber", "ইউটিউবিং",
                "youtube channel", "ইউটিউব চ্যানেল", "চ্যানেল খুলতে",
                "চ্যানেল বানাতে");
        if (!about) return false;
        // A real command verb aimed at the app still wins.
        return !any(cmd, "খোলো", "খুলো", "open করো", "open করে",
                "চালাও", "search করো", "সার্চ করো");
    }

    /**
     * App-open command: the app is mentioned as a word AND a command
     * verb is present. Statements/desires stay in chat.
     */
    public static boolean isAppOpenCommand(String raw, String... names) {
        if (isYouTuberStatement(raw)) return false;
        if (!mentionsApp(raw, names)) return false;
        String cmd = norm(raw);
        if (any(cmd, "হতে চাই", "হবো", "হতে হবে", "হয়ে যাব",
                "ক্যারিয়ার", "career")) {
            return any(cmd, "খোলো", "খুলো", "open");
        }
        return any(cmd, "খোলো", "খুলো", "খোল", "open", "চালু করো",
                "যাও", "ঢোকো", "start করো");
    }

    /**
     * Torch command incl. speech-recognition variants Md actually
     * produced: টাচ / টস / টচ for টর্চ. Returns 1 = on, -1 = off,
     * 0 = not a torch command. A variant word alone (talking about
     * "touch") is not enough — an on/off verb must be present.
     * "টাচ অফ অন করো" (both words, he kept trying to switch it on)
     * resolves to ON, and NOVA speaks what it did.
     */
    public static int torchCommand(String raw) {
        String cmd = norm(raw);
        boolean word = false;
        for (String tok : tokens(raw)) {
            if (tok.equals("টর্চ") || tok.equals("টাচ") || tok.equals("টস")
                    || tok.equals("টচ") || tok.equals("torch")
                    || tok.equals("flashlight") || tok.equals("টর্চটা")
                    || tok.equals("টাচটা")) {
                word = true;
                break;
            }
        }
        if (!word) return 0;
        boolean on = false, off = false;
        for (String tok : tokens(raw)) {
            if (tok.equals("অন") || tok.equals("on") || tok.equals("জ্বালাও")
                    || tok.equals("জ্বালা") || tok.equals("চালু")
                    || tok.equals("লাগাও")) on = true;
            if (tok.equals("অফ") || tok.equals("off") || tok.equals("বন্ধ")
                    || tok.equals("নিভাও") || tok.equals("নিভা")) off = true;
        }
        if (on && off) return 1;
        if (on) return 1;
        if (off) return -1;
        // Bare "টর্চ" / "টর্চ জ্বালাও" handled above; "টর্চ দাও" = on.
        if (any(cmd, "টর্চ দাও", "টর্চ লাগবে", "আলো দাও")) return 1;
        return 0;
    }

    /**
     * Volume variants: returns up/down/mute/unmute/half or null.
     * Covers ভলুম / সাউন্ড / শব্দ misrecognitions.
     */
    public static String volumeCommand(String raw) {
        String cmd = norm(raw);
        boolean word = any(cmd, "ভলিউম", "ভলুম", "volume", "সাউন্ড",
                "শব্দ");
        if (!word) return null;
        java.util.Set<String> t = new java.util.HashSet<>(java.util.Arrays.asList(tokens(raw)));
        if (t.contains("অর্ধেক") || t.contains("half") || t.contains("৫০") || t.contains("50")) return "half";
        if (t.contains("বন্ধ") || t.contains("চুপ") || t.contains("mute") || t.contains("নীরব")) return "mute";
        if (t.contains("চালু") || t.contains("unmute") || t.contains("খোলো")) return "unmute";
        if (t.contains("বাড়াও") || t.contains("বাড়া") || t.contains("বেশি") || t.contains("up") || t.contains("জোরে")) return "up";
        if (t.contains("কমাও") || t.contains("কমা") || t.contains("কম") || t.contains("down") || t.contains("আস্তে")) return "down";
        return null;
    }

    /**
     * Bare retry after a YouTube search/auto-tap: "চালাও",
     * "চাপ দাও", "প্রথমটা চালাও" — must retry the tap, never go
     * to Gemini chat. Caller checks a recent search exists.
     */
    public static boolean isBarePlayRetry(String raw) {
        String cmd = norm(raw).replaceAll("[,।.!?]+", "").trim();
        return cmd.equals("চালাও") || cmd.equals("চাপ দাও")
                || cmd.equals("প্রথমটা চালাও")
                || cmd.equals("প্রথম ভিডিও চালাও")
                || cmd.equals("প্রথমটায় চাপ দাও")
                || cmd.equals("ওটায় চাপ দাও")
                || cmd.equals("ওটা চালাও")
                || cmd.equals("ক্লিক করো") || cmd.equals("click করো")
                || cmd.equals("চালিয়ে দাও")
                || cmd.equals("আবার চাপ দাও")
                || cmd.equals("আবার চালাও");
    }

    /**
     * "গান সার্চ দাও" family: search/play a song, title may be
     * missing (then last title or ask+capture). Never a format
     * instruction.
     */
    public static boolean isSongSearchRequest(String raw) {
        String cmd = norm(raw);
        if (isYouTuberStatement(raw)) return false;
        boolean searchVerb = any(cmd, "সার্চ দাও", "সার্চ করো",
                "search দাও", "search করো", "খুঁজে দাও", "খুঁজে দে",
                "খোঁজো", "খুঁজো");
        if (!searchVerb) return false;
        return any(cmd, "গান", "ভিডিও", "song", "video")
                || mentionsYouTube(raw)
                || cmd.equals("সার্চ দাও") || cmd.equals("search দাও");
    }

    /** "ওই গানটা চালাও" — refers to the last-mentioned song. */
    public static boolean isLastSongRequest(String raw) {
        String cmd = norm(raw);
        return any(cmd, "ওই গান", "সেই গান", "আগের গানটা চালাও",
                "ওই ভিডিও", "সেই ভিডিও", "ওইটাই চালাও",
                "ওইটা চালাও");
    }

    /**
     * Title-alone detection within song context: short utterance,
     * no question/command words, sharing at least two content words
     * with the last searched title ("তোমায় ছাড়া শূন্য শূন্য লাগে"
     * after searching "তুমি ছাড়া শূন্য শূন্য লাগে").
     */
    public static boolean looksLikeTitleAlone(String raw, String lastTitle) {
        if (raw == null || lastTitle == null || lastTitle.trim().isEmpty()) {
            return false;
        }
        String cmd = norm(raw);
        if (any(cmd, "?", "কী", "কি ", "কেন", "কখন", "কোথায়", "কেমন",
                "চালাও", "খোলো", "করো", "বলো", "হতে চাই", "আমি ",
                "তুমি কি", "সাইট", "প্রোফাইল", "পোফাইল")) {
            return false;
        }
        String[] words = tokens(raw);
        if (words.length < 2 || words.length > 9) return false;
        java.util.Set<String> last = new java.util.HashSet<>();
        for (String w : tokens(lastTitle)) {
            if (w.length() >= 2) last.add(w);
        }
        int shared = 0;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String w : words) {
            if (last.contains(w) && seen.add(w)) shared++;
        }
        return shared >= 2;
    }

    /** Setup summary command: "setup ঠিক আছে কিনা বলো" family. */
    public static boolean isSetupCheckRequest(String raw) {
        String cmd = norm(raw);
        return any(cmd, "setup ঠিক", "সেটআপ ঠিক", "setup চেক",
                "সেটআপ চেক", "setup check", "permission ঠিক", "পারমিশন ঠিক")
                || (cmd.contains("সব ঠিক আছে কিনা") && any(cmd, "বলো", "চেক", "দেখো"));
    }
}
