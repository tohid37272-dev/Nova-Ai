package com.nova.ai;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * NOVA AI v3.9 — foreground service while a big task runs, so the task
 * survives switching apps. Notification shows progress + Stop button.
 */
public class BigTaskService extends Service {

    private static final String CHANNEL = "nova_big_task";
    private static final int NOTIF_ID = 3901;
    public static final String ACTION_STOP = "com.nova.ai.BIG_TASK_STOP";
    private static BigTaskService instance;

    public static void start(Context ctx) {
        try {
            Intent i = new Intent(ctx, BigTaskService.class);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (Exception ignored) { }
    }

    public static void update(Context ctx, String title, String text) {
        if (instance != null) {
            instance.show(title, text);
        } else {
            start(ctx);
        }
    }

    public static void stop(Context ctx) {
        try { ctx.stopService(new Intent(ctx, BigTaskService.class)); }
        catch (Exception ignored) { }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        ensureChannel();
        show("🎯 বড় কাজ চলছে", BigTaskEngine.status());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            BigTaskEngine.cancel();
            stopSelf();
            return START_NOT_STICKY;
        }
        show("🎯 বড় কাজ চলছে", BigTaskEngine.status());
        if (!BigTaskEngine.isRunning()) { stopSelf(); return START_NOT_STICKY; }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL,
                "NOVA বড় কাজ", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("বড় কাজ চলার সময় progress দেখায়");
        nm.createNotificationChannel(ch);
    }

    private void show(String title, String text) {
        try {
            Intent open = new Intent(this, BigTaskActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= 23
                            ? PendingIntent.FLAG_IMMUTABLE : 0);
            PendingIntent openPi = PendingIntent.getActivity(
                    this, 1, open, piFlags);
            Intent stop = new Intent(this, BigTaskService.class);
            stop.setAction(ACTION_STOP);
            PendingIntent stopPi = PendingIntent.getService(
                    this, 2, stop, piFlags);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CHANNEL)
                    : new Notification.Builder(this);
            b.setSmallIcon(R.drawable.nova_icon)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(openPi)
                    .setOngoing(true)
                    .addAction(android.R.drawable.ic_media_pause,
                            "থামো (Stop)", stopPi);
            Notification n = b.build();
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, n,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Exception ignored) { }
    }
}
