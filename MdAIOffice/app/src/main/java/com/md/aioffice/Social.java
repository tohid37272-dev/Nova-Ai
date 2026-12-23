package com.md.aioffice;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Pure logic for Roki/Bablu social duties: comment parsing from screen text,
 * safe reply drafting, approval gate, upload state, daily stats and the
 * end-of-day meeting report script. No Android imports (harness-testable).
 * Honest routes only: no Meta API, replies only after Boss approval.
 */
public final class Social {
    private Social() {}

    // ---------------- comments ----------------
    public static final class Comment {
        public String author = "";
        public String text = "";
        public boolean abusive = false;
        public boolean personal = false;
        public Comment(String a, String t) {
            author = a == null ? "" : a.trim();
            text = t == null ? "" : t.trim();
            abusive = isAbusive(text);
            personal = containsPersonal(text);
        }
        public String displayText() { return maskPersonal(text); }
    }

    private static final String[] UI_WORDS = {
            "like", "reply", "see translation", "view replies", "view all replies",
            "hide replies", "liked by", "follow", "following", "send message",
            "add a comment", "comment", "comments", "share", "save", "more",
            "পছন্দ", "উত্তর দিন", "মন্তব্য করুন", "আরও দেখুন", "সব উত্তর দেখুন",
            "verified", "original audio", "suggested for you", "sponsored"};

    private static boolean isUiLine(String s) {
        String low = s.toLowerCase(Locale.ROOT).trim();
        if (low.isEmpty()) return true;
        for (String w : UI_WORDS) if (low.equals(w)) return true;
        // time stamps: 2h, 5m, 3d, 1w, 45s, "2 hours ago", "• 2h"
        if (low.matches("[•·\\s]*\\d+\\s*[smhdw]")) return true;
        if (low.matches("\\d+\\s*(second|minute|hour|day|week)s?\\s*ago")) return true;
        if (low.matches("[০-৯0-9]+\\s*(মিনিট|ঘণ্টা|দিন|সপ্তাহ)\\s*আগে")) return true;
        // pure counts: 1,234 likes / 56
        if (low.matches("[0-9,\\.]+\\s*[km]?\\s*(likes?|views?)?")) return true;
        if (low.startsWith("liked by ")) return true;
        if (low.startsWith("view all ")) return true;
        return false;
    }

    private static boolean looksLikeUsername(String s) {
        // Instagram handles: no spaces, letters/digits/dot/underscore
        return s.matches("[A-Za-z0-9._]{2,30}") && s.matches(".*[A-Za-z].*");
    }

    private static boolean looksLikeName(String s) {
        // Facebook display names: 1-4 words, letters only, short
        if (s.length() > 40) return false;
        String[] w = s.split("\\s+");
        if (w.length > 4) return false;
        for (String x : w) {
            if (!x.matches("[\\p{L}][\\p{L}.'-]*")) return false;
        }
        return true;
    }

    /**
     * Parse visible comment screen text (Accessibility node texts, top to
     * bottom) into comments. Handles IG pattern (username line, then text)
     * and FB pattern (display name line, then text), plus "author: text".
     */
    public static List<Comment> parseScreenText(List<String> lines) {
        List<Comment> out = new ArrayList<>();
        if (lines == null) return out;
        List<String> clean = new ArrayList<>();
        for (String l : lines) {
            if (l == null) continue;
            String t = l.trim();
            if (!t.isEmpty()) clean.add(t);
        }
        int i = 0;
        while (i < clean.size()) {
            String line = clean.get(i);
            if (isUiLine(line)) { i++; continue; }
            // "author: text" on one line
            int colon = line.indexOf(": ");
            if (colon > 0 && colon < 35
                    && (looksLikeUsername(line.substring(0, colon).trim())
                    || looksLikeName(line.substring(0, colon).trim()))) {
                String author = line.substring(0, colon).trim();
                String text = line.substring(colon + 2).trim();
                if (!text.isEmpty() && !isUiLine(text)) out.add(new Comment(author, text));
                i++;
                continue;
            }
            // author line followed by comment text line(s)
            if ((looksLikeUsername(line) || looksLikeName(line))
                    && i + 1 < clean.size()) {
                String next = clean.get(i + 1);
                if (!isUiLine(next) && !looksLikeUsername(next)) {
                    // join continuation lines until next author/UI line
                    StringBuilder text = new StringBuilder(next);
                    int j = i + 2;
                    while (j < clean.size() && !isUiLine(clean.get(j))
                            && !looksLikeUsername(clean.get(j))
                            && !(looksLikeName(clean.get(j))
                                 && j + 1 < clean.size()
                                 && !isUiLine(clean.get(j + 1))
                                 && clean.get(j).split("\\s+").length <= 3
                                 && text.length() > 0
                                 && isSentenceEnd(text.toString()))) {
                        text.append(" ").append(clean.get(j));
                        j++;
                        if (j - i > 4) break;
                    }
                    out.add(new Comment(line, text.toString()));
                    i = j;
                    continue;
                }
            }
            i++;
        }
        // de-duplicate exact repeats (screen re-reads)
        List<Comment> dedup = new ArrayList<>();
        for (Comment c : out) {
            boolean seen = false;
            for (Comment d : dedup) {
                if (d.author.equals(c.author) && d.text.equals(c.text)) {
                    seen = true; break;
                }
            }
            if (!seen) dedup.add(c);
        }
        return dedup;
    }

