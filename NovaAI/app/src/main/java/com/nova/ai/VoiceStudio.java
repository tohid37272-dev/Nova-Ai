package com.nova.ai;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * v4.8 — 🎙 কণ্ঠ স্টুডিও (Voice Studio) core logic.
 *
 * Md sent reference screenshots of a Bengali voice app (কণ্ঠ বাছুন,
 * কাজের ধরন ও স্ক্রিপ্ট, ভয়েস ক্লোন, নতুন কণ্ঠ, কথা থেকে লেখা SRT,
 * নয়েজ পরিষ্কার) and said "এটাও তৈরি করে দেও, Nova Ai এ".
 * Only the working ability is added; NOVA's red/black design stays.
 *
 * This class is mostly pure logic (personas, categories, script
 * types, SRT formatting, noise-gate DSP, consent gate, voice
 * command parsing) so it can be harness-tested without a phone.
 */
public class VoiceStudio {

    // ---------- prefs (nova_prefs, private, never exported) ----------
    public static final String KEY_PERSONA = "studio_persona_id";
    public static final String KEY_PERSONA_PITCH = "studio_persona_pitch"; // percent
    public static final String KEY_PERSONA_RATE = "studio_persona_rate";   // float
    public static final String KEY_PERSONA_GENDER = "studio_persona_gender"; // female|male

    public static final String CAT_ALL = "সব";
    public static final String CAT_FEMALE = "নারী";
    public static final String CAT_MALE = "পুরুষ";
    public static final String CAT_MINE = "আমার";
    public static final String CAT_BANGLA = "বাংলাভাষী";
    public static final String[] CATEGORIES = {
            CAT_ALL, CAT_FEMALE, CAT_MALE, CAT_MINE, CAT_BANGLA};

    public static class Persona {
        public String id;
        public String name;
        public String style;
        public String gender;      // female | male
        public String elevenId;    // ElevenLabs premade/cloned voice id, may be ""
        public int pitchPercent;   // phone-TTS / playback pitch preset
        public float rate;         // speech-rate preset
        public boolean bangla;     // speaks Bengali well (all built-ins do via multilingual/phone bn)
        public boolean custom;     // Md's cloned/designed voice (আমার)

        public Persona(String id, String name, String style, String gender,
                       String elevenId, int pitchPercent, float rate,
                       boolean bangla, boolean custom) {
            this.id = id; this.name = name; this.style = style;
            this.gender = gender; this.elevenId = elevenId == null ? "" : elevenId;
            this.pitchPercent = pitchPercent; this.rate = rate;
            this.bangla = bangla; this.custom = custom;
        }

        /** Warm preview line in each persona's own style (তুমি tone). */
        public String sampleLine() {
            switch (id == null ? "" : id) {
                case "riya":
                    return "আসসালামু আলাইকুম, আমি রিয়া। তোমার ভিডিওতে মিষ্টি "
                            + "গলায় কথা বলতে আমি একদম তৈরি, শুনে দেখো তো কেমন লাগে।";
                case "sumaiya":
                    return "আসসালামু আলাইকুম, আমি সুমাইয়া। গল্পটা আমি ধীরে ধীরে "
                            + "বলব, যাতে প্রতিটা মুহূর্ত তুমি মন দিয়ে অনুভব করতে পারো।";
                case "tania":
                    return "আসসালামু আলাইকুম, আমি তানিয়া। আজকের খবর আর তথ্য "
                            + "আমি পরিষ্কার গলায় তোমার কাছে পৌঁছে দেব।";
                case "mim":
                    return "হাই, আমি মিম! বন্ধুর মতো সহজ গলায় তোমার ভিডিওতে "
                            + "কথা বলব, শুনলেই মন ভালো হয়ে যাবে।";
                case "rafi":
                    return "আসসালামু আলাইকুম, আমি রাফি! প্রাণবন্ত গলায় তোমার "
                            + "ভিডিওতে পুরো এনার্জি এনে দেব, চলো শুরু করি।";
                case "dadu":
                    return "আসসালামু আলাইকুম, আমি দাদু। বসো তো, আজ তোমাকে "
                            + "একটা পুরনো দিনের গল্প শোনাই।";
                case "arif":
                    return "আসসালামু আলাইকুম, আমি আরিফ। তথ্যগুলো আমি গুছিয়ে, "
                            + "সহজ ভাষায় তোমাকে বুঝিয়ে বলব।";
                case "imon":
                    return "হাই, আমি ইমন। বন্ধুসুলভ গলায় তোমার ভিডিওর কথা "
                            + "বলব, একদম নিজের মানুষের মতো করে।";
                default:
                    return "আসসালামু আলাইকুম, আমি " + name + "। "
                            + "তোমার ভিডিওর জন্য এই গলায় কথা বলতে পারি, শুনে দেখো।";
            }
        }
    }

