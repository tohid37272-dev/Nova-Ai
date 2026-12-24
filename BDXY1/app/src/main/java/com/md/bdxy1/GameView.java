package com.md.bdxy1;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.io.InputStream;
import java.util.Random;

/**
 * BDXY 1 v2.0 — landscape, pseudo-3D behind-vehicle Dhaka driving.
 * Composition matches previews-v2: menu title left / hero right, rickshaw large
 * bottom-centre, road to horizon, buildings+signs both sides, metro overhead,
 * minimap top-left, mission banner top-centre, coins top-right,
 * steering bottom-left, horn + speedometer bottom-right.
 */
public class GameView extends SurfaceView implements SurfaceHolder.Callback, Runnable {
    static final int SCR_MENU = 0, SCR_MISSIONS = 1, SCR_GARAGE = 2, SCR_BADGES = 3,
            SCR_MAP = 4, SCR_PLAY = 5;
    static final int B_PLAY = 1, B_MISSIONS = 2, B_GARAGE = 3, B_BADGES = 4, B_MAP = 5,
            B_BACK = 6, B_MUTE = 7, B_PAUSE = 8, B_RESUME = 9, B_RESTART = 10, B_MENU = 11,
            B_NEXT = 12, B_RETRY = 13, B_BUY = 14, B_PREV = 15, B_NEXTVEH = 16, B_FREE = 17,
            B_MISSION0 = 100, B_BADGE0 = 200, B_PAINT0 = 300;

    static final float SEG = 200f;
    static final int SEG_N = 900;
    static final float TRACK = SEG * SEG_N;
    static final float ROAD_W = 2100f;
    static final float CAM_H = 1150f;
    static final float CAM_DEPTH = 0.84f;
    static final float PLAYER_Z = CAM_H * CAM_DEPTH;
    static final int DRAW = 95;

    private final Context ctx;
    private final Sound sound = new Sound();
    private Thread thread;
    private volatile boolean running;
    private int viewW = 1600, viewH = 900;
    private Bitmap menuBg, roadBg, heroImg;
    private boolean mutedSave;

    int coins, diamonds, xp, vehicle, ownedMask, missionUnlocked, claimedMask;
    int missionsDone, coinsEarned;
    float distanceM;
    final int[] stars = new int[Data.MISSION_COUNT];
    int paintIdx = -1;
    static final int[] PAINTS = {0xFFD32F2F, 0xFF2E9E4F, 0xFF1565C0, 0xFFFF8F00, 0xFF6A1B9A, 0xFF00838F};

    int screen = SCR_MENU;
    int garageSel = 0;
    String toast = "";
    float toastT = 0f;
    long pressedAt = 0;
    int pressedId = -1;

    final int[] btnId = new int[80];
    final RectF[] btnRect = new RectF[80];
    int btnCount = 0;

    final float[] segCurve = new float[SEG_N];
    final float[] segY = new float[SEG_N];
    final byte[] segZone = new byte[SEG_N];

    int mission = -1;
    float pos, playerX, speed, runDistM, timeLeft, timeUsed, health, score;
    int runCoins, collected, checkpointIdx, crashes, overtakes;
    boolean paused, finished, won, countdownOn;
    float countdown, shake, bgShift, popupT;
    String popup = "";
    float finishReward;
    int finishStars;
    float tiltSteer = 0f;

    final int[] pointerCtl = new int[12];
    boolean ctlLeft, ctlRight, ctlGas, ctlBrake;

    static final int CARS = 26, COINS_N = 42;
    final float[] carZ = new float[CARS], carX = new float[CARS], carSpd = new float[CARS];
    final int[] carKind = new int[CARS], carColor = new int[CARS];
    final float[] coinZ = new float[COINS_N], coinX = new float[COINS_N];
    final boolean[] coinTaken = new boolean[COINS_N];
    final Random rnd = new Random(20261224L);
    float animT = 0f;

    public GameView(Context context) {
        super(context);
        ctx = context;
        getHolder().addCallback(this);
        setFocusable(true);
        loadSave();
        buildTrack();
        loadBitmaps();
        sound.init();
        sound.muted = mutedSave;
    }

    private void loadBitmaps() {
        menuBg = loadAsset("menu_bg.jpg");
        roadBg = loadAsset("road_bg.jpg");
        heroImg = loadAsset("hero.jpg");
    }

    private Bitmap loadAsset(String name) {
        try {
            InputStream in = ctx.getAssets().open(name);
            Bitmap b = BitmapFactory.decodeStream(in);
            in.close();
            return b;
        } catch (Exception e) {
            return null;
        }
    }

    private void loadSave() {
        SharedPreferences sp = ctx.getSharedPreferences("bdxy1", Context.MODE_PRIVATE);
        int[] out = new int[11];
        Logic.parseSave(sp.getString("save", ""), out, stars);
        coins = out[0]; diamonds = out[1]; xp = out[2]; vehicle = out[3];
        ownedMask = out[4]; missionUnlocked = Math.min(out[5], Data.MISSION_COUNT - 1);
        claimedMask = out[6]; missionsDone = out[7]; coinsEarned = out[8];
        distanceM = out[9]; mutedSave = out[10] != 0;
        paintIdx = sp.getInt("paint", -1);
        garageSel = vehicle;
    }

    void save() {
        String s = Logic.serializeSave(coins, diamonds, xp, vehicle, ownedMask, missionUnlocked,
                stars, claimedMask, missionsDone, coinsEarned, distanceM, sound.muted);
        ctx.getSharedPreferences("bdxy1", Context.MODE_PRIVATE).edit()
                .putString("save", s).putInt("paint", paintIdx).apply();
    }

    int level() { return Logic.levelForXp(xp); }
    int vehColor(int kind) {
        return paintIdx >= 0 && kind == vehicle ? PAINTS[paintIdx] : Data.VEH_COLOR[kind];
    }

    private int trackIdx;
    private float lastY;

    private void addSegment(float curve, float y, int zone) {
        if (trackIdx >= SEG_N) return;
        segCurve[trackIdx] = curve;
        segY[trackIdx] = y;
        segZone[trackIdx] = (byte) zone;
        trackIdx++;
    }

    private void addRoad(int enter, int hold, int leave, float curve, float hill, int zone) {
        float startY = lastY, endY = lastY + hill;
        int total = enter + hold + leave;
        for (int n = 0; n < enter; n++)
            addSegment(curve * easeIn(0, 1, (float) n / enter),
                    startY + (endY - startY) * easeInOut(0, 1, (float) n / total), zone);
        for (int n = 0; n < hold; n++)
            addSegment(curve,
                    startY + (endY - startY) * easeInOut(0, 1, (float) (enter + n) / total), zone);
        for (int n = 0; n < leave; n++)
            addSegment(curve * easeInOut(1, 0, (float) n / leave),
                    startY + (endY - startY) * easeInOut(0, 1, (float) (enter + hold + n) / total), zone);
        lastY = endY;
    }

    private static float easeIn(float a, float b, float t) { return a + (b - a) * t * t; }
    private static float easeInOut(float a, float b, float t) {
        return a + (b - a) * (-(float) Math.cos(t * Math.PI) / 2f + 0.5f);
    }

    private void buildTrack() {
        trackIdx = 0; lastY = 0;
        addRoad(25, 25, 25, 0, 0, 0);
        addRoad(30, 30, 30, 1.3f, 260, 1);
        addRoad(25, 35, 25, 0, -160, 2);
        addRoad(30, 30, 30, -1.7f, 120, 0);
        addRoad(20, 25, 20, 1.0f, 420, 1);
        addRoad(30, 30, 30, -1.1f, -380, 3);
        addRoad(25, 25, 25, 1.9f, 0, 0);
        addRoad(25, 40, 25, 0, 200, 2);
        addRoad(30, 30, 30, -1.5f, -200, 1);
        addRoad(20, 20, 20, 1.2f, 300, 3);
        addRoad(25, 25, 25, -2.0f, -300, 0);
        addRoad(30, 40, 30, 0, 0, 1);
        while (trackIdx < SEG_N) addSegment(0, lastY, 0);
        for (int i = 0; i < 60; i++) {
            int idx = SEG_N - 60 + i;
            segY[idx] = segY[idx] * (1f - i / 60f);
        }
    }

    private float curveAt(float z) {
        int i = ((int) (z / SEG)) % SEG_N;
        if (i < 0) i += SEG_N;
        return segCurve[i];
    }

    void startMission(int m) {
        mission = m;
        screen = SCR_PLAY;
        pos = 0; playerX = 0; speed = 0; runDistM = 0; timeUsed = 0;
        health = 100; score = 0; runCoins = 0; collected = 0;
        checkpointIdx = 0; crashes = 0; overtakes = 0;
        paused = false; finished = false; won = false;
        countdownOn = true; countdown = 3.2f; shake = 0; popupT = 0;
        timeLeft = m >= 0 ? Data.MIS_TIME[m] : 0;
        resetTraffic();
        sound.engine(0, false);
    }

    private void resetTraffic() {
        int[] kinds = {0, 1, 1, 3, 4, 2, 0, 1, 3, 4};
        int[] cols = {0xFFD32F2F, 0xFF2E9E4F, 0xFF1565C0, 0xFFFF8F00, 0xFF6A1B9A, 0xFF00838F};
        for (int i = 0; i < CARS; i++) {
            carZ[i] = 2600f + i * (TRACK - 6000f) / CARS + rnd.nextFloat() * 2400f;
            carX[i] = -0.72f + rnd.nextFloat() * 1.44f;
            carKind[i] = kinds[i % kinds.length];
            carColor[i] = carKind[i] == 1 ? 0xFF2E9E4F : cols[i % cols.length];
            carSpd[i] = Data.VEH_SPEED[carKind[i]] * (0.34f + rnd.nextFloat() * 0.22f);
        }
        for (int i = 0; i < COINS_N; i++) {
            coinZ[i] = 3000f + i * (TRACK - 6000f) / COINS_N;
            coinX[i] = -0.65f + (i % 5) * 0.32f;
            coinTaken[i] = false;
        }
    }

    private float wrapZ(float z) {
        z %= TRACK;
        return z < 0 ? z + TRACK : z;
    }

