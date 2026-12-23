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
}
