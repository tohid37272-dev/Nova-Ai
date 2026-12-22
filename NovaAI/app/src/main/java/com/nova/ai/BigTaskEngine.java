package com.nova.ai;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.speech.tts.TextToSpeech;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * NOVA AI v3.9 — "বড় কাজ" (Big Task) agent engine.
 *
 * Md gives one big goal; Gemini breaks it into up to 30 steps using the
 * tools below, then NOVA executes step by step, feeding each result into
 * the next step. If a step fails it re-plans (max 2 re-plans). Runs in a
 * foreground service so it survives switching apps, speaks progress, and
 * can be paused / resumed / cancelled ("থামো").
 *
 * Safety: send / post / install / delete / pay always needs Md's yes
 * first. Banking apps and password fields are refused (accessibility
 * layer). Hard limits: 30 steps, 10 minutes. Every action is logged.
 */
public class BigTaskEngine {

    public interface Listener { void onUpdate(); }

    public static final int MAX_STEPS = 30;
    public static final long MAX_MS = 10 * 60 * 1000L;

    private static volatile boolean running = false;
    private static volatile boolean paused = false;
    private static volatile boolean cancelled = false;
    private static volatile boolean waitingConfirm = false;
    private static volatile boolean waitingAnswer = false;
    private static volatile Boolean confirmAnswer = null;
    private static volatile String answerText = null;

    private static String goal = "";
    private static String status = "কোনো বড় কাজ চলছে না";
    private static String result = "";
    private static String pendingQuestion = "";
    private static int stepIndex = 0;
    private static int totalSteps = 0;
    private static long startedAt = 0;

    private static final List<String> planLines = new ArrayList<>();
    private static final List<String> logLines = new ArrayList<>();
    private static Listener listener;
    private static Context appCtx;
    private static TextToSpeech tts;
    private static volatile boolean ttsReady = false;

    // ---------------- public state ----------------
    public static boolean isRunning() { return running; }
    public static boolean isBusy() { return running; }
    public static boolean isPaused() { return paused; }
    public static boolean isWaitingConfirm() { return waitingConfirm; }
    public static boolean isWaitingAnswer() { return waitingAnswer; }
    public static String goal() { return goal; }
    public static String status() { return status; }
    public static String result() { return result; }
    public static String pendingQuestion() { return pendingQuestion; }
    public static int stepIndex() { return stepIndex; }
    public static int totalSteps() { return totalSteps; }

    public static List<String> planLines() {
        synchronized (planLines) { return new ArrayList<>(planLines); }
    }

    public static List<String> logLines() {
        synchronized (logLines) { return new ArrayList<>(logLines); }
    }

    public static void setListener(Listener l) { listener = l; }

