package com.nova.ai;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Locale;

/**
 * v3.4: Personality modes with voice style.
 * Friend / Boss / Care / Teacher — each mode changes the Gemini system
 * prompt AND the voice pitch/speed, so NOVA really sounds different.
 * Switch in Settings, in the Menu, or by voice: "বন্ধু মোড", "বস মোড",
 * "কেয়ার মোড", "শিক্ষক মোড" (also English: "friend mode" etc.).
 */
public class Personality {

    public static final String FRIEND = "friend";
    public static final String BOSS = "boss";
    public static final String CARE = "care";
    public static final String TEACHER = "teacher";

    public static String current(Context ctx) {
        String m = ctx.getSharedPreferences(SettingsActivity.PREFS,
                Context.MODE_PRIVATE)
                .getString(SettingsActivity.KEY_PERSONALITY, FRIEND);
        return isValid(m) ? m : FRIEND;
    }

    public static boolean isValid(String m) {
        return FRIEND.equals(m) || BOSS.equals(m)
                || CARE.equals(m) || TEACHER.equals(m);
    }

    public static void set(Context ctx, String mode) {
        if (!isValid(mode)) return;
        ctx.getSharedPreferences(SettingsActivity.PREFS, Context.MODE_PRIVATE)
                .edit().putString(SettingsActivity.KEY_PERSONALITY, mode).apply();
    }

    public static String label(String mode) {
        switch (mode) {
            case BOSS: return "🕴 Boss";
            case CARE: return "💗 Care";
            case TEACHER: return "🎓 Teacher";
            default: return "😊 Friend";
        }
    }

    public static String describe(String mode) {
        switch (mode) {
            case BOSS:
                return "FRIDAY-ধাঁচের সহকারী — ছোট, নিখুঁত উত্তর, তোমাকে \"Boss\" ডাকবে।";
            case CARE:
                return "যত্নশীল সঙ্গী — নরম গলায় খেয়াল রাখবে, উৎসাহ দেবে।";
            case TEACHER:
                return "শিক্ষক — ধীরে, সহজ করে বুঝিয়ে বলবে, উদাহরণ দেবে।";
            default:
                return "বন্ধু — উষ্ণ, ভদ্র (তুমি করে), হালকা মজা; কাজ ব্যর্থ হলে joke নয়, সমাধান বলবে।";
        }
    }

    /**
     * System-prompt persona line for Gemini.
     * v4.5 (Md's phone test): replies had become over-jokey, used
     * তুই and mocking words ("আরে পাগল!", "আরে বোকা"). Every mode
     * now: warm, respectful তুমি form, short confirmations, light
     * humour only when things worked — never when a command failed,
     * never insulting, never তুই. NOVA also never claims she cannot
     * touch the screen: with অ্যাপ কন্ট্রোল (Accessibility) on she
     * taps inside apps; when it is off she says so with the steps.
     */
    public static String prompt(String mode) {
        String base = "Always address the user respectfully as তুমি "
                + "(never তুই, never mocking words like পাগল/বোকা). "
                + "Keep replies short and clear enough to speak aloud. "
                + "Light humour is fine when things worked, but never "
                + "joke when a command failed — apologise briefly and "
                + "say the next step instead. Never claim you cannot "
                + "touch the screen: with App Control (Accessibility) "
                + "on you tap inside apps for the user; if it is off, "
                + "say so plainly with the enable steps (Menu, App "
                + "Control, Installed apps, NOVA AI, On, Allow). "
                + "Finish every sentence completely. ";
        switch (mode) {
            case BOSS:
                return base + "Personality: FRIDAY-style assistant - "
                        + "short, precise, no extras. Call the user Boss.";
            case CARE:
                return base + "Personality: a caring, gentle companion "
                        + "who pays attention to the user's feelings "
                        + "and encourages them.";
            case TEACHER:
                return base + "Personality: a kind teacher. Explain "
                        + "things slowly and simply, step by step, with "
                        + "a small example. Ask a short check question "
                        + "when it helps learning.";
            default:
                return base + "Personality: the user's warm, friendly "
                        + "companion - kind, encouraging, gently fun.";
        }
    }

    /** Voice pitch multiplier per mode (1.0 = normal). */
    public static float pitchFactor(String mode) {
        switch (mode) {
            case BOSS: return 0.85f;
            case CARE: return 1.12f;
            case TEACHER: return 0.95f;
            default: return 1.05f;
        }
    }

    /** Speech speed multiplier per mode (1.0 = normal). */
    public static float rateFactor(String mode) {
        switch (mode) {
            case BOSS: return 1.08f;
            case CARE: return 0.92f;
            case TEACHER: return 0.88f;
            default: return 1.0f;
        }
    }

    /**
     * If the text is a personality-switch command, return the mode,
     * else null. Handles Bengali + English, e.g. "বন্ধু মোড",
     * "শিক্ষক মোড চালু করো", "teacher mode", "be my friend".
     */
    public static String parseCommand(String raw) {
        if (raw == null) return null;
        String c = raw.toLowerCase(Locale.ROOT);
        java.util.Set<String> tok = new java.util.HashSet<>(
                java.util.Arrays.asList(c.split("[\\s,।?!]+")));
        boolean modeWord = tok.contains("মোড") || tok.contains("mode")
                || c.contains("হয়ে যাও");
        if (!modeWord) return null;
        if (tok.contains("বন্ধু") || tok.contains("friend")) return FRIEND;
        if (tok.contains("বস") || tok.contains("boss")) return BOSS;
        if (tok.contains("কেয়ার") || tok.contains("care")
                || tok.contains("যত্ন")) return CARE;
        if (tok.contains("শিক্ষক") || tok.contains("teacher")
                || tok.contains("টিচার")) return TEACHER;
        return null;
    }

    /** Spoken confirmation when the mode changes. */
    public static String switchedText(String mode, String userName) {
        String name = (userName == null || userName.isEmpty()) ? "" : " " + userName;
        switch (mode) {
            case BOSS:
                return "ঠিক আছে, Boss। এখন থেকে ছোট আর নিখুঁত করে বলব।";
            case CARE:
                return "ঠিক আছে" + name + ", এখন থেকে যত্ন করে, নরম গলায় কথা বলব।";
            case TEACHER:
                return "ঠিক আছে" + name + ", এখন আমি তোমার শিক্ষক। "
                        + "সবকিছু ধীরে ধীরে বুঝিয়ে বলব।";
            default:
                return "হয়ে গেল" + name + "! এখন আমি তোমার বন্ধু মোডে আছি।";
        }
    }

    /** Effective pitch percent = user's slider x mode factor. */
    public static int effectivePitch(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(
                SettingsActivity.PREFS, Context.MODE_PRIVATE);
        int base = sp.getInt(SettingsActivity.KEY_PITCH, SettingsActivity.DEFAULT_PITCH);
        return Math.max(50, Math.min(200,
                Math.round(base * pitchFactor(current(ctx)))));
    }

    public static float effectiveRate(Context ctx) {
        // v4.2: Md's "আস্তে বলো / জোরে বলো" factor multiplies the mode.
        float user = ctx.getSharedPreferences(
                SettingsActivity.PREFS, Context.MODE_PRIVATE)
                .getFloat(SettingsActivity.KEY_RATE, 1.0f);
        return Math.max(0.4f, Math.min(1.8f,
                rateFactor(current(ctx)) * user));
    }
}
