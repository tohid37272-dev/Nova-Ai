package com.md.aioffice;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.os.Build;
import android.provider.Settings;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private int screen = 0; // 0 home 1 meeting(nav) 2 work 3 settings, 4 report
    private Voice voice;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        voice = new Voice(this);
        MeetingAlarm.schedule(this);
        String share = getIntent().getStringExtra("share_text");
        showHome();
        if (share != null && !share.trim().isEmpty()) {
            new AlertDialog.Builder(this, R.style.OfficeDialog)
                    .setTitle("কার কাছে পাঠাবেন Boss?")
                    .setMessage("Share করা লেখাটা Roki (Instagram) নাকি Bablu (Facebook) দেখবে?")
                    .setPositiveButton("Roki", (d, w) -> openAgent(Agents.ROKI, share))
                    .setNegativeButton("Bablu", (d, w) -> openAgent(Agents.BABLU, share))
                    .show();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (screen == 0) showHome();
        else if (screen == 2) showWork();
        else if (screen == 3) showSettings();
        else if (screen == 4) showReport();
    }

    @Override protected void onDestroy() {
        if (voice != null) voice.shutdown();
        super.onDestroy();
    }

    private void openAgent(int agent, String prefill) {
        Intent i = new Intent(this, AgentActivity.class);
        i.putExtra("agent", agent);
        if (prefill != null) i.putExtra("prefill", prefill);
        startActivity(i);
    }

    private void openMeeting(boolean autoReport) {
        Intent i = new Intent(this, MeetingActivity.class);
        i.putExtra("auto_report", autoReport);
        startActivity(i);
    }

    private LinearLayout root(int navSelected) {
        LinearLayout outer = Ui.column(this);
        outer.setBackgroundColor(Ui.BG);
        return outer;
    }

    private void setScreen(LinearLayout content, int navSelected) {
        LinearLayout outer = root(navSelected);
        content.setPadding(Ui.dp(this, 18), Ui.dp(this, 18),
                Ui.dp(this, 18), Ui.dp(this, 18));
        View scroll = Ui.scroll(this, content);
        outer.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout navWrap = Ui.column(this);
        navWrap.setPadding(Ui.dp(this, 12), Ui.dp(this, 6),
                Ui.dp(this, 12), Ui.dp(this, 12));
        navWrap.setBackgroundColor(Ui.BG);
        navWrap.addView(Ui.bottomNav(this, navSelected, idx -> {
            if (idx == 0) showHome();
            else if (idx == 1) openMeeting(false);
            else if (idx == 2) showWork();
            else showSettings();
        }));
        outer.addView(navWrap);
        setContentView(outer);
        Ui.enterAnim(content);
        Ui.polishTree(outer);
    }

    private LinearLayout header() {
        LinearLayout h = Ui.row(this);
        TextView logo = Ui.text(this, "Md", 20, Ui.TEXT, true);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(Ui.grad(Ui.RED, Ui.VIOLET, 14, this));
        logo.setLayoutParams(new LinearLayout.LayoutParams(
                Ui.dp(this, 52), Ui.dp(this, 52)));
        h.addView(logo);
        LinearLayout t = Ui.column(this);
        t.setPadding(Ui.dp(this, 12), 0, 0, 0);
        t.addView(Ui.text(this, "Md AI Office", 22, Ui.TEXT, true));
        t.addView(Ui.text(this, "● Your AI Employees", 13, Ui.MUTED, false));
        h.addView(t);
        return h;
    }

    // ---------------- Home ----------------
    private void showHome() {
        screen = 0;
        LinearLayout c = Ui.column(this);
        c.addView(header());
        Ui.space(c, this, 22);
        c.addView(Ui.text(this, "আসসালামু আলাইকুম,", 30, Ui.TEXT, true));
        c.addView(Ui.text(this, "Boss! 👋", 30, 0xFFFF5A6A, true));
        c.addView(Ui.text(this, "আপনার AI employee-রা কাজের জন্য ready।",
                15, Ui.MUTED, false));
        Ui.space(c, this, 18);
        Button meet = Ui.primary(this, "🎥  Meeting শুরু করো");
        meet.setTextSize(19);
        meet.setMinHeight(Ui.dp(this, 68));
        meet.setOnClickListener(v -> openMeeting(false));
        c.addView(meet, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        Ui.space(c, this, 14);
        // v1.2: real Facebook + Instagram connect card
        LinearLayout connectCard = Ui.card(this,
                Store.metaConnected(this) ? Ui.GREEN : Ui.BORDER);
        connectCard.addView(Ui.text(this,
                Store.metaConnected(this)
                        ? "✅ Facebook + Instagram connect করা"
                        : "🔗 Facebook + Instagram Connect করো",
                18, Ui.TEXT, true));
        connectCard.addView(Ui.text(this, MetaApi.statusBn(this),
                14, Ui.MUTED, false), Ui.lp(this,
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        Button connectBtn = Ui.primary(this,
                Store.metaConnected(this)
                        ? "🔗 Connect-এর অবস্থা দেখো"
                        : "🔗 Facebook + Instagram Connect করো");
        connectBtn.setTextSize(17);
        connectBtn.setMinHeight(Ui.dp(this, 60));
        connectBtn.setOnClickListener(v -> startActivity(
                new Intent(this, ConnectActivity.class)));
        connectCard.addView(connectBtn, Ui.lp(this,
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        c.addView(connectCard);
        Ui.space(c, this, 22);
        LinearLayout titleRow = Ui.row(this);
        TextView team = Ui.text(this, "Your AI Team", 20, Ui.TEXT, true);
        titleRow.addView(team, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView reportLink = Ui.text(this, "আজকের Report ›", 15, 0xFF38BDF8, true);
        reportLink.setClickable(true);
        reportLink.setOnClickListener(v -> showReport());
        titleRow.addView(reportLink);
        c.addView(titleRow);
        Ui.space(c, this, 12);
        for (int r = 0; r < 2; r++) {
            LinearLayout row = Ui.row(this);
            row.setGravity(Gravity.TOP);
            for (int col = 0; col < 2; col++) {
                int agent = r * 2 + col;
                LinearLayout card = Ui.card(this, Agents.COLORS[agent]);
                card.setGravity(Gravity.CENTER_HORIZONTAL);
                card.addView(Ui.avatar(this, agent, 92));
                Ui.space(card, this, 8);
                card.addView(Ui.text(this, Agents.NAMES[agent], 19, Ui.TEXT, true));
                card.addView(Ui.text(this, Agents.JOBS[agent], 13, Ui.MUTED, false));
                TextView online = Ui.text(this, "● Online", 13, Ui.GREEN, true);
                online.setBackground(Ui.grad(0xFF06351C, 0xFF06351C, 20, this));
                online.setPadding(Ui.dp(this, 14), Ui.dp(this, 4),
                        Ui.dp(this, 14), Ui.dp(this, 4));
                card.addView(online, Ui.lp(this,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 8));
                card.setClickable(true);
                card.setOnClickListener(v -> openAgent(agent, null));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                p.setMargins(col == 0 ? 0 : Ui.dp(this, 6), 0,
                        col == 0 ? Ui.dp(this, 6) : 0, Ui.dp(this, 12));
                row.addView(card, p);
            }
            c.addView(row);
        }
        Ui.space(c, this, 6);
        c.addView(Ui.text(this, "আজকের Report", 19, Ui.TEXT, true));
        Ui.space(c, this, 10);
        LinearLayout stats = Ui.card(this, Ui.BORDER);
        Social.DayStats rokiS = Store.dayStats(this, Agents.ROKI);
        Social.DayStats babluS = Store.dayStats(this, Agents.BABLU);
        Social.DayStats tuktukS = Store.dayStats(this, Agents.TUKTUK);
        Social.DayStats ediS = Store.dayStats(this, Agents.EDI);
        stats.addView(statRow("📤 আজ upload (Instagram+Facebook)",
                String.valueOf(rokiS.uploadsDone + babluS.uploadsDone)));
        stats.addView(statRow("💬 আজ comment পড়া / উত্তর",
                (rokiS.commentsRead + babluS.commentsRead) + " / "
                        + (rokiS.repliesSent + babluS.repliesSent)));
        stats.addView(statRow("👁 Facebook views",
                babluS.views >= 0 ? String.valueOf(babluS.views)
                        + (babluS.viewsDown() ? " ⚠ কমেছে" : "") : "হিসাব নাই"));
        stats.addView(statRow("🖼 আজ thumbnail / ✂️ reel",
                tuktukS.thumbs + " / " + ediS.reels));
        stats.addView(statRow("🌙 দিন শেষের meeting",
                Store.meetingEnabled(this)
                        ? Social.timeBn(Store.meetingHour(this),
                                Store.meetingMinute(this))
                        : "বন্ধ"));
        c.addView(stats);
        setScreen(c, 0);
    }

    private View statRow(String label, String value) {
        LinearLayout r = Ui.row(this);
        r.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        TextView l = Ui.text(this, label, 15, Ui.MUTED, false);
        r.addView(l, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(Ui.text(this, value, 17, Ui.TEXT, true));
        return r;
    }

    // ---------------- Work ----------------
    private void showWork() {
        screen = 2;
        LinearLayout c = Ui.column(this);
        c.addView(header());
        Ui.space(c, this, 18);
        c.addView(Ui.text(this, "💼 কাজের জায়গা", 26, Ui.TEXT, true));
        c.addView(Ui.text(this, "কার কাছে কাজ দেবেন Boss?", 15, Ui.MUTED, false));
        Ui.space(c, this, 14);
        String[] actions = {
                "📤 Upload + 💬 comment উত্তর",
                "📤 Upload + 👁 views + 💬 উত্তর",
                "🖼 Thumbnail বানাও",
                "✂️ Reel edit করো"};
        for (int agent = 0; agent < 4; agent++) {
            final int a = agent;
            LinearLayout card = Ui.card(this, Agents.COLORS[agent]);
            LinearLayout top = Ui.row(this);
            top.addView(Ui.avatar(this, agent, 56));
            LinearLayout t = Ui.column(this);
            t.setPadding(Ui.dp(this, 12), 0, 0, 0);
            t.addView(Ui.text(this, Agents.NAMES[agent] + "  •  "
                    + Agents.JOBS[agent], 17, Ui.TEXT, true));
            t.addView(Ui.text(this, Agents.JOBS_BN[agent], 13, Ui.MUTED, false));
            top.addView(t, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            card.addView(top);
            Button b = Ui.button(this, actions[agent],
                    Agents.COLORS_DARK[agent], Agents.COLORS[agent]);
            b.setOnClickListener(v -> openAgent(a, null));
            card.addView(b, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 12));
            c.addView(card, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0));
            Ui.space(c, this, 12);
        }
        Ui.space(c, this, 8);
        c.addView(Ui.text(this, "🗂 আগের কাজ", 20, Ui.TEXT, true));
        Ui.space(c, this, 10);
        List<Store.Item> items = Store.history(this);
        if (items.isEmpty()) {
            LinearLayout empty = Ui.card(this, Ui.BORDER);
            empty.addView(Ui.text(this,
                    "এখনো কোনো কাজ হয় নাই Boss। উপরে থেকে কাজ দিন।",
                    15, Ui.MUTED, false));
            c.addView(empty);
        }
        SimpleDateFormat fmt = new SimpleDateFormat("d MMM, h:mm a", Locale.ENGLISH);
        for (Store.Item it : items) {
            LinearLayout card = Ui.card(this, Ui.BORDER);
            String who = it.agent >= 0 ? Agents.NAMES[it.agent] : "Office";
            card.addView(Ui.text(this, who + " • " + it.title, 16, Ui.TEXT, true));
            card.addView(Ui.text(this, fmt.format(new Date(it.time))
                    + (it.extra.isEmpty() ? "" : "  •  " + it.extra),
                    13, Ui.MUTED, false));
            LinearLayout btns = Ui.row(this);
            if (!it.path.isEmpty()) {
                Button open = Ui.ghost(this, "খোলো");
                open.setOnClickListener(v -> openPath(it));
                btns.addView(open, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                Button share = Ui.ghost(this, "Share");
                share.setOnClickListener(v -> sharePath(it));
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                sp.setMargins(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
                btns.addView(share, sp);
            }
            Button del = Ui.ghost(this, "মুছো");
            del.setOnClickListener(v -> new AlertDialog.Builder(
                    this, R.style.OfficeDialog)
                    .setTitle("মুছে দেব Boss?")
                    .setMessage(it.title)
                    .setPositiveButton("হ্যাঁ, মুছো", (d, w) -> {
                        Store.removeHistory(this, it);
                        showWork();
                    })
                    .setNegativeButton("না", null).show());
            btns.addView(del, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            card.addView(btns, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 10));
            c.addView(card, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0));
            Ui.space(c, this, 10);
        }
        setScreen(c, 2);
    }

    private String mimeFor(Store.Item it) {
        if ("thumbnail".equals(it.type)) return "image/*";
        if ("reel".equals(it.type)) return "video/*";
        return "*/*";
    }

    private void openPath(Store.Item it) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(Uri.parse(it.path), mimeFor(it));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "ফাইলটা খোলা গেল না Boss।", Toast.LENGTH_SHORT).show();
        }
    }

    private void sharePath(Store.Item it) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType(mimeFor(it));
            i.putExtra(Intent.EXTRA_STREAM, Uri.parse(it.path));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "Share করো"));
        } catch (Exception e) {
            Toast.makeText(this, "Share করা গেল না Boss।", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------- Report ----------------
    private void showReport() {
        screen = 4;
        LinearLayout c = Ui.column(this);
        c.addView(header());
        Ui.space(c, this, 18);
        c.addView(Ui.text(this, "আজকের Report ✨", 28, Ui.TEXT, true));
        c.addView(Ui.text(this, "সব agent-এর আজকের কাজের হিসাব",
                15, Ui.MUTED, false));
        Ui.space(c, this, 16);

        // Roki card
        LinearLayout roki = Ui.card(this, Agents.COLORS[Agents.ROKI]);
        LinearLayout rt = Ui.row(this);
        rt.addView(Ui.avatar(this, Agents.ROKI, 60));
        LinearLayout rtx = Ui.column(this);
        rtx.setPadding(Ui.dp(this, 12), 0, 0, 0);
        rtx.addView(Ui.text(this, "Roki - Instagram Agent", 18, Ui.TEXT, true));
        rtx.addView(Ui.text(this, "● Active", 13, Ui.GREEN, true));
        rt.addView(rtx);
        roki.addView(rt);
        long comments = Store.rokiComments(this);
        roki.addView(Ui.text(this, comments >= 0
                        ? "💬 " + comments + " comments"
                        : "💬 এখনো comment-এর হিসাব নাই Boss",
                20, Ui.TEXT, true), Ui.lp(this,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        Social.DayStats rDay = Store.dayStats(this, Agents.ROKI);
        roki.addView(Ui.text(this, "আজ: upload " + rDay.uploadsDone
                        + " • comment পড়া " + rDay.commentsRead
                        + " • উত্তর দেওয়া " + rDay.repliesSent,
                15, Ui.MUTED, false), Ui.lp(this,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        String repeated = Store.rokiRepeated(this);
        if (!repeated.isEmpty()) {
            LinearLayout q = Ui.card(this, 0xFFF59E0B);
            q.addView(Ui.text(this, "❓ অনেকেই জানতে চায়:", 15, 0xFFFBBF24, true));
            q.addView(Ui.text(this, "\"" + repeated + "\"", 17, Ui.TEXT, true));
            q.addView(Ui.text(this, "বারবার এসেছে "
                    + Store.rokiRepeatedCount(this) + " বার", 13, Ui.MUTED, false));
            Button idea = Ui.button(this, "🎥 Video idea রাখো", 0xFF0369A1, 0xFF0EA5E9);
            idea.setOnClickListener(v -> {
                Store.saveIdea(this, repeated);
                Toast.makeText(this, "Video idea রেখে দিলাম Boss!",
                        Toast.LENGTH_SHORT).show();
            });
            q.addView(idea, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 10));
            roki.addView(q, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        }
        Button rokiBtn = Ui.button(this, "Roki-র কাছে যাও",
                Agents.COLORS_DARK[Agents.ROKI], Agents.COLORS[Agents.ROKI]);
        rokiBtn.setOnClickListener(v -> openAgent(Agents.ROKI, null));
        roki.addView(rokiBtn, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        c.addView(roki);
        Ui.space(c, this, 14);

        // Bablu card
        LinearLayout bablu = Ui.card(this, Agents.COLORS[Agents.BABLU]);
        LinearLayout bt = Ui.row(this);
        bt.addView(Ui.avatar(this, Agents.BABLU, 60));
        LinearLayout btx = Ui.column(this);
        btx.setPadding(Ui.dp(this, 12), 0, 0, 0);
        btx.addView(Ui.text(this, "Bablu - Facebook Agent", 18, Ui.TEXT, true));
        long views = Store.babluViews(this), prev = Store.babluPrevViews(this);
        boolean down = prev > 0 && views >= 0 && views < prev;
        btx.addView(Ui.text(this, down ? "⚠ Views কমেছে" : "● Views দেখছে",
                13, down ? 0xFFF87171 : Ui.GREEN, true));
        bt.addView(btx);
        bablu.addView(bt);
        if (views >= 0) {
            Agents.ViewsReport vr = new Agents.ViewsReport(views, prev);
            bablu.addView(Ui.text(this, "👁 এখন " + views
                            + (prev > 0 ? "  •  আগে " + prev : ""),
                    20, Ui.TEXT, true), Ui.lp(this,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 12));
            bablu.addView(Ui.text(this, vr.spokenBn(), 15,
                    down ? 0xFFFCA5A5 : Ui.MUTED, false));
        } else {
            bablu.addView(Ui.text(this, "👁 এখনো views-এর হিসাব নাই Boss",
                    17, Ui.TEXT, true), Ui.lp(this,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        }
        Social.DayStats bDay = Store.dayStats(this, Agents.BABLU);
        bablu.addView(Ui.text(this, "আজ: upload " + bDay.uploadsDone
                        + " • comment পড়া " + bDay.commentsRead
                        + " • উত্তর দেওয়া " + bDay.repliesSent,
                15, Ui.MUTED, false), Ui.lp(this,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        Button babluBtn = Ui.button(this, "Bablu-র কাছে যাও",
                Agents.COLORS_DARK[Agents.BABLU], Agents.COLORS[Agents.BABLU]);
        babluBtn.setOnClickListener(v -> openAgent(Agents.BABLU, null));
        bablu.addView(babluBtn, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        c.addView(bablu);
        Ui.space(c, this, 14);
        // v1.2 real API numbers
        LinearLayout apiCard = Ui.card(this,
                Store.metaConnected(this) ? Ui.GREEN : Ui.BORDER);
        apiCard.addView(Ui.text(this, "🔗 আসল হিসাব (Facebook + Instagram)",
                18, Ui.TEXT, true));
        TextView apiText = Ui.text(this, "", 15, Ui.TEXT, false);
        String fbRep = Store.metaFbReport(this);
        String igRep = Store.metaIgReport(this);
        apiText.setText(Store.metaConnected(this)
                ? ((fbRep.isEmpty() && igRep.isEmpty())
                        ? "Connect করা আছে Boss। নিচের বাটনে চাপ দিলে "
                                + "Roki/Bablu আসল views/comment টেনে আনবে।"
                        : (igRep + "\n" + fbRep).trim())
                : MetaApi.statusBn(this));
        apiCard.addView(apiText, Ui.lp(this,
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        Button refreshApi = Ui.primary(this,
                Store.metaConnected(this)
                        ? "🔄 আসল হিসাব টেনে আনো"
                        : "🔗 Facebook + Instagram Connect করো");
        refreshApi.setOnClickListener(v -> {
            if (!Store.metaConnected(this)) {
                startActivity(new Intent(this, ConnectActivity.class));
                return;
            }
            refreshApi.setEnabled(false);
            apiText.setText("⏳ Roki/Bablu হিসাব টানছে Boss...");
            MetaApi.refreshReports(this, new MetaApi.Cb<String>() {
                @Override public void onOk(String note) {
                    runOnUiThread(() -> showReport());
                }
                @Override public void onError(String msg) {
                    runOnUiThread(() -> {
                        refreshApi.setEnabled(true);
                        apiText.setText(msg);
                    });
                }
            });
        });
        apiCard.addView(refreshApi, Ui.lp(this,
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        c.addView(apiCard);
        Ui.space(c, this, 18);
        Button listen = Ui.primary(this, "🌙 দিন শেষের meeting এখনই শুনো");
        listen.setTextSize(18);
        listen.setMinHeight(Ui.dp(this, 62));
        listen.setOnClickListener(v -> {
            Intent i = new Intent(this, MeetingActivity.class);
            i.putExtra("day_end", true);
            startActivity(i);
        });
        c.addView(listen);
        c.addView(Ui.text(this, "AI voice-এ report শুনাবে • ১ মিনিট",
                13, Ui.MUTED, false));
        setScreen(c, 0);
    }

    // ---------------- Settings ----------------
    private void showSettings() {
        screen = 3;
        LinearLayout c = Ui.column(this);
        c.addView(header());
        Ui.space(c, this, 18);
        c.addView(Ui.text(this, "⚙ Settings", 26, Ui.TEXT, true));
        Ui.space(c, this, 14);
        // v1.2 Meta connect
        LinearLayout meta = Ui.card(this,
                Store.metaConnected(this) ? Ui.GREEN : Ui.BORDER);
        meta.addView(Ui.text(this, "🔗 Facebook + Instagram Connect",
                18, Ui.TEXT, true));
        meta.addView(Ui.text(this, MetaApi.statusBn(this)
                        + "\n\nMeta App ID এখানে বসান Boss (গোপন জিনিস না)। "
                        + "⚠ App Secret কখনোই দেবেন না — লাগবেও না।",
                14, Ui.MUTED, false), Ui.lp(this,
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        EditText appId = Ui.field(this, "Meta App ID (শুধু নম্বর)", false);
        appId.setText(Store.metaAppId(this));
        meta.addView(appId, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        Button saveAppId = Ui.ghost(this, "💾 App ID save করো");
        saveAppId.setOnClickListener(v -> {
            String id = appId.getText().toString().trim();
            if (!Meta.validAppId(id)) {
                Toast.makeText(this, "App ID-টা ঠিক মনে হচ্ছে না Boss — "
                        + "শুধু নম্বর হবে।", Toast.LENGTH_LONG).show();
                return;
            }
            Store.saveMetaAppId(this, id);
            Toast.makeText(this, "App ID save হয়ে গেছে Boss ✅",
                    Toast.LENGTH_SHORT).show();
        });
        meta.addView(saveAppId, Ui.lp(this,
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        Button connectBtn = Ui.primary(this,
                "🔗 Facebook + Instagram Connect করো");
        connectBtn.setOnClickListener(v -> {
            String id = appId.getText().toString().trim();
            if (!id.isEmpty()) Store.saveMetaAppId(this, id);
            startActivity(new Intent(this, ConnectActivity.class));
        });
        meta.addView(connectBtn, Ui.lp(this,
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        if (Store.metaConnected(this) || Store.metaTokenExpired(this)) {
            Button disconnect = Ui.button(this, "🔌 Disconnect করো",
                    0xFF7F1D1D, Ui.RED);
            disconnect.setOnClickListener(v -> new AlertDialog.Builder(
                    this, R.style.OfficeDialog)
                    .setTitle("Disconnect করবেন Boss?")
                    .setMessage("Connect-এর token মুছে যাবে। আবার Connect "
                            + "করা যাবে যেকোনো সময়।")
                    .setPositiveButton("হ্যাঁ, Disconnect", (d, w) -> {
                        Store.metaDisconnect(this);
                        showSettings();
                    })
                    .setNegativeButton("না", null).show());
            meta.addView(disconnect, Ui.lp(this,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        }
        c.addView(meta);
        Ui.space(c, this, 14);
        LinearLayout keys = Ui.card(this, Ui.BORDER);
        keys.addView(Ui.text(this, "🔑 API Key", 18, Ui.TEXT, true));
        keys.addView(Ui.text(this,
                "Key শুধু এই ফোনেই থাকবে। কাউকে পাঠানো হবে না। "
                        + "Gemini key থাকলে agent-রা বুদ্ধি করে কথা বলবে আর "
                        + "thumbnail-এর ছবি বানাবে। ElevenLabs key থাকলে "
                        + "প্রত্যেকের আলাদা আসল গলা হবে।",
                14, Ui.MUTED, false));
        EditText gem = Ui.field(this, "Gemini API key", false);
        gem.setText(Store.geminiKey(this));
        keys.addView(gem, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        EditText ele = Ui.field(this, "ElevenLabs API key (না দিলেও চলবে)", false);
        ele.setText(Store.elevenKey(this));
        keys.addView(ele, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        Button save = Ui.primary(this, "Save করো");
        save.setOnClickListener(v -> {
            Store.saveKeys(this, gem.getText().toString(), ele.getText().toString());
            Toast.makeText(this, "Save হয়ে গেছে Boss!", Toast.LENGTH_SHORT).show();
        });
        keys.addView(save, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        c.addView(keys);
        Ui.space(c, this, 14);

        LinearLayout dayEnd = Ui.card(this, Ui.BORDER);
        dayEnd.addView(Ui.text(this, "🌙 দিন শেষের meeting", 18, Ui.TEXT, true));
        dayEnd.addView(Ui.text(this,
                "প্রতিদিন এই সময়ে notification আসবে: \"Boss, দিন শেষের "
                        + "meeting\"। চাপ দিলেই ৪ জন সারাদিনের সব হিসাব "
                        + "মুখে বলবে — upload, comment, উত্তর, views, "
                        + "thumbnail, reel সব।",
                14, Ui.MUTED, false));
        TextView timeText = Ui.text(this, "সময়: "
                + Social.timeBn(Store.meetingHour(this),
                        Store.meetingMinute(this))
                + (Store.meetingEnabled(this) ? "" : " (বন্ধ)"),
                17, Ui.TEXT, true);
        dayEnd.addView(timeText, Ui.lp(this,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        LinearLayout timeBtns = Ui.row(this);
        Button pickTime = Ui.primary(this, "⏰ সময় বদলাও");
        pickTime.setOnClickListener(v -> new TimePickerDialog(this,
                (view, h, m) -> {
                    Store.saveMeetingTime(this, h, m, true);
                    MeetingAlarm.schedule(this);
                    if (Build.VERSION.SDK_INT >= 33) {
                        requestPermissions(new String[]{
                                Manifest.permission.POST_NOTIFICATIONS}, 9);
                    }
                    Toast.makeText(this, "Boss, প্রতিদিন "
                            + Social.timeBn(h, m)
                            + " meeting-এর ডাক আসবে।",
                            Toast.LENGTH_LONG).show();
                    showSettings();
                }, Store.meetingHour(this), Store.meetingMinute(this),
                false).show());
        timeBtns.addView(pickTime, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button toggleMeet = Ui.ghost(this,
                Store.meetingEnabled(this) ? "বন্ধ করো" : "চালু করো");
        toggleMeet.setOnClickListener(v -> {
            Store.saveMeetingTime(this, Store.meetingHour(this),
                    Store.meetingMinute(this), !Store.meetingEnabled(this));
            MeetingAlarm.schedule(this);
            showSettings();
        });
        LinearLayout.LayoutParams tbp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tbp.setMargins(Ui.dp(this, 8), 0, 0, 0);
        timeBtns.addView(toggleMeet, tbp);
        dayEnd.addView(timeBtns, Ui.lp(this,
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        if (Build.VERSION.SDK_INT >= 31 && !MeetingAlarm.canExact(this)) {
            dayEnd.addView(Ui.text(this,
                    "ঠিক সময়ে ডাক পেতে \"Alarms & reminders\" অনুমতি দিন Boss। "
                            + "না দিলেও ডাক আসবে, একটু দেরি হতে পারে।",
                    14, 0xFFFBBF24, false), Ui.lp(this,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 10));
            Button exact = Ui.ghost(this, "Alarm অনুমতি দাও");
            exact.setOnClickListener(v -> {
                try {
                    startActivity(new Intent(
                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM));
                } catch (Exception ignored) {}
            });
            dayEnd.addView(exact, Ui.lp(this,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        }
        c.addView(dayEnd);
        Ui.space(c, this, 14);

        LinearLayout voices = Ui.card(this, Ui.BORDER);
        voices.addView(Ui.text(this, "🎙 গলা test করো", 18, Ui.TEXT, true));
        for (int agent = 0; agent < 4; agent++) {
            final int a = agent;
            Button b = Ui.button(this, "▶ " + Agents.NAMES[agent]
                            + " — " + Agents.JOBS[agent],
                    Agents.COLORS_DARK[agent], Agents.COLORS[agent]);
            b.setOnClickListener(v -> voice.speak(a,
                    "আসসালামু আলাইকুম Boss, আমি " + Agents.NAMES[a]
                            + "। " + Agents.JOBS_BN[a] + " আমার কাজ।", null));
            voices.addView(b, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        }
        c.addView(voices);
        Ui.space(c, this, 14);

        LinearLayout perm = Ui.card(this, Ui.BORDER);
        perm.addView(Ui.text(this, "✅ Permission", 18, Ui.TEXT, true));
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        boolean cam = checkSelfPermission(Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
        boolean notif = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
        perm.addView(Ui.text(this, "🎙 Mic: " + (mic ? "দেওয়া আছে" : "দেওয়া নাই")
                + "\n🎥 Camera: " + (cam ? "দেওয়া আছে" : "দেওয়া নাই")
                + " (camera না দিলেও meeting চলবে)"
                + "\n🔔 Notification: " + (notif ? "দেওয়া আছে" : "দেওয়া নাই")
                + "\n💬 App-control (comment পড়া): "
                + (CommentService.isEnabled(this) ? "চালু আছে" : "বন্ধ — Roki/Bablu screen থেকে চালু করুন"),
                15, Ui.MUTED, false));
        Button ask = Ui.ghost(this, "Permission দাও");
        ask.setOnClickListener(v -> requestPermissions(new String[]{
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.CAMERA}, 7));
        perm.addView(ask, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        c.addView(perm);
        Ui.space(c, this, 14);
        LinearLayout about = Ui.card(this, Ui.BORDER);
        about.addView(Ui.text(this, "Md AI Office v1.2", 16, Ui.TEXT, true));
        about.addView(Ui.text(this,
                "শুধু ভিডিওর কাজ: meeting, Roki/Bablu-র upload + comment "
                        + "পড়া + অনুমতি নিয়ে উত্তর, views report, thumbnail, "
                        + "reel edit, দিন শেষের meeting। Facebook + Instagram "
                        + "Connect করলে Roki/Bablu আপনার নিজের Page আর "
                        + "Instagram সরাসরি পরিচালনা করবে। কিছুই আপনার "
                        + "Approve ছাড়া post/DM/reply যাবে না।",
                14, Ui.MUTED, false));
        c.addView(about);
        setScreen(c, 3);
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms,
                                                   int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        if (screen == 3) showSettings();
    }
}
