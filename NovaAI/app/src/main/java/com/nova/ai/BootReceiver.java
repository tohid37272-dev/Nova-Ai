package com.nova.ai;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * v5.0 — after phone restart / app update / swipe-away restart alarm:
 * re-arm reminders, and resume ALWAYS-ON voice. Android 12+/14 may
 * refuse to start a microphone foreground service from boot — then a
 * tap-to-resume notification is posted instead (one tap opens NOVA,
 * which starts always-on from the foreground; stated honestly to Md,
 * this is an Android rule that cannot be bypassed).
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        if (WakeWordService.ACTION_RESTART.equals(action)) {
            // Swipe-away / kill watchdog alarm.
            if (WakeWordService.isEnabled(ctx)
                    && WakeWordService.hasMicPermission(ctx)
                    && !WakeWordService.isRunning()) {
                if (!WakeWordService.start(ctx)) {
                    WakeWordService.notifyResume(ctx);
                }
            }
            return;
        }
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            Reminders.rescheduleAll(ctx);
            Routines.rescheduleAll(ctx);
            PrayerTimes.reschedule(ctx);
            if (FloatingBubbleService.isEnabled(ctx)
                    && FloatingBubbleService.canDraw(ctx)) {
                FloatingBubbleService.start(ctx);
            }
            // Always-on is ON by default (v5.0): resume it unless Md
            // explicitly turned it off.
            if (WakeWordService.isEnabled(ctx)
                    && WakeWordService.hasMicPermission(ctx)) {
                if (!WakeWordService.start(ctx)) {
                    WakeWordService.notifyResume(ctx);
                }
            }
        }
    }
}
