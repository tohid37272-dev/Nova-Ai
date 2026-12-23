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
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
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
            case Agents.ROKI: showRoki(); break;
            case Agents.BABLU: showBablu(); break;
            case Agents.TUKTUK: showTuktuk(); break;
            default: showEdi(); break;
        }
    }

    @Override protected void onDestroy() {
        if (listener != null) listener.stop();
        if (voice != null) voice.shutdown();
        super.onDestroy();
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
        setContentView(Ui.scroll(this, c));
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

    // ---------------- Roki ----------------
    private void showRoki() {
        LinearLayout c = base("Comment report + DM guide");
        LinearLayout card = Ui.card(this, Agents.COLORS[agent]);
        card.addView(Ui.text(this, "💬 Comment গুলো দিন Boss", 18, Ui.TEXT, true));
        card.addView(Ui.text(this,
                "Instagram post-এর comment গুলো copy করে এখানে paste করুন "
                        + "(এক লাইনে একটা comment)। অথবা Instagram থেকে "
                        + "share করে এই app-এ পাঠান। আমি গুনব, বারবার আসা "
                        + "প্রশ্ন বের করব।",
                14, Ui.MUTED, false));
        EditText comments = Ui.field(this, "comment গুলো এখানে paste করুন...", true);
        comments.setMinLines(6);
        if (prefill != null) comments.setText(prefill);
        card.addView(comments, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        TextView result = Ui.text(this, "", 15, Ui.TEXT, false);
        Button analyze = agentBtn("🔍 Report বানাও");
        analyze.setOnClickListener(v -> {
            String raw = comments.getText().toString().trim();
            if (raw.isEmpty()) {
                Toast.makeText(this, "আগে comment দিন Boss।",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            List<String> lines = new ArrayList<>();
            for (String line : raw.split("\\n")) {
                if (!line.trim().isEmpty()) lines.add(line.trim());
            }
            long count = lines.size();
            // If pasted text is a stats blob with a big number, prefer it.
            if (lines.size() <= 2) {
                long n = Agents.extractNumber(raw);
                if (n > count) count = n;
            }
            List<Agents.Repeated> repeated = Agents.repeatedQuestions(lines);
            String topQ = repeated.isEmpty() ? "" : repeated.get(0).sample;
            int topC = repeated.isEmpty() ? 0 : repeated.get(0).count;
            Store.saveRoki(this, count, topQ, topC);
            StringBuilder sb = new StringBuilder();
            sb.append("Boss, মোট ").append(count).append("টা comment।");
            if (!repeated.isEmpty()) {
                sb.append("\n\n❓ বারবার আসা প্রশ্ন:");
                for (Agents.Repeated r : repeated) {
                    sb.append("\n• \"").append(r.sample)
                            .append("\" — ").append(r.count).append(" বার");
                }
                sb.append("\n\nওটা নিয়ে video বানালে সবাই উত্তর পেয়ে যাবে Boss।");
            } else {
                sb.append("\nবারবার আসা প্রশ্ন পাই নাই Boss।");
            }
            result.setText(sb.toString());
            Store.addHistory(this, "report", agent,
                    "Instagram comment report", "", count + " comments");
            speak("Boss, মোট " + count + "টা comment এসেছে।"
                    + (topQ.isEmpty() ? "" : " অনেকেই জানতে চায়: " + topQ));
        });
        card.addView(analyze, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        card.addView(result, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        c.addView(card);
        Ui.space(c, this, 14);

        LinearLayout dm = Ui.card(this, Agents.COLORS[agent]);
        dm.addView(Ui.text(this, "✉️ DM Guide", 18, Ui.TEXT, true));
        dm.addView(Ui.text(this,
                "Guide-এর লেখা তৈরি করে রাখুন। আপনি Approve চাপলেই "
                        + "লেখাটা copy হয়ে Instagram খুলবে — নিজে নিজে "
                        + "DM পাঠাব না Boss, তাহলে account-এ spam ধরা খেতে পারে। "
                        + "আসল auto-DM-এর জন্য Meta-র approved tool লাগে।",
                14, Ui.MUTED, false));
        EditText guide = Ui.field(this, "DM-এ যা পাঠাবেন...", true);
        guide.setText(Store.guide(this));
        dm.addView(guide, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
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
                        cm.setPrimaryClip(ClipData.newPlainText("guide", g));
                        Store.addHistory(this, "report", agent,
                                "DM guide approve করা", "", "");
                        Toast.makeText(this, "Copy হয়ে গেছে Boss, Instagram-এ paste করুন।",
                                Toast.LENGTH_LONG).show();
                        openApp("com.instagram.android", "https://www.instagram.com");
                    })
                    .setNegativeButton("না", null).show();
        });
        dm.addView(approve, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        c.addView(dm);
        setContent(c);
    }

    // ---------------- Bablu ----------------
    private void showBablu() {
        LinearLayout c = base("Facebook views report");
        LinearLayout card = Ui.card(this, Agents.COLORS[agent]);
        card.addView(Ui.text(this, "👁 Facebook views কত Boss?", 18, Ui.TEXT, true));
        card.addView(Ui.text(this,
                "Views-এর সংখ্যাটা লিখুন, অথবা Facebook থেকে share/copy "
                        + "করা লেখা paste করুন। আগের হিসাবের সঙ্গে তুলনা করে "
                        + "বলব কমলো নাকি বাড়লো।",
                14, Ui.MUTED, false));
        long cur = Store.babluViews(this), prev = Store.babluPrevViews(this);
        if (cur >= 0) {
            card.addView(Ui.text(this, "এখনকার হিসাব: " + cur
                            + (prev > 0 ? "  •  আগের: " + prev : ""),
                    16, Ui.TEXT, true), Ui.lp(this,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        }
        EditText input = Ui.field(this, "যেমন: 12500 অথবা 12.5K views", false);
        if (prefill != null) input.setText(prefill);
        card.addView(input, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        TextView result = Ui.text(this, "", 16, Ui.TEXT, false);
        Button analyze = agentBtn("📊 Report দাও");
        analyze.setOnClickListener(v -> {
            long n = Agents.extractNumber(input.getText().toString());
            if (n < 0) {
                Toast.makeText(this, "সংখ্যাটা বুঝলাম না Boss, আবার লিখুন।",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            long previous = Store.saveBabluViews(this, n);
            Agents.ViewsReport vr = new Agents.ViewsReport(n, previous);
            result.setText((vr.down ? "⚠ Views Down!\n" : "✅ ")
                    + vr.spokenBn()
                    + (vr.down ? "\nBoss, post করার সময়টা বদলে দেখতে পারেন।" : ""));
            result.setTextColor(vr.down ? 0xFFFCA5A5 : Ui.TEXT);
            Store.addHistory(this, "report", agent, "Facebook views report",
                    "", n + " views" + (vr.down ? " (কমেছে)" : ""));
            speak(vr.spokenBn());
        });
        card.addView(analyze, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        card.addView(result, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        c.addView(card);
        Ui.space(c, this, 14);
        LinearLayout note = Ui.card(this, Ui.BORDER);
        note.addView(Ui.text(this, "সৎ কথা Boss", 16, Ui.TEXT, true));
        note.addView(Ui.text(this,
                "Facebook account নিজে নিজে পড়তে হলে Facebook-এর connect "
                        + "অনুমতি লাগে, সেটা এখনো করা হয় নাই। তাই আপাতত "
                        + "views-এর সংখ্যা দিলে বা share করলেই আমি report দেব।",
                14, Ui.MUTED, false));
        Button open = agentBtn("Facebook খোলো");
        open.setOnClickListener(v ->
                openApp("com.facebook.katana", "https://www.facebook.com"));
        note.addView(open, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        c.addView(note);
        setContent(c);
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
    }
}
