package com.md.ekgame;

/** Pure game maths - unit tested by the harness, no Android imports. */
public final class Logic {
    private Logic() {}

    /** Commission earned from a deal amount at a percent. */
    public static int commission(int amount, int percent) {
        if (amount <= 0 || percent <= 0) return 0;
        return amount * percent / 100;
    }

    /** Haggle: customer counter-offer after player asks price. roll 0..99. */
    public static int hagglePrice(int ask, int roll) {
        int pct = 70 + (roll % 31); // 70..100%
        return Math.max(100, ask * pct / 100);
    }

    /** Does the customer accept this price? patience 0..100, roll 0..99. */
    public static boolean accepts(int price, int budget, int patience, int roll) {
        if (price <= budget) return true;
        int over = (price - budget) * 100 / Math.max(1, budget);
        return roll < patience - over * 2;
    }

    /** Dalal Pidan combo multiplier: hits 1.. -> 1x,2x,... capped 7x. */
    public static int comboMultiplier(int hits) {
        if (hits <= 0) return 1;
        return Math.min(7, 1 + hits);
    }

    /** Money recovered from a beaten broker, scaled by combo. */
    public static int pidanReward(int base, int hits) {
        return base + comboMultiplier(hits) * 50;
    }

    /** Electricity bill for a house: arrears + units*price. */
    public static int billAmount(int arrears, int unitsUsed, int pricePerUnit) {
        return Math.max(0, arrears) + Math.max(0, unitsUsed) * Math.max(1, pricePerUnit);
    }

    /** Resident reaction to bill collection. mood 0..100, roll 0..99.
     *  Returns 0=pay, 1=hide, 2=run, 3=chase/beat. */
    public static int residentReaction(int mood, int arrears, int roll) {
        int anger = (100 - mood) + (arrears > 1500 ? 20 : arrears > 800 ? 10 : 0);
        if (roll < anger / 3) return 3;
        if (roll < anger / 3 + 15) return 2;
        if (roll < anger / 3 + 30) return 1;
        return 0;
    }

    /** Public mood change when a lane is switched off/on. */
    public static int moodDelta(boolean turningOn, int housesAffected) {
        return turningOn ? Math.min(12, 2 + housesAffected) : -Math.min(15, 3 + housesAffected * 2);
    }

    public static int clampMood(int mood) {
        return Math.max(0, Math.min(100, mood));
    }

    /** Chadabaji negotiated amount. roll 0..99. */
    public static int chandaNegotiated(int demand, int roll) {
        int pct = 40 + (roll % 41); // 40..80%
        return demand * pct / 100;
    }

    /** Escape success from checkpoint. speed km/h, roll 0..99. */
    public static boolean escapeSuccess(int speedKmh, int roll) {
        return roll < 35 + Math.min(50, speedKmh / 2);
    }

    /** Fine when caught by police: 10% of money, min 200, max 2000. */
    public static int policeFine(int money) {
        return Math.max(200, Math.min(2000, money / 10));
    }

    /** Level from total XP: level n needs n*n*100 xp. */
    public static int levelFromXp(int xp) {
        int lvl = 1;
        while ((lvl + 1) * (lvl + 1) * 100 <= xp) lvl++;
        return lvl;
    }

    public static int xpForNextLevel(int xp) {
        int lvl = levelFromXp(xp);
        return (lvl + 1) * (lvl + 1) * 100 - xp;
    }

    /** Daily electricity income: units sold * price - maintenance. */
    public static int dailyIncome(int unitsSold, int pricePerUnit, int lanesOn) {
        return unitsSold * pricePerUnit - lanesOn * 120;
    }

    /** Distance label in metres from world units (10 units = 1m). */
    public static int metres(float dx, float dy) {
        return Math.round((float) Math.hypot(dx, dy) / 10f);
    }
}
