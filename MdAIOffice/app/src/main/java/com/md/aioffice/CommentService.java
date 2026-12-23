package com.md.aioffice;

import android.accessibilityservice.AccessibilityService;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Roki (Instagram) / Bablu (Facebook) comment reader + approved-reply sender.
 *
 * Safety rules baked in:
 *  - Only ever acts inside Instagram / Facebook packages.
 *  - Password fields are never read or typed into.
 *  - Replies are sent ONLY from Store's approved queue (Boss tapped approve
 *    in the app first); this service never approves anything itself.
 *  - Batch limit + STOP come from Social.ReplyGate.
 *  - The comment input is verified to exist BEFORE a reply is popped from
 *    the queue, so a reply is never lost because the box was not open.
 */
public class CommentService extends AccessibilityService {

    public static CommentService instance;

    static final String ACTION_READ = "com.md.aioffice.action.READ_COMMENTS";
    static final String ACTION_STOP = "com.md.aioffice.action.STOP_REPLIES";

    private static final String PKG_IG = "com.instagram.android";
    private static final String PKG_FB = "com.facebook.katana";
    private static final String PKG_FB_LITE = "com.facebook.lite";

    private static final String CHANNEL_ID = "comment_service";
    private static final int NOTIF_ID = 7101;
    private static final int MAX_LINES = 400;
    private static final long FIRST_DELAY_MS = 1500;
    private static final long BETWEEN_SENDS_MS = 4000;
    private static final int MAX_INPUT_RETRIES = 10;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Social.ReplyGate gate = new Social.ReplyGate();

    private BroadcastReceiver receiver;
    private Button overlayButton;
    private WindowManager windowManager;

    private int lastAgent = Agents.ROKI;
    private String lastPackage = PKG_IG;

    private boolean sending = false;
    private boolean sendScheduled = false;
    private boolean awaitingManualPost = false;
    private boolean sendHalted = false;
    private boolean batchFullToastShown = false;
    private boolean draftToastShown = false;
    private int inputRetries = 0;
    private int batchGen = 0;
    private long lastSendAt = 0;
    private long lastQueueCheckAt = 0;

