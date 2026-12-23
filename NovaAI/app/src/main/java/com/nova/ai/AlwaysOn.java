package com.nova.ai;

import android.content.Context;

import java.util.Locale;

/**
 * v5.0 — ALWAYS-ON voice outside the app: pure decision logic.
 *
 * Md's demand (2026-12-23): leave the app, notification stays on top,
 * voice stays ON all time, whatever he says NOVA listens — no wake
 * word, no re-entering the app. This class decides what an utterance
 * heard outside the app means; WakeWordService owns the microphone,
 * notification and routing.
 *
 * Ambient safety: in direct mode only clear commands/questions act.
 * Fragments, fillers and plain statements about the world are ignored
 * silently, so nearby conversation does not trigger NOVA. A pending
 * confirmation (send/call/delete) is handled by the service before
 * this classification, so a bare "হ্যাঁ"/"পাঠাও"/"না" still reaches
 * the gate that asked.
 */
public class AlwaysOn {

    public enum Kind {
        IGNORE,          // ambient fragment / statement — stay silent
        COMMAND,         // clear command or question — route it
        STOP_TASK,       // bare থামো — stop speech/task, keep listening
        TURN_OFF,        // voice বন্ধ করো / ঘুমাও — always-on off
        PAUSE,           // সাময়িক থামো — pause listening, notification stays
        RESUME,          // আবার শুনো — resume from pause
        TURN_ON,         // সবসময় শুনো চালু করো
        ARE_YOU_LISTENING,
        WAKE             // wake-word-only mode: name heard, no command yet
    }

    public static class Decision {
        public final Kind kind;
        /** Command text with any wake phrase stripped. */
        public final String command;
        Decision(Kind k, String c) { kind = k; command = c; }
    }

    // ---------- state machine (service + harness share this) ----------

    public enum State {
        OFF, STARTING, LISTENING, SPEAKING, WORKING,
        PAUSED, APP_BUSY, CALL, ERROR_BACKOFF, NO_PERMISSION
    }

    public enum Event {
        START, READY, SPEAK_BEGIN, SPEAK_END, WORK_BEGIN, WORK_END,
        PAUSE, RESUME, STOP, APP_BUSY, APP_FREE, CALL_BEGIN, CALL_END,
        ERROR, RECOVER, PERMISSION_LOST, PERMISSION_OK
    }

    /** One transition. OFF only leaves on START; STOP always wins. */
    public static State next(State s, Event e) {
        if (e == Event.STOP) return State.OFF;
        if (s == State.OFF) return e == Event.START ? State.STARTING : State.OFF;
        switch (e) {
            case START: return s == State.NO_PERMISSION ? State.STARTING : s;
            case READY: return State.LISTENING;
            case SPEAK_BEGIN: return State.SPEAKING;
            case SPEAK_END: return State.LISTENING;
            case WORK_BEGIN: return State.WORKING;
            case WORK_END: return State.LISTENING;
            case PAUSE: return State.PAUSED;
            case RESUME: return State.LISTENING;
            case APP_BUSY: return State.APP_BUSY;
            case APP_FREE: return State.LISTENING;
            case CALL_BEGIN: return State.CALL;
            case CALL_END: return State.LISTENING;
            case ERROR: return State.ERROR_BACKOFF;
            case RECOVER: return State.LISTENING;
            case PERMISSION_LOST: return State.NO_PERMISSION;
            case PERMISSION_OK: return State.STARTING;
            default: return s;
        }
    }

    // ---------- utterance classification ----------

    private static final String[] WAKE_PHRASES = {
            "hey nova", "হেই নোভা", "হে নোভা", "নোভা", "nova"};

    private static boolean phrase(String padded, String... phrases) {
        for (String p : phrases) if (padded.contains(" " + p + " ")) return true;
        return false;
    }

    /** Strip a leading/anywhere wake phrase; null if none present. */
    public static String stripWake(String raw) {
        if (raw == null) return null;
        String s = raw.toLowerCase(Locale.ROOT).trim();
        for (String p : WAKE_PHRASES) {
            int from = 0;
            while (true) {
                int hit = s.indexOf(p, from);
                if (hit < 0) break;
                boolean leftOk = hit == 0
                        || !Character.isLetterOrDigit(s.charAt(hit - 1));
                int end = hit + p.length();
                boolean rightOk = end >= s.length()
                        || !Character.isLetterOrDigit(s.charAt(end));
                if (leftOk && rightOk) {
                    String rest = raw.substring(
                            Math.min(raw.length(), end)).trim();
                    return rest.replaceFirst(
                            "^[\\s,।.!?\\u2013\\u2014-]+", "").trim();
                }
                from = hit + 1;
            }
        }
        return null;
    }