    private float relZ(float z) { return wrapZ(z - pos); }

    void update(float dt) {
        animT += dt;
        if (toastT > 0) toastT -= dt;
        if (popupT > 0) popupT -= dt;
        if (screen != SCR_PLAY || paused || finished) {
            sound.engine(0, false);
            return;
        }
        if (countdownOn) {
            countdown -= dt;
            if (countdown <= 0) countdownOn = false;
            return;
        }
        float maxSpd = Data.VEH_SPEED[vehicle];
        float speedFrac = speed / maxSpd;
        boolean offroad = Math.abs(playerX) > 1.02f;
        speed = Logic.speedStep(speed, ctlGas, ctlBrake, dt, maxSpd,
                Data.VEH_ACCEL[vehicle], offroad);
        float steer = (ctlRight ? 1 : 0) - (ctlLeft ? 1 : 0) + tiltSteer;
        steer = Logic.clamp(steer, -1f, 1f);
        float curve = curveAt(pos + PLAYER_Z);
        playerX = Logic.steerStep(playerX, steer, speedFrac, dt,
                Data.VEH_HANDLING[vehicle] * 0.62f, curve);
        if (offroad && speedFrac > 0.25f) shake = Math.max(shake, 2.2f);
        float dz = speed * dt;
        pos = wrapZ(pos + dz);
        float dm = Logic.metres(dz);
        runDistM += dm;
        distanceM += dm;
        score += dm * 2f;
        bgShift -= curve * speedFrac * dt * 26f;
        timeUsed += dt;
        if (mission >= 0) {
            timeLeft -= dt;
            if (Logic.timerExpired(timeLeft)) { finishRun(false, "সময় শেষ! Time Up"); return; }
        }
        if (shake > 0) shake = Math.max(0, shake - dt * 26f);

        float playerW = vehicle == 3 ? 0.62f : 0.44f;
        for (int i = 0; i < CARS; i++) {
            float before = relZ(carZ[i]);
            carZ[i] = wrapZ(carZ[i] + carSpd[i] * dt);
            float after = relZ(carZ[i]);
            float carW = carKind[i] == 3 ? 0.62f : carKind[i] == 2 ? 0.30f : 0.44f;
            if (after > PLAYER_Z * 0.72f && after < PLAYER_Z * 1.30f
                    && Logic.overlap(playerX, playerW, carX[i], carW, 0.82f)
                    && speed > carSpd[i] * 0.9f) {
                float dmg = Logic.crashDamage((speed - carSpd[i]) / 38f);
                crashes++;
                health -= Math.max(6f, dmg);
                speed = Math.min(speed, carSpd[i] * 0.55f);
                shake = 9f;
                sound.crash();
                showPopup("💥 ধাক্কা! Crash");
                carZ[i] = wrapZ(carZ[i] + 2600f);
                if (mission >= 0 && Data.MIS_TYPE[mission] == Data.M_NOCRASH) {
                    finishRun(false, "ধাক্কা লেগেছে! No-Crash Failed");
                    return;
                }
                if (health <= 0) { finishRun(false, "গাড়ি ভেঙে গেছে! Wrecked"); return; }
            } else if (before > PLAYER_Z && after <= PLAYER_Z && speedFrac > 0.2f) {
                overtakes++;
                if (Logic.nearMiss(playerX, playerW, carX[i], carW, speedFrac)) {
                    score += 120;
                    runCoins += 2; coins += 2; coinsEarned += 2;
                    showPopup("🔥 Near Miss +120");
                    sound.coin();
                } else {
                    score += 40;
                }
            }
        }
        for (int i = 0; i < COINS_N; i++) {
            if (coinTaken[i]) continue;
            float rz = relZ(coinZ[i]);
            if (rz < PLAYER_Z * 1.25f && Math.abs(coinX[i] - playerX) < 0.38f && speed > 400f) {
                collected++;
                runCoins += 5; coins += 5; coinsEarned += 5;
                score += 50;
                sound.coin();
                showPopup("🪙 +5");
                coinZ[i] = wrapZ(pos + TRACK * 0.55f + rnd.nextFloat() * 8000f);
            }
        }
        if (mission >= 0 && Data.MIS_TYPE[mission] == Data.M_RACE) {
            int need = Data.MIS_COUNT[mission];
            float step = Data.MIS_DIST[mission] / (float) (need + 1);
            if (checkpointIdx < need && runDistM >= step * (checkpointIdx + 1)) {
                checkpointIdx++;
                timeLeft += 8f;
                showPopup("🏁 Checkpoint +8s");
                sound.coin();
            }
        }
        if (mission >= 0 && Logic.missionDone(Data.MIS_TYPE[mission], runDistM,
                Data.MIS_DIST[mission], collected, Data.MIS_COUNT[mission], crashes)) {
            finishRun(true, "মিশন শেষ! Mission Complete");
            return;
        }
        sound.engine(speedFrac, true);
    }

    private void showPopup(String s) { popup = s; popupT = 1.15f; }

    private void finishRun(boolean success, String title) {
        finished = true;
        won = success;
        popup = title;
        sound.engine(0, false);
        if (success && mission >= 0) {
            int reward = Logic.missionReward(Data.MIS_REWARD[mission], timeLeft, Data.MIS_TIME[mission]);
            finishReward = reward;
            finishStars = Logic.missionStars(timeLeft, Data.MIS_TIME[mission], health);
            coins += reward; coinsEarned += reward;
            xp += reward / 2 + 40;
            if (finishStars == 3) diamonds += 1;
            if (finishStars > stars[mission]) stars[mission] = finishStars;
            if (mission == missionUnlocked && missionUnlocked < Data.MISSION_COUNT - 1)
                missionUnlocked++;
            missionsDone++;
            sound.win();
        } else {
            finishReward = 0; finishStars = 0;
            xp += (int) (runDistM / 120f);
        }
        save();
    }

    public void onPauseGame() {
        if (screen == SCR_PLAY && !finished) paused = true;
        sound.engine(0, false);
        save();
    }

    public void setTilt(float t) { tiltSteer = Logic.clamp(t, -1f, 1f); }

    public void debugSetScreen(int s) { screen = s; }
    public void debugStartMission(int m) { startMission(m); countdownOn = false; ctlGas = true; }
    public void debugStep(float dt) { update(dt); }
    public void debugSetSize(int w, int h) { viewW = w; viewH = h; }

