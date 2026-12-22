package com.nova.ai;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

import java.util.Locale;

/**
 * v4.4 smart music/YouTube intent, hardened in v4.5 from Md's
 * phone test (2026-12-22):
 *  - Auto-tap failed once and bare "চালাও" then went to Gemini,
 *    which joked that NOVA cannot touch the screen. Now the tap
 *    polls up to ~8s, scrolls+retries, verifies playback, and a
 *    bare "চালাও/চাপ দাও" within minutes retries the tap.
 *  - "তোরে গান সার্চ দাও" / "ইউটিউব ওপেন কর ... গান সার্চ দাও"
 *    dead-ended. Now the last song title is remembered; missing
 *    title asks "কোন গান চালাব?" and captures the next utterance.
 *  - Title alone in song context ("তোমায় ছাড়া শূন্য শূন্য লাগে")
 *    searches/plays it.
 *  - Accessibility OFF is stated plainly with exact enable steps
 *    and an offer to open the settings page (হ্যাঁ/না).
 * Ads may play — that is YouTube, not NOVA.
 */
public class MusicControl {

    private static volatile boolean awaitingTitle = false;
    private static volatile boolean awaitingVideo = false;
    private static volatile boolean awaitingAccessSettings = false;
    private static volatile long pendingAt = 0;

    private static final String KEY_LAST_SONG = "last_song_query";
    private static final String KEY_LAST_SONG_AT = "last_song_at";
    private static final long RETRY_WINDOW_MS = 5 * 60 * 1000L;
    private static final long CONTEXT_WINDOW_MS = 10 * 60 * 1000L;

    public static boolean hasPending() {
        if ((awaitingTitle || awaitingAccessSettings)
                && System.currentTimeMillis() - pendingAt > 180000) cancelPending();
        return awaitingTitle || awaitingAccessSettings;
    }

    public static void cancelPending() {
        awaitingTitle = false;
        awaitingVideo = false;
        awaitingAccessSettings = false;
    }

    // ---------- last-song memory ----------
    public static void rememberSong(Context ctx, String query) {
        if (ctx == null || query == null || query.trim().isEmpty()) return;
        ctx.getSharedPreferences(SettingsActivity.PREFS,
                Context.MODE_PRIVATE).edit()
                .putString(KEY_LAST_SONG, query.trim())
                .putLong(KEY_LAST_SONG_AT, System.currentTimeMillis())
                .apply();
    }

    public static String lastSong(Context ctx) {
        if (ctx == null) return "";
        return ctx.getSharedPreferences(SettingsActivity.PREFS,
                Context.MODE_PRIVATE).getString(KEY_LAST_SONG, "");
    }

    private static long lastSongAgeMs(Context ctx) {
        if (ctx == null) return Long.MAX_VALUE;
        long at = ctx.getSharedPreferences(SettingsActivity.PREFS,
                Context.MODE_PRIVATE).getLong(KEY_LAST_SONG_AT, 0);
        return at == 0 ? Long.MAX_VALUE
                : System.currentTimeMillis() - at;
    }

    private static boolean any(String cmd, String... words) {
        for (String w : words) if (cmd.contains(w)) return true;
        return false;
    }

    private static boolean hasPlayVerb(String cmd) {
        return any(cmd, "চালাও", "চালু করো", "বাজাও", "শুনতে চাই",
                "শুনাও", "শুনবো", "শুনব", "play করো", "play ",
                " play", "চালিয়ে দাও", "বাজিয়ে দাও", "লাগাও");
    }

    /**
     * True for "play/search a song/video (on YouTube)" phrasings.
     * Pause/next/previous/resume stay with DeviceControl.
     * ইউটিউবার statements are chat, never commands (IntentGuard).
     */
    public static boolean isMusicIntent(String raw) {
        if (raw == null) return false;
        if (IntentGuard.isYouTuberStatement(raw)) return false;
        String cmd = raw.toLowerCase(Locale.ROOT).trim();
        if (any(cmd, "গান থামাও", "গান বন্ধ", "ভিডিও থামাও",
                "পরের গান", "আগের গান", "পরের ভিডিও", "আগের ভিডিও",
                "গান আবার", "আবার গান", "ভিডিও আবার", "resume")) {
            return false;
        }
        if (IntentGuard.isSongSearchRequest(raw)) return true;
        if (IntentGuard.isLastSongRequest(raw)) return true;
        boolean youtube = IntentGuard.mentionsYouTube(raw);
        boolean media = any(cmd, "গান", "ভিডিও", "song", "video",
                "music");
        if (!hasPlayVerb(cmd)) return false;
        if (youtube) return true;
        if (media) return true;
        return cmd.startsWith("play ");
    }