    public static String statusText() {
        if (!running) {
            if (!result.isEmpty()) return "শেষ বড় কাজের ফল:\n" + result;
            return "এখন কোনো বড় কাজ চলছে না। বলো: বড় কাজ: ...";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("🎯 বড় কাজ চলছে: ").append(goal).append("\n");
        sb.append("ধাপ ").append(Math.min(stepIndex + 1, Math.max(totalSteps, 1)))
                .append("/").append(totalSteps).append(" — ").append(status);
        if (paused) sb.append("\n⏸ থামানো আছে (pause)");
        if (waitingConfirm || waitingAnswer) {
            sb.append("\n❓ ").append(pendingQuestion);
        }
        return sb.toString();
    }

    // ---------------- control ----------------
    public static synchronized boolean start(Context ctx, String bigGoal) {
        if (running) return false;
        if (bigGoal == null || bigGoal.trim().isEmpty()) return false;
        appCtx = ctx.getApplicationContext();
        goal = bigGoal.trim();
        result = "";
        pendingQuestion = "";
        paused = false;
        cancelled = false;
        waitingConfirm = false;
        waitingAnswer = false;
        confirmAnswer = null;
        answerText = null;
        stepIndex = 0;
        totalSteps = 0;
        startedAt = System.currentTimeMillis();
        synchronized (planLines) { planLines.clear(); }
        synchronized (logLines) { logLines.clear(); }
        running = true;
        setStatus("পরিকল্পনা বানাচ্ছি...");
        log("🎯 বড় কাজ শুরু: " + goal);
        BigTaskService.start(appCtx);
        speak("বড় কাজ শুরু করলাম। পরিকল্পনা বানাচ্ছি।");
        new Thread(new Runnable() {
            @Override public void run() { runLoop(); }
        }).start();
        return true;
    }

    public static void pause() {
        if (running) { paused = true; log("⏸ Pause করা হলো"); notifyUi(); }
    }

    public static void resume() {
        if (running) { paused = false; log("▶ আবার শুরু"); notifyUi(); }
    }

    public static void cancel() {
        if (!running) return;
        cancelled = true;
        paused = false;
        waitingConfirm = false;
        waitingAnswer = false;
        NovaAccessibilityService.cancelTask();
        log("🛑 থামানো হলো");
        notifyUi();
    }

    public static void confirm(boolean yes) {
        confirmAnswer = yes;
    }

    public static void provideAnswer(String text) {
        answerText = text == null ? "" : text.trim();
    }

    // ---------------- main loop ----------------
    private static void runLoop() {
        String finalReport;
        try {
            List<JSONObject> steps = plan(goal, "", "");
            if (steps.isEmpty()) steps = fallbackPlan(goal);
            if (steps.size() > MAX_STEPS) steps = steps.subList(0, MAX_STEPS);
            totalSteps = steps.size();
            synchronized (planLines) {
                planLines.clear();
                for (int i = 0; i < steps.size(); i++) {
                    JSONObject s = steps.get(i);
                    planLines.add((i + 1) + ". " + describe(s));
                }
            }
            log("📋 পরিকল্পনা তৈরি: " + totalSteps + " ধাপ");
            speak("পরিকল্পনা তৈরি, " + totalSteps + " ধাপে কাজটা করছি।");
            notifyUi();

            StringBuilder memory = new StringBuilder();
            String last = "";
            int replans = 0;
            int i = 0;
            while (i < steps.size()) {
                if (cancelled) throw new CancelledException();
                if (System.currentTimeMillis() - startedAt > MAX_MS) {
                    throw new Exception("সময় শেষ (১০ মিনিটের সীমা)। "
                            + "এ পর্যন্ত যা হয়েছে log-এ আছে।");
                }
                waitWhilePaused();
                if (cancelled) throw new CancelledException();
                stepIndex = i;
                JSONObject step = steps.get(i);
                String tool = step.optString("tool", "").trim();
                setStatus("ধাপ " + (i + 1) + "/" + steps.size() + ": " + describe(step));
                log("▶ ধাপ " + (i + 1) + "/" + steps.size() + ": " + describe(step));
                speak("ধাপ " + (i + 1) + ", " + steps.size() + " ধাপের মধ্যে চলছে।");
                BigTaskService.update(appCtx, "🎯 বড় কাজ চলছে",
                        "ধাপ " + (i + 1) + "/" + steps.size() + " — " + describe(step));
                notifyUi();
                try {
                    last = execute(step, memory.toString(), last);
                    if (last == null) last = "";
                    memory.append("\n[ধাপ ").append(i + 1).append(" ")
                            .append(tool).append("] ").append(trim(last, 2500));
                    if (memory.length() > 16000) {
                        memory.delete(0, memory.length() - 16000);
                    }
                    log("✅ ধাপ " + (i + 1) + " শেষ: " + trim(last, 300));
                    i++;
                } catch (CancelledException ce) {
                    throw ce;
                } catch (Exception e) {
                    String err = e.getMessage() == null ? "অজানা সমস্যা" : e.getMessage();
                    log("⚠ ধাপ " + (i + 1) + " আটকালো: " + err);
                    // One plain retry for network-ish tools.
                    if (isRetryable(tool)) {
                        try {
                            sleep(1500);
                            last = execute(step, memory.toString(), last);
                            if (last == null) last = "";
                            memory.append("\n[ধাপ ").append(i + 1).append(" ")
                                    .append(tool).append("] ").append(trim(last, 2500));
                            log("✅ আবার চেষ্টায় ধাপ " + (i + 1) + " শেষ");
                            i++;
                            continue;
                        } catch (CancelledException ce) {
                            throw ce;
                        } catch (Exception ignored) { }
                    }
                    if (replans < 2 && hasKey()) {
                        replans++;
                        log("🔄 নতুন করে পরিকল্পনা করছি (" + replans + "/2)...");
                        List<JSONObject> revised = plan(goal,
                                "Already done results:\n" + memory
                                        + "\nFailed step: " + describe(step)
                                        + "\nError: " + err
                                        + "\nPlan ONLY the remaining work, "
                                        + "avoid repeating finished steps.",
                                "");
                        if (!revised.isEmpty()) {
                            List<JSONObject> merged = new ArrayList<>();
                            for (int k = 0; k < i; k++) merged.add(steps.get(k));
                            merged.addAll(revised);
                            if (merged.size() > MAX_STEPS) {
                                merged = merged.subList(0, MAX_STEPS);
                            }
                            steps = merged;
                            totalSteps = steps.size();
                            synchronized (planLines) {
                                planLines.clear();
                                for (int k = 0; k < steps.size(); k++) {
                                    planLines.add((k + 1) + ". "
                                            + describe(steps.get(k)));
                                }
                            }
                            notifyUi();
                            continue;
                        }
                    }
                    // Skip a failed non-critical step and keep going.
                    memory.append("\n[ধাপ ").append(i + 1).append(" ")
                            .append(tool).append(" ব্যর্থ] ").append(err);
                    log("⏭ ধাপ " + (i + 1) + " বাদ দিয়ে এগোচ্ছি");
                    i++;
                }
                notifyUi();
            }
            finalReport = buildFinalReport(memory.toString(), last);
        } catch (CancelledException ce) {
            finalReport = "🛑 বড় কাজটা থামিয়ে দিলাম: " + goal;
            log(finalReport);
        } catch (Exception e) {
            finalReport = "দুঃখিত, বড় কাজটা শেষ করতে পারিনি: "
                    + (e.getMessage() == null ? "অজানা সমস্যা" : e.getMessage());
            log("❌ " + finalReport);
        }
        result = finalReport;
        setStatus("শেষ");
        saveHistory(finalReport);
        running = false;
        paused = false;
        waitingConfirm = false;
        waitingAnswer = false;
        BigTaskService.stop(appCtx);
        speak(trim(finalReport, 400));
        notifyUi();
    }

    private static class CancelledException extends Exception { }

    private static boolean isRetryable(String tool) {
        return "web_search".equals(tool) || "fetch_page".equals(tool)
                || "gemini_write".equals(tool) || "read_screen".equals(tool)
                || "wait".equals(tool);
    }

    private static void waitWhilePaused() throws CancelledException {
        while (paused && !cancelled) {
            if (System.currentTimeMillis() - startedAt > MAX_MS) {
                throw new CancelledException();
            }
            sleep(400);
        }
        if (cancelled) throw new CancelledException();
    }

    private static String buildFinalReport(String memory, String last) {
        if (hasKey()) {
            try {
                String out = GeminiClient.ask(appCtx, geminiKey(),
                        SettingsActivity.resolveModel(appCtx),
                        "You are NOVA reporting a finished big task to Md "
                                + "in Bengali. Short clear report: what was "
                                + "done, where results are saved (note/file/"
                                + "draft names if mentioned), anything failed. "
                                + "No markdown asterisks.",
                        "Goal: " + goal + "\nStep results:\n" + trim(memory, 9000));
                if (out != null && !out.trim().isEmpty()) {
                    return "🎯 বড় কাজ শেষ!\n" + out.trim();
                }
            } catch (Exception ignored) { }
        }
        String body = last == null || last.trim().isEmpty()
                ? trim(memory, 1500) : trim(last, 1500);
        return "🎯 বড় কাজ শেষ!\n" + body;
    }

    private static void saveHistory(String report) {
        try {
            JSONObject item = Store.add(appCtx, Store.BIG_TASKS,
                    goal + "\n—\n" + report, 0);
            Store.setDone(appCtx, Store.BIG_TASKS,
                    Store.list(appCtx, Store.BIG_TASKS).length() - 1, true);
            if (item == null) return;
        } catch (Exception ignored) { }
    }

    // ---------------- planner ----------------
    private static boolean hasKey() { return !geminiKey().isEmpty(); }

    private static String geminiKey() {
        if (appCtx == null) return "";
        SharedPreferences sp = appCtx.getSharedPreferences(
                SettingsActivity.PREFS, Context.MODE_PRIVATE);
        return sp.getString(SettingsActivity.KEY_GEMINI, "").trim();
    }

    private static List<JSONObject> plan(String bigGoal, String extraContext,
                                         String unused) {
        List<JSONObject> out = new ArrayList<>();
        if (!hasKey()) return out;
        try {
            String today = new SimpleDateFormat("EEEE, dd MMMM yyyy",
                    Locale.US).format(new Date());
            String sys = "You are the planner of NOVA, a phone AI agent. "
                    + "Break the user's BIG goal into at most 30 concrete "
                    + "steps. Reply ONLY a JSON array. Each step: "
                    + "{\"tool\":\"...\",\"arg\":\"...\",\"arg2\":\"...\","
                    + "\"why\":\"short Bengali\"}. Tools:\n"
                    + "web_search(arg=query) search the web, returns titles+links+snippets\n"
                    + "fetch_page(arg=url) read a web page as text\n"
                    + "gemini_write(arg=instruction) think/write using all previous step results\n"
                    + "save_note(arg=title, arg2=content or empty=use last result)\n"
                    + "save_file(arg=filename.txt, arg2=content or empty=use last result)\n"
                    + "read_notes() read Md's saved notes\n"
                    + "make_post(arg=topic, arg2=YouTube|Facebook) create title/description/tags draft\n"
                    + "open_app(arg=app name English)\n"
                    + "tap_text(arg=exact visible text)\n"
                    + "type_text(arg=text) type into current field WITHOUT pressing enter\n"
                    + "scroll(arg=down|up)\n"
                    + "read_screen() read visible texts of current app\n"
                    + "wait(arg=milliseconds)\n"
                    + "ask_user(arg=question in Bengali) pause and ask Md\n"
                    + "confirm(arg=what will happen) ask Md yes/no before risky action\n"
                    + "expense_add(arg='খরচ ৫০০ বাজার')\n"
                    + "reminder_add(arg=reminder text, arg2=minutes from now)\n"
                    + "image_create(arg=image prompt English)\n"
                    + "speak(arg=text to say aloud)\n"
                    + "Rules: research goals: web_search first, fetch 1-3 "
                    + "good pages, gemini_write a Bengali summary/note, "
                    + "save_note and/or save_file, make_post if YouTube/"
                    + "Facebook mentioned, speak a short finish line. "
                    + "News goals: web_search today's news, gemini_write "
                    + "briefing, save_note, speak summary. App goals: "
                    + "open_app, wait, tap_text/type_text, read_screen to "
                    + "collect results, gemini_write answer, speak it. "
                    + "NEVER plan payments, passwords, banking, deleting, "
                    + "installing or sending/posting without a confirm "
                    + "step right before it. Today is " + today + ". "
                    + extraContext;
            String reply = GeminiClient.ask(appCtx, geminiKey(),
                    SettingsActivity.resolveModel(appCtx), sys,
                    "Big goal: " + bigGoal);
            int a = reply.indexOf('[');
            int b = reply.lastIndexOf(']');
            if (a < 0 || b <= a) return out;
            JSONArray arr = new JSONArray(reply.substring(a, b + 1));
            for (int i = 0; i < arr.length() && out.size() < MAX_STEPS; i++) {
                JSONObject s = arr.optJSONObject(i);
                if (s != null && !s.optString("tool", "").trim().isEmpty()) {
                    out.add(s);
                }
            }
        } catch (Exception e) {
            log("পরিকল্পনায় সমস্যা: " + e.getMessage());
        }
        return out;
    }

    /** No Gemini key / planner failed: still do useful work. */
    private static List<JSONObject> fallbackPlan(String bigGoal) {
        List<JSONObject> steps = new ArrayList<>();
        String g = bigGoal.toLowerCase(Locale.ROOT);
        try {
            if (g.contains("নোট") && (g.contains("গুছিয়ে") || g.contains("summary")
                    || g.contains("সারাংশ"))) {
                steps.add(step("read_notes", "", "", "সব নোট পড়ছি"));
                steps.add(step("gemini_write",
                        "আমার সব নোট গুছিয়ে বাংলায় একটা পরিষ্কার summary বানাও",
                        "", "Summary লিখছি"));
                steps.add(step("save_file", "notes-summary.txt", "",
                        "Summary file সেভ করছি"));
                steps.add(step("speak", "নোটের summary file বানিয়ে দিলাম", "",
                        "জানিয়ে দিচ্ছি"));
            } else if (g.contains("খবর") || g.contains("news")
                    || g.contains("ব্রিফিং")) {
                steps.add(step("web_search", "আজকের বাংলাদেশের প্রধান খবর",
                        "", "আজকের খবর খুঁজছি"));
                steps.add(step("gemini_write",
                        "খবরগুলো দিয়ে বাংলায় আজকের ব্রিফিং বানাও", "",
                        "ব্রিফিং লিখছি"));
                steps.add(step("save_note", "আজকের ব্রিফিং", "",
                        "ব্রিফিং নোটে সেভ করছি"));
                steps.add(step("speak", "", "", "ব্রিফিং শোনাচ্ছি"));
            } else if ((g.contains("youtube") || g.contains("ইউটিউব"))
                    && (g.contains("search") || g.contains("সার্চ"))) {
                steps.add(step("open_app", "YouTube", "", "YouTube খুলছি"));
                steps.add(step("wait", "3000", "", "অপেক্ষা করছি"));
                steps.add(step("tap_text", "Search", "", "Search-এ চাপ দিচ্ছি"));
                steps.add(step("wait", "1500", "", "অপেক্ষা করছি"));
                steps.add(step("type_text", bigGoal, "", "Search লিখছি"));
                steps.add(step("wait", "3000", "", "ফল আসার অপেক্ষা"));
                steps.add(step("read_screen", "", "", "ভিডিওর নাম পড়ছি"));
                steps.add(step("gemini_write",
                        "স্ক্রিন থেকে প্রথম ৩টা ভিডিওর নাম বাংলায় বলো", "",
                        "নাম গুছিয়ে বলছি"));
                steps.add(step("speak", "", "", "নাম শোনাচ্ছি"));
            } else {
                steps.add(step("web_search", bigGoal, "", "তথ্য খুঁজছি"));
                steps.add(step("gemini_write",
                        "খুঁজে পাওয়া তথ্য দিয়ে বাংলায় বিস্তারিত নোট লেখো: "
                                + bigGoal, "", "নোট লিখছি"));
                steps.add(step("save_note", trim(bigGoal, 60), "",
                        "নোট সেভ করছি"));
                if (g.contains("youtube") || g.contains("ইউটিউব")
                        || g.contains("title") || g.contains("টাইটেল")) {
                    steps.add(step("make_post", bigGoal, "YouTube",
                            "Title/description/tags বানাচ্ছি"));
                }
                steps.add(step("speak", "বড় কাজটা শেষ করলাম, নোটে সেভ আছে",
                        "", "জানিয়ে দিচ্ছি"));
            }
        } catch (Exception ignored) { }
        return steps;
    }

    private static JSONObject step(String tool, String arg, String arg2,
                                   String why) throws Exception {
        JSONObject o = new JSONObject();
        o.put("tool", tool);
        o.put("arg", arg);
        o.put("arg2", arg2);
        o.put("why", why);
        return o;
    }

    private static String describe(JSONObject s) {
        String why = s.optString("why", "").trim();
        if (!why.isEmpty()) return why;
        return s.optString("tool", "") + " " + trim(s.optString("arg", ""), 60);
    }

    // ---------------- tools ----------------
    private static String execute(JSONObject s, String memory, String last)
            throws Exception {
        String tool = s.optString("tool", "").trim().toLowerCase(Locale.ROOT);
        if (tool.equals("search") || tool.equals("websearch")) tool = "web_search";
        if (tool.equals("fetch") || tool.equals("read_page")) tool = "fetch_page";
        if (tool.equals("think") || tool.equals("write")
                || tool.equals("gemini_think")) tool = "gemini_write";
        if (tool.equals("note")) tool = "save_note";
        if (tool.equals("file")) tool = "save_file";
        if (tool.equals("post")) tool = "make_post";
        if (tool.equals("open")) tool = "open_app";
        if (tool.equals("click") || tool.equals("tap")) tool = "tap_text";
        if (tool.equals("type")) tool = "type_text";
        if (tool.equals("expense")) tool = "expense_add";
        if (tool.equals("reminder")) tool = "reminder_add";
        if (tool.equals("image")) tool = "image_create";
        String arg = s.optString("arg", "").trim();
        String arg2 = s.optString("arg2", "").trim();
        if (cancelled) throw new CancelledException();
        switch (tool) {
            case "web_search": return webSearch(arg);
            case "fetch_page": return fetchPage(arg);
            case "gemini_write": return geminiWrite(arg, memory);
            case "save_note": {
                String content = arg2.isEmpty() ? last : arg2;
                if (content == null || content.trim().isEmpty()) {
                    content = trim(memory, 4000);
                }
                String title = arg.isEmpty() ? trim(goal, 60) : arg;
                Store.add(appCtx, Store.NOTES, title + "\n" + content, 0);
                return "নোট সেভ হলো: " + title;
            }
            case "save_file": {
                String content = arg2.isEmpty() ? last : arg2;
                if (content == null || content.trim().isEmpty()) {
                    content = trim(memory, 8000);
                }
                String name = arg.isEmpty() ? "nova-big-task.txt" : arg;
                return saveFile(name, content);
            }
            case "read_notes": return readNotes();
            case "make_post": return makePost(arg, arg2, memory);
            case "open_app": {
                if (!AppControl.openAppFuzzy(appCtx, arg, null)) {
                    throw new Exception("\"" + arg + "\" অ্যাপটা ফোনে পেলাম না");
                }
                sleep(2500);
                return arg + " খুললাম";
            }
            case "tap_text": return tapText(arg);
            case "type_text": {
                NovaAccessibilityService svc = needAccessibility();
                String r = svc.typeText(arg);
                if (!"ok".equals(r)) throw new Exception(typeError(r));
                sleep(600);
                // No Enter: it can send/submit without confirmation.
                return "লিখলাম (Enter চাপিনি): " + arg;
            }
            case "scroll": {
                NovaAccessibilityService svc = needAccessibility();
                if (svc.isBankingApp()) {
                    throw new Exception("ব্যাংক/টাকার অ্যাপে কাজ করব না");
                }
                boolean ok = svc.scroll(!"up".equalsIgnoreCase(arg));
                sleep(900);
                return ok ? "স্ক্রল করলাম" : "স্ক্রল হলো না";
            }
            case "read_screen": {
                NovaAccessibilityService svc = needAccessibility();
                if (svc.isBankingApp()) {
                    throw new Exception("ব্যাংক/টাকার অ্যাপের স্ক্রিন পড়ব না");
                }
                List<String> texts = svc.readScreenTexts(60);
                if (texts.isEmpty()) throw new Exception("স্ক্রিনে লেখা পেলাম না");
                StringBuilder sb = new StringBuilder();
                for (String t : texts) sb.append(t).append("\n");
                return sb.toString().trim();
            }
            case "wait": {
                long ms = 1500;
                try { ms = Long.parseLong(Expenses.bnToEn(arg)); }
                catch (Exception ignored) { }
                sleep(Math.max(300, Math.min(ms, 15000)));
                return "অপেক্ষা শেষ";
            }
            case "ask_user": return askUser(arg);
            case "confirm": {
                boolean yes = askConfirm(arg.isEmpty()
                        ? "পরের কাজটা করব?" : arg);
                if (!yes) throw new Exception("Md অনুমতি দেয়নি, তাই করিনি");
                return "Md অনুমতি দিয়েছে";
            }
            case "expense_add": {
                JSONObject o = Expenses.parseAndAdd(appCtx, arg);
                if (o == null) throw new Exception("খরচের হিসাব বুঝতে পারিনি: " + arg);
                return "খরচ লিখলাম: " + Expenses.summary(appCtx);
            }
            case "reminder_add": return reminderAdd(arg, arg2);
            case "image_create": return imageCreate(arg);
            case "speak": {
                String text = arg.isEmpty() ? trim(last, 500) : arg;
                speak(text);
                return "বললাম: " + trim(text, 200);
            }
            default:
                throw new Exception("অজানা tool চালালাম না: " + tool);
        }
    }

    private static NovaAccessibilityService needAccessibility() throws Exception {
        NovaAccessibilityService svc = NovaAccessibilityService.get();
        if (svc == null || !NovaAccessibilityService.isEnabled(appCtx)) {
            throw new Exception("অ্যাপ কন্ট্রোল (Accessibility) চালু নেই — "
                    + "Menu → অ্যাপ কন্ট্রোল থেকে চালু করো");
        }
        NovaAccessibilityService.resetCancel();
        return svc;
    }

    private static String tapText(String target) throws Exception {
        NovaAccessibilityService svc = needAccessibility();
        if (svc.isBankingApp()) {
            throw new Exception("ব্যাংক/টাকার অ্যাপে কাজ করব না");
        }
        svc.waitForText(target, 5000);
        String r = svc.clickByText(target, false);
        if ("dangerous".equals(r)) {
            boolean yes = askConfirm("\"" + target + "\" বাটনে চাপ দেওয়া");
            if (!yes) throw new Exception("Md অনুমতি দেয়নি, চাপ দিইনি");
            r = svc.clickByText(target, true);
        }
        if (!"ok".equals(r)) {
            throw new Exception("\"" + target + "\" লেখাটা স্ক্রিনে পেলাম না");
        }
        sleep(1500);
        return "\"" + target + "\"-এ চাপ দিলাম";
    }

    private static String typeError(String r) {
        if ("banking".equals(r)) return "ব্যাংক/টাকার অ্যাপে লিখব না";
        if ("password".equals(r)) return "Password-এর ঘরে আমি লিখি না";
        return "লেখার জায়গা পেলাম না — আগে লেখার ঘরে চাপ দাও";
    }

    private static boolean askConfirm(String desc) throws CancelledException {
        pendingQuestion = "⚠ " + desc + " — করব? বলো হ্যাঁ / না, "
                + "বা বড় কাজ screen-এ বাটন চাপ দাও।";
        confirmAnswer = null;
        waitingConfirm = true;
        log("❓ অনুমতি চাইছি: " + desc);
        speak(desc + "। করব? হ্যাঁ বা না বলো।");
        notifyUi();
        while (confirmAnswer == null) {
            if (cancelled) {
                waitingConfirm = false;
                throw new CancelledException();
            }
            if (System.currentTimeMillis() - startedAt > MAX_MS) {
                waitingConfirm = false;
                return false;
            }
            sleep(400);
        }
        boolean yes = confirmAnswer;
        waitingConfirm = false;
        pendingQuestion = "";
        log(yes ? "✅ Md হ্যাঁ বলেছে" : "🚫 Md না বলেছে");
        notifyUi();
        return yes;
    }

    private static String askUser(String question) throws CancelledException {
        pendingQuestion = question.isEmpty() ? "কী করব বলো?" : question;
        answerText = null;
        waitingAnswer = true;
        log("❓ জিজ্ঞেস করছি: " + pendingQuestion);
        speak(pendingQuestion);
        notifyUi();
        while (answerText == null) {
            if (cancelled) {
                waitingAnswer = false;
                throw new CancelledException();
            }
            if (System.currentTimeMillis() - startedAt > MAX_MS) {
                waitingAnswer = false;
                return "(উত্তর পাইনি, নিজের মতো এগোচ্ছি)";
            }
            sleep(400);
        }
        String a = answerText;
        waitingAnswer = false;
        pendingQuestion = "";
        log("💬 Md বলল: " + a);
        notifyUi();
        return "Md-এর উত্তর: " + a;
    }

    // ---------------- web tools ----------------
    private static String httpGet(String urlText, int maxChars) throws Exception {
        URL url = new URL(urlText);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("GET");
        conn.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 "
                        + "(KHTML, like Gecko) Chrome/120 Mobile Safari/537.36");
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        int code = conn.getResponseCode();
        InputStream stream = code >= 200 && code < 400
                ? conn.getInputStream() : conn.getErrorStream();
        if (stream == null) throw new Exception("ওয়েবপেজ খুলল না (" + code + ")");
        BufferedReader br = new BufferedReader(
                new InputStreamReader(stream, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null && sb.length() < maxChars * 3) {
            sb.append(line).append("\n");
        }
        br.close();
        if (code >= 400) throw new Exception("ওয়েবপেজ error (" + code + ")");
        return sb.toString();
    }

    private static String webSearch(String query) throws Exception {
        if (query.isEmpty()) throw new Exception("কী খুঁজব বলা নেই");
        String html = httpGet("https://lite.duckduckgo.com/lite/?q="
                + URLEncoder.encode(query, "UTF-8"), 60000);
        StringBuilder out = new StringBuilder("Search: " + query + "\n");
        Pattern linkP = Pattern.compile(
                "<a[^>]+class='result-link'[^>]+href=\"([^\"]+)\"[^>]*>(.*?)</a>",
                Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
        Pattern snipP = Pattern.compile(
                "<td class='result-snippet'>(.*?)</td>",
                Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
        Matcher lm = linkP.matcher(html);
        Matcher sm = snipP.matcher(html);
        int n = 0;
        while (lm.find() && n < 8) {
            n++;
            String href = unescapeHtml(lm.group(1));
            int u = href.indexOf("uddg=");
            if (u >= 0) {
                String enc = href.substring(u + 5);
                int amp = enc.indexOf('&');
                if (amp >= 0) enc = enc.substring(0, amp);
                try { href = java.net.URLDecoder.decode(enc, "UTF-8"); }
                catch (Exception ignored) { }
            }
            out.append(n).append(". ").append(stripTags(lm.group(2)))
                    .append("\n").append(href).append("\n");
            if (sm.find()) {
                out.append(stripTags(sm.group(1))).append("\n");
            }
            out.append("\n");
        }
        if (n == 0) {
            // Fallback: plain text of the results page.
            String text = stripTags(html);
            if (text.length() < 80) {
                throw new Exception("Search-এ কিছু পেলাম না: " + query);
            }
            out.append(trim(text, 4000));
        }
        return out.toString().trim();
    }

    private static String fetchPage(String urlText) throws Exception {
        java.net.URL parsed;
        try { parsed = new java.net.URL(urlText); }
        catch (Exception e) { throw new Exception("ঠিক URL নেই"); }
        String host = parsed.getHost() == null ? "" : parsed.getHost().toLowerCase(Locale.ROOT);
        if (!("http".equals(parsed.getProtocol()) || "https".equals(parsed.getProtocol()))
                || host.isEmpty() || host.equals("localhost")
                || host.startsWith("127.") || host.startsWith("10.")
                || host.startsWith("192.168.") || host.startsWith("169.254.")
                || host.matches("172\\.(1[6-9]|2[0-9]|3[01])\\..*")
                || host.equals("::1")) {
            throw new Exception("এই URL খুলব না (local/private address)");
        }
        String html = httpGet(urlText, 120000);
        String text = stripTags(html);
        if (text.length() < 60) throw new Exception("পেজে পড়ার মতো লেখা নেই");
        return "Page: " + urlText + "\n" + trim(text, 8000);
    }

    private static String stripTags(String html) {
        if (html == null) return "";
        String s = html.replaceAll("(?is)<script.*?</script>", " ");
        s = s.replaceAll("(?is)<style.*?</style>", " ");
        s = s.replaceAll("(?is)<[^>]+>", " ");
        s = unescapeHtml(s);
        s = s.replaceAll("[ \\t]+", " ");
        s = s.replaceAll("\\n\\s*\\n+", "\n");
        return s.trim();
    }

    private static String unescapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&#x27;", "'").replace("&#39;", "'")
                .replace("&nbsp;", " ");
    }

    // ---------------- content tools ----------------
    private static String geminiWrite(String instruction, String memory)
            throws Exception {
        if (!hasKey()) {
            // No key: hand back collected material so save steps still work.
            return trim(memory, 6000);
        }
        String sys = "You are NOVA doing a big task for Md. Write in "
                + "Bengali unless asked otherwise. Use ONLY the collected "
                + "material below; if material is thin, say what is "
                + "missing instead of inventing facts. No markdown "
                + "asterisks. Goal: " + goal;
        String out = GeminiClient.ask(appCtx, geminiKey(),
                SettingsActivity.resolveModel(appCtx), sys,
                "Instruction: " + instruction
                        + "\n\nCollected material:\n" + trim(memory, 12000));
        if (out == null || out.trim().isEmpty()) {
            throw new Exception("AI লিখতে পারল না");
        }
        return out.trim();
    }

    private static String readNotes() {
        JSONArray arr = Store.list(appCtx, Store.NOTES);
        if (arr.length() == 0) return "কোনো নোট সেভ করা নেই।";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            sb.append("নোট ").append(i + 1).append(": ")
                    .append(o.optString("text")).append("\n\n");
            if (sb.length() > 12000) break;
        }
        return sb.toString().trim();
    }

    private static String makePost(String topic, String platform, String memory)
            throws Exception {
        String plat = platform == null || platform.isEmpty()
                ? "YouTube" : platform;
        String body;
        if (hasKey()) {
            body = GeminiClient.ask(appCtx, geminiKey(),
                    SettingsActivity.resolveModel(appCtx),
                    "You write " + plat + " post packs for a Bengali "
                            + "creator. Give: 3 title options, description, "
                            + "tags (comma list), hashtags, pinned comment "
                            + "question. Bengali, catchy but honest, no "
                            + "clickbait lies. Use the collected material.",
                    "Topic: " + topic + "\nMaterial:\n" + trim(memory, 8000));
        } else {
            body = "Title: " + topic + "\nDescription: " + trim(memory, 800)
                    + "\nTags: bangla, " + topic;
        }
        Store.add(appCtx, Store.POST_DRAFTS,
                plat + " • " + topic + "\n" + body, 0);
        return "Post draft সেভ হলো (" + plat + "):\n" + trim(body, 2500);
    }

    private static String saveFile(String name, String content) throws Exception {
        String safe = name.replaceAll("[^A-Za-z0-9._\\- ]", "_")
                .replaceAll("^\\.+", "").trim();
        if (safe.isEmpty() || safe.equals("..")) safe = "nova-big-task";
        if (!safe.toLowerCase(Locale.ROOT).endsWith(".txt")) safe = safe + ".txt";
        safe = safe.substring(0, safe.length() - 4)
                + "-" + System.currentTimeMillis() + ".txt";
        // Visible copy in Downloads/NOVA (Android 10+), no permission needed.
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME, safe);
                values.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
                values.put(MediaStore.Downloads.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/NOVA");
                Uri uri = appCtx.getContentResolver().insert(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                if (uri != null) {
                    OutputStream os = appCtx.getContentResolver()
                            .openOutputStream(uri);
                    if (os != null) {
                        os.write(content.getBytes("UTF-8"));
                        os.close();
                        return "File সেভ হলো: Downloads/NOVA/" + safe;
                    }
                }
            } catch (Exception ignored) { }
        }
        File dir = appCtx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        if (dir == null) dir = appCtx.getFilesDir();
        File novaDir = new File(dir, "NOVA");
        if (!novaDir.exists()) novaDir.mkdirs();
        File f = new File(novaDir, safe);
        FileOutputStream fos = new FileOutputStream(f);
        fos.write(content.getBytes("UTF-8"));
        fos.close();
        return "File সেভ হলো: " + f.getAbsolutePath();
    }

