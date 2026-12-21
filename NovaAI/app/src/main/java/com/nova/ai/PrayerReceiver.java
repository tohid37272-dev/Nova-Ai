package com.nova.ai;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** v3.3: prayer reminder notification, 10 minutes before the waqt. */
public class PrayerReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        String name = intent.getStringExtra("name");
        long waqtAt = intent.getLongExtra("waqt_at", 0);
        if (name == null) name = "নামাজ";
        String time = waqtAt > 0
                ? new SimpleDateFormat("hh:mm a", Locale.US).format(new Date(waqtAt)) : "";
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(
                    "nova_prayer", "NOVA নামাজের সময়", NotificationManager.IMPORTANCE_HIGH));
        }
        Intent open = new Intent(ctx, FeaturesActivity.class);
        open.putExtra("screen", "prayer");
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(ctx, 7100, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, "nova_prayer")
                : new Notification.Builder(ctx);
        b.setSmallIcon(R.drawable.nova_icon)
                .setContentTitle("🕌 " + name + " নামাজের সময় কাছে")
                .setContentText(name + " " + time + " — আর ১০ মিনিট বাকি")
                .setAutoCancel(true)
                .setContentIntent(pi);
        try { nm.notify(7100, b.build()); } catch (Exception ignored) { }
        PrayerTimes.reschedule(ctx);
    }
}