    // ------------------------------------------------------------ lifecycle / thread
    @Override public void surfaceCreated(SurfaceHolder holder) {
        running = true;
        thread = new Thread(this);
        thread.start();
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
        viewW = w; viewH = h;
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        running = false;
        sound.engine(0, false);
        try { if (thread != null) thread.join(400); } catch (Exception ignored) {}
    }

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
                if (c != null) drawFrame(c, viewW, viewH);
            } catch (Exception ignored) {
            } finally {
                if (c != null) {
                    try { getHolder().unlockCanvasAndPost(c); } catch (Exception ignored) {}
                }
            }
            try { Thread.sleep(8); } catch (Exception ignored) {}
        }
    }

    // ------------------------------------------------------------ touch
    private RectF ctlRect(int ctl, int w, int h) {
        float u = h / 720f;
        switch (ctl) {
            case 1: return new RectF(24 * u, h - 196 * u, 196 * u, h - 24 * u);          // steer left
            case 2: return new RectF(216 * u, h - 196 * u, 388 * u, h - 24 * u);         // steer right
            case 3: return new RectF(w - 432 * u, h - 210 * u, w - 330 * u, h - 30 * u); // gas
            case 4: return new RectF(w - 540 * u, h - 180 * u, w - 446 * u, h - 30 * u); // brake
            default: return new RectF(w - 432 * u, h - 330 * u, w - 330 * u, h - 226 * u); // horn
        }
    }

    private void refreshControls() {
        ctlLeft = ctlRight = ctlGas = ctlBrake = false;
        for (int c : pointerCtl) {
            if (c == 1) ctlLeft = true;
            if (c == 2) ctlRight = true;
            if (c == 3) ctlGas = true;
            if (c == 4) ctlBrake = true;
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        int idx = e.getActionIndex();
        float x = e.getX(idx), y = e.getY(idx);
        int pid = e.getPointerId(idx);
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            int btn = hitButton(x, y);
            if (btn >= 0) {
                pressedId = btn;
                pressedAt = System.currentTimeMillis();
                onButton(btn);
                return true;
            }
            if (screen == SCR_PLAY && !paused && !finished) {
                for (int ctl = 1; ctl <= 5; ctl++) {
                    if (ctlRect(ctl, viewW, viewH).contains(x, y)) {
                        if (ctl == 5) sound.horn();
                        else if (pid < pointerCtl.length) pointerCtl[pid] = ctl;
                        refreshControls();
                        return true;
                    }
                }
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP
                || action == MotionEvent.ACTION_CANCEL) {
            if (pid < pointerCtl.length) pointerCtl[pid] = 0;
            if (action == MotionEvent.ACTION_CANCEL)
                for (int i = 0; i < pointerCtl.length; i++) pointerCtl[i] = 0;
            refreshControls();
        }
        return true;
    }

    private int hitButton(float x, float y) {
        for (int i = btnCount - 1; i >= 0; i--)
            if (btnRect[i] != null && btnRect[i].contains(x, y)) return btnId[i];
        return -1;
    }

    private void onButton(int id) {
        if (id >= B_MISSION0 && id < B_MISSION0 + Data.MISSION_COUNT) {
            int m = id - B_MISSION0;
            if (m <= missionUnlocked) startMission(m);
            else toast("🔒 আগে আগের মিশন শেষ করো");
            return;
        }
        if (id >= B_BADGE0 && id < B_BADGE0 + Data.BADGE_COUNT) {
            claimBadge(id - B_BADGE0);
            return;
        }
        if (id >= B_PAINT0 && id < B_PAINT0 + PAINTS.length) {
            paintIdx = id - B_PAINT0;
            save();
            return;
        }
        switch (id) {
            case B_PLAY: startMission(Math.min(missionUnlocked, Data.MISSION_COUNT - 1)); break;
            case B_FREE: startMission(-1); break;
            case B_MISSIONS: screen = SCR_MISSIONS; break;
            case B_GARAGE: garageSel = vehicle; screen = SCR_GARAGE; break;
            case B_BADGES: screen = SCR_BADGES; break;
            case B_MAP: screen = SCR_MAP; break;
            case B_BACK: screen = SCR_MENU; break;
            case B_MUTE: sound.muted = !sound.muted; save(); break;
            case B_PAUSE: if (screen == SCR_PLAY && !finished) paused = true; break;
            case B_RESUME: paused = false; break;
            case B_RESTART: startMission(mission); break;
            case B_RETRY: startMission(mission); break;
            case B_NEXT:
                if (mission >= 0 && mission < Data.MISSION_COUNT - 1) startMission(mission + 1);
                else screen = SCR_MENU;
                break;
            case B_MENU: paused = false; finished = false; screen = SCR_MENU; save(); break;
            case B_PREV: garageSel = (garageSel + 4) % 5; break;
            case B_NEXTVEH: garageSel = (garageSel + 1) % 5; break;
            case B_BUY: buyOrSelect(); break;
        }
    }

    private void toast(String s) { toast = s; toastT = 2.2f; }

    private void buyOrSelect() {
        if ((ownedMask & (1 << garageSel)) != 0) {
            vehicle = garageSel;
            toast("✅ " + Data.VEH_BN[vehicle] + " সিলেক্ট হয়েছে");
        } else {
            int bal = Logic.buyVehicle(coins, Data.VEH_COST[garageSel], false);
            if (bal < 0) { toast("🪙 কয়েন কম! মিশন খেলে কয়েন জমাও"); return; }
            coins = bal;
            ownedMask |= (1 << garageSel);
            vehicle = garageSel;
            toast("🎉 " + Data.VEH_BN[vehicle] + " কিনলে!");
            sound.win();
        }
        save();
    }

    private int totalStars() {
        int s = 0;
        for (int v : stars) s += v;
        return s;
    }

    private int vehiclesOwned() {
        int n = 0;
        for (int i = 0; i < 5; i++) if ((ownedMask & (1 << i)) != 0) n++;
        return n;
    }

    private boolean badgeUnlocked(int i) {
        return Logic.badgeUnlocked(Data.BADGE_KIND[i], Data.BADGE_NEED[i], missionsDone,
                coinsEarned, distanceM, level(), vehiclesOwned(), totalStars());
    }

    private void claimBadge(int i) {
        if (!badgeUnlocked(i)) { toast("🔒 " + Data.BADGE_HOW[i]); return; }
        if ((claimedMask & (1 << i)) != 0) { toast("🏅 " + Data.BADGE_NAME[i] + " — পেয়ে গেছো"); return; }
        claimedMask |= (1 << i);
        coins += Data.BADGE_CLAIM_COINS;
        coinsEarned += Data.BADGE_CLAIM_COINS;
        toast("🏅 " + Data.BADGE_NAME[i] + " ব্যাজ! +" + Data.BADGE_CLAIM_COINS + " 🪙");
        sound.win();
        save();
    }

    // ------------------------------------------------------------ draw helpers
    private void addBtn(int id, float l, float t, float r, float b) {
        if (btnCount >= btnId.length) return;
        btnId[btnCount] = id;
        btnRect[btnCount] = new RectF(l, t, r, b);
        btnCount++;
    }

    private boolean pressed(int id) {
        return pressedId == id && System.currentTimeMillis() - pressedAt < 190;
    }

    private void button(Canvas c, int id, float l, float t, float r, float b, int color,
                        String label, float textSize) {
        addBtn(id, l, t, r, b);
        c.save();
        if (pressed(id)) c.scale(0.96f, 0.96f, (l + r) / 2f, (t + b) / 2f);
        float rad = (b - t) * 0.22f;
        Art.roundRect(c, l, t + (b - t) * 0.07f, r, b + (b - t) * 0.07f, rad, 0x66000000);
        Paint p = Art.paint(0xFFFFFFFF);
        p.setShader(new android.graphics.LinearGradient(0, t, 0, b,
                lighten(color), color, android.graphics.Shader.TileMode.CLAMP));
        c.drawRoundRect(new RectF(l, t, r, b), rad, rad, p);
        Art.strokeRoundRect(c, l, t, r, b, rad, 0xFFFFD54F, Math.max(2f, (b - t) * 0.045f));
        Art.textShadow(c, label, (l + r) / 2f, (t + b) / 2f + textSize * 0.36f, textSize,
                0xFFFFFFFF, Paint.Align.CENTER);
        c.restore();
    }

    private static int lighten(int color) {
        int r = Math.min(255, ((color >> 16) & 0xFF) + 70);
        int g = Math.min(255, ((color >> 8) & 0xFF) + 70);
        int b = Math.min(255, (color & 0xFF) + 70);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private void circleBtn(Canvas c, int id, float cx, float cy, float r, String label) {
        addBtn(id, cx - r, cy - r, cx + r, cy + r);
        Art.circle(c, cx, cy, r, 0xAA10202E);
        Paint ring = Art.paint(0xCCFFFFFF);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(r * 0.07f);
        c.drawCircle(cx, cy, r * 0.94f, ring);
        Art.text(c, label, cx, cy + r * 0.36f, r * 0.95f, 0xFFFFFFFF, Paint.Align.CENTER, true);
    }

    private void drawBitmapCover(Canvas c, Bitmap bmp, float l, float t, float r, float b) {
        if (bmp == null) return;
        float bw = bmp.getWidth(), bh = bmp.getHeight();
        float scale = Math.max((r - l) / bw, (b - t) / bh);
        float sw = (r - l) / scale, sh = (b - t) / scale;
        Rect src = new Rect((int) ((bw - sw) / 2), (int) ((bh - sh) / 2),
                (int) ((bw + sw) / 2), (int) ((bh + sh) / 2));
        c.drawBitmap(bmp, src, new RectF(l, t, r, b), Art.paint(0xFFFFFFFF));
    }

    private void topBar(Canvas c, int w, int h, boolean profile) {
        float u = h / 720f;
        if (profile) {
            Art.roundRect(c, 18 * u, 14 * u, 330 * u, 96 * u, 16 * u, 0xCC0B1622);
            Art.strokeRoundRect(c, 18 * u, 14 * u, 330 * u, 96 * u, 16 * u, 0xFF00C853, 2.5f * u);
            if (heroImg != null)
                drawBitmapCover(c, heroImg, 26 * u, 20 * u, 92 * u, 90 * u);
            Art.text(c, "MD", 108 * u, 48 * u, 30 * u, 0xFFFFFFFF, Paint.Align.LEFT, true);
            Art.text(c, "Lv. " + level(), 108 * u, 80 * u, 24 * u, 0xFFFFD54F, Paint.Align.LEFT, true);
            float xpFrac = Logic.xpIntoLevel(xp) / 300f;
            Art.roundRect(c, 190 * u, 62 * u, 314 * u, 76 * u, 7 * u, 0xFF263238);
            Art.roundRect(c, 190 * u, 62 * u, 190 * u + 124 * u * xpFrac, 76 * u, 7 * u, 0xFF00E676);
        }
        // coins + diamonds top-right (preview position)
        pill(c, w - 560 * u, 16 * u, 240 * u, 56 * u, "🪙 " + coins);
        pill(c, w - 300 * u, 16 * u, 190 * u, 56 * u, "💎 " + diamonds);
        circleBtn(c, B_MUTE, w - 56 * u, 44 * u, 34 * u, sound.muted ? "🔇" : "🔊");
    }

    private void pill(Canvas c, float l, float t, float wdt, float hgt, String label) {
        Art.roundRect(c, l, t, l + wdt, t + hgt, hgt / 2f, 0xCC0B1622);
        Art.strokeRoundRect(c, l, t, l + wdt, t + hgt, hgt / 2f, 0x88FFD54F, hgt * 0.05f);
        Art.text(c, label, l + wdt / 2f, t + hgt * 0.68f, hgt * 0.52f, 0xFFFFFFFF,
                Paint.Align.CENTER, true);
    }

    private void drawToast(Canvas c, int w, int h) {
        if (toastT <= 0 || toast.length() == 0) return;
        float u = h / 720f;
        float tw = Math.max(340 * u, toast.length() * 17 * u);
        Art.roundRect(c, w / 2f - tw / 2f, h - 92 * u, w / 2f + tw / 2f, h - 34 * u, 26 * u, 0xE60B1622);
        Art.strokeRoundRect(c, w / 2f - tw / 2f, h - 92 * u, w / 2f + tw / 2f, h - 34 * u, 26 * u,
                0xFF00E676, 2.5f * u);
        Art.text(c, toast, w / 2f, h - 54 * u, 27 * u, 0xFFFFFFFF, Paint.Align.CENTER, true);
    }

    public void drawFrame(Canvas c, int w, int h) {
        viewW = w; viewH = h;
        btnCount = 0;
        switch (screen) {
            case SCR_PLAY: drawPlay(c, w, h); break;
            case SCR_MISSIONS: drawMissions(c, w, h); break;
            case SCR_GARAGE: drawGarage(c, w, h); break;
            case SCR_BADGES: drawBadges(c, w, h); break;
            case SCR_MAP: drawMap(c, w, h); break;
            default: drawMenu(c, w, h); break;
        }
        drawToast(c, w, h);
    }

    // ------------------------------------------------------------ menu (preview composition)
    private void drawMenu(Canvas c, int w, int h) {
        float u = h / 720f;
        if (menuBg != null) drawBitmapCover(c, menuBg, 0, 0, w, h);
        else Art.gradientRect(c, 0, 0, w, h, 0xFF311B92, 0xFFFF7043);
        // left darkening for title legibility
        Paint shade = Art.paint(0xFFFFFFFF);
        shade.setShader(new android.graphics.LinearGradient(0, 0, w * 0.62f, 0,
                0x66000000, 0x00000000, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w * 0.62f, h, shade);

        topBar(c, w, h, true);

        // Title left: BDXY green + 1 red, skewed like preview
        c.save();
        c.translate(56 * u, 258 * u);
        Paint tp = Art.paint(0xFFFFFFFF);
        tp.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        tp.setTextSkewX(-0.14f);
        tp.setTextSize(168 * u);
        tp.setColor(0xAA000000);
        c.drawText("BDXY", 6 * u, 6 * u, tp);
        tp.setShader(new android.graphics.LinearGradient(0, -140 * u, 0, 10 * u,
                0xFF76FF03, 0xFF006A4E, android.graphics.Shader.TileMode.CLAMP));
        c.drawText("BDXY", 0, 0, tp);
        float tw = tp.measureText("BDXY");
        tp.setShader(new android.graphics.LinearGradient(0, -140 * u, 0, 10 * u,
                0xFFFF5252, 0xFFB71C1C, android.graphics.Shader.TileMode.CLAMP));
        c.drawText("1", tw + 8 * u, 0, tp);
        c.restore();
        Art.textShadow(c, "ঢাকা সিটি ড্রাইভ  •  DHAKA CITY DRIVE", 64 * u, 314 * u, 33 * u,
                0xFFFFFFFF, Paint.Align.LEFT);
        Art.textShadow(c, "রিকশা চালাও, মিশন শেষ করো, ব্যাজ জেতো!", 64 * u, 354 * u, 27 * u,
                0xFFFFE082, Paint.Align.LEFT);
        Art.flag(c, 64 * u, 372 * u, 54 * u);

        Art.roundRect(c, w * 0.505f, h * 0.44f, w * 0.505f + 300 * u, h * 0.44f + 52 * u, 12 * u, 0xE60B1622);
        Art.text(c, "NEW MAP: HATIRJHEEL 🌉", w * 0.505f + 150 * u, h * 0.44f + 36 * u, 24 * u,
                0xFFFFD54F, Paint.Align.CENTER, true);
        // PLAY big red centre-left (preview position)
        float pw = 430 * u, ph = 118 * u;
        float px = w * 0.30f - pw / 2f, py = h * 0.545f;
        button(c, B_PLAY, px, py, px + pw, py + ph, 0xFFC62828, "▶  PLAY", 58 * u);
        button(c, B_FREE, px + 60 * u, py + ph + 16 * u, px + pw - 60 * u, py + ph + 74 * u,
                0xFF006A4E, "🛺 Free Roam / ঘুরে বেড়াও", 27 * u);

        // bottom row: MISSIONS GARAGE BADGES MAP (preview cards)
        String[] labels = {"📋 MISSIONS", "🏎 GARAGE", "🏅 BADGES", "🗺 MAP"};
        int[] ids = {B_MISSIONS, B_GARAGE, B_BADGES, B_MAP};
        int[] cols = {0xFF4E342E, 0xFF1A237E, 0xFF004D40, 0xFF0D47A1};
        float bw = 200 * u, bh = 100 * u, gap = 16 * u;
        float total = bw * 4 + gap * 3;
        float bx = w * 0.40f - total / 2f;
        if (bx < 345 * u) bx = 345 * u;
        float by = h - bh - 26 * u;
        for (int i = 0; i < 4; i++)
            button(c, ids[i], bx + i * (bw + gap), by, bx + i * (bw + gap) + bw, by + bh,
                    cols[i], labels[i], 30 * u);

        Art.roundRect(c, w - 430 * u, h - 48 * u, w - 18 * u, h - 14 * u, 10 * u, 0xAA0B1622);
        Art.text(c, "BDXY 1 • MADE IN BANGLADESH 🇧🇩", w - 224 * u, h - 24 * u, 21 * u,
                0xFFFFFFFF, Paint.Align.CENTER, true);
        Art.textShadow(c, "📱 ফোন ঘুরিয়ে খেলো / Rotate to play", 30 * u, h - 24 * u, 22 * u,
                0xFFFFFFFF, Paint.Align.LEFT);
    }

    private void screenBg(Canvas c, int w, int h, String title) {
        float u = h / 720f;
        if (menuBg != null) drawBitmapCover(c, menuBg, 0, 0, w, h);
        else Art.gradientRect(c, 0, 0, w, h, 0xFF10202E, 0xFF311B92);
        c.drawRect(0, 0, w, h, Art.paint(0xB8060E16));
        button(c, B_BACK, 22 * u, 18 * u, 170 * u, 82 * u, 0xFF37474F, "⬅ Back", 30 * u);
        Art.textShadow(c, title, w / 2f, 64 * u, 40 * u, 0xFFFFFFFF, Paint.Align.CENTER);
        pill(c, w - 330 * u, 16 * u, 220 * u, 54 * u, "🪙 " + coins);
    }

    private void drawMissions(Canvas c, int w, int h) {
        float u = h / 720f;
        screenBg(c, w, h, "📋 মিশন / MISSIONS");
        String[] icons = {"🧍", "📦", "🏁", "🪙", "🚫💥"};
        float gw = (w - 90 * u) / 4f, gh = (h - 210 * u) / 3f;
        for (int i = 0; i < Data.MISSION_COUNT; i++) {
            float l = 30 * u + (i % 4) * (gw + 10 * u);
            float t = 104 * u + (i / 4) * (gh + 10 * u);
            boolean locked = i > missionUnlocked;
            addBtn(B_MISSION0 + i, l, t, l + gw, t + gh);
            c.save();
            if (pressed(B_MISSION0 + i)) c.scale(0.97f, 0.97f, l + gw / 2f, t + gh / 2f);
            Art.roundRect(c, l, t, l + gw, t + gh, 18 * u, locked ? 0xCC263238 : 0xE60E2A1E);
            Art.strokeRoundRect(c, l, t, l + gw, t + gh, 18 * u,
                    locked ? 0xFF546E7A : 0xFF00E676, 3 * u);
            Art.text(c, icons[Data.MIS_TYPE[i]], l + 16 * u, t + 52 * u, 40 * u, 0xFFFFFFFF,
                    Paint.Align.LEFT, true);
            Art.text(c, (i + 1) + ". " + Data.MIS_NAME[i].split(" / ")[0], l + 16 * u, t + 96 * u,
                    27 * u, 0xFFFFFFFF, Paint.Align.LEFT, true);
            String sub = Data.MIS_TYPE[i] == Data.M_COINS
                    ? Data.MIS_COUNT[i] + " কয়েন জমাও"
                    : Data.PLACE_BN[Data.MIS_TO[i]] + " • " + Data.MIS_DIST[i] + "m";
            Art.text(c, sub, l + 16 * u, t + 130 * u, 23 * u, 0xFFB0BEC5, Paint.Align.LEFT, false);
            Art.text(c, "🪙" + Data.MIS_REWARD[i] + "  ⏱" + (int) Data.MIS_TIME[i] + "s",
                    l + 16 * u, t + gh - 16 * u, 24 * u, 0xFFFFD54F, Paint.Align.LEFT, true);
            String st = locked ? "🔒" : stars[i] == 0 ? "☆☆☆"
                    : stars[i] == 1 ? "★☆☆" : stars[i] == 2 ? "★★☆" : "★★★";
            Art.text(c, st, l + gw - 16 * u, t + 48 * u, 30 * u, 0xFFFFC107, Paint.Align.RIGHT, true);
            c.restore();
        }
    }

    private void drawGarage(Canvas c, int w, int h) {
        float u = h / 720f;
        screenBg(c, w, h, "🏎 গ্যারেজ / GARAGE");
        int k = garageSel;
        // stage
        Art.roundRect(c, w * 0.24f, 110 * u, w * 0.76f, h - 120 * u, 26 * u, 0xCC0B1622);
        Art.strokeRoundRect(c, w * 0.24f, 110 * u, w * 0.76f, h - 120 * u, 26 * u, 0xFF00E676, 3 * u);
        Art.gradientRect(c, w * 0.24f, h - 210 * u, w * 0.76f, h - 120 * u, 0xFF37474F, 0xFF10202E);
        float vw = w * Data.VEH_WIDTH[k] * 1.02f;
        Art.vehicleRear(c, k, w * 0.56f, h - 140 * u, vw, vehColor(k), 0);
        Art.textShadow(c, Data.VEH_BN[k] + " / " + Data.VEH_NAME[k], w / 2f, 168 * u, 44 * u,
                0xFFFFFFFF, Paint.Align.CENTER);
        // stats
        String[] sn = {"গতি Speed", "ত্বরণ Accel", "হ্যান্ডলিং Handling"};
        float[] sv = {Data.VEH_SPEED[k] / 9800f, Data.VEH_ACCEL[k] / 5800f,
                Data.VEH_HANDLING[k] / 3.2f};
        for (int i = 0; i < 3; i++) {
            float sy = 250 * u + i * 62 * u;
            Art.text(c, sn[i], w * 0.27f, sy - 16 * u, 23 * u, 0xFFFFFFFF, Paint.Align.LEFT, true);
            Art.roundRect(c, w * 0.27f, sy - 6 * u, w * 0.43f, sy + 14 * u, 10 * u, 0xFF263238);
            Art.roundRect(c, w * 0.27f, sy - 6 * u,
                    w * 0.27f + w * 0.16f * Math.min(1f, sv[i]), sy + 14 * u, 10 * u, 0xFF00E676);
        }
        button(c, B_PREV, w * 0.10f, h * 0.42f, w * 0.10f + 96 * u, h * 0.42f + 96 * u,
                0xFF37474F, "◀", 48 * u);
        button(c, B_NEXTVEH, w * 0.90f - 96 * u, h * 0.42f, w * 0.90f, h * 0.42f + 96 * u,
                0xFF37474F, "▶", 48 * u);
        boolean owned = (ownedMask & (1 << k)) != 0;
        String label = owned ? (vehicle == k ? "✅ সিলেক্ট করা আছে" : "সিলেক্ট করো / Select")
                : "🪙 " + Data.VEH_COST[k] + " দিয়ে কিনো / Buy";
        button(c, B_BUY, w / 2f - 260 * u, h - 104 * u, w / 2f + 260 * u, h - 26 * u,
                owned ? 0xFF006A4E : 0xFFC62828, label, 32 * u);
        // paint dots
        Art.text(c, "🎨 রং:", w * 0.80f, 148 * u, 26 * u, 0xFFFFFFFF, Paint.Align.LEFT, true);
        for (int i = 0; i < PAINTS.length; i++) {
            float cx = w * 0.80f + 34 * u + (i % 3) * 76 * u;
            float cy = 192 * u + (i / 3) * 72 * u;
            addBtn(B_PAINT0 + i, cx - 30 * u, cy - 30 * u, cx + 30 * u, cy + 30 * u);
            Art.circle(c, cx, cy, 29 * u, PAINTS[i]);
            if (paintIdx == i) {
                Paint ring = Art.paint(0xFFFFFFFF);
                ring.setStyle(Paint.Style.STROKE);
                ring.setStrokeWidth(5 * u);
                c.drawCircle(cx, cy, 34 * u, ring);
            }
        }
        for (int i = 0; i < 5; i++)
            Art.circle(c, w / 2f + (i - 2) * 34 * u, 104 * u, i == k ? 10 * u : 6 * u,
                    i == k ? 0xFF00E676 : 0xFF78909C);
    }

    private void drawBadges(Canvas c, int w, int h) {
        float u = h / 720f;
        screenBg(c, w, h, "🏅 ব্যাজ / BADGES");
        // left profile card (preview)
        float pl = 26 * u, pt = 104 * u, pr = 350 * u, pb = h - 26 * u;
        Art.roundRect(c, pl, pt, pr, pb, 24 * u, 0xE60A1F14);
        Art.strokeRoundRect(c, pl, pt, pr, pb, 24 * u, 0xFFFFC107, 3.5f * u);
        if (heroImg != null) drawBitmapCover(c, heroImg, pl + 58 * u, pt + 22 * u, pr - 58 * u, pt + 252 * u);
        Art.strokeRoundRect(c, pl + 58 * u, pt + 22 * u, pr - 58 * u, pt + 252 * u, 18 * u,
                0xFF00E676, 3 * u);
        Art.text(c, "👑", pl + 44 * u, pt + 58 * u, 44 * u, 0xFFFFC107, Paint.Align.CENTER, true);
        Art.textShadow(c, "MD ✔", (pl + pr) / 2f, pt + 306 * u, 46 * u, 0xFFFFFFFF, Paint.Align.CENTER);
        Art.text(c, Logic.titleForLevel(level()), (pl + pr) / 2f, pt + 348 * u, 28 * u,
                0xFFFFD54F, Paint.Align.CENTER, true);
        Art.flag(c, pl + 66 * u, pt + 368 * u, 44 * u);
        Art.text(c, "Bangladesh • Dhaka", pl + 124 * u, pt + 392 * u, 24 * u, 0xFFFFFFFF,
                Paint.Align.LEFT, false);
        Art.text(c, "Lv. " + level(), pl + 30 * u, pt + 440 * u, 26 * u, 0xFFFFFFFF,
                Paint.Align.LEFT, true);
        float xpFrac = Logic.xpIntoLevel(xp) / 300f;
        Art.roundRect(c, pl + 30 * u, pt + 456 * u, pr - 30 * u, pt + 476 * u, 10 * u, 0xFF263238);
        Art.roundRect(c, pl + 30 * u, pt + 456 * u, pl + 30 * u + (pr - pl - 60 * u) * xpFrac,
                pt + 476 * u, 10 * u, 0xFF00E676);
        Art.text(c, "🏁 মিশন: " + missionsDone + "   ⭐ স্টার: " + totalStars(),
                (pl + pr) / 2f, pb - 24 * u, 24 * u, 0xFFB0BEC5, Paint.Align.CENTER, false);
        // badge grid 6 x 2 (preview)
        float gl = 376 * u, gw = (w - gl - 26 * u - 50 * u) / 6f, gh = (h - 104 * u - 26 * u - 14 * u) / 2f;
        int unlockedCount = 0;
        for (int i = 0; i < Data.BADGE_COUNT; i++) if (badgeUnlocked(i)) unlockedCount++;
        Art.text(c, unlockedCount + " / " + Data.BADGE_COUNT, gl + 6 * u, 92 * u, 26 * u,
                0xFFFFD54F, Paint.Align.RIGHT, true);
        for (int i = 0; i < Data.BADGE_COUNT; i++) {
            float l = gl + (i % 6) * (gw + 10 * u);
            float t = 104 * u + (i / 6) * (gh + 14 * u);
            boolean un = badgeUnlocked(i);
            boolean claimed = (claimedMask & (1 << i)) != 0;
            addBtn(B_BADGE0 + i, l, t, l + gw, t + gh);
            c.save();
            if (pressed(B_BADGE0 + i)) c.scale(0.97f, 0.97f, l + gw / 2f, t + gh / 2f);
            Art.roundRect(c, l, t, l + gw, t + gh, 20 * u, un ? 0xE6122A1E : 0xCC1C262E);
            Art.strokeRoundRect(c, l, t, l + gw, t + gh, 20 * u,
                    i == 6 ? 0xFFFFC107 : un ? Data.BADGE_COLOR[i] : 0xFF455A64,
                    i == 6 ? 5 * u : 3 * u);
            if (i == 6)
                Art.text(c, "RARE", l + gw - 12 * u, t + 34 * u, 20 * u, 0xFFFF5252,
                        Paint.Align.RIGHT, true);
            float icx = l + gw / 2f, icy = t + gh * 0.34f, ir = Math.min(gw, gh) * 0.27f;
            Art.circle(c, icx, icy, ir, un ? Data.BADGE_COLOR[i] : 0xFF37474F);
            Paint ring = Art.paint(un ? 0xFFFFD54F : 0xFF607D8B);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(4 * u);
            c.drawCircle(icx, icy, ir * 1.08f, ring);
            Art.text(c, Data.BADGE_ICON[i], icx, icy + ir * 0.38f, ir * 1.05f, 0xFFFFFFFF,
                    Paint.Align.CENTER, true);
            String shortName = Data.BADGE_NAME[i].split(" ")[0];
            Art.text(c, shortName, icx, t + gh * 0.68f, 24 * u, 0xFFFFFFFF,
                    Paint.Align.CENTER, true);
            Art.text(c, Data.BADGE_HOW[i], icx, t + gh * 0.79f, 16.5f * u, 0xFFB0BEC5,
                    Paint.Align.CENTER, false);
            String st = !un ? "🔒 LOCKED" : claimed ? "✔ UNLOCKED" : "🎁 CLAIM +" + Data.BADGE_CLAIM_COINS;
            Art.roundRect(c, l + 14 * u, t + gh - 52 * u, l + gw - 14 * u, t + gh - 12 * u, 18 * u,
                    !un ? 0xFF37474F : claimed ? 0xFF006A4E : 0xFFC62828);
            Art.text(c, st, icx, t + gh - 24 * u, 19 * u, 0xFFFFFFFF, Paint.Align.CENTER, true);
            c.restore();
        }
    }

    private void drawMap(Canvas c, int w, int h) {
        float u = h / 720f;
        screenBg(c, w, h, "🗺 বাংলাদেশ / BANGLADESH MAP");
        // stylised Bangladesh outline
        float[][] pts = {{0.30f,0.08f},{0.48f,0.04f},{0.60f,0.14f},{0.78f,0.10f},{0.92f,0.24f},
                {0.86f,0.42f},{0.94f,0.62f},{0.88f,0.92f},{0.74f,0.96f},{0.70f,0.78f},
                {0.54f,0.86f},{0.40f,0.98f},{0.24f,0.90f},{0.18f,0.66f},{0.10f,0.44f},{0.18f,0.22f}};
        float ml = w * 0.30f, mt = 100 * u, mw = w * 0.40f, mh = h - 150 * u;
        Path path = new Path();
        for (int i = 0; i < pts.length; i++) {
            float x = ml + pts[i][0] * mw, y = mt + pts[i][1] * mh;
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        path.close();
        Paint fill = Art.paint(0xFF006A4E);
        c.drawPath(path, fill);
        Paint stroke = Art.paint(0xFF00E676);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(4 * u);
        c.drawPath(path, stroke);
        for (int i = 0; i < Data.DIV_NAME.length; i++) {
            float x = ml + Data.DIV_X[i] * mw, y = mt + Data.DIV_Y[i] * mh;
            boolean open = i == 0;
            Art.circle(c, x, y, open ? 17 * u : 12 * u, open ? 0xFFF42A41 : 0xFF546E7A);
            Art.text(c, open ? "★" : "🔒", x, y + 8 * u, 22 * u, 0xFFFFFFFF, Paint.Align.CENTER, true);
            Art.textShadow(c, Data.DIV_NAME[i], x, y - 26 * u, 21 * u,
                    open ? 0xFFFFE082 : 0xFFCFD8DC, Paint.Align.CENTER);
            if (!open)
                Art.text(c, "Coming Soon", x, y + 38 * u, 19 * u, 0xFF90A4AE, Paint.Align.CENTER, false);
        }
        button(c, B_PLAY, w * 0.735f, h * 0.42f, w * 0.735f + 290 * u, h * 0.42f + 104 * u,
                0xFFC62828, "▶ ঢাকা খেলো", 36 * u);
        Art.text(c, "ঢাকা খোলা আছে", w * 0.735f + 145 * u, h * 0.42f + 146 * u, 24 * u,
                0xFFFFFFFF, Paint.Align.CENTER, false);
        Art.text(c, "বাকি বিভাগ পরের আপডেটে", w * 0.735f + 145 * u, h * 0.42f + 182 * u, 24 * u,
                0xFFFFFFFF, Paint.Align.CENTER, false);
    }

    // ------------------------------------------------------------ gameplay (preview composition)
    private final float[] pCx1 = new float[DRAW], pSy1 = new float[DRAW], pW1 = new float[DRAW];
    private final float[] pCx2 = new float[DRAW], pSy2 = new float[DRAW], pW2 = new float[DRAW];
    private final float[] pScale = new float[DRAW], pClip = new float[DRAW];
    private final int[] pSeg = new int[DRAW];
    private final boolean[] pVis = new boolean[DRAW];

    private void drawPlay(Canvas c, int w, int h) {
        float u = h / 720f;
        float horizon = h * 0.44f;
        // sky + Dhaka backdrop (buildings left, metro + lake right) with parallax
        Art.gradientRect(c, 0, 0, w, horizon + 4, 0xFF4FC3F7, 0xFFE1F5FE);
        if (roadBg != null) {
            float shift = (bgShift % (w * 0.10f));
            drawBitmapCover(c, roadBg, -w * 0.07f + shift, 0, w * 1.07f + shift, h * 0.56f);
        }
        c.save();
        if (shake > 0.2f)
            c.translate((rnd.nextFloat() - 0.5f) * shake * u, (rnd.nextFloat() - 0.5f) * shake * u);
        projectRoad(w, h, horizon);
        drawRoad(c, w, h);
        drawRoadObjects(c, w, h);
        drawPlayer(c, w, h);
        c.restore();
        drawHud(c, w, h);
        if (countdownOn && !finished) {
            int n = (int) Math.ceil(countdown);
            Art.textShadow(c, n > 0 ? String.valueOf(n) : "GO!", w / 2f, h * 0.46f, 150 * u,
                    0xFFFFD54F, Paint.Align.CENTER);
            if (mission >= 0)
                Art.textShadow(c, Data.MIS_NAME[mission], w / 2f, h * 0.58f, 40 * u,
                        0xFFFFFFFF, Paint.Align.CENTER);
        }
        if (paused && !finished) drawPause(c, w, h);
        if (finished) drawResult(c, w, h);
    }

    private void projectRoad(int w, int h, float horizon) {
        int baseSeg = (int) (pos / SEG) % SEG_N;
        float basePct = (pos % SEG) / SEG;
        float playerY = yAtPos(pos + PLAYER_Z);
        float maxy = h;
        float x = 0, dx = -(segCurve[baseSeg] * basePct);
        for (int n = 0; n < DRAW; n++) {
            int idx = (baseSeg + n) % SEG_N;
            boolean looped = idx < baseSeg;
            float camZ = pos - (looped ? TRACK : 0);
            float z1 = idx * SEG, z2 = (idx + 1) * SEG;
            float scale1 = Logic.projScale(CAM_DEPTH, z1 - camZ);
            float scale2 = Logic.projScale(CAM_DEPTH, z2 - camZ);
            float camX1 = playerX * ROAD_W - x;
            float camX2 = playerX * ROAD_W - (x + dx);
            pCx1[n] = w / 2f - scale1 * camX1 * w / 2f;
            pCx2[n] = w / 2f - scale2 * camX2 * w / 2f;
            pSy1[n] = horizon - scale1 * (segY[idx] - (CAM_H + playerY)) * h / 2f;
            pSy2[n] = horizon - scale2 * (segY[(idx + 1) % SEG_N] - (CAM_H + playerY)) * h / 2f;
            pW1[n] = scale1 * ROAD_W * w / 2f;
            pW2[n] = scale2 * ROAD_W * w / 2f;
            pScale[n] = scale2;
            pSeg[n] = idx;
            pClip[n] = maxy;
            pVis[n] = (z2 - camZ > CAM_DEPTH) && pSy2[n] < pSy1[n] && pSy2[n] < maxy;
            if (pVis[n]) maxy = pSy2[n];
            x += dx;
            dx += segCurve[idx];
        }
    }

    private float yAtPos(float z) {
        float f = wrapZ(z) / SEG;
        int i = (int) f % SEG_N;
        float t = f - (float) Math.floor(f);
        return segY[i] + (segY[(i + 1) % SEG_N] - segY[i]) * t;
    }

    private void drawRoad(Canvas c, int w, int h) {
        for (int n = DRAW - 1; n >= 3; n--) {
            if (!pVis[n]) continue;
            int idx = pSeg[n];
            int zone = segZone[idx];
            boolean alt = (idx / 3) % 2 == 0;
            float y1 = pSy1[n], y2 = pSy2[n];
            // ground band: sidewalk left / grass or lake right
            int groundL = zone == 3 ? 0xFFBCAAA4 : 0xFFD7CCC8;
            int groundR = zone == 2 ? (alt ? 0xFF29B6F6 : 0xFF039BE5)
                    : (alt ? 0xFF66BB6A : 0xFF43A047);
            c.drawRect(0, y2, w / 2f, y1 + 1, Art.paint(alt ? groundL : shadeCol(groundL, 0.92f)));
            c.drawRect(w / 2f, y2, w, y1 + 1, Art.paint(groundR));
            float cx1 = pCx1[n], cx2 = pCx2[n], w1 = pW1[n], w2 = pW2[n];
            // rumble strips
            int rumble = alt ? 0xFFD32F2F : 0xFFFFFFFF;
            Art.poly(c, new float[]{cx1 - w1 * 1.14f, cx1 - w1, cx2 - w2, cx2 - w2 * 1.14f},
                    new float[]{y1, y1, y2, y2}, rumble);
            Art.poly(c, new float[]{cx1 + w1, cx1 + w1 * 1.14f, cx2 + w2 * 1.14f, cx2 + w2},
                    new float[]{y1, y1, y2, y2}, rumble);
            // asphalt
            Art.poly(c, new float[]{cx1 - w1, cx1 + w1, cx2 + w2, cx2 - w2},
                    new float[]{y1, y1, y2, y2}, alt ? 0xFF455A64 : 0xFF37474F);
            // lane lines
            if ((idx / 2) % 2 == 0) {
                for (float lane : new float[]{-0.34f, 0.34f}) {
                    float lw1 = Math.max(1f, w1 * 0.014f), lw2 = Math.max(0.6f, w2 * 0.014f);
                    Art.poly(c,
                            new float[]{cx1 + lane * w1 - lw1, cx1 + lane * w1 + lw1,
                                    cx2 + lane * w2 + lw2, cx2 + lane * w2 - lw2},
                            new float[]{y1, y1, y2, y2}, 0xFFFFFFFF);
                }
                // yellow edge lines
                for (float edge : new float[]{-0.96f, 0.96f}) {
                    float lw1 = Math.max(1f, w1 * 0.016f), lw2 = Math.max(0.6f, w2 * 0.016f);
                    Art.poly(c,
                            new float[]{cx1 + edge * w1 - lw1, cx1 + edge * w1 + lw1,
                                    cx2 + edge * w2 + lw2, cx2 + edge * w2 - lw2},
                            new float[]{y1, y1, y2, y2}, 0xFFFFC107);
                }
            }
            // fog
            float fog = Math.min(0.55f, n / (float) DRAW * 0.62f);
            if (fog > 0.04f)
                c.drawRect(0, y2, w, y1 + 1, Art.paint(((int) (fog * 255) << 24) | 0xD6EEF7));
        }
    }

    private static int shadeCol(int color, float f) {
        int r = Math.min(255, (int) (((color >> 16) & 0xFF) * f));
        int g = Math.min(255, (int) (((color >> 8) & 0xFF) * f));
        int b = Math.min(255, (int) ((color & 0xFF) * f));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** Screen position for a roadside/object at segment slot n, lateral offset in road units. */
    private float objX(int n, float offsetUnits, int w) {
        return pCx2[n] + pScale[n] * offsetUnits * w / 2f;
    }

    private void drawRoadObjects(Canvas c, int w, int h) {
        float u = h / 720f;
        for (int n = DRAW - 1; n >= 3; n--) {
            if (!pVis[n]) continue;
            int idx = pSeg[n];
            int zone = segZone[idx];
            float scale = pScale[n];
            float baseY = pSy2[n];
            c.save();
            c.clipRect(0, 0, w, pClip[n]);
            // left buildings / shops
            if (idx % 3 == 0) {
                float bw = 1400f * scale * w / 2f;
                Art.building(c, objX(n, -3800f, w), baseY, bw, bw * 1.02f, idx);
            } else if (idx % 4 == 2) {
                Art.tree(c, objX(n, -2850f, w), baseY, 950f * scale * w / 2f);
            }
            // right side by zone
            if (zone == 1) {           // metro pillars + beam overhead
                if (idx % 6 == 0) {
                    float px = objX(n, 3300f, w);
                    float ph = 1750f * scale * w / 2f;
                    float pw = Math.max(2f, 210f * scale * w / 2f);
                    Art.roundRect(c, px - pw / 2f, baseY - ph, px + pw / 2f, baseY, pw * 0.2f, 0xFFB0BEC5);
                    Art.roundRect(c, px - pw, baseY - ph, px + pw, baseY - ph * 0.92f, pw * 0.15f, 0xFF90A4AE);
                }
                if (idx % 6 == 0) {
                    float bx = objX(n, 3300f, w);
                    float by = baseY - 1750f * scale * w / 2f;
                    float bw = 3600f * scale * w / 2f;
                    Art.roundRect(c, bx - bw * 0.15f, by - bw * 0.055f, bx + bw * 0.85f, by, bw * 0.02f, 0xFF78909C);
                    Art.roundRect(c, bx - bw * 0.15f, by - bw * 0.055f, bx + bw * 0.85f, by - bw * 0.045f,
                            bw * 0.01f, 0xFF2E9E4F);
                }
            } else if (zone == 2) {    // Hatirjheel lake: railing + sign + trees
                if (idx % 8 == 0)
                    Art.signBoard(c, objX(n, 3100f, w), baseY, 1050f * scale * w / 2f,
                            "হাতিরঝিল", "Hatirjheel Lake");
                else if (idx % 4 == 2)
                    Art.tree(c, objX(n, 2850f, w), baseY, 900f * scale * w / 2f);
            } else {
                if (idx % 5 == 0) {
                    float bw = 1350f * scale * w / 2f;
                    Art.building(c, objX(n, 3800f, w), baseY, bw, bw * 0.98f, idx + 40);
                } else if (idx % 5 == 3) {
                    Art.tree(c, objX(n, 2850f, w), baseY, 950f * scale * w / 2f);
                }
            }
            if (idx % 7 == 0) Art.lamp(c, objX(n, -2600f, w), baseY, 1350f * scale * w / 2f, 1);
            if (idx % 7 == 3) Art.lamp(c, objX(n, 2600f, w), baseY, 1350f * scale * w / 2f, -1);
            // place signboards
            if (idx % 150 == 60) {
                int p = (idx / 150) % Data.PLACE_BN.length;
                Art.signBoard(c, objX(n, -3100f, w), baseY, 1150f * scale * w / 2f,
                        Data.PLACE_BN[p], Data.PLACE_EN[p]);
            }
            c.restore();
        }
        drawGates(c, w, h);
        drawTrafficAndCoins(c, w, h, u);
    }

    private void drawGates(Canvas c, int w, int h) {
        if (mission < 0) return;
        float targetM = -1;
        String label = "";
        int type = Data.MIS_TYPE[mission];
        if (type == Data.M_RACE) {
            int need = Data.MIS_COUNT[mission];
            if (checkpointIdx < need) {
                targetM = Data.MIS_DIST[mission] / (float) (need + 1) * (checkpointIdx + 1);
                label = "🏁 CHECKPOINT";
            } else { targetM = Data.MIS_DIST[mission]; label = "🏁 FINISH"; }
        } else if (type != Data.M_COINS) {
            targetM = Data.MIS_DIST[mission];
            label = "📍 " + Data.PLACE_EN[Data.MIS_TO[mission]];
        }
        if (targetM < 0) return;
        float remainUnits = (targetM - runDistM) * 160f;
        if (remainUnits < PLAYER_Z || remainUnits > DRAW * SEG) return;
        int n = (int) (remainUnits / SEG);
        if (n < 0 || n >= DRAW || !pVis[n]) return;
        float cx = pCx2[n], y = pSy2[n], rw = pW2[n];
        float gh = rw * 1.15f;
        Art.line(c, cx - rw * 1.05f, y, cx - rw * 1.05f, y - gh, 0xFF37474F, Math.max(2f, rw * 0.03f));
        Art.line(c, cx + rw * 1.05f, y, cx + rw * 1.05f, y - gh, 0xFF37474F, Math.max(2f, rw * 0.03f));
        Art.roundRect(c, cx - rw * 1.05f, y - gh, cx + rw * 1.05f, y - gh * 0.82f, rw * 0.04f, 0xFF006A4E);
        if (rw > 60f)
            Art.text(c, label, cx, y - gh * 0.865f, rw * 0.13f, 0xFFFFFFFF, Paint.Align.CENTER, true);
        for (int i = 0; i < 10; i++)
            c.drawRect(cx - rw + i * rw * 0.2f, y - 3, cx - rw + (i + 1) * rw * 0.2f, y,
                    Art.paint(i % 2 == 0 ? 0xFF212121 : 0xFFFFFFFF));
    }

    private void drawTrafficAndCoins(Canvas c, int w, int h, float u) {
        // collect visible items, draw far -> near
        int[] order = new int[CARS + COINS_N];
        float[] rzs = new float[CARS + COINS_N];
        int cnt = 0;
        for (int i = 0; i < CARS; i++) {
            float rz = relZ(carZ[i]);
            if (rz > PLAYER_Z * 0.55f && rz < DRAW * SEG) { order[cnt] = i; rzs[cnt] = rz; cnt++; }
        }
        for (int i = 0; i < COINS_N; i++) {
            if (coinTaken[i]) continue;
            float rz = relZ(coinZ[i]);
            if (rz > PLAYER_Z * 0.55f && rz < DRAW * SEG) { order[cnt] = 1000 + i; rzs[cnt] = rz; cnt++; }
        }
        for (int i = 0; i < cnt; i++)
            for (int j = i + 1; j < cnt; j++)
                if (rzs[j] > rzs[i]) {
                    float tf = rzs[i]; rzs[i] = rzs[j]; rzs[j] = tf;
                    int ti = order[i]; order[i] = order[j]; order[j] = ti;
                }
        for (int k = 0; k < cnt; k++) {
            float rz = rzs[k];
            int n = Math.min(DRAW - 1, Math.max(0, (int) (rz / SEG)));
            if (!pVis[n]) continue;
            float cx = pCx2[n], y = pSy2[n], rw = pW2[n];
            c.save();
            c.clipRect(0, 0, w, pClip[n] + 2);
            if (order[k] < 1000) {
                int i = order[k];
                float vw = Data.VEH_WIDTH[carKind[i]] * w * PLAYER_Z / rz;
                Art.vehicleRear(c, carKind[i], cx + carX[i] * rw, y, vw, carColor[i], 0);
            } else {
                int i = order[k] - 1000;
                float r = 46f * u * PLAYER_Z / rz;
                float bob = (float) Math.sin(animT * 4f + i) * r * 0.18f;
                Art.coin(c, cx + coinX[i] * rw, y - r * 1.15f + bob, r, animT * 5f + i);
            }
            c.restore();
        }
    }

    private void drawPlayer(Canvas c, int w, int h) {
        float u = h / 720f;
        float speedFrac = speed / Data.VEH_SPEED[vehicle];
        float bounce = speedFrac > 0.03f ? (float) Math.sin(animT * 26f) * 3.2f * u * speedFrac : 0;
        float steer = (ctlRight ? 1 : 0) - (ctlLeft ? 1 : 0) + tiltSteer;
        float vw = w * Data.VEH_WIDTH[vehicle];
        float cx = w / 2f + steer * 14f * u;
        float baseY = h - 26 * u + bounce;
        Art.vehicleRear(c, vehicle, cx, baseY, vw, vehColor(vehicle), steer * 2.4f);
        // speed lines
        if (speedFrac > 0.72f) {
            for (int i = 0; i < 6; i++) {
                float lx = (i % 2 == 0 ? 0.06f : 0.94f) * w + (rnd.nextFloat() - 0.5f) * 40 * u;
                float ly = h * (0.35f + rnd.nextFloat() * 0.4f);
                Art.line(c, lx, ly, lx, ly + 70 * u, 0x66FFFFFF, 4 * u);
            }
        }
    }

    private void drawHud(Canvas c, int w, int h) {
        float u = h / 720f;
        // minimap top-left (preview)
        float mr = 86 * u, mcx = 104 * u, mcy = 104 * u;
        Art.circle(c, mcx, mcy, mr, 0xE61B3A24);
        Paint ring = Art.paint(0xFFFFFFFF);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(4 * u);
        c.drawCircle(mcx, mcy, mr, ring);
        c.save();
        Path clip = new Path();
        clip.addCircle(mcx, mcy, mr - 3 * u, Path.Direction.CW);
        c.clipPath(clip);
        Art.line(c, mcx - mr, mcy + mr * 0.4f, mcx + mr, mcy - mr * 0.3f, 0xFF546E7A, 13 * u);
        Art.line(c, mcx - mr * 0.2f, mcy + mr, mcx + mr * 0.25f, mcy - mr, 0xFFFFC107, 15 * u);
        Art.line(c, mcx - mr, mcy - mr * 0.55f, mcx + mr * 0.6f, mcy + mr * 0.7f, 0xFF78909C, 10 * u);
        float prog = mission >= 0 && Data.MIS_DIST[mission] > 0
                ? Math.min(1f, runDistM / Data.MIS_DIST[mission]) : (runDistM % 1000f) / 1000f;
        float px = mcx - mr * 0.2f + prog * mr * 0.45f;
        float py = mcy + mr * 0.8f - prog * mr * 1.6f;
        Art.circle(c, px, py, 13 * u, 0xFFFFFFFF);
        Art.circle(c, px, py, 9 * u, 0xFFD32F2F);
        Art.text(c, "📍", mcx + mr * 0.55f, mcy - mr * 0.55f, 30 * u, 0xFFFFFFFF,
                Paint.Align.CENTER, true);
        c.restore();
        String place = mission >= 0 ? Data.PLACE_EN[Data.MIS_TO[mission]] : "Dhaka";
        Art.roundRect(c, 22 * u, 202 * u, 220 * u, 240 * u, 18 * u, 0xAA0B1622);
        Art.text(c, "⌂ " + place, 121 * u, 228 * u, 23 * u, 0xFFFFFFFF, Paint.Align.CENTER, true);

        // mission banner top-centre (preview)
        float bw = 468 * u, bx = w / 2f - bw / 2f, by = 16 * u;
        Art.roundRect(c, bx, by, bx + bw, by + 92 * u, 22 * u, 0xE60B2233);
        Art.strokeRoundRect(c, bx, by, bx + bw, by + 92 * u, 22 * u, 0xFFFFC107, 3 * u);
        Art.text(c, "📍", bx + 44 * u, by + 62 * u, 46 * u, 0xFFFFC107, Paint.Align.CENTER, true);
        String title, sub;
        float frac = 0;
        if (mission < 0) {
            title = "Free Roam — ঢাকা ঘুরো";
            sub = "দূরত্ব " + (int) runDistM + " m • Score " + (int) score;
            frac = (runDistM % 1000f) / 1000f;
        } else if (Data.MIS_TYPE[mission] == Data.M_COINS) {
            title = Data.MIS_NAME[mission].split(" / ")[1] + "  🪙 " + collected + "/" + Data.MIS_COUNT[mission];
            sub = "কয়েন জমাও • বাকি " + Math.max(0, Data.MIS_COUNT[mission] - collected) + "টি";
            frac = collected / (float) Data.MIS_COUNT[mission];
        } else {
            float remain = Math.max(0, Data.MIS_DIST[mission] - runDistM);
            title = Data.PLACE_EN[Data.MIS_TO[mission]] + " jao";
            sub = Data.PLACE_BN[Data.MIS_TO[mission]] + " যাও • "
                    + String.format("%.1f km", remain / 1000f)
                    + (Data.MIS_TYPE[mission] == Data.M_NOCRASH ? " • 🚫💥 ধাক্কা নয়!" : "");
            frac = Math.min(1f, runDistM / Data.MIS_DIST[mission]);
        }
        Art.text(c, title, bx + 86 * u, by + 42 * u, 36 * u, 0xFFFFFFFF, Paint.Align.LEFT, true);
        Art.text(c, sub, bx + 86 * u, by + 74 * u, 25 * u, 0xFFFFE082, Paint.Align.LEFT, false);
        Art.roundRect(c, bx + 86 * u, by + 80 * u, bx + bw - 70 * u, by + 88 * u, 4 * u, 0xFF37474F);
        Art.roundRect(c, bx + 86 * u, by + 80 * u, bx + 86 * u + (bw - 156 * u) * frac,
                by + 88 * u, 4 * u, 0xFFFFC107);
        Art.text(c, "🏁", bx + bw - 38 * u, by + 58 * u, 36 * u, 0xFFFFFFFF, Paint.Align.CENTER, true);

        // coins + pause + mute top-right (preview)
        pill(c, w - 410 * u, 16 * u, 205 * u, 56 * u, "🪙 " + coins);
        circleBtn(c, B_PAUSE, w - 140 * u, 44 * u, 34 * u, "⏸");
        circleBtn(c, B_MUTE, w - 56 * u, 44 * u, 34 * u, sound.muted ? "🔇" : "🔊");

        // timer / health / score pill bottom-centre
        String timer = mission >= 0
                ? String.format("⏱ %d:%02d", (int) Math.max(0, timeLeft) / 60, (int) Math.max(0, timeLeft) % 60)
                : String.format("⏱ %d:%02d", (int) timeUsed / 60, (int) timeUsed % 60);
        Art.roundRect(c, w / 2f - 250 * u, h - 76 * u, w / 2f + 250 * u, h - 20 * u, 26 * u, 0xCC0B1622);
        Art.text(c, timer + "   ❤ " + (int) Math.max(0, health) + "   ⭐ " + (int) score,
                w / 2f, h - 38 * u, 30 * u,
                mission >= 0 && timeLeft < 10 ? 0xFFFF5252 : 0xFFFFFFFF, Paint.Align.CENTER, true);

        // steering circles bottom-left (preview)
        drawCtlCircle(c, ctlRect(1, w, h), "◀", ctlLeft);
        drawCtlCircle(c, ctlRect(2, w, h), "▶", ctlRight);
        // pedals + horn
        drawPedal(c, ctlRect(4, w, h), "🛑\nBRAKE", ctlBrake, 0xFFC62828);
        drawPedal(c, ctlRect(3, w, h), "⚡\nGAS", ctlGas, 0xFF2E9E4F);
        RectF horn = ctlRect(5, w, h);
        Art.circle(c, horn.centerX(), horn.centerY(), horn.width() / 2f, 0xAA10202E);
        Paint hr = Art.paint(0xCCFFFFFF);
        hr.setStyle(Paint.Style.STROKE);
        hr.setStrokeWidth(4 * u);
        c.drawCircle(horn.centerX(), horn.centerY(), horn.width() / 2f * 0.94f, hr);
        Art.text(c, "📯", horn.centerX(), horn.centerY() + 20 * u, 52 * u, 0xFFFFFFFF,
                Paint.Align.CENTER, true);
        // speedometer bottom-right (preview)
        drawSpeedo(c, w - 170 * u, h - 170 * u, 150 * u);

        if (popupT > 0 && popup.length() > 0 && !finished)
            Art.textShadow(c, popup, w / 2f, h * 0.34f, 52 * u, 0xFFFFD54F, Paint.Align.CENTER);
    }

    private void drawCtlCircle(Canvas c, RectF r, String label, boolean active) {
        float rad = r.width() / 2f;
        Art.circle(c, r.centerX(), r.centerY(), rad, active ? 0xCC006A4E : 0x9910202E);
        Paint ring = Art.paint(0xCCFFFFFF);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(rad * 0.06f);
        c.drawCircle(r.centerX(), r.centerY(), rad * 0.94f, ring);
        Art.text(c, label, r.centerX(), r.centerY() + rad * 0.34f, rad * 0.95f, 0xFFFFFFFF,
                Paint.Align.CENTER, true);
    }

    private void drawPedal(Canvas c, RectF r, String label, boolean active, int color) {
        Art.roundRect(c, r.left, r.top, r.right, r.bottom, 22f, active ? color : 0xAA10202E);
        Art.strokeRoundRect(c, r.left, r.top, r.right, r.bottom, 22f, 0xCCFFFFFF, 3.5f);
        String[] lines = label.split("\n");
        Art.text(c, lines[0], r.centerX(), r.centerY() - 6f, r.width() * 0.42f, 0xFFFFFFFF,
                Paint.Align.CENTER, true);
        Art.text(c, lines[1], r.centerX(), r.centerY() + r.width() * 0.34f, r.width() * 0.30f,
                0xFFFFFFFF, Paint.Align.CENTER, true);
    }

    private void drawSpeedo(Canvas c, float cx, float cy, float r) {
        Art.circle(c, cx, cy, r, 0xE60B1622);
        Paint ring = Art.paint(0xFFFFC107);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(r * 0.045f);
        c.drawCircle(cx, cy, r * 0.96f, ring);
        float frac = speed / Data.VEH_SPEED[vehicle];
        // arc
        Paint arc = Art.paint(frac > 0.8f ? 0xFFFF5252 : 0xFF00E676);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeWidth(r * 0.09f);
        arc.setStrokeCap(Paint.Cap.ROUND);
        c.drawArc(new RectF(cx - r * 0.82f, cy - r * 0.82f, cx + r * 0.82f, cy + r * 0.82f),
                135, 270 * frac, false, arc);
        for (int i = 0; i <= 6; i++) {
            double a = Math.toRadians(135 + i * 45);
            float tx = cx + (float) Math.cos(a) * r * 0.66f;
            float ty = cy + (float) Math.sin(a) * r * 0.66f;
            Art.text(c, String.valueOf(i), tx, ty + r * 0.07f, r * 0.17f, 0xFFB0BEC5,
                    Paint.Align.CENTER, true);
        }
        int kmh = Math.round(frac * Data.VEH_KMH[vehicle]);
        Art.text(c, String.valueOf(kmh), cx, cy + r * 0.22f, r * 0.62f, 0xFFFFFFFF,
                Paint.Align.CENTER, true);
        Art.text(c, "km/h", cx, cy + r * 0.48f, r * 0.20f, 0xFFB0BEC5, Paint.Align.CENTER, true);
        Art.roundRect(c, cx - r * 0.62f, cy + r * 0.62f, cx + r * 0.62f, cy + r * 0.82f,
                r * 0.08f, 0xFF263238);
        Art.roundRect(c, cx - r * 0.62f, cy + r * 0.62f,
                cx - r * 0.62f + r * 1.24f * Math.max(0, health) / 100f, cy + r * 0.82f,
                r * 0.08f, health > 35 ? 0xFF00E676 : 0xFFFF5252);
    }

    private void drawPause(Canvas c, int w, int h) {
        float u = h / 720f;
        c.drawRect(0, 0, w, h, Art.paint(0xAA060E16));
        float pw = 560 * u, ph = 470 * u, px = w / 2f - pw / 2f, py = h / 2f - ph / 2f;
        Art.roundRect(c, px, py, px + pw, py + ph, 30 * u, 0xF20B2233);
        Art.strokeRoundRect(c, px, py, px + pw, py + ph, 30 * u, 0xFF00E676, 3.5f * u);
        Art.textShadow(c, "⏸ Pause / বিরতি", w / 2f, py + 84 * u, 50 * u, 0xFFFFFFFF,
                Paint.Align.CENTER);
        button(c, B_RESUME, px + 80 * u, py + 120 * u, px + pw - 80 * u, py + 216 * u,
                0xFF006A4E, "▶ চালিয়ে যাও / Resume", 34 * u);
        button(c, B_RESTART, px + 80 * u, py + 236 * u, px + pw - 80 * u, py + 332 * u,
                0xFFEF6C00, "↻ আবার শুরু / Restart", 34 * u);
        button(c, B_MENU, px + 80 * u, py + 352 * u, px + pw - 80 * u, py + 448 * u,
                0xFF37474F, "🏠 Menu", 34 * u);
    }

    private void drawResult(Canvas c, int w, int h) {
        float u = h / 720f;
        c.drawRect(0, 0, w, h, Art.paint(0x99060E16));
        float pw = 720 * u, ph = 540 * u, px = w / 2f - pw / 2f, py = h / 2f - ph / 2f;
        Art.roundRect(c, px, py, px + pw, py + ph, 32 * u, 0xF20B2233);
        Art.strokeRoundRect(c, px, py, px + pw, py + ph, 32 * u,
                won ? 0xFFFFC107 : 0xFFFF5252, 4 * u);
        Art.text(c, won ? "🏆" : "💥", w / 2f, py + 108 * u, 84 * u, 0xFFFFFFFF,
                Paint.Align.CENTER, true);
        Art.textShadow(c, popup, w / 2f, py + 176 * u, 46 * u, 0xFFFFFFFF, Paint.Align.CENTER);
        if (won && mission >= 0) {
            String st = finishStars == 3 ? "★★★" : finishStars == 2 ? "★★☆" : "★☆☆";
            Art.text(c, st, w / 2f, py + 246 * u, 64 * u, 0xFFFFC107, Paint.Align.CENTER, true);
            Art.text(c, "পুরস্কার 🪙 " + (int) finishReward
                            + (finishStars == 3 ? "  +  💎 1" : "")
                            + "   রাস্তার কয়েন 🪙 " + runCoins,
                    w / 2f, py + 306 * u, 32 * u, 0xFFFFE082, Paint.Align.CENTER, true);
        }
        Art.text(c, "দূরত্ব " + (int) runDistM + " m   •   Score " + (int) score
                        + "   •   Overtake " + overtakes + "   •   ধাক্কা " + crashes,
                w / 2f, py + 356 * u, 29 * u, 0xFFCFD8DC, Paint.Align.CENTER, false);
        if (won && mission >= 0 && mission < Data.MISSION_COUNT - 1)
            button(c, B_NEXT, px + 50 * u, py + 392 * u, px + pw / 2f - 14 * u, py + 492 * u,
                    0xFF006A4E, "▶ পরের মিশন", 34 * u);
        else
            button(c, B_RETRY, px + 50 * u, py + 392 * u, px + pw / 2f - 14 * u, py + 492 * u,
                    0xFFEF6C00, "↻ আবার চেষ্টা", 34 * u);
        button(c, B_MENU, px + pw / 2f + 14 * u, py + 392 * u, px + pw - 50 * u, py + 492 * u,
                0xFF37474F, "🏠 Menu", 34 * u);
    }
}
