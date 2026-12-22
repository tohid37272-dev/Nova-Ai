package com.nova.ai;

import android.content.ComponentName;
import android.content.Context;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;

import java.util.List;
import java.util.Locale;

/**
 * v4.2 — hands-free device control: music/video, torch, volume,
 * phone lock, screenshot. Used by normal voice, Voice Call and the
 * Menu (🎙 Hands-free control), so all three behave the same.
 *
 * Honest limits: media control works through the phone's media
 * session; without Notification access NOVA cannot see which app is
 * playing, so it falls back to a media-key signal and says so.
 * Lock/screenshot need অ্যাপ কন্ট্রোল (Accessibility) on Android 9+;
 * unlocking is never possible (PIN/fingerprint is Md's alone).
 */
public class DeviceControl {

    private static boolean torchOn = false;

    public static boolean isTorchOn() { return torchOn; }

    private static boolean any(String cmd, String... words) {
        for (String w : words) if (cmd.contains(w)) return true;
        return false;
    }

    /** True if Md has granted Notification access (media sessions). */
    public static boolean hasNotificationAccess(Context ctx) {
        try {
            String enabled = Settings.Secure.getString(
                    ctx.getContentResolver(),
                    "enabled_notification_listeners");
            return enabled != null
                    && enabled.contains(ctx.getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Handle a device command. Returns true if handled.
     * Checked AFTER pending confirmations/dictation (AppControl), so
     * a dictated message is never executed as a command.
     */
    public static boolean handle(Context ctx, String raw,
                                 AppControl.Reply reply) {
        String cmd = raw.toLowerCase(Locale.ROOT).trim();
        if (VoiceSafety.hasNegation(raw) || cmd.contains("?")
                || cmd.startsWith("কেন") || cmd.startsWith("কীভাবে")) return false;

        // --- screenshot (explain variant is handled by MainActivity) ---
        if (any(cmd, "screenshot নাও", "screenshot তোলো",
                "স্ক্রিনশট নাও", "স্ক্রিনশট তোলো", "take screenshot",
                "screenshot নিয়ে নাও")) {
            reply.reply(screenshot(ctx));
            return true;
        }

        // --- phone lock ---
        if (any(cmd, "ফোন lock", "ফোন লক", "স্ক্রিন বন্ধ করো",
                "screen lock", "lock করো", "লক করো",
                "ফোন বন্ধ করো")) {
            String problem = lockProblem(ctx);
            if (problem != null) {
                reply.reply(problem);
                return true;
            }
            reply.reply("ঠিক আছে, ফোন lock করছি। খুলতে PIN বা আঙুল "
                    + "তোমাকেই দিতে হবে।");
            new Handler(Looper.getMainLooper()).postDelayed(
                    () -> lockNow(ctx), 1500);
            return true;
        }

        // --- media: next / previous before pause/play ---
        if (any(cmd, "পরের গান", "next song", "next track",
                "পরের track", "পরের ভিডিও")) {
            reply.reply(media(ctx, "next"));
            return true;
        }
        if (any(cmd, "আগের গান", "previous song", "previous track",
                "আগের track", "আগের ভিডিও")) {
            reply.reply(media(ctx, "prev"));
            return true;
        }
        if (any(cmd, "গান থামাও", "গান বন্ধ", "ভিডিও থামাও",
                "গান pause", "pause করো", "music pause",
                "গান থামা", "ভিডিও বন্ধ করো")) {
            reply.reply(media(ctx, "pause"));
            return true;
        }
        if (any(cmd, "গান আবার চালাও", "গান চালু করো",
                "আবার গান চালাও", "গান আবার চালু", "গান play করো",
                "resume music", "ভিডিও আবার চালাও")) {
            reply.reply(media(ctx, "play"));
            return true;
        }

        // --- torch on AND off (v4.5: টাচ/টস/টচ STT variants) ---
        int torchCmd = IntentGuard.torchCommand(raw);
        if (torchCmd != 0) {
            reply.reply(torch(ctx, torchCmd > 0));
            return true;
        }

        // --- volume: mute/unmute/half before up/down ---
        if (any(cmd, "ভলিউম বন্ধ", "শব্দ বন্ধ", "সাউন্ড বন্ধ",
                "mute করো", "volume বন্ধ", "ভলিউম চুপ")) {
            reply.reply(volume(ctx, "mute"));
            return true;
        }
        if (any(cmd, "ভলিউম চালু", "শব্দ চালু", "সাউন্ড চালু",
                "unmute", "volume চালু", "ভলিউম খোলো")) {
            reply.reply(volume(ctx, "unmute"));
            return true;
        }
        if (any(cmd, "ভলিউম অর্ধেক", "volume অর্ধেক", "শব্দ অর্ধেক")) {
            reply.reply(volume(ctx, "half"));
            return true;
        }
        if (any(cmd, "ভলিউম বাড়াও", "volume বাড়াও", "volume up",
                "সাউন্ড বাড়াও", "শব্দ বাড়াও")) {
            reply.reply(volume(ctx, "up"));
            return true;
        }
        if (any(cmd, "ভলিউম কমাও", "volume কমাও", "volume down",
                "সাউন্ড কমাও", "শব্দ কমাও")) {
            reply.reply(volume(ctx, "down"));
            return true;
        }
        // v4.5: ভলুম/শব্দ misrecognitions
        String vol = IntentGuard.volumeCommand(raw);
        if (vol != null) {
            reply.reply(volume(ctx, vol));
            return true;
        }
        return false;
    }

    // ---------- media ----------
    /** action: pause | play | next | prev. Returns spoken result. */
    public static String media(Context ctx, String action) {
        MediaController controller = activeController(ctx);
        if (controller != null) {
            try {
                MediaController.TransportControls tc =
                        controller.getTransportControls();
                if ("pause".equals(action)) tc.pause();
                else if ("play".equals(action)) tc.play();
                else if ("next".equals(action)) tc.skipToNext();
                else tc.skipToPrevious();
                String app = appLabel(ctx, controller.getPackageName());
                if ("pause".equals(action)) return "⏸ গান থামিয়ে দিলাম"
                        + (app.isEmpty() ? "।" : " (" + app + ")।");
                if ("play".equals(action)) return "▶ গান আবার চালিয়ে দিলাম"
                        + (app.isEmpty() ? "।" : " (" + app + ")।");
                if ("next".equals(action)) return "⏭ পরের গানে গেলাম।";
                return "⏮ আগের গানে গেলাম।";
            } catch (Exception ignored) { }
        }
        // No visible media session: send a media-key signal instead.
        // Works for many players, but NOVA cannot confirm the result.
        try {
            AudioManager am = (AudioManager)
                    ctx.getSystemService(Context.AUDIO_SERVICE);
            int code = "pause".equals(action) ? KeyEvent.KEYCODE_MEDIA_PAUSE
                    : "play".equals(action) ? KeyEvent.KEYCODE_MEDIA_PLAY
                    : "next".equals(action) ? KeyEvent.KEYCODE_MEDIA_NEXT
                    : KeyEvent.KEYCODE_MEDIA_PREVIOUS;
            am.dispatchMediaKeyEvent(
                    new KeyEvent(KeyEvent.ACTION_DOWN, code));
            am.dispatchMediaKeyEvent(
                    new KeyEvent(KeyEvent.ACTION_UP, code));
            String note = hasNotificationAccess(ctx)
                    ? " এখন কোনো গান চলছে বলে দেখছি না, তবু signal পাঠালাম।"
                    : " কোন app-এ গান চলছে দেখতে Menu → Hands-free থেকে "
                            + "Notification access Allow করলে আরো নিশ্চিত হবে।";
            if ("pause".equals(action)) return "⏸ গান থামানোর signal পাঠালাম।" + note;
            if ("play".equals(action)) return "▶ গান চালানোর signal পাঠালাম।" + note;
            if ("next".equals(action)) return "⏭ পরের গানের signal পাঠালাম।" + note;
            return "⏮ আগের গানের signal পাঠালাম।" + note;
        } catch (Exception e) {
            return "গান কন্ট্রোল করতে পারলাম না। Menu → Hands-free থেকে "
                    + "Notification access Allow করে আবার বলো।";
        }
    }

    /**
     * v4.4: plain "গান চালাও" with a paused session resumes it and
     * says what resumed (metadata title when available). Returns
     * null when there is nothing resumable — caller then asks
     * "কোন গান চালাব?" instead of dead-ending.
     */
    public static String resumeIfPaused(Context ctx) {
        MediaController controller = activeController(ctx);
        if (controller == null) return null;
        try {
            PlaybackState st = controller.getPlaybackState();
            int state = st == null ? PlaybackState.STATE_NONE
                    : st.getState();
            String title = "";
            MediaMetadata md = controller.getMetadata();
            if (md != null) {
                CharSequence t = md.getText(
                        MediaMetadata.METADATA_KEY_TITLE);
                if (t != null) title = t.toString().trim();
            }
            String app = appLabel(ctx, controller.getPackageName());
            if (state == PlaybackState.STATE_PLAYING) {
                return "🎵 গান তো চলছেই"
                        + (title.isEmpty() ? "" : ": \"" + title + "\"")
                        + (app.isEmpty() ? "।" : " (" + app + ")।")
                        + " অন্য গান চাইলে নাম বলে বলো: "
                        + "ইউটিউবে ... চালাও";
            }
            if (state == PlaybackState.STATE_PAUSED
                    || state == PlaybackState.STATE_STOPPED
                    || state == PlaybackState.STATE_BUFFERING) {
                controller.getTransportControls().play();
                return "▶ গান আবার চালিয়ে দিলাম"
                        + (title.isEmpty() ? "" : ": \"" + title + "\"")
                        + (app.isEmpty() ? "।" : " (" + app + ")।");
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    /** v4.5: true when a media session is actually playing. */
    public static boolean isPlaying(Context ctx) {
        MediaController controller = activeController(ctx);
        if (controller == null) return false;
        try {
            PlaybackState st = controller.getPlaybackState();
            return st != null
                    && st.getState() == PlaybackState.STATE_PLAYING;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isPlayingPackage(Context ctx, String pkg) {
        try {
            MediaSessionManager msm = (MediaSessionManager)
                    ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return false;
            for (MediaController c : msm.getActiveSessions(
                    new ComponentName(ctx, NovaNotificationListener.class))) {
                if (pkg.equals(c.getPackageName())) {
                    PlaybackState st = c.getPlaybackState();
                    if (st != null && st.getState() == PlaybackState.STATE_PLAYING) return true;
                }
            }
        } catch (Exception ignored) { }
        return false;
    }

    private static MediaController activeController(Context ctx) {
        try {
            MediaSessionManager msm = (MediaSessionManager)
                    ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm == null) return null;
            List<MediaController> sessions = msm.getActiveSessions(
                    new ComponentName(ctx, NovaNotificationListener.class));
            if (sessions == null || sessions.isEmpty()) return null;
            MediaController first = null;
            for (MediaController c : sessions) {
                if (first == null) first = c;
                PlaybackState st = c.getPlaybackState();
                if (st != null
                        && st.getState() == PlaybackState.STATE_PLAYING) {
                    return c;
                }
            }
            return first;
        } catch (Exception e) {
            // SecurityException when Notification access is not granted.
            return null;
        }
    }

    private static String appLabel(Context ctx, String pkg) {
        try {
            if (pkg == null || pkg.isEmpty()) return "";
            CharSequence label = ctx.getPackageManager()
                    .getApplicationLabel(ctx.getPackageManager()
                            .getApplicationInfo(pkg, 0));
            return label == null ? "" : label.toString();
        } catch (Exception e) {
            return "";
        }
    }

    // ---------- torch ----------
    public static String torch(Context ctx, boolean on) {
        try {
            CameraManager cm = (CameraManager)
                    ctx.getSystemService(Context.CAMERA_SERVICE);
            String flashId = null;
            for (String id : cm.getCameraIdList()) {
                Boolean hasFlash = cm.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (hasFlash != null && hasFlash) { flashId = id; break; }
            }
            if (flashId == null && cm.getCameraIdList().length > 0) {
                flashId = cm.getCameraIdList()[0];
            }
            if (flashId == null) return "এই ফোনে টর্চ পেলাম না।";
            cm.setTorchMode(flashId, on);
            torchOn = on;
            return on ? "🔦 টর্চ জ্বালিয়ে দিলাম।" : "টর্চ বন্ধ করে দিলাম।";
        } catch (Exception e) {
            return "এই ফোনে টর্চ চালাতে পারলাম না।";
        }
    }

    // ---------- volume ----------
    /** action: up | down | mute | unmute | half */
    public static String volume(Context ctx, String action) {
        try {
            AudioManager am = (AudioManager)
                    ctx.getSystemService(Context.AUDIO_SERVICE);
            if ("mute".equals(action)) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_MUTE,
                        AudioManager.FLAG_SHOW_UI);
                return "🔇 শব্দ বন্ধ করে দিলাম। আবার চালু করতে বলো: "
                        + "ভলিউম চালু করো";
            }
            if ("unmute".equals(action)) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_UNMUTE,
                        AudioManager.FLAG_SHOW_UI);
                return "🔊 শব্দ চালু করে দিলাম।";
            }
            if ("half".equals(action)) {
                int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                am.setStreamVolume(AudioManager.STREAM_MUSIC, max / 2,
                        AudioManager.FLAG_SHOW_UI);
                return "🔉 ভলিউম অর্ধেক করে দিলাম।";
            }
            boolean up = "up".equals(action);
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    up ? AudioManager.ADJUST_RAISE
                            : AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI);
            return up ? "🔊 ভলিউম বাড়িয়ে দিলাম।"
                    : "🔉 ভলিউম কমিয়ে দিলাম।";
        } catch (Exception e) {
            return "ভলিউম বদলাতে পারলাম না।";
        }
    }

    // ---------- lock / screenshot (Accessibility, Android 9+) ----------
    /** Null when lock is possible, else the spoken problem. */
    public static String lockProblem(Context ctx) {
        if (Build.VERSION.SDK_INT < 28) {
            return "এই ফোনের Android পুরোনো — মুখে বলে lock করা যাবে না। "
                    + "Power বাটন চাপ দাও।";
        }
        if (NovaAccessibilityService.get() == null
                || !NovaAccessibilityService.isEnabled(ctx)) {
            return "ফোন lock করতে অ্যাপ কন্ট্রোল চালু লাগবে। "
                    + "Menu → অ্যাপ কন্ট্রোল থেকে চালু করে আবার বলো।";
        }
        return null;
    }

    public static boolean lockNow(Context ctx) {
        if (Build.VERSION.SDK_INT < 28) return false;
        NovaAccessibilityService svc = NovaAccessibilityService.get();
        if (svc == null) return false;
        // 8 = GLOBAL_ACTION_LOCK_SCREEN (API 28+)
        boolean ok = svc.performGlobalAction(8);
        if (ok) NovaAccessibilityService.log(ctx, "ফোন lock করলাম");
        return ok;
    }

    public static String screenshot(Context ctx) {
        if (Build.VERSION.SDK_INT < 28) {
            return "এই ফোনের Android পুরোনো — মুখে বলে screenshot "
                    + "নেওয়া যাবে না। Power + Volume Down চাপ দাও।";
        }
        NovaAccessibilityService svc = NovaAccessibilityService.get();
        if (svc == null || !NovaAccessibilityService.isEnabled(ctx)) {
            return "Screenshot নিতে অ্যাপ কন্ট্রোল চালু লাগবে। "
                    + "Menu → অ্যাপ কন্ট্রোল থেকে চালু করে আবার বলো।";
        }
        if (svc.isBankingApp()) {
            return "এটা ব্যাংক/টাকার অ্যাপ — এখানে screenshot নেব না।";
        }
        // 9 = GLOBAL_ACTION_TAKE_SCREENSHOT (API 28+)
        boolean ok = svc.performGlobalAction(9);
        if (ok) {
            NovaAccessibilityService.log(ctx, "Screenshot নিলাম");
            return "📸 Screenshot নিয়ে gallery-তে সেভ করলাম। "
                    + "বুঝতে চাইলে বলো: screenshot বুঝিয়ে বলো";
        }
        return "Screenshot নিতে পারলাম না — এই স্ক্রিনটা হয়তো "
                + "সুরক্ষিত (ব্যাংক/password)।";
    }
}