    /**
     * Built-in personas. ElevenLabs IDs are that service's public
     * premade voices, mapped to Bengali persona names; when Md has
     * no ElevenLabs key (or the ID is unavailable on his plan),
     * preview/narration falls back to phone TTS with the persona's
     * pitch/rate preset, so selection always works offline.
     */
    public static List<Persona> builtInPersonas() {
        List<Persona> out = new ArrayList<>();
        // নারী
        out.add(new Persona("riya", "রিয়া", "মিষ্টি", "female",
                "EXAVITQu4vr4xnSDxMaL", 125, 1.0f, true, false));
        out.add(new Persona("sumaiya", "সুমাইয়া", "গল্প বলা", "female",
                "AZnzlk1XvdvUeBnXmlld", 118, 0.94f, true, false));
        out.add(new Persona("tania", "তানিয়া", "খবর", "female",
                "MF3mGyEYCl7XYWbV9V6O", 122, 1.06f, true, false));
        out.add(new Persona("mim", "মিম", "বন্ধুসুলভ", "female",
                "XB0fDUnXU5powFXDhCwa", 130, 1.02f, true, false));
        // পুরুষ (reference screenshot names/styles)
        out.add(new Persona("rafi", "রাফি", "প্রাণবন্ত", "male",
                "TxGEqnHWrfWFTfGW9XjX", 105, 1.05f, true, false));
        out.add(new Persona("dadu", "দাদু", "ভারী, গল্প বলা", "male",
                "VR6AewLTigWG4xSOukaG", 78, 0.88f, true, false));
        out.add(new Persona("arif", "আরিফ", "তথ্যমূলক", "male",
                "ErXwobaYiN019PkySvjV", 96, 0.98f, true, false));
        out.add(new Persona("imon", "ইমন", "বন্ধুসুলভ", "male",
                "yoZ06aMxZJJ28mfd3POQ", 102, 1.0f, true, false));
        return out;
    }

