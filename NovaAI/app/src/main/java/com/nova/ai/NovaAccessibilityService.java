package com.nova.ai;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * NOVA AI v3.7 — App Control (Accessibility).
 * Lets NOVA read the current screen and act inside other apps:
 * click by visible text, type, scroll, back/home/recents, gestures.
 *
 * Safety (Md's rule + ours):
 *  - Banking / payment apps: automation refused.
 *  - Password fields: never typed into, never read aloud.
 *  - Send / pay / delete / confirm buttons are handled by AppControl,
 *    which asks Md for confirmation first — never auto-pressed here
 *    unless AppControl explicitly confirmed.
 */
public class NovaAccessibilityService extends AccessibilityService {

    private static NovaAccessibilityService instance;
    private static volatile boolean cancelled = false;
    private String lastPackage = "";

    public static NovaAccessibilityService get() { return instance; }

    public static boolean isRunning() { return instance != null; }

    public static void cancelTask() { cancelled = true; }
    public static void resetCancel() { cancelled = false; }
    public static boolean isCancelled() { return cancelled; }

    /** True if Md has switched NOVA on in phone Accessibility settings. */
    public static boolean isEnabled(Context ctx) {
        if (instance != null) return true;
        try {
            String enabled = Settings.Secure.getString(ctx.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled == null) return false;
            String flat = ctx.getPackageName() + "/"
                    + NovaAccessibilityService.class.getName();
            String flatShort = ctx.getPackageName() + "/.NovaAccessibilityService";
            return enabled.contains(flat) || enabled.contains(flatShort);
        } catch (Exception e) {
            return false;
        }
    }

    public static void openSettings(Context ctx) {
        try {
            Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception ignored) { }
    }

    // ---------- action log (shown in Menu > অ্যাপ কন্ট্রোল) ----------
    public static void log(Context ctx, String msg) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(
                    SettingsActivity.PREFS, Context.MODE_PRIVATE);
            String old = sp.getString("app_control_log", "");
            String line = new SimpleDateFormat("hh:mm a", Locale.US)
                    .format(new Date()) + " — " + msg;
            String all = old.isEmpty() ? line : old + "\n" + line;
            String[] lines = all.split("\n");
            if (lines.length > 20) {
                StringBuilder sb = new StringBuilder();
                for (int i = lines.length - 20; i < lines.length; i++) {
                    if (sb.length() > 0) sb.append("\n");
                    sb.append(lines[i]);
                }
                all = sb.toString();
            }
            sp.edit().putString("app_control_log", all).apply();
        } catch (Exception ignored) { }
    }

    public static String readLog(Context ctx) {
        return ctx.getSharedPreferences(SettingsActivity.PREFS,
                Context.MODE_PRIVATE).getString("app_control_log", "");
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        log(this, "অ্যাপ কন্ট্রোল চালু হয়েছে ✓");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event != null && event.getPackageName() != null) {
            lastPackage = event.getPackageName().toString();
        }
    }

    @Override
    public void onInterrupt() { }

    @Override
    public boolean onUnbind(Intent intent) {
        if (instance == this) instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    public String currentPackage() {
        AccessibilityNodeInfo root = root();
        if (root != null && root.getPackageName() != null) {
            return root.getPackageName().toString();
        }
        return lastPackage;
    }

    private AccessibilityNodeInfo root() {
        try { return getRootInActiveWindow(); }
        catch (Exception e) { return null; }
    }

    // ---------- safety ----------
    public boolean isBankingApp() {
        String p = currentPackage().toLowerCase(Locale.ROOT);
        String[] bad = {"bank", "bkash", "nagad", "rocket", "upay", "paypal",
                "paytm", "wallet", "binance", "coinbase", "dutchbangla",
                "bracbank", "citybank", "islami", "ebl", "mtb", "ucb",
                "trustbank", "pubali", "sonali", "janata", "agrani",
                "wise", "revolut", "stripe", "crypto"};
        for (String b : bad) if (p.contains(b)) return true;
        return false;
    }

    public static boolean isDangerousText(String text) {
        if (text == null) return false;
        String t = " " + text.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\u0980-\u09FF]+", " ") + " ";
        String[] bad = {"send", "pay", "payment", "delete", "confirm",
                "buy", "order", "logout", "uninstall", "remove",
                "transfer", "withdraw", "install", "subscribe", "post",
                "publish", "share", "call", "allow", "grant", "accept",
                "agree", "checkout", "book", "reserve", "download",
                "continue", "next", "yes", "ok"};
        for (String b : bad) if (t.contains(" " + b + " ")) return true;
        String raw = text.toLowerCase(Locale.ROOT);
        String[] bn = {"পাঠাও", "পাঠান", "টাকা পাঠা", "মুছো", "মুছে",
                "নিশ্চিত", "কিনো", "কিনুন", "অর্ডার", "ক্যাশ আউট",
                "ইনস্টল", "সাবস্ক্রাইব", "পোস্ট করো", "শেয়ার করো",
                "কল করো", "অনুমতি দাও", "রাজি", "চালিয়ে যাও"};
        for (String b : bn) if (raw.contains(b)) return true;
        return raw.contains("log out") || raw.contains("cash out");
    }

    private boolean hasPasswordField(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 25) return false;
        if (node.isPassword()) return true;
        for (int i = 0; i < node.getChildCount(); i++) {
            if (hasPasswordField(node.getChild(i), depth + 1)) return true;
        }
        return false;
    }

    public boolean screenHasPassword() {
        return hasPasswordField(root(), 0);
    }

    // ---------- read screen ----------
    public List<String> readScreenTexts(int max) {
        List<String> out = new ArrayList<>();
        collectTexts(root(), out, max, 0);
        return out;
    }

    private void collectTexts(AccessibilityNodeInfo node, List<String> out,
                              int max, int depth) {
        if (node == null || depth > 25 || out.size() >= max) return;
        if (!node.isPassword()) {
            addText(out, node.getText(), max);
            addText(out, node.getContentDescription(), max);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectTexts(node.getChild(i), out, max, depth + 1);
            if (out.size() >= max) return;
        }
    }

    private void addText(List<String> out, CharSequence cs, int max) {
        if (cs == null || out.size() >= max) return;
        String s = cs.toString().trim();
        if (s.length() < 2 || s.length() > 120) return;
        if (MessageAssistant.isSensitive(currentPackage(), s)) {
            s = "🔒 গোপন তথ্য (OTP/ব্যাংক) — পড়ছি না";
        }
        if (!out.contains(s)) out.add(s);
    }

    // ---------- find + click ----------
    private AccessibilityNodeInfo findByText(AccessibilityNodeInfo node,
                                             String target, boolean exact,
                                             int depth) {
        if (node == null || depth > 25) return null;
        String t = node.getText() == null ? "" : node.getText().toString().trim();
        String d = node.getContentDescription() == null ? ""
                : node.getContentDescription().toString().trim();
        String want = target.trim().toLowerCase(Locale.ROOT);
        boolean match = exact
                ? (t.equalsIgnoreCase(want) || d.equalsIgnoreCase(want))
                : (t.toLowerCase(Locale.ROOT).contains(want)
                        || d.toLowerCase(Locale.ROOT).contains(want));
        if (match && (node.isClickable() || node.getParent() != null)) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo found =
                    findByText(node.getChild(i), target, exact, depth + 1);
            if (found != null) return found;
        }
        return null;
    }

    public AccessibilityNodeInfo findNode(String target) {
        AccessibilityNodeInfo n = findByText(root(), target, true, 0);
        if (n == null) n = findByText(root(), target, false, 0);
        return n;
    }

    public boolean hasText(String target) {
        return findNode(target) != null;
    }

    /** Poll until text appears or timeout/cancel. Call from a worker thread. */
    public boolean waitForText(String target, long timeoutMs) {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            if (cancelled) return false;
            if (hasText(target)) return true;
            sleep(300);
        }
        return hasText(target);
    }

    public static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
    }

    private boolean clickNode(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo n = node;
        for (int i = 0; i < 6 && n != null; i++) {
            if (n.isClickable()
                    && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true;
            }
            n = n.getParent();
        }
        // Fallback: tap the centre of the node with a gesture.
        Rect r = new Rect();
        node.getBoundsInScreen(r);
        if (r.width() > 0 && r.height() > 0) {
            return tap(r.centerX(), r.centerY());
        }
        return false;
    }

    /**
     * Click visible text. Returns: "ok", "notfound", "banking", "dangerous".
     * Dangerous buttons only click when confirmed=true (Md said yes).
     */
    public String clickByText(String target, boolean confirmed) {
        if (isBankingApp()) return "banking";
        AccessibilityNodeInfo node = findNode(target);
        if (node == null) return "notfound";
        String label = node.getText() != null ? node.getText().toString()
                : (node.getContentDescription() != null
                        ? node.getContentDescription().toString() : target);
        if (!confirmed && (isDangerousText(label) || isDangerousText(target)
                || ancestorDangerous(node))) {
            return "dangerous";
        }
        boolean ok = clickNode(node);
        if (ok) log(this, "চাপ দিলাম: " + label);
        return ok ? "ok" : "notfound";
    }

    /**
     * v4.5: tap the first real result row (e.g. first YouTube video
     * after a search). v4.4 required a wide+tall CLICKABLE node with
     * its own long label — on Md's phone the tap failed, because
     * YouTube result rows often keep the title in a child node and
     * the row itself may not report clickable. Now: any large row
     * below the app bar whose subtree has a real title counts, ads
     * and chips are skipped, and the tap lands as a gesture on the
     * thumbnail area. Returns ok/notfound/banking.
     */
    private boolean ancestorDangerous(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo n = node == null ? null : node.getParent();
        for (int i = 0; i < 4 && n != null; i++) {
            CharSequence t = n.getText();
            CharSequence d = n.getContentDescription();
            if ((t != null && isDangerousText(t.toString()))
                    || (d != null && isDangerousText(d.toString()))) return true;
            n = n.getParent();
        }
        return false;
    }

    public String clickFirstResult() {
        if (isBankingApp()) return "banking";
        android.util.DisplayMetrics dm =
                getResources().getDisplayMetrics();
        int screenW = dm.widthPixels;
        int screenH = dm.heightPixels;
        float density = dm.density;
        Rect bestRect = null;
        double bestScore = -1;
        java.util.ArrayDeque<AccessibilityNodeInfo> stack =
                new java.util.ArrayDeque<>();
        AccessibilityNodeInfo rootNode = root();
        if (rootNode != null) stack.push(rootNode);
        int guard = 0;
        while (!stack.isEmpty() && guard++ < 900) {
            AccessibilityNodeInfo n = stack.pop();
            if (n == null) continue;
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            boolean wide = r.width() > screenW * 0.45;
            boolean tall = r.height() > 52 * density;
            boolean notWholeScreen = r.height() < screenH * 0.62;
            boolean belowBar = r.top > 52 * density;
            boolean aboveNav = r.bottom < screenH - 24 * density;
            if (wide && tall && notWholeScreen && belowBar && aboveNav
                    && n.isVisibleToUser()) {
                String label = subtreeLabel(n, 0);
                String low = label.toLowerCase(Locale.ROOT);
                boolean junk = label.length() < 8
                        || low.contains("search")
                        || low.contains("খুঁজুন")
                        || low.contains("sponsored")
                        || low.contains("বিজ্ঞাপন")
                        || low.startsWith("ad ")
                        || low.contains("shorts")
                        || isDangerousText(label);
                if (!junk) {
                    // Topmost real row wins; clickable + wider +
                    // taller break ties. Rows starting higher on
                    // screen are the first results.
                    double score = (screenH - r.top)
                            + (n.isClickable() ? 400 : 0)
                            + r.width() * 0.2
                            + Math.min(r.height(), 320 * density) * 0.3;
                    if (score > bestScore) {
                        bestScore = score;
                        bestRect = new Rect(r);
                    }
                }
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) stack.push(c);
            }
        }
        if (bestRect == null) return "notfound";
        // Gesture tap on the thumbnail/title area of the row.
        int x = bestRect.left + (int) (bestRect.width() * 0.38);
        int y = bestRect.top + (int) (bestRect.height() * 0.42);
        boolean ok = tap(x, y);
        if (ok) log(this, "প্রথম result-এ চাপ দিলাম");
        return ok ? "ok" : "notfound";
    }

    /** Longest visible text in a subtree (result-row title hunt). */
    private String subtreeLabel(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 4) return "";
        String best = "";
        if (!node.isPassword()) {
            CharSequence t = node.getText();
            if (t != null && t.toString().trim().length()
                    > best.length()) {
                best = t.toString().trim();
            }
            CharSequence d = node.getContentDescription();
            if (d != null && d.toString().trim().length()
                    > best.length()) {
                best = d.toString().trim();
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            String child = subtreeLabel(node.getChild(i), depth + 1);
            if (child.length() > best.length()) best = child;
        }
        return best;
    }

    // ---------- type ----------
    private AccessibilityNodeInfo findEditable(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 25) return null;
        if (node.isEditable() && node.isEnabled()) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo f = findEditable(node.getChild(i), depth + 1);
            if (f != null) return f;
        }
        return null;
    }

    /** Returns: "ok", "nofield", "password", "banking". */
    public String typeText(String text) {
        if (isBankingApp()) return "banking";
        AccessibilityNodeInfo field = null;
        try { field = findFocus(AccessibilityNodeInfo.FOCUS_INPUT); }
        catch (Exception ignored) { }
        if (field == null || !field.isEditable()) field = findEditable(root(), 0);
        if (field == null) return "nofield";
        if (field.isPassword()) return "password";
        field.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        field.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        String existing = field.getText() == null ? "" : field.getText().toString();
        // Hint text sometimes shows as text; only append short real text.
        String value = (existing.isEmpty() || existing.length() > 80)
                ? text : existing + (existing.endsWith(" ") ? "" : " ") + text;
        Bundle args = new Bundle();
        args.putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
        boolean ok = field.performAction(
                AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        if (ok) log(this, "লিখলাম (" + (text == null ? 0 : text.length()) + " অক্ষর)");
        return ok ? "ok" : "nofield";
    }

    /** True if a text input field is visible (chat/search box). */
    public boolean hasEditable() {
        return findEditable(root(), 0) != null;
    }

    /**
     * v4.0: set the input field to exactly this text (reply typing —
     * replaces any draft instead of appending).
     * Returns: "ok", "nofield", "password", "banking".
     */
    public String setTextExact(String text) {
        if (isBankingApp()) return "banking";
        AccessibilityNodeInfo field = null;
        try { field = findFocus(AccessibilityNodeInfo.FOCUS_INPUT); }
        catch (Exception ignored) { }
        if (field == null || !field.isEditable()) {
            field = findEditable(root(), 0);
        }
        if (field == null) return "nofield";
        if (field.isPassword()) return "password";
        field.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        field.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        Bundle args = new Bundle();
        args.putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                text);
        boolean ok = field.performAction(
                AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        if (ok) log(this, "লিখলাম (" + (text == null ? 0 : text.length()) + " অক্ষর)");
        return ok ? "ok" : "nofield";
    }

    /**
     * v4.0: press the chat Send button. Only called after Md said
     * "পাঠাও" (or his explicit auto-reply rule). Tries content
     * descriptions first — WhatsApp/Messenger/Telegram use icon
     * buttons labelled "Send".
     */
    public boolean clickSendButton() {
        if (isBankingApp()) return false;
        String[] labels = {"Send", "Send message", "পাঠান", "পাঠাও",
                "Send Message"};
        for (String label : labels) {
            if (clickExactText(label)) return true;
        }
        return false;
    }

    /** Click only an exact text/content-description match. */
    public boolean clickExactText(String target) {
        if (isBankingApp()) return false;
        AccessibilityNodeInfo node = findByText(root(), target, true, 0);
        if (node == null) return false;
        boolean ok = clickNode(node);
        if (ok) log(this, "চাপ দিলাম: " + target);
        return ok;
    }

    /**
     * v4.0: visible chat texts in reading order (top to bottom),
     * longer than readScreenTexts allows, UI junk skipped.
     */
    public List<String> readChatTexts(int max) {
        List<Object[]> found = new ArrayList<>();
        collectChat(root(), found, 0);
        found.sort((a, b) -> {
            int byTop = Integer.compare((Integer) a[0], (Integer) b[0]);
            return byTop != 0 ? byTop
                    : Integer.compare((Integer) a[1], (Integer) b[1]);
        });
        List<String> out = new ArrayList<>();
        for (Object[] row : found) {
            String t = (String) row[2];
            if (!out.isEmpty() && out.get(out.size() - 1).equals(t)) {
                continue;
            }
            out.add(t);
            if (out.size() >= max) break;
        }
        return out;
    }

    private void collectChat(AccessibilityNodeInfo node,
                             List<Object[]> out, int depth) {
        if (node == null || depth > 25 || out.size() > 300) return;
        if (!node.isPassword() && !node.isEditable()) {
            CharSequence cs = node.getText();
            if (cs != null) {
                String s = cs.toString().trim();
                String low = s.toLowerCase(Locale.ROOT);
                boolean junk = s.length() < 2 || s.length() > 400
                        || low.equals("online") || low.equals("typing...")
                        || low.contains("type a message")
                        || low.contains("মেসেজ লিখুন")
                        || low.equals("message") || low.equals("search")
                        || low.equals("খুঁজুন");
                if (!junk) {
                    Rect r = new Rect();
                    node.getBoundsInScreen(r);
                    out.add(new Object[]{r.top, r.left, s});
                }
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectChat(node.getChild(i), out, depth + 1);
        }
    }

    public boolean pressEnter() {
        if (Build.VERSION.SDK_INT >= 30) {
            AccessibilityNodeInfo field = null;
            try { field = findFocus(AccessibilityNodeInfo.FOCUS_INPUT); }
            catch (Exception ignored) { }
            if (field != null) {
                // 0x10000000 = ACTION_IME_ENTER (API 30+)
                if (field.performAction(0x10000000)) return true;
            }
        }
        return false;
    }

    // ---------- scroll / gestures / global ----------
    private AccessibilityNodeInfo findScrollable(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 25) return null;
        if (node.isScrollable()) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo f = findScrollable(node.getChild(i), depth + 1);
            if (f != null) return f;
        }
        return null;
    }

    public boolean scroll(boolean down) {
        AccessibilityNodeInfo s = findScrollable(root(), 0);
        if (s != null) {
            boolean ok = s.performAction(down
                    ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
            if (ok) {
                log(this, down ? "নিচে স্ক্রল করলাম" : "উপরে স্ক্রল করলাম");
                return true;
            }
        }
        int w = getResources().getDisplayMetrics().widthPixels;
        int h = getResources().getDisplayMetrics().heightPixels;
        boolean ok = down
                ? swipe(w / 2, (int) (h * 0.75), w / 2, (int) (h * 0.30), 350)
                : swipe(w / 2, (int) (h * 0.30), w / 2, (int) (h * 0.75), 350);
        if (ok) log(this, down ? "নিচে স্ক্রল করলাম" : "উপরে স্ক্রল করলাম");
        return ok;
    }

    public boolean tap(int x, int y) {
        Path p = new Path();
        p.moveTo(x, y);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 80))
                .build();
        return dispatchGesture(g, null, null);
    }

    public boolean swipe(int x1, int y1, int x2, int y2, long durationMs) {
        Path p = new Path();
        p.moveTo(x1, y1);
        p.lineTo(x2, y2);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(
                        p, 0, Math.max(50, durationMs)))
                .build();
        return dispatchGesture(g, null, null);
    }

    public boolean goBack() {
        boolean ok = performGlobalAction(GLOBAL_ACTION_BACK);
        if (ok) log(this, "পিছনে গেলাম");
        return ok;
    }

    public boolean goHome() {
        boolean ok = performGlobalAction(GLOBAL_ACTION_HOME);
        if (ok) log(this, "হোমে গেলাম");
        return ok;
    }

    public boolean goRecents() {
        boolean ok = performGlobalAction(GLOBAL_ACTION_RECENTS);
        if (ok) log(this, "Recent apps খুললাম");
        return ok;
    }

    /** Run a reply on the main thread (for worker-thread tasks). */
    public static void postMain(Runnable r) {
        new Handler(Looper.getMainLooper()).post(r);
    }
}
