package com.nova.ai;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * v4.6 command-sequence routines, separate from time-based Routines.
 * Example: routine বানাও সকাল: আবহাওয়া বলো; টর্চ জ্বালাও
 * Each step goes through the normal router. If a step opens a
 * confirmation/dictation pending state, execution waits for Md; it
 * never answers for him. Bare থামো cancels via stop().
 */
public class CommandRoutines {
    public interface Router { boolean route(String command, AppControl.Reply reply); }
    public interface PendingCheck { boolean hasPending(); }

    public static final int MAX_STEPS = 10;
    private static volatile boolean running = false;
    private static volatile boolean cancelled = false;
    private static String runningName = "";
    private static long pendingDeleteId = 0;
    private static long pendingDeleteAt = 0;

    public static boolean isRunning() { return running; }
    public static void stop() {
        if (running) cancelled = true;
    }
    public static boolean hasPending() { return pendingDeleteId != 0; }
    public static void cancelPending() { pendingDeleteId = 0; }

    public static JSONArray list(Context ctx) {
        return Store.list(ctx, Store.COMMAND_ROUTINES);
    }

    public static JSONObject findByName(Context ctx, String name) {
        String want = VoiceSafety.normalize(name);
        JSONArray arr = list(ctx);
        JSONObject partial = null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String n = VoiceSafety.normalize(o.optString("name"));
            if (n.equals(want)) return o;
            if (!want.isEmpty() && (n.contains(want) || want.contains(n))) partial = o;
        }
        return partial;
    }

    public static List<String> parseSteps(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        String normalized = text.replace(" তারপর ", ";")
                .replace(" এরপর ", ";")
                .replace(" then ", ";")
                .replace("\n", ";");
        for (String part : normalized.split(";")) {
            String step = part.trim().replaceFirst("^[0-9০-৯]+[.)]\\s*", "").trim();
            if (step.isEmpty()) continue;
            String low = step.toLowerCase(Locale.ROOT);
            // No recursive routines and no recording inside a sequence.
            if (low.contains("routine চালাও") || low.contains("রুটিন চালাও")
                    || low.contains("voice note রাখো")
                    || low.contains("ভয়েস নোট রাখো")) continue;
            if (step.length() > 300) step = step.substring(0, 300);
            out.add(step);
            if (out.size() >= MAX_STEPS) break;
        }
        return out;
    }

    public static JSONObject create(Context ctx, String name, List<String> steps) {
        if (name == null || name.trim().isEmpty() || steps == null || steps.isEmpty()) return null;
        JSONArray arr = list(ctx);
        String cleanName = name.trim();
        if (cleanName.length() > 80) cleanName = cleanName.substring(0, 80);
        JSONObject item = null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && VoiceSafety.normalize(o.optString("name"))
                    .equals(VoiceSafety.normalize(cleanName))) {
                item = o;
                break;
            }
        }
        try {
            if (item == null) {
                item = new JSONObject();
                item.put("id", Store.newId());
                item.put("ts", System.currentTimeMillis());
                arr.put(item);
            }
            item.put("name", cleanName);
            item.put("text", cleanName);
            JSONArray clean = new JSONArray();
            StringBuilder joined = new StringBuilder();
            for (String st : steps) { if (joined.length() > 0) joined.append(';'); joined.append(st); }
            for (String s : parseSteps(joined.toString())) clean.put(s);
            if (clean.length() == 0) return null;
            item.put("steps", clean);
            item.put("done", false);
            item.put("when", 0);
        } catch (Exception e) {
            return null;
        }
        Store.save(ctx, Store.COMMAND_ROUTINES, arr);
        return item;
    }

    public static boolean deleteById(Context ctx, long id) {
        if (findByName(ctx, "") == null && id == 0) return false;
        int before = list(ctx).length();
        Store.removeById(ctx, Store.COMMAND_ROUTINES, id);
        return list(ctx).length() < before;
    }

    public static String listText(Context ctx) {
        JSONArray arr = list(ctx);
        if (arr.length() == 0) {
            return "কোনো command routine নেই। বানাতে বলো: routine বানাও সকাল: আবহাওয়া বলো; টর্চ জ্বালাও";
        }
        StringBuilder sb = new StringBuilder("🔁 Command routines:\n");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            JSONArray steps = o.optJSONArray("steps");
            sb.append(i + 1).append(". ").append(o.optString("name"))
                    .append(" — ").append(steps == null ? 0 : steps.length())
                    .append("টা কাজ\n");
        }
        sb.append("চালাতে বলো: routine চালাও সকাল");
        return sb.toString().trim();
    }

    private static boolean any(String s, String... words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    private static String after(String raw, String marker) {
        int i = raw.toLowerCase(Locale.ROOT).indexOf(marker);
        return i < 0 ? "" : raw.substring(i + marker.length()).trim();
    }

    private static String cleanName(String s) {
        return s == null ? "" : s.replaceAll("^[:\\-–—\\s]+", "")
                .replaceAll("(routine|রুটিন|চালাও|মুছো|মুছে দাও|delete)$", "")
                .trim();
    }

    public static boolean handle(Context ctx, String raw,
                                 AppControl.Reply reply,
                                 Router router, PendingCheck pending) {
        String cmd = raw == null ? "" : raw.toLowerCase(Locale.ROOT).trim();
        if (pendingDeleteId != 0) {
            if (System.currentTimeMillis() - pendingDeleteAt > 120000) {
                pendingDeleteId = 0;
            } else {
                if (VoiceSafety.isNo(raw) || VoiceSafety.isStopPhrase(raw)) {
                    pendingDeleteId = 0;
                    reply.reply("বাতিল করলাম, routine মুছিনি।");
                    return true;
                }
                if (VoiceSafety.isYes(raw)) {
                    long id = pendingDeleteId;
                    pendingDeleteId = 0;
                    reply.reply(deleteById(ctx, id)
                            ? "Routine মুছে দিলাম।" : "Routine-টা পেলাম না।");
                    return true;
                }
                reply.reply("Routine মুছব কিনা বুঝলাম না। হ্যাঁ বললে মুছব, না বললে বাতিল।");
                return true;
            }
        }
        boolean mentions = any(cmd, "routine", "রুটিন");
        if (!mentions) return false;
        // Time-based routine phrasing belongs to old Routines/Hub.
        if (any(cmd, "প্রতিদিন", "সকাল ৭", "daily") && !cmd.contains(":")) return false;

        if (any(cmd, "বানাও", "তৈরি", "create", "যোগ করো")) {
            String rest = after(raw, "বানাও");
            if (rest.isEmpty()) rest = after(raw, "তৈরি করো");
            if (rest.isEmpty()) rest = after(raw, "create");
            if (rest.isEmpty()) rest = after(raw, "যোগ করো");
            int colon = rest.indexOf(':');
            if (colon <= 0) {
                reply.reply("Routine এভাবে বলো: routine বানাও সকাল: আবহাওয়া বলো; টর্চ জ্বালাও");
                return true;
            }
            String name = cleanName(rest.substring(0, colon));
            List<String> steps = parseSteps(rest.substring(colon + 1));
            JSONObject made = create(ctx, name, steps);
            reply.reply(made == null
                    ? "দুঃখিত, routine বানাতে পারলাম না। নাম আর অন্তত একটা কাজ বলো।"
                    : "🔁 Routine বানালাম: " + name + " — " + steps.size()
                            + "টা কাজ। চালাতে বলো: routine চালাও " + name);
            return true;
        }
        if (any(cmd, "মুছ", "delete")) {
            String name = cleanName(after(raw, "মুছো"));
            if (name.isEmpty()) name = cleanName(after(raw, "মুছে দাও"));
            if (name.isEmpty()) name = cleanName(after(raw, "delete"));
            JSONObject o = findByName(ctx, name);
            if (o == null) { reply.reply("ওই নামে routine পেলাম না। " + listText(ctx)); return true; }
            pendingDeleteId = o.optLong("id");
            pendingDeleteAt = System.currentTimeMillis();
            reply.reply("'" + o.optString("name") + "' routine মুছে দেব? হ্যাঁ বললে মুছব, না বললে বাতিল।");
            return true;
        }
        if (any(cmd, "চালাও", "run", "শুরু করো")) {
            String name = cleanName(after(raw, "চালাও"));
            if (name.isEmpty()) name = cleanName(after(raw, "run"));
            if (name.isEmpty()) {
                // "সকাল routine চালাও"
                name = cleanName(raw.replaceAll("(?i)routine|রুটিন|চালাও", " ").trim());
            }
            JSONObject o = findByName(ctx, name);
            if (o == null) { reply.reply("ওই নামে routine পেলাম না। " + listText(ctx)); return true; }
            run(ctx, o, reply, router, pending);
            return true;
        }
        if (any(cmd, "লিস্ট", "list", "কী কী", "কি কি", "আছে", "দেখাও", "বলো")) {
            reply.reply(listText(ctx));
            return true;
        }
        reply.reply(listText(ctx));
        return true;
    }

    public static boolean run(Context ctx, JSONObject routine,
                              AppControl.Reply reply,
                              Router router, PendingCheck pending) {
        if (running) {
            reply.reply("একটা routine এখন চলছে: " + runningName + "। থামাতে বলো: থামো");
            return false;
        }
        JSONArray arr = routine == null ? null : routine.optJSONArray("steps");
        if (arr == null || arr.length() == 0) {
            reply.reply("Routine-এ কোনো কাজ নেই।");
            return false;
        }
        List<String> steps = new ArrayList<>();
        for (int i = 0; i < arr.length() && steps.size() < MAX_STEPS; i++) {
            String s = arr.optString(i, "").trim();
            if (!s.isEmpty()) steps.add(s);
        }
        running = true;
        cancelled = false;
        runningName = routine.optString("name");
        reply.reply("🔁 Routine চালু করলাম: " + runningName + " — "
                + steps.size() + "টা কাজ। থামাতে বলো: থামো");
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            try {
                for (int i = 0; i < steps.size(); i++) {
                    if (cancelled) break;
                    final String step = steps.get(i);
                    final boolean[] routed = {false};
                    main.post(() -> routed[0] = router.route(step, reply));
                    Thread.sleep(1000);
                    long waitStart = System.currentTimeMillis();
                    while (!cancelled && pending != null && pending.hasPending()
                            && System.currentTimeMillis() - waitStart < 180000) {
                        Thread.sleep(700);
                    }
                    if (pending != null && pending.hasPending()
                            && System.currentTimeMillis() - waitStart >= 180000) {
                        main.post(() -> reply.reply("Routine থামালাম — একটা অনুমতির উত্তর অনেকক্ষণ পাইনি।"));
                        cancelled = true;
                        break;
                    }
                    Thread.sleep(500);
                }
                if (!cancelled) {
                    main.post(() -> reply.reply("✅ Routine শেষ: " + runningName));
                } else {
                    main.post(() -> reply.reply("🛑 Routine থামালাম: " + runningName));
                }
            } catch (InterruptedException ignored) {
                main.post(() -> reply.reply("🛑 Routine থামালাম: " + runningName));
            } finally {
                running = false;
                cancelled = false;
                runningName = "";
            }
        }).start();
        return true;
    }
}
