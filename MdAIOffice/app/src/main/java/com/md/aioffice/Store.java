package com.md.aioffice;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Private on-phone storage. Keys live only here, never exported. */
public final class Store {
    private Store() {}
    private static final String PREFS = "md_office_prefs";

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
    public static String geminiKey(Context c) { return prefs(c).getString("gemini_key", ""); }
    public static String elevenKey(Context c) { return prefs(c).getString("eleven_key", ""); }
    public static void saveKeys(Context c, String g, String e) {
        prefs(c).edit().putString("gemini_key", g.trim())
                .putString("eleven_key", e.trim()).apply();
    }

    // ---- history items: {type, agent, title, path, time, extra} ----
    public static final class Item {
        public String type = "", title = "", path = "", extra = "";
        public int agent = -1; public long time = 0;
    }

    public static List<Item> history(Context c) {
        List<Item> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("history", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Item it = new Item();
                it.type = o.optString("type"); it.title = o.optString("title");
                it.path = o.optString("path"); it.extra = o.optString("extra");
                it.agent = o.optInt("agent", -1); it.time = o.optLong("time");
                out.add(it);
            }
        } catch (JSONException ignored) {}
        return out;
    }

    public static void addHistory(Context c, String type, int agent,
                                  String title, String path, String extra) {
        List<Item> items = history(c);
        Item it = new Item();
        it.type = type; it.agent = agent; it.title = title;
        it.path = path == null ? "" : path; it.extra = extra == null ? "" : extra;
        it.time = System.currentTimeMillis();
        items.add(0, it);
        while (items.size() > 100) items.remove(items.size() - 1);
        saveHistory(c, items);
    }

    public static void removeHistory(Context c, Item target) {
        List<Item> items = history(c);
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            if (it.time == target.time && it.title.equals(target.title)
                    && it.path.equals(target.path)) { items.remove(i); break; }
        }
        saveHistory(c, items);
    }

    private static void saveHistory(Context c, List<Item> items) {
        JSONArray a = new JSONArray();
        for (Item it : items) {
            try {
                a.put(new JSONObject().put("type", it.type).put("agent", it.agent)
                        .put("title", it.title).put("path", it.path)
                        .put("extra", it.extra).put("time", it.time));
            } catch (JSONException ignored) {}
        }
        prefs(c).edit().putString("history", a.toString()).apply();
    }

    // ---- agent report data ----
    public static void saveRoki(Context c, long comments, String repeated, int repeatedCount) {
        prefs(c).edit().putLong("roki_comments", comments)
                .putString("roki_repeated", repeated)
                .putInt("roki_repeated_count", repeatedCount)
                .putLong("roki_time", System.currentTimeMillis()).apply();
    }
    public static long rokiComments(Context c) { return prefs(c).getLong("roki_comments", -1); }
    public static String rokiRepeated(Context c) { return prefs(c).getString("roki_repeated", ""); }
    public static int rokiRepeatedCount(Context c) { return prefs(c).getInt("roki_repeated_count", 0); }

    public static void saveGuide(Context c, String guide) {
        prefs(c).edit().putString("dm_guide", guide).apply();
    }
    public static String guide(Context c) {
        return prefs(c).getString("dm_guide",
                "আসসালামু আলাইকুম! Guide-টা পাঠিয়ে দিলাম। কোনো প্রশ্ন থাকলে comment-এ লিখুন।");
    }

    /** Returns previous views before saving the new value. */
    public static long saveBabluViews(Context c, long views) {
        long prev = prefs(c).getLong("bablu_views", -1);
        SharedPreferences.Editor e = prefs(c).edit();
        if (prev > 0) e.putLong("bablu_views_prev", prev);
        e.putLong("bablu_views", views)
                .putLong("bablu_time", System.currentTimeMillis()).apply();
        return prev;
    }
    public static long babluViews(Context c) { return prefs(c).getLong("bablu_views", -1); }
    public static long babluPrevViews(Context c) { return prefs(c).getLong("bablu_views_prev", -1); }

    public static void saveIdea(Context c, String idea) {
        prefs(c).edit().putString("video_idea", idea).apply();
    }
    public static String idea(Context c) { return prefs(c).getString("video_idea", ""); }

    public static int countType(Context c, String type) {
        int n = 0;
        for (Item it : history(c)) if (it.type.equals(type)) n++;
        return n;
    }

    // ---- v1.1 daily log: {day, agent, type, detail, count, time} ----
    public static void logDay(Context c, int agent, String type,
                              String detail, int count) {
        try {
            JSONArray a = new JSONArray(prefs(c).getString("day_log", "[]"));
            long now = System.currentTimeMillis();
            a.put(new JSONObject()
                    .put("day", Social.todayKey(now)).put("agent", agent)
                    .put("type", type).put("detail", detail == null ? "" : detail)
                    .put("count", count).put("time", now));
            // keep last 400 entries
            while (a.length() > 400) a.remove(0);
            prefs(c).edit().putString("day_log", a.toString()).apply();
        } catch (JSONException ignored) {}
    }

    public static Social.DayStats dayStats(Context c, int agent) {
        Social.DayStats s = new Social.DayStats();
        long now = System.currentTimeMillis();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("day_log", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                if (o.optInt("agent", -1) != agent) continue;
                if (!Social.todayKey(now).equals(o.optString("day"))) continue;
                String t = o.optString("type");
                int n = Math.max(1, o.optInt("count", 1));
                if ("upload_done".equals(t)) s.uploadsDone += n;
                else if ("upload_started".equals(t)) s.uploadsStarted += n;
                else if ("comments_read".equals(t)) s.commentsRead += n;
                else if ("replies_sent".equals(t)) s.repliesSent += n;
                else if ("idea".equals(t)) s.ideas += n;
            }
        } catch (JSONException ignored) {}
        // thumbnails/reels from history (today only)
        for (Item it : history(c)) {
            if (it.agent != agent || !Social.isToday(it.time, now)) continue;
            if ("thumbnail".equals(it.type)) s.thumbs++;
            if ("reel".equals(it.type)) s.reels++;
        }
        if (agent == Agents.ROKI) {
            s.repeated = rokiRepeated(c);
            s.repeatedCount = rokiRepeatedCount(c);
            if (s.commentsRead == 0 && rokiComments(c) > 0
                    && Social.isToday(prefs(c).getLong("roki_time", 0), now)) {
                s.commentsRead = (int) rokiComments(c);
            }
        }
        if (agent == Agents.BABLU) {
            s.views = babluViews(c);
            s.viewsPrev = babluPrevViews(c);
            String rep = prefs(c).getString("bablu_repeated", "");
            s.repeated = rep;
            s.repeatedCount = prefs(c).getInt("bablu_repeated_count", 0);
        }
        return s;
    }

    public static Social.DayStats[] allDayStats(Context c) {
        Social.DayStats[] all = new Social.DayStats[4];
        for (int a = 0; a < 4; a++) all[a] = dayStats(c, a);
        return all;
    }

    public static void saveBabluComments(Context c, long comments,
                                         String repeated, int repeatedCount) {
        prefs(c).edit().putLong("bablu_comments", comments)
                .putString("bablu_repeated", repeated)
                .putInt("bablu_repeated_count", repeatedCount)
                .putLong("bablu_comments_time", System.currentTimeMillis())
                .apply();
    }
    public static long babluComments(Context c) {
        return prefs(c).getLong("bablu_comments", -1);
    }

    // ---- pending upload (started, waiting Boss confirm) ----
    public static void savePendingUpload(Context c, int agent, String caption,
                                         String videoUri) {
        prefs(c).edit().putInt("pending_agent", agent)
                .putString("pending_caption", caption)
                .putString("pending_video", videoUri)
                .putLong("pending_time", System.currentTimeMillis()).apply();
    }
    public static int pendingUploadAgent(Context c) {
        return prefs(c).getInt("pending_agent", -1);
    }
    public static String pendingUploadCaption(Context c) {
        return prefs(c).getString("pending_caption", "");
    }
    public static void clearPendingUpload(Context c) {
        prefs(c).edit().remove("pending_agent").remove("pending_caption")
                .remove("pending_video").remove("pending_time").apply();
    }

    // ---- comment inbox (read from screen or pasted) ----
    public static void saveCommentInbox(Context c, int agent,
                                       List<Social.Comment> comments) {
        JSONArray a = new JSONArray();
        for (Social.Comment cm : comments) {
            try {
                a.put(new JSONObject().put("author", cm.author)
                        .put("text", cm.text));
            } catch (JSONException ignored) {}
        }
        prefs(c).edit().putString("inbox_" + agent, a.toString())
                .putLong("inbox_time_" + agent, System.currentTimeMillis())
                .apply();
    }
    public static List<Social.Comment> commentInbox(Context c, int agent) {
        List<Social.Comment> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(
                    prefs(c).getString("inbox_" + agent, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Social.Comment(o.optString("author"),
                        o.optString("text")));
            }
        } catch (JSONException ignored) {}
        return out;
    }

    // ---- approved reply queue (Boss approved, service sends) ----
    public static void queueApprovedReply(Context c, int agent, String reply) {
        try {
            JSONArray a = new JSONArray(prefs(c).getString("reply_queue", "[]"));
            a.put(new JSONObject().put("agent", agent).put("reply", reply)
                    .put("time", System.currentTimeMillis()));
            prefs(c).edit().putString("reply_queue", a.toString()).apply();
        } catch (JSONException ignored) {}
    }
    public static int replyQueueSize(Context c) {
        try {
            return new JSONArray(prefs(c).getString("reply_queue", "[]")).length();
        } catch (JSONException e) { return 0; }
    }
    /** Returns {agent, reply} or null; removes it from queue. */
    public static String[] popApprovedReply(Context c) {
        try {
            JSONArray a = new JSONArray(prefs(c).getString("reply_queue", "[]"));
            if (a.length() == 0) return null;
            JSONObject o = a.getJSONObject(0);
            a.remove(0);
            prefs(c).edit().putString("reply_queue", a.toString()).apply();
            return new String[]{String.valueOf(o.optInt("agent", 0)),
                    o.optString("reply")};
        } catch (JSONException e) { return null; }
    }
    /** Agent of the next approved reply, or -1. Does not remove it. */
    public static int peekApprovedReplyAgent(Context c) {
        try {
            JSONArray a = new JSONArray(prefs(c).getString("reply_queue", "[]"));
            if (a.length() == 0) return -1;
            return a.getJSONObject(0).optInt("agent", -1);
        } catch (JSONException e) { return -1; }
    }
    public static void clearReplyQueue(Context c) {
        prefs(c).edit().remove("reply_queue").apply();
    }

    // ---- day-end meeting time ----
    public static int meetingHour(Context c) {
        return prefs(c).getInt("meeting_hour", 21);
    }
    public static int meetingMinute(Context c) {
        return prefs(c).getInt("meeting_minute", 0);
    }
    public static boolean meetingEnabled(Context c) {
        return prefs(c).getBoolean("meeting_enabled", true);
    }
    public static void saveMeetingTime(Context c, int hour, int minute,
                                       boolean enabled) {
        prefs(c).edit().putInt("meeting_hour", hour)
                .putInt("meeting_minute", minute)
                .putBoolean("meeting_enabled", enabled).apply();
    }
}
