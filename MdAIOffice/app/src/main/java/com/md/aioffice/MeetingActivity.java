package com.md.aioffice;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Office Meeting: Boss host + 4 AI employees, voice in/out, banter. */
public class MeetingActivity extends Activity {
    private Voice voice;
    private Voice.Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<Runnable> queue = new ArrayDeque<>();
    private boolean speaking = false, muted = false, ended = false;
    private TextView subtitle, timerText, statusText;
    private LinearLayout[] tiles = new LinearLayout[4];
    private long startTime;
    private TextureView cameraView;
    private CameraDevice camera;
    private boolean videoOn = false;
    private int banterIdx = 0;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        voice = new Voice(this);
        listener = new Voice.Listener(this);
        buildUi();
        startTime = System.currentTimeMillis();
        tick();
        boolean auto = getIntent().getBooleanExtra("auto_report", false);
        boolean dayEnd = getIntent().getBooleanExtra("day_end", false);
        main.postDelayed(() -> {
            if (dayEnd) dayEndReport();
            else if (auto) allReport();
            else greetings();
        }, 700);
    }

    @Override protected void onDestroy() {
        ended = true;
        main.removeCallbacksAndMessages(null);
        if (listener != null) listener.stop();
        if (voice != null) voice.shutdown();
        closeCamera();
        super.onDestroy();
    }

    private void tick() {
        if (ended) return;
        long s = (System.currentTimeMillis() - startTime) / 1000;
        timerText.setText(String.format(Locale.ENGLISH, "◷ %02d:%02d", s / 60, s % 60));
        main.postDelayed(this::tick, 1000);
    }

    private void buildUi() {
        LinearLayout c = Ui.column(this);
        c.setBackgroundColor(Ui.BG);
        c.setPadding(Ui.dp(this, 16), Ui.dp(this, 14),
                Ui.dp(this, 16), Ui.dp(this, 14));

        LinearLayout top = Ui.row(this);
        TextView title = Ui.text(this, "Office Meeting", 21, Ui.TEXT, true);
        top.addView(title);
        TextView live = Ui.text(this, "● LIVE", 13, Color.WHITE, true);
        live.setBackground(Ui.grad(Ui.RED, Ui.RED, 10, this));
        live.setPadding(Ui.dp(this, 10), Ui.dp(this, 3),
                Ui.dp(this, 10), Ui.dp(this, 3));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(this, 10), 0, 0, 0);
        top.addView(live, lp);
        timerText = Ui.text(this, "◷ 00:00", 15, Ui.MUTED, true);
        timerText.setGravity(Gravity.END);
        top.addView(timerText, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        c.addView(top);
        c.addView(Ui.text(this, "AI Employees • Video Call", 13, Ui.MUTED, false));
        Ui.space(c, this, 12);

        // Host tile
        FrameLayout host = new FrameLayout(this);
        host.setBackground(Ui.grad(0xFF2A1030, 0xFF12082A, 22, this));
        cameraView = new TextureView(this);
        cameraView.setVisibility(View.GONE);
        host.addView(cameraView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 210)));
        LinearLayout hostInner = Ui.column(this);
        hostInner.setGravity(Gravity.CENTER_HORIZONTAL);
        hostInner.setPadding(0, Ui.dp(this, 26), 0, Ui.dp(this, 26));
        TextView crown = Ui.text(this, "👑", 54, Ui.TEXT, false);
        crown.setGravity(Gravity.CENTER);
        hostInner.addView(crown);
        TextView hostLabel = Ui.text(this, "● You (Host) — Boss", 16, Ui.TEXT, true);
        hostLabel.setGravity(Gravity.CENTER);
        hostInner.addView(hostLabel);
        host.addView(hostInner, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 210)));
        c.addView(host, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 210)));
        Ui.space(c, this, 12);

        c.addView(Ui.text(this, "AI Employees", 18, Ui.TEXT, true));
        c.addView(Ui.text(this, "4 active • Working now", 13, Ui.MUTED, false));
        Ui.space(c, this, 10);

        for (int r = 0; r < 2; r++) {
            LinearLayout row = Ui.row(this);
            row.setGravity(Gravity.TOP);
            for (int col = 0; col < 2; col++) {
                int agent = r * 2 + col;
                LinearLayout tile = Ui.column(this);
                tile.setGravity(Gravity.CENTER_HORIZONTAL);
                tile.setPadding(Ui.dp(this, 10), Ui.dp(this, 14),
                        Ui.dp(this, 10), Ui.dp(this, 14));
                tile.setBackground(Ui.grad(Agents.COLORS_DARK[agent],
                        0xFF0D0B26, 22, this));
                ImageView av = Ui.avatar(this, agent, 86);
                tile.addView(av);
                Ui.space(tile, this, 6);
                tile.addView(Ui.text(this, Agents.NAMES[agent], 17, Ui.TEXT, true));
                tile.addView(Ui.text(this, Agents.JOBS[agent], 12, Ui.MUTED, false));
                tile.setClickable(true);
                final int a = agent;
                tile.setOnClickListener(v -> agentReport(a));
                tiles[agent] = tile;
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                p.setMargins(col == 0 ? 0 : Ui.dp(this, 6), 0,
                        col == 0 ? Ui.dp(this, 6) : 0, Ui.dp(this, 12));
                row.addView(tile, p);
            }
            c.addView(row);
        }

        // Subtitle card
        LinearLayout sub = Ui.card(this, Ui.BORDER);
        subtitle = Ui.text(this, "Meeting শুরু হচ্ছে Boss...", 16, Ui.TEXT, true);
        sub.addView(subtitle);
        statusText = Ui.text(this, "", 13, Ui.MUTED, false);
        sub.addView(statusText);
        c.addView(sub);
        Ui.space(c, this, 12);

        // Typed input
        LinearLayout inputRow = Ui.row(this);
        EditText input = Ui.field(this, "লিখে বলুন Boss...", false);
        inputRow.addView(input, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button send = Ui.primary(this, "বলো");
        send.setOnClickListener(v -> {
            String t = input.getText().toString().trim();
            if (!t.isEmpty()) {
                input.setText("");
                onBossSaid(t);
            }
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.setMargins(Ui.dp(this, 8), 0, 0, 0);
        inputRow.addView(send, sp);
        c.addView(inputRow);
        Ui.space(c, this, 12);

        // Call controls
        LinearLayout controls = Ui.row(this);
        controls.setGravity(Gravity.CENTER);
        Button mute = controlBtn("🎙\nMute");
        mute.setOnClickListener(v -> {
            muted = !muted;
            mute.setText(muted ? "🔇\nUnmute" : "🎙\nMute");
            if (muted) listener.stop();
            status(muted ? "Mic বন্ধ Boss।" : "Mic চালু Boss, বলুন।");
            if (!muted && !speaking) listen();
        });
        Button video = controlBtn("🎥\nVideo");
        video.setOnClickListener(v -> toggleVideo());
        Button react = controlBtn("😂\nReactions");
        react.setOnClickListener(v -> banter());
        Button hand = controlBtn("✋\nRaise hand");
        hand.setOnClickListener(v -> raiseHand());
        Button end = controlBtn("📞\nEnd");
        end.setBackground(Ui.grad(Ui.RED, 0xFF8A0014, 18, this));
        end.setOnClickListener(v -> finish());
        for (Button b : new Button[]{mute, video, react, hand, end}) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            p.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
            controls.addView(b, p);
        }
        c.addView(controls);
        setContentView(Ui.scroll(this, c));
        Ui.polishTree(c);
        Ui.enterAnim(c);
    }

    private Button controlBtn(String s) {
        Button b = Ui.ghost(this, s);
        b.setTextSize(12);
        b.setMinHeight(Ui.dp(this, 62));
        return b;
    }

    private void status(String s) { statusText.setText(s); }

    private void highlight(int agent) {
        for (int i = 0; i < 4; i++) {
            android.graphics.drawable.GradientDrawable g = Ui.grad(
                    Agents.COLORS_DARK[i], 0xFF0D0B26, 22, this);
            if (i == agent) g.setStroke(Ui.dp(this, 3), Ui.GREEN);
            tiles[i].setBackground(g);
            tiles[i].animate().scaleX(i == agent ? 1.03f : 1f)
                    .scaleY(i == agent ? 1.03f : 1f).setDuration(200).start();
        }
    }

    // ---------- speaking queue ----------
    private void say(int agent, String text) {
        queue.add(() -> {
            speaking = true;
            highlight(agent);
            subtitle.setText(Agents.NAMES[agent] + ": " + text);
            status("🎙 শুনুন Boss... থামাতে বলুন \"থামো\"");
            voice.speak(agent, text, () -> {
                speaking = false;
                next();
            });
        });
        if (!speaking && queue.size() == 1) next();
    }

    private void sayThen(int agent, String text, Runnable after) {
        queue.add(() -> {
            speaking = true;
            highlight(agent);
            subtitle.setText(Agents.NAMES[agent] + ": " + text);
            voice.speak(agent, text, () -> {
                speaking = false;
                if (after != null) after.run();
                next();
            });
        });
        if (!speaking && queue.size() == 1) next();
    }

    private void next() {
        Runnable r = queue.poll();
        if (r != null) r.run();
        else {
            highlight(-1);
            status(muted ? "Mic বন্ধ Boss।" : "🎙 বলুন Boss, শুনছি...");
            if (!muted && !ended) listen();
        }
    }

    private void stopAll() {
        queue.clear();
        voice.stop();
        speaking = false;
        highlight(-1);
        subtitle.setText("ঠিক আছে Boss, থামলাম।");
        status("🎙 বলুন Boss, শুনছি...");
        if (!muted) listen();
    }

    private void listen() {
        if (ended || muted || speaking) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            status("Mic permission লাগবে Boss। লিখেও বলতে পারেন।");
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 11);
            return;
        }
        listener.start(new Voice.Heard() {
            @Override public void onHeard(String text) { onBossSaid(text); }
            @Override public void onError(String msg) {
                status(msg + " (লিখেও বলতে পারেন)");
                // gentle retry after pause so meeting stays alive
                main.postDelayed(() -> {
                    if (!speaking && !muted && !ended) listen();
                }, 4000);
            }
        });
    }

    // ---------- meeting script ----------
    private String officeContext() {
        Social.DayStats[] all = Store.allDayStats(this);
        String ctx = Social.daySummary(all).replace("\n", " ");
        if (Store.metaConnected(this)) {
            ctx += " Facebook+Instagram connect করা: "
                    + Meta.connectedLabel(Store.metaPageName(this),
                            Store.metaIgUsername(this)).replace("\n", ", ")
                    + ". " + Store.metaIgReport(this)
                    + " " + Store.metaFbReport(this);
        }
        return ctx;
    }

    private void greetings() {
        say(Agents.ROKI, "আসসালামু আলাইকুম Boss! আমি Roki, Instagram নিয়ে ready।");
        say(Agents.BABLU, "Boss, আমি Bablu। Facebook views পাহারা দিচ্ছি।");
        say(Agents.TUKTUK, "Boss, আমি Tuktuk! Thumbnail লাগলেই বলবেন।");
        say(Agents.EDI, "Boss, আমি Edi। Reel edit-এর জন্য ready, শুধু মাঝরাতে change বলবেন না!");
    }

    private String reportLine(int agent) {
        String line = Social.reportScript(agent, Store.dayStats(this, agent));
        // v1.2: append real API numbers when connected (cached fresh)
        if (Store.metaConnected(this)) {
            String api = agent == Agents.ROKI
                    ? Store.metaIgReport(this)
                    : agent == Agents.BABLU ? Store.metaFbReport(this) : "";
            if (!api.isEmpty()) line = line + " " + api;
        }
        return line;
    }

    /** Refresh real API data first (when connected), then run. */
    private void withFreshApi(Runnable then) {
        if (!Store.metaConnected(this)) { then.run(); return; }
        long age = System.currentTimeMillis() - Store.metaReportTime(this);
        if (age >= 0 && age < 10 * 60 * 1000L
                && !Store.metaFbReport(this).isEmpty()) {
            then.run();
            return;
        }
        status("⏳ Roki/Bablu আসল হিসাব টানছে Boss...");
        MetaApi.refreshReports(this, new MetaApi.Cb<String>() {
            @Override public void onOk(String note) {
                main.post(then);
            }
            @Override public void onError(String msg) {
                main.post(then); // fall back to local stats, honestly
            }
        });
    }

    private void agentReport(int agent) {
        withFreshApi(() -> say(agent, reportLine(agent)));
    }

    private void allReport() {
        withFreshApi(() -> {
            for (int agent : Agents.reportOrder()) {
                say(agent, reportLine(agent));
            }
            banter();
        });
    }

    /** দিন শেষের meeting: each agent tells the whole day, summary saved. */
    private void dayEndReport() {
        say(Agents.ROKI, "Boss, দিন শেষের meeting শুরু করছি। সারাদিনের সব হিসাব একে একে বলছি।");
        withFreshApi(() -> {
            for (int agent : Agents.reportOrder()) {
                say(agent, reportLine(agent));
            }
            banter();
            dayEndClose();
        });
    }

    private void dayEndClose() {
        sayThen(Agents.BABLU,
                "Boss, আজকের হিসাব শেষ। কিছু জানতে চাইলে মুখে বলুন, "
                        + "নাহলে কাল আবার কাজ শুরু হবে।",
                () -> {
                    Store.addHistory(this, "report", -1,
                            "দিন শেষের meeting summary", "",
                            Social.daySummary(Store.allDayStats(this))
                                    + (Store.metaConnected(this)
                                            ? "\n" + Store.metaIgReport(this)
                                                    + "\n"
                                                    + Store.metaFbReport(this)
                                            : ""));
                    status("🎙 বলুন Boss, শুনছি...");
                });
    }

    private void banter() {
        List<String> lines = Arrays.asList(
                "Boss, views কমলে সবাই আমার দোষ দেয়, অথচ thumbnail তো Tuktuk বানায়!",
                "আমার একই thumbnail Instagram-এ লাখ views পায় Boss। Facebook সামলাতে না পারলে সেটা আমার দোষ না!",
                "Boss, কাল রাতে ছোট্ট একটা change বলে ভোর ৪টা পর্যন্ত জাগিয়ে রাখলেন!",
                "Boss, একই প্রশ্ন বারবার আসছে। ওটা নিয়ে video বানালেই সবাই উত্তর পেয়ে যাবে।");
        int[] who = {Agents.BABLU, Agents.TUKTUK, Agents.EDI, Agents.ROKI};
        int i = banterIdx++ % lines.size();
        say(who[i], lines.get(i));
    }

    private void raiseHand() {
        int agent = banterIdx++ % 4;
        String[] q = {
                "Boss, guide-টা কি আজকেও comment-কারীদের DM করব? আপনার Approve লাগবে।",
                "Boss, Facebook-এ post করার সময়টা বদলে দেখব নাকি?",
                "Boss, পরের thumbnail-এ লেখা আরও বড় করব নাকি?",
                "Boss, reel-এ caption বসাব নাকি শুধু watermark?"};
        say(agent, q[agent]);
    }

    private void onBossSaid(String text) {
        if (ended) return;
        listener.stop();
        subtitle.setText("Boss: " + text);
        Agents.Action a = Agents.route(text);
        switch (a.kind) {
            case STOP:
                stopAll();
                return;
            case ALL_REPORT:
                allReport();
                return;
            case AGENT_REPORT:
            case COMMENTS:
            case VIEWS:
                agentReport(a.agent >= 0 ? a.agent : Agents.BABLU);
                return;
            case DAY_END:
                dayEndReport();
                return;
            case UPLOAD: {
                int up = a.agent >= 0 ? a.agent : Agents.ROKI;
                String upLine = Store.metaConnected(this)
                        ? "Boss, video-টা বেছে দিন। Caption সাজিয়ে দেব, "
                                + "আপনি Approve চাপলেই সরাসরি publish "
                                + "করে দেব।"
                        : Agents.templateLine(up, Agents.Kind.UPLOAD, text);
                sayThen(up, upLine, () -> openAgent(up, "upload"));
                return;
            }
            case REPLY_COMMENTS: {
                int rc = a.agent >= 0 ? a.agent : Agents.ROKI;
                String rcLine = Store.metaConnected(this)
                        ? "Boss, আমি নিজেই comment টেনে এনে ভালো উত্তর "
                                + "সাজাব। আপনার Approve ছাড়া একটাও "
                                + "পাঠাব না।"
                        : Agents.templateLine(rc,
                                Agents.Kind.REPLY_COMMENTS, text);
                sayThen(rc, rcLine, () -> openAgent(rc, null));
                return;
            }
            case CONNECT: {
                int cn = a.agent >= 0 ? a.agent : Agents.BABLU;
                String line = Store.metaConnected(this)
                        ? "Boss, Facebook আর Instagram আগেই connect করা আছে। "
                                + MetaApi.statusBn(this).replace("\n", " ")
                        : "Boss, Connect screen খুলছি। ওখানে ধাপে ধাপে সব "
                                + "দেওয়া আছে — App ID বসিয়ে বড় Connect "
                                + "বাটনটা চাপলেই Roki আর Bablu আপনার Page "
                                + "আর Instagram পরিচালনা শুরু করবে।";
                sayThen(cn, line, () -> startActivity(
                        new Intent(this, ConnectActivity.class)));
                return;
            }
            case THUMBNAIL: {
                String topic = a.payload;
                sayThen(Agents.TUKTUK,
                        topic.isEmpty()
                                ? "Boss, thumbnail-এর topic-টা লিখে দিন, ৩টা বানিয়ে দিচ্ছি!"
                                : "Boss, \"" + topic + "\" নিয়ে ৩টা thumbnail বানাচ্ছি!",
                        () -> openAgent(Agents.TUKTUK, topic));
                return;
            }
            case EDIT_REEL:
                sayThen(Agents.EDI,
                        "Boss, video-টা বেছে দিন, reel edit করে দিচ্ছি!",
                        () -> openAgent(Agents.EDI, null));
                return;
            case DM_GUIDE:
                sayThen(Agents.ROKI,
                        "Boss, guide তৈরি। আপনার Approve ছাড়া DM পাঠাব না। Roki-র screen খুলছি।",
                        () -> openAgent(Agents.ROKI, null));
                return;
            case OPEN_AGENT:
                openAgent(a.agent, null);
                return;
            case GREET:
                if (a.agent >= 0) say(a.agent,
                        "আসসালামু আলাইকুম Boss! আমি " + Agents.NAMES[a.agent]
                                + ", বলুন কী কাজ করব?");
                else greetings();
                return;
            default: {
                int agent = a.agent >= 0 ? a.agent : Agents.ROKI;
                // Gemini persona if key, else template
                Gemini.agentReply(this, agent, text, officeContext(), reply ->
                        main.post(() -> say(agent, reply != null ? reply
                                : Agents.templateLine(agent, Agents.Kind.CHAT, text))));
            }
        }
    }

    private void openAgent(int agent, String prefill) {
        Intent i = new Intent(this, AgentActivity.class);
        i.putExtra("agent", agent);
        if (prefill != null && !prefill.isEmpty()) i.putExtra("prefill", prefill);
        startActivity(i);
    }

    // ---------- camera (optional, never blocks meeting) ----------
    private void toggleVideo() {
        if (videoOn) {
            closeCamera();
            cameraView.setVisibility(View.GONE);
            videoOn = false;
            status("Camera বন্ধ Boss।");
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 12);
            status("Camera permission দিলে আপনার মুখ দেখা যাবে Boss।");
            return;
        }
        cameraView.setVisibility(View.VISIBLE);
        if (cameraView.isAvailable()) startCamera();
        else cameraView.setSurfaceTextureListener(
                new TextureView.SurfaceTextureListener() {
                    @Override public void onSurfaceTextureAvailable(
                            SurfaceTexture s, int w, int h) { startCamera(); }
                    @Override public void onSurfaceTextureSizeChanged(
                            SurfaceTexture s, int w, int h) {}
                    @Override public boolean onSurfaceTextureDestroyed(
                            SurfaceTexture s) { closeCamera(); return true; }
                    @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {}
                });
        videoOn = true;
        status("Camera চালু Boss!");
    }

    private void startCamera() {
        try {
            CameraManager cm = (CameraManager) getSystemService(CAMERA_SERVICE);
            String front = null;
            for (String id : cm.getCameraIdList()) {
                Integer facing = cm.getCameraCharacteristics(id).get(
                        CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) {
                    front = id; break;
                }
            }
            if (front == null) { status("সামনের camera পাই নাই Boss।"); return; }
            if (checkSelfPermission(Manifest.permission.CAMERA)
                    != PackageManager.PERMISSION_GRANTED) return;
            cm.openCamera(front, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice cam) {
                    camera = cam;
                    try {
                        SurfaceTexture st = cameraView.getSurfaceTexture();
                        if (st == null) return;
                        st.setDefaultBufferSize(640, 480);
                        Surface surface = new Surface(st);
                        CaptureRequest.Builder req = cam.createCaptureRequest(
                                CameraDevice.TEMPLATE_PREVIEW);
                        req.addTarget(surface);
                        cam.createCaptureSession(
                                Collections.singletonList(surface),
                                new CameraCaptureSession.StateCallback() {
                                    @Override public void onConfigured(
                                            CameraCaptureSession s) {
                                        try {
                                            s.setRepeatingRequest(req.build(),
                                                    null, main);
                                        } catch (Exception ignored) {}
                                    }
                                    @Override public void onConfigureFailed(
                                            CameraCaptureSession s) {}
                                }, main);
                    } catch (Exception ignored) {}
                }
                @Override public void onDisconnected(CameraDevice cam) { cam.close(); }
                @Override public void onError(CameraDevice cam, int e) { cam.close(); }
            }, main);
        } catch (Exception e) {
            status("Camera চালু করা গেল না Boss, meeting চলবে।");
        }
    }

    private void closeCamera() {
        if (camera != null) {
            try { camera.close(); } catch (Exception ignored) {}
            camera = null;
        }
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms,
                                                   int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        if (req == 11 && !speaking && !muted) listen();
        if (req == 12) toggleVideo();
    }
}
