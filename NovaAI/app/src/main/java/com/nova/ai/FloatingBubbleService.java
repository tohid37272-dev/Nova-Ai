package com.nova.ai;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.Animation;
import android.view.animation.ScaleAnimation;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * v3.2: floating red N bubble over other apps (SYSTEM_ALERT_WINDOW).
 * Drag to move, tap for quick panel (Voice / Chat / Vision),
 * long-press to hide. Works alongside background "Hey Nova" listening.
 */
public class FloatingBubbleService extends Service {

    private static final String CHANNEL_ID = "nova_bubble";
    private static volatile boolean running = false;

    private WindowManager wm;
    private View bubble;
    private boolean orbStyle = false;
    private LinearLayout panel;
    private WindowManager.LayoutParams bubbleParams;
    private WindowManager.LayoutParams panelParams;

    public static boolean isRunning() { return running; }

    public static boolean isEnabled(Context ctx) {
        return ctx.getSharedPreferences(SettingsActivity.PREFS, Context.MODE_PRIVATE)
                .getBoolean(SettingsActivity.KEY_FLOATING, false);
    }

    /** v3.4: "bubble" (small N) or "orb" (big floating planet character). */
    public static String style(Context ctx) {
        String st = ctx.getSharedPreferences(SettingsActivity.PREFS,
                Context.MODE_PRIVATE)
                .getString(SettingsActivity.KEY_FLOAT_STYLE, "bubble");
        return "orb".equals(st) ? "orb" : "bubble";
    }

    public static void setStyle(Context ctx, String style) {
        ctx.getSharedPreferences(SettingsActivity.PREFS, Context.MODE_PRIVATE)
                .edit().putString(SettingsActivity.KEY_FLOAT_STYLE,
                        "orb".equals(style) ? "orb" : "bubble").apply();
    }

