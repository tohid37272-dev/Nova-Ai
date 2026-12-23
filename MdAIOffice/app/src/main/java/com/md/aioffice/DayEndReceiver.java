package com.md.aioffice;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

/** Fires at the day-end meeting time: notify Boss, then set tomorrow. */
public class DayEndReceiver extends BroadcastReceiver {

    private static final String CHANNEL_ID = "day_end_meeting";
    private static final int NOTIF_ID = 7202;

    @Override
    public void onReceive(Context ctx, Intent intent) {
        try {
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    NotificationChannel ch = new NotificationChannel(
                            CHANNEL_ID, "দিন শেষের meeting",
                            NotificationManager.IMPORTANCE_HIGH);
                    ch.setDescription(
                            "প্রতিদিনের শেষে Roki, Bablu, Tuktuk, Edi-র report meeting");
                    nm.createNotificationChannel(ch);
                }
                Intent open = new Intent(ctx, MeetingActivity.class)
                        .putExtra("day_end", true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                PendingIntent pi = PendingIntent.getActivity(ctx, 1, open,
                        PendingIntent.FLAG_UPDATE_CURRENT
                                | PendingIntent.FLAG_IMMUTABLE);
                Notification.Builder b = Build.VERSION.SDK_INT
                        >= Build.VERSION_CODES.O
                        ? new Notification.Builder(ctx, CHANNEL_ID)
                        : new Notification.Builder(ctx);
                b.setSmallIcon(android.R.drawable.ic_dialog_info)
                        .setContentTitle("Boss, দিন শেষের meeting 🌙")
                        .setContentText("Roki, Bablu, Tuktuk, Edi — সবার "
                                + "আজকের report ready। Meeting-এ আসো!")
                        .setStyle(new Notification.BigTextStyle().bigText(
                                "Roki, Bablu, Tuktuk, Edi — সবার আজকের "
                                + "report ready। কে কয়টা comment পড়লো, "
                                + "reply দিলো, upload করলো — সব শুনে নাও Boss।"))
                        .setContentIntent(pi)
                        .setAutoCancel(true);
                if (Build.VERSION.SDK_INT >= 33
                        && ctx.checkSelfPermission(
                                Manifest.permission.POST_NOTIFICATIONS)
                                != PackageManager.PERMISSION_GRANTED) {
                    // Permission not granted yet: post anyway, the system
                    // simply drops it until Boss allows notifications.
                }
                nm.notify(NOTIF_ID, b.build());
            }
        } catch (Exception ignored) {}
        // Always set tomorrow's meeting, even if the notification failed.
        MeetingAlarm.schedule(ctx);
    }
}
