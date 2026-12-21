package com.nova.ai;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * After the phone restarts: re-arm reminders, and if background listening
 * ("Hey Nova") was on, try to restart it. Android 12+/14 may refuse to
 * start a microphone foreground service from boot — then a tap-to-resume
 * notification is posted instead (one tap opens NOVA, which restarts it).
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            Reminders.rescheduleAll(ctx);
            Routines.rescheduleAll(ctx);
            PrayerTimes.reschedule(ctx);
            if (FloatingBubbleService.isEnabled(ctx)
                    && FloatingBubbleService.canDraw(ctx)) {
                FloatingBubbleService.start(ctx);
            }
            if (WakeWordService.isEnabled(ctx)) {
                if (!WakeWordService.start(ctx)) {
                    WakeWordService.notifyResume(ctx);
                }
            }
        }
    }
}