    // ------------------------------------------------------------ enabled?
    public static boolean isEnabled(Context ctx) {
        try {
            String flat = Settings.Secure.getString(
                    ctx.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (flat == null || flat.isEmpty()) return false;
            ComponentName mine = new ComponentName(ctx, CommentService.class);
            for (String part : flat.split(":")) {
                ComponentName cn = ComponentName.unflattenFromString(part.trim());
                if (cn != null && mine.equals(cn)) return true;
                // short form "pkg/.CommentService" fallback
                if (part.contains(ctx.getPackageName())
                        && part.contains("CommentService")) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private static int agentForPackage(String pkg) {
        if (PKG_IG.equals(pkg)) return Agents.ROKI;
        if (PKG_FB.equals(pkg) || PKG_FB_LITE.equals(pkg)) return Agents.BABLU;
        return -1;
    }

    // ------------------------------------------------------------ lifecycle
    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        registerActionReceiver();
        showOngoingNotification();
        showOverlayButton();
        toast("Roki/Bablu comment পড়তে ready 💬");
    }

    @Override
    public boolean onUnbind(Intent intent) {
        cleanup();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        cleanup();
        super.onDestroy();
    }

    private void cleanup() {
        handler.removeCallbacksAndMessages(null);
        removeOverlayButton();
        if (receiver != null) {
            try { unregisterReceiver(receiver); } catch (Exception ignored) {}
            receiver = null;
        }
        try {
            NotificationManager nm = (NotificationManager)
                    getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIF_ID);
        } catch (Exception ignored) {}
        if (instance == this) instance = null;
    }

    @Override
    public void onInterrupt() { /* nothing to interrupt */ }

    private void registerActionReceiver() {
        receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (i == null || i.getAction() == null) return;
                if (ACTION_READ.equals(i.getAction())) readComments();
                else if (ACTION_STOP.equals(i.getAction())) stopReplies();
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(ACTION_READ);
        f.addAction(ACTION_STOP);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(receiver, f);
            }
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------ notification
    private void showOngoingNotification() {
        try {
            NotificationManager nm = (NotificationManager)
                    getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID, "Comment পড়া (Roki/Bablu)",
                        NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("Roki আর Bablu comment পড়া ও approve করা reply পাঠানোর জন্য");
                nm.createNotificationChannel(ch);
            }
            Intent open = new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent openPi = PendingIntent.getActivity(this, 1, open,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            PendingIntent readPi = actionPendingIntent(ACTION_READ, 2);
            PendingIntent stopPi = actionPendingIntent(ACTION_STOP, 3);

            Notification.Builder b = Build.VERSION.SDK_INT
                    >= Build.VERSION_CODES.O
                    ? new Notification.Builder(this, CHANNEL_ID)
                    : new Notification.Builder(this);
            b.setSmallIcon(android.R.drawable.stat_notify_chat)
                    .setContentTitle("Md AI Office")
                    .setContentText("Roki/Bablu comment পড়তে ready")
                    .setContentIntent(openPi)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .addAction(android.R.drawable.ic_menu_view,
                            "💬 comment পড়ো", readPi)
                    .addAction(android.R.drawable.ic_menu_close_clear_cancel,
                            "⏹ reply থামাও", stopPi);
            nm.notify(NOTIF_ID, b.build());
        } catch (Exception ignored) {}
    }

    private PendingIntent actionPendingIntent(String action, int req) {
        Intent i = new Intent(action).setPackage(getPackageName());
        return PendingIntent.getBroadcast(this, req, i,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
    }

    // ------------------------------------------------------------ overlay
    private void showOverlayButton() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                    && !Settings.canDrawOverlays(this)) return;
            windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
            if (windowManager == null) return;

            Button btn = new Button(this);
            btn.setText("💬 পড়ো");
            btn.setTextColor(Color.WHITE);
            btn.setTextSize(14);
            btn.setAllCaps(false);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xE6FF2B40);
            bg.setCornerRadius(48f);
            btn.setBackground(bg);
            btn.setPadding(36, 18, 36, 18);
            btn.setOnClickListener(v -> readComments());

            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.END;
            lp.x = 24;
            lp.y = 220;
            windowManager.addView(btn, lp);
            overlayButton = btn;
        } catch (Exception ignored) {
            overlayButton = null; // overlay denied: notification still works
        }
    }

    private void removeOverlayButton() {
        try {
            if (overlayButton != null && windowManager != null) {
                windowManager.removeView(overlayButton);
            }
        } catch (Exception ignored) {}
        overlayButton = null;
    }

    // ------------------------------------------------------------ read comments
    void readComments() {
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            CharSequence pkgCs = root == null ? null : root.getPackageName();
            int agent = agentForPackage(
                    pkgCs == null ? "" : pkgCs.toString());
            if (agent < 0) {
                // Never parse some other app's screen into the inbox.
                toast("Boss, আগে Instagram/Facebook-এ comment screen "
                        + "খুলো, তারপর 💬 পড়ো চাপো।");
                return;
            }
            lastAgent = agent;
            lastPackage = pkgCs.toString();
            List<String> lines = new ArrayList<>();
            collectText(root, lines);
            List<Social.Comment> comments = Social.parseScreenText(lines);
            if (comments == null || comments.isEmpty()) {
                toast("Boss, comment পাইনি 😅 আগে Instagram/Facebook-এ "
                        + "comment screen খুলো, তারপর 💬 পড়ো চাপো।");
                return;
            }
            Store.saveCommentInbox(this, agent, comments);
            Store.logDay(this, agent, "comments_read", "", comments.size());
            toast(Agents.NAMES[agent] + ": " + comments.size()
                    + "টা comment পড়লাম 💬");
            Intent i = new Intent(this, AgentActivity.class)
                    .putExtra("agent", agent)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(i);
        } catch (Exception e) {
            toast("Boss, comment পড়তে সমস্যা হলো — আবার চেষ্টা করো।");
        }
    }

    private void collectText(AccessibilityNodeInfo node, List<String> out) {
        if (node == null || out.size() >= MAX_LINES) return;
        if (node.isPassword()) return; // never read password fields
        addLine(out, node.getText());
        CharSequence desc = node.getContentDescription();
        if (desc != null && node.getText() != null
                && desc.toString().trim().equals(
                        node.getText().toString().trim())) {
            // same as text: skip duplicate
        } else {
            addLine(out, desc);
        }
        for (int i = 0; i < node.getChildCount()
                && out.size() < MAX_LINES; i++) {
            collectText(node.getChild(i), out);
        }
    }

    private void addLine(List<String> out, CharSequence cs) {
        if (cs == null) return;
        String s = cs.toString().trim();
        if (s.isEmpty()) return;
        if (!out.isEmpty() && out.get(out.size() - 1).equals(s)) return;
        out.add(s);
    }

    // ------------------------------------------------------------ events
    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        try {
            if (event == null || event.getPackageName() == null) return;
            String pkg = event.getPackageName().toString();
            int agent = agentForPackage(pkg);
            if (agent < 0) return; // only Instagram / Facebook
            lastAgent = agent;
            lastPackage = pkg;
            if (event.getEventType()
                    == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                inputRetries = 0;
                draftToastShown = false;
            }
            if (awaitingManualPost) checkManualPosted();
            maybeAttemptSend();
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------ reply sending
    private void maybeAttemptSend() {
        if (sending || sendScheduled || awaitingManualPost || sendHalted) return;
        if (gate.isStopped()) return;
        long now = System.currentTimeMillis();
        if (now - lastQueueCheckAt < 800) return;
        lastQueueCheckAt = now;
        int queued = Store.replyQueueSize(this);
        if (queued <= 0) {
            if (gate.sentThisBatch() > 0) gate.resetBatch();
            batchFullToastShown = false;
            return;
        }
        if (gate.sentThisBatch() >= Social.MAX_REPLY_BATCH) {
            if (!batchFullToastShown) {
                batchFullToastShown = true;
                toast("Boss, এই batch-এ " + Social.MAX_REPLY_BATCH
                        + "টা reply হয়ে গেছে — বাকিগুলো পরে approve করো।");
            }
            return;
        }
        long wait = Math.max(FIRST_DELAY_MS,
                BETWEEN_SENDS_MS - (now - lastSendAt));
        if (lastSendAt == 0) wait = FIRST_DELAY_MS;
        sendScheduled = true;
        final int gen = batchGen;
        handler.postDelayed(() -> {
            sendScheduled = false;
            attemptSend(gen);
        }, wait);
    }

    private void attemptSend(final int gen) {
        if (sending || gen != batchGen || gate.isStopped()
                || awaitingManualPost || sendHalted) return;
        if (Store.replyQueueSize(this) <= 0) return;
        sending = true;
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) { scheduleRetry(gen); return; }
            CharSequence pkgCs = root.getPackageName();
            String pkg = pkgCs == null ? "" : pkgCs.toString();
            if (agentForPackage(pkg) < 0) return; // not IG/FB: wait for event
            // Never send Roki's reply on Facebook or Bablu's on Instagram.
            if (Store.peekApprovedReplyAgent(this) != agentForPackage(pkg)) {
                return;
            }

            // Verify the comment box exists BEFORE popping a reply.
            AccessibilityNodeInfo input = findCommentInput(root);
            if (input == null) { scheduleRetry(gen); return; }
            if (input.isPassword()) return;
            String existing = nodeText(input);
            if (!existing.isEmpty() && !isPlaceholder(existing)) {
                if (!draftToastShown) {
                    draftToastShown = true;
                    toast("Boss, comment box-এ লেখা আছে — আগে সেটা "
                            + "পাঠাও বা মুছো, তারপর reply যাবে।");
                }
                return;
            }

            String[] popped = Store.popApprovedReply(this);
            if (popped == null) return;
            final int agent = parseAgent(popped[0]);
            final String reply = popped[1] == null ? "" : popped[1].trim();
            if (!gate.canSend(Social.ReplyState.APPROVED, reply)) {
                toast("Boss, একটা reply নিরাপদ মনে হয়নি, পাঠাইনি।");
                return;
            }

            input.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            if (!setNodeText(input, reply)) {
                sendHalted = true;
                toast("Boss, comment box-এ reply লিখতে পারলাম না — "
                        + "⏹ থামিয়ে আবার approve করো।");
                return;
            }
            // Give the app a moment to show the Post/Send button.
            handler.postDelayed(() -> clickSend(agent, reply, gen), 700);
        } catch (Exception e) {
            // never crash the service; next event will retry
        } finally {
            sending = false;
        }
    }

    private void clickSend(int agent, String reply, int gen) {
        try {
            if (gen != batchGen) { // Boss pressed STOP meanwhile
                toast("⏹ থামিয়ে দিলাম Boss — লেখা reply-টা box-এ রইলো।");
                return;
            }
            AccessibilityNodeInfo root = getRootInActiveWindow();
            AccessibilityNodeInfo input = root == null
                    ? null : findCommentInput(root);
            AccessibilityNodeInfo send = root == null
                    ? null : findSendNode(root, input);
            boolean clicked = send != null && clickNodeOrParent(send);
            if (clicked) {
                gate.markSent();
                lastSendAt = System.currentTimeMillis();
                inputRetries = 0;
                Store.logDay(this, agent, "replies_sent", "", 1);
                toast("✅ " + Agents.NAMES[agent] + " reply পাঠালো ("
                        + gate.sentThisBatch() + "/"
                        + Social.MAX_REPLY_BATCH + ")");
                if (Store.replyQueueSize(this) <= 0) {
                    gate.resetBatch();
                    batchFullToastShown = false;
                } else {
                    lastQueueCheckAt = 0;
                    maybeAttemptSend();
                }
            } else {
                // Typed but not posted: leave it for Boss, send nothing more
                // until the box is empty again (he tapped Post himself).
                awaitingManualPost = true;
                toast("Boss, reply লিখে দিলাম — Post বোতামটা তুমি চাপো 🙏");
            }
        } catch (Exception ignored) {}
    }

    private void checkManualPosted() {
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return;
            CharSequence pkgCs = root.getPackageName();
            if (agentForPackage(pkgCs == null ? "" : pkgCs.toString()) < 0) {
                return;
            }
            AccessibilityNodeInfo input = findCommentInput(root);
            String text = input == null ? "" : nodeText(input);
            if (input == null || text.isEmpty() || isPlaceholder(text)) {
                awaitingManualPost = false;
                lastSendAt = System.currentTimeMillis();
                lastQueueCheckAt = 0;
            }
        } catch (Exception ignored) {}
    }

    private void scheduleRetry(int gen) {
        if (inputRetries >= MAX_INPUT_RETRIES) {
            if (inputRetries == MAX_INPUT_RETRIES) {
                inputRetries++;
                toast("Boss, comment box পাইনি — comment screen খুলে রাখো, "
                        + "approve করা reply তাহলেই যাবে।");
            }
            return;
        }
        inputRetries++;
        sendScheduled = true;
        handler.postDelayed(() -> {
            sendScheduled = false;
            attemptSend(gen);
        }, 3000);
    }

    void stopReplies() {
        batchGen++;               // invalidate any in-flight send
        gate.stop();
        Store.clearReplyQueue(this);
        handler.removeCallbacksAndMessages(null);
        sendScheduled = false;
        awaitingManualPost = false;
        sendHalted = false;
        batchFullToastShown = false;
        inputRetries = 0;
        gate.resetBatch();        // queue is empty: next approval = new batch
        toast("⏹ reply থামিয়ে দিলাম Boss।");
    }

    // ------------------------------------------------------------ node finding
    private AccessibilityNodeInfo findCommentInput(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> editables = new ArrayList<>();
        collectEditables(root, editables);
        AccessibilityNodeInfo best = null;
        int bestScore = -1;
        for (AccessibilityNodeInfo n : editables) {
            int score = 0;
            String hint = lower(n.getHintText());
            String desc = lower(n.getContentDescription());
            String id = lower(n.getViewIdResourceName());
            String all = hint + " " + desc + " " + id;
            if (all.contains("comment") || all.contains("মন্তব্য")) score += 4;
            if (all.contains("reply")) score += 3;
            if (all.contains("write") || all.contains("লিখুন")
                    || all.contains("add")) score += 1;
            if (n.isFocused()) score += 2;
            if (score > bestScore) { bestScore = score; best = n; }
        }
        return best;
    }

    private void collectEditables(AccessibilityNodeInfo node,
                                  List<AccessibilityNodeInfo> out) {
        if (node == null || out.size() > 20) return;
        if (node.isPassword()) return;
        CharSequence cls = node.getClassName();
        boolean editText = cls != null
                && cls.toString().contains("EditText");
        if (node.isEditable() && (editText || node.isVisibleToUser())) {
            out.add(node);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectEditables(node.getChild(i), out);
        }
    }

    private AccessibilityNodeInfo findSendNode(AccessibilityNodeInfo root,
                                               AccessibilityNodeInfo input) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        collectAll(root, all, 600);
        String[] exact = {"post", "send", "পাঠাও", "comment", "reply"};
        // 1) labelled send/post button (clickable itself or via parent)
        for (String word : exact) {
            for (AccessibilityNodeInfo n : all) {
                if (n == input || n.isPassword()) continue;
                String label = (lower(n.getText()) + " "
                        + lower(n.getContentDescription())).trim();
                if (label.equals(word) && isClickableChain(n)) return n;
            }
        }
        for (AccessibilityNodeInfo n : all) {
            if (n == input || n.isPassword()) continue;
            String label = (lower(n.getText()) + " "
                    + lower(n.getContentDescription())).trim();
            if ((label.contains("post") || label.contains("send")
                    || label.contains("পাঠাও")) && isClickableChain(n)) {
                return n;
            }
        }
        // 2) small clickable at the right end of the comment box (arrow icon)
        if (input != null) {
            Rect in = new Rect();
            input.getBoundsInScreen(in);
            float density = getResources().getDisplayMetrics().density;
            AccessibilityNodeInfo best = null;
            int bestDist = Integer.MAX_VALUE;
            for (AccessibilityNodeInfo n : all) {
                if (n == input || !n.isClickable() || n.isPassword()
                        || !n.isVisibleToUser()) continue;
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                if (r.isEmpty() || r.width() > 90 * density
                        || r.height() > 90 * density) continue;
                int cy = r.centerY();
                if (cy < in.top - 20 * density
                        || cy > in.bottom + 20 * density) continue;
                if (r.centerX() < in.right - 56 * density) continue;
                int dist = Math.abs(r.centerX() - in.right)
                        + Math.abs(cy - in.centerY());
                if (dist < bestDist) { bestDist = dist; best = n; }
            }
            return best;
        }
        return null;
    }

    private void collectAll(AccessibilityNodeInfo node,
                            List<AccessibilityNodeInfo> out, int cap) {
        if (node == null || out.size() >= cap) return;
        if (node.isPassword()) return;
        out.add(node);
        for (int i = 0; i < node.getChildCount() && out.size() < cap; i++) {
            collectAll(node.getChild(i), out, cap);
        }
    }

    private boolean isClickableChain(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i < 4 && cur != null; i++) {
            if (cur.isClickable()) return true;
            cur = cur.getParent();
        }
        return false;
    }

    private boolean clickNodeOrParent(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i < 4 && cur != null; i++) {
            if (cur.isClickable()
                    && cur.performAction(
                            AccessibilityNodeInfo.ACTION_CLICK)) {
                return true;
            }
            cur = cur.getParent();
        }
        return false;
    }

    private boolean setNodeText(AccessibilityNodeInfo input, String text) {
        Bundle args = new Bundle();
        args.putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                text);
        if (input.performAction(
                AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            return true;
        }
        // Fallback: focus + paste. (Overwrites the clipboard.)
        try {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm == null) return false;
            cm.setPrimaryClip(ClipData.newPlainText("reply", text));
            input.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            input.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            return input.performAction(AccessibilityNodeInfo.ACTION_PASTE);
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------ helpers
    private int parseAgent(String s) {
        try {
            int a = Integer.parseInt(s);
            if (a == Agents.ROKI || a == Agents.BABLU) return a;
        } catch (Exception ignored) {}
        return lastAgent;
    }

    private static String nodeText(AccessibilityNodeInfo n) {
        CharSequence t = n.getText();
        return t == null ? "" : t.toString().trim();
    }

    private static boolean isPlaceholder(String s) {
        String l = s.toLowerCase(Locale.ROOT);
        return l.startsWith("add a comment")
                || l.startsWith("write a comment")
                || l.startsWith("write a reply")
                || l.startsWith("comment as")
                || l.startsWith("মন্তব্য লিখুন")
                || l.startsWith("reply to");
    }

    private static String lower(CharSequence cs) {
        return cs == null ? "" : cs.toString().trim().toLowerCase(Locale.ROOT);
    }

    private void toast(String msg) {
        try {
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        } catch (Exception ignored) {}
    }
}
