package com.md.bdxy1;

/** Pure game logic (no Android imports) so it can be unit-tested on a JVM. */
public final class Logic {
    private Logic() {}

    public static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /** One physics step. state = {x, y, angle(rad), speed(px/s)}.
     *  throttle -1..1, steer -1..1. Returns distance travelled this step. */
    public static float stepVehicle(float[] s, float throttle, float steer, float dt,
                                    float maxSpeed, float accel, float handling) {
        float speed = s[3];
        if (throttle > 0f) speed += accel * throttle * dt;
        else if (throttle < 0f) speed += accel * 1.6f * throttle * dt; // brake, then reverse
        // drag / rolling resistance
        speed -= speed * 0.55f * dt;
        if (Math.abs(throttle) < 0.01f && Math.abs(speed) < 4f) speed = 0f;
        speed = clamp(speed, -maxSpeed * 0.35f, maxSpeed);
        // steering only bites when moving; reverse flips it naturally via speed sign
        float grip = clamp(Math.abs(speed) / 120f, 0f, 1f);
        s[2] += steer * handling * grip * dt * (speed < 0 ? -1f : 1f);
        s[0] += (float) Math.sin(s[2]) * speed * dt;
        s[1] -= (float) Math.cos(s[2]) * speed * dt;
        s[3] = speed;
        return Math.abs(speed) * dt;
    }

    /** Circle vs axis-aligned rect collision. Returns penetration depth, 0 = no hit. */
    public static float circleRectHit(float cx, float cy, float r,
                                      float left, float top, float right, float bottom) {
        float nx = clamp(cx, left, right), ny = clamp(cy, top, bottom);
        float dx = cx - nx, dy = cy - ny;
        float d2 = dx * dx + dy * dy;
        if (d2 >= r * r) return 0f;
        return r - (float) Math.sqrt(d2);
    }

    public static boolean circleHit(float ax, float ay, float ar, float bx, float by, float br) {
        float dx = ax - bx, dy = ay - by, rr = ar + br;
        return dx * dx + dy * dy < rr * rr;
    }

    /** Damage from a crash at the given impact speed. */
    public static float crashDamage(float impactSpeed) {
        float a = Math.abs(impactSpeed);
        if (a < 60f) return 0f;
        return clamp((a - 60f) * 0.06f, 1f, 22f);
    }

    /** Mission reward: base + time bonus, at least the base. */
    public static int missionReward(int base, float timeLeft, float timeLimit) {
        if (timeLimit <= 0f) return base;
        float frac = clamp(timeLeft / timeLimit, 0f, 1f);
        return base + Math.round(base * 0.6f * frac);
    }

    /** 1..3 stars from time left and remaining health (0..100). */
    public static int missionStars(float timeLeft, float timeLimit, float health) {
        float frac = timeLimit > 0 ? clamp(timeLeft / timeLimit, 0f, 1f) : 0f;
        int stars = 1;
        if (frac > 0.25f) stars++;
        if (frac > 0.5f && health > 55f) stars++;
        return stars;
    }

    public static boolean timerExpired(float timeLeft) { return timeLeft <= 0f; }

    /** Can the player buy this vehicle? Returns new coin balance, or -1 if not affordable/owned. */
    public static int buyVehicle(int coins, int cost, boolean alreadyOwned) {
        if (alreadyOwned || coins < cost) return -1;
        return coins - cost;
    }

    /** Badge condition kinds. */
    public static final int B_MISSIONS = 0, B_COINS_EARNED = 1, B_DISTANCE = 2,
            B_LEVEL = 3, B_VEHICLES = 4, B_STARS = 5;

    public static boolean badgeUnlocked(int kind, int need, int missionsDone, int coinsEarned,
                                        float distanceM, int level, int vehiclesOwned, int stars) {
        switch (kind) {
            case B_MISSIONS: return missionsDone >= need;
            case B_COINS_EARNED: return coinsEarned >= need;
            case B_DISTANCE: return distanceM >= need;
            case B_LEVEL: return level >= need;
            case B_VEHICLES: return vehiclesOwned >= need;
            case B_STARS: return stars >= need;
            default: return false;
        }
    }

    public static int levelForXp(int xp) { return 1 + Math.max(0, xp) / 300; }
    public static int xpIntoLevel(int xp) { return Math.max(0, xp) % 300; }

    public static String titleForLevel(int level) {
        if (level >= 10) return "Dhaka King 👑";
        if (level >= 7) return "ঢাকার বস / Dhaka Boss";
        if (level >= 5) return "রিকশা রাজা / Rickshaw King";
        if (level >= 3) return "ঢাকা হিরো / Dhaka Hero";
        return "নতুন ড্রাইভার / Rookie Driver";
    }

    /** Save format: coins;diamonds;xp;vehicle;ownedMask;missionUnlocked;starsCsv;
     *  claimedMask;missionsDone;coinsEarned;distanceM;muted — tolerant parser. */
    public static String serializeSave(int coins, int diamonds, int xp, int vehicle, int ownedMask,
                                       int missionUnlocked, int[] stars, int claimedMask,
                                       int missionsDone, int coinsEarned, float distanceM, boolean muted) {
        StringBuilder sb = new StringBuilder();
        sb.append(coins).append(';').append(diamonds).append(';').append(xp).append(';')
          .append(vehicle).append(';').append(ownedMask).append(';').append(missionUnlocked).append(';');
        for (int i = 0; i < stars.length; i++) { if (i > 0) sb.append(','); sb.append(stars[i]); }
        sb.append(';').append(claimedMask).append(';').append(missionsDone).append(';')
          .append(coinsEarned).append(';').append(Math.round(distanceM)).append(';').append(muted ? 1 : 0);
        return sb.toString();
    }

    /** Parses into out[11] = coins,diamonds,xp,vehicle,ownedMask,missionUnlocked,
     *  claimedMask,missionsDone,coinsEarned,distanceM,muted and starsOut. Bad input -> defaults. */
    public static void parseSave(String s, int[] out, int[] starsOut) {
        out[0] = 150; out[1] = 5; out[2] = 0; out[3] = 0; out[4] = 1; out[5] = 0;
        out[6] = 0; out[7] = 0; out[8] = 0; out[9] = 0; out[10] = 0;
        for (int i = 0; i < starsOut.length; i++) starsOut[i] = 0;
        if (s == null || s.length() == 0) return;
        try {
            String[] p = s.split(";", -1);
            int[] idx = {0, 1, 2, 3, 4, 5};
            for (int i = 0; i < idx.length && i < p.length; i++)
                out[idx[i]] = Integer.parseInt(p[i].trim());
            if (p.length > 6 && p[6].length() > 0) {
                String[] st = p[6].split(",", -1);
                for (int i = 0; i < st.length && i < starsOut.length; i++)
                    starsOut[i] = clampInt(Integer.parseInt(st[i].trim()), 0, 3);
            }
            int[] rest = {6, 7, 8, 9, 10};
            for (int i = 0; i < rest.length && 7 + i < p.length; i++)
                out[rest[i]] = Integer.parseInt(p[7 + i].trim());
        } catch (Exception e) {
            // corrupted save: keep whatever parsed, defaults for the rest
        }
        out[0] = Math.max(0, out[0]); out[1] = Math.max(0, out[1]); out[2] = Math.max(0, out[2]);
        out[3] = clampInt(out[3], 0, 4); out[4] |= 1; out[5] = clampInt(out[5], 0, 99);
    }

    public static int clampInt(int v, int lo, int hi) { return v < lo ? lo : (v > hi ? hi : v); }
}
