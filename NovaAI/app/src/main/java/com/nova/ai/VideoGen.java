package com.nova.ai;

import android.content.Context;
import android.content.Intent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * v4.7 — 🎬 AI Video Generator for Md's YouTube work.
 *
 * Honest scope: this is NOT Veo-style motion generation. NOVA writes
 * the script with Gemini, makes a scene image per scene (Gemini image
 * model when his key allows, otherwise a drawn cinematic card),
 * narrates in Bengali with the phone voice, burns subtitles and
 * assembles a real uploadable MP4 on the phone (VideoMaker).
 * Nothing is uploaded or posted automatically — Md shares/uploads
 * himself from the result screen.
 *
 * This class holds the pure logic (script parsing, template fallback,
 * voice-topic extraction, timing, subtitle wrapping, filenames) so it
 * can be harness-tested, plus the voice-command entry point.
 */
public class VideoGen {

    // format
    public static final int FORMAT_WIDE = 0;   // YouTube 16:9
    public static final int FORMAT_SHORTS = 1; // Shorts 9:16
    // type
    public static final int TYPE_STORY = 0;    // গল্প
    public static final int TYPE_DOC = 1;      // তথ্যচিত্র
    public static final int TYPE_INFO = 2;     // তথ্য-ভিডিও
    // length
    public static final int LEN_SHORT = 0;     // ~30-45s
    public static final int LEN_1MIN = 1;
    public static final int LEN_3MIN = 2;

    public static class Scene {
        public String narration = "";
        public String visualPrompt = "";
        public String subtitle = "";
    }

    public static class Script {
        public String title = "";
        public String description = "";
        public List<String> tags = new ArrayList<>();
        public List<Scene> scenes = new ArrayList<>();
        public boolean fromTemplate = false;
    }

    public static class Options {
        public String topic = "";
        public int format = FORMAT_WIDE;
        public int type = TYPE_STORY;
        public int length = LEN_1MIN;
    }

    public static int sceneCountFor(int length) {
        if (length == LEN_SHORT) return 5;
        if (length == LEN_3MIN) return 20;
        return 7;
    }

    public static String typeName(int type) {
        if (type == TYPE_DOC) return "তথ্যচিত্র (documentary)";
        if (type == TYPE_INFO) return "তথ্য-ভিডিও";
        return "গল্প";
    }

    /** Prompt that asks Gemini for a strict-JSON video script. */
    public static String scriptPrompt(Options o) {
        int scenes = sceneCountFor(o.length);
        String style = o.type == TYPE_DOC
                ? "a Bengali true-story documentary narration, factual and emotional, no invented readable documents"
                : o.type == TYPE_INFO
                ? "a Bengali informative explainer narration, clear points, friendly"
                : "a Bengali emotional story narration with a hook in scene 1 and a soft ending";
        return "You are writing a YouTube video script in Bengali for a Bangladeshi creator.\n"
                + "Topic: " + o.topic + "\n"
                + "Style: " + style + ".\n"
                + "Exactly " + scenes + " scenes. Each scene narration_bn is spoken Bengali, "
                + "15-22 words, simple words, no English sentences. subtitle_bn is a short "
                + "on-screen Bengali line (max 8 words) for that scene. visual_prompt_en is an "
                + "English image prompt for one cinematic scene image, no text in image, "
                + (o.format == FORMAT_SHORTS ? "vertical 9:16 composition" : "wide 16:9 composition") + ".\n"
                + "Reply ONLY with strict JSON, no markdown, in this shape:\n"
                + "{\"title\":\"Bengali YouTube title with a question or hook\","
                + "\"description\":\"2-3 line Bengali description with hashtags\","
                + "\"tags\":[\"tag1\",\"tag2\"],"
                + "\"scenes\":[{\"narration_bn\":\"...\",\"visual_prompt_en\":\"...\","
                + "\"subtitle_bn\":\"...\"}]}\n"
                + "8-12 tags, Bengali and English mixed. Do not invent fake facts about real "
                + "people; for documentary topics stay with widely known facts and hedge.";
    }

