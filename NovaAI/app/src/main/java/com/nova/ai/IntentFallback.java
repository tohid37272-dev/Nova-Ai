package com.nova.ai;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * v4.6 Gemini intent fallback.
 *
 * Gemini may only classify into a fixed action list. The result is
 * converted back into a normal NOVA command and sent through the same
 * local router, so call/SMS/delete/send confirmation gates cannot be
 * bypassed. Unknown actions, extra JSON keys, oversized fields, parse
 * errors and timeouts all fall back to ordinary chat.
 */
public class IntentFallback {

    public interface Router { boolean route(String canonicalCommand); }
    public interface ChatFallback { void chat(); }

    public static final Set<String> ACTIONS = new HashSet<>(Arrays.asList(
            "open_app", "youtube_play", "youtube_search", "call", "sms",
            "note", "reminder", "timer", "torch", "volume", "media",
            "weather", "news", "big_task", "make_video", "chat"));

    public static class Intent {
        public String action = "";
        public String entity = "";
        public String app = "";
        public String text = "";
    }

    private static boolean any(String s, String... words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    /** Conservative gate: likely commands only, not plain questions. */
    public static boolean looksLikeCommand(String raw) {
        if (raw == null) return false;
        String cmd = raw.toLowerCase(Locale.ROOT).trim();
        if (cmd.length() < 3 || cmd.length() > 220) return false;
        if (VoiceSafety.isStopPhrase(raw)) return false;
        if (any(cmd, "হতে চাই", "portfolio", "পোর্টফোলিও", "পোফাইল",
                "ইউটিউবার", "youtuber", "ক্যারিয়ার", "career")) return false;
        if (any(cmd, "করো না", "খোলো না", "পাঠাও না", "চালাও না",
                "don't", "do not", "never ")) return false;
        boolean question = cmd.endsWith("?") || cmd.endsWith("？")
                || any(cmd, "কেন ", "কীভাবে", "কিভাবে", "কী ", "কি ",
                "কেমন আছ", "কোথায়", "কখন ", "what is", "why ",
                "how do", "explain", "বুঝিয়ে বলো", "মানে কী", "মানে কি");
        boolean weatherQuestion = any(cmd, "আবহাওয়া", "weather")
                && any(cmd, "কেমন", "বলো", "দেখাও", "জানাও");
        if (question && !weatherQuestion) return false;
        return any(cmd,
                "খোলো", "খুলো", "খুলে", "open", "চালাও", "চালু করো",
                "বন্ধ করো", "কল করো", "কল দাও", "ফোন করো", "call",
                "sms", "এসএমএস", "মেসেজ পাঠাও", "নোট", "note",
                "reminder", "রিমাইন্ডার", "মনে করিয়ে", "timer", "টাইমার",
                "টর্চ", "torch", "ভলিউম", "volume", "গান", "ভিডিও",
                "youtube", "ইউটিউব", "আবহাওয়া", "weather", "খবর",
                "news", "বড় কাজ", "সার্চ", "search", "খুঁজে দাও",
                "বাড়াও", "কমাও", "থামাও", "পরের", "আগের", "লাগাও", "দিয়ে দাও", "করে দাও");
    }

    /** Strict parser. Returns null for invalid/malicious output. */
    public static Intent parse(String json) {
        try {
            if (json == null) return null;
            String s = json.trim();
            if (s.startsWith("```")) {
                int first = s.indexOf('{');
                int last = s.lastIndexOf('}');
                if (first < 0 || last <= first) return null;
                s = s.substring(first, last + 1);
            }
            if (!s.startsWith("{") || !s.endsWith("}")) return null;
            JSONObject o = new JSONObject(s);
            java.util.Iterator<String> keys = o.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                if (!k.equals("action") && !k.equals("entity")
                        && !k.equals("app") && !k.equals("text")) return null;
                if (!(o.get(k) instanceof String)) return null;
            }
            Intent in = new Intent();
            in.action = o.optString("action", "").trim().toLowerCase(Locale.ROOT);
            in.entity = clean(o.optString("entity", ""));
            in.app = clean(o.optString("app", ""));
            in.text = clean(o.optString("text", ""));
            if (!ACTIONS.contains(in.action)) return null;
            if (in.entity.length() > 160 || in.app.length() > 80
                    || in.text.length() > 500) return null;
            if (!hasRequiredFields(in)) return null;
            return in;
        } catch (Exception e) {
            return null;
        }
    }

    private static String clean(String s) {
        return s == null ? "" : s.replaceAll("[\\r\\n\\t]+", " ")
                .replaceAll("\\s+", " ").trim();
    }