    private static boolean isSentenceEnd(String s) {
        String t = s.trim();
        return t.endsWith("।") || t.endsWith(".") || t.endsWith("!")
                || t.endsWith("?") || t.length() > 60;
    }

    /** Parse pasted comments: one per line, optional "author: text". */
    public static List<Comment> parsePasted(String raw) {
        List<Comment> out = new ArrayList<>();
        if (raw == null) return out;
        for (String line : raw.split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || isUiLine(t)) continue;
            int colon = t.indexOf(": ");
            if (colon > 0 && colon < 35) {
                out.add(new Comment(t.substring(0, colon), t.substring(colon + 2)));
            } else {
                out.add(new Comment("", t));
            }
        }
        return out;
    }

    // ---------------- safety ----------------
    private static final String[] ABUSE = {
            "বাজে", "খারাপ ভিডিও", "ফালতু", "বোকা", "গাধা", "ছাগল", "শালা",
            "হারামি", "কুত্তা", "stupid", "idiot", "hate you", "worst", "trash",
            "faltu", "baje", "goru", "pagol"};

    public static boolean isAbusive(String text) {
        if (text == null) return false;
        String low = text.toLowerCase(Locale.ROOT);
        for (String w : ABUSE) if (low.contains(w)) return true;
        return false;
    }

    public static boolean containsPersonal(String text) {
        if (text == null) return false;
        String t = text;
        // BD mobile 01XXXXXXXXX (latin or Bengali digits), email, links
        String latin = t.replaceAll("[০-৯]", "0");
        if (latin.matches(".*01[3-9][0-9]{8}.*")) return true;
        if (t.matches(".*[\\w.+-]+@[\\w-]+\\.[\\w.]+.*")) return true;
        String low = t.toLowerCase(Locale.ROOT);
        return low.contains("http://") || low.contains("https://")
                || low.contains("www.") || low.contains("wa.me")
                || low.contains("t.me/") || low.contains("bit.ly");
    }

    public static String maskPersonal(String text) {
        if (text == null) return "";
        String t = text;
        t = t.replaceAll("01[3-9][0-9]{8}", "01••• (নম্বর লুকানো)");
        t = t.replaceAll("[০-৯]{11}", "••• (নম্বর লুকানো)");
        t = t.replaceAll("[\\w.+-]+@[\\w-]+\\.[\\w.]+", "••• (email লুকানো)");
        t = t.replaceAll("https?://\\S+|www\\.\\S+", "••• (link লুকানো)");
        return t;
    }

    /** Clean a reply draft before Boss sees/sends it: no links/contacts/spam. */
    public static String sanitizeReply(String reply) {
        if (reply == null) return "";
        String t = reply.trim();
        t = t.replaceAll("https?://\\S+|www\\.\\S+", "").trim();
        t = t.replaceAll("01[3-9][0-9]{8}", "").trim();
        t = t.replaceAll("[\\w.+-]+@[\\w-]+\\.[\\w.]+", "").trim();
        t = t.replaceAll("\\s+", " ");
        if (t.length() > 220) t = t.substring(0, 220).trim();
        return t;
    }

    public static boolean replySafe(String reply) {
        if (reply == null || reply.trim().isEmpty()) return false;
        return !containsPersonal(reply) && !isAbusive(reply);
    }

    /** Template good reply (Gemini improves it when key present). */
    public static String draftReply(Comment c, int agent) {
        if (c.abusive) {
            return "মতামতের জন্য ধন্যবাদ। পরের ভিডিওটা আরও ভালো করার চেষ্টা করব, পাশে থাকবেন। 🙏";
        }
        String low = c.text.toLowerCase(Locale.ROOT);
        String who = c.author.isEmpty() ? "" : "";
        if (low.contains("?") || low.contains("কীভাবে") || low.contains("কিভাবে")
                || low.contains("কেন") || low.contains("কোথায়")
                || low.contains("how") || low.contains("kivabe")) {
            return "ভালো প্রশ্ন করেছেন! এটা নিয়ে বিস্তারিত ভিডিও আসছে শীঘ্রই, চোখ রাখুন। ধন্যবাদ পাশে থাকার জন্য। ❤️";
        }
        if (low.contains("ভালো") || low.contains("সুন্দর") || low.contains("দারুণ")
                || low.contains("nice") || low.contains("great")
                || low.contains("love") || low.contains("bhalo")) {
            return "অনেক ধন্যবাদ! আপনাদের ভালোবাসাই আমাদের শক্তি। পরের ভিডিওতেও পাশে থাকবেন। ❤️";
        }
        if (low.contains("আসসালামু") || low.contains("salam")) {
            return "ওয়ালাইকুম আসসালাম! কেমন আছেন? ভিডিওটা দেখার জন্য অনেক ধন্যবাদ। ❤️";
        }
        return who + "মন্তব্যের জন্য অনেক ধন্যবাদ! পাশে থাকবেন, আরও ভালো ভিডিও আসছে। ❤️";
    }

    public static String replyPrompt(Comment c, int agent) {
        return "তুমি " + Agents.NAMES[agent] + ", Md (Boss)-এর "
                + Agents.JOBS[agent] + "। একজন দর্শক comment করেছেন: \""
                + maskPersonal(c.text) + "\"। এর একটা ভালো, বন্ধুসুলভ, ছোট্ট "
                + "বাংলা উত্তর লেখো (১-২ বাক্য)। কোনো link, ফোন নম্বর, email "
                + "দেবে না। রাগ বা খারাপ কথা নয়। শুধু উত্তরটাই লেখো।";
    }

    // ---------------- approval gate ----------------
    public enum ReplyState { PENDING, APPROVED, SENT, SKIPPED, FAILED }

    public static final int MAX_REPLY_BATCH = 10;

    /** Replies move only PENDING -> APPROVED (Boss tap) -> SENT. */
    public static final class ReplyGate {
        private boolean stopped = false;
        private int sentThisBatch = 0;
        public ReplyState approve(ReplyState s) {
            return s == ReplyState.PENDING ? ReplyState.APPROVED : s;
        }
        public ReplyState skip(ReplyState s) {
            return (s == ReplyState.PENDING || s == ReplyState.APPROVED)
                    ? ReplyState.SKIPPED : s;
        }
        public boolean canSend(ReplyState s, String replyText) {
            return !stopped && s == ReplyState.APPROVED
                    && replySafe(replyText)
                    && sentThisBatch < MAX_REPLY_BATCH;
        }
        public void markSent() { sentThisBatch++; }
        public int sentThisBatch() { return sentThisBatch; }
        public void stop() { stopped = true; }
        public boolean isStopped() { return stopped; }
        public void resetBatch() { sentThisBatch = 0; stopped = false; }
    }

    // ---------------- upload state ----------------
    public enum UploadState { NONE, STARTED, DONE, FAILED }

    public static UploadState uploadNext(UploadState s, String event) {
        if (s == UploadState.NONE && "start".equals(event)) return UploadState.STARTED;
        if (s == UploadState.STARTED && "confirm_done".equals(event)) return UploadState.DONE;
        if (s == UploadState.STARTED && "confirm_failed".equals(event)) return UploadState.FAILED;
        return s; // never auto-DONE: only Boss confirmation finishes an upload
    }

    public static String captionTemplate(String topic, int agent) {
        String t = topic == null ? "" : topic.trim();
        String base = t.isEmpty()
                ? "নতুন ভিডিও এসে গেছে! দেখে মতামত জানান। ❤️"
                : t + " — পুরো ভিডিওটা দেখুন, মতামত comment-এ জানান। ❤️";
        return ensureHashtags(base, agent);
    }

    public static String ensureHashtags(String caption, int agent) {
        String c = caption == null ? "" : caption.trim();
        if (c.contains("#")) return c;
        return c + (agent == Agents.ROKI
                ? "\n#reels #bangla #viral #trending"
                : "\n#facebookreels #bangla #viral #trending");
    }

    public static String captionPrompt(String topic, int agent) {
        return "তুমি " + Agents.NAMES[agent] + ", Md (Boss)-এর "
                + Agents.JOBS[agent] + "। এই video-র জন্য একটা আকর্ষণীয় "
                + "বাংলা caption লেখো (২ লাইন) আর শেষে ৪টা hashtag দাও। "
                + "Video-র বিষয়: \"" + topic + "\"। শুধু caption-টাই লেখো।";
    }

    // ---------------- daily stats + day-end report ----------------
    public static final class DayStats {
        public int uploadsDone = 0, uploadsStarted = 0;
        public int commentsRead = 0, repliesSent = 0;
        public long views = -1, viewsPrev = -1;
        public String repeated = "";
        public int repeatedCount = 0;
        public int ideas = 0, thumbs = 0, reels = 0;
        public boolean viewsDown() {
            return views >= 0 && viewsPrev > 0 && views < viewsPrev;
        }
    }

    public static String reportScript(int agent, DayStats s) {
        StringBuilder b = new StringBuilder();
        switch (agent) {
            case Agents.ROKI:
                b.append("Boss, আজ Instagram-এর পুরো হিসাব বলছি। ");
                if (s.uploadsDone > 0) b.append(s.uploadsDone)
                        .append("টা video upload হয়েছে। ");
                else if (s.uploadsStarted > 0) b.append("একটা upload শুরু হয়েছিল, ")
                        .append("আপনি শেষের Share চাপ দিয়েছেন কিনা নিশ্চিত করেন নাই Boss। ");
                else b.append("আজ Instagram-এ নতুন upload হয় নাই Boss। ");
                if (s.commentsRead > 0) b.append("মানুষের ").append(s.commentsRead)
                        .append("টা comment পড়েছি। ");
                if (s.repliesSent > 0) b.append("আপনার অনুমতি নিয়ে ")
                        .append(s.repliesSent).append("টার ভালো উত্তর দিয়েছি। ");
                if (!s.repeated.isEmpty()) b.append("অনেকেই বারবার জানতে চায়: ")
                        .append(s.repeated).append(" — ")
                        .append(s.repeatedCount)
                        .append(" বার এসেছে। ওটা নিয়ে video বানালে ভালো হবে Boss।");
                else b.append("বারবার আসা প্রশ্ন আজ পাই নাই।");
                break;
            case Agents.BABLU:
                b.append("Boss, আজ Facebook-এর পুরো হিসাব বলছি। ");
                if (s.uploadsDone > 0) b.append(s.uploadsDone)
                        .append("টা video upload হয়েছে। ");
                else if (s.uploadsStarted > 0) b.append("একটা upload শুরু হয়েছিল, ")
                        .append("শেষের Post চাপটা নিশ্চিত করেন নাই Boss। ");
                else b.append("আজ Facebook-এ নতুন upload হয় নাই Boss। ");
                if (s.views >= 0) {
                    b.append(new Agents.ViewsReport(s.views, s.viewsPrev)
                            .spokenBn()).append(" ");
                } else b.append("আজ views-এর নতুন হিসাব পাই নাই Boss, ")
                        .append("কাল সকালে দেখে নেব। ");
                if (s.commentsRead > 0) b.append(s.commentsRead)
                        .append("টা comment পড়েছি");
                if (s.repliesSent > 0) b.append(", আপনার অনুমতি নিয়ে ")
                        .append(s.repliesSent).append("টার উত্তর দিয়েছি");
                if (s.commentsRead > 0) b.append("।");
                break;
            case Agents.TUKTUK:
                b.append("Boss, আজ আমি ").append(s.thumbs)
                        .append("টা thumbnail বানিয়েছি। ");
                b.append(s.thumbs > 0
                        ? "আমার thumbnail-এই views আসে Boss, Bablu শুধু শুধু দোষ দেয়!"
                        : "কাল topic বললেই ৩টা করে বানিয়ে দেব Boss।");
                break;
            default:
                b.append("Boss, আজ আমি ").append(s.reels)
                        .append("টা reel edit করেছি। ");
                b.append(s.reels > 0
                        ? "Change লাগলে বলবেন, করে দেব। শুধু মাঝরাতে বলবেন না!"
                        : "কাল video দিলেই reel বানিয়ে দেব Boss।");
        }
        return b.toString().trim();
    }

    public static String daySummary(DayStats[] all) {
        StringBuilder b = new StringBuilder("দিন শেষের meeting summary:\n");
        for (int a = 0; a < 4; a++) {
            b.append(Agents.NAMES[a]).append(": ")
                    .append(reportScript(a, all[a])).append("\n");
        }
        return b.toString();
    }

    // ---------------- day-end alarm ----------------
    /** Next occurrence of hour:minute strictly after now. */
    public static long nextAlarmMillis(long now, int hour, int minute) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, Math.max(0, Math.min(23, hour)));
        c.set(Calendar.MINUTE, Math.max(0, Math.min(59, minute)));
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= now) c.add(Calendar.DAY_OF_MONTH, 1);
        return c.getTimeInMillis();
    }

    public static String timeBn(int hour, int minute) {
        String part = hour < 5 ? "রাত" : hour < 12 ? "সকাল"
                : hour < 16 ? "দুপুর" : hour < 19 ? "বিকেল" : "রাত";
        int h12 = hour % 12;
        if (h12 == 0) h12 = 12;
        return part + " " + h12 + "টা"
                + (minute > 0 ? " " + minute + " মিনিট" : "");
    }

    public static String todayKey(long time) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(time);
        return c.get(Calendar.YEAR) + "-"
                + (c.get(Calendar.MONTH) + 1) + "-"
                + c.get(Calendar.DAY_OF_MONTH);
    }

    public static boolean isToday(long time, long now) {
        return todayKey(time).equals(todayKey(now));
    }
}