    /**
     * Robust script parser. Returns null when unusable so the caller
     * can retry once, then fall back to the template script.
     */
    public static Script parseScript(String json, Options o) {
        try {
            if (json == null) return null;
            String s = json.trim();
            int first = s.indexOf('{');
            int last = s.lastIndexOf('}');
            if (first < 0 || last <= first) return null;
            s = s.substring(first, last + 1);
            JSONObject root = new JSONObject(s);
            Script sc = new Script();
            sc.title = clean(root.optString("title", ""), 140);
            sc.description = clean(root.optString("description", ""), 1200);
            JSONArray tags = root.optJSONArray("tags");
            if (tags != null) {
                for (int i = 0; i < tags.length() && sc.tags.size() < 15; i++) {
                    String t = clean(tags.optString(i, ""), 60);
                    if (!t.isEmpty()) sc.tags.add(t);
                }
            }
            JSONArray arr = root.optJSONArray("scenes");
            if (arr == null) return null;
            int want = sceneCountFor(o.length);
            for (int i = 0; i < arr.length() && sc.scenes.size() < want + 4; i++) {
                JSONObject so = arr.optJSONObject(i);
                if (so == null) continue;
                Scene scene = new Scene();
                scene.narration = clean(firstOf(so, "narration_bn", "narration", "text"), 400);
                scene.visualPrompt = clean(firstOf(so, "visual_prompt_en", "visual", "image_prompt"), 400);
                scene.subtitle = clean(firstOf(so, "subtitle_bn", "subtitle"), 90);
                if (scene.narration.isEmpty()) continue;
                if (scene.subtitle.isEmpty()) scene.subtitle = shortLine(scene.narration);
                if (scene.visualPrompt.isEmpty()) {
                    scene.visualPrompt = "cinematic scene about " + o.topic
                            + ", dramatic light, no text";
                }
                sc.scenes.add(scene);
            }
            if (sc.scenes.size() < 3) return null;
            if (sc.title.isEmpty()) sc.title = o.topic;
            if (sc.description.isEmpty()) {
                sc.description = o.topic + " — পুরো ভিডিওটা দেখো, মতামত comment-এ জানাও।";
            }
            if (sc.tags.isEmpty()) {
                sc.tags.add(o.topic);
                sc.tags.add("বাংলা ভিডিও");
                sc.tags.add("NOVA AI");
            }
            return sc;
        } catch (Exception e) {
            return null;
        }
    }

    private static String firstOf(JSONObject o, String... keys) {
        for (String k : keys) {
            String v = o.optString(k, "");
            if (v != null && !v.trim().isEmpty()) return v;
        }
        return "";
    }

    private static String clean(String s, int max) {
        if (s == null) return "";
        String out = s.replaceAll("[\\r\\n\\t]+", " ").replaceAll("\\s+", " ").trim();
        return out.length() > max ? out.substring(0, max).trim() : out;
    }