    public static Decision classify(String raw, boolean wakeOnly) {
        if (raw == null) return new Decision(Kind.IGNORE, "");
        String n = VoiceSafety.normalize(raw);
        if (n.isEmpty()) return new Decision(Kind.IGNORE, "");
        String padded = " " + n + " ";

        // Turn always-on OFF — checked first, even in wake-only mode,
        // so Md can always silence it. Object+বন্ধ (টর্চ বন্ধ করো)
        // must NOT land here.
        if (phrase(padded, "voice বন্ধ করো", "ভয়েস বন্ধ করো", "ভয়েস বন্ধ",
                "শোনা বন্ধ করো", "শোনা বন্ধ", "সবসময় শোনা বন্ধ করো",
                "সবসময় শোনা বন্ধ", "always on বন্ধ করো", "ঘুমাও",
                "ঘুমাও নোভা", "নোভা ঘুমাও", "sleep nova")
                || n.equals("ঘুমাও")) {
            return new Decision(Kind.TURN_OFF, "");
        }
        // Turn / resume ON.
        if (phrase(padded, "সবসময় শুনো চালু করো", "সবসময় শোনা চালু করো",
                "শোনা চালু করো", "voice চালু করো", "ভয়েস চালু করো",
                "always on চালু করো", "আবার শুনো", "আবার শোনো",
                "শুনতে থাকো", "জাগো", "জেগে ওঠো")) {
            return new Decision(Kind.TURN_ON, "");
        }
        if (phrase(padded, "সাময়িক থামো", "একটু শোনা থামাও",
                "শোনা থামাও", "pause করো", "পজ করো")) {
            return new Decision(Kind.PAUSE, "");
        }
        if (phrase(padded, "তুমি কি শুনছো", "তুমি কি শুনতে পাচ্ছো",
                "শুনছো", "শুনতে পাচ্ছো", "are you listening")) {
            return new Decision(Kind.ARE_YOU_LISTENING, "");
        }
        // Bare stop: stop speech/task, KEEP listening (Md: থামো).
        if (n.equals("থামো") || n.equals("থামো তো") || n.equals("stop")
                || n.equals("stop nova") || n.equals("কথা শেষ")
                || n.equals("বন্ধ করো") || n.equals("বন্ধ")) {
            return new Decision(Kind.STOP_TASK, "");
        }

        String afterWake = stripWake(raw);
        if (wakeOnly) {
            if (afterWake == null) return new Decision(Kind.IGNORE, "");
            if (afterWake.length() < 2) return new Decision(Kind.WAKE, "");
            return new Decision(Kind.COMMAND, afterWake);
        }
        // Direct mode: a wake phrase is welcome but never required.
        String effective = (afterWake != null && afterWake.length() >= 2)
                ? afterWake : raw.trim();
        if (afterWake != null && afterWake.length() < 2) {
            return new Decision(Kind.ARE_YOU_LISTENING, "");
        }
        if (!isClearCommandOrQuestion(effective)) {
            return new Decision(Kind.IGNORE, "");
        }
        return new Decision(Kind.COMMAND, effective);
    }

    private static final String[] FILLERS = {
            "হুম", "হুমম", "আচ্ছা", "ওকে", "ok", "okay", "ঠিক আছে",
            "হ্যাঁ", "না", "হু", "আহ", "ওহ", "এই", "শোনো", "দেখো",
            "মানে", "আসলে", "তো", "আর", "কি", "কী"};

    private static final String[] SINGLE_COMMANDS = {
            "চালাও", "থামাও", "পাঠাও", "খোলো", "বলো", "দেখাও",
            "জ্বালাও", "বাড়াও", "কমাও", "লিখো", "বানাও", "শুনাও"};

    /** Command verbs / request endings (Bengali + English). */
    private static final String[] VERBS = {
            "করো", "কর", "দাও", "খোলো", "খুলো", "চালাও", "বলো",
            "দেখাও", "পাঠাও", "লিখো", "বানাও", "জ্বালাও", "বাড়াও",
            "কমাও", "থামাও", "শুনাও", "পড়ো", "খুঁজো", "দেখো",
            "নাও", "রাখো", "মুছো", "কাটো", "ধরো", "লাগাও",
            "open", "play", "call", "send", "search", "show", "tell",
            "turn", "start", "make", "write", "read", "find"};

