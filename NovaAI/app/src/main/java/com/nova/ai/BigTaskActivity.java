package com.nova.ai;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * NOVA AI v3.9 — "🎯 বড় কাজ" screen (Menu).
 * Type/speak a big goal, see the plan + live progress log, pause /
 * resume / cancel, answer questions, and read finished-task history.
 * Red/black glass style, same as the rest of NOVA.
 */
public class BigTaskActivity extends Activity {

    private LinearLayout root;
    private EditText goalInput;
    private EditText answerInput;
    private TextView statusView;
    private TextView planView;
    private TextView logView;
    private TextView historyView;
    private LinearLayout confirmRow;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            refresh();
            handler.postDelayed(this, 800);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_hub);
        root = findViewById(R.id.hubRoot);
        String preset = getIntent().getStringExtra("goal");
        build(preset);
        BigTaskEngine.setListener(new BigTaskEngine.Listener() {
            @Override public void onUpdate() { refresh(); }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        WakeWordService.setAppBusy(true);
        handler.post(ticker);
        refresh();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(ticker);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        BigTaskEngine.setListener(null);
        super.onDestroy();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private TextView label(String text, int sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        Ui.styleLabel(tv, sp, bold);
        return tv;
    }

    private Button glassBtn(String text) {
        return Ui.button(this, text, false);
    }

    private EditText field(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        Ui.styleField(e);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, dp(6));
        e.setLayoutParams(lp);
        return e;
    }

    private LinearLayout.LayoutParams fullLp(int topMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, topMargin, 0, 0);
        return lp;
    }

    private void build(String preset) {
        root.removeAllViews();

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = label("←", 24, Color.WHITE, true);
        back.setBackgroundResource(R.drawable.glass_card);
        back.setGravity(Gravity.CENTER);
        back.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        back.setOnClickListener(v -> finish());
        head.addView(back);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMargins(dp(14), 0, 0, 0);
        titles.setLayoutParams(tlp);
        titles.addView(label("🎯 বড় কাজ", 26, Color.WHITE, true));
        titles.addView(label("একটা বড় লক্ষ্য দাও — ধাপে ধাপে নিজে করবে",
                13, 0xFFD9B8BF, false));
        head.addView(titles);
        root.addView(head);

        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(16), 0, dp(16));
        sv.addView(box);
        root.addView(sv);

        goalInput = field("বড় কাজটা লেখো... যেমন: ভোলা ঘূর্ণিঝড় নিয়ে "
                + "research করে নোট বানাও আর YouTube title description "
                + "tags তৈরি করো");
        goalInput.setMinLines(2);
        if (preset != null && !preset.trim().isEmpty()) {
            goalInput.setText(preset.trim());
        }
        box.addView(goalInput, fullLp(0));

        Button start = Ui.button(this, "🎯 বড় কাজ শুরু করো", true);
        start.setOnClickListener(v -> {
            String g = goalInput.getText().toString().trim();
            if (g.isEmpty()) {
                Toast.makeText(this, "আগে বড় কাজটা লেখো",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            if (BigTaskEngine.isRunning()) {
                Toast.makeText(this, "একটা বড় কাজ ইতিমধ্যে চলছে",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            if (BigTaskEngine.start(this, g)) {
                Toast.makeText(this, "বড় কাজ শুরু হলো 🎯",
                        Toast.LENGTH_SHORT).show();
            }
            refresh();
        });
        box.addView(start, fullLp(dp(10)));

        TextView exHead = label("উদাহরণ (চাপ দিলে বসবে)", 16,
                0xFFFF5A6A, true);
        exHead.setPadding(0, dp(16), 0, dp(6));
        box.addView(exHead);
        String[] examples = {
            "ভোলা ঘূর্ণিঝড় নিয়ে research করে নোট বানাও আর YouTube "
                    + "title description tags তৈরি করো",
            "আজকের খবর জেনে ব্রিফিং বানাও",
            "YouTube খুলে বাংলা গান search করে প্রথম ৩টা ভিডিওর নাম বলো",
            "আমার notes গুলো গুছিয়ে একটা summary file বানাও",
        };
        for (int i = 0; i < examples.length; i++) {
            final String ex = examples[i];
            Button b = glassBtn("• " + ex);
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setOnClickListener(v -> goalInput.setText(ex));
            box.addView(b, fullLp(dp(6)));
        }

        statusView = label("", 16, Color.WHITE, true);
        statusView.setPadding(0, dp(18), 0, 0);
        box.addView(statusView);

        confirmRow = new LinearLayout(this);
        confirmRow.setOrientation(LinearLayout.HORIZONTAL);
        Button yes = glassBtn("✅ হ্যাঁ, করো");
        Button no = glassBtn("🚫 না, কোরো না");
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        half.setMargins(dp(4), 0, dp(4), 0);
        yes.setLayoutParams(half);
        no.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        yes.setOnClickListener(v -> { BigTaskEngine.confirm(true); refresh(); });
        no.setOnClickListener(v -> { BigTaskEngine.confirm(false); refresh(); });
        confirmRow.addView(yes);
        confirmRow.addView(no);
        box.addView(confirmRow, fullLp(dp(10)));

        answerInput = field("NOVA কিছু জিজ্ঞেস করলে উত্তর এখানে লেখো");
        box.addView(answerInput, fullLp(dp(10)));
        Button answerBtn = glassBtn("💬 উত্তর পাঠাও");
        answerBtn.setOnClickListener(v -> {
            String a = answerInput.getText().toString().trim();
            if (a.isEmpty()) return;
            BigTaskEngine.provideAnswer(a);
            answerInput.setText("");
            refresh();
        });
        box.addView(answerBtn, fullLp(dp(6)));

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        Button pauseBtn = glassBtn("⏸ Pause");
        Button resumeBtn = glassBtn("▶ Resume");
        Button cancelBtn = glassBtn("🛑 থামো");
        pauseBtn.setOnClickListener(v -> { BigTaskEngine.pause(); refresh(); });
        resumeBtn.setOnClickListener(v -> { BigTaskEngine.resume(); refresh(); });
        cancelBtn.setOnClickListener(v -> { BigTaskEngine.cancel(); refresh(); });
        pauseBtn.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        resumeBtn.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        cancelBtn.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        controls.addView(pauseBtn);
        controls.addView(resumeBtn);
        controls.addView(cancelBtn);
        box.addView(controls, fullLp(dp(12)));

        TextView planHead = label("📋 পরিকল্পনা", 16, 0xFFFF5A6A, true);
        planHead.setPadding(0, dp(18), 0, dp(6));
        box.addView(planHead);
        planView = Ui.cardText(this, "এখনো পরিকল্পনা নেই");
        planView.setTextSize(14);
        planView.setTextColor(0xFFF0DCE1);
        box.addView(planView);

        TextView logHead = label("🧾 Live progress", 16, 0xFFFF5A6A, true);
        logHead.setPadding(0, dp(18), 0, dp(6));
        box.addView(logHead);
        logView = Ui.cardText(this, "—");
        logView.setTextSize(14);
        logView.setTextColor(0xFFF0DCE1);
        box.addView(logView);

        TextView histHead = label("🕘 আগের বড় কাজ", 16, 0xFFFF5A6A, true);
        histHead.setPadding(0, dp(18), 0, dp(6));
        box.addView(histHead);
        historyView = Ui.cardText(this, "");
        historyView.setTextSize(14);
        historyView.setTextColor(0xFFD9B8BF);
        box.addView(historyView);

        TextView note = label("নিরাপত্তা: পাঠানো/পোস্ট/Install/delete/টাকার "
                + "আগে NOVA তোমার অনুমতি চাইবে। ব্যাংক/bKash অ্যাপ আর "
                + "password-এর ঘরে কাজ করবে না। সীমা: ৩০ ধাপ, ১০ মিনিট। "
                + "মুখে বললেও হবে: \"বড় কাজ: ...\", অবস্থা জানতে: "
                + "\"কী করছো\", থামাতে: \"থামো\"।",
                13, 0xFFB08D96, false);
        note.setPadding(0, dp(16), 0, 0);
        box.addView(note);

        refresh();
        Ui.polishTree(root);
        Ui.animateIn(root);
    }

    private void refresh() {
        if (statusView == null) return;
        statusView.setText(BigTaskEngine.statusText());
        confirmRow.setVisibility(BigTaskEngine.isWaitingConfirm()
                ? android.view.View.VISIBLE : android.view.View.GONE);
        answerInput.setVisibility(BigTaskEngine.isWaitingAnswer()
                ? android.view.View.VISIBLE : android.view.View.GONE);

        StringBuilder plan = new StringBuilder();
        java.util.List<String> lines = BigTaskEngine.planLines();
        for (int i = 0; i < lines.size(); i++) {
            if (BigTaskEngine.isRunning() && i == BigTaskEngine.stepIndex()) {
                plan.append("▶ ");
            }
            plan.append(lines.get(i)).append("\n");
        }
        planView.setText(plan.length() == 0
                ? "এখনো পরিকল্পনা নেই" : plan.toString().trim());

        StringBuilder log = new StringBuilder();
        for (String line : BigTaskEngine.logLines()) {
            log.append(line).append("\n");
        }
        logView.setText(log.length() == 0 ? "—" : log.toString().trim());

        JSONArray hist = Store.list(this, Store.BIG_TASKS);
        if (hist.length() == 0) {
            historyView.setText("এখনো কোনো বড় কাজ শেষ হয়নি");
        } else {
            StringBuilder sb = new StringBuilder();
            int shown = 0;
            for (int i = hist.length() - 1; i >= 0 && shown < 5; i--) {
                JSONObject o = hist.optJSONObject(i);
                if (o == null) continue;
                String t = o.optString("text");
                if (t.length() > 500) t = t.substring(0, 500) + "...";
                sb.append("• ").append(t).append("\n\n");
                shown++;
            }
            historyView.setText(sb.toString().trim());
        }
    }
}
