package com.md.bdxy1;

/** Static game content: vehicles, missions, badges, places. Pure data, no Android. */
public final class Data {
    private Data() {}

    // ---- Vehicles: kind 0 rickshaw, 1 CNG, 2 motorcycle, 3 bus, 4 car ----
    public static final String[] VEH_NAME = {"Rickshaw", "CNG Auto", "Motorcycle", "City Bus", "Private Car"};
    public static final String[] VEH_BN = {"রিকশা", "সিএনজি", "মোটরসাইকেল", "সিটি বাস", "প্রাইভেট কার"};
    public static final int[] VEH_COST = {0, 300, 700, 1500, 3000};
    /** Top speed in road units/sec (pseudo-3D), display km/h, accel, handling, sprite width frac. */
    public static final float[] VEH_SPEED = {5200f, 6800f, 9200f, 7200f, 9800f};
    public static final int[] VEH_KMH = {42, 58, 86, 64, 95};
    public static final float[] VEH_ACCEL = {2600f, 3600f, 5600f, 3200f, 5800f};
    public static final float[] VEH_HANDLING = {2.6f, 2.5f, 3.2f, 1.9f, 2.8f};
    public static final int[] VEH_COLOR = {0xFFD32F2F, 0xFF2E9E4F, 0xFFD32F2F, 0xFF43A047, 0xFF6A1B9A};
    public static final float[] VEH_WIDTH = {0.235f, 0.22f, 0.16f, 0.32f, 0.26f};
    public static final float[] VEH_RADIUS = {20f, 22f, 15f, 34f, 24f};

    // ---- Dhaka places (mission destinations / road signs) ----
    public static final String[] PLACE_BN = {"উত্তরা", "মিরপুর ১০", "হাতিরঝিল", "শাহবাগ", "মতিঝিল", "পুরান ঢাকা"};
    public static final String[] PLACE_EN = {"Uttara", "Mirpur 10", "Hatirjheel", "Shahbag", "Motijheel", "Old Dhaka"};

    // ---- Missions (pseudo-3D: reach distance / collect / checkpoints / no-crash) ----
    public static final int M_PASSENGER = 0, M_DELIVERY = 1, M_RACE = 2, M_COINS = 3, M_NOCRASH = 4;
    public static final String[] MIS_NAME = {
        "প্রথম যাত্রী / First Passenger", "মিরপুর ডেলিভারি / Mirpur Delivery",
        "হাতিরঝিল রেস / Hatirjheel Race", "কয়েন শিকার / Coin Hunt",
        "শাহবাগ যাত্রী / Shahbag Passenger", "মতিঝিল পার্সেল / Motijheel Parcel",
        "ঢাকা গ্র্যান্ড রেস / Dhaka Grand Race", "পুরান ঢাকা ভ্রমণ / Old Dhaka Trip",
        "উত্তরা এক্সপ্রেস / Uttara Express", "কয়েন ঝড় / Coin Storm",
        "রাতের ডেলিভারি / Night Delivery", "ঢাকা কিং চ্যালেঞ্জ / Dhaka King Challenge"};
    public static final int[] MIS_TYPE = {0, 1, 2, 3, 0, 1, 2, 0, 2, 3, 1, 4};
    public static final int[] MIS_REWARD = {80, 110, 160, 120, 150, 190, 260, 220, 300, 200, 320, 500};
    public static final float[] MIS_TIME = {75f, 80f, 90f, 60f, 85f, 90f, 110f, 100f, 100f, 70f, 95f, 130f};
    /** Destination place index. */
    public static final int[] MIS_TO = {4, 3, 4, 0, 1, 2, 5, 2, 4, 0, 0, 0};
    /** Distance to travel in metres (coin missions: 0 = collect only). */
    public static final int[] MIS_DIST = {900, 1100, 1500, 0, 1200, 1300, 1900, 1500, 1700, 0, 1800, 2200};
    /** Checkpoints (race) or coins to collect (coin hunt). */
    public static final int[] MIS_COUNT = {0, 0, 4, 12, 0, 0, 6, 0, 5, 20, 0, 0};
    public static final int MISSION_COUNT = MIS_NAME.length;

    // ---- Badges ----
    public static final String[] BADGE_NAME = {
        "TikTok Star", "YouTube Creator", "Facebook Hero", "Instagram Star",
        "WhatsApp Buddy", "Telegram Pro", "Moderator", "Dhaka Hero",
        "Rickshaw King", "Coin Millionaire", "Speed Legend", "Dhaka King"};
    public static final String[] BADGE_ICON = {
        "♪", "▶", "f", "◎", "✆", "✈", "🛡", "★", "♛", "🪙", "⚡", "👑"};
    public static final int[] BADGE_COLOR = {
        0xFF111111, 0xFFFF0000, 0xFF1877F2, 0xFFE1306C, 0xFF25D366, 0xFF229ED9,
        0xFFFFB300, 0xFF00C853, 0xFF00897B, 0xFFFF8F00, 0xFF6A1B9A, 0xFFC62828};
    public static final int[] BADGE_KIND = {
        Logic.B_MISSIONS, Logic.B_MISSIONS, Logic.B_COINS_EARNED, Logic.B_DISTANCE,
        Logic.B_MISSIONS, Logic.B_STARS, Logic.B_LEVEL, Logic.B_MISSIONS,
        Logic.B_DISTANCE, Logic.B_COINS_EARNED, Logic.B_VEHICLES, Logic.B_LEVEL};
    public static final int[] BADGE_NEED = {1, 3, 800, 3000, 6, 12, 5, 8, 8000, 3000, 4, 10};
    public static final String[] BADGE_HOW = {
        "১ মিশন শেষ", "৩ মিশন শেষ", "৮০০ কয়েন আয়",
        "৩০০০m চালাও", "৬ মিশন শেষ", "১২ স্টার পাও",
        "লেভেল ৫", "৮ মিশন শেষ", "৮০০০m চালাও",
        "৩০০০ কয়েন আয়", "৪ যানবাহন কেনো", "লেভেল ১০"};
    public static final int BADGE_COUNT = BADGE_NAME.length;
    public static final int BADGE_CLAIM_COINS = 50;

    // ---- Map divisions ----
    public static final String[] DIV_NAME = {
        "ঢাকা Dhaka", "চট্টগ্রাম Chattogram", "খুলনা Khulna", "রাজশাহী Rajshahi",
        "সিলেট Sylhet", "বরিশাল Barishal", "রংপুর Rangpur", "ময়মনসিংহ Mymensingh"};
    public static final float[] DIV_X = {0.47f, 0.80f, 0.28f, 0.22f, 0.82f, 0.50f, 0.30f, 0.52f};
    public static final float[] DIV_Y = {0.52f, 0.76f, 0.70f, 0.40f, 0.34f, 0.80f, 0.16f, 0.32f};
}