    public static void setEnabled(Context ctx, boolean on) {
        ctx.getSharedPreferences(SettingsActivity.PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(SettingsActivity.KEY_FLOATING, on).apply();
    }

    public static boolean canDraw(Context ctx) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx);
    }

    public static boolean start(Context ctx) {
        if (!canDraw(ctx)) return false;
        try {
            Intent i = new Intent(ctx, FloatingBubbleService.class);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Stop the service but keep the enabled flag (style switch restart). */
    public static void stopServiceOnly(Context ctx) {
        try { ctx.stopService(new Intent(ctx, FloatingBubbleService.class)); }
        catch (Exception ignored) { }
    }

    public static void stop(Context ctx) {
        setEnabled(ctx, false);
        try { ctx.stopService(new Intent(ctx, FloatingBubbleService.class)); }
        catch (Exception ignored) { }
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        if (!startForegroundWithNotification()) {
            running = false;
            stopSelf();
            return;
        }
        running = true;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        showBubble();
    }

    private boolean startForegroundWithNotification() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                    NotificationChannel ch = new NotificationChannel(
                            CHANNEL_ID, "NOVA Bubble", NotificationManager.IMPORTANCE_LOW);
                    ch.setDescription("Floating NOVA bubble");
                    nm.createNotificationChannel(ch);
                }
            }
            Intent open = new Intent(this, MainActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getActivity(this, 7101, open, flags);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CHANNEL_ID)
                    : new Notification.Builder(this);
            Notification n = b.setSmallIcon(R.drawable.nova_icon)
                    .setContentTitle("NOVA bubble চালু")
                    .setContentText("চাপ দিলে Voice Call / Chat / Camera")
                    .setContentIntent(pi)
                    .setOngoing(true)
                    // v3.4 quick actions
                    .addAction(new Notification.Action.Builder(
                            null, "🎙 Voice", quickPi("voicecall", 7201)).build())
                    .addAction(new Notification.Action.Builder(
                            null, "💬 Chat", quickPi("chat", 7202)).build())
                    .addAction(new Notification.Action.Builder(
                            null, "📷 Camera", quickPi("vision", 7203)).build())
                    .build();
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(7102, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(7102, n);
            }
            return true;
        } catch (Exception ignored) { return false; }
    }

    private PendingIntent quickPi(String action, int requestCode) {
        Intent i = new Intent(this, MainActivity.class);
        i.setAction("com.nova.ai.action.QUICK_" + action);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        i.putExtra("nova_action", action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(this, requestCode, i, flags);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private int overlayType() {
        return Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private void showBubble() {
        orbStyle = "orb".equals(style(this));
        if (orbStyle) {
            // v3.4 floating orb character: NOVA's own red planet standing
            // over the home screen / other apps (same design/assets).
            LinearLayout orbBox = new LinearLayout(this);
            orbBox.setOrientation(LinearLayout.VERTICAL);
            orbBox.setGravity(Gravity.CENTER_HORIZONTAL);
            ImageView planet = new ImageView(this);
            planet.setImageResource(R.drawable.nova_planet);
            planet.setLayoutParams(new LinearLayout.LayoutParams(dp(118), dp(118)));
            orbBox.addView(planet);
            TextView name = new TextView(this);
            name.setText("NOVA");
            name.setTextColor(Color.WHITE);
            name.setTextSize(13);
            name.setTypeface(name.getTypeface(), android.graphics.Typeface.BOLD);
            name.setGravity(Gravity.CENTER);
            name.setBackgroundResource(R.drawable.glass_card);
            name.setPadding(dp(14), dp(3), dp(14), dp(3));
            orbBox.addView(name);
            ScaleAnimation breathe = new ScaleAnimation(1.0f, 1.06f, 1.0f, 1.06f,
                    Animation.RELATIVE_TO_SELF, 0.5f,
                    Animation.RELATIVE_TO_SELF, 0.5f);
            breathe.setDuration(2600);
            breathe.setRepeatMode(Animation.REVERSE);
            breathe.setRepeatCount(Animation.INFINITE);
            planet.startAnimation(breathe);
            bubble = orbBox;
        } else {
            ImageView img = new ImageView(this);
            img.setImageResource(R.drawable.nova_avatar);
            bubble = img;
        }
        bubble.setContentDescription("NOVA floating");
        int w = orbStyle ? dp(128) : dp(62);
        int h = orbStyle ? dp(152) : dp(62);
        bubbleParams = new WindowManager.LayoutParams(
                w, h, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        bubbleParams.gravity = Gravity.TOP | Gravity.START;
        bubbleParams.x = getResources().getDisplayMetrics().widthPixels - w - dp(16);
        bubbleParams.y = dp(220);

        bubble.setOnTouchListener(new View.OnTouchListener() {
            private int startX, startY;
            private float touchX, touchY;
            private long downAt;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = bubbleParams.x;
                        startY = bubbleParams.y;
                        touchX = e.getRawX();
                        touchY = e.getRawY();
                        downAt = System.currentTimeMillis();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (e.getRawX() - touchX);
                        int dy = (int) (e.getRawY() - touchY);
                        if (Math.abs(dx) > dp(8) || Math.abs(dy) > dp(8)) moved = true;
                        bubbleParams.x = startX + dx;
                        bubbleParams.y = startY + dy;
                        try { wm.updateViewLayout(bubble, bubbleParams); }
                        catch (Exception ignored) { }
                        return true;
                    case MotionEvent.ACTION_UP:
                        long held = System.currentTimeMillis() - downAt;
                        if (!moved && held > 650) {
                            // Long-press: menu panel (with hide inside).
                            togglePanel();
                        } else if (!moved) {
                            if (orbStyle) openVoiceCall();
                            else togglePanel();
                        } else {
                            snapToEdge();
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });
        try { wm.addView(bubble, bubbleParams); }
        catch (Exception e) { stopSelf(); }
    }

    private void openVoiceCall() {
        hidePanel();
        Intent i = new Intent(this, VoiceConversationActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try { startActivity(i); }
        catch (Exception e) {
            Toast.makeText(this, "NOVA খুলতে পারলাম না", Toast.LENGTH_SHORT).show();
        }
    }

    private void snapToEdge() {
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int bw = orbStyle ? dp(128) : dp(62);
        bubbleParams.x = bubbleParams.x + bw / 2 < screenW / 2
                ? dp(8) : screenW - bw - dp(8);
        bubbleParams.y = Math.max(dp(40),
                Math.min(bubbleParams.y, getResources().getDisplayMetrics().heightPixels - dp(120)));
        try { wm.updateViewLayout(bubble, bubbleParams); }
        catch (Exception ignored) { }
    }

    private Button panelBtn(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        b.setBackgroundResource(R.drawable.glass_card);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(50));
        lp.setMargins(0, dp(6), 0, 0);
        b.setLayoutParams(lp);
        return b;
    }

    private void togglePanel() {
        if (panel != null) { hidePanel(); return; }
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundResource(R.drawable.glass_card);
        panel.setPadding(dp(16), dp(14), dp(16), dp(14));
        TextView title = new TextView(this);
        title.setText("NOVA AI");
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        panel.addView(title);
        Button call = panelBtn("📞 Voice Call — কথা বলো");
        call.setOnClickListener(v -> openVoiceCall());
        panel.addView(call);
        Button voice = panelBtn("🎙 Voice — একটা command");
        voice.setOnClickListener(v -> openMain("voice"));
        panel.addView(voice);
        Button chat = panelBtn("💬 Chat — লিখে বলো");
        chat.setOnClickListener(v -> openMain("chat"));
        panel.addView(chat);
        Button vision = panelBtn("👁 Vision — ছবি দেখো");
        vision.setOnClickListener(v -> openMain("vision"));
        panel.addView(vision);
        Button screen = panelBtn("🖼 এই স্ক্রিন বোঝাও");
        screen.setOnClickListener(v -> openMain("screen"));
        panel.addView(screen);
        Button menu = panelBtn("☰ Menu — সব feature");
        menu.setOnClickListener(v -> openMain("menu"));
        panel.addView(menu);
        Button hide = panelBtn("🙈 লুকিয়ে ফেলো");
        hide.setOnClickListener(v -> {
            Toast.makeText(this,
                    "লুকানো হলো — Settings থেকে আবার চালু করো",
                    Toast.LENGTH_LONG).show();
            stop(this);
            stopSelf();
        });
        panel.addView(hide);
        Button close = panelBtn("✕ বন্ধ করো");
        close.setOnClickListener(v -> hidePanel());
        panel.addView(close);

        panelParams = new WindowManager.LayoutParams(
                dp(230), WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        panelParams.gravity = Gravity.TOP | Gravity.START;
        int screenW = getResources().getDisplayMetrics().widthPixels;
        panelParams.x = Math.max(dp(8), Math.min(bubbleParams.x - dp(160), screenW - dp(238)));
        int screenH = getResources().getDisplayMetrics().heightPixels;
        panelParams.y = Math.max(dp(40), Math.min(bubbleParams.y - dp(40), screenH - dp(430)));
        try { wm.addView(panel, panelParams); }
        catch (Exception e) { panel = null; }
    }

    private void hidePanel() {
        if (panel != null) {
            try { wm.removeView(panel); } catch (Exception ignored) { }
            panel = null;
        }
    }

    private void openMain(String action) {
        hidePanel();
        Intent i = new Intent(this, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        i.putExtra("nova_action", action);
        try { startActivity(i); }
        catch (Exception e) {
            Toast.makeText(this, "NOVA খুলতে পারলাম না", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        hidePanel();
        if (bubble != null) {
            bubble.clearAnimation();
            try { wm.removeView(bubble); } catch (Exception ignored) { }
            bubble = null;
        }
        super.onDestroy();
    }
}
