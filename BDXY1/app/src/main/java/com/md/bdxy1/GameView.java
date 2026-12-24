package com.md.bdxy1;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.util.Random;

/** BDXY 1 - single SurfaceView game: menu, Dhaka world, missions, garage, badges, map. */
public class GameView extends SurfaceView implements SurfaceHolder.Callback, Runnable {
    private static final int ST_MENU = 0, ST_PLAY = 1, ST_MISSIONS = 2, ST_GARAGE = 3, ST_BADGES = 4, ST_MAP = 5;
    private static final float[] ROAD_X = {200f, 650f, 1100f, 1550f, 2000f, 2400f};
    private static final float[] ROAD_Y = {200f, 700f, 1200f, 1700f, 2200f, 2700f, 3200f};
    private static final float ROAD_W = 150f;
    private static final String[] SHOPS = {"চায়ের দোকান", "বিরিয়ানি হাউস", "মোবাইল শপ", "ফার্মেসি",
            "কাপড়ের দোকান", "মিষ্টির দোকান", "বই ঘর", "হোটেল ঢাকা", "সেলুন", "বেকারি"};
    private static final int[] PAINTS = {0xFF00C853, 0xFFD32F2F, 0xFF1565C0, 0xFFFF8F00, 0xFF6A1B9A, 0xFF00838F, 0xFFF9A825};

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF(), rf2 = new RectF();
    private final Path path = new Path();
    private final Sound sound = new Sound();
    private Thread thread;
    private volatile boolean running;
    private int W = 720, H = 1280;
    private int state = ST_MENU;
    private float time;

    // ---- save / profile ----
    private int coins, diamonds, xp, vehicle, ownedMask, missionUnlocked, claimedMask;
    private int missionsDone, coinsEarned;
    private float distanceM;
    private final int[] stars = new int[Data.MISSION_COUNT];
    private int paintIdx;

    // ---- buttons (fixed pool, rebuilt each frame) ----
    private final int[] btnId = new int[48];
    private final RectF[] btnRect = new RectF[48];
    private int btnCount, pressedId = -1;

    // ---- world ----
    private float[] bx, by, bw, bh; private int[] bcol, bsign; private int bCount;
    private float[] treeX, treeY; private int treeCount;
    private final float[] coinX = new float[40], coinY = new float[40];
    private final boolean[] coinOn = new boolean[40];
    // traffic: x,y,speed,roadIdx,dir,kind,color,vertical
    private final float[][] traffic = new float[16][8];
    private final float[][] peds = new float[22][5]; // x,y,tx,ty,colorSeed
    private final Random rng = new Random(42);

    // ---- player / run ----
    private final float[] pl = new float[4]; // x,y,angle,speed
    private float health = 100f, shake, crashCd, camX, camY;
    private int score, sessionCoins;
    private boolean paused, gameOver, won;
    private String overReason = "";
    private int activeMission = -1, phase, targetIdx, targetCount, coinsNeeded, coinsGot;
    private final float[] tx = new float[10], ty = new float[10];
    private float timer, lastReward; private int lastStars;
    private String toast = ""; private float toastT;
    private boolean hasPassenger;

    // ---- touch controls ----
    private int joyId = -1, gasId = -1, brakeId = -1, hornId = -1;
    private float joyX, joyY, joyDX, joyDY;
    private boolean gasOn, brakeOn;

    public GameView(Context ctx) {
        super(ctx);
        getHolder().addCallback(this);
        setFocusable(true);
        for (int i = 0; i < btnRect.length; i++) btnRect[i] = new RectF();
        tp.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        loadSave();
        buildWorld();
        resetPlayer();
    }

    // ================= save =================
    private void loadSave() {
        SharedPreferences sp = getContext().getSharedPreferences("bdxy1", Context.MODE_PRIVATE);
        int[] out = new int[11];
        Logic.parseSave(sp.getString("save", ""), out, stars);
        coins = out[0]; diamonds = out[1]; xp = out[2]; vehicle = out[3]; ownedMask = out[4];
        missionUnlocked = Math.min(out[5], Data.MISSION_COUNT - 1); claimedMask = out[6];
        missionsDone = out[7]; coinsEarned = out[8]; distanceM = out[9];
        sound.muted = out[10] == 1;
        paintIdx = sp.getInt("paint", 0);
        if ((ownedMask & (1 << vehicle)) == 0) vehicle = 0;
    }

    private void save() {
        String s = Logic.serializeSave(coins, diamonds, xp, vehicle, ownedMask, missionUnlocked,
                stars, claimedMask, missionsDone, coinsEarned, distanceM, sound.muted);
        getContext().getSharedPreferences("bdxy1", Context.MODE_PRIVATE).edit()
                .putString("save", s).putInt("paint", paintIdx).apply();
    }

    private int level() { return Logic.levelForXp(xp); }
    private int vehiclesOwned() { return Integer.bitCount(ownedMask); }
    private int totalStars() { int t = 0; for (int s : stars) t += s; return t; }
    private void toast(String s) { toast = s; toastT = 2.6f; }

    // ================= world gen =================
    private void buildWorld() {
        float[] txb = new float[400], tyb = new float[400], twb = new float[400], thb = new float[400];
        int[] tcb = new int[400], tsb = new int[400];
        int[] palette = {0xFFEF9A9A, 0xFFFFCC80, 0xFFA5D6A7, 0xFF90CAF9, 0xFFCE93D8, 0xFFFFF59D, 0xFFBCAAA4, 0xFF80CBC4};
        int n = 0;
        for (int gx = 0; gx < ROAD_X.length - 1; gx++) {
            for (int gy = 0; gy < ROAD_Y.length - 1; gy++) {
                float x0 = ROAD_X[gx] + ROAD_W / 2 + 14, x1 = ROAD_X[gx + 1] - ROAD_W / 2 - 14;
                float y0 = ROAD_Y[gy] + ROAD_W / 2 + 14, y1 = ROAD_Y[gy + 1] - ROAD_W / 2 - 14;
                // Hatirjheel lake area: keep clear
                float cx = (x0 + x1) / 2, cy = (y0 + y1) / 2;
                float dx = (cx - 1720f) / 430f, dy = (cy - 1250f) / 330f;
                if (dx * dx + dy * dy < 1.15f) continue;
                int cols = 2, rows = 2;
                for (int i = 0; i < cols; i++) for (int j = 0; j < rows; j++) {
                    if (rng.nextFloat() < 0.12f) continue;
                    float cw = (x1 - x0) / cols, ch = (y1 - y0) / rows;
                    txb[n] = x0 + i * cw + 6; tyb[n] = y0 + j * ch + 6;
                    twb[n] = cw - 12; thb[n] = ch - 12;
                    tcb[n] = palette[rng.nextInt(palette.length)];
                    tsb[n] = rng.nextInt(SHOPS.length);
                    n++;
                }
            }
        }
        bCount = n; bx = txb; by = tyb; bw = twb; bh = thb; bcol = tcb; bsign = tsb;
        treeX = new float[160]; treeY = new float[160]; treeCount = 0;
        for (float rx : ROAD_X) for (float y = 120; y < Data.WORLD_H && treeCount < 160; y += 260) {
            treeX[treeCount] = rx - ROAD_W / 2 - 26; treeY[treeCount++] = y + rng.nextInt(60);
            if (treeCount < 160) { treeX[treeCount] = rx + ROAD_W / 2 + 26; treeY[treeCount++] = y + 130; }
        }
        for (int i = 0; i < coinX.length; i++) placeCoin(i);
        for (int i = 0; i < traffic.length; i++) {
            boolean vert = rng.nextBoolean();
            traffic[i][7] = vert ? 1 : 0;
            traffic[i][3] = rng.nextInt(vert ? ROAD_X.length : ROAD_Y.length);
            traffic[i][4] = rng.nextBoolean() ? 1 : -1;
            traffic[i][2] = 90 + rng.nextInt(110);
            traffic[i][5] = rng.nextInt(5);
            traffic[i][6] = rng.nextInt(PAINTS.length);
            float along = rng.nextFloat() * (vert ? Data.WORLD_H : Data.WORLD_W);
            setTrafficPos(i, along);
        }
        for (int i = 0; i < peds.length; i++) {
            peds[i][0] = ROAD_X[rng.nextInt(ROAD_X.length)] + (rng.nextBoolean() ? 95 : -95);
            peds[i][1] = rng.nextFloat() * Data.WORLD_H;
            peds[i][2] = peds[i][0]; peds[i][3] = peds[i][1] + (rng.nextBoolean() ? 300 : -300);
            peds[i][4] = rng.nextInt(PAINTS.length);
        }
    }

    private void setTrafficPos(int i, float along) {
        boolean vert = traffic[i][7] == 1;
        float lane = (traffic[i][4] > 0 ? 34 : -34);
        if (vert) { traffic[i][0] = ROAD_X[(int) traffic[i][3]] + lane; traffic[i][1] = along; }
        else { traffic[i][1] = ROAD_Y[(int) traffic[i][3]] - lane; traffic[i][0] = along; }
    }