    /** Md's cloned/designed voices from Store (আমার category). */
    public static List<Persona> customPersonas(Context ctx) {
        List<Persona> out = new ArrayList<>();
        try {
            JSONArray arr = Store.list(ctx, Store.VOICE_CUSTOM);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                out.add(new Persona(
                        o.optString("id", "custom" + i),
                        o.optString("text", "আমার কণ্ঠ"),
                        o.optString("style", "আমার তৈরি"),
                        o.optString("gender", "male"),
                        o.optString("elevenId", ""),
                        Math.max(50, Math.min(200, o.optInt("pitch", 100))),
                        (float) Math.max(0.5, Math.min(1.6, o.optDouble("rate", 1.0))),
                        true, true));
            }
        } catch (Exception ignored) { }
        return out;
    }

    public static List<Persona> allPersonas(Context ctx) {
        List<Persona> out = builtInPersonas();
        if (ctx != null) out.addAll(customPersonas(ctx));
        return out;
    }

    /** Pure category filter (harness-tested). */
    public static List<Persona> filterByCategory(List<Persona> all, String category) {
        List<Persona> out = new ArrayList<>();
        if (all == null) return out;
        String cat = category == null ? CAT_ALL : category.trim();
        for (Persona p : all) {
            if (p == null) continue;
            if (CAT_ALL.equals(cat)) out.add(p);
            else if (CAT_FEMALE.equals(cat) && "female".equals(p.gender) && !p.custom) out.add(p);
            else if (CAT_MALE.equals(cat) && "male".equals(p.gender) && !p.custom) out.add(p);
            else if (CAT_MINE.equals(cat) && p.custom) out.add(p);
            else if (CAT_BANGLA.equals(cat) && p.bangla) out.add(p);
        }
        return out;
    }

    public static Persona findPersona(Context ctx, String id) {
        if (id == null) return null;
        for (Persona p : allPersonas(ctx)) if (id.equals(p.id)) return p;
        return null;
    }

    public static Persona selectedPersona(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(
                SettingsActivity.PREFS, Context.MODE_PRIVATE);
        Persona p = findPersona(ctx, sp.getString(KEY_PERSONA, ""));
        return p != null ? p : builtInPersonas().get(0);
    }

    /**
     * বাছুন: persona becomes NOVA's voice and the default
     * video-narration voice. ElevenLabs ID (when present) is
     * written to the existing voice setting; pitch preset to the
     * existing pitch setting, so every existing speak path and
     * the Video Generator pick it up.
     */
    public static void selectPersona(Context ctx, Persona p) {
        if (ctx == null || p == null) return;
        SharedPreferences.Editor ed = ctx.getSharedPreferences(
                SettingsActivity.PREFS, Context.MODE_PRIVATE).edit();
        ed.putString(KEY_PERSONA, p.id);
        ed.putInt(KEY_PERSONA_PITCH, p.pitchPercent);
        ed.putFloat(KEY_PERSONA_RATE, p.rate);
        ed.putString(KEY_PERSONA_GENDER, p.gender);
        ed.putInt(SettingsActivity.KEY_PITCH, p.pitchPercent);
        if (!p.elevenId.isEmpty()) ed.putString(SettingsActivity.KEY_VOICE, p.elevenId);
        ed.apply();
    }

    public static int personaPitchPercent(Context ctx) {
        return ctx.getSharedPreferences(SettingsActivity.PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_PERSONA_PITCH, 115);
    }

    public static float personaRate(Context ctx) {
        return ctx.getSharedPreferences(SettingsActivity.PREFS, Context.MODE_PRIVATE)
                .getFloat(KEY_PERSONA_RATE, 0.98f);
    }

    public static boolean personaIsFemale(Context ctx) {
        return !"male".equals(ctx.getSharedPreferences(
                SettingsActivity.PREFS, Context.MODE_PRIVATE)
                .getString(KEY_PERSONA_GENDER, "female"));
    }

    // ---------- কাজের ধরন ও স্ক্রিপ্ট: 26 types ----------
    public static final String[] SCRIPT_TYPES = {
            "গল্প", "তথ্যচিত্র", "খবর", "টিপস", "বিজ্ঞাপন", "সেলস",
            "নাটক প্রেডিকশন", "কমেডি", "শিক্ষামূলক", "ধর্মীয়", "কবিতা",
            "রিভিউ", "ভ্লগ", "মোটিভেশন", "ইতিহাস", "রান্না", "স্বাস্থ্য",
            "প্রযুক্তি", "খেলাধুলা", "ভ্রমণ", "শিশুদের গল্প", "রহস্য",
            "জীবনী", "ব্যবসা", "সতর্কবার্তা", "প্রেমের গল্প"};

    public static boolean isScriptType(String s) {
        if (s == null) return false;
        for (String t : SCRIPT_TYPES) if (t.equals(s.trim())) return true;
        return false;
    }

    public static String scriptPrompt(String type, String topic, int lengthMin) {
        return "তুমি একজন বাংলা YouTube স্ক্রিপ্ট লেখক। ধরন: " + type
                + "। টপিক: " + topic + "। প্রায় " + lengthMin
                + " মিনিটে পড়া যায় এমন সম্পূর্ণ বাংলা স্ক্রিপ্ট লেখো। "
                + "শুরুতে আকর্ষণীয় হুক, মাঝে মূল কথা, শেষে দর্শককে "
                + "comment/subscribe বলা। শুধু স্ক্রিপ্টের লেখা দাও, "
                + "কোনো ব্যাখ্যা বা markdown দিও না।";
    }

    /** Offline/no-key fallback so script creation never dead-ends. */
    public static String templateScript(String type, String topic, int lengthMin) {
        String t = topic == null || topic.trim().isEmpty() ? "আজকের বিষয়" : topic.trim();
        StringBuilder sb = new StringBuilder();
        sb.append("আসসালামু আলাইকুম বন্ধুরা। আজকের ভিডিওতে আমরা কথা বলব ")
                .append(t).append(" নিয়ে। শেষ পর্যন্ত দেখো, কারণ শেষে ")
                .append("আছে সবচেয়ে গুরুত্বপূর্ণ কথাটা।\n\n");
        sb.append("প্রথমে জানা যাক, ").append(t)
                .append(" আসলে কী এবং কেন এটা আমাদের জন্য গুরুত্বপূর্ণ। ")
                .append("অনেকেই এটা নিয়ে ভুল ধারণা রাখে, কিন্তু সত্যিটা জানলে ")
                .append("তুমি অবাক হবে।\n\n");
        if (lengthMin >= 2) {
            sb.append("এবার আসি মূল ঘটনায়। ধাপে ধাপে বুঝিয়ে বলছি, যাতে ")
                    .append("কোনো অংশ বাদ না যায়। মন দিয়ে শোনো।\n\n");
        }
        if (lengthMin >= 3) {
            sb.append("এই ").append(type).append("-এর সবচেয়ে শিক্ষণীয় দিক হলো, ")
                    .append("জীবনে এর প্রভাব। নিজের অভিজ্ঞতার সঙ্গে মিলিয়ে দেখো।\n\n");
        }
        sb.append("বন্ধুরা, ").append(t)
                .append(" নিয়ে তোমার মতামত comment-এ জানাও। ভিডিওটা ভালো ")
                .append("লাগলে like দাও আর channel-টা subscribe করে পাশে থাকো। ")
                .append("আবার দেখা হবে পরের ভিডিওতে। ধন্যবাদ।");
        return sb.toString();
    }

    // ---------- নতুন কণ্ঠ: description -> preset (honest fallback) ----------
    /**
     * Maps a Bengali/English voice description to the nearest
     * persona preset. Returns {gender, pitchPercent, rate, styleLabel}.
     * Pure function — harness-tested.
     */
    public static Object[] presetFromDescription(String desc) {
        String d = desc == null ? "" : desc.toLowerCase(Locale.ROOT);
        boolean female = containsAny(d, "নারী", "মেয়ে", "মহিলা", "female", "woman", "girl");
        boolean male = containsAny(d, "পুরুষ", "ছেলে", "male", "man", "boy");
        if (!female && !male) male = true;
        int pitch = female ? 122 : 98;
        float rate = 1.0f;
        String style = "আমার তৈরি";
        if (containsAny(d, "ভারী", "গভীর", "deep", "heavy", "বুড়ো", "দাদু")) {
            pitch = female ? 105 : 78; rate = 0.88f; style = "ভারী, গল্প বলা";
        } else if (containsAny(d, "মিষ্টি", "sweet", "নরম", "soft")) {
            pitch = female ? 130 : 108; rate = 0.96f; style = "মিষ্টি";
        } else if (containsAny(d, "খবর", "news", "তথ্য")) {
            pitch = female ? 120 : 96; rate = 1.06f; style = "তথ্যমূলক";
        } else if (containsAny(d, "প্রাণবন্ত", "energetic", "উৎসাহ")) {
            pitch = female ? 128 : 106; rate = 1.06f; style = "প্রাণবন্ত";
        } else if (containsAny(d, "গল্প", "story")) {
            pitch = female ? 118 : 90; rate = 0.92f; style = "গল্প বলা";
        } else if (containsAny(d, "শিশু", "বাচ্চা", "child", "kid")) {
            pitch = 150; rate = 1.05f; style = "শিশুসুলভ";
        }
        if (containsAny(d, "আস্তে", "ধীরে", "slow")) rate = Math.min(rate, 0.88f);
        if (containsAny(d, "তাড়াতাড়ি", "দ্রুত", "fast")) rate = Math.max(rate, 1.1f);
        return new Object[]{female ? "female" : "male", pitch, rate, style};
    }

    // ---------- ভয়েস ক্লোন consent gate ----------
    /**
     * Cloning is allowed ONLY for Md's own voice with explicit
     * consent. No consent flag = no clone, ever. Pure gate.
     */
    public static boolean canClone(boolean consentChecked, String confirmText,
                                   boolean hasSample, String name) {
        if (!consentChecked || !hasSample) return false;
        if (name == null || name.trim().isEmpty()) return false;
        String c = confirmText == null ? "" : confirmText.trim();
        return c.contains("আমার নিজের গলা") || c.equalsIgnoreCase("my own voice");
    }

    // ---------- কথা থেকে লেখা: SRT ----------
    public static String srtTimestamp(long ms) {
        if (ms < 0) ms = 0;
        long h = ms / 3600000;
        long m = (ms % 3600000) / 60000;
        long s = (ms % 60000) / 1000;
        long milli = ms % 1000;
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, milli);
    }

    /** Builds SRT from {startMs, endMs, text} rows; skips empty rows. */
    public static String buildSrt(List<Object[]> rows) {
        StringBuilder sb = new StringBuilder();
        int idx = 1;
        if (rows != null) {
            for (Object[] r : rows) {
                if (r == null || r.length < 3) continue;
                String text = r[2] == null ? "" : String.valueOf(r[2]).trim();
                if (text.isEmpty()) continue;
                long start = ((Number) r[0]).longValue();
                long end = Math.max(start + 400, ((Number) r[1]).longValue());
                sb.append(idx++).append('\n')
                        .append(srtTimestamp(start)).append(" --> ")
                        .append(srtTimestamp(end)).append('\n')
                        .append(text).append("\n\n");
            }
        }
        return sb.toString();
    }

    /**
     * Parses Gemini's timestamped transcript lines. Accepted forms:
     * "[00:01.500 - 00:04.000] text", "00:01,500 --> 00:04,000 text",
     * "1.5s-4.0s text". Lines without timing get sequential slots.
     * Returns rows for buildSrt. Pure function — harness-tested.
     */
    public static List<Object[]> parseTimedTranscript(String raw) {
        List<Object[]> rows = new ArrayList<>();
        if (raw == null) return rows;
        long cursor = 0;
        for (String line : raw.split("\n")) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                    "^(?:\\[)?(\\d{1,2}):(\\d{2})(?:[.,](\\d{1,3}))?\\s*(?:-->|-|–)\\s*"
                            + "(\\d{1,2}):(\\d{2})(?:[.,](\\d{1,3}))?(?:\\])?\\s*[:\\-]?\\s*(.+)$")
                    .matcher(t);
            if (m.matches()) {
                long start = toMs(m.group(1), m.group(2), m.group(3));
                long end = toMs(m.group(4), m.group(5), m.group(6));
                rows.add(new Object[]{start, Math.max(end, start + 400), m.group(7).trim()});
                cursor = Math.max(cursor, end);
                continue;
            }
            java.util.regex.Matcher m2 = java.util.regex.Pattern.compile(
                    "^(\\d+(?:\\.\\d+)?)s?\\s*(?:-->|-|–)\\s*(\\d+(?:\\.\\d+)?)s?\\s*[:\\-]?\\s*(.+)$")
                    .matcher(t);
            if (m2.matches()) {
                long start = (long) (Double.parseDouble(m2.group(1)) * 1000);
                long end = (long) (Double.parseDouble(m2.group(2)) * 1000);
                rows.add(new Object[]{start, Math.max(end, start + 400), m2.group(3).trim()});
                cursor = Math.max(cursor, end);
                continue;
            }
            // Untimed line: sequential 3s slot so SRT stays usable.
            String clean = t.replaceAll("^\\[.*?\\]\\s*", "").trim();
            if (!clean.isEmpty()) {
                rows.add(new Object[]{cursor, cursor + 3000, clean});
                cursor += 3000;
            }
        }
        return rows;
    }

    private static long toMs(String min, String sec, String frac) {
        long ms = Long.parseLong(min) * 60000 + Long.parseLong(sec) * 1000;
        if (frac != null && !frac.isEmpty()) {
            String f = (frac + "000").substring(0, 3);
            ms += Long.parseLong(f);
        }
        return ms;
    }

    public static String plainFromRows(List<Object[]> rows) {
        StringBuilder sb = new StringBuilder();
        if (rows != null) {
            for (Object[] r : rows) {
                if (r != null && r.length >= 3 && r[2] != null) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(String.valueOf(r[2]).trim());
                }
            }
        }
        return sb.toString();
    }

    // ---------- নয়েজ পরিষ্কার: basic DSP on 16-bit PCM ----------
    /**
     * Basic cleanup, honestly not studio AI: one-pole high-pass
     * (removes rumble), noise gate/expander using the quietest
     * segment as noise estimate, then loudness normalize to
     * ~-1 dBFS. Mono 16-bit samples in/out. Pure — harness-tested:
     * quiet noise is reduced, loud signal is kept.
     */
    public static short[] cleanNoisePcm(short[] in, int sampleRate) {
        if (in == null || in.length == 0) return new short[0];
        int rate = sampleRate > 0 ? sampleRate : 44100;
        // High-pass ~80 Hz one-pole.
        double rc = 1.0 / (2 * Math.PI * 80);
        double dt = 1.0 / rate;
        double alpha = rc / (rc + dt);
        double[] hp = new double[in.length];
        double prevIn = 0, prevOut = 0;
        for (int i = 0; i < in.length; i++) {
            double x = in[i] / 32768.0;
            double y = alpha * (prevOut + x - prevIn);
            hp[i] = y;
            prevIn = x; prevOut = y;
        }
        // Noise estimate: RMS of the quietest 10% of 50ms windows.
        int win = Math.max(64, rate / 20);
        List<Double> rmsList = new ArrayList<>();
        for (int s = 0; s + win <= hp.length; s += win) {
            double sum = 0;
            for (int i = s; i < s + win; i++) sum += hp[i] * hp[i];
            rmsList.add(Math.sqrt(sum / win));
        }
        double noise = 0.002;
        if (!rmsList.isEmpty()) {
            java.util.Collections.sort(rmsList);
            noise = Math.max(0.0005,
                    rmsList.get(Math.max(0, rmsList.size() / 10 - 1)));
        }
        double threshold = noise * 2.5;
        // Gate with smoothing (attack/release) to avoid chopping.
        double[] gated = new double[hp.length];
        double gain = 0;
        double attack = 1.0 - Math.exp(-1.0 / (rate * 0.005));
        double release = 1.0 - Math.exp(-1.0 / (rate * 0.12));
        double env = 0;
        double envCoef = 1.0 - Math.exp(-1.0 / (rate * 0.02));
        for (int i = 0; i < hp.length; i++) {
            env += envCoef * (Math.abs(hp[i]) - env);
            double target = env > threshold ? 1.0
                    : Math.max(0.05, env / Math.max(threshold, 1e-9) * 0.3);
            gain += (target > gain ? attack : release) * (target - gain);
            gated[i] = hp[i] * gain;
        }
        // Normalize peak to 0.89, but never amplify near-silence hugely.
        double peak = 0;
        for (double v : gated) peak = Math.max(peak, Math.abs(v));
        double norm = peak > 0.02 ? Math.min(4.0, 0.89 / peak) : 1.0;
        short[] out = new short[in.length];
        for (int i = 0; i < in.length; i++) {
            double v = Math.max(-1.0, Math.min(1.0, gated[i] * norm));
            out[i] = (short) Math.round(v * 32767);
        }
        return out;
    }

    // ---------- voice commands ----------
    public static class StudioCommand {
        public String action;   // open | voices | choose | script | clone | design | srt | noise | joma | ""
        public String personaName = "";
    }

    /** Pure command parser — harness-tested with Md-style phrasings. */
    public static StudioCommand parseCommand(String raw) {
        StudioCommand c = new StudioCommand();
        c.action = "";
        if (raw == null) return c;
        String cmd = raw.toLowerCase(Locale.ROOT).trim();
        if (cmd.isEmpty()) return c;
        // Negation / statements are not commands.
        if (cmd.contains("করো না") || cmd.contains("খুলো না")
                || cmd.contains("don't") || cmd.contains("do not")) return c;

        // "রাফির গলা বাছো" / "দাদুর কণ্ঠ বেছে দাও"
        for (Persona p : builtInPersonas()) {
            if ((cmd.contains(p.name) || cmd.contains(p.name + "র")
                    || cmd.contains(p.name + "ের"))
                    && containsAny(cmd, "গলা", "কণ্ঠ", "voice")
                    && containsAny(cmd, "বাছো", "বেছে", "বাছুন", "select", "choose", "দাও", "করো")) {
                c.action = "choose";
                c.personaName = p.name;
                return c;
            }
        }
        if (containsAny(cmd, "কণ্ঠ স্টুডিও", "voice studio", "ভয়েস স্টুডিও",
                "কণ্ঠের স্টুডিও")) {
            c.action = "open";
            return c;
        }
        if (containsAny(cmd, "কণ্ঠ বাছুন", "কণ্ঠ বাছো", "গলা বাছো",
                "গলা বেছে", "voice বাছো", "কণ্ঠ বদলাও", "গলা বদলাও")) {
            c.action = "voices";
            return c;
        }
        if (containsAny(cmd, "ভয়েস ক্লোন", "voice clone", "গলা ক্লোন",
                "কণ্ঠ ক্লোন", "আমার গলা ক্লোন")) {
            c.action = "clone";
            return c;
        }
        if (containsAny(cmd, "নতুন কণ্ঠ", "নতুন গলা বানাও", "কণ্ঠ তৈরি",
                "voice design", "নতুন voice")) {
            c.action = "design";
            return c;
        }
        if (containsAny(cmd, "কথা থেকে লেখা", "srt বানাও", "সাবটাইটেল বানাও",
                "subtitle বানাও", "অডিও থেকে লেখা")) {
            c.action = "srt";
            return c;
        }
        if (containsAny(cmd, "নয়েজ পরিষ্কার", "noise পরিষ্কার", "noise clean",
                "শব্দ পরিষ্কার করো", "অডিও পরিষ্কার")) {
            c.action = "noise";
            return c;
        }
        if (containsAny(cmd, "স্ক্রিপ্ট বানাও", "script বানাও",
                "কাজের ধরন", "স্ক্রিপ্ট লেখো")) {
            c.action = "script";
            return c;
        }
        if (containsAny(cmd, "জমা খোলো", "আমার তৈরি ফাইল", "স্টুডিওর ফাইল")) {
            c.action = "joma";
            return c;
        }
        return c;
    }

    /**
     * Router shared by Main voice, Voice Call and background
     * Hey Nova (opens Main). Replies go through the caller's
     * callback, so voice never becomes messenger bubbles.
     */
    public static boolean handle(Context ctx, String raw, AppControl.Reply reply) {
        StudioCommand c = parseCommand(raw);
        if (c.action.isEmpty()) return false;
        if ("choose".equals(c.action)) {
            for (Persona p : allPersonas(ctx)) {
                if (p.name.equals(c.personaName)) {
                    selectPersona(ctx, p);
                    reply.reply("ঠিক আছে, এখন থেকে " + p.name
                            + "-এর গলা (" + p.style + ") ব্যবহার করব।");
                    return true;
                }
            }
            reply.reply("ওই কণ্ঠটা পেলাম না। Menu → 🎙 কণ্ঠ স্টুডিও → কণ্ঠ বাছুন থেকে বেছে নাও।");
            return true;
        }
        Intent i = new Intent(ctx, VoiceStudioActivity.class);
        i.putExtra("screen", c.action);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ctx.startActivity(i);
        } catch (Exception e) {
            reply.reply("কণ্ঠ স্টুডিও খুলতে পারলাম না। Menu থেকে 🎙 কণ্ঠ স্টুডিও খোলো।");
            return true;
        }
        reply.reply("🎙 কণ্ঠ স্টুডিও খুলছি।");
        return true;
    }

    static boolean containsAny(String text, String... needles) {
        if (text == null) return false;
        for (String n : needles) if (n != null && text.contains(n)) return true;
        return false;
    }
}
