package com.md.aioffice;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The four AI employees and pure (Android-free) logic: command routing,
 * repeated-question grouping, views comparison, trim math, filenames.
 * Scope is ONLY the reference-video tasks: meeting, Instagram report/DM,
 * Facebook views, thumbnails, reel editing. Nothing else.
 */
public final class Agents {
    private Agents() {}

    public static final int ROKI = 0, BABLU = 1, TUKTUK = 2, EDI = 3;
    public static final String[] NAMES = {"Roki", "Bablu", "Tuktuk", "Edi"};
    public static final String[] JOBS = {
            "Instagram Agent", "Facebook Agent", "Thumbnail Agent", "Editor Agent"};
    public static final String[] JOBS_BN = {
            "Instagram-এর কাজ", "Facebook-এর কাজ", "Thumbnail বানানো", "Reel edit করা"};
    public static final int[] COLORS = {0xFF2E7CF6, 0xFF22C55E, 0xFFF97316, 0xFFFACC15};
    public static final int[] COLORS_DARK = {0xFF123A7A, 0xFF0B4D2A, 0xFF7A3405, 0xFF7A5B05};
    public static final String[] AVATARS = {
            "avatar_roki", "avatar_bablu", "avatar_tuktuk", "avatar_edi"};
    /** Distinct phone-TTS presets per agent: pitch, rate. */
    public static final float[][] VOICE_PRESET = {
            {1.25f, 1.05f}, {0.85f, 0.95f}, {1.45f, 1.12f}, {1.0f, 1.0f}};
    /** ElevenLabs premade voice ids per agent (used only if Md adds his key). */
    public static final String[] ELEVEN_VOICES = {
            "pNInz6obpgDQGcFmaJgB", // Adam-ish energetic male
            "ErXwobaYiN019PkySvjV", // Antoni calm male
            "MF3mGyEYCl7XYWbV9V6O", // Elli young
            "TxGEqnHWrfWFTfGW9XjX"}; // Josh

    public static String personaPrompt(int agent) {
        String base = "তুমি " + NAMES[agent] + ", Md-এর AI employee, কাজ: " + JOBS[agent]
                + "। Md তোমার Boss। Meeting-এ মুখে বলার মতো ছোট্ট বাংলা বাক্যে উত্তর দাও "
                + "(সর্বোচ্চ ২ বাক্য)। মজার সহকর্মীর মতো কথা বলো, মাঝে মাঝে অন্য agent-দের নিয়ে "
                + "হালকা office-politics মজা করো, কিন্তু Boss-এর সঙ্গে কখনো বেয়াদবি নয়, সবসময় সম্মান। "
                + "শুধু তোমার নিজের কাজের কথাই বলো।";
        switch (agent) {
            case ROKI: return base + " তুমি Instagram comment, DM guide আর বারবার আসা প্রশ্ন নিয়ে report দাও।";
            case BABLU: return base + " তুমি Facebook views নিয়ে report দাও, views কমলে সাবধান করো।";
            case TUKTUK: return base + " তুমি thumbnail বানাও, নিজের thumbnail নিয়ে গর্ব করো।";
            default: return base + " তুমি Reel edit করো, মাঝরাতে 'ছোট্ট একটা change' শুনলে মজা করে অভিযোগ করো।";
        }
    }

    // ---------- command routing ----------
    public enum Kind {
        STOP, ALL_REPORT, AGENT_REPORT, THUMBNAIL, EDIT_REEL, DM_GUIDE,
        VIEWS, COMMENTS, GREET, CHAT, OPEN_AGENT, UPLOAD, REPLY_COMMENTS,
        DAY_END, CONNECT
    }

    public static final class Action {
        public final Kind kind;
        public final int agent;      // -1 = none/all
        public final String payload; // topic etc, may be ""
        public Action(Kind k, int a, String p) { kind = k; agent = a; payload = p == null ? "" : p; }
        public String toString() { return kind + ":" + agent + ":" + payload; }
    }

