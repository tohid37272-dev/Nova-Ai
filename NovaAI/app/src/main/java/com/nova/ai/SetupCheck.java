package com.nova.ai;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.PowerManager;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;

/**
 * v4.5 — one Setup check (plan v4.5): every permission/switch
 * hands-free needs, in one place, each with status + fix route.
 * Menu → ✅ Setup চেক, or voice: "setup ঠিক আছে কিনা বলো".
 */
public class SetupCheck {

    public static class Item {
        public final String key;
        public final String label;
        public final boolean ok;
        public final String fixHint;

        Item(String key, String label, boolean ok, String fixHint) {
            this.key = key;
            this.label = label;
            this.ok = ok;
            this.fixHint = fixHint;
        }
    }

    private static boolean perm(Context ctx, String p) {
        return ctx.checkSelfPermission(p)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean batteryUnrestricted(Context ctx) {
        try {
            PowerManager pm = (PowerManager)
                    ctx.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(
                    ctx.getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    public static List<Item> items(Context ctx) {
        List<Item> out = new ArrayList<>();
        out.add(new Item("mic", "🎙 Mic permission",
                perm(ctx, Manifest.permission.RECORD_AUDIO),
                "Allow চাপ দাও — না হলে voice শুনবে না"));
        out.add(new Item("notif_perm", "🔔 Notification permission",
                android.os.Build.VERSION.SDK_INT < 33
                        || perm(ctx, Manifest.permission.POST_NOTIFICATIONS),
                "Allow করো — 🔴 NOVA শুনছে notification দেখাবে"));
        out.add(new Item("bg", "🔴 সবসময় শুনবে (অ্যাপের বাইরেও)",
                WakeWordService.isEnabled(ctx)
                        && WakeWordService.hasMicPermission(ctx)
                        && !WakeWordService.isPaused(ctx),
                "Menu → 🎙 সবসময় শুনবে থেকে চালু করো"));
        out.add(new Item("notif_access", "🔔 Notification access",
                DeviceControl.hasNotificationAccess(ctx),
                "Settings-এ NOVA AI Allow করো — গান/notification/কল জানানো"));
        out.add(new Item("access", "🖐 অ্যাপ কন্ট্রোল (Accessibility)",
                NovaAccessibilityService.isEnabled(ctx),
                "Installed apps → NOVA AI → On → Allow — গান auto-play, lock, screenshot"));
        out.add(new Item("battery", "🔋 Battery unrestricted",
                batteryUnrestricted(ctx),
                "NOVA-কে battery saver থেকে ছাড় দাও — না হলে সবসময় শোনা মরে যেতে পারে"));
        out.add(new Item("contacts", "👥 Contacts",
                perm(ctx, Manifest.permission.READ_CONTACTS),
                "Allow করো — নাম বলে কল/SMS"));
        out.add(new Item("call", "📞 সরাসরি কল",
                perm(ctx, Manifest.permission.CALL_PHONE),
                "Allow করো — না থাকলে dialer খুলবে"));
        out.add(new Item("answer", "📞 মুখে কল ধরা/কাটা",
                perm(ctx, Manifest.permission.ANSWER_PHONE_CALLS),
                "Allow করো — কল ধরো/কেটে দাও"));
        out.add(new Item("sms", "📩 SMS পাঠানো + পড়া",
                perm(ctx, Manifest.permission.SEND_SMS)
                        && perm(ctx, Manifest.permission.READ_SMS),
                "Allow করো — SMS মুখে পাঠানো/পড়া"));
        out.add(new Item("dnd", "🔕 বিরক্ত করো না (DND) access",
                PhoneControl.dndAccess(ctx),
                "Settings-এ NOVA AI Allow করো"));
        out.add(new Item("brightness", "🔆 Brightness বদলানোর access",
                PhoneControl.canWriteSettings(ctx),
                "Settings-এ NOVA AI Allow করো"));
        return out;
    }

    /** Spoken summary: what is ready, what is missing, where to fix. */
    public static String spokenSummary(Context ctx) {
        List<Item> items = items(ctx);
        List<String> missing = new ArrayList<>();
        for (Item it : items) if (!it.ok) missing.add(it.label);
        if (missing.isEmpty()) {
            return "✅ Setup পুরোপুরি ঠিক আছে। Mic, অ্যাপ কন্ট্রোল, "
                    + "notification, কল, SMS — সব চালু। মুখে বললেই "
                    + "কাজ হবে।";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Setup-এ ").append(missing.size())
                .append("টা জিনিস বাকি: ");
        for (int i = 0; i < missing.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(missing.get(i));
        }
        sb.append("। ঠিক করতে Menu → ✅ Setup চেক খোলো — প্রতিটার "
                + "পাশে বাটন আছে, চাপ দিলেই ঠিক জায়গায় নিয়ে যাবে।");
        return sb.toString();
    }

    /** Runtime permissions to request for an item, or null. */
    public static String[] runtimePerms(String key) {
        switch (key) {
            case "mic":
                return new String[]{Manifest.permission.RECORD_AUDIO};
            case "notif_perm":
                return android.os.Build.VERSION.SDK_INT >= 33
                        ? new String[]{Manifest.permission.POST_NOTIFICATIONS}
                        : null;
            case "contacts":
                return new String[]{Manifest.permission.READ_CONTACTS};
            case "call":
                return new String[]{Manifest.permission.CALL_PHONE};
            case "answer":
                return new String[]{Manifest.permission.ANSWER_PHONE_CALLS};
            case "sms":
                return new String[]{Manifest.permission.SEND_SMS,
                        Manifest.permission.READ_SMS};
            default:
                return null;
        }
    }

    /** Open the right settings page for a special-access item. */
    public static boolean openFix(Context ctx, String key) {
        try {
            Intent i = null;
            switch (key) {
                case "notif_access":
                    i = new Intent(
                            Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
                    break;
                case "access":
                    NovaAccessibilityService.openSettings(ctx);
                    return true;
                case "battery":
                    i = new Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:" + ctx.getPackageName()));
                    break;
                case "dnd":
                    PhoneControl.openDndSettings(ctx);
                    return true;
                case "brightness":
                    i = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                            Uri.parse("package:" + ctx.getPackageName()));
                    break;
                case "bg":
                    // Toggled inside NOVA (Menu → Hands-free).
                    return false;
                default:
                    i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + ctx.getPackageName()));
                    break;
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Voice command: "setup ঠিক আছে কিনা বলো". */
    public static boolean handle(Context ctx, String raw,
                                 AppControl.Reply reply) {
        if (!IntentGuard.isSetupCheckRequest(raw)) return false;
        reply.reply(spokenSummary(ctx));
        return true;
    }
}