    /**
     * Extract the song/video title: strip command words, keep the
     * title. Returns "" when no title was given. Pure function.
     */
    public static String extractQuery(String raw) {
        if (raw == null) return "";
        String q = " " + raw.trim() + " ";
        String[] strip = {
            "youtube open করে", "ইউটিউব open করে",
            "ইউটিউব ওপেন কর", "ইউটিউব ওপেন করে",
            "youtube খুলে", "ইউটিউব খুলে", "ইউটিউব থেকে",
            "youtube থেকে", "ইউটিউবে", "youtube-এ", "youtube এ",
            "গানের নাম", "গান নাম", "ভিডিওর নাম", "ভিডিও নাম",
            "নামের গান", "নামের ভিডিও",
            "তোরে গান", "তুমি গান",
            "সার্চ দাও", "search দাও", "খুঁজে দাও", "খুঁজে দে",
            "search করে", "সার্চ করে", "খুঁজে",
            "ওপেন করে লেখা", "open করে লেখা",
            "চালিয়ে দাও", "বাজিয়ে দাও", "চালু করো",
            "শুনতে চাই", "play করো",
            "youtube", "ইউটিউব",
            "open করে", "ওপেন করে", "খুলে", "খোলো", "খুলো",
            "open", "ওপেন",
            "গানটা", "গানটি", "ভিডিওটা", "ভিডিওটি",
            "গান", "ভিডিও", "song", "video", "music",
            "চালাও", "বাজাও", "শুনাও", "শুনবো", "শুনব", "লাগাও",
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
        if (q.startsWith("আমি ")) q = q.substring(3).trim();
        if (q.startsWith("থেকে ")) q = q.substring(5).trim();
        if (q.endsWith(" থেকে")) {
            q = q.substring(0, q.length() - 5).trim();
        }
        String low = q.toLowerCase(Locale.ROOT);
        if (low.isEmpty() || low.equals("কোনো") || low.equals("একটা")
                || low.equals("কিছু") || low.equals("কোনো একটা")
                || low.equals("একটা কিছু") || low.equals("নাম")
                || low.equals("থেকে") || low.equals("আমি")
                || low.equals("ওই") || low.equals("সেই")
                || low.equals("ওইটা") || low.equals("ওইটাই")) {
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

    /** Ask for the title and capture the next utterance. */
    public static void askTitle(boolean video, AppControl.Reply reply) {
        awaitingTitle = true;
        awaitingVideo = video;
        pendingAt = System.currentTimeMillis();
        reply.reply(video
                ? "কোন ভিডিও চালাব? নামটা বলো।"
                : "কোন গান চালাব? নামটা বলো।");
    }

    /**
     * Capture pending answers: song title, or হ্যাঁ/না for opening
     * Accessibility settings. Called from AppControl AFTER
     * message-dictation pendings, so a dictated message is never
     * eaten as a song title. Negation first, always.
     */
    public static boolean handlePending(Context ctx, String raw,
                                        AppControl.Reply reply) {
        String cmd = raw.toLowerCase(Locale.ROOT).trim();
        if (!hasPending()) return false;
        if (awaitingAccessSettings) {
            awaitingAccessSettings = false;
            if (VoiceSafety.isNo(raw) || VoiceSafety.isStopPhrase(raw)
                    || cmd.equals("থাক")) {
                reply.reply("ঠিক আছে, settings খুললাম না। পরে চাইলে "
                        + "Menu → ✅ Setup চেক থেকে চালু করতে পারবে।");
                return true;
            }
            if (VoiceSafety.isYes(raw)) {
                NovaAccessibilityService.openSettings(ctx);
                reply.reply("Accessibility settings খুললাম। ধাপগুলো: "
                        + "Installed apps → NOVA AI → On → Allow। "
                        + "চালু হলে ফিরে এসে বলো: গান চালাও");
                return true;
            }
            // Other command: fall through and handle it normally.
            return false;
        }
        if (!awaitingTitle) return false;
        if (VoiceSafety.isStopPhrase(raw) || VoiceSafety.isNo(raw)
                || cmd.equals("থাক") || cmd.equals("বাদ দাও")) {
            cancelPending();
            reply.reply("ঠিক আছে, গান চালালাম না।");
            return true;
        }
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

    /** Returns true if this was a music/YouTube command. */
    public static boolean handle(Context ctx, String raw,
                                 AppControl.Reply reply) {
        if (raw == null) return false;
        String cmd = raw.toLowerCase(Locale.ROOT).trim();

        // Bare "চালাও/চাপ দাও" right after a search: retry the tap.
        // Never Gemini, never "আমি স্ক্রিন টাচ করতে পারি না".
        if (IntentGuard.isBarePlayRetry(raw)
                && lastSongAgeMs(ctx) <= RETRY_WINDOW_MS
                && !lastSong(ctx).isEmpty()) {
            retryTap(ctx, lastSong(ctx), reply);
            return true;
        }

        // Title alone in recent song context.
        if (!isMusicIntent(raw)
                && lastSongAgeMs(ctx) <= CONTEXT_WINDOW_MS
                && IntentGuard.looksLikeTitleAlone(raw, lastSong(ctx))) {
            playOnYouTube(ctx, raw.trim(), reply);
            return true;
        }

        if (!isMusicIntent(raw)) return false;
        boolean youtube = IntentGuard.mentionsYouTube(raw);
        boolean video = any(cmd, "ভিডিও", "video")
                && !any(cmd, "গান", "song", "music");
        String query = extractQuery(raw);

        if (!query.isEmpty()) {
            playOnYouTube(ctx, query, reply);
            return true;
        }

        // No title: last song wins for সার্চ দাও / ওই গানটা phrasings.
        if ((IntentGuard.isSongSearchRequest(raw)
                || IntentGuard.isLastSongRequest(raw))
                && !lastSong(ctx).isEmpty()) {
            playOnYouTube(ctx, lastSong(ctx), reply);
            return true;
        }

        if (!youtube && !video
                && !IntentGuard.isSongSearchRequest(raw)) {
            // Plain "গান চালাও": resume paused session if any.
            String resumed = DeviceControl.resumeIfPaused(ctx);
            if (resumed != null) {
                reply.reply(resumed);
                return true;
            }
        }
        askTitle(video, reply);
        return true;
    }

    private static boolean accessOn(Context ctx) {
        return NovaAccessibilityService.isEnabled(ctx)
                && NovaAccessibilityService.get() != null;
    }

    private static String accessOffText(String query) {
        return "\"" + query + "\" search করে দিলাম। নিজে প্রথম "
                + "ভিডিওটা চালাতে অ্যাপ কন্ট্রোল (Accessibility) "
                + "চালু লাগবে — এখন সেটা বন্ধ আছে, তাই প্রথম "
                + "ভিডিওটায় তোমাকে চাপ দিতে হবে। চালু করার ধাপ: "
                + "Menu → 🖐 অ্যাপ কন্ট্রোল → চালু করো → "
                + "Installed apps → NOVA AI → On → Allow। "
                + "আমি কি এখনই Accessibility settings খুলে দেব? "
                + "হ্যাঁ বা না বলো।";
    }

    /** Bare-retry: tap the first result again, right now. */
    public static void retryTap(Context ctx, String query,
                                AppControl.Reply reply) {
        if (!accessOn(ctx)) {
            awaitingAccessSettings = true; pendingAt = System.currentTimeMillis();
            reply.reply(accessOffText(query));
            return;
        }
        reply.reply("ঠিক আছে, \"" + query + "\"-এর প্রথম "
                + "ভিডিওটায় আবার চাপ দিচ্ছি...");
        tapFirstWithPolling(ctx, query, reply);
    }

    /**
     * Open YouTube search; with অ্যাপ কন্ট্রোল on, poll for the
     * results and tap the first video (scroll+retry once), then
     * verify playback through the media session when possible.
     */
    public static void playOnYouTube(Context ctx, String query,
                                     AppControl.Reply reply) {
        rememberSong(ctx, query);
        boolean access = accessOn(ctx);
        reply.reply("🎵 YouTube-এ \"" + query + "\" "
                + (access ? "খুঁজে চালাচ্ছি..."
                        : "search করে দিচ্ছি..."));
        boolean opened = false;
        String url = "https://www.youtube.com/results?search_query="
                + Uri.encode(query);
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.setPackage("com.google.android.youtube");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            opened = true;
        } catch (Exception e) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW,
                        Uri.parse(url));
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
            awaitingAccessSettings = true; pendingAt = System.currentTimeMillis();
            reply.reply(accessOffText(query));
            return;
        }
        tapFirstWithPolling(ctx, query, reply);
    }

    private static void tapFirstWithPolling(Context ctx, String query,
                                            AppControl.Reply reply) {
        NovaAccessibilityService.resetCancel();
        final String q = query;
        new Thread(() -> {
            String r = "notfound";
            long deadline = System.currentTimeMillis() + 8000;
            // Results load at different speeds: poll, don't guess.
            NovaAccessibilityService.sleep(1800);
            while (System.currentTimeMillis() < deadline) {
                if (NovaAccessibilityService.isCancelled()) return;
                NovaAccessibilityService svc =
                        NovaAccessibilityService.get();
                if (svc == null) { r = "nosvc"; break; }
                if (svc.isBankingApp()) { r = "banking"; break; }
                if (!"com.google.android.youtube".equals(svc.currentPackage())) {
                    r = "wrongapp"; NovaAccessibilityService.sleep(700); continue;
                }
                r = svc.clickFirstResult();
                if ("ok".equals(r)) break;
                NovaAccessibilityService.sleep(700);
            }
            if (!"ok".equals(r) && !"banking".equals(r)) {
                // One scroll + retry (first row may be a shelf/ad).
                NovaAccessibilityService svc =
                        NovaAccessibilityService.get();
                if (svc != null && !NovaAccessibilityService
                        .isCancelled()
                        && "com.google.android.youtube".equals(svc.currentPackage())) {
                    svc.scroll(true);
                    NovaAccessibilityService.sleep(1200);
                    r = svc.clickFirstResult();
                }
            }
            boolean playing = false;
            if ("ok".equals(r)) {
                for (int i = 0; i < 4 && !playing; i++) {
                    NovaAccessibilityService.sleep(600);
                    playing = DeviceControl.isPlayingPackage(ctx, "com.google.android.youtube");
                }
            }
            final String result = r;
            final boolean verified = playing;
            NovaAccessibilityService.postMain(() -> {
                if ("ok".equals(result)) {
                    reply.reply(verified
                            ? "🎵 \"" + q + "\" চলছে। থামাতে বলো: "
                                    + "গান থামাও"
                            : "🎵 \"" + q + "\"-এর প্রথম ভিডিওতে "
                                    + "চাপ দিলাম। না চললে বলো: চালাও "
                                    + "— আবার চাপ দেব।");
                } else if ("wrongapp".equals(result)) {
                    reply.reply("YouTube screen-এ নেই বলে অন্য app-এ চাপ দিলাম না। YouTube খুলে আবার বলো: চালাও");
                } else if ("banking".equals(result)) {
                    reply.reply("এটা ব্যাংক/টাকার অ্যাপ মনে হচ্ছে — "
                            + "এখানে আমি চাপ দেব না।");
                } else {
                    reply.reply("\"" + q + "\" search করে "
                            + "দিলাম, কিন্তু প্রথম ভিডিওটা এখনো "
                            + "চালাতে পারলাম না। আবার বলো: চালাও "
                            + "— আমি আবার চাপ দেব।");
                }
            });
        }).start();
    }
}