    private static String reminderAdd(String text, String minutesText) {
        long minutes = 60;
        try {
            minutes = Long.parseLong(Expenses.bnToEn(minutesText).trim());
        } catch (Exception ignored) { }
        if (minutes < 1) minutes = 1;
        if (minutes > 60L * 24 * 30) minutes = 60L * 24 * 30;
        long when = System.currentTimeMillis() + minutes * 60000L;
        String label = text.isEmpty() ? goal : text;
        JSONObject item = Store.add(appCtx, Store.REMINDERS, label, when);
        Reminders.schedule(appCtx, item.optLong("id"), label, when);
        String at = new SimpleDateFormat("dd MMM, hh:mm a", Locale.US)
                .format(new Date(when));
        return "Reminder বসালাম: " + label + " (" + at + ")";
    }

    private static String imageCreate(String prompt) throws Exception {
        if (!hasKey()) throw new Exception("ছবি বানাতে Gemini key লাগবে");
        GeminiClient.ImageResult res = GeminiClient.generateImage(
                geminiKey(), prompt + " (high quality, detailed)");
        boolean png = res.mime == null || res.mime.contains("png");
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME,
                "nova_" + System.currentTimeMillis() + (png ? ".png" : ".jpg"));
        values.put(MediaStore.Images.Media.MIME_TYPE,
                png ? "image/png" : "image/jpeg");
        if (Build.VERSION.SDK_INT >= 29) {
            values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/NOVA");
        }
        Uri uri = appCtx.getContentResolver().insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new Exception("ছবি গ্যালারিতে সেভ হলো না");
        OutputStream os = appCtx.getContentResolver().openOutputStream(uri);
        if (os == null) throw new Exception("ছবি গ্যালারিতে সেভ হলো না");
        os.write(res.bytes);
        os.close();
        return "ছবি বানিয়ে গ্যালারিতে সেভ করলাম (Pictures/NOVA)"
                + (res.text == null || res.text.isEmpty() ? "" : ": " + res.text);
    }

    // ---------------- helpers ----------------
    private static void setStatus(String s) {
        status = s;
        notifyUi();
    }

    private static void log(String line) {
        synchronized (logLines) {
            logLines.add(line);
            while (logLines.size() > 200) logLines.remove(0);
        }
        try { NovaAccessibilityService.log(appCtx, line); }
        catch (Exception ignored) { }
        notifyUi();
    }

    private static void notifyUi() {
        final Listener l = listener;
        if (l == null) return;
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override public void run() {
                try { l.onUpdate(); } catch (Exception ignored) { }
            }
        });
    }

    private static String trim(String s, int max) {
        if (s == null) return "";
        s = s.trim();
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
    }

    /** Female phone-TTS voice for progress + final report. */
    private static void speak(final String text) {
        if (appCtx == null || text == null || text.trim().isEmpty()) return;
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override public void run() {
                try {
                    if (tts == null) {
                        tts = new TextToSpeech(appCtx,
                                new TextToSpeech.OnInitListener() {
                            @Override public void onInit(int st) {
                                ttsReady = st == TextToSpeech.SUCCESS;
                                if (ttsReady) {
                                    VoiceOut.applyFemaleVoice(tts);
                                    tts.setPitch(1.25f);
                                    tts.speak(text, TextToSpeech.QUEUE_FLUSH,
                                            null, "nova_big");
                                }
                            }
                        });
                    } else if (ttsReady) {
                        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null,
                                "nova_big");
                    }
                } catch (Exception ignored) { }
            }
        });
    }

    /** Calendar kept for future scheduling helpers. */
    static long tomorrowMorning() {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_YEAR, 1);
        c.set(Calendar.HOUR_OF_DAY, 8);
        c.set(Calendar.MINUTE, 0);
        return c.getTimeInMillis();
    }

    static Intent openScreenIntent(Context ctx) {
        Intent i = new Intent(ctx, BigTaskActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return i;
    }
}