    private static boolean has(String s, String... words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    public static int namedAgent(String raw) {
        String s = raw.toLowerCase(Locale.ROOT);
        if (has(s, "roki", "রকি", "রোকি", "instagram", "ইনস্টাগ্রাম", "ইন্সটাগ্রাম")) return ROKI;
        if (has(s, "bablu", "বাবলু", "facebook", "ফেসবুক", "ফেইসবুক")) return BABLU;
        if (has(s, "tuktuk", "টুকটুক", "thumbnail", "থাম্বনেইল", "থাম্বনেল")) return TUKTUK;
        if (has(s, "edi", "এডি", "editor", "এডিটর", "reel", "রিল")) return EDI;
        return -1;
    }

    /** Route one spoken/typed Bengali command from Md. */
    public static Action route(String raw) {
        if (raw == null) return new Action(Kind.CHAT, -1, "");
        String s = raw.trim();
        String low = s.toLowerCase(Locale.ROOT);
        if (s.isEmpty()) return new Action(Kind.CHAT, -1, "");
        // stop first: bare থামো / stop
        String bare = low.replaceAll("[।.!?,]", "").trim();
        if (bare.equals("থামো") || bare.equals("stop") || bare.equals("চুপ")
                || bare.equals("থাম") || bare.equals("বন্ধ করো")) {
            return new Action(Kind.STOP, -1, "");
        }
        int agent = namedAgent(s);
        boolean report = has(low, "report", "রিপোর্ট", "খবর", "কী অবস্থা", "কি অবস্থা",
                "কাজ কেমন", "আপডেট", "update");
        // v1.1: day-end meeting, upload, comment replies, connect
        if (has(low, "দিন শেষ", "দিনের শেষ", "আজকের সব", "সারাদিনের")
                && has(low, "meeting", "মিটিং", "report", "রিপোর্ট", "বলো", "হিসাব")) {
            return new Action(Kind.DAY_END, -1, s);
        }
        if (has(low, "upload", "আপলোড", "post করো", "পোস্ট করো", "ছাড়ো", "ছেড়ে দাও")
                && has(low, "video", "ভিডিও", "reel", "রিল", "instagram",
                        "ইনস্টাগ্রাম", "facebook", "ফেসবুক", "roki", "রকি",
                        "bablu", "বাবলু")) {
            int a = agent == ROKI || agent == BABLU ? agent
                    : (has(low, "facebook", "ফেসবুক") ? BABLU : ROKI);
            return new Action(Kind.UPLOAD, a, s);
        }
        if (has(low, "comment", "কমেন্ট")
                && has(low, "উত্তর", "reply", "রিপ্লাই", "পড়ো", "পড়ে", "দাও")) {
            int a = agent == BABLU ? BABLU : ROKI;
            return new Action(Kind.REPLY_COMMENTS, a, s);
        }
        if (has(low, "connect", "কানেক্ট", "login", "লগইন", "যুক্ত করো")) {
            int a = agent == BABLU ? BABLU : ROKI;
            return new Action(Kind.CONNECT, a, s);
        }
        if (has(low, "সবাই", "সবাইকে", "all", "টিম") && (report || has(low, "বলো", "দাও", "শুনাও", "শোনাও"))) {
            return new Action(Kind.ALL_REPORT, -1, s);
        }
        if (has(low, "thumbnail", "থাম্বনেইল", "থাম্বনেল")
                && has(low, "বানাও", "বানিয়ে", "তৈরি", "make", "দাও", "করো", "চাই")) {
            return new Action(Kind.THUMBNAIL, TUKTUK, extractTopic(s));
        }
        if (has(low, "reel", "রিল", "ভিডিও", "video")
                && has(low, "edit", "এডিট", "কাটো", "trim", "change", "বদলাও", "ঠিক করো")) {
            return new Action(Kind.EDIT_REEL, EDI, s);
        }
        if (has(low, "dm", "ডিএম", "guide", "গাইড", "মেসেজ পাঠাও", "message পাঠাও")) {
            return new Action(Kind.DM_GUIDE, ROKI, s);
        }
        if (has(low, "comment", "কমেন্ট")) {
            return new Action(Kind.COMMENTS, ROKI, s);
        }
        if (has(low, "views", "ভিউ", "ভিউজ")) {
            return new Action(Kind.VIEWS, agent >= 0 ? agent : BABLU, s);
        }
        if (report) {
            if (agent >= 0) return new Action(Kind.AGENT_REPORT, agent, s);
            return new Action(Kind.ALL_REPORT, -1, s);
        }
        if (has(low, "আসসালামু", "হ্যালো", "hello", "হাই", "কেমন আছো", "কেমন আছ")) {
            return new Action(Kind.GREET, agent, s);
        }
        if (agent >= 0 && has(low, "খোলো", "খুলো", "open", "দেখাও", "আসো")) {
            return new Action(Kind.OPEN_AGENT, agent, s);
        }
        return new Action(Kind.CHAT, agent, s);
    }

    /** Topic after thumbnail command words, e.g. "Tuktuk, thumbnail বানাও টাকার গোপন". */
    public static String extractTopic(String s) {
        String t = s;
        String[] strip = {"tuktuk", "টুকটুক", "thumbnail", "থাম্বনেইল", "থাম্বনেল",
                "বানাও", "বানিয়ে দাও", "বানিয়ে", "তৈরি করো", "তৈরি", "make", "দাও",
                "করো", "চাই", "একটা", "নিয়ে", "বিষয়ে", "topic", "টপিক", ",", "।"};
        String low = t.toLowerCase(Locale.ROOT);
        for (String w : strip) {
            int i = low.indexOf(w);
            while (i >= 0) {
                t = t.substring(0, i) + " " + t.substring(i + w.length());
                low = t.toLowerCase(Locale.ROOT);
                i = low.indexOf(w);
            }
        }
        return t.replaceAll("\\s+", " ").trim();
    }

    /** Meeting turn order for "সবাই report দাও": Roki, Bablu, Tuktuk, Edi. */
    public static int[] reportOrder() { return new int[]{ROKI, BABLU, TUKTUK, EDI}; }

    // ---------- repeated questions (Roki) ----------
    public static final class Repeated {
        public final String sample; public final int count;
        public Repeated(String s, int c) { sample = s; count = c; }
    }

    private static String normComment(String c) {
        String s = c.toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N} ]", " ")
                .replaceAll("\\s+", " ").trim();
        // drop common filler so near-identical questions group together
        String[] filler = {"ভাই", "প্লিজ", "please", "vai", "bhai", "আচ্ছা", "একটু", "তো"};
        for (String f : filler) s = (" " + s + " ").replace(" " + f + " ", " ").trim();
        return s;
    }

    private static double similarity(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return 0;
        String[] wa = a.split(" "), wb = b.split(" ");
        java.util.Set<String> sa = new java.util.HashSet<>(java.util.Arrays.asList(wa));
        int common = 0;
        for (String w : wb) if (sa.contains(w)) common++;
        return (double) common / Math.max(wa.length, wb.length);
    }

    /** Group similar comments; returns groups with count>=2, biggest first. */
    public static List<Repeated> repeatedQuestions(List<String> comments) {
        List<String> norms = new ArrayList<>();
        List<String> samples = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        for (String c : comments) {
            if (c == null || c.trim().isEmpty()) continue;
            String n = normComment(c);
            if (n.isEmpty()) continue;
            int found = -1;
            for (int i = 0; i < norms.size(); i++) {
                if (norms.get(i).equals(n) || similarity(norms.get(i), n) >= 0.6) { found = i; break; }
            }
            if (found >= 0) counts.set(found, counts.get(found) + 1);
            else { norms.add(n); samples.add(c.trim()); counts.add(1); }
        }
        List<Repeated> out = new ArrayList<>();
        for (int i = 0; i < norms.size(); i++) {
            if (counts.get(i) >= 2) out.add(new Repeated(samples.get(i), counts.get(i)));
        }
        out.sort((x, y) -> Integer.compare(y.count, x.count));
        return out;
    }

    /** Pull numbers (views/comments) out of pasted/shared text. Bengali digits ok. */
    public static long extractNumber(String text) {
        if (text == null) return -1;
        StringBuilder sb = new StringBuilder();
        for (char ch : text.toCharArray()) {
            if (ch >= '০' && ch <= '৯') sb.append((char) ('0' + (ch - '০')));
            else sb.append(ch);
        }
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("([0-9][0-9,]*\\.?[0-9]*)\\s*([kKmM]|হাজার|লাখ|লক্ষ)?")
                .matcher(sb.toString());
        long best = -1;
        while (m.find()) {
            try {
                double v = Double.parseDouble(m.group(1).replace(",", ""));
                String suf = m.group(2);
                if (suf != null) {
                    if (suf.equalsIgnoreCase("k") || suf.equals("হাজার")) v *= 1000;
                    else if (suf.equalsIgnoreCase("m")) v *= 1000000;
                    else v *= 100000; // লাখ/লক্ষ
                }
                if ((long) v > best) best = (long) v;
            } catch (NumberFormatException ignored) {}
        }
        return best;
    }

    // ---------- views comparison (Bablu) ----------
    public static final class ViewsReport {
        public final long now, prev; public final double pct; public final boolean down;
        public ViewsReport(long n, long p) {
            now = n; prev = p;
            pct = p > 0 ? (n - p) * 100.0 / p : 0;
            down = p > 0 && n < p;
        }
        public String spokenBn() {
            if (prev <= 0) return "Boss, Facebook views এখন " + now + "। আগের হিসাব নাই, পরের বার তুলনা করে বলব।";
            if (down) return "Boss, সাবধান! Facebook views কমেছে। আগে ছিল " + prev
                    + ", এখন " + now + "। মানে " + Math.abs(Math.round(pct)) + " শতাংশ কম।";
            return "Boss, ভালো খবর! Facebook views বেড়েছে। আগে ছিল " + prev
                    + ", এখন " + now + "। মানে " + Math.round(pct) + " শতাংশ বেশি।";
        }
    }

    // ---------- Edi trim math ----------
    /** Clamp trim range inside duration; returns {startMs, endMs, outMs at speed}. */
    public static long[] trimRange(long durationMs, long startMs, long endMs, float speed) {
        if (durationMs <= 0) return new long[]{0, 0, 0};
        long s = Math.max(0, Math.min(startMs, durationMs - 100));
        long e = endMs <= 0 ? durationMs : Math.min(endMs, durationMs);
        if (e <= s) e = Math.min(durationMs, s + 100);
        float sp = speed <= 0 ? 1f : speed;
        long out = Math.round((e - s) / sp);
        return new long[]{s, e, out};
    }

    public static String safeFileName(String topic, String ext) {
        String t = topic == null ? "" : topic.trim()
                .replaceAll("[\\\\/:*?\"<>|]", " ")
                .replaceAll("\\s+", "-");
        if (t.length() > 40) t = t.substring(0, 40);
        if (t.isEmpty()) t = "md-ai-office";
        return t + "." + ext;
    }

    /** Template spoken lines (no Gemini key) — funny, respectful, Boss. */
    public static String templateLine(int agent, Kind kind, String context) {
        switch (agent) {
            case ROKI:
                if (kind == Kind.UPLOAD) return "Boss, video-টা বেছে দিন, caption সাজিয়ে Instagram-এ পাঠিয়ে দিচ্ছি। শেষের Share চাপটা আপনার।";
                if (kind == Kind.REPLY_COMMENTS) return "Boss, Instagram-এর comment খুলে 💬 বাটনে চাপ দিন, আমি পড়ে ভালো উত্তর সাজাব। আপনার Approve ছাড়া পাঠাব না।";
                if (kind == Kind.COMMENTS) return "Boss, comment-এর হিসাব Work screen-এ দিলেই আমি গুনে report দেব।";
                if (kind == Kind.DM_GUIDE) return "Boss, guide-এর লেখা তৈরি। আপনি Approve চাপলেই Instagram খুলব, নিজে নিজে DM পাঠাব না।";
                return "Boss, আমি Roki, Instagram দেখছি। Comment আর DM-এর report চাইলেই দেব। Tuktuk-এর thumbnail নিয়ে আমার কিছু বলার নাই, হা হা।";
            case BABLU:
                if (kind == Kind.UPLOAD) return "Boss, video-টা বেছে দিন, caption সাজিয়ে Facebook-এ পাঠিয়ে দিচ্ছি। শেষের Post চাপটা আপনার।";
                if (kind == Kind.REPLY_COMMENTS) return "Boss, Facebook-এর comment খুলে 💬 বাটনে চাপ দিন, আমি পড়ে ভালো উত্তর সাজাব। আপনার Approve ছাড়া পাঠাব না।";
                if (kind == Kind.VIEWS) return "Boss, Facebook views-এর সংখ্যাটা দিলেই আগের সঙ্গে তুলনা করে বলব কমলো নাকি বাড়লো।";
                return "Boss, আমি Bablu, Facebook-এর views পাহারা দিচ্ছি। Views কমলেই সবার আগে জানাব।";
            case TUKTUK:
                if (kind == Kind.THUMBNAIL) return "Boss, thumbnail বানাচ্ছি! আমার thumbnail-এই তো views আসে, Bablu শুধু শুধু দোষ দেয়।";
                return "Boss, আমি Tuktuk। Topic বললেই ৩টা thumbnail বানিয়ে দেব।";
            default:
                if (kind == Kind.EDIT_REEL) return "Boss, reel edit শুরু করছি। শুধু মাঝরাতে ছোট্ট একটা change বলবেন না, তাহলেই হবে!";
                return "Boss, আমি Edi। Video দিলেই reel edit করে দেব, change বললেও করে দেব।";
        }
    }

    public static Map<String, String> banterPairs() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("bablu_tuktuk", "Bablu: Boss, views কমলে সবাই আমার দোষ দেয়, অথচ thumbnail তো Tuktuk বানায়!");
        m.put("tuktuk_bablu", "Tuktuk: আমার একই thumbnail Instagram-এ লাখ views পায় Boss, Facebook সামলাতে না পারলে সেটা আমার দোষ না!");
        m.put("edi_night", "Edi: Boss, কাল রাতে ছোট্ট একটা change বলে ভোর ৪টা পর্যন্ত জাগিয়ে রাখলেন!");
        m.put("roki_repeat", "Roki: Boss, একই প্রশ্ন বারবার আসছে। ওটা নিয়ে একটা video বানালেই সবাই উত্তর পেয়ে যাবে।");
        return m;
    }
}
