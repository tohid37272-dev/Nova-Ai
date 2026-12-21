package com.nova.ai;

import java.util.Locale;

/**
 * v4.2 — command-understanding safety.
 *
 * Two old bugs fixed here, in one place so every screen behaves alike:
 *  1. Stop-word shadowing: "টর্চ বন্ধ করো" used to end the whole voice
 *     session because it contains "বন্ধ করো". Now only a BARE stop
 *     phrase stops listening; object + বন্ধ commands reach their
 *     real handler (torch / music / volume ...).
 *  2. Confirmation matching: "করো না" used to match "করো" and execute
 *     a pending send/dangerous action. Now negation is checked FIRST
 *     and yes-matching is token-based, never a substring inside
 *     another word ("নামাজ" must not count as "না", "sender" must
 *     not count as "send").
 */
public class VoiceSafety {

    /** Lowercase, punctuation to spaces, collapsed whitespace. */
    public static String normalize(String raw) {
        if (raw == null) return "";
        String s = raw.toLowerCase(Locale.ROOT).trim();
        // Apostrophes join, not split: "don't" -> "dont" (a negation
        // token), never "don t" which would let "don't send" pass
        // as a yes via the "send" token.
        s = s.replaceAll("['’‘`]", "");
        s = s.replaceAll("[।.!?,;:\"“”()\\[\\]{}<>|/\\\\@#$%^&*_+=~\\-–—]+", " ");
        return s.replaceAll("\\s+", " ").trim();
    }

    private static boolean hasToken(String norm, String... tokens) {
        if (norm.isEmpty()) return false;
        String padded = " " + norm + " ";
        for (String t : tokens) {
            if (padded.contains(" " + t + " ")) return true;
        }
        return false;
    }

    private static boolean hasPhrase(String norm, String... phrases) {
        String padded = " " + norm + " ";
        for (String p : phrases) {
            if (padded.contains(" " + p + " ")) return true;
        }
        return false;
    }

    /**
     * True only for a bare stop phrase. "টর্চ বন্ধ করো",
     * "গান বন্ধ করো", "ভলিউম বন্ধ করো" are NOT stop phrases.
     */
    public static boolean isStopPhrase(String raw) {
        String n = normalize(raw);
        return n.equals("থামো") || n.equals("থামো তো")
                || n.equals("বন্ধ করো") || n.equals("বন্ধ")
                || n.equals("কথা শেষ") || n.equals("bye nova")
                || n.equals("বাই নোভা") || n.equals("stop")
                || n.equals("stop nova") || n.equals("ভয়েস বন্ধ")
                || n.equals("ভয়েস বন্ধ করো") || n.equals("voice বন্ধ করো")
                || n.equals("শোনা বন্ধ করো");
    }

    /**
     * Negation anywhere in a confirmation reply. Checked before any
     * yes-matching, so "করো না" / "পাঠাও না" can never execute.
     */
    public static boolean hasNegation(String raw) {
        String n = normalize(raw);
        if (hasToken(n, "না", "নাহ", "নো", "no", "not", "never", "dont",
                "cant", "wont", "nope",
                "বাতিল", "থাক", "থাকুক", "নেই", "করোনা", "পাঠাওনা")) {
            return true;
        }
        return hasPhrase(n, "করো না", "পাঠাও না", "পাঠিও না",
                "পাঠাবে না", "করবে না", "করবেন না", "দিও না",
                "দেবে না", "চাই না", "লাগবে না", "বাদ দাও",
                "বাতিল করো", "do not", "দরকার নেই");
    }

    /** Clear "no" for a confirmation question (negation or stop). */
    public static boolean isNo(String raw) {
        String n = normalize(raw);
        return hasNegation(raw) || n.equals("থামো") || n.equals("stop")
                || n.equals("বন্ধ করো") || n.equals("cancel")
                || hasToken(n, "cancel");
    }

    /**
     * Clear affirmative only. Negation wins over everything, and
     * matching is by whole token/phrase, not substring.
     */
    public static boolean isYes(String raw) {
        if (hasNegation(raw)) return false;
        String n = normalize(raw);
        if (hasPhrase(n, "ঠিক আছে", "পাঠিয়ে দাও", "করে দাও",
                "হ্যাঁ করো", "হ্যাঁ পাঠাও")) {
            return true;
        }
        return hasToken(n, "হ্যাঁ", "হ্যা", "yes", "ok", "okay",
                "করো", "পাঠাও", "send");
    }
}