    private void placeCoin(int i) {
        if (rng.nextBoolean()) { coinX[i] = ROAD_X[rng.nextInt(ROAD_X.length)] + rng.nextInt(61) - 30; coinY[i] = 120 + rng.nextFloat() * (Data.WORLD_H - 240); }
        else { coinY[i] = ROAD_Y[rng.nextInt(ROAD_Y.length)] + rng.nextInt(61) - 30; coinX[i] = 120 + rng.nextFloat() * (Data.WORLD_W - 240); }
        coinOn[i] = true;
    }

    private void resetPlayer() {
        pl[0] = ROAD_X[2] + 34; pl[1] = ROAD_Y[3] + 120; pl[2] = 0; pl[3] = 0;
        health = 100f; shake = 0; crashCd = 0; hasPassenger = false;
        camX = pl[0]; camY = pl[1];
    }

    // ================= lifecycle =================
    @Override public void surfaceCreated(SurfaceHolder h) {
        sound.init();
        running = true;
        thread = new Thread(this, "bdxy1-loop");
        thread.start();
    }
    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int ht) { W = w; H = ht; }
    @Override public void surfaceDestroyed(SurfaceHolder h) {
        running = false;
        save();
        sound.engine(0, false);
        try { if (thread != null) thread.join(500); } catch (InterruptedException ignored) {}
    }
    public void onPauseGame() { if (state == ST_PLAY && !gameOver && !won) paused = true; save(); sound.engine(0, false); }

    @Override public void run() {
        long last = System.nanoTime();
        while (running) {
            long now = System.nanoTime();
            float dt = Math.min(0.033f, (now - last) / 1e9f);
            last = now;
            update(dt);
            Canvas c = null;
            try {
                c = getHolder().lockCanvas();
                if (c != null) drawGame(c);
            } catch (Exception ignored) {
            } finally {
                if (c != null) { try { getHolder().unlockCanvasAndPost(c); } catch (Exception ignored) {} }
            }
        }
    }

    // ================= update =================
    private void update(float dt) {
        time += dt;
        if (toastT > 0) toastT -= dt;
        if (state != ST_PLAY || paused || gameOver || won) { sound.engine(0, false); return; }

        float throttle = 0, steer = 0;
        if (gasOn) throttle += 1f;
        if (brakeOn) throttle -= 1f;
        if (joyId != -1) { steer = Logic.clamp(joyDX / 55f, -1f, 1f); throttle += Logic.clamp(-joyDY / 55f, -1f, 1f); }
        throttle = Logic.clamp(throttle, -1f, 1f);
        float travelled = Logic.stepVehicle(pl, throttle, steer, dt,
                Data.VEH_SPEED[vehicle], Data.VEH_ACCEL[vehicle], Data.VEH_HANDLING[vehicle]);
        distanceM += travelled / 10f;
        pl[0] = Logic.clamp(pl[0], 40, Data.WORLD_W - 40);
        pl[1] = Logic.clamp(pl[1], 40, Data.WORLD_H - 40);
        camX += (pl[0] - camX) * Math.min(1f, dt * 5f);
        camY += (pl[1] - camY) * Math.min(1f, dt * 5f);
        if (shake > 0) shake = Math.max(0, shake - dt * 26f);
        if (crashCd > 0) crashCd -= dt;
        sound.engine(Math.abs(pl[3]) / Data.VEH_SPEED[vehicle], true);

        // building collision
        float r = Data.VEH_RADIUS[vehicle];
        for (int i = 0; i < bCount; i++) {
            if (Math.abs(bx[i] - pl[0]) > 320 || Math.abs(by[i] - pl[1]) > 320) continue;
            float pen = Logic.circleRectHit(pl[0], pl[1], r, bx[i], by[i], bx[i] + bw[i], by[i] + bh[i]);
            if (pen > 0) { crash(pl[0] - bx[i] - bw[i] / 2, pl[1] - by[i] - bh[i] / 2, pen); break; }
        }
        // traffic
        for (int i = 0; i < traffic.length; i++) {
            boolean vert = traffic[i][7] == 1;
            float along = (vert ? traffic[i][1] : traffic[i][0]) + traffic[i][4] * traffic[i][2] * dt;
            float lim = vert ? Data.WORLD_H : Data.WORLD_W;
            if (along > lim + 80) along = -80; if (along < -80) along = lim + 80;
            setTrafficPos(i, along);
            if (Logic.circleHit(pl[0], pl[1], r, traffic[i][0], traffic[i][1], Data.VEH_RADIUS[(int) traffic[i][5]] + 4))
                crash(pl[0] - traffic[i][0], pl[1] - traffic[i][1], 10f);
        }
        // pedestrians stroll
        for (int i = 0; i < peds.length; i++) {
            float dx = peds[i][2] - peds[i][0], dy = peds[i][3] - peds[i][1];
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d < 8) { peds[i][3] = peds[i][1] + (rng.nextBoolean() ? 320 : -320); }
            else { peds[i][0] += dx / d * 34f * dt; peds[i][1] += dy / d * 34f * dt; }
            peds[i][1] = Logic.clamp(peds[i][1], 40, Data.WORLD_H - 40);
        }
        // coins
        for (int i = 0; i < coinX.length; i++) {
            if (coinOn[i] && Logic.circleHit(pl[0], pl[1], r + 8, coinX[i], coinY[i], 16f)) {
                coinOn[i] = false; coins++; coinsEarned++; sessionCoins++; score += 10;
                sound.coin();
                if (activeMission >= 0 && Data.MIS_TYPE[activeMission] == Data.M_COINS) coinsGot++;
                placeCoin(i);
            }
        }
        updateMission(dt);
        if (health <= 0) { health = 0; gameOver = true; overReason = "যানবাহন ভেঙে গেছে! / Vehicle wrecked!"; sound.crash(); save(); }
    }

    private void crash(float awayX, float awayY, float pen) {
        float dmg = Logic.crashDamage(pl[3]);
        float d = (float) Math.sqrt(awayX * awayX + awayY * awayY);
        if (d > 0.01f) { pl[0] += awayX / d * (pen + 2); pl[1] += awayY / d * (pen + 2); }
        if (crashCd <= 0 && dmg > 0) {
            health -= dmg; shake = 9f; crashCd = 0.7f; sound.crash();
            toast("💥 ধাক্কা! / Crash! -" + (int) dmg + " HP");
        }
        pl[3] *= 0.32f;
    }

    private void startMission(int idx) {
        activeMission = idx; phase = 0; targetIdx = 0; coinsGot = 0;
        paused = false; gameOver = false; won = false; score = 0; sessionCoins = 0;
        resetPlayer();
        if (idx < 0) { state = ST_PLAY; toast("🆓 ফ্রি রোম / Free Roam — ঢাকা ঘুরো!"); return; }
        timer = Data.MIS_TIME[idx];
        int type = Data.MIS_TYPE[idx];
        if (type == Data.M_PASSENGER || type == Data.M_DELIVERY) {
            tx[0] = Data.PLACE_X[Data.MIS_FROM[idx]]; ty[0] = Data.PLACE_Y[Data.MIS_FROM[idx]];
            tx[1] = Data.PLACE_X[Data.MIS_TO[idx]]; ty[1] = Data.PLACE_Y[Data.MIS_TO[idx]];
            targetCount = 2;
            // start near pickup so the mission is fair
            pl[0] = tx[0] + 34; pl[1] = ty[0] + 260; camX = pl[0]; camY = pl[1];
        } else if (type == Data.M_RACE) {
            targetCount = Data.MIS_COUNT[idx];
            float fx = Data.PLACE_X[Data.MIS_FROM[idx]], fy = Data.PLACE_Y[Data.MIS_FROM[idx]];
            float gx = Data.PLACE_X[Data.MIS_TO[idx]], gy = Data.PLACE_Y[Data.MIS_TO[idx]];
            for (int i = 0; i < targetCount; i++) {
                float f = (i + 1f) / targetCount;
                tx[i] = snapRoadX(fx + (gx - fx) * f + ((i % 2 == 0) ? 120 : -120));
                ty[i] = fy + (gy - fy) * f;
            }
            pl[0] = fx + 34; pl[1] = fy + 200; camX = pl[0]; camY = pl[1];
        } else {
            coinsNeeded = Data.MIS_COUNT[idx]; targetCount = 0;
        }
        state = ST_PLAY;
        toast("🎯 " + Data.MIS_NAME[idx]);
    }

    private float snapRoadX(float x) {
        float best = ROAD_X[0];
        for (float rx : ROAD_X) if (Math.abs(rx - x) < Math.abs(best - x)) best = rx;
        return best;
    }

    private void updateMission(float dt) {
        if (activeMission < 0) return;
        timer -= dt;
        if (Logic.timerExpired(timer)) {
            gameOver = true; overReason = "⏰ সময় শেষ! / Time up!"; sound.crash(); save(); return;
        }
        int type = Data.MIS_TYPE[activeMission];
        if (type == Data.M_COINS) {
            if (coinsGot >= coinsNeeded) completeMission();
            return;
        }
        if (targetIdx >= targetCount) return;
        float dx = tx[targetIdx] - pl[0], dy = ty[targetIdx] - pl[1];
        if (dx * dx + dy * dy < 62f * 62f) {
            if (type == Data.M_PASSENGER && targetIdx == 0) { hasPassenger = true; toast("🧍 যাত্রী উঠেছে! গন্তব্যে যাও / Passenger aboard!"); sound.coin(); }
            else if (type == Data.M_DELIVERY && targetIdx == 0) { toast("📦 পার্সেল পেয়েছো! পৌঁছে দাও / Parcel picked up!"); sound.coin(); }
            else if (type == Data.M_RACE) { score += 50; toast("🏁 চেকপয়েন্ট " + (targetIdx + 1) + "/" + targetCount); sound.coin(); }
            targetIdx++;
            phase = targetIdx;
            if (targetIdx >= targetCount) completeMission();
        }
    }

    private void completeMission() {
        int idx = activeMission;
        lastReward = Logic.missionReward(Data.MIS_REWARD[idx], timer, Data.MIS_TIME[idx]);
        lastStars = Logic.missionStars(timer, Data.MIS_TIME[idx], health);
        coins += lastReward; coinsEarned += lastReward; xp += lastReward / 2 + 20;
        score += lastReward;
        if (lastStars == 3) diamonds += 1;
        if (stars[idx] == 0) missionsDone++;
        stars[idx] = Math.max(stars[idx], lastStars);
        if (idx == missionUnlocked && missionUnlocked < Data.MISSION_COUNT - 1) missionUnlocked++;
        hasPassenger = false; won = true;
        sound.win(); sound.engine(0, false);
        save();
    }

    // ================= drawing helpers =================
    private void text(Canvas c, String s, float x, float y, float size, int color, Paint.Align align) {
        tp.setTextSize(size); tp.setColor(color); tp.setTextAlign(align);
        tp.setShadowLayer(3f, 0, 2f, 0xAA000000);
        c.drawText(s, x, y, tp);
        tp.setShadowLayer(0, 0, 0, 0);
    }

    private void bgGradient(Canvas c, int top, int bottom) {
        p.setShader(new LinearGradient(0, 0, 0, H, top, bottom, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, p);
        p.setShader(null);
    }

    private void register(int id, float x, float y, float w, float h) {
        if (btnCount >= btnId.length) return;
        btnId[btnCount] = id;
        btnRect[btnCount].set(x, y, x + w, y + h);
        btnCount++;
    }

    /** Big glossy button with press animation. Returns nothing; touch handled via id. */
    private void button(Canvas c, int id, float x, float y, float w, float h, String label, int color, float textSize) {
        register(id, x, y, w, h);
        float s = (pressedId == id) ? 0.94f : 1f;
        float cx = x + w / 2, cy = y + h / 2;
        c.save(); c.translate(cx, cy); c.scale(s, s); c.translate(-cx, -cy);
        rf.set(x, y + 5, x + w, y + h + 5);
        p.setColor(0x66000000); c.drawRoundRect(rf, 22, 22, p);
        rf.set(x, y, x + w, y + h);
        p.setShader(new LinearGradient(0, y, 0, y + h, lighten(color), color, Shader.TileMode.CLAMP));
        c.drawRoundRect(rf, 22, 22, p); p.setShader(null);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3); p.setColor(0xCCFFFFFF);
        c.drawRoundRect(rf, 22, 22, p); p.setStyle(Paint.Style.FILL);
        text(c, label, cx, cy + textSize * 0.36f, textSize, Color.WHITE, Paint.Align.CENTER);
        c.restore();
    }

    private int lighten(int color) {
        int r = Math.min(255, Color.red(color) + 55), g = Math.min(255, Color.green(color) + 55),
            b = Math.min(255, Color.blue(color) + 55);
        return Color.rgb(r, g, b);
    }

    private void topBar(Canvas c) {
        p.setColor(0xCC04140B); c.drawRect(0, 0, W, 64, p);
        text(c, "🪙 " + coins, 18, 43, 30, 0xFFFFD54F, Paint.Align.LEFT);
        text(c, "💎 " + diamonds, W * 0.34f, 43, 30, 0xFF80DEEA, Paint.Align.LEFT);
        text(c, "⭐ Lv " + level(), W * 0.62f, 43, 30, Color.WHITE, Paint.Align.LEFT);
        button(c, 7, W - 66, 8, 52, 48, sound.muted ? "🔇" : "🔊", 0xFF37474F, 26);
    }

    private void backBtn(Canvas c) { button(c, 6, 16, 78, 118, 52, "◀ Back", 0xFFC62828, 26); }

    private void screenTitle(Canvas c, String s) {
        text(c, s, W / 2f, 122, 44, Color.WHITE, Paint.Align.CENTER);
    }

    private void drawToast(Canvas c) {
        if (toastT <= 0 || toast.length() == 0) return;
        tp.setTextSize(27);
        float w = tp.measureText(toast) + 44;
        rf.set((W - w) / 2, H - 210, (W + w) / 2, H - 152);
        p.setColor(0xE6111111); c.drawRoundRect(rf, 28, 28, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2); p.setColor(0xFF00C853);
        c.drawRoundRect(rf, 28, 28, p); p.setStyle(Paint.Style.FILL);
        text(c, toast, W / 2f, H - 172, 27, Color.WHITE, Paint.Align.CENTER);
    }

    /** Vehicle drawn pointing up (-Y), centred at 0,0. kind 0 rickshaw 1 CNG 2 moto 3 bus 4 car. */
    private void drawVehicle(Canvas c, float x, float y, float angle, float scale, int kind, int color, boolean player) {
        c.save(); c.translate(x, y); c.rotate((float) Math.toDegrees(angle)); c.scale(scale, scale);
        p.setColor(0x55000000); rf.set(-20, -30, 24, 38); c.drawRoundRect(rf, 12, 12, p); // shadow
        if (kind == 2) { // motorcycle
            p.setColor(0xFF212121); rf.set(-5, -34, 5, -18); c.drawRoundRect(rf, 5, 5, p);
            rf.set(-5, 16, 5, 32); c.drawRoundRect(rf, 5, 5, p);
            p.setColor(color); rf.set(-8, -20, 8, 20); c.drawRoundRect(rf, 8, 8, p);
            p.setColor(0xFF37474F); c.drawCircle(0, 2, 11, p);          // rider body
            p.setColor(0xFFFFD54F); c.drawCircle(0, -8, 8.5f, p);       // helmet
            p.setColor(0xFF212121); rf.set(-8, -13, 8, -7); c.drawRoundRect(rf, 3, 3, p);
        } else if (kind == 0) { // rickshaw
            p.setColor(0xFF212121);
            c.drawCircle(-19, 22, 8, p); c.drawCircle(19, 22, 8, p); c.drawCircle(0, -30, 7, p);
            p.setColor(color); rf.set(-22, 2, 22, 32); c.drawRoundRect(rf, 8, 8, p);   // seat bench
            p.setColor(0xFFFF8F00); rf.set(-22, 2, 22, 14); c.drawRoundRect(rf, 6, 6, p);
            p.setColor(0xFF00897B); rf.set(-23, 14, 23, 34); c.drawArc(rf, 0, 180, false, p); // canopy
            p.setColor(0xFF6D4C41); c.drawCircle(0, -12, 9, p);         // driver
            p.setColor(0xFF1565C0); rf.set(-9, -8, 9, 6); c.drawRoundRect(rf, 5, 5, p);
            p.setColor(0xFF424242); rf.set(-2, -34, 2, -16); c.drawRect(rf, p);
            p.setColor(0xFFFFEB3B); c.drawCircle(0, -36, 4, p);
            if (hasPassenger && player) { p.setColor(0xFFE91E63); c.drawCircle(0, 16, 8, p); }
        } else {
            float hw = kind == 3 ? 24 : 20, hl = kind == 3 ? 44 : 34;
            p.setColor(0xFF212121);
            rf.set(-hw - 3, -hl + 8, -hw + 4, -hl + 24); c.drawRoundRect(rf, 3, 3, p);
            rf.set(hw - 4, -hl + 8, hw + 3, -hl + 24); c.drawRoundRect(rf, 3, 3, p);
            rf.set(-hw - 3, hl - 24, -hw + 4, hl - 8); c.drawRoundRect(rf, 3, 3, p);
            rf.set(hw - 4, hl - 24, hw + 3, hl - 8); c.drawRoundRect(rf, 3, 3, p);
            p.setColor(color); rf.set(-hw, -hl, hw, hl); c.drawRoundRect(rf, 12, 12, p);
            p.setColor(0xFFB3E5FC);
            if (kind == 3) { // bus windows
                for (int i = 0; i < 5; i++) { rf.set(-hw + 4, -hl + 16 + i * 15, hw - 4, -hl + 26 + i * 15); c.drawRoundRect(rf, 3, 3, p); }
                p.setColor(0xFFFFFFFF); rf.set(-hw, -6, hw, 2); c.drawRect(rf, p);
            } else if (kind == 1) { // CNG cage
                rf.set(-hw + 4, -hl + 6, hw - 4, -hl + 20); c.drawRoundRect(rf, 5, 5, p);
                p.setColor(0xFF212121); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.5f);
                for (int i = -2; i <= 2; i++) c.drawLine(i * 8, -2, i * 8, hl - 6, p);
                c.drawLine(-hw + 3, 12, hw - 3, 12, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFFFFD54F); rf.set(-hw, hl - 8, hw, hl); c.drawRect(rf, p);
            } else { // car
                rf.set(-hw + 4, -hl + 10, hw - 4, -hl + 24); c.drawRoundRect(rf, 5, 5, p);
                rf.set(-hw + 4, hl - 22, hw - 4, hl - 12); c.drawRoundRect(rf, 5, 5, p);
                p.setColor(lighten(color)); rf.set(-hw + 5, -12, hw - 5, 12); c.drawRoundRect(rf, 8, 8, p);
            }
            p.setColor(0xFFFFF9C4); c.drawCircle(-hw + 6, -hl + 3, 4, p); c.drawCircle(hw - 6, -hl + 3, 4, p);
            p.setColor(0xFFD32F2F); c.drawCircle(-hw + 6, hl - 3, 3.5f, p); c.drawCircle(hw - 6, hl - 3, 3.5f, p);
        }
        c.restore();
        if (player) {
            text(c, "MD", x, y - 52 * scale, 22 * scale, 0xFFFFD54F, Paint.Align.CENTER);
            p.setColor(0xFF00C853);
            path.reset(); path.moveTo(x - 9, y - 46 * scale); path.lineTo(x + 9, y - 46 * scale); path.lineTo(x, y - 34 * scale); path.close();
            c.drawPath(path, p);
        }
    }

    // ================= screens =================
    private void drawGame(Canvas c) {
        btnCount = 0;
        switch (state) {
            case ST_MENU: drawMenu(c); break;
            case ST_PLAY: drawPlay(c); break;
            case ST_MISSIONS: drawMissions(c); break;
            case ST_GARAGE: drawGarage(c); break;
            case ST_BADGES: drawBadges(c); break;
            case ST_MAP: drawMap(c); break;
        }
        drawToast(c);
    }

    private void drawMenu(Canvas c) {
        bgGradient(c, 0xFF0B3D2E, 0xFF04140B);
        // skyline
        float base = H * 0.47f;
        for (int i = 0; i < 9; i++) {
            float bw2 = W / 8f, bh2 = 90 + ((i * 137) % 170);
            p.setColor(i % 2 == 0 ? 0xFF14532D : 0xFF1B5E20);
            c.drawRect(i * bw2 - 10, base - bh2, i * bw2 + bw2 - 16, base, p);
            p.setColor(0xFFFFF59D);
            for (int wy = 0; wy < 4; wy++) for (int wx = 0; wx < 2; wx++)
                if ((i + wy + wx) % 3 != 0) c.drawRect(i * bw2 + 6 + wx * 22, base - bh2 + 14 + wy * 34, i * bw2 + 18 + wx * 22, base - bh2 + 26 + wy * 34, p);
        }
        // metro line + train
        p.setColor(0xFF90A4AE); c.drawRect(0, base - 150, W, base - 142, p);
        for (int i = 0; i < 5; i++) c.drawRect(30 + i * (W / 4f), base - 142, 42 + i * (W / 4f), base, p);
        float trainX = ((time * 90) % (W + 320)) - 320;
        p.setColor(0xFF00C853); rf.set(trainX, base - 188, trainX + 280, base - 150); c.drawRoundRect(rf, 14, 14, p);
        p.setColor(0xFFB3E5FC);
        for (int i = 0; i < 5; i++) c.drawRect(trainX + 14 + i * 54, base - 180, trainX + 52 + i * 54, base - 162, p);
        p.setColor(0xFFD32F2F); c.drawRect(trainX, base - 160, trainX + 280, base - 152, p);
        // road
        p.setColor(0xFF263238); c.drawRect(0, base, W, H, p);
        p.setColor(0xFFFFF59D);
        for (int i = 0; i < 8; i++) c.drawRect(W / 2f - 5, base + 16 + i * 58, W / 2f + 5, base + 46 + i * 58, p);
        // hero: big rickshaw + MD character
        float bob = (float) Math.sin(time * 3) * 5;
        drawVehicle(c, W * 0.30f, base + 120 + bob, -0.5f, 2.1f, 0, 0xFF00C853, false);
        float hx = W * 0.72f, hy = base + 96 + bob;
        p.setColor(0xFF1565C0); rf.set(hx - 26, hy, hx + 26, hy + 74); c.drawRoundRect(rf, 16, 16, p); // body
        p.setColor(0xFFFFCC80); c.drawCircle(hx, hy - 26, 27, p);                                        // head
        p.setColor(0xFF212121); rf.set(hx - 27, hy - 54, hx + 27, hy - 30); c.drawArc(rf, 180, 180, false, p); // hair
        p.setColor(0xFF00C853); rf.set(hx - 30, hy - 58, hx + 30, hy - 42); c.drawRoundRect(rf, 10, 10, p);    // cap
        p.setColor(0xFF212121); c.drawCircle(hx - 10, hy - 26, 3.5f, p); c.drawCircle(hx + 10, hy - 26, 3.5f, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(4); p.setColor(0xFF6D4C41);
        c.drawArc(hx - 12, hy - 24, hx + 12, hy - 6, 15, 150, false, p); p.setStyle(Paint.Style.FILL);
        float wave = (float) Math.sin(time * 6) * 14;
        p.setColor(0xFFFFCC80); c.drawCircle(hx + 44, hy - 34 + wave, 12, p); // waving hand
        p.setColor(0xFF1565C0); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(15);
        c.drawLine(hx + 22, hy + 16, hx + 42, hy - 26 + wave, p); p.setStyle(Paint.Style.FILL);
        text(c, "MD", hx, hy + 46, 30, Color.WHITE, Paint.Align.CENTER);

        topBar(c);
        // title
        float pulse = 1f + (float) Math.sin(time * 2.4) * 0.02f;
        c.save(); c.translate(W / 2f, 168); c.scale(pulse, pulse); c.translate(-W / 2f, -168);
        text(c, "BDXY", W / 2f - 78, 190, 104, 0xFF00E676, Paint.Align.CENTER);
        text(c, "1", W / 2f + 108, 190, 104, 0xFFFF1744, Paint.Align.CENTER);
        c.restore();
        text(c, "ঢাকা শহরের গেম 🇧🇩 Dhaka City Game", W / 2f, 238, 32, 0xFFFFF59D, Paint.Align.CENTER);
        text(c, Logic.titleForLevel(level()), W / 2f, 278, 28, Color.WHITE, Paint.Align.CENTER);

        float bw3 = Math.min(W * 0.78f, 520), bx3 = (W - bw3) / 2, y = H * 0.64f;
        button(c, 1, bx3, y, bw3, 92, "▶  PLAY / খেলো", 0xFF00C853, 44);
        float hw2 = (bw3 - 18) / 2;
        button(c, 2, bx3, y + 112, hw2, 76, "🎯 MISSIONS", 0xFFEF6C00, 30);
        button(c, 3, bx3 + hw2 + 18, y + 112, hw2, 76, "🚗 GARAGE", 0xFF1565C0, 30);
        button(c, 4, bx3, y + 206, hw2, 76, "🏅 BADGES", 0xFF6A1B9A, 30);
        button(c, 5, bx3 + hw2 + 18, y + 206, hw2, 76, "🗺 MAP", 0xFF00838F, 30);
        text(c, "v1.0 • ঢাকা প্রথমে, পরে সারা বাংলাদেশ", W / 2f, H - 26, 24, 0xFFB0BEC5, Paint.Align.CENTER);
    }

    private void drawMissions(Canvas c) {
        bgGradient(c, 0xFF102A1E, 0xFF04140B);
        topBar(c); backBtn(c); screenTitle(c, "🎯 মিশন / Missions");
        button(c, 406, W - 236, 78, 220, 52, "🆓 Free Roam", 0xFF00C853, 26);
        float cw = (W - 48) / 2f, ch = (H - 190) / 6f - 12;
        String[] icons = {"🧍", "📦", "🏁", "🪙"};
        for (int i = 0; i < Data.MISSION_COUNT; i++) {
            float x = 16 + (i % 2) * (cw + 16), y = 152 + (i / 2) * (ch + 12);
            boolean locked = i > missionUnlocked;
            rf.set(x, y, x + cw, y + ch);
            p.setColor(locked ? 0xFF37474F : 0xFF1B4332); c.drawRoundRect(rf, 18, 18, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.5f);
            p.setColor(locked ? 0xFF607D8B : 0xFF00C853); c.drawRoundRect(rf, 18, 18, p);
            p.setStyle(Paint.Style.FILL);
            if (!locked) register(100 + i, x, y, cw, ch);
            float s = (pressedId == 100 + i) ? 0.96f : 1f;
            c.save(); c.translate(x + cw / 2, y + ch / 2); c.scale(s, s); c.translate(-x - cw / 2, -y - ch / 2);
            text(c, (i + 1) + ". " + icons[Data.MIS_TYPE[i]], x + 14, y + 36, 28, Color.WHITE, Paint.Align.LEFT);
            float nfs = Math.min(23f, (cw - 24) / (Data.MIS_NAME[i].length() * 0.52f));
            text(c, Data.MIS_NAME[i], x + 14, y + 70, nfs, locked ? 0xFFB0BEC5 : 0xFFFFF59D, Paint.Align.LEFT);
            if (locked) text(c, "🔒 আগের মিশন শেষ করো", x + 14, y + ch - 16, 23, 0xFFCFD8DC, Paint.Align.LEFT);
            else {
                String st = "";
                for (int k = 0; k < 3; k++) st += k < stars[i] ? "★" : "☆";
                text(c, st + "  🪙" + Data.MIS_REWARD[i] + "  ⏱" + (int) Data.MIS_TIME[i] + "s",
                        x + 14, y + ch - 16, 25, 0xFFFFD54F, Paint.Align.LEFT);
            }
            c.restore();
        }
    }

    private void drawGarage(Canvas c) {
        bgGradient(c, 0xFF14213D, 0xFF050A18);
        topBar(c); backBtn(c); screenTitle(c, "🚗 গ্যারেজ / Garage");
        float rh = (H - 230) / 5f;
        for (int i = 0; i < 5; i++) {
            float y = 152 + i * rh;
            boolean owned = (ownedMask & (1 << i)) != 0;
            rf.set(16, y, W - 16, y + rh - 14);
            p.setColor(i == vehicle ? 0xFF1B4332 : 0xFF1E2A3A); c.drawRoundRect(rf, 20, 20, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(i == vehicle ? 4 : 2);
            p.setColor(i == vehicle ? 0xFF00E676 : 0xFF455A64); c.drawRoundRect(rf, 20, 20, p);
            p.setStyle(Paint.Style.FILL);
            int col = i == vehicle ? PAINTS[paintIdx % PAINTS.length] : Data.VEH_COLOR[i];
            drawVehicle(c, 96, y + rh / 2 - 6, 0.35f, i == 3 ? 1.15f : 1.35f, i, col, false);
            text(c, Data.VEH_BN[i] + " / " + Data.VEH_NAME[i], 176, y + 44, 28, Color.WHITE, Paint.Align.LEFT);
            // stat bars
            statBar(c, 176, y + 62, "Speed", Data.VEH_SPEED[i] / 500f);
            statBar(c, 176, y + 94, "Handle", Data.VEH_HANDLING[i] / 3.4f);
            String label; int bc;
            if (i == vehicle) { label = "✅ Selected"; bc = 0xFF00C853; }
            else if (owned) { label = "Select / নাও"; bc = 0xFF1565C0; }
            else { label = "🪙 " + Data.VEH_COST[i]; bc = coins >= Data.VEH_COST[i] ? 0xFFEF6C00 : 0xFF616161; }
            button(c, 200 + i, W - 226, y + rh / 2 - 36, 196, 64, label, bc, 27);
        }
        button(c, 210, W / 2f - 190, H - 76, 380, 58, "🎨 রং বদলাও / Change Paint", 0xFF6A1B9A, 27);
    }

    private void statBar(Canvas c, float x, float y, String label, float frac) {
        text(c, label, x, y + 20, 22, 0xFFB0BEC5, Paint.Align.LEFT);
        rf.set(x + 104, y + 2, x + 104 + 190, y + 20);
        p.setColor(0xFF37474F); c.drawRoundRect(rf, 8, 8, p);
        rf.set(x + 104, y + 2, x + 104 + 190 * Logic.clamp(frac, 0, 1), y + 20);
        p.setColor(0xFF00E676); c.drawRoundRect(rf, 8, 8, p);
    }

    private void drawBadges(Canvas c) {
        bgGradient(c, 0xFF1A1033, 0xFF07061A);
        topBar(c); backBtn(c); screenTitle(c, "🏅 ব্যাজ / Badges");
        // profile card
        rf.set(16, 148, W - 16, 300);
        p.setColor(0xFF241447); c.drawRoundRect(rf, 24, 24, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3); p.setColor(0xFFFFD54F);
        c.drawRoundRect(rf, 24, 24, p); p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF00C853); c.drawCircle(96, 224, 56, p);
        p.setColor(0xFFFFCC80); c.drawCircle(96, 208, 30, p);
        p.setColor(0xFF1565C0); rf.set(66, 236, 126, 272); c.drawRoundRect(rf, 14, 14, p);
        text(c, "MD", 176, 196, 46, Color.WHITE, Paint.Align.LEFT);
        text(c, Logic.titleForLevel(level()) + " • Lv " + level(), 176, 234, 27, 0xFFFFD54F, Paint.Align.LEFT);
        rf.set(176, 250, W - 44, 272); p.setColor(0xFF37474F); c.drawRoundRect(rf, 10, 10, p);
        rf.set(176, 250, 176 + (W - 220) * (Logic.xpIntoLevel(xp) / 300f), 272);
        p.setColor(0xFF00E676); c.drawRoundRect(rf, 10, 10, p);
        text(c, "XP " + Logic.xpIntoLevel(xp) + "/300 • 🎯" + missionsDone + " • ⭐" + totalStars()
                + " • 🛣" + (int) distanceM + "m", 176, 296, 23, 0xFFCFD8DC, Paint.Align.LEFT);

        float cw = (W - 64) / 3f, ch = (H - 470) / 4f;
        for (int i = 0; i < Data.BADGE_COUNT; i++) {
            float x = 16 + (i % 3) * (cw + 16), y = 318 + (i / 3) * (ch + 10);
            boolean un = Logic.badgeUnlocked(Data.BADGE_KIND[i], Data.BADGE_NEED[i], missionsDone,
                    coinsEarned, distanceM, level(), vehiclesOwned(), totalStars());
            boolean claimed = (claimedMask & (1 << i)) != 0;
            rf.set(x, y, x + cw, y + ch);
            p.setColor(un ? 0xFF2A1B4D : 0xFF263238); c.drawRoundRect(rf, 18, 18, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.5f);
            p.setColor(un ? 0xFFFFD54F : 0xFF546E7A); c.drawRoundRect(rf, 18, 18, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(un ? Data.BADGE_COLOR[i] : 0xFF455A64);
            c.drawCircle(x + cw / 2, y + 52, 36, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3); p.setColor(un ? 0xFFFFD54F : 0xFF78909C);
            c.drawCircle(x + cw / 2, y + 52, 36, p); p.setStyle(Paint.Style.FILL);
            text(c, un ? Data.BADGE_ICON[i] : "🔒", x + cw / 2, y + 66, 36, Color.WHITE, Paint.Align.CENTER);
            text(c, Data.BADGE_NAME[i], x + cw / 2, y + 116, 24, un ? Color.WHITE : 0xFF90A4AE, Paint.Align.CENTER);
            if (un && !claimed) button(c, 300 + i, x + 14, y + ch - 52, cw - 28, 44, "Claim 🪙" + Data.BADGE_CLAIM_COINS, 0xFFEF6C00, 23);
            else text(c, claimed ? "✅ Claimed" : Data.BADGE_HOW[i], x + cw / 2, y + ch - 20, 19,
                    claimed ? 0xFF00E676 : 0xFFB0BEC5, Paint.Align.CENTER);
        }
        text(c, "ℹ️ ব্যাজ শুধু গেমের ভিতরে — আসল সোশ্যাল মিডিয়া ব্যাজ নয় / In-game badges only",
                W / 2f, H - 22, 22, 0xFFB0BEC5, Paint.Align.CENTER);
    }

    private void drawMap(Canvas c) {
        bgGradient(c, 0xFF06281E, 0xFF03130D);
        topBar(c); backBtn(c); screenTitle(c, "🗺 বাংলাদেশ / Bangladesh Map");
        // stylised Bangladesh outline (normalised points)
        float[] px = {0.30f, 0.38f, 0.44f, 0.52f, 0.60f, 0.72f, 0.88f, 0.94f, 0.90f, 0.84f, 0.88f,
                      0.80f, 0.72f, 0.62f, 0.56f, 0.48f, 0.40f, 0.30f, 0.20f, 0.14f, 0.18f, 0.24f};
        float[] py = {0.06f, 0.10f, 0.20f, 0.16f, 0.24f, 0.24f, 0.30f, 0.42f, 0.52f, 0.62f, 0.78f,
                      0.92f, 0.84f, 0.82f, 0.90f, 0.84f, 0.88f, 0.80f, 0.66f, 0.50f, 0.32f, 0.16f};
        float mx = 30, my = 160, mw = W - 60, mh = H * 0.52f;
        path.reset();
        for (int i = 0; i < px.length; i++) {
            float X = mx + px[i] * mw, Y = my + py[i] * mh;
            if (i == 0) path.moveTo(X, Y); else path.lineTo(X, Y);
        }
        path.close();
        p.setColor(0xFF14532D); c.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(4); p.setColor(0xFF00E676);
        c.drawPath(path, p); p.setStyle(Paint.Style.FILL);
        // red disc like the flag, behind Dhaka
        p.setColor(0x66F44336);
        c.drawCircle(mx + 0.46f * mw, my + 0.50f * mh, mw * 0.16f, p);
        for (int i = 0; i < Data.DIV_NAME.length; i++) {
            float X = mx + Data.DIV_X[i] * mw, Y = my + Data.DIV_Y[i] * mh;
            boolean open = i == 0;
            float pulse = open ? 1f + (float) Math.sin(time * 4) * 0.18f : 1f;
            p.setColor(open ? 0xFF00E676 : 0xFF607D8B);
            c.drawCircle(X, Y, 17 * pulse, p);
            text(c, open ? "★" : "🔒", X, Y + 9, 24, Color.WHITE, Paint.Align.CENTER);
            text(c, Data.DIV_NAME[i], X, Y + 44, 24, open ? 0xFFFFF59D : 0xFFB0BEC5, Paint.Align.CENTER);
        }
        float ly = my + mh + 34;
        button(c, 1, W / 2f - 210, ly, 420, 78, "▶ ঢাকায় খেলো / Play Dhaka", 0xFF00C853, 32);
        text(c, "🔒 চট্টগ্রাম • খুলনা • রাজশাহী • সিলেট", W / 2f, ly + 128, 27, 0xFFCFD8DC, Paint.Align.CENTER);
        text(c, "বরিশাল • রংপুর • ময়মনসিংহ — Coming Soon / শীঘ্রই আসছে", W / 2f, ly + 166, 27, 0xFFCFD8DC, Paint.Align.CENTER);
        text(c, "আগে ঢাকা, পরে সারা বাংলাদেশ! 🇧🇩", W / 2f, ly + 210, 28, 0xFFFFD54F, Paint.Align.CENTER);
    }

    // ================= gameplay rendering =================
    private void drawPlay(Canvas c) {
        float shX = shake > 0 ? (rng.nextFloat() - 0.5f) * shake : 0;
        float shY = shake > 0 ? (rng.nextFloat() - 0.5f) * shake : 0;
        float ox = W / 2f - camX + shX, oy = H / 2f - camY + shY;
        float vx0 = camX - W / 2f - 80, vx1 = camX + W / 2f + 80;
        float vy0 = camY - H / 2f - 80, vy1 = camY + H / 2f + 80;

        p.setColor(0xFF2E7D32); c.drawRect(0, 0, W, H, p); // ground
        // Hatirjheel lake
        rf.set(1720 - 430 + ox, 1250 - 320 + oy, 1720 + 430 + ox, 1250 + 320 + oy);
        p.setColor(0xFF0288D1); c.drawOval(rf, p);
        p.setColor(0xFF4FC3F7); rf.inset(26, 26); c.drawOval(rf, p);
        text(c, "হাতিরঝিল লেক", 1720 + ox, 1250 + oy, 34, Color.WHITE, Paint.Align.CENTER);

        // roads
        p.setColor(0xFF37474F);
        for (float rx : ROAD_X) if (rx > vx0 - ROAD_W && rx < vx1 + ROAD_W)
            c.drawRect(rx - ROAD_W / 2 + ox, oy, rx + ROAD_W / 2 + ox, Data.WORLD_H + oy, p);
        for (float ry : ROAD_Y) if (ry > vy0 - ROAD_W && ry < vy1 + ROAD_W)
            c.drawRect(ox, ry - ROAD_W / 2 + oy, Data.WORLD_W + ox, ry + ROAD_W / 2 + oy, p);
        // lane dashes
        p.setColor(0xFFFFF59D);
        for (float rx : ROAD_X) {
            if (rx < vx0 - ROAD_W || rx > vx1 + ROAD_W) continue;
            for (float y = Math.max(0, vy0); y < Math.min(Data.WORLD_H, vy1); y += 64)
                c.drawRect(rx - 3 + ox, y + oy, rx + 3 + ox, y + 34 + oy, p);
        }
        for (float ry : ROAD_Y) {
            if (ry < vy0 - ROAD_W || ry > vy1 + ROAD_W) continue;
            for (float x = Math.max(0, vx0); x < Math.min(Data.WORLD_W, vx1); x += 64)
                c.drawRect(x + ox, ry - 3 + oy, x + 34 + ox, ry + 3 + oy, p);
        }
        // metro line (diagonal elevated)
        p.setColor(0xFF90A4AE); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(13);
        c.drawLine(120 + ox, 320 + oy, 2480 + ox, 2620 + oy, p);
        p.setStrokeWidth(4); p.setColor(0xFFECEFF1);
        c.drawLine(120 + ox, 314 + oy, 2480 + ox, 2614 + oy, p);
        c.drawLine(120 + ox, 326 + oy, 2480 + ox, 2626 + oy, p);
        p.setStyle(Paint.Style.FILL); p.setColor(0xFF78909C);
        for (int i = 0; i <= 12; i++) {
            float X = 120 + (2480 - 120) * i / 12f + ox, Y = 320 + (2620 - 320) * i / 12f + oy;
            if (X > -40 && X < W + 40 && Y > -40 && Y < H + 40) c.drawCircle(X, Y, 11, p);
        }
        float mf = (time * 0.045f) % 1f;
        float mtx = 120 + (2480 - 120) * mf + ox, mty = 320 + (2620 - 320) * mf + oy;
        if (mtx > -160 && mtx < W + 160 && mty > -80 && mty < H + 80) {
            c.save(); c.translate(mtx, mty); c.rotate(44.3f);
            p.setColor(0xFF00C853); rf.set(-95, -17, 95, 17); c.drawRoundRect(rf, 14, 14, p);
            p.setColor(0xFFB3E5FC);
            for (int i = 0; i < 4; i++) c.drawRect(-80 + i * 44, -10, -48 + i * 44, 4, p);
            p.setColor(0xFFD32F2F); c.drawRect(-95, 8, 95, 14, p);
            c.restore();
        }
        // buildings with pseudo-3D roofs + shop signs
        for (int i = 0; i < bCount; i++) {
            if (bx[i] + bw[i] < vx0 || bx[i] > vx1 || by[i] + bh[i] < vy0 || by[i] > vy1) continue;
            float X = bx[i] + ox, Y = by[i] + oy;
            p.setColor(0x55000000); c.drawRect(X + 12, Y + 14, X + bw[i] + 12, Y + bh[i] + 14, p);
            p.setColor(darken(bcol[i])); c.drawRect(X, Y + bh[i] - 16, X + bw[i], Y + bh[i], p);
            p.setColor(bcol[i]); c.drawRect(X, Y, X + bw[i], Y + bh[i] - 14, p);
            p.setColor(0xFFECEFF1);
            for (int wy = 0; wy < 3; wy++) for (int wx = 0; wx < 3; wx++)
                c.drawRect(X + 12 + wx * (bw[i] - 24) / 3f, Y + 12 + wy * (bh[i] - 50) / 3f,
                        X + 26 + wx * (bw[i] - 24) / 3f, Y + 26 + wy * (bh[i] - 50) / 3f, p);
            rf.set(X + 4, Y + bh[i] - 44, X + bw[i] - 4, Y + bh[i] - 16);
            p.setColor(0xFFC62828); c.drawRoundRect(rf, 6, 6, p);
            text(c, SHOPS[bsign[i]], X + bw[i] / 2, Y + bh[i] - 24, 21, Color.WHITE, Paint.Align.CENTER);
        }
        // place sign boards
        for (int i = 0; i < Data.PLACE_BN.length; i++) {
            float X = Data.PLACE_X[i] + ox, Y = Data.PLACE_Y[i] + oy;
            if (X < -180 || X > W + 180 || Y < -80 || Y > H + 80) continue;
            rf.set(X - 96, Y - 128, X + 96, Y - 74);
            p.setColor(0xFF00695C); c.drawRoundRect(rf, 12, 12, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3); p.setColor(Color.WHITE);
            c.drawRoundRect(rf, 12, 12, p); p.setStyle(Paint.Style.FILL);
            text(c, Data.PLACE_BN[i], X, Y - 94, 30, Color.WHITE, Paint.Align.CENTER);
            text(c, Data.PLACE_EN[i], X, Y - 78, 19, 0xFFB2DFDB, Paint.Align.CENTER);
            p.setColor(0xFF455A64); c.drawRect(X - 4, Y - 74, X + 4, Y - 30, p);
        }
        // trees
        for (int i = 0; i < treeCount; i++) {
            float X = treeX[i] + ox, Y = treeY[i] + oy;
            if (X < -50 || X > W + 50 || Y < -50 || Y > H + 50) continue;
            p.setColor(0xFF5D4037); c.drawRect(X - 4, Y, X + 4, Y + 16, p);
            p.setColor(0xFF1B5E20); c.drawCircle(X, Y - 8, 24, p);
            p.setColor(0xFF2E7D32); c.drawCircle(X - 8, Y - 16, 16, p);
            p.setColor(0xFF43A047); c.drawCircle(X + 9, Y - 14, 13, p);
        }
        // coins
        for (int i = 0; i < coinX.length; i++) {
            if (!coinOn[i]) continue;
            float X = coinX[i] + ox, Y = coinY[i] + oy;
            if (X < -40 || X > W + 40 || Y < -40 || Y > H + 40) continue;
            float sq = Math.abs((float) Math.sin(time * 4 + i)) * 0.7f + 0.3f;
            p.setColor(0xFFFFC107); rf.set(X - 15 * sq, Y - 15, X + 15 * sq, Y + 15); c.drawOval(rf, p);
            p.setColor(0xFFFF8F00); rf.set(X - 10 * sq, Y - 10, X + 10 * sq, Y + 10); c.drawOval(rf, p);
            text(c, "৳", X, Y + 7, 18, 0xFFFFF8E1, Paint.Align.CENTER);
        }
        // target beacon
        if (activeMission >= 0 && Data.MIS_TYPE[activeMission] != Data.M_COINS && targetIdx < targetCount) {
            float X = tx[targetIdx] + ox, Y = ty[targetIdx] + oy;
            float pulse = 1f + (float) Math.sin(time * 5) * 0.2f;
            p.setColor(0x55FFEB3B); c.drawRect(X - 26, Y - 190, X + 26, Y, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(6); p.setColor(0xFFFFEB3B);
            c.drawCircle(X, Y, 46 * pulse, p); p.setStyle(Paint.Style.FILL);
            text(c, targetIcon(), X, Y - 196, 52, Color.WHITE, Paint.Align.CENTER);
            if (Data.MIS_TYPE[activeMission] == Data.M_PASSENGER && targetIdx == 0) {
                p.setColor(0xFFE91E63); c.drawCircle(X, Y + 8, 13, p);
                p.setColor(0xFFFFCC80); c.drawCircle(X, Y - 14, 10, p);
            }
        }
        // pedestrians
        for (int i = 0; i < peds.length; i++) {
            float X = peds[i][0] + ox, Y = peds[i][1] + oy;
            if (X < -30 || X > W + 30 || Y < -30 || Y > H + 30) continue;
            p.setColor(PAINTS[(int) peds[i][4]]); c.drawCircle(X, Y + 6, 10, p);
            p.setColor(0xFFFFCC80); c.drawCircle(X, Y - 8, 7.5f, p);
        }
        // traffic
        for (int i = 0; i < traffic.length; i++) {
            float X = traffic[i][0] + ox, Y = traffic[i][1] + oy;
            if (X < -90 || X > W + 90 || Y < -90 || Y > H + 90) continue;
            boolean vert = traffic[i][7] == 1;
            float ang = vert ? (traffic[i][4] > 0 ? (float) Math.PI : 0f)
                             : (traffic[i][4] > 0 ? (float) Math.PI / 2 : -(float) Math.PI / 2);
            drawVehicle(c, X, Y, ang, 1f, (int) traffic[i][5], PAINTS[(int) traffic[i][6]], false);
        }
        // player
        drawVehicle(c, pl[0] + ox, pl[1] + oy, pl[2], 1.12f, vehicle, PAINTS[paintIdx % PAINTS.length], true);

        drawHud(c);
        if (paused) drawPause(c);
        else if (gameOver) drawOver(c, false);
        else if (won) drawOver(c, true);
    }

    private int darken(int color) {
        return Color.rgb((int) (Color.red(color) * 0.62f), (int) (Color.green(color) * 0.62f),
                (int) (Color.blue(color) * 0.62f));
    }

    private String targetIcon() {
        int t = Data.MIS_TYPE[activeMission];
        if (t == Data.M_PASSENGER) return targetIdx == 0 ? "🧍" : "🏁";
        if (t == Data.M_DELIVERY) return targetIdx == 0 ? "📦" : "🏠";
        return "🏁";
    }

    private String objective() {
        if (activeMission < 0) return "🆓 ফ্রি রোম / Free Roam";
        int t = Data.MIS_TYPE[activeMission];
        if (t == Data.M_COINS) return "🪙 কয়েন / Coins: " + coinsGot + "/" + coinsNeeded;
        String dest = "";
        if (t == Data.M_PASSENGER) dest = targetIdx == 0 ? "🧍 যাত্রী তোলো / Pick up" : "🏁 যাত্রী পৌঁছে দাও / Drop off";
        else if (t == Data.M_DELIVERY) dest = targetIdx == 0 ? "📦 পার্সেল নাও / Pick up" : "🏠 পার্সেল দাও / Deliver";
        else dest = "🏁 চেকপয়েন্ট " + (targetIdx + 1) + "/" + targetCount;
        if (targetIdx < targetCount) {
            float d = (float) Math.hypot(tx[targetIdx] - pl[0], ty[targetIdx] - pl[1]) / 10f;
            dest += " • " + (int) d + "m";
        }
        return dest;
    }

    private void drawHud(Canvas c) {
        p.setColor(0xB304140B); c.drawRect(0, 0, W, 64, p);
        text(c, "🪙 " + coins, 16, 43, 30, 0xFFFFD54F, Paint.Align.LEFT);
        text(c, "🏆 " + score, W * 0.30f, 43, 30, Color.WHITE, Paint.Align.LEFT);
        if (activeMission >= 0)
            text(c, "⏱ " + Math.max(0, (int) Math.ceil(timer)), W * 0.50f, 43, 32,
                    timer < 12 ? 0xFFFF5252 : Color.WHITE, Paint.Align.LEFT);
        // health bar
        rf.set(W - 252, 18, W - 140, 44); p.setColor(0xFF37474F); c.drawRoundRect(rf, 10, 10, p);
        rf.set(W - 252, 18, W - 252 + 112 * Logic.clamp(health / 100f, 0, 1), 44);
        p.setColor(health > 45 ? 0xFF00E676 : 0xFFFF1744); c.drawRoundRect(rf, 10, 10, p);
        text(c, "❤", W - 246, 41, 22, Color.WHITE, Paint.Align.LEFT);
        button(c, 400, W - 124, 8, 52, 48, "⏸", 0xFF37474F, 26);
        button(c, 7, W - 64, 8, 52, 48, sound.muted ? "🔇" : "🔊", 0xFF37474F, 26);
        // objective banner
        rf.set(14, 74, W - 150, 122); p.setColor(0xAA04140B); c.drawRoundRect(rf, 16, 16, p);
        text(c, objective(), 28, 107, 25, 0xFFFFF59D, Paint.Align.LEFT);
        // speed
        text(c, Math.abs((int) (pl[3] * 0.36f)) + " km/h", W - 24, 160, 28, Color.WHITE, Paint.Align.RIGHT);
        drawMinimap(c);
        // direction arrow to target
        if (activeMission >= 0 && Data.MIS_TYPE[activeMission] != Data.M_COINS && targetIdx < targetCount
                && !paused && !gameOver && !won) {
            float ang = (float) Math.atan2(tx[targetIdx] - pl[0], -(ty[targetIdx] - pl[1]));
            float ax = W / 2f, ay = 190;
            c.save(); c.translate(ax, ay); c.rotate((float) Math.toDegrees(ang));
            p.setColor(0xFFFFEB3B);
            path.reset(); path.moveTo(0, -34); path.lineTo(20, 16); path.lineTo(0, 4); path.lineTo(-20, 16); path.close();
            c.drawPath(path, p); c.restore();
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3); p.setColor(0x88FFFFFF);
            c.drawCircle(ax, ay, 44, p); p.setStyle(Paint.Style.FILL);
        }
        if (!paused && !gameOver && !won) drawControls(c);
    }

    private void drawMinimap(Canvas c) {
        float mw = 122, mh = mw * Data.WORLD_H / Data.WORLD_W;
        float x = W - mw - 14, y = 176;
        rf.set(x - 4, y - 4, x + mw + 4, y + mh + 4);
        p.setColor(0xCC04140B); c.drawRoundRect(rf, 12, 12, p);
        p.setColor(0xFF1B5E20); c.drawRect(x, y, x + mw, y + mh, p);
        p.setColor(0xFF90A4AE);
        for (float rx : ROAD_X) c.drawRect(x + rx / Data.WORLD_W * mw - 1.5f, y, x + rx / Data.WORLD_W * mw + 1.5f, y + mh, p);
        for (float ry : ROAD_Y) c.drawRect(x, y + ry / Data.WORLD_H * mh - 1.5f, x + mw, y + ry / Data.WORLD_H * mh + 1.5f, p);
        p.setColor(0xFF0288D1);
        c.drawOval(x + (1720 - 430) / Data.WORLD_W * mw, y + (1250 - 320) / Data.WORLD_H * mh,
                x + (1720 + 430) / Data.WORLD_W * mw, y + (1250 + 320) / Data.WORLD_H * mh, p);
        if (activeMission >= 0 && targetIdx < targetCount) {
            p.setColor(0xFFFFEB3B);
            c.drawCircle(x + tx[targetIdx] / Data.WORLD_W * mw, y + ty[targetIdx] / Data.WORLD_H * mh, 6, p);
        }
        p.setColor(0xFFFF1744);
        c.drawCircle(x + pl[0] / Data.WORLD_W * mw, y + pl[1] / Data.WORLD_H * mh, 6, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.5f); p.setColor(Color.WHITE);
        c.drawCircle(x + pl[0] / Data.WORLD_W * mw, y + pl[1] / Data.WORLD_H * mh, 6, p);
        p.setStyle(Paint.Style.FILL);
    }

    private float joyBaseX() { return 128; }
    private float joyBaseY() { return H - 150; }

    private void drawControls(Canvas c) {
        // joystick
        p.setColor(0x5537474F); c.drawCircle(joyBaseX(), joyBaseY(), 92, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3); p.setColor(0xAAFFFFFF);
        c.drawCircle(joyBaseX(), joyBaseY(), 92, p); p.setStyle(Paint.Style.FILL);
        float kx = joyBaseX() + Logic.clamp(joyDX, -58, 58), ky = joyBaseY() + Logic.clamp(joyDY, -58, 58);
        p.setColor(0xCC00C853); c.drawCircle(kx, ky, 42, p);
        text(c, "🕹", kx, ky + 13, 36, Color.WHITE, Paint.Align.CENTER);
        // pedals + horn
        pedal(c, W - 108, H - 128, 76, gasOn, 0xFF00C853, "SPEED", "⬆");
        pedal(c, W - 236, H - 104, 64, brakeOn, 0xFFD32F2F, "BRAKE", "⬇");
        pedal(c, W - 108, H - 300, 56, hornId != -1, 0xFFEF6C00, "HORN", "📯");
    }

    private void pedal(Canvas c, float x, float y, float r, boolean on, int color, String label, String icon) {
        p.setColor(on ? color : 0xAA263238); c.drawCircle(x, y, r * (on ? 0.92f : 1f), p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3.5f); p.setColor(Color.WHITE);
        c.drawCircle(x, y, r * (on ? 0.92f : 1f), p); p.setStyle(Paint.Style.FILL);
        text(c, icon, x, y + 4, r * 0.62f, Color.WHITE, Paint.Align.CENTER);
        text(c, label, x, y + r * 0.62f, 21, Color.WHITE, Paint.Align.CENTER);
    }

    private void dim(Canvas c) { p.setColor(0xB3000000); c.drawRect(0, 0, W, H, p); }

    private void drawPause(Canvas c) {
        dim(c);
        text(c, "⏸ বিরতি / Paused", W / 2f, H * 0.32f, 54, Color.WHITE, Paint.Align.CENTER);
        float bw = Math.min(W * 0.72f, 460), bx = (W - bw) / 2;
        button(c, 401, bx, H * 0.40f, bw, 84, "▶ Resume / আবার খেলো", 0xFF00C853, 34);
        button(c, 402, bx, H * 0.40f + 104, bw, 84, "🔄 Restart / নতুন করে", 0xFFEF6C00, 34);
        button(c, 403, bx, H * 0.40f + 208, bw, 84, "🏠 Menu / মেনু", 0xFFC62828, 34);
    }

    private void drawOver(Canvas c, boolean win) {
        dim(c);
        float bw = Math.min(W * 0.8f, 520), bx = (W - bw) / 2, y = H * 0.24f;
        rf.set(bx - 16, y - 90, bx + bw + 16, y + 530);
        p.setColor(0xFF10231A); c.drawRoundRect(rf, 30, 30, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(4);
        p.setColor(win ? 0xFFFFD54F : 0xFFFF1744); c.drawRoundRect(rf, 30, 30, p);
        p.setStyle(Paint.Style.FILL);
        if (win) {
            text(c, "🎉 মিশন সফল!", W / 2f, y, 56, 0xFF00E676, Paint.Align.CENTER);
            text(c, "Mission Complete!", W / 2f, y + 48, 32, Color.WHITE, Paint.Align.CENTER);
            String st = "";
            for (int k = 0; k < 3; k++) st += k < lastStars ? "★" : "☆";
            text(c, st, W / 2f, y + 128, 76, 0xFFFFD54F, Paint.Align.CENTER);
            text(c, "🪙 +" + (int) lastReward + "   🏆 " + score + (lastStars == 3 ? "   💎 +1" : ""),
                    W / 2f, y + 186, 36, Color.WHITE, Paint.Align.CENTER);
        } else {
            text(c, "💥 গেম ওভার", W / 2f, y, 56, 0xFFFF5252, Paint.Align.CENTER);
            text(c, "Game Over", W / 2f, y + 48, 32, Color.WHITE, Paint.Align.CENTER);
            text(c, overReason, W / 2f, y + 118, 30, 0xFFFFF59D, Paint.Align.CENTER);
            text(c, "🏆 " + score + "   🪙 +" + sessionCoins, W / 2f, y + 176, 34, Color.WHITE, Paint.Align.CENTER);
        }
        if (win && activeMission >= 0 && activeMission < Data.MISSION_COUNT - 1)
            button(c, 405, bx, y + 226, bw, 80, "⏭ পরের মিশন / Next Mission", 0xFF00C853, 32);
        button(c, 404, bx, y + 326, bw, 80, "🔄 আবার খেলো / Retry", 0xFFEF6C00, 32);
        button(c, 403, bx, y + 426, bw, 80, "🏠 Menu / মেনু", 0xFFC62828, 32);
    }

    // ================= touch =================
    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        int idx = e.getActionIndex();
        float x = e.getX(idx), y = e.getY(idx);
        int id = e.getPointerId(idx);
        boolean inPlay = state == ST_PLAY && !paused && !gameOver && !won;
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            if (inPlay) {
                if (dist(x, y, joyBaseX(), joyBaseY()) < 130 && joyId == -1) {
                    joyId = id; joyX = x; joyY = y; joyDX = 0; joyDY = 0; return true;
                }
                if (dist(x, y, W - 108, H - 128) < 92) { gasId = id; gasOn = true; return true; }
                if (dist(x, y, W - 236, H - 104) < 80) { brakeId = id; brakeOn = true; return true; }
                if (dist(x, y, W - 108, H - 300) < 72) { hornId = id; sound.horn(); return true; }
            }
            pressedId = hitButton(x, y);
        } else if (action == MotionEvent.ACTION_MOVE) {
            for (int i = 0; i < e.getPointerCount(); i++) {
                if (e.getPointerId(i) == joyId) { joyDX = e.getX(i) - joyX; joyDY = e.getY(i) - joyY; }
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP
                || action == MotionEvent.ACTION_CANCEL) {
            if (id == joyId) { joyId = -1; joyDX = 0; joyDY = 0; }
            if (id == gasId) { gasId = -1; gasOn = false; }
            if (id == brakeId) { brakeId = -1; brakeOn = false; }
            if (id == hornId) hornId = -1;
            if (action != MotionEvent.ACTION_CANCEL && pressedId != -1 && hitButton(x, y) == pressedId)
                onButton(pressedId);
            pressedId = -1;
        }
        return true;
    }

    private float dist(float ax, float ay, float bx2, float by2) {
        return (float) Math.hypot(ax - bx2, ay - by2);
    }

    private int hitButton(float x, float y) {
        for (int i = btnCount - 1; i >= 0; i--)
            if (btnRect[i].contains(x, y)) return btnId[i];
        return -1;
    }

    private void onButton(int id) {
        if (id == 7) {
            sound.muted = !sound.muted;
            toast(sound.muted ? "🔇 শব্দ বন্ধ / Sound OFF" : "🔊 শব্দ চালু / Sound ON");
            if (!sound.muted) sound.coin();
            save(); return;
        }
        sound.coin();
        switch (id) {
            case 1: startMission(missionUnlocked); break;
            case 2: state = ST_MISSIONS; break;
            case 3: state = ST_GARAGE; break;
            case 4: state = ST_BADGES; break;
            case 5: state = ST_MAP; break;
            case 6: state = ST_MENU; save(); break;
            case 210:
                paintIdx = (paintIdx + 1) % PAINTS.length;
                toast("🎨 নতুন রং! / New paint!"); save(); break;
            case 400: if (!won && !gameOver) { paused = true; save(); } break;
            case 401: paused = false; break;
            case 402: case 404: startMission(activeMission); break;
            case 403:
                paused = false; gameOver = false; won = false; state = ST_MENU; save(); break;
            case 405: startMission(Math.min(activeMission + 1, Data.MISSION_COUNT - 1)); break;
            case 406: startMission(-1); break;
            default:
                if (id >= 100 && id < 100 + Data.MISSION_COUNT) startMission(id - 100);
                else if (id >= 200 && id < 205) buyOrSelect(id - 200);
                else if (id >= 300 && id < 300 + Data.BADGE_COUNT) claimBadge(id - 300);
                break;
        }
    }

    private void buyOrSelect(int i) {
        if ((ownedMask & (1 << i)) != 0) {
            vehicle = i; paintIdx = indexOfPaint(Data.VEH_COLOR[i]);
            toast("✅ " + Data.VEH_BN[i] + " সিলেক্ট হয়েছে / Selected"); save(); return;
        }
        int left = Logic.buyVehicle(coins, Data.VEH_COST[i], false);
        if (left < 0) { toast("🪙 কয়েন কম! লাগবে " + Data.VEH_COST[i] + " / Not enough coins"); return; }
        coins = left; ownedMask |= (1 << i); vehicle = i;
        paintIdx = indexOfPaint(Data.VEH_COLOR[i]);
        xp += 40;
        toast("🎉 " + Data.VEH_BN[i] + " কিনেছো! / Bought " + Data.VEH_NAME[i]);
        sound.win(); save();
    }

    private int indexOfPaint(int color) {
        for (int i = 0; i < PAINTS.length; i++) if (PAINTS[i] == color) return i;
        return 0;
    }

    private void claimBadge(int i) {
        boolean un = Logic.badgeUnlocked(Data.BADGE_KIND[i], Data.BADGE_NEED[i], missionsDone,
                coinsEarned, distanceM, level(), vehiclesOwned(), totalStars());
        if (!un || (claimedMask & (1 << i)) != 0) return;
        claimedMask |= (1 << i);
        coins += Data.BADGE_CLAIM_COINS; coinsEarned += Data.BADGE_CLAIM_COINS; xp += 30;
        toast("🏅 " + Data.BADGE_NAME[i] + " ব্যাজ! +" + Data.BADGE_CLAIM_COINS + " 🪙");
        sound.win(); save();
    }
}
