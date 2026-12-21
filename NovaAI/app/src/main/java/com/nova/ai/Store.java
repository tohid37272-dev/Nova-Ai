package com.nova.ai;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * NOVA AI v2 local data store. Everything lives on the phone only, in a
 * private SharedPreferences file ("nova_data") as JSON arrays:
 * memories, notes, tasks, reminders, chat history.
 * API keys are NOT stored here (they stay in "nova_prefs") and are never
 * included in export files.
 */
public class Store {

    public static final String DATA_PREFS = "nova_data";
    public static final String MEMORIES = "memories";
    public static final String NOTES = "notes";
    public static final String TASKS = "tasks";
    public static final String REMINDERS = "reminders";
    public static final String CHAT = "chat_history";
    public static final String ROUTINES = "routines";
    public static final String EXPENSES = "expenses";
    public static final String POST_DRAFTS = "post_drafts";
    public static final String BIG_TASKS = "big_tasks"; // v3.9
    public static final String MESSAGES = "messages"; // v4.0 inbox (never exported)
    public static final String LISTS = "voice_lists"; // v4.4 shopping-style list

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(DATA_PREFS, Context.MODE_PRIVATE);
    }

    public static JSONArray list(Context ctx, String key) {
        try {
            return new JSONArray(prefs(ctx).getString(key, "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public static void save(Context ctx, String key, JSONArray arr) {
        prefs(ctx).edit().putString(key, arr.toString()).apply();
    }

    /** Add an item {id, text, ts, done, when}; returns the new item. */
    public static JSONObject add(Context ctx, String key, String text, long when) {
        JSONArray arr = list(ctx, key);
        JSONObject item = new JSONObject();
        try {
            item.put("id", System.currentTimeMillis());
            item.put("text", text);
            item.put("ts", System.currentTimeMillis());
            item.put("done", false);
            item.put("when", when);
        } catch (Exception ignored) { }
        arr.put(item);
        save(ctx, key, arr);
        return item;
    }

    public static void removeAt(Context ctx, String key, int index) {
        JSONArray arr = list(ctx, key);
        JSONArray out = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            if (i != index) out.put(arr.optJSONObject(i));
        }
        save(ctx, key, out);
    }

    public static void removeById(Context ctx, String key, long id) {
        JSONArray arr = list(ctx, key);
        JSONArray out = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && o.optLong("id") != id) out.put(o);
        }
        save(ctx, key, out);
    }

    public static void setDone(Context ctx, String key, int index, boolean done) {
        JSONArray arr = list(ctx, key);
        JSONObject o = arr.optJSONObject(index);
        if (o != null) {
            try { o.put("done", done); } catch (Exception ignored) { }
            save(ctx, key, arr);
        }
    }

    public static void setText(Context ctx, String key, int index, String text) {
        JSONArray arr = list(ctx, key);
        JSONObject o = arr.optJSONObject(index);
        if (o != null) {
            try { o.put("text", text); } catch (Exception ignored) { }
            save(ctx, key, arr);
        }
    }

    public static int count(Context ctx, String key) {
        return list(ctx, key).length();
    }

    public static int pendingTasks(Context ctx) {
        JSONArray arr = list(ctx, TASKS);
        int n = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && !o.optBoolean("done")) n++;
        }
        return n;
    }

    public static List<String> memoryTexts(Context ctx) {
        List<String> out = new ArrayList<>();
        JSONArray arr = list(ctx, MEMORIES);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) out.add(o.optString("text"));
        }
        return out;
    }

    /** Next upcoming reminder text + time, or null. */
    public static JSONObject nextReminder(Context ctx) {
        JSONArray arr = list(ctx, REMINDERS);
        JSONObject best = null;
        long now = System.currentTimeMillis();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            long when = o.optLong("when");
            if (when > now && (best == null || when < best.optLong("when"))) best = o;
        }
        return best;
    }

    // ---------- Chat history (capped at 200 messages) ----------
    public static void addChat(Context ctx, boolean isUser, String text) {
        JSONArray arr = list(ctx, CHAT);
        JSONObject o = new JSONObject();
        try {
            o.put("user", isUser);
            o.put("text", text);
            o.put("ts", System.currentTimeMillis());
        } catch (Exception ignored) { }
        arr.put(o);
        while (arr.length() > 200) {
            JSONArray out = new JSONArray();
            for (int i = 1; i < arr.length(); i++) out.put(arr.optJSONObject(i));
            arr = out;
        }
        save(ctx, CHAT, arr);
    }

    public static void clearChat(Context ctx) {
        save(ctx, CHAT, new JSONArray());
    }

    /** Clear memories/notes/tasks/reminders/chat. API keys are kept. */
    public static void clearAllData(Context ctx) {
        prefs(ctx).edit().clear().apply();
    }

    // ---------- Export / import (NO API keys inside) ----------
    public static String exportJson(Context ctx) {
        try {
            JSONObject root = new JSONObject();
            root.put("app", "NOVA AI");
            root.put("version", 2);
            root.put(MEMORIES, list(ctx, MEMORIES));
            root.put(NOTES, list(ctx, NOTES));
            root.put(TASKS, list(ctx, TASKS));
            root.put(REMINDERS, list(ctx, REMINDERS));
            root.put(CHAT, list(ctx, CHAT));
            root.put(ROUTINES, list(ctx, ROUTINES));
            root.put(EXPENSES, list(ctx, EXPENSES));
            root.put(POST_DRAFTS, list(ctx, POST_DRAFTS));
            root.put(BIG_TASKS, list(ctx, BIG_TASKS));
            root.put(LISTS, list(ctx, LISTS));
            SharedPreferences sp = ctx.getSharedPreferences(SettingsActivity.PREFS, Context.MODE_PRIVATE);
            JSONObject settings = new JSONObject();
            settings.put(SettingsActivity.KEY_USER_NAME, sp.getString(SettingsActivity.KEY_USER_NAME, ""));
            settings.put(SettingsActivity.KEY_MODEL, sp.getString(SettingsActivity.KEY_MODEL, SettingsActivity.DEFAULT_MODEL));
            settings.put(SettingsActivity.KEY_PERSONALITY, sp.getString(SettingsActivity.KEY_PERSONALITY, "friend"));
            settings.put(SettingsActivity.KEY_ENGINE, sp.getString(SettingsActivity.KEY_ENGINE, "auto"));
            settings.put(SettingsActivity.KEY_PITCH, sp.getInt(SettingsActivity.KEY_PITCH, SettingsActivity.DEFAULT_PITCH));
            settings.put(SettingsActivity.KEY_CONVO, SettingsActivity.continuousVoice(ctx));
            settings.put(SettingsActivity.KEY_CONTINUOUS, SettingsActivity.continuousVoice(ctx));
            settings.put(SettingsActivity.KEY_WAKE, sp.getBoolean(SettingsActivity.KEY_WAKE, false));
            settings.put(SettingsActivity.KEY_BG_LISTEN, sp.getBoolean(SettingsActivity.KEY_BG_LISTEN, false));
            settings.put(SettingsActivity.KEY_FLOATING, sp.getBoolean(SettingsActivity.KEY_FLOATING, false));
            settings.put(SettingsActivity.KEY_FLOAT_STYLE, sp.getString(SettingsActivity.KEY_FLOAT_STYLE, "bubble"));
            settings.put(SettingsActivity.KEY_READ_ALOUD, sp.getBoolean(SettingsActivity.KEY_READ_ALOUD, true));
            settings.put(SettingsActivity.KEY_PRAYER_REMIND, sp.getBoolean(SettingsActivity.KEY_PRAYER_REMIND, false));
            settings.put(SettingsActivity.KEY_NOTIF_READER, sp.getBoolean(SettingsActivity.KEY_NOTIF_READER, false));
            root.put("settings", settings);
            return root.toString(2);
        } catch (Exception e) {
            return "{}";
        }
    }

    /** Returns true on success. API keys in the file (if any) are ignored. */
    public static boolean importJson(Context ctx, String json) {
        try {
            JSONObject root = new JSONObject(json);
            String[] keys = {MEMORIES, NOTES, TASKS, REMINDERS, CHAT, ROUTINES, EXPENSES, POST_DRAFTS, BIG_TASKS, LISTS};
            for (String k : keys) {
                JSONArray arr = root.optJSONArray(k);
                if (arr != null) save(ctx, k, arr);
            }
            JSONObject s = root.optJSONObject("settings");
            if (s != null) {
                SharedPreferences.Editor ed = ctx.getSharedPreferences(
                        SettingsActivity.PREFS, Context.MODE_PRIVATE).edit();
                if (s.has(SettingsActivity.KEY_USER_NAME))
                    ed.putString(SettingsActivity.KEY_USER_NAME, s.optString(SettingsActivity.KEY_USER_NAME));
                if (s.has(SettingsActivity.KEY_MODEL)) {
                    String impModel = s.optString(SettingsActivity.KEY_MODEL);
                    ed.putString(SettingsActivity.KEY_MODEL, impModel.startsWith("gemini-2.0")
                            ? SettingsActivity.DEFAULT_MODEL : impModel);
                }
                if (s.has(SettingsActivity.KEY_PERSONALITY))
                    ed.putString(SettingsActivity.KEY_PERSONALITY, s.optString(SettingsActivity.KEY_PERSONALITY));
                if (s.has(SettingsActivity.KEY_ENGINE))
                    ed.putString(SettingsActivity.KEY_ENGINE, s.optString(SettingsActivity.KEY_ENGINE));
                if (s.has(SettingsActivity.KEY_PITCH))
                    ed.putInt(SettingsActivity.KEY_PITCH, s.optInt(SettingsActivity.KEY_PITCH, SettingsActivity.DEFAULT_PITCH));
                if (s.has(SettingsActivity.KEY_CONVO))
                    ed.putBoolean(SettingsActivity.KEY_CONVO, s.optBoolean(SettingsActivity.KEY_CONVO));
                if (s.has(SettingsActivity.KEY_CONTINUOUS))
                    ed.putBoolean(SettingsActivity.KEY_CONTINUOUS, s.optBoolean(SettingsActivity.KEY_CONTINUOUS));
                if (s.has(SettingsActivity.KEY_WAKE))
                    ed.putBoolean(SettingsActivity.KEY_WAKE, s.optBoolean(SettingsActivity.KEY_WAKE));
                if (s.has(SettingsActivity.KEY_BG_LISTEN))
                    ed.putBoolean(SettingsActivity.KEY_BG_LISTEN, s.optBoolean(SettingsActivity.KEY_BG_LISTEN));
                if (s.has(SettingsActivity.KEY_FLOATING))
                    ed.putBoolean(SettingsActivity.KEY_FLOATING, s.optBoolean(SettingsActivity.KEY_FLOATING));
                if (s.has(SettingsActivity.KEY_FLOAT_STYLE))
                    ed.putString(SettingsActivity.KEY_FLOAT_STYLE, s.optString(SettingsActivity.KEY_FLOAT_STYLE, "bubble"));
                if (s.has(SettingsActivity.KEY_READ_ALOUD))
                    ed.putBoolean(SettingsActivity.KEY_READ_ALOUD, s.optBoolean(SettingsActivity.KEY_READ_ALOUD, true));
                if (s.has(SettingsActivity.KEY_PRAYER_REMIND))
                    ed.putBoolean(SettingsActivity.KEY_PRAYER_REMIND, s.optBoolean(SettingsActivity.KEY_PRAYER_REMIND, false));
                if (s.has(SettingsActivity.KEY_NOTIF_READER))
                    ed.putBoolean(SettingsActivity.KEY_NOTIF_READER, s.optBoolean(SettingsActivity.KEY_NOTIF_READER, false));
                ed.apply();
            }
            Reminders.rescheduleAll(ctx);
            Routines.rescheduleAll(ctx);
            PrayerTimes.reschedule(ctx);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
