package com.nova.ai;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import java.util.Locale;

/**
 * v4.4 — smart music / YouTube intent.
 *
 * Md tested v4.3 and three natural phrases dead-ended:
 *  1. "youtube open করে গান নাম তুমি ছাড়া শূন্য শূন্য লাগে চালাও"
 *     only opened YouTube and dropped the song.
 *  2. "গান চালাও" -> "গানের অ্যাপ পেলাম না।"
 *  3. "ইউটিউব থেকে গান চালাও" -> same dead end.
 *
 * Now the title is extracted and searched+played on YouTube, and
 * when no title is given NOVA asks "কোন গান চালাব?" and treats the
 * next utterance (voice or typed) as the title. "থামো/না/থাক"
 * cancels. Auto-tapping the first result needs অ্যাপ কন্ট্রোল
 * (Accessibility); without it the search results open and NOVA
 * says so honestly. Ads may play — that is YouTube, not NOVA.
 */
public class MusicControl {

    private static volatile boolean awaitingTitle = false;
    private static volatile boolean awaitingVideo = false;

    public static boolean hasPending() { return awaitingTitle; }

    public static void cancelPending() {
        awaitingTitle = false;
        awaitingVideo = false;
    }

    private static boolean any(String cmd, String... words) {
        for (String w : words) if (cmd.contains(w)) return true;
        return false;
    }

    private static boolean hasPlayVerb(String cmd) {
        return any(cmd, "চালাও", "চালু করো", "বাজাও", "শুনতে চাই",
                "শুনাও", "শুনবো", "শুনব", "play করো", "play ",
                " play", "চালিয়ে দাও", "বাজিয়ে দাও");
    }

    /**
     * True for "play a song/video (on YouTube)" phrasings. Pause /
     * next / previous / resume stay with DeviceControl, and plain
     * YouTube search (no play verb) stays with AppControl.
     */
    public static boolean isMusicIntent(String raw) {
        if (raw == null) return false;
        String cmd = raw.toLowerCase(Locale.ROOT).trim();
        if (any(cmd, "গান থামাও", "গান বন্ধ", "ভিডিও থামাও",
                "পরের গান", "আগের গান", "পরের ভিডিও", "আগের ভিডিও",
                "গান আবার", "আবার গান", "ভিডিও আবার", "resume")) {
            return false;
        }
        boolean youtube = any(cmd, "youtube", "ইউটিউব");
        boolean media = any(cmd, "গান", "ভিডিও", "song", "video",
                "music");
        if (!hasPlayVerb(cmd)) return false;
        if (youtube) return true;
        if (media) return true;
        // "play <title>" with no media noun.
        return cmd.startsWith("play ");
    }

    /**
     * Extract the song/video title: strip command words, keep the
     * title. Returns "" when no title was given.
     * Pure function — unit-tested by the v4.4 logic harness.
     */
    public static String extractQuery(String raw) {
        if (raw == null) return "";
        String q = " " + raw.trim() + " ";
        String[] strip = {
            // longest phrases first
            "youtube open করে", "ইউটিউব open করে",
            "youtube খুলে", "ইউটিউব খুলে", "ইউটিউব থেকে",
            "youtube থেকে", "ইউটিউবে", "youtube-এ", "youtube এ",
            "গানের নাম", "গান নাম", "ভিডিওর নাম", "ভিডিও নাম",
            "নামের গান", "নামের ভিডিও",
            "search করে", "সার্চ করে", "খুঁজে",
            "চালিয়ে দাও", "বাজিয়ে দাও", "চালু করো",
            "শুনতে চাই", "play করো",
            "youtube", "ইউটিউব",
            "open করে", "খুলে", "খোলো", "খুলো", "open",
            "গানটা", "গানটি", "ভিডিওটা", "ভিডিওটি",
            "গান", "ভিডিও", "song", "video", "music",
            "চালাও", "বাজাও", "শুনাও", "শুনবো", "শুনব",
            "search", "সার্চ", "play",
            "আমাকে", "একটু", "please", "প্লিজ",
        };
        for (String s : strip) {
            q = replaceIgnoreCase(q, s, " ");
        }
        q = q.replaceAll("[\"'“”‘’]", " ")
                .replaceAll("\\s+", " ").trim()
                .replaceFirst("^[:\\-–—,।]+\\s*", "")
                .replaceFirst("\\s*[:\\-–—,।]+$", "").trim();
        // Leading "আমি" from "আমি X শুনতে চাই" is not part of title.
        if (q.startsWith("আমি ")) q = q.substring(3).trim();
        if (q.startsWith("থেকে ")) q = q.substring(5).trim();
        if (q.endsWith(" থেকে")) {
            q = q.substring(0, q.length() - 5).trim();
        }
        // Only generic words left = no real title given.
        String low = q.toLowerCase(Locale.ROOT);
        if (low.isEmpty() || low.equals("কোনো") || low.equals("একটা")
                || low.equals("কিছু") || low.equals("কোনো একটা")
                || low.equals("একটা কিছু") || low.equals("নাম")
                || low.equals("থেকে") || low.equals("আমি")) {
            return "";
        }
        return q;
    }