    /** Things Md commands about — presence makes it a real request. */
    private static final String[] TOPICS = {
            "টর্চ", "টাচ", "টস", "গান", "ভিডিও", "youtube", "ইউটিউব",
            "facebook", "ফেসবুক", "whatsapp", "হোয়াটসঅ্যাপ", "কল",
            "sms", "মেসেজ", "আবহাওয়া", "খবর", "সময়", "তারিখ", "বাজে",
            "ব্যাটারি", "alarm", "অ্যালার্ম", "timer", "টাইমার",
            "reminder", "রিমাইন্ডার", "note", "নোট", "volume",
            "ভলিউম", "আওয়াজ", "brightness", "স্ক্রিন", "screenshot",
            "ক্যামেরা", "ছবি", "settings", "সেটিংস", "app", "অ্যাপ",
            "বড় কাজ", "routine", "রুটিন", "setup", "কণ্ঠ", "voice note",
            "নামাজ", "খরচ", "হিসাব", "অনুবাদ", "translate", "torch",
            "flashlight", "music", "song", "weather", "news", "time"};

    private static final String[] QUESTION_WORDS = {
            "কী", "কি", "কেন", "কখন", "কোথায়", "কত", "কেমন", "কয়টা", "কটা",
            "কার", "কে", "কোন", "কীভাবে", "কিভাবে", "what", "why",
            "when", "where", "how", "who", "which"};

    /**
     * True only for a clear command or question. Ambient fragments
     * ("হুম", "আচ্ছা ঠিক আছে") and plain statements ("আমি ইউটিউবার
     * হতে চাই", "আজকে খুব গরম") are false.
     */
    public static boolean isClearCommandOrQuestion(String raw) {
        if (raw == null) return false;
        String n = VoiceSafety.normalize(raw);
        if (n.length() < 3) return false;
        String[] tokens = n.split(" ");
        String padded = " " + n + " ";
        for (String f : FILLERS) if (n.equals(f)) return false;
        if (tokens.length == 1) {
            for (String s : SINGLE_COMMANDS) if (n.equals(s)) return true;
            return false;
        }
        boolean verb = phrase(padded, VERBS);
        boolean topic = phrase(padded, TOPICS)
                || n.contains("youtube") || n.contains("whatsapp");
        boolean question = phrase(padded, QUESTION_WORDS)
                || raw.contains("?");
        // A known topic + any verb/question is a real request.
        if (topic && (verb || question)) return true;
        // A command verb aimed at something ("দরজাটা খোলো" style,
        // "আমাকে একটা গল্প বলো") — verb not in first position only.
        if (verb && tokens.length >= 2) {
            // Statement guard: "আমি ... হতে চাই / যাব / করব" is talk,
            // not a command to NOVA.
            if (phrase(padded, "হতে চাই", "যেতে চাই", "করতে চাই",
                    "আমি যাব", "আমি করব", "আমার মনে হয়")) return false;
            return true;
        }
        // Genuine question to NOVA (needs a question word + substance).
        if (question && tokens.length >= 3) return true;
        return false;
    }

    // ---------- voice commands about always-on itself ----------

    /**
     * "সবসময় শুনো চালু করো" / "শোনা বন্ধ করো" / "তুমি কি শুনছো" —
     * shared by Main, Voice Call (SharedCommands) and the service.
     * Returns true if handled. Replies go through the caller's
     * callback, so voice never becomes a messenger bubble.
     */
    public static boolean handleCommand(Context ctx, String raw,
                                        AppControl.Reply reply) {
        Decision d = classify(raw, false);
        switch (d.kind) {
            case TURN_ON:
                WakeWordService.setEnabled(ctx, true);
                WakeWordService.setPaused(ctx, false);
                boolean started = WakeWordService.start(ctx);
                reply.reply(started
                        ? "চালু করলাম ✓ এখন অ্যাপের বাইরে গেলেও আমি শুনব। "
                                + "উপরে notification থাকবে, সরাসরি বললেই হবে — "
                                + "Hey Nova বলতে হবে না।"
                        : "চালু করতে পারলাম না — mic permission Allow আছে কিনা "
                                + "Menu → 🎙 সবসময় শুনবে থেকে দেখো।");
                return true;
            case TURN_OFF:
                WakeWordService.stop(ctx);
                reply.reply("ঠিক আছে, সবসময় শোনা বন্ধ করলাম। আবার চালু করতে "
                        + "NOVA খুলে বলো: সবসময় শুনো চালু করো, বা Menu → "
                        + "🎙 সবসময় শুনবে।");
                return true;
            case PAUSE:
                WakeWordService.pause(ctx);
                reply.reply("সাময়িক থামলাম। আবার শুনতে notification-এর "
                        + "\"আবার শুনো\" চাপ দাও, বা NOVA খুলে বলো: আবার শুনো।");
                return true;
            case ARE_YOU_LISTENING:
                reply.reply(WakeWordService.isRunning()
                        && WakeWordService.isEnabled(ctx)
                        && !WakeWordService.isPaused(ctx)
                        ? "হ্যাঁ, শুনছি ✓ বলো, কী করতে হবে?"
                        : "এখন শুনছি না। চালু করতে বলো: সবসময় শুনো চালু করো।");
                return true;
            default:
                return false;
        }
    }
}