    private static boolean hasRequiredFields(Intent in) {
        switch (in.action) {
            case "open_app": return !first(in.app, in.entity).isEmpty();
            case "youtube_play":
            case "youtube_search":
            case "call":
            case "note":
            case "reminder":
            case "timer":
            case "big_task":
            case "make_video":
                return !first(in.text, in.entity).isEmpty();
            case "sms":
                return !first(in.entity, in.app).isEmpty() && !in.text.isEmpty();
            case "torch":
            case "volume":
            case "media":
                return !first(in.entity, in.text).isEmpty();
            default:
                return true; // weather/news/chat may omit entity
        }
    }

    private static String first(String a, String b) {
        return a != null && !a.trim().isEmpty() ? a.trim()
                : b == null ? "" : b.trim();
    }

    /** Convert to an existing local command. Null means normal chat. */
    public static String canonical(Intent in) {
        if (in == null) return null;
        String entity = first(in.entity, in.text);
        String text = first(in.text, in.entity);
        switch (in.action) {
            case "open_app": return first(in.app, in.entity) + " খোলো";
            case "youtube_play":
                return "youtube open করে গান নাম " + text + " চালাও";
            case "youtube_search":
                return "YouTube-এ " + text + " সার্চ করো";
            case "call": return entity + "কে কল করো";
            case "sms":
                return first(in.entity, in.app) + "কে SMS পাঠাও " + in.text;
            case "note": return "নোট লেখো " + text;
            case "reminder": return "reminder দাও " + text;
            case "timer": {
                String n = entity.replaceAll("[^0-9০-৯]", "");
                return n.isEmpty() ? text + " timer দাও"
                        : n + " মিনিটের timer দাও";
            }
            case "torch": {
                String e = entity.toLowerCase(Locale.ROOT);
                return any(e, "off", "বন্ধ", "নিভা", "অফ")
                        ? "টর্চ বন্ধ করো" : "টর্চ জ্বালাও";
            }
            case "volume": {
                String e = entity.toLowerCase(Locale.ROOT);
                if (any(e, "down", "কম", "আস্তে")) return "ভলিউম কমাও";
                if (any(e, "mute", "বন্ধ", "চুপ")) return "ভলিউম বন্ধ করো";
                if (any(e, "half", "অর্ধেক", "50", "৫০")) return "ভলিউম অর্ধেক করো";
                if (any(e, "unmute", "চালু")) return "ভলিউম চালু করো";
                return "ভলিউম বাড়াও";
            }
            case "media": {
                String e = entity.toLowerCase(Locale.ROOT);
                if (any(e, "pause", "stop", "থাম", "বন্ধ")) return "গান থামাও";
                if (any(e, "next", "পরের")) return "পরের গান";
                if (any(e, "prev", "previous", "আগের")) return "আগের গান";
                return "গান আবার চালাও";
            }
            case "weather":
                return entity.isEmpty() ? "আবহাওয়া কেমন"
                        : entity + " আবহাওয়া কেমন";
            case "news": return "আজকের খবর বলো";
            case "big_task": return "বড় কাজ: " + text;
            case "make_video": return "ভিডিও বানাও " + text;
            default: return null;
        }
    }

    /**
     * Returns true if fallback owns this turn. Router/chat callbacks run
     * on the main thread and must preserve the caller's voice/typed origin.
     */
    public static boolean tryHandle(Context ctx, String raw,
                                    Router router, ChatFallback chat) {
        if (!looksLikeCommand(raw)) return false;
        SharedPreferences sp = ctx.getSharedPreferences(
                SettingsActivity.PREFS, Context.MODE_PRIVATE);
        String key = sp.getString(SettingsActivity.KEY_GEMINI, "");
        if (key == null || key.trim().isEmpty()) return false;
        final String apiKey = key.trim();
        final String model = SettingsActivity.resolveModel(ctx);
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            String canonical = null;
            ExecutorService exec = Executors.newSingleThreadExecutor();
            try {
                Future<String> future = exec.submit(() -> GeminiClient.ask(app, apiKey, model,
                        "Classify the user's Bengali/English phone command. Reply ONLY strict JSON "
                                + "{\"action\":\"...\",\"entity\":\"...\",\"app\":\"...\",\"text\":\"...\"}. "
                                + "Allowed action values ONLY: open_app,youtube_play,youtube_search,call,sms,note,reminder,timer,torch,volume,media,weather,news,big_task,make_video,chat. "
                                + "make_video is only for creating/generating a new video on a topic (text=topic), never for playing an existing video. "
                                + "Use chat for questions, statements, negated commands, banking/payment/password/delete/install/post requests, or anything not clearly one allowed action. "
                                + "entity is target/name/city/number/direction. app is app name. text is message/title/note/reminder/task. Do not invent missing names or numbers.",
                        raw));
                String out = future.get(8, TimeUnit.SECONDS);
                canonical = canonical(parse(out));
            } catch (Exception ignored) {
                canonical = null;
            } finally {
                exec.shutdownNow();
            }
            final String command = canonical;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (command == null || !router.route(command)) chat.chat();
            });
        }).start();
        return true;
    }
}
