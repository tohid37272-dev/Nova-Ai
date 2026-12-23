package com.md.aioffice;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Work screen for one agent. Only the reference-video tasks. */
public class AgentActivity extends Activity {
    private int agent;
    private String prefill;
    private Voice voice;
    private Voice.Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());

    // Tuktuk state
    private Bitmap[] thumbs = new Bitmap[3];
    private int selectedThumb = 0;
    private boolean biggerText = false, redTheme = false;
    private String thumbTopic = "";
    private Bitmap thumbBg = null;

    // Roki/Bablu social state
    private Uri uploadVideoUri = null;
    private Uri coverUri = null;
    private ScrollView scrollView;
    private View uploadCardView;
    private TextView connectStatus, uploadStatus, coverStatus;
    private TextView apiStatus, publishProgress;
    private int apiSentThisSitting = 0;
    private TextView repeatedText, queueText, reportText;
    private LinearLayout pendingBox, commentListBox;
    private EditText topicInput, captionInput, pasteField;
    private String currentRepeated = "";

    // Edi state
    private Uri videoUri = null;
    private float speed = 1f;
    private Uri lastReel = null;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        agent = getIntent().getIntExtra("agent", Agents.ROKI);
        prefill = getIntent().getStringExtra("prefill");
        voice = new Voice(this);
        listener = new Voice.Listener(this);
        switch (agent) {
            case Agents.ROKI:
            case Agents.BABLU: showSocial(); break;
            case Agents.TUKTUK: showTuktuk(); break;
            default: showEdi(); break;
        }
    }

    @Override protected void onDestroy() {
        if (listener != null) listener.stop();
        if (voice != null) voice.shutdown();
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        if (agent == Agents.ROKI || agent == Agents.BABLU) {
            refreshConnect();
            refreshPending();
            updateQueueText();
            refreshReport();
        }
    }

    private LinearLayout base(String subtitle) {
        LinearLayout c = Ui.column(this);
        c.setBackgroundColor(Ui.BG);
        c.setPadding(Ui.dp(this, 18), Ui.dp(this, 16),
                Ui.dp(this, 18), Ui.dp(this, 24));
        LinearLayout top = Ui.row(this);
        Button back = Ui.ghost(this, "‹ ফিরে যাও");
        back.setOnClickListener(v -> finish());
        top.addView(back);
        c.addView(top);
        Ui.space(c, this, 14);
        LinearLayout head = Ui.row(this);
        head.addView(Ui.avatar(this, agent, 72));
        LinearLayout t = Ui.column(this);
        t.setPadding(Ui.dp(this, 14), 0, 0, 0);
        t.addView(Ui.text(this, Agents.NAMES[agent], 26, Ui.TEXT, true));
        t.addView(Ui.text(this, Agents.JOBS[agent] + " • " + subtitle,
                14, Agents.COLORS[agent], true));
        t.addView(Ui.text(this, "● Online", 13, Ui.GREEN, true));
        head.addView(t);
        c.addView(head);
        Ui.space(c, this, 16);
        return c;
    }

    private void setContent(LinearLayout c) {
        scrollView = Ui.scroll(this, c);
        setContentView(scrollView);
        Ui.polishTree(c);
        Ui.enterAnim(c);
    }

    private Button agentBtn(String s) {
        return Ui.button(this, s, Agents.COLORS_DARK[agent], Agents.COLORS[agent]);
    }

    private void speak(String s) { voice.speak(agent, s, null); }

    private void dictate(EditText target) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 21);
            Toast.makeText(this, "Mic permission দিন Boss।", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, "বলুন Boss, শুনছি...", Toast.LENGTH_SHORT).show();
        listener.start(new Voice.Heard() {
            @Override public void onHeard(String text) {
                target.setText(text);
                target.setSelection(text.length());
            }
            @Override public void onError(String msg) {
                Toast.makeText(AgentActivity.this, msg, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void openApp(String pkg, String web) {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) { startActivity(i); return; }
            throw new Exception("not installed");
        } catch (Exception e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(web)));
            } catch (Exception ignored) {
                Toast.makeText(this, "App-টা খোলা গেল না Boss।",
                        Toast.LENGTH_SHORT).show();
            }
        }
    }

    // ---------------- Roki / Bablu (social) ----------------
    private String platformName() {
        return agent == Agents.ROKI ? "Instagram" : "Facebook";
    }

    private String platformPkg() {
        return agent == Agents.ROKI
                ? "com.instagram.android" : "com.facebook.katana";
    }

    private String platformWeb() {
        return agent == Agents.ROKI
                ? "https://www.instagram.com" : "https://www.facebook.com";
    }

    private boolean appInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return getPackageManager().getLaunchIntentForPackage(pkg) != null;
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private LinearLayout.LayoutParams mp(int topDp) {
        return Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, topDp);
    }

    private void showSocial() {
        boolean roki = agent == Agents.ROKI;
        LinearLayout c = base(roki
                ? "Instagram upload + comment + report"
                : "Facebook upload + comment + views report");

        // 1) Connect card — v1.2 real Meta connect first, v1.1 fallback below
        LinearLayout connect = Ui.card(this, Agents.COLORS[agent]);
        connect.addView(Ui.text(this, "🔗 Facebook + Instagram Connect",
                18, Ui.TEXT, true));
        apiStatus = Ui.text(this, MetaApi.statusBn(this), 15, Ui.TEXT, false);
        connect.addView(apiStatus, mp(8));
        Button apiConnect = Ui.primary(this,
                "🔗 Facebook + Instagram Connect করো");
        apiConnect.setTextSize(17);
        apiConnect.setMinHeight(Ui.dp(this, 60));
        apiConnect.setOnClickListener(v -> startActivity(
                new Intent(this, ConnectActivity.class)));
        connect.addView(apiConnect, mp(12));
        connect.addView(Ui.text(this,
                "Connect করা থাকলে " + Agents.NAMES[agent] + " সরাসরি "
                        + platformName() + " পরিচালনা করবে: post/video, "
                        + "comment পড়া, আপনার Approve নিয়ে উত্তর, views "
                        + "report। Connect না থাকলে নিচের পুরনো উপায় "
                        + "(screen দেখে) চলবে Boss।",
                14, Ui.MUTED, false), mp(10));
        connect.addView(Ui.text(this, "— পুরনো উপায় (Connect ছাড়া) —",
                14, Ui.MUTED, true), mp(14));
        connect.addView(Ui.text(this,
                "Boss, এখানে কোনো password লাগবে না। " + platformName()
                        + " app-এ নিজের account-এ login থাকলেই হবে। "
                        + "App-control চালু থাকলে " + Agents.NAMES[agent]
                        + " ওই app-এর screen-এ দেখা comment পড়তে পারবে, "
                        + "আর আপনি Approve করা উত্তরটাই লিখে পাঠাতে পারবে। "
                        + "Approve ছাড়া কিছুই পাঠাবে না।",
                14, Ui.MUTED, false), mp(8));
        connectStatus = Ui.text(this, "", 15, Ui.TEXT, false);
        connect.addView(connectStatus, mp(12));
        Button open = agentBtn(platformName() + " খোলো");
        open.setOnClickListener(v -> openApp(platformPkg(), platformWeb()));
        connect.addView(open, mp(12));
        connect.addView(Ui.text(this,
                "App-control চালু করতে: Settings > Accessibility > "
                        + "Installed apps > Md AI Office > On",
                14, Ui.MUTED, false), mp(12));
        Button a11y = Ui.ghost(this, "♿ App-control চালু করো");
        a11y.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (Exception e) {
                toast("Settings খোলা গেল না Boss।");
            }
        });
        connect.addView(a11y, mp(8));
        Button overlay = Ui.ghost(this, "💬 ভাসমান comment বোতাম (overlay permission)");
        overlay.setOnClickListener(v -> {
            try {
                startActivity(new Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                try {
                    startActivity(new Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
                } catch (Exception ignored) {
                    toast("Overlay settings খোলা গেল না Boss।");
                }
            }
        });
        connect.addView(overlay, mp(8));
        Button micPerm = Ui.ghost(this, "🎙 Mic permission দাও");
        micPerm.setOnClickListener(v -> {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED) {
                toast("Mic permission আগেই দেওয়া আছে Boss ✅");
            } else {
                requestPermissions(
                        new String[]{Manifest.permission.RECORD_AUDIO}, 21);
            }
        });
        connect.addView(micPerm, mp(8));
        c.addView(connect);
        Ui.space(c, this, 14);

        // Pending upload confirmation (filled by refreshPending)
        pendingBox = Ui.column(this);
        c.addView(pendingBox);

        // 2) Upload card
        LinearLayout upload = Ui.card(this, Agents.COLORS[agent]);
        uploadCardView = upload;
        upload.addView(Ui.text(this, "📤 Video upload করা", 18, Ui.TEXT, true));
        upload.addView(Ui.text(this,
                "Video বেছে নিন, caption লিখুন। Connect করা থাকলে "
                        + Agents.NAMES[agent] + " সরাসরি " + platformName()
                        + "-এ publish করবে — আপনার Approve চাপের পরেই। "
                        + "Connect না থাকলে Share দিয়ে পাঠাতে হবে, শেষের "
                        + "Share/Post চাপটা " + platformName()
                        + " app-এ আপনাকেই দিতে হবে Boss।",
                14, Ui.MUTED, false), mp(8));
        Button pickVideo = agentBtn("🎬 Video বেছে নিন");
        pickVideo.setOnClickListener(v -> pickDocument("video/*", 41));
        upload.addView(pickVideo, mp(12));
        uploadStatus = Ui.text(this, "এখনো video নেওয়া হয় নাই Boss।",
                14, Ui.MUTED, false);
        upload.addView(uploadStatus, mp(8));

        topicInput = Ui.field(this, "Video-র বিষয় (topic) — caption-এর জন্য", false);
        LinearLayout topicRow = Ui.row(this);
        topicRow.addView(topicInput, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button topicMic = Ui.ghost(this, "🎙");
        topicMic.setOnClickListener(v -> dictate(topicInput));
        LinearLayout.LayoutParams tmp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tmp.setMargins(Ui.dp(this, 8), 0, 0, 0);
        topicRow.addView(topicMic, tmp);
        upload.addView(topicRow, mp(12));

        captionInput = Ui.field(this, "Caption লিখুন অথবা 🎙 দিয়ে বলুন...", true);
        captionInput.setMinLines(3);
        upload.addView(captionInput, mp(12));
        LinearLayout captionBtns = Ui.row(this);
        Button captionMic = Ui.ghost(this, "🎙 Caption বলুন");
        captionMic.setOnClickListener(v -> dictate(captionInput));
        captionBtns.addView(captionMic, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button aiCaption = Ui.ghost(this, "✨ AI caption লেখো");
        aiCaption.setOnClickListener(v -> makeAiCaption(aiCaption));
        LinearLayout.LayoutParams acp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        acp.setMargins(Ui.dp(this, 8), 0, 0, 0);
        captionBtns.addView(aiCaption, acp);
        upload.addView(captionBtns, mp(8));

        Button pickCover = Ui.ghost(this, "🖼 Cover ছবি বেছে নিন (ইচ্ছা হলে)");
        pickCover.setOnClickListener(v -> pickDocument("image/*", 42));
        upload.addView(pickCover, mp(12));
        coverStatus = Ui.text(this,
                "Cover নিলেও " + platformName()
                        + " share থেকে cover নাও নিতে পারে Boss — "
                        + "ওই app-এ cover বেছে নেওয়াই নিশ্চিত উপায়।",
                13, Ui.MUTED, false);
        upload.addView(coverStatus, mp(8));

        Button direct = Ui.primary(this, agent == Agents.ROKI
                ? "🚀 সরাসরি Instagram Reel publish করো (Approve লাগবে)"
                : "🚀 সরাসরি Facebook Page-এ publish করো (Approve লাগবে)");
        direct.setTextSize(17);
        direct.setMinHeight(Ui.dp(this, 60));
        direct.setOnClickListener(v -> directPublish(direct));
        upload.addView(direct, mp(14));
        if (agent == Agents.ROKI) {
            upload.addView(Ui.text(this,
                    "সৎ কথা Boss: Instagram direct publish পরীক্ষামূলক — "
                            + "প্রথমবার ছোট্ট video দিয়ে test করুন। না হলে "
                            + "নিচের Share উপায়টা আছেই, আমি মিথ্যা "
                            + "\"হয়ে গেছে\" বলব না।",
                    13, Ui.MUTED, false), mp(8));
        }
        publishProgress = Ui.text(this, "", 15, Ui.TEXT, true);
        upload.addView(publishProgress, mp(8));
        Button send = Ui.button(this, "📤 Share দিয়ে " + platformName()
                        + "-এ পাঠাও (পুরনো উপায়)",
                0xFF14532D, Ui.GREEN);
        send.setOnClickListener(v -> sendUpload());
        upload.addView(send, mp(10));
        c.addView(upload);
        Ui.space(c, this, 14);

        // 3) Comments card
        LinearLayout commentsCard = Ui.card(this, Agents.COLORS[agent]);
        commentsCard.addView(Ui.text(this, "💬 মানুষের comment পড়া ও উত্তর",
                18, Ui.TEXT, true));
        commentsCard.addView(Ui.text(this,
                "Connect করা থাকলে " + Agents.NAMES[agent] + " নিজেই "
                        + platformName() + " থেকে post আর comment টেনে "
                        + "আনবে Boss। Connect না থাকলে " + platformName()
                        + "-এ comment খুলে ভাসমান 💬 বোতামে চাপ দিন, "
                        + "অথবা নিচে paste করুন।",
                14, Ui.MUTED, false), mp(8));
        Button apiComments = Ui.primary(this, "🔗 " + platformName()
                + " থেকে post + comment আনো");
        apiComments.setTextSize(17);
        apiComments.setMinHeight(Ui.dp(this, 58));
        apiComments.setOnClickListener(v -> loadApiPosts(apiComments));
        commentsCard.addView(apiComments, mp(12));
        Button reload = agentBtn("🔄 পড়া comment দেখাও");
        reload.setOnClickListener(v -> {
            List<Social.Comment> inbox = Store.commentInbox(this, agent);
            if (inbox.isEmpty()) {
                toast("এখনো কোনো comment পড়া হয় নাই Boss। "
                        + platformName() + "-এ comment খুলে 💬 চাপুন, "
                        + "অথবা নিচে paste করুন।");
                return;
            }
            renderComments(inbox, true);
            speak("Boss, " + inbox.size() + "টা comment পড়েছি।");
        });
        commentsCard.addView(reload, mp(12));

        pasteField = Ui.field(this,
                "অথবা comment গুলো এখানে paste করুন (এক লাইনে একটা)...", true);
        pasteField.setMinLines(4);
        if (roki && prefill != null && !"upload".equals(prefill.trim())) {
            pasteField.setText(prefill);
        }
        commentsCard.addView(pasteField, mp(12));
        Button fromPaste = Ui.ghost(this, "📋 Paste থেকে পড়ো");
        fromPaste.setOnClickListener(v -> {
            List<Social.Comment> parsed =
                    Social.parsePasted(pasteField.getText().toString());
            if (parsed.isEmpty()) {
                toast("আগে comment paste করুন Boss।");
                return;
            }
            renderComments(parsed, true);
            speak("Boss, " + parsed.size() + "টা comment পড়েছি।");
        });
        commentsCard.addView(fromPaste, mp(8));

        repeatedText = Ui.text(this, "", 15, Ui.TEXT, false);
        commentsCard.addView(repeatedText, mp(12));
        Button idea = Ui.ghost(this, "💡 বারবার আসা প্রশ্নটা video idea রাখো");
        idea.setOnClickListener(v -> {
            if (currentRepeated == null || currentRepeated.isEmpty()) {
                toast("বারবার আসা প্রশ্ন এখনো পাই নাই Boss।");
                return;
            }
            Store.saveIdea(this, currentRepeated);
            Store.logDay(this, agent, "idea", currentRepeated, 1);
            toast("Video idea রেখে দিলাম Boss 💡");
            speak("Boss, ওই প্রশ্নটা video idea হিসেবে রেখে দিলাম।");
            refreshReport();
        });
        commentsCard.addView(idea, mp(8));

        commentListBox = Ui.column(this);
        commentsCard.addView(commentListBox, mp(12));

        queueText = Ui.text(this, "", 15, Ui.TEXT, true);
        commentsCard.addView(queueText, mp(12));
        Button stop = Ui.button(this, "⏹ সব reply থামাও", 0xFF7F1D1D, Ui.RED);
        stop.setOnClickListener(v -> {
            Store.clearReplyQueue(this);
            updateQueueText();
            toast("সব reply থামিয়ে দিলাম Boss ⏹");
            speak("ঠিক আছে Boss, সব reply থামিয়ে দিলাম।");
        });
        commentsCard.addView(stop, mp(8));
        commentsCard.addView(Ui.text(this,
                "নিয়ম Boss: একবারে সর্বোচ্চ ১০টা উত্তর, একটা একটা করে "
                        + "যাবে, প্রতিটায় আপনার Approve লাগবে। Spam হবে না।",
                13, Ui.MUTED, false), mp(8));
        c.addView(commentsCard);
        Ui.space(c, this, 14);

        // 4) Views (Bablu) / DM guide (Roki)
        if (roki) {
            c.addView(dmGuideCard());
        } else {
            c.addView(viewsCard());
        }
        Ui.space(c, this, 14);

        // Today mini-report
        LinearLayout report = Ui.card(this, Agents.COLORS[agent]);
        report.addView(Ui.text(this, "🌙 আজকের হিসাব", 18, Ui.TEXT, true));
        reportText = Ui.text(this, "", 15, Ui.TEXT, false);
        report.addView(reportText, mp(10));
        Button speakReport = agentBtn("🔊 দিনের শেষের report শোনাও");
        speakReport.setOnClickListener(v -> {
            refreshReport();
            speak(Social.reportScript(agent, Store.dayStats(this, agent)));
        });
        report.addView(speakReport, mp(12));
        c.addView(report);

        setContent(c);
        refreshConnect();
        refreshPending();
        updateQueueText();
        refreshReport();
        List<Social.Comment> inbox = Store.commentInbox(this, agent);
        if (!inbox.isEmpty()) renderComments(inbox, false);

        if (prefill != null && "upload".equals(prefill.trim())) {
            toast("Boss, upload-এর video-টা বেছে নিন 🎬");
            speak("Boss, upload করার video-টা বেছে নিন।");
            upload.post(() -> {
                if (scrollView != null) {
                    scrollView.smoothScrollTo(0, upload.getTop());
                }
                pickVideo.requestFocus();
            });
        }
    }

    private void pickDocument(String type, int req) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType(type);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, req);
        } catch (Exception e) {
            toast("File বেছে নেওয়ার screen খোলা গেল না Boss।");
        }
    }

    // ---------------- v1.2 Meta API actions (Approve-gated) ----------------
    private String currentCaption() {
        String caption = captionInput.getText().toString().trim();
        if (caption.isEmpty()) {
            caption = Social.captionTemplate(
                    topicInput.getText().toString().trim(), agent);
        }
        caption = Social.ensureHashtags(caption, agent);
        captionInput.setText(caption);
        return caption;
    }

    private void directPublish(Button btn) {
        String caption = currentCaption();
        String block = Meta.publishBlockReason(true, uploadVideoUri != null,
                caption, Store.metaConnected(this)
                        && (agent == Agents.BABLU
                                || !Store.metaIgId(this).isEmpty()));
        if (!block.isEmpty()) {
            toast(block);
            if (!Store.metaConnected(this)) {
                startActivity(new Intent(this, ConnectActivity.class));
            }
            return;
        }
        new AlertDialog.Builder(this, R.style.OfficeDialog)
                .setTitle("Approve করছেন Boss?")
                .setMessage(Agents.NAMES[agent] + " এই video-টা সরাসরি "
                        + platformName() + "-এ publish করবে।\n\nCaption: "
                        + caption)
                .setPositiveButton("✅ হ্যাঁ, Approve — publish করো", (d, w) -> {
                    String gate = Meta.publishBlockReason(true,
                            uploadVideoUri != null, caption, true);
                    if (!gate.isEmpty()) { toast(gate); return; }
                    btn.setEnabled(false);
                    publishProgress.setText("⏳ Publish শুরু হচ্ছে Boss...");
                    MetaApi.ProgressCb cb = new MetaApi.ProgressCb() {
                        @Override public void onProgress(int pct, String note) {
                            main.post(() -> publishProgress.setText(
                                    (pct >= 0 ? pct + "% — " : "") + note));
                        }
                        @Override public void onOk(String id) {
                            main.post(() -> {
                                btn.setEnabled(true);
                                publishProgress.setText("✅ Publish হয়ে "
                                        + "গেছে Boss! " + platformName()
                                        + "-এ গিয়ে দেখে নিন।");
                                toast("Publish হয়ে গেছে Boss 🎉");
                                speak("Boss, " + platformName()
                                        + "-এ publish হয়ে গেছে!");
                                refreshReport();
                            });
                        }
                        @Override public void onError(String msg) {
                            main.post(() -> {
                                btn.setEnabled(true);
                                publishProgress.setText("❌ " + msg);
                                toast(msg);
                            });
                        }
                    };
                    if (agent == Agents.ROKI) {
                        MetaApi.igPublishReel(this, uploadVideoUri, caption, cb);
                    } else {
                        MetaApi.fbPublishVideo(this, uploadVideoUri, caption, cb);
                    }
                })
                .setNegativeButton("না, থাক", null)
                .show();
    }

    private void loadApiPosts(Button btn) {
        if (!Store.metaConnected(this)) {
            toast("আগে Facebook + Instagram Connect করুন Boss 🔗");
            startActivity(new Intent(this, ConnectActivity.class));
            return;
        }
        btn.setEnabled(false);
        btn.setText("⏳ " + platformName() + " থেকে আনছি Boss...");
        MetaApi.Cb<List<Meta.PostInfo>> cb = new MetaApi.Cb<List<Meta.PostInfo>>() {
            @Override public void onOk(List<Meta.PostInfo> posts) {
                main.post(() -> {
                    btn.setEnabled(true);
                    btn.setText("🔗 " + platformName()
                            + " থেকে post + comment আনো");
                    if (posts.isEmpty()) {
                        toast(platformName() + "-এ কোনো post পেলাম না Boss।");
                        return;
                    }
                    String[] labels = new String[posts.size()];
                    for (int i = 0; i < posts.size(); i++) {
                        Meta.PostInfo p = posts.get(i);
                        labels[i] = p.label()
                                + (p.views >= 0 ? "\n👁 " + p.views : "")
                                + (p.comments >= 0
                                        ? "  💬 " + p.comments : "")
                                + (p.likes >= 0 ? "  ❤️ " + p.likes : "");
                    }
                    new AlertDialog.Builder(AgentActivity.this,
                            R.style.OfficeDialog)
                            .setTitle("কোন post-এর comment পড়ব Boss?")
                            .setItems(labels, (d, which) ->
                                    loadApiComments(posts.get(which)))
                            .setNegativeButton("থাক", null)
                            .show();
                    // also cache views from real insights
                    long total = Meta.sumViews(posts);
                    if (total >= 0) {
                        if (agent == Agents.BABLU) {
                            Store.saveMetaBabluViewsIfChanged(
                                    AgentActivity.this, total);
                        } else {
                            Store.saveMetaIgViews(AgentActivity.this, total);
                        }
                    }
                    refreshReport();
                });
            }
            @Override public void onError(String msg) {
                main.post(() -> {
                    btn.setEnabled(true);
                    btn.setText("🔗 " + platformName()
                            + " থেকে post + comment আনো");
                    toast(msg);
                });
            }
        };
        if (agent == Agents.ROKI) MetaApi.igMedia(this, cb);
        else MetaApi.fbPosts(this, cb);
    }

    private void loadApiComments(Meta.PostInfo post) {
        toast("Comment আনছি Boss...");
        MetaApi.Cb<List<Meta.ApiComment>> cb =
                new MetaApi.Cb<List<Meta.ApiComment>>() {
            @Override public void onOk(List<Meta.ApiComment> comments) {
                main.post(() -> {
                    if (comments.isEmpty()) {
                        toast("এই post-এ এখনো comment নাই Boss।");
                        return;
                    }
                    renderApiComments(comments);
                    speak("Boss, " + platformName() + " থেকে "
                            + comments.size() + "টা comment পড়েছি। "
                            + "উত্তর সাজানো আছে, আপনার Approve লাগবে।");
                });
            }
            @Override public void onError(String msg) {
                main.post(() -> toast(msg));
            }
        };
        if (agent == Agents.ROKI) MetaApi.igComments(this, post.id, cb);
        else MetaApi.fbComments(this, post.id, cb);
    }

    private void renderApiComments(List<Meta.ApiComment> apiComments) {
        List<Social.Comment> social = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        for (Meta.ApiComment c : apiComments) {
            social.add(c.toSocial());
            texts.add(c.text);
        }
        Store.saveCommentInbox(this, agent, social);
        Store.logDay(this, agent, "comments_read", platformName() + " api",
                apiComments.size());
        List<Agents.Repeated> repeated = Agents.repeatedQuestions(texts);
        String topQ = repeated.isEmpty() ? "" : repeated.get(0).sample;
        int topC = repeated.isEmpty() ? 0 : repeated.get(0).count;
        currentRepeated = topQ;
        if (agent == Agents.ROKI) {
            Store.saveRoki(this, apiComments.size(), topQ, topC);
        } else {
            Store.saveBabluComments(this, apiComments.size(), topQ, topC);
        }
        if (repeatedText != null) {
            if (repeated.isEmpty()) {
                repeatedText.setText("মোট " + apiComments.size()
                        + "টা আসল comment পড়লাম Boss। "
                        + "বারবার আসা প্রশ্ন পাই নাই।");
            } else {
                StringBuilder sb = new StringBuilder();
                sb.append("মোট ").append(apiComments.size())
                        .append("টা আসল comment পড়লাম Boss।")
                        .append("\n\n❓ বারবার আসা প্রশ্ন:");
                for (Agents.Repeated r : repeated) {
                    sb.append("\n• \"").append(r.sample)
                            .append("\" — ").append(r.count).append(" বার");
                }
                sb.append("\n\nওটা নিয়ে video বানালে সবাই উত্তর পেয়ে যাবে Boss।");
                repeatedText.setText(sb.toString());
            }
        }
        if (commentListBox == null) return;
        commentListBox.removeAllViews();
        for (Meta.ApiComment c : apiComments) {
            commentListBox.addView(apiCommentCard(c));
            Ui.space(commentListBox, this, 12);
        }
        Ui.polishTree(commentListBox);
        refreshReport();
    }

    private LinearLayout apiCommentCard(Meta.ApiComment api) {
        Social.Comment cm = api.toSocial();
        LinearLayout card = Ui.card(this, Ui.BORDER);
        card.addView(Ui.text(this,
                cm.author.isEmpty() ? "👤 নাম জানা নাই" : "👤 " + cm.author,
                15, Agents.COLORS[agent], true));
        card.addView(Ui.text(this, cm.displayText(), 16, Ui.TEXT, false),
                mp(6));
        if (cm.abusive) {
            card.addView(Ui.text(this,
                    "⚠ খারাপ কথা — শান্ত উত্তর সাজানো আছে। "
                            + "চাইলে Skip-ও করতে পারেন Boss।",
                    13, 0xFFFCA5A5, true), mp(8));
        }
        if (cm.personal) {
            card.addView(Ui.text(this, "🔒 নম্বর/link লুকানো হয়েছে",
                    13, Ui.MUTED, true), mp(8));
        }
        EditText reply = Ui.field(this, "উত্তরটা এখানে বদলাতে পারেন...", true);
        reply.setMinLines(2);
        reply.setText(Social.draftReply(cm, agent));
        card.addView(reply, mp(10));
        TextView status = Ui.text(this, "", 14, Ui.GREEN, true);
        LinearLayout row1 = Ui.row(this);
        Button ai = Ui.ghost(this, "✨ AI উত্তর");
        ai.setOnClickListener(v -> {
            ai.setEnabled(false);
            ai.setText("✨ লিখছি...");
            Gemini.text(this, Social.replyPrompt(cm, agent), text ->
                    main.post(() -> {
                        ai.setEnabled(true);
                        ai.setText("✨ AI উত্তর");
                        String clean = Social.sanitizeReply(text);
                        if (!clean.isEmpty() && Social.replySafe(clean)) {
                            reply.setText(clean);
                            toast("AI উত্তর ready Boss ✨");
                        } else {
                            toast("Gemini পেলাম না Boss, সাজানো উত্তরটাই রাখলাম।");
                        }
                    }));
        });
        row1.addView(ai, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button skip = Ui.ghost(this, "Skip");
        row1.addView(skip, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row1, mp(8));
        Button approve = Ui.button(this, "✅ Approve — সরাসরি পাঠাও",
                0xFF14532D, Ui.GREEN);
        approve.setOnClickListener(v -> {
            String text = Social.sanitizeReply(reply.getText().toString());
            Meta.SendGate gate = new Meta.SendGate(
                    Store.metaLastReplyAt(this), apiSentThisSitting);
            String block = gate.blockReason(true, text,
                    System.currentTimeMillis());
            if (!block.isEmpty()) { toast(block); return; }
            approve.setEnabled(false);
            status.setText("⏳ পাঠাচ্ছি Boss...");
            MetaApi.Cb<String> cb = new MetaApi.Cb<String>() {
                @Override public void onOk(String note) {
                    apiSentThisSitting++;
                    main.post(() -> {
                        skip.setEnabled(false);
                        ai.setEnabled(false);
                        reply.setEnabled(false);
                        status.setText(note);
                        refreshReport();
                    });
                }
                @Override public void onError(String msg) {
                    main.post(() -> {
                        approve.setEnabled(true);
                        status.setText("❌ " + msg);
                        status.setTextColor(0xFFFCA5A5);
                        toast(msg);
                    });
                }
            };
            if (agent == Agents.ROKI) {
                MetaApi.igReply(this, api.id, text, cb);
            } else {
                MetaApi.fbReply(this, api.id, text, cb);
            }
        });
        skip.setOnClickListener(v -> {
            approve.setEnabled(false);
            skip.setEnabled(false);
            ai.setEnabled(false);
            reply.setEnabled(false);
            status.setText("⏭ Skip করা হয়েছে Boss।");
            status.setTextColor(Ui.MUTED);
        });
        card.addView(approve, mp(8));
        card.addView(status, mp(8));
        return card;
    }

    private void refreshConnect() {
        if (apiStatus != null) apiStatus.setText(MetaApi.statusBn(this));
        if (connectStatus == null) return;
        boolean installed = appInstalled(platformPkg());
        boolean control = false;
        try { control = CommentService.isEnabled(this); }
        catch (Exception ignored) {}
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        boolean overlay = false;
        try { overlay = Settings.canDrawOverlays(this); }
        catch (Exception ignored) {}
        connectStatus.setText(
                (installed ? "✅ " : "❌ ") + platformName() + " app: "
                        + (installed ? "আছে" : "নাই — আগে install করুন Boss")
                        + "\n" + (control ? "✅ " : "❌ ")
                        + "App-control (Accessibility): "
                        + (control ? "চালু" : "বন্ধ — চালু না করলে comment "
                                + "পড়া/উত্তর পাঠানো যাবে না")
                        + "\n" + (overlay ? "✅ " : "⚪ ")
                        + "ভাসমান 💬 বোতাম: "
                        + (overlay ? "চালু" : "বন্ধ (ইচ্ছা হলে চালু করুন)")
                        + "\n" + (mic ? "✅ " : "❌ ") + "Mic permission: "
                        + (mic ? "দেওয়া আছে" : "দেওয়া নাই"));
    }

    private void refreshPending() {
        if (pendingBox == null) return;
        pendingBox.removeAllViews();
        int pendingAgent = Store.pendingUploadAgent(this);
        if (pendingAgent < 0) return;
        if (pendingAgent != agent) {
            if (pendingAgent < Agents.NAMES.length) {
                LinearLayout note = Ui.card(this, Ui.BORDER);
                note.addView(Ui.text(this,
                        "⏳ " + Agents.NAMES[pendingAgent]
                                + "-এর একটা upload বাকি আছে Boss — "
                                + "ওর screen-এ গিয়ে নিশ্চিত করুন।",
                        14, Ui.MUTED, false));
                pendingBox.addView(note);
                Ui.space(pendingBox, this, 14);
                Ui.polishTree(pendingBox);
            }
            return;
        }
        String caption = Store.pendingUploadCaption(this);
        LinearLayout card = Ui.card(this, Ui.GREEN);
        card.addView(Ui.text(this, "⏳ Upload-টা হয়ে গেছে Boss?",
                18, Ui.TEXT, true));
        card.addView(Ui.text(this,
                platformName() + "-এ Share/Post চাপ দিয়ে থাকলে "
                        + "\"হয়ে গেছে\" চাপুন। না হয়ে থাকলে \"হয় নাই\" চাপুন — "
                        + "আমি নিজে থেকে upload হয়েছে বলব না।"
                        + (caption == null || caption.trim().isEmpty() ? ""
                                : "\n\nCaption ছিল: " + caption.trim()),
                14, Ui.MUTED, false), mp(8));
        LinearLayout row = Ui.row(this);
        Button done = Ui.button(this, "হয়ে গেছে ✅", 0xFF14532D, Ui.GREEN);
        done.setOnClickListener(v -> {
            Store.logDay(this, agent, "upload_done",
                    caption == null ? "" : caption, 1);
            Store.addHistory(this, "upload", agent,
                    platformName() + " upload", "",
                    caption == null ? "" : caption);
            Store.clearPendingUpload(this);
            refreshPending();
            refreshReport();
            toast("Upload হিসাব রাখলাম Boss ✅");
            speak("বাহ Boss, " + platformName()
                    + "-এ upload হয়ে গেছে, হিসাব রাখলাম!");
        });
        row.addView(done, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button notDone = Ui.ghost(this, "হয় নাই");
        notDone.setOnClickListener(v -> {
            Store.clearPendingUpload(this);
            refreshPending();
            refreshReport();
            toast("ঠিক আছে Boss, আবার চেষ্টা করা যাবে।");
            speak("ঠিক আছে Boss, upload-টা হয় নাই বলে রাখলাম। "
                    + "আবার পাঠাতে চাইলে বলুন।");
        });
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        np.setMargins(Ui.dp(this, 8), 0, 0, 0);
        row.addView(notDone, np);
        card.addView(row, mp(12));
        pendingBox.addView(card);
        Ui.space(pendingBox, this, 14);
        Ui.polishTree(pendingBox);
    }

    private void makeAiCaption(Button btn) {
        String topic = topicInput.getText().toString().trim();
        btn.setEnabled(false);
        btn.setText("✨ লিখছি Boss...");
        Gemini.text(this, Social.captionPrompt(topic, agent), text ->
                main.post(() -> {
                    btn.setEnabled(true);
                    btn.setText("✨ AI caption লেখো");
                    if (text != null && !text.trim().isEmpty()) {
                        captionInput.setText(
                                Social.ensureHashtags(text.trim(), agent));
                        toast("AI caption ready Boss ✨ দেখে নিন।");
                    } else {
                        captionInput.setText(
                                Social.captionTemplate(topic, agent));
                        toast("Gemini পেলাম না Boss, তৈরি caption দিলাম। "
                                + "Settings-এ Gemini key দিলে AI লিখবে।");
                    }
                }));
    }

    private void sendUpload() {
        if (uploadVideoUri == null) {
            toast("আগে video বেছে নিন Boss 🎬");
            return;
        }
        String caption = captionInput.getText().toString().trim();
        if (caption.isEmpty()) {
            caption = Social.captionTemplate(
                    topicInput.getText().toString().trim(), agent);
            captionInput.setText(caption);
        } else {
            caption = Social.ensureHashtags(caption, agent);
            captionInput.setText(caption);
        }
        Intent i = new Intent(Intent.ACTION_SEND);
        String type = null;
        try { type = getContentResolver().getType(uploadVideoUri); }
        catch (Exception ignored) {}
        i.setType(type != null && type.startsWith("video/")
                ? type : "video/*");
        i.putExtra(Intent.EXTRA_STREAM, uploadVideoUri);
        i.putExtra(Intent.EXTRA_TEXT, caption);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            i.setClipData(ClipData.newUri(getContentResolver(),
                    "video", uploadVideoUri));
        } catch (Exception ignored) {}
        boolean started = false;
        if (appInstalled(platformPkg())) {
            i.setPackage(platformPkg());
            try {
                startActivity(i);
                started = true;
            } catch (Exception e) {
                i.setPackage(null);
            }
        }
        if (!started) {
            try {
                startActivity(Intent.createChooser(i,
                        platformName() + "-এ video পাঠাও"));
                started = true;
            } catch (Exception e) {
                toast(platformName() + " খোলা গেল না Boss।");
                return;
            }
        }
        Store.savePendingUpload(this, agent, caption,
                uploadVideoUri.toString());
        Store.logDay(this, agent, "upload_started", caption, 1);
        refreshPending();
        refreshReport();
        toast(platformName() + "-এ শেষের Share/Post চাপটা দিন Boss। "
                + "হয়ে গেলে এখানে ফিরে \"হয়ে গেছে\" চাপুন।");
        speak("Boss, video " + platformName()
                + "-এ পাঠিয়ে দিলাম। শেষের Share চাপটা আপনিই দিন।");
    }

    private void renderComments(List<Social.Comment> comments, boolean logIt) {
        Store.saveCommentInbox(this, agent, comments);
        if (logIt) {
            Store.logDay(this, agent, "comments_read", platformName(),
                    comments.size());
        }
        List<String> texts = new ArrayList<>();
        for (Social.Comment cm : comments) texts.add(cm.text);
        List<Agents.Repeated> repeated = Agents.repeatedQuestions(texts);
        String topQ = repeated.isEmpty() ? "" : repeated.get(0).sample;
        int topC = repeated.isEmpty() ? 0 : repeated.get(0).count;
        currentRepeated = topQ;
        if (agent == Agents.ROKI) {
            Store.saveRoki(this, comments.size(), topQ, topC);
        } else {
            Store.saveBabluComments(this, comments.size(), topQ, topC);
        }
        if (repeatedText != null) {
            if (comments.isEmpty()) {
                repeatedText.setText("কোনো comment পাই নাই Boss।");
            } else if (repeated.isEmpty()) {
                repeatedText.setText("মোট " + comments.size()
                        + "টা comment পড়লাম Boss। "
                        + "বারবার আসা প্রশ্ন পাই নাই।");
            } else {
                StringBuilder sb = new StringBuilder();
                sb.append("মোট ").append(comments.size())
                        .append("টা comment পড়লাম Boss।\n\n❓ বারবার আসা প্রশ্ন:");
                for (Agents.Repeated r : repeated) {
                    sb.append("\n• \"").append(r.sample)
                            .append("\" — ").append(r.count).append(" বার");
                }
                sb.append("\n\nওটা নিয়ে video বানালে সবাই উত্তর পেয়ে যাবে Boss।");
                repeatedText.setText(sb.toString());
            }
        }
        if (commentListBox == null) return;
        commentListBox.removeAllViews();
        for (Social.Comment cm : comments) {
            commentListBox.addView(commentCard(cm));
            Ui.space(commentListBox, this, 12);
        }
        Ui.polishTree(commentListBox);
        refreshReport();
    }

    private LinearLayout commentCard(Social.Comment cm) {
        LinearLayout card = Ui.card(this, Ui.BORDER);
        card.addView(Ui.text(this,
                cm.author == null || cm.author.isEmpty()
                        ? "👤 নাম জানা নাই" : "👤 " + cm.author,
                15, Agents.COLORS[agent], true));
        card.addView(Ui.text(this, cm.displayText(), 16, Ui.TEXT, false),
                mp(6));
        if (cm.abusive) {
            card.addView(Ui.text(this,
                    "⚠ খারাপ কথা — শান্ত উত্তর সাজানো আছে। "
                            + "চাইলে Skip-ও করতে পারেন Boss।",
                    13, 0xFFFCA5A5, true), mp(8));
        }
        if (cm.personal) {
            card.addView(Ui.text(this, "🔒 নম্বর/link লুকানো হয়েছে",
                    13, Ui.MUTED, true), mp(8));
        }
        EditText reply = Ui.field(this, "উত্তরটা এখানে বদলাতে পারেন...", true);
        reply.setMinLines(2);
        reply.setText(Social.draftReply(cm, agent));
        card.addView(reply, mp(10));
        TextView status = Ui.text(this, "", 14, Ui.GREEN, true);
        LinearLayout row1 = Ui.row(this);
        Button ai = Ui.ghost(this, "✨ AI উত্তর");
        ai.setOnClickListener(v -> {
            ai.setEnabled(false);
            ai.setText("✨ লিখছি...");
            Gemini.text(this, Social.replyPrompt(cm, agent), text ->
                    main.post(() -> {
                        ai.setEnabled(true);
                        ai.setText("✨ AI উত্তর");
                        String clean = Social.sanitizeReply(text);
                        if (!clean.isEmpty() && Social.replySafe(clean)) {
                            reply.setText(clean);
                            toast("AI উত্তর ready Boss ✨");
                        } else {
                            toast("Gemini পেলাম না Boss, সাজানো উত্তরটাই রাখলাম।");
                        }
                    }));
        });
        row1.addView(ai, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button skip = Ui.ghost(this, "Skip");
        row1.addView(skip, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row1, mp(8));
        Button approve = Ui.button(this, "✅ Approve — পাঠাও",
                0xFF14532D, Ui.GREEN);
        approve.setOnClickListener(v -> {
            String text = reply.getText().toString().trim();
            if (!Social.replySafe(text)) {
                toast("এই উত্তরটা পাঠানো যাবে না Boss — link, নম্বর "
                        + "বা খারাপ কথা আছে। বদলে দিন।");
                return;
            }
            boolean control = false;
            try { control = CommentService.isEnabled(this); }
            catch (Exception ignored) {}
            if (control) {
                if (Store.replyQueueSize(this) >= Social.MAX_REPLY_BATCH) {
                    toast("Boss, একবারে সর্বোচ্চ ১০টা উত্তর। "
                            + "আগেরগুলো যাক, তারপর আবার Approve করুন।");
                    return;
                }
                Store.queueApprovedReply(this, agent, text);
                approve.setEnabled(false);
                skip.setEnabled(false);
                ai.setEnabled(false);
                reply.setEnabled(false);
                status.setText("✅ Approve হয়েছে। " + platformName()
                        + "-এর comment screen খুলুন Boss — "
                        + Agents.NAMES[agent]
                        + " উত্তরটা লিখে পাঠিয়ে দেবে।");
                updateQueueText();
                toast("Approve হয়েছে Boss ✅ " + platformName()
                        + "-এর comment screen খুলুন।");
            } else {
                ClipboardManager cmgr = (ClipboardManager)
                        getSystemService(CLIPBOARD_SERVICE);
                if (cmgr != null) {
                    cmgr.setPrimaryClip(
                            ClipData.newPlainText("reply", text));
                }
                approve.setEnabled(false);
                status.setText("📋 App-control বন্ধ, তাই উত্তরটা copy "
                        + "করে দিলাম। " + platformName()
                        + "-এ paste করে পাঠান Boss।");
                toast("উত্তর copy হয়েছে Boss, " + platformName()
                        + "-এ paste করুন।");
                openApp(platformPkg(), platformWeb());
            }
        });
        skip.setOnClickListener(v -> {
            approve.setEnabled(false);
            skip.setEnabled(false);
            ai.setEnabled(false);
            reply.setEnabled(false);
            status.setText("⏭ Skip করা হয়েছে Boss।");
            status.setTextColor(Ui.MUTED);
        });
        card.addView(approve, mp(8));
        card.addView(status, mp(8));
        return card;
    }

    private void updateQueueText() {
        if (queueText == null) return;
        int n = Store.replyQueueSize(this);
        queueText.setText(n == 0
                ? "পাঠানোর অপেক্ষায় কোনো উত্তর নাই Boss।"
                : "⏳ পাঠানোর অপেক্ষায় " + n + "টা Approve করা উত্তর। "
                        + platformName() + "-এর comment screen খুললেই "
                        + "একটা একটা করে যাবে।");
    }

    private void refreshReport() {
        if (reportText == null) return;
        Social.DayStats s = Store.dayStats(this, agent);
        StringBuilder sb = new StringBuilder();
        sb.append("📤 Upload হয়েছে: ").append(s.uploadsDone)
                .append("টা (শুরু হয়েছিল ").append(s.uploadsStarted)
                .append("টা)\n");
        sb.append("💬 Comment পড়েছি: ").append(s.commentsRead).append("টা\n");
        sb.append("✉️ উত্তর পাঠানো হয়েছে: ").append(s.repliesSent)
                .append("টা");
        if (agent == Agents.BABLU && s.views >= 0) {
            sb.append("\n👁 Views: ").append(s.views);
            if (s.viewsPrev > 0) sb.append(" (আগে ").append(s.viewsPrev)
                    .append(")");
            if (s.viewsDown()) sb.append(" — কমেছে ⚠");
        }
        if (s.repeated != null && !s.repeated.isEmpty()) {
            sb.append("\n❓ বারবার আসা প্রশ্ন: \"").append(s.repeated)
                    .append("\"");
            if (s.repeatedCount > 0) sb.append(" — ")
                    .append(s.repeatedCount).append(" বার");
        }
        sb.append("\n\nদিনের শেষের meeting-এ পুরো report দেব Boss।");
        reportText.setText(sb.toString());
    }

    private LinearLayout dmGuideCard() {
        LinearLayout dm = Ui.card(this, Agents.COLORS[agent]);
        dm.addView(Ui.text(this, "✉️ DM Guide", 18, Ui.TEXT, true));
        dm.addView(Ui.text(this,
                "Guide-এর লেখা তৈরি করে রাখুন। আপনি Approve চাপলেই "
                        + "লেখাটা copy হয়ে Instagram খুলবে — নিজে নিজে "
                        + "DM পাঠাব না Boss, তাহলে account-এ spam ধরা খেতে পারে।\n"
                        + "সৎ কথা: Connect করলেও Meta-র নিয়মে কেউ আগে "
                        + "message না করলে DM পাঠানো যায় না, আর message "
                        + "করলেও অল্প সময়ের মধ্যে উত্তর দিতে হয়। তাই "
                        + "guide DM-এর জন্য এই copy উপায়টাই নিরাপদ Boss।",
                14, Ui.MUTED, false), mp(8));
        EditText guide = Ui.field(this, "DM-এ যা পাঠাবেন...", true);
        guide.setText(Store.guide(this));
        dm.addView(guide, mp(12));
        Button approve = Ui.button(this, "✅ Approve — Instagram খোলো",
                0xFF14532D, Ui.GREEN);
        approve.setOnClickListener(v -> {
            String g = guide.getText().toString().trim();
            if (g.isEmpty()) return;
            new AlertDialog.Builder(this, R.style.OfficeDialog)
                    .setTitle("Approve করছেন Boss?")
                    .setMessage("লেখাটা copy করে Instagram খুলব। "
                            + "DM-টা আপনাকেই paste করে পাঠাতে হবে।")
                    .setPositiveButton("হ্যাঁ, Approve", (d, w) -> {
                        Store.saveGuide(this, g);
                        ClipboardManager cm = (ClipboardManager)
                                getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(
                                    ClipData.newPlainText("guide", g));
                        }
                        Store.addHistory(this, "report", agent,
                                "DM guide approve করা", "", "");
                        toast("Copy হয়ে গেছে Boss, Instagram-এ paste করুন।");
                        openApp("com.instagram.android",
                                "https://www.instagram.com");
                    })
                    .setNegativeButton("না", null).show();
        });
        dm.addView(approve, mp(12));
        return dm;
    }

    private LinearLayout viewsCard() {
        LinearLayout card = Ui.card(this, Agents.COLORS[agent]);
        card.addView(Ui.text(this, "👁 Facebook views কত Boss?",
                18, Ui.TEXT, true));
        card.addView(Ui.text(this,
                "Connect করা থাকলে আমি নিজেই Facebook থেকে আসল views "
                        + "টেনে আনব Boss, কমলে লাল সাবধানও দেব। Connect না "
                        + "থাকলে views-এর সংখ্যাটা লিখুন বা paste করুন।",
                14, Ui.MUTED, false), mp(8));
        TextView apiViews = Ui.text(this, "", 16, Ui.TEXT, false);
        Button fetchViews = Ui.primary(this,
                "🔗 Facebook থেকে আসল views আনো");
        fetchViews.setOnClickListener(v -> {
            if (!Store.metaConnected(this)) {
                toast("আগে Facebook + Instagram Connect করুন Boss 🔗");
                startActivity(new Intent(this, ConnectActivity.class));
                return;
            }
            fetchViews.setEnabled(false);
            apiViews.setText("⏳ Bablu views টানছে Boss...");
            MetaApi.refreshReports(this, new MetaApi.Cb<String>() {
                @Override public void onOk(String note) {
                    main.post(() -> {
                        fetchViews.setEnabled(true);
                        String fb = Store.metaFbReport(
                                AgentActivity.this);
                        apiViews.setText(fb.isEmpty() ? note : fb);
                        long v = Store.babluViews(AgentActivity.this);
                        long prev = Store.babluPrevViews(AgentActivity.this);
                        String alert = Meta.viewsAlertBn(v, prev, "Facebook");
                        if (!alert.isEmpty()) {
                            apiViews.setText(fb + "\n" + alert);
                            apiViews.setTextColor(0xFFFCA5A5);
                            speak(alert);
                        } else if (v >= 0) {
                            speak("Boss, Facebook views এখন " + v + "।");
                        }
                        refreshReport();
                    });
                }
                @Override public void onError(String msg) {
                    main.post(() -> {
                        fetchViews.setEnabled(true);
                        apiViews.setText(msg);
                    });
                }
            });
        });
        card.addView(fetchViews, mp(12));
        card.addView(apiViews, mp(10));
        long cur = Store.babluViews(this), prev = Store.babluPrevViews(this);
        if (cur >= 0) {
            card.addView(Ui.text(this, "এখনকার হিসাব: " + cur
                            + (prev > 0 ? "  •  আগের: " + prev : ""),
                    16, Ui.TEXT, true), mp(10));
        }
        EditText input = Ui.field(this, "যেমন: 12500 অথবা 12.5K views", false);
        if (prefill != null && !"upload".equals(prefill.trim())) {
            input.setText(prefill);
        }
        card.addView(input, mp(12));
        TextView result = Ui.text(this, "", 16, Ui.TEXT, false);
        Button analyze = agentBtn("📊 Report দাও");
        analyze.setOnClickListener(v -> {
            long n = Agents.extractNumber(input.getText().toString());
            if (n < 0) {
                toast("সংখ্যাটা বুঝলাম না Boss, আবার লিখুন।");
                return;
            }
            long previous = Store.saveBabluViews(this, n);
            Agents.ViewsReport vr = new Agents.ViewsReport(n, previous);
            result.setText((vr.down ? "⚠ Views Down!\n" : "✅ ")
                    + vr.spokenBn()
                    + (vr.down
                            ? "\nBoss, post করার সময়টা বদলে দেখতে পারেন।" : ""));
            result.setTextColor(vr.down ? 0xFFFCA5A5 : Ui.TEXT);
            Store.addHistory(this, "report", agent, "Facebook views report",
                    "", n + " views" + (vr.down ? " (কমেছে)" : ""));
            refreshReport();
            speak(vr.spokenBn());
        });
        card.addView(analyze, mp(12));
        card.addView(result, mp(12));
        return card;
    }

    // ---------------- Tuktuk ----------------
    private void showTuktuk() {
        LinearLayout c = base("Thumbnail বানানো");
        LinearLayout card = Ui.card(this, Agents.COLORS[agent]);
        card.addView(Ui.text(this, "🖼 Thumbnail-এর topic বলুন Boss",
                18, Ui.TEXT, true));
        EditText topic = Ui.field(this, "যেমন: টাকার গোপন রহস্য", false);
        if (prefill != null && !prefill.trim().isEmpty()) topic.setText(prefill);
        LinearLayout row = Ui.row(this);
        row.addView(topic, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button mic = Ui.ghost(this, "🎙");
        mic.setOnClickListener(v -> dictate(topic));
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        mp.setMargins(Ui.dp(this, 8), 0, 0, 0);
        row.addView(mic, mp);
        card.addView(row, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        TextView status = Ui.text(this, "", 14, Ui.MUTED, false);
        LinearLayout optionsBox = Ui.column(this);
        Button gen = agentBtn("✨ ৩টা Thumbnail বানাও");
        gen.setOnClickListener(v -> {
            thumbTopic = topic.getText().toString().trim();
            if (thumbTopic.isEmpty()) {
                Toast.makeText(this, "Topic-টা বলুন Boss।",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            status.setText("Tuktuk বানাচ্ছে Boss...");
            speak("Boss, thumbnail বানাচ্ছি!");
            // Gemini image background if key works, else drawn cards.
            Gemini.generateImage(this,
                    "YouTube thumbnail background, dramatic, colorful, "
                            + "no text, topic: " + thumbTopic,
                    bmp -> main.post(() -> {
                        thumbBg = bmp;
                        renderThumbs(optionsBox, status);
                    }));
        });
        card.addView(gen, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        card.addView(status, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        c.addView(card);
        Ui.space(c, this, 14);
        c.addView(optionsBox);
        if (prefill != null && !prefill.trim().isEmpty()) {
            main.postDelayed(gen::performClick, 500);
        }
        setContent(c);
    }

    private void renderThumbs(LinearLayout box, TextView status) {
        box.removeAllViews();
        for (int i = 0; i < 3; i++) {
            thumbs[i] = Thumb.draw(thumbTopic, i, i == 0 ? thumbBg : null,
                    biggerText, redTheme);
        }
        status.setText(thumbBg != null
                ? "Boss, ৩টা ready! প্রথমটায় AI ছবি আছে। পছন্দেরটায় চাপ দিন।"
                : "Boss, ৩টা ready! পছন্দেরটায় চাপ দিন। "
                + "(Gemini key দিলে AI ছবিও আসবে)");
        speak("Boss, thumbnail ready! কোনটা নেবেন?");
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout card = Ui.card(this,
                    idx == selectedThumb ? Ui.GREEN : Ui.BORDER);
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(thumbs[i]);
            iv.setAdjustViewBounds(true);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            card.addView(iv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            card.addView(Ui.text(this, "Option " + (i + 1)
                            + (idx == selectedThumb ? "  ✓ Selected" : ""),
                    15, idx == selectedThumb ? Ui.GREEN : Ui.MUTED, true),
                    Ui.lp(this, ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 8));
            card.setClickable(true);
            card.setOnClickListener(v -> {
                selectedThumb = idx;
                renderThumbs(box, status);
            });
            box.addView(card, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0));
            Ui.space(box, this, 12);
        }
        LinearLayout btns = Ui.row(this);
        Button save = Ui.button(this, "⬇ Save করো", 0xFF14532D, Ui.GREEN);
        save.setOnClickListener(v -> {
            Uri uri = Thumb.save(this, thumbs[selectedThumb], thumbTopic);
            if (uri != null) {
                Store.addHistory(this, "thumbnail", agent,
                        "Thumbnail: " + thumbTopic, uri.toString(),
                        "Option " + (selectedThumb + 1));
                Toast.makeText(this, "Save হয়ে গেছে Boss! Pictures/MdAIOffice-এ আছে।",
                        Toast.LENGTH_LONG).show();
                speak("Boss, thumbnail save হয়ে গেছে!");
            } else {
                Toast.makeText(this, "Save করা গেল না Boss।",
                        Toast.LENGTH_SHORT).show();
            }
        });
        btns.addView(save, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button share = Ui.ghost(this, "Share");
        share.setOnClickListener(v -> {
            Uri uri = Thumb.save(this, thumbs[selectedThumb], thumbTopic);
            if (uri == null) return;
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("image/jpeg");
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "Thumbnail share করো"));
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sp.setMargins(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        btns.addView(share, sp);
        Button regen = Ui.ghost(this, "🔄 আবার বানাও");
        regen.setOnClickListener(v -> renderThumbs(box, status));
        btns.addView(regen, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(btns);
        Ui.space(box, this, 10);
        LinearLayout changes = Ui.row(this);
        Button bigger = Ui.ghost(this, "আরও বড় লেখা");
        bigger.setOnClickListener(v -> {
            biggerText = !biggerText;
            renderThumbs(box, status);
        });
        changes.addView(bigger, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button red = Ui.ghost(this, "লাল রং করো");
        red.setOnClickListener(v -> {
            redTheme = !redTheme;
            renderThumbs(box, status);
        });
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rp.setMargins(Ui.dp(this, 8), 0, 0, 0);
        changes.addView(red, rp);
        box.addView(changes);
        Ui.polishTree(box);
    }

    // ---------------- Edi ----------------
    private TextView ediStatus;
    private ProgressBar ediProgress;
    private Button ediExportBtn;
    private EditText startField, endField, captionField, watermarkField;

    private void showEdi() {
        LinearLayout c = base("Reel edit করা");
        LinearLayout card = Ui.card(this, Agents.COLORS[agent]);
        card.addView(Ui.text(this, "✂️ Video দিন Boss, reel বানিয়ে দিই",
                18, Ui.TEXT, true));
        card.addView(Ui.text(this,
                "কাটা (trim), speed, caption লেখা আর watermark বসিয়ে "
                        + "নতুন MP4 বানাব। Change বললে আবার বানিয়ে দেব।",
                14, Ui.MUTED, false));
        Button pick = agentBtn("🎬 Video বেছে নিন");
        pick.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.setType("video/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i, 31);
        });
        card.addView(pick, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        ediStatus = Ui.text(this, "এখনো video নেওয়া হয় নাই Boss।",
                14, Ui.MUTED, false);
        card.addView(ediStatus, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10));

        LinearLayout trimRow = Ui.row(this);
        startField = Ui.field(this, "শুরু (সেকেন্ড)", false);
        startField.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        trimRow.addView(startField, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        endField = Ui.field(this, "শেষ (সেকেন্ড, খালি=পুরোটা)", false);
        endField.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ep.setMargins(Ui.dp(this, 8), 0, 0, 0);
        trimRow.addView(endField, ep);
        card.addView(trimRow, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));

        card.addView(Ui.text(this, "Speed:", 15, Ui.TEXT, true),
                Ui.lp(this, ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        LinearLayout speedRow = Ui.row(this);
        float[] speeds = {0.5f, 1f, 1.5f, 2f};
        List<Button> speedBtns = new ArrayList<>();
        for (float s : speeds) {
            Button b = Ui.ghost(this, s + "x");
            b.setOnClickListener(v -> {
                speed = s;
                for (Button x : speedBtns) {
                    x.setBackground(Ui.grad(Ui.CARD2, Ui.CARD, 18, this));
                }
                b.setBackground(Ui.grad(Agents.COLORS_DARK[agent],
                        Agents.COLORS[agent], 18, this));
                if (Math.abs(s - 1f) > 0.01f) {
                    Toast.makeText(this,
                            "Boss, speed বদলালে আসল sound রাখা যাবে না।",
                            Toast.LENGTH_LONG).show();
                }
            });
            if (s == 1f) b.setBackground(Ui.grad(Agents.COLORS_DARK[agent],
                    Agents.COLORS[agent], 18, this));
            speedBtns.add(b);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            p.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
            speedRow.addView(b, p);
        }
        card.addView(speedRow, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8));

        captionField = Ui.field(this, "Caption লেখা (video-র নিচে বসবে)", false);
        card.addView(captionField, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        watermarkField = Ui.field(this, "Watermark (যেমন: Vynora)", false);
        card.addView(watermarkField, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10));

        ediProgress = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        ediProgress.setMax(100);
        ediProgress.setVisibility(View.GONE);
        card.addView(ediProgress, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 14));

        LinearLayout btns = Ui.row(this);
        ediExportBtn = Ui.button(this, "✅ Reel বানাও", 0xFF14532D, Ui.GREEN);
        ediExportBtn.setOnClickListener(v -> startExport());
        btns.addView(ediExportBtn, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button cancel = Ui.ghost(this, "থামো");
        cancel.setOnClickListener(v -> {
            Editor.cancelled = true;
            speak("ঠিক আছে Boss, থামলাম।");
        });
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cp.setMargins(Ui.dp(this, 8), 0, 0, 0);
        btns.addView(cancel, cp);
        card.addView(btns, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 14));
        c.addView(card);
        Ui.space(c, this, 14);
        LinearLayout note = Ui.card(this, Ui.BORDER);
        note.addView(Ui.text(this, "সৎ কথা Boss", 16, Ui.TEXT, true));
        note.addView(Ui.text(this,
                "Reel সর্বোচ্চ ৩ মিনিট। Speed 1x রাখলে আসল sound থাকবে, "
                        + "speed বদলালে sound থাকবে না। Edit হতে একটু সময় "
                        + "লাগতে পারে, battery-ও খাবে। তৈরি reel "
                        + "Movies/MdAIOffice-এ save হবে।",
                14, Ui.MUTED, false));
        c.addView(note);
        setContent(c);
    }

    private long parseSec(EditText f) {
        try {
            String s = f.getText().toString().trim();
            return s.isEmpty() ? 0 : Long.parseLong(s) * 1000;
        } catch (Exception e) { return 0; }
    }

    private void startExport() {
        if (videoUri == null) {
            Toast.makeText(this, "আগে video বেছে নিন Boss।",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        Editor.Options o = new Editor.Options();
        o.source = videoUri;
        o.startMs = parseSec(startField);
        o.endMs = parseSec(endField);
        o.speed = speed;
        o.caption = captionField.getText().toString().trim();
        o.watermark = watermarkField.getText().toString().trim();
        ediProgress.setVisibility(View.VISIBLE);
        ediProgress.setProgress(0);
        ediExportBtn.setEnabled(false);
        speak("Boss, reel edit শুরু করছি!");
        Editor.export(this, o, new Editor.Listener() {
            @Override public void onProgress(String msg, int pct) {
                main.post(() -> {
                    ediStatus.setText(msg);
                    ediProgress.setProgress(pct);
                });
            }
            @Override public void onDone(Uri uri, String note) {
                main.post(() -> {
                    lastReel = uri;
                    ediProgress.setVisibility(View.GONE);
                    ediExportBtn.setEnabled(true);
                    ediStatus.setText(note + "\nMovies/MdAIOffice-এ save হয়েছে। "
                            + "Change লাগলে লেখা বদলে আবার \"Reel বানাও\" চাপুন।");
                    Store.addHistory(AgentActivity.this, "reel", agent,
                            "Reel edit" + (o.caption.isEmpty()
                                    ? "" : ": " + o.caption),
                            uri.toString(), o.speed + "x");
                    speak(note);
                    new AlertDialog.Builder(AgentActivity.this, R.style.OfficeDialog)
                            .setTitle("Reel ready Boss! 🎉")
                            .setMessage(note)
                            .setPositiveButton("▶ দেখো", (d, w) -> {
                                Intent i = new Intent(Intent.ACTION_VIEW);
                                i.setDataAndType(uri, "video/*");
                                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                try { startActivity(i); }
                                catch (Exception ignored) {}
                            })
                            .setNeutralButton("Share", (d, w) -> {
                                Intent i = new Intent(Intent.ACTION_SEND);
                                i.setType("video/mp4");
                                i.putExtra(Intent.EXTRA_STREAM, uri);
                                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                startActivity(Intent.createChooser(i, "Reel share করো"));
                            })
                            .setNegativeButton("ঠিক আছে", null)
                            .show();
                });
            }
            @Override public void onError(String msg) {
                main.post(() -> {
                    ediProgress.setVisibility(View.GONE);
                    ediExportBtn.setEnabled(true);
                    ediStatus.setText(msg);
                    speak(msg);
                });
            }
        });
    }

    @Override protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == 31 && result == RESULT_OK && data != null
                && data.getData() != null) {
            videoUri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(videoUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {}
            long dur = Editor.durationMs(this, videoUri);
            ediStatus.setText("Video নেওয়া হয়েছে Boss। লম্বা: "
                    + (dur / 1000) + " সেকেন্ড। এখন trim/caption দিয়ে "
                    + "\"Reel বানাও\" চাপুন।");
            speak("Boss, video পেয়েছি। " + (dur / 1000) + " সেকেন্ডের।");
        }
        if ((req == 41 || req == 42) && result == RESULT_OK && data != null
                && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {}
            if (req == 41) {
                uploadVideoUri = uri;
                if (uploadStatus != null) {
                    uploadStatus.setText("🎬 Video বেছে নেওয়া হয়েছে Boss ✅ "
                            + "এবার caption লিখে পাঠান।");
                }
                speak("Boss, upload-এর video পেয়েছি।");
            } else {
                coverUri = uri;
                if (coverStatus != null) {
                    coverStatus.setText("🖼 Cover ছবি বেছে নেওয়া হয়েছে Boss। "
                            + "তবে " + platformName()
                            + " share থেকে cover নাও নিতে পারে — "
                            + "ওই app-এ cover বেছে নেওয়াই নিশ্চিত উপায়।");
                }
            }
        }
    }
}