    /** First short clause of a narration, for a missing subtitle. */
    public static String shortLine(String narration) {
        if (narration == null) return "";
        String[] words = narration.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < words.length && i < 7; i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(words[i]);
        }
        return sb.toString();
    }

    /**
     * Built-in template script so the generator still produces a real
     * video with no Gemini key or when the API fails. Simple, honest,
     * topic-shaped — better with a key, never a dead end.
     */
    public static Script templateScript(Options o) {
        Script sc = new Script();
        sc.fromTemplate = true;
        String topic = o.topic == null || o.topic.trim().isEmpty()
                ? "একটা সত্যি গল্প" : o.topic.trim();
        sc.title = topic + " | শেষ পর্যন্ত দেখো";
        sc.description = topic + " নিয়ে আজকের ভিডিও। পুরোটা দেখো, "
                + "তোমার মতামত comment-এ জানাও। ভালো লাগলে subscribe করো।\n"
                + "#বাংলা #গল্প #ভিডিও";
        sc.tags.add(topic);
        sc.tags.add("বাংলা গল্প");
        sc.tags.add("বাংলা ভিডিও");
        sc.tags.add("সত্যি ঘটনা");
        sc.tags.add("NOVA AI");

        String[][] story = {
            {"আজকের গল্পটা শুরু হয় " + topic + " দিয়ে। প্রথমে কেউ বুঝতেই পারেনি, এরপর কী হতে যাচ্ছে।",
             "cinematic opening scene, village road at dawn, moody light, no text", "গল্পের শুরু"},
            {"দিনগুলো যাচ্ছিল স্বাভাবিকভাবেই। কিন্তু ভিতরে ভিতরে কিছু একটা বদলে যাচ্ছিল, যেটা কেউ খেয়াল করেনি।",
             "quiet Bengali village life, people walking, soft afternoon light, no text", "সব স্বাভাবিক ছিল"},
            {"তারপর একদিন এমন কিছু ঘটল, যাতে সবাই থমকে গেল। মুহূর্তেই বদলে গেল সবার জীবন।",
             "dramatic turning point, storm clouds over river, cinematic, no text", "তারপর একদিন"},
            {"কষ্টের দিনগুলো সহজ ছিল না। তবু মানুষগুলো হাল ছাড়েনি, একে অপরের পাশে দাঁড়িয়েছিল।",
             "people helping each other, emotional, warm light, no text", "হাল ছাড়েনি কেউ"},
            {"ধীরে ধীরে আশার আলো দেখা দিল। ছোট ছোট চেষ্টা মিলে বড় পরিবর্তন আনতে শুরু করল।",
             "sunrise over green fields, hopeful mood, cinematic, no text", "আশার আলো"},
            {"আজ পিছনে তাকালে বোঝা যায়, সেই কঠিন সময়টাই সবাইকে সবচেয়ে বড় শিক্ষাটা দিয়েছে।",
             "old man looking at river at sunset, reflective mood, no text", "বড় শিক্ষা"},
            {"এই গল্পটা আমাদের মনে করিয়ে দেয়, যত কঠিনই হোক, মানুষের মনোবলই শেষ কথা। তোমার মতামত comment-এ জানাও।",
             "peaceful river and sky at golden hour, cinematic wide shot, no text", "শেষ কথা"},
        };
        String[][] doc = {
            {"আজ আমরা জানব " + topic + " সম্পর্কে। এই ঘটনা আজও মানুষের মনে গভীর ছাপ রেখে গেছে।",
             "documentary opening, Bangladesh landscape, archival mood, no text", "আজকের বিষয়"},
            {"শুরুটা ছিল একেবারে সাধারণ। কেউ ভাবেনি, সামনে এত বড় কিছু অপেক্ষা করছে।",
             "old Bengali town street, documentary style, no text", "শুরুটা সাধারণ"},
            {"ঘটনার দিন সবকিছু বদলে গেল। চারদিকে শুধু আতঙ্ক আর অনিশ্চয়তা।",
             "dramatic dark sky over Bangladesh, documentary, no text", "সেই দিন"},
            {"এরপরের দিনগুলো ছিল সবচেয়ে কঠিন। মানুষ সাহায্যের জন্য একে অপরের দিকে তাকিয়ে ছিল।",
             "relief effort, people together, documentary photo style, no text", "কঠিন দিনগুলো"},
            {"তবু ধীরে ধীরে মানুষ ঘুরে দাঁড়াল। নতুন করে শুরু হলো জীবন।",
             "rebuilding village, hopeful documentary scene, no text", "ঘুরে দাঁড়ানো"},
            {"আজ এই ঘটনা আমাদের সতর্ক করে, প্রস্তুতি আর সচেতনতাই পারে অনেক জীবন বাঁচাতে।",
             "memorial and calm river, respectful documentary mood, no text", "আজকের শিক্ষা"},
            {"তথ্যগুলো যাচাই করে নিজে আরো জানো। ভিডিওটা ভালো লাগলে share করো, মতামত comment-এ জানাও।",
             "sunset over Bangladesh river, documentary closing shot, no text", "শেষ কথা"},
        };
        String[][] info = {
            {"আজকের ভিডিওতে জানব " + topic + " সম্পর্কে সহজ ভাষায়, ধাপে ধাপে।",
             "bright explainer opening, Bangladesh city, clean cinematic, no text", "আজকের বিষয়"},
            {"প্রথমে বুঝতে হবে, বিষয়টা আসলে কী আর কেন এটা আমাদের জন্য গুরুত্বপূর্ণ।",
             "person thinking, desk with notebook, warm light, no text", "প্রথমে বুঝো"},
            {"দ্বিতীয় ধাপে দেখব, এটা কীভাবে কাজ করে আর কোথায় ভুল হয় সবচেয়ে বেশি।",
             "hands working step by step, close up, cinematic, no text", "কীভাবে কাজ করে"},
            {"একটা বাস্তব উদাহরণ দিলে বিষয়টা আরো পরিষ্কার হয়ে যাবে সবার কাছে।",
             "real life example scene in Bangladesh, natural light, no text", "বাস্তব উদাহরণ"},
            {"মনে রাখার মতো মূল কথাগুলো হলো ধৈর্য, নিয়মিত চর্চা আর সঠিক তথ্য যাচাই।",
             "checklist mood without readable text, bright desk scene, no text", "মূল কথা"},
            {"তুমি চাইলে আজ থেকেই ছোট করে শুরু করতে পারো, বড় ফল আসে ছোট অভ্যাস থেকে।",
             "morning routine, hopeful start, cinematic, no text", "আজ থেকেই শুরু"},
            {"ভিডিওটা উপকারে এলে subscribe করো। পরের ভিডিওতে কোন বিষয় চাও, comment-এ জানাও।",
             "friendly closing scene, sunset city, cinematic, no text", "পরের ভিডিও"},
        };
        String[][] base = o.type == TYPE_DOC ? doc : o.type == TYPE_INFO ? info : story;
        int want = sceneCountFor(o.length);
        for (int i = 0; i < want; i++) {
            String[] row = base[Math.min(i, base.length - 1)];
            Scene s = new Scene();
            if (i < base.length) {
                s.narration = row[0];
                s.visualPrompt = row[1];
                s.subtitle = row[2];
            } else {
                // Long format: stretch the middle with topic beats.
                s.narration = "এই অংশে " + topic + " নিয়ে আরেকটা গুরুত্বপূর্ণ দিক দেখা যাক, "
                        + "যেটা অনেকেই খেয়াল করে না।";
                s.visualPrompt = "cinematic scene about " + topic + ", varied angle, no text";
                s.subtitle = "আরেকটা দিক";
            }
            sc.scenes.add(s);
        }
        return sc;
    }

    /**
     * Fallback scene duration when TTS audio is unavailable.
     * Bengali narration ≈ 2.2 words/sec + breathing room.
     */
    public static long estimateSceneMs(String narration) {
        if (narration == null || narration.trim().isEmpty()) return 3500;
        int words = narration.trim().split("\\s+").length;
        long ms = (long) (words / 2.2 * 1000) + 900;
        return Math.max(3000, Math.min(15000, ms));
    }

    /** Wrap a subtitle into at most 3 lines of maxChars (word-safe). */
    public static List<String> wrapSubtitle(String text, int maxChars) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) return lines;
        String[] words = text.trim().split("\\s+");
        StringBuilder cur = new StringBuilder();
        for (String w : words) {
            if (cur.length() == 0) {
                cur.append(w);
            } else if (cur.length() + 1 + w.length() <= maxChars) {
                cur.append(' ').append(w);
            } else {
                lines.add(cur.toString());
                cur = new StringBuilder(w);
                if (lines.size() == 3) break;
            }
        }
        if (lines.size() < 3 && cur.length() > 0) lines.add(cur.toString());
        if (lines.size() > 3) lines = lines.subList(0, 3);
        return lines;
    }

    /** Safe file base name from a title/topic (keeps Bengali letters). */
    public static String sanitizeFilename(String title) {
        if (title == null) return "nova-video";
        String s = title.trim()
                .replaceAll("[\\\\/:*?\"<>|#%&{}$!'@+=`~]", " ")
                .replaceAll("\\s+", "-")
                .replaceAll("-+", "-")
                .replaceAll("^-+|-+$", "");
        if (s.length() > 60) s = s.substring(0, 60).replaceAll("-+$", "");
        return s.isEmpty() ? "nova-video" : s;
    }

    public static String uploadNotes(Script sc) {
        StringBuilder sb = new StringBuilder();
        sb.append("Title:\n").append(sc.title).append("\n\n");
        sb.append("Description:\n").append(sc.description).append("\n\n");
        sb.append("Tags:\n");
        for (int i = 0; i < sc.tags.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(sc.tags.get(i));
        }
        sb.append("\n\n— NOVA AI Video Generator দিয়ে বানানো। "
                + "Upload করার আগে নিজে দেখে নাও, AI content disclosure-এ Yes দাও।\n");
        return sb.toString();
    }

    // ---------- Voice command ----------

    public static class VoiceRequest {
        public String topic = "";
        public boolean shorts = false;
        public boolean history = false;
        public boolean openOnly = false; // question / no topic yet
    }

    private static boolean any(String s, String... words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    /**
     * Parse "ভিডিও বানাও X" style commands. Null = not a video-gen
     * command (statements like "আমি ইউটিউবার হতে চাই" stay in chat).
     * Pure function — harness-tested with Md-style phrasings.
     */
    public static VoiceRequest parseVoice(String raw) {
        if (raw == null) return null;
        String cmd = raw.toLowerCase(Locale.ROOT).trim();
        if (cmd.isEmpty()) return null;
        if (IntentGuard.isYouTuberStatement(raw)) return null;
        if (VoiceSafety.hasNegation(raw) && any(cmd, "বানাও না", "বানিয়ো না",
                "তৈরি করো না", "don't make", "do not make")) return null;

        VoiceRequest r = new VoiceRequest();
        if (any(cmd, "আমার ভিডিওগুলো", "আমার ভিডিও গুলো", "বানানো ভিডিও",
                "ভিডিওর তালিকা", "my videos")
                && any(cmd, "দেখাও", "দেখি", "show", "তালিকা")) {
            r.history = true;
            return r;
        }

        boolean shortsWord = any(cmd, "shorts", "শর্টস", "শর্ট ভিডিও", "short video");
        boolean makeVerb = any(cmd, "বানাও", "বানিয়ে দাও", "বানিয়ে দেও",
                "তৈরি করো", "তৈরি করে দাও", "তৈরি করে দেও", "বানাতে চাই",
                "বানাতে পারো", "বানাতে পারবে",
                "make a video", "make video", "create a video", "generate video",
                "video generator", "ভিডিও জেনারেটর");
        boolean videoWord = any(cmd, "ভিডিও", "video") || shortsWord;
        if (!videoWord || !makeVerb) {
            // "AI দিয়ে ভিডিও বানায় এমন অপশন" style: mention + generator
            if (any(cmd, "video generator", "ভিডিও জেনারেটর", "ai video")) {
                r.openOnly = true;
                return r;
            }
            return null;
        }
        r.shorts = shortsWord;

        // Question about ability: open the screen, don't auto-start.
        if (any(cmd, "পারো", "পারবে", "can you", "কীভাবে", "কিভাবে")
                && (cmd.endsWith("?") || cmd.endsWith("？")
                || any(cmd, "পারো কিনা", "পারবে কিনা"))) {
            r.openOnly = true;
            return r;
        }

        r.topic = extractTopic(raw);
        if (r.topic.isEmpty()) r.openOnly = true;
        return r;
    }

    /** Topic from a make-video command, either side of the verb. */
    public static String extractTopic(String raw) {
        if (raw == null) return "";
        String t = " " + raw.trim() + " ";
        String low = t.toLowerCase(Locale.ROOT);

        // "<topic> নিয়ে/সম্পর্কে ভিডিও বানাও" — topic comes first.
        int niye = low.indexOf(" নিয়ে ");
        int somporke = low.indexOf(" সম্পর্কে ");
        int cut = niye >= 0 ? niye : somporke;
        if (cut > 0) {
            String head = t.substring(0, cut).trim();
            head = stripCommandWords(head);
            if (!head.isEmpty() && head.length() >= 2) return head;
        }

        String out = stripCommandWords(t);
        // Leftover generic words are not a topic.
        String l = out.toLowerCase(Locale.ROOT).trim();
        if (l.isEmpty() || l.equals("একটা") || l.equals("একটি")
                || l.equals("কিছু") || l.equals("আমার জন্য")
                || l.equals("youtube এর জন্য") || l.equals("ইউটিউবের জন্য")
                || l.equals("youtube-এর জন্য")) {
            return "";
        }
        return out.trim();
    }

    private static String stripCommandWords(String t) {
        String out = " " + t.trim() + " ";
        String[] strip = {
            "ai দিয়ে", "এআই দিয়ে", "ai video generator", "video generator",
            "ভিডিও জেনারেটর", "youtube এর জন্য", "youtube-এর জন্য",
            "ইউটিউবের জন্য", "ইউটিউব এর জন্য", "আমার জন্য",
            "একটা ভিডিও", "একটি ভিডিও", "ভিডিও বানিয়ে দাও",
            "ভিডিও বানিয়ে দেও", "ভিডিও তৈরি করে দাও", "ভিডিও তৈরি করে দেও",
            "ভিডিও বানাও", "ভিডিও তৈরি করো", "shorts বানাও", "শর্টস বানাও",
            "short video বানাও", "make a video about", "make a video on",
            "make a video", "create a video about", "create a video",
            "generate video about", "generate video",
            "বানিয়ে দাও", "বানিয়ে দেও", "তৈরি করে দাও", "তৈরি করে দেও",
            "বানাতে চাই", "বানাও", "তৈরি করো",
            "ভিডিও", "video", "shorts", "শর্টস",
            "একটা", "একটি", "please", "প্লিজ", "আমাকে", "খোলো", "খুলো", "open",
        };
        for (String s : strip) {
            out = replaceIgnoreCase(out, s, " ");
        }
        return out.replaceAll("[\"'“”‘’]", " ")
                .replaceAll("\\s+", " ").trim()
                .replaceFirst("^[:\\-–—,।]+\\s*", "")
                .replaceFirst("\\s*[:\\-–—,।]+$", "").trim();
    }

    private static String replaceIgnoreCase(String text, String find, String repl) {
        String lowText = text.toLowerCase(Locale.ROOT);
        String lowFind = find.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        int from = 0;
        while (true) {
            int i = lowText.indexOf(lowFind, from);
            if (i < 0) {
                sb.append(text.substring(from));
                break;
            }
            sb.append(text.substring(from, i)).append(repl);
            from = i + lowFind.length();
        }
        return sb.toString();
    }

    /**
     * Voice entry: opens the generator screen (prefilled, auto-start
     * when a topic was spoken). Reply goes through the caller's
     * callback so voice origin stays on the voice screen — never a
     * messenger bubble. Nothing uploads automatically.
     */
    public static boolean handle(Context ctx, String raw, AppControl.Reply reply) {
        VoiceRequest r = parseVoice(raw);
        if (r == null) return false;
        Intent i = new Intent(ctx, VideoGenActivity.class);
        if (!(ctx instanceof android.app.Activity)) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        if (r.history) {
            i.putExtra("history_only", true);
            ctx.startActivity(i);
            reply.reply("তোমার বানানো ভিডিওগুলো খুলছি।");
            return true;
        }
        if (!r.topic.isEmpty()) i.putExtra("topic", r.topic);
        i.putExtra("shorts", r.shorts);
        boolean autostart = !r.openOnly && !r.topic.isEmpty();
        i.putExtra("autostart", autostart);
        ctx.startActivity(i);
        if (autostart) {
            reply.reply("🎬 ঠিক আছে, \"" + r.topic + "\" নিয়ে "
                    + (r.shorts ? "Shorts" : "YouTube") + " ভিডিও বানাচ্ছি। "
                    + "Script, scene, গলা আর subtitle সাজিয়ে MP4 তৈরি হবে — "
                    + "screen-এ অগ্রগতি দেখতে পাবে।");
        } else {
            reply.reply("🎬 AI Video Generator খুলছি। Topic লিখে বা mic-এ বলে "
                    + "Generate চাপ দিলেই ভিডিও তৈরি হবে।");
        }
        return true;
    }
}