    private static String replaceIgnoreCase(String text, String find,
                                            String repl) {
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
     * Capture the title Md says after "কোন গান চালাব?".
     * Called from AppControl AFTER message-dictation pendings, so a
     * dictated message is never eaten as a song title.
     */
    public static boolean handlePending(Context ctx, String raw,
                                        AppControl.Reply reply) {
        if (!awaitingTitle) return false;
        String cmd = raw.toLowerCase(Locale.ROOT).trim();
        if (VoiceSafety.isStopPhrase(raw) || VoiceSafety.isNo(raw)
                || cmd.equals("থাক") || cmd.equals("বাদ দাও")) {
            cancelPending();
            reply.reply("ঠিক আছে, গান চালালাম না।");
            return true;
        }
        // He repeated a full command instead of just the title.
        String title = isMusicIntent(raw) ? extractQuery(raw)
                : raw.trim();
        if (title.isEmpty()) {
            reply.reply(awaitingVideo
                    ? "কোন ভিডিও চালাব? নামটা বলো।"
                    : "কোন গান চালাব? নামটা বলো।");
            return true;
        }
        cancelPending();
        playOnYouTube(ctx, title, reply);
        return true;
    }

    /** Returns true if this was a music/YouTube play command. */
    public static boolean handle(Context ctx, String raw,
                                 AppControl.Reply reply) {
        if (!isMusicIntent(raw)) return false;
        String cmd = raw.toLowerCase(Locale.ROOT).trim();
        boolean youtube = any(cmd, "youtube", "ইউটিউব");
        boolean video = any(cmd, "ভিডিও", "video")
                && !any(cmd, "গান", "song", "music");
        String query = extractQuery(raw);

        if (!query.isEmpty()) {
            playOnYouTube(ctx, query, reply);
            return true;
        }

        // No title given.
        if (!youtube && !video) {
            // Plain "গান চালাও": resume a paused session if there
            // is one, else ask which song (never a dead end).
            String resumed = DeviceControl.resumeIfPaused(ctx);
            if (resumed != null) {
                reply.reply(resumed);
                return true;
            }
        }
        awaitingTitle = true;
        awaitingVideo = video;
        reply.reply(video
                ? "কোন ভিডিও চালাব? নামটা বলো।"
                : "কোন গান চালাব? নামটা বলো।");
        return true;
    }

    /**
     * Open YouTube search for the query; with অ্যাপ কন্ট্রোল on,
     * wait and tap the first video result.
     */
    public static void playOnYouTube(Context ctx, String query,
                                     AppControl.Reply reply) {
        boolean access = NovaAccessibilityService.isEnabled(ctx)
                && NovaAccessibilityService.get() != null;
        reply.reply("🎵 YouTube-এ \"" + query + "\" "
                + (access ? "খুঁজে চালাচ্ছি..."
                        : "search করে দিচ্ছি..."));
        boolean opened = false;
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(
                    "https://www.youtube.com/results?search_query="
                            + Uri.encode(query)));
            i.setPackage("com.google.android.youtube");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            opened = true;
        } catch (Exception e) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(
                        "https://www.youtube.com/results?search_query="
                                + Uri.encode(query)));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                opened = true;
            } catch (Exception ignored) { }
        }
        if (!opened) {
            reply.reply("YouTube খুলতে পারলাম না — ইন্টারনেট/app "
                    + "আছে কিনা দেখো। গানটা ছিল: " + query);
            return;
        }
        NovaAccessibilityService.log(ctx, "YouTube গান: " + query);
        if (!access) {
            reply.reply("\"" + query + "\" search করে দিলাম — "
                    + "প্রথম ভিডিওটায় চাপ দিলেই চলবে। নিজে নিজে "
                    + "চালাতে চাইলে Menu থেকে অ্যাপ কন্ট্রোল চালু "
                    + "করো, তাহলে পরের বার আমি নিজেই চালিয়ে দেব।");
            return;
        }
        NovaAccessibilityService.resetCancel();
        final String q = query;
        new Thread(() -> {
            NovaAccessibilityService.sleep(3500);
            if (NovaAccessibilityService.isCancelled()) return;
            NovaAccessibilityService svc = NovaAccessibilityService.get();
            String r = svc == null ? "nosvc" : svc.clickFirstResult();
            if (!"ok".equals(r)) {
                // Results may still be loading — one retry.
                NovaAccessibilityService.sleep(2500);
                if (NovaAccessibilityService.isCancelled()) return;
                svc = NovaAccessibilityService.get();
                r = svc == null ? "nosvc" : svc.clickFirstResult();
            }
            final String result = r;
            NovaAccessibilityService.postMain(() -> reply.reply(
                    "ok".equals(result)
                            ? "🎵 \"" + q + "\" চালাচ্ছি। থামাতে বলো: "
                                    + "গান থামাও"
                            : "\"" + q + "\" search করে দিলাম, কিন্তু "
                                    + "প্রথম ভিডিওটা নিজে চালাতে "
                                    + "পারলাম না — তুমি চাপ দাও।"));
        }).start();
    }
}
