package com.md.aioffice;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * 🔗 Facebook + Instagram Connect screen (v1.2), matching Md's approved
 * connect previews (previews-connect/): (1) Bablu blue card + Roki
 * pink-orange card, Not Connected status, checklist, big red
 * "Connect শুরু করো"; (2) Connected dashboard with green badge, Page/IG
 * cards, views/comments stats, Upload/Comment পড়ো/Report buttons and a
 * comment-reply Approve/Skip card; (3) permission checklist with
 * অনুমতি দাও / না and the no-password note. UI text is proper Bengali
 * script (previews used roman Bangla only for rendering).
 *
 * Real Meta Graph API connect for Md's OWN Facebook Page + linked
 * Instagram professional account. Standard Access is enough for his
 * own assets; Advanced Access/App Review is only for other people's
 * accounts. No App Secret is ever asked for or stored.
 * Also receives the mdaioffice://auth OAuth redirect.
 */
public class ConnectActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView statusText;
    private EditText appIdField;
    private Voice voice;
    private boolean showingPermission = false;
    private boolean lastConnected = false;

    private static final int FB_BLUE = 0xFF1877F2;
    private static final int FB_DARK = 0xFF0B2A5B;
    private static final int IG_PINK = 0xFFE1306C;
    private static final int IG_ORANGE = 0xFFF77737;
    private static final int IG_DARK = 0xFF5B1030;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        voice = new Voice(this);
        buildUi();
        handleIntent(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        showingPermission = false;
        buildUi();
        handleIntent(intent);
    }

    @Override protected void onResume() {
        super.onResume();
        if (!showingPermission
                && Store.metaConnected(this) != lastConnected) {
            buildUi();
        } else {
            refreshStatus();
        }
    }

    @Override protected void onDestroy() {
        if (voice != null) voice.shutdown();
        super.onDestroy();
    }

    private LinearLayout.LayoutParams mp(int topDp) {
        return Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, topDp);
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private TextView badge(String s, int color) {
        TextView t = Ui.text(this, s, 13, color, true);
        t.setBackground(Ui.grad(0xFF10102E, 0xFF10102E, 20, this));
        t.setPadding(Ui.dp(this, 14), Ui.dp(this, 5),
                Ui.dp(this, 14), Ui.dp(this, 5));
        return t;
    }

    private void buildUi() {
        showingPermission = false;
        lastConnected = Store.metaConnected(this);
        LinearLayout c = Ui.column(this);
        c.setBackgroundColor(Ui.BG);
        c.setPadding(Ui.dp(this, 18), Ui.dp(this, 16),
                Ui.dp(this, 18), Ui.dp(this, 24));

        // Header: back + Md AI Office + Connected badge (preview 2)
        LinearLayout top = Ui.row(this);
        Button back = Ui.ghost(this, "‹");
        back.setOnClickListener(v -> finish());
        top.addView(back);
        LinearLayout titleBox = Ui.column(this);
        titleBox.setPadding(Ui.dp(this, 12), 0, 0, 0);
        titleBox.addView(Ui.text(this, "Md AI Office", 20, Ui.TEXT, true));
        titleBox.addView(Ui.text(this, "AI Employees App", 13,
                Ui.MUTED, false));
        top.addView(titleBox, weight());
        if (lastConnected) top.addView(badge("● Connected", Ui.GREEN));
        c.addView(top);
        Ui.space(c, this, 18);

        if (lastConnected) {
            buildDashboard(c);
        } else {
            buildConnectHome(c);
        }

        Ui.space(c, this, 14);
        buildWizard(c);
        Ui.space(c, this, 14);
        buildHonestNote(c);

        setContentView(Ui.scroll(this, c));
        Ui.polishTree(c);
        Ui.enterAnim(c);
        refreshStatus();
    }

    /** Preview 1: connect home, Not Connected cards + checklist + red CTA. */
    private void buildConnectHome(LinearLayout c) {
        c.addView(badge("🔗 CONNECT ACCOUNTS", 0xFFF9A8D4));
        Ui.space(c, this, 12);
        c.addView(Ui.text(this, "Facebook + Instagram", 30, Ui.TEXT, true));
        c.addView(Ui.text(this, "Connect করো", 30, IG_PINK, true));
        c.addView(Ui.text(this, "আপনার AI Employee-দের social account-এর "
                + "সঙ্গে connect করুন Boss।", 15, Ui.MUTED, false), mp(6));
        Ui.space(c, this, 16);

        c.addView(agentConnectCard(Agents.BABLU, FB_DARK, FB_BLUE,
                "f  Facebook Page", "● Connect করা নাই",
                "f  Facebook Connect"));
        Ui.space(c, this, 14);
        c.addView(agentConnectCard(Agents.ROKI, IG_DARK, IG_PINK,
                "◎  DM • Comment • Reel", "● Connect করা নাই",
                "◎  Instagram Connect"));
        Ui.space(c, this, 16);

        // Checklist (preview 1 bottom card)
        LinearLayout check = Ui.card(this, Ui.BORDER);
        LinearLayout checkTop = Ui.row(this);
        TextView checkTitle = Ui.text(this, "📋 Connect করার আগে যা লাগবে",
                17, Ui.TEXT, true);
        checkTop.addView(checkTitle, weight());
        checkTop.addView(badge("৩ ধাপ", Ui.MUTED));
        check.addView(checkTop);
        check.addView(checkRow("১", FB_BLUE,
                "Facebook Page থাকতে হবে"), mp(14));
        check.addView(checkRow("২", IG_PINK,
                "Instagram Creator/Business করে Page-এর সঙ্গে link"), mp(10));
        check.addView(checkRow("৩", Ui.VIOLET,
                "Connect চাপ দিয়ে অনুমতি দিন"), mp(10));
        c.addView(check);
        Ui.space(c, this, 16);

        Button start = Ui.button(this, "🔗  Connect শুরু করো  →",
                Ui.RED, IG_PINK);
        start.setTextSize(20);
        start.setMinHeight(Ui.dp(this, 68));
        start.setOnClickListener(v -> showPermission());
        c.addView(start, mp(0));
        TextView safe = Ui.text(this,
                "🛡 ১০০% নিরাপদ • আপনার তথ্য private থাকবে",
                13, Ui.MUTED, false);
        safe.setGravity(Gravity.CENTER);
        c.addView(safe, mp(10));
        statusText = Ui.text(this, MetaApi.statusBn(this), 14,
                Ui.MUTED, false);
        c.addView(statusText, mp(10));
    }

    private LinearLayout agentConnectCard(int agent, int dark, int bright,
                                          String chip, String status,
                                          String btnLabel) {
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.grad(dark, bright, 22, this));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 16),
                Ui.dp(this, 16), Ui.dp(this, 16));
        LinearLayout row = Ui.row(this);
        row.addView(Ui.avatar(this, agent, 84));
        LinearLayout t = Ui.column(this);
        t.setPadding(Ui.dp(this, 14), 0, 0, 0);
        t.addView(Ui.text(this, Agents.NAMES[agent], 24, Color.WHITE, true));
        t.addView(Ui.text(this, "- " + Agents.JOBS[agent], 15,
                0xFFDCE9FF, false));
        t.addView(badge(chip, Color.WHITE), mp(8));
        t.addView(badge(status, 0xFFFCA5A5), mp(8));
        row.addView(t, weight());
        card.addView(row);
        Button b = Ui.button(this, btnLabel + "  ›",
                bright, bright);
        b.setTextSize(17);
        b.setMinHeight(Ui.dp(this, 56));
        b.setOnClickListener(v -> showPermission());
        card.addView(b, mp(14));
        return card;
    }

    private View checkRow(String num, int color, String label) {
        LinearLayout row = Ui.row(this);
        TextView n = Ui.text(this, num, 16, Color.WHITE, true);
        n.setGravity(Gravity.CENTER);
        n.setBackground(Ui.grad(color, color, 20, this));
        n.setLayoutParams(new LinearLayout.LayoutParams(
                Ui.dp(this, 38), Ui.dp(this, 38)));
        row.addView(n);
        TextView l = Ui.text(this, label, 16, Ui.TEXT, false);
        l.setPadding(Ui.dp(this, 12), 0, 0, 0);
        row.addView(l, weight());
        return row;
    }

    /** Preview 2: connected dashboard. */
    private void buildDashboard(LinearLayout c) {
        c.addView(Ui.text(this, "আসসালামু আলাইকুম, Boss 👋", 24,
                Ui.TEXT, true));
        c.addView(Ui.text(this, "আপনার AI team আপনার জন্য কাজ করছে।",
                15, Ui.MUTED, false), mp(4));
        statusText = Ui.text(this, MetaApi.statusBn(this), 14,
                Ui.MUTED, false);
        c.addView(statusText, mp(10));
        Ui.space(c, this, 14);

        long fbViews = Store.babluViews(this);
        long fbComments = Store.babluComments(this);
        c.addView(dashboardCard(Agents.BABLU, FB_BLUE,
                "f  - Facebook Page",
                "f  " + Store.metaPageName(this),
                fbViews, fbComments, "📹 Video Upload"));
        Ui.space(c, this, 14);

        long igViews = Store.metaIgViews(this);
        long igComments = Store.rokiComments(this);
        String igUser = Store.metaIgUsername(this);
        c.addView(dashboardCard(Agents.ROKI, IG_PINK,
                "◎  - Instagram",
                igUser.isEmpty() ? "◎  Instagram link নাই"
                        : "◎  @" + igUser,
                igViews, igComments, "🎞 Reel Upload"));
        Ui.space(c, this, 14);

        Button refresh = Ui.primary(this, "🔄 আসল হিসাব টেনে আনো");
        refresh.setOnClickListener(v -> {
            refresh.setEnabled(false);
            refresh.setText("⏳ Roki/Bablu হিসাব টানছে Boss...");
            MetaApi.refreshReports(this, new MetaApi.Cb<String>() {
                @Override public void onOk(String note) {
                    main.post(() -> buildUi());
                }
                @Override public void onError(String msg) {
                    main.post(() -> {
                        refresh.setEnabled(true);
                        refresh.setText("🔄 আসল হিসাব টেনে আনো");
                        toast(msg);
                    });
                }
            });
        });
        c.addView(refresh, mp(0));
        Ui.space(c, this, 14);

        c.addView(commentReplyCard());
        Ui.space(c, this, 14);

        Button disconnect = Ui.button(this, "🔌 Disconnect করো",
                0xFF7F1D1D, Ui.RED);
        disconnect.setOnClickListener(v -> confirmDisconnect());
        c.addView(disconnect, mp(0));
    }

    private LinearLayout dashboardCard(int agent, int bright, String sub,
                                       String accountChip, long views,
                                       long comments, String uploadLabel) {
        LinearLayout card = Ui.card(this, bright);
        LinearLayout row = Ui.row(this);
        row.addView(Ui.avatar(this, agent, 76));
        LinearLayout t = Ui.column(this);
        t.setPadding(Ui.dp(this, 14), 0, 0, 0);
        LinearLayout nameRow = Ui.row(this);
        TextView name = Ui.text(this, Agents.NAMES[agent] + " ✨", 22,
                Ui.TEXT, true);
        nameRow.addView(name, weight());
        nameRow.addView(badge("● Active", Ui.GREEN));
        t.addView(nameRow);
        t.addView(Ui.text(this, sub, 14, Ui.MUTED, false), mp(2));
        t.addView(badge(accountChip, Ui.TEXT), mp(8));
        row.addView(t, weight());
        card.addView(row);

        LinearLayout stats = Ui.row(this);
        stats.addView(statBox("👁", views, "Views"), weight());
        View gap = new View(this);
        gap.setLayoutParams(new LinearLayout.LayoutParams(
                Ui.dp(this, 10), 1));
        stats.addView(gap);
        stats.addView(statBox("💬", comments, "Comments"), weight());
        card.addView(stats, mp(14));

        LinearLayout btns = Ui.row(this);
        Button upload = Ui.button(this, uploadLabel, bright, bright);
        upload.setTextSize(14);
        upload.setOnClickListener(v -> openAgent(agent, "upload"));
        btns.addView(upload, weight());
        Button comment = Ui.ghost(this, "💬 Comment পড়ো");
        comment.setTextSize(14);
        comment.setOnClickListener(v -> openAgent(agent, null));
        LinearLayout.LayoutParams cp = weight();
        cp.setMargins(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        btns.addView(comment, cp);
        Button report = Ui.ghost(this, "🚩 Report");
        report.setTextSize(14);
        report.setOnClickListener(v -> {
            String line = agent == Agents.ROKI
                    ? Store.metaIgReport(this) : Store.metaFbReport(this);
            toast(line.isEmpty()
                    ? "আগে \"আসল হিসাব টেনে আনো\" চাপুন Boss।" : line);
            if (voice != null && !line.isEmpty()) {
                voice.speak(agent, line, null);
            }
        });
        btns.addView(report, weight());
        card.addView(btns, mp(12));
        return card;
    }

    private LinearLayout statBox(String icon, long value, String label) {
        LinearLayout box = Ui.card(this, Ui.BORDER);
        box.addView(Ui.text(this, icon + "  "
                + (value >= 0 ? String.valueOf(value) : "—"),
                22, Ui.TEXT, true));
        box.addView(Ui.text(this, label, 13, Ui.MUTED, false));
        return box;
    }

    /** Preview 2 bottom: comment reply with Approve / Skip. */
    private LinearLayout commentReplyCard() {
        LinearLayout card = Ui.card(this, Ui.BORDER);
        LinearLayout top = Ui.row(this);
        TextView title = Ui.text(this, "✨ Comment-এর উত্তর", 18,
                Ui.TEXT, true);
        top.addView(title, weight());
        // latest inbox comment from either agent
        List<Social.Comment> fb = Store.commentInbox(this, Agents.BABLU);
        List<Social.Comment> ig = Store.commentInbox(this, Agents.ROKI);
        final int agent = !fb.isEmpty() ? Agents.BABLU : Agents.ROKI;
        List<Social.Comment> inbox = agent == Agents.BABLU ? fb : ig;
        top.addView(badge(inbox.isEmpty() ? "অপেক্ষায় নাই"
                : inbox.size() + "টা অপেক্ষায়", 0xFFFBBF24));
        card.addView(top);
        if (inbox.isEmpty()) {
            card.addView(Ui.text(this,
                    "এখনো কোনো comment পড়া হয় নাই Boss। উপরে "
                            + "\"Comment পড়ো\" চাপলে Roki/Bablu আসল "
                            + "comment এনে উত্তর সাজিয়ে দেবে।",
                    14, Ui.MUTED, false), mp(10));
            return card;
        }
        Social.Comment cm = inbox.get(0);
        card.addView(Ui.text(this, "👤 " + (cm.author.isEmpty()
                        ? "নাম জানা নাই" : cm.author)
                        + "  •  " + (agent == Agents.BABLU
                                ? "Facebook" : "Instagram"),
                15, Agents.COLORS[agent], true), mp(12));
        card.addView(Ui.text(this, cm.displayText(), 16, Ui.TEXT, false),
                mp(6));
        card.addView(badge("✨ AI সাজানো উত্তর • " + Agents.NAMES[agent],
                0xFFF9A8D4), mp(12));
        LinearLayout draft = Ui.card(this, Ui.BORDER);
        draft.addView(Ui.text(this, Social.draftReply(cm, agent),
                16, Ui.TEXT, false));
        card.addView(draft, mp(8));
        LinearLayout btns = Ui.row(this);
        Button approve = Ui.button(this, "✓ Approve", 0xFF14532D, Ui.GREEN);
        approve.setOnClickListener(v -> openAgent(agent, null));
        btns.addView(approve, weight());
        Button skip = Ui.ghost(this, "Skip  →");
        LinearLayout.LayoutParams sp = weight();
        sp.setMargins(Ui.dp(this, 10), 0, 0, 0);
        skip.setOnClickListener(v -> openAgent(agent, null));
        btns.addView(skip, sp);
        card.addView(btns, mp(12));
        TextView note = Ui.text(this,
                "🛡 Approve চাপলে " + Agents.NAMES[agent]
                        + "-র screen-এ উত্তরটা দেখে পাঠাতে পারবেন Boss। "
                        + "Approve ছাড়া কিছুই যাবে না।",
                13, Ui.MUTED, false);
        note.setGravity(Gravity.CENTER);
        card.addView(note, mp(10));
        return card;
    }

    private void openAgent(int agent, String prefill) {
        Intent i = new Intent(this, AgentActivity.class);
        i.putExtra("agent", agent);
        if (prefill != null) i.putExtra("prefill", prefill);
        startActivity(i);
    }

    private void confirmDisconnect() {
        new AlertDialog.Builder(this, R.style.OfficeDialog)
                .setTitle("Disconnect করবেন Boss?")
                .setMessage("Connect-এর token মুছে যাবে। Roki/Bablu তখন "
                        + "পুরনো উপায়ে (screen দেখে) কাজ করবে। "
                        + "আবার Connect করা যাবে যেকোনো সময়।")
                .setPositiveButton("হ্যাঁ, Disconnect", (d, w) -> {
                    Store.metaDisconnect(this);
                    buildUi();
                    toast("Disconnect হয়ে গেছে Boss। Token মুছে দিয়েছি।");
                })
                .setNegativeButton("না", null).show();
    }

    /** Preview 3: permission checklist before Facebook Login. */
    private void showPermission() {
        String id = appIdField == null ? ""
                : appIdField.getText().toString().trim();
        if (!id.isEmpty()) Store.saveMetaAppId(this, id);
        showingPermission = true;
        LinearLayout c = Ui.column(this);
        c.setBackgroundColor(Ui.BG);
        c.setPadding(Ui.dp(this, 18), Ui.dp(this, 16),
                Ui.dp(this, 18), Ui.dp(this, 24));
        LinearLayout top = Ui.row(this);
        Button back = Ui.ghost(this, "‹");
        back.setOnClickListener(v -> buildUi());
        top.addView(back);
        TextView title = Ui.text(this, "Md AI Office", 19, Ui.TEXT, true);
        title.setGravity(Gravity.CENTER);
        top.addView(title, weight());
        top.addView(badge("?", Ui.MUTED));
        c.addView(top);
        Ui.space(c, this, 14);
        LinearLayout stepRow = Ui.row(this);
        stepRow.addView(badge("✓ ধাপ ২ / ৩", 0xFF38BDF8));
        TextView connectLbl = Ui.text(this, "Connect", 15, 0xFF38BDF8, true);
        connectLbl.setGravity(Gravity.END);
        stepRow.addView(connectLbl, weight());
        c.addView(stepRow);
        Ui.space(c, this, 16);

        LinearLayout card = Ui.card(this, FB_BLUE);
        TextView logo = Ui.text(this, "Md", 44, Ui.TEXT, true);
        logo.setGravity(Gravity.CENTER);
        card.addView(logo);
        TextView appName = Ui.text(this, "Md AI Office", 26, Ui.TEXT, true);
        appName.setGravity(Gravity.CENTER);
        card.addView(appName);
        TextView tag = Ui.text(this, "SMART • CREATE • GROW", 12,
                0xFF38BDF8, true);
        tag.setGravity(Gravity.CENTER);
        card.addView(tag, mp(4));
        TextView icons = Ui.text(this, "f   🔗   ◎", 34, Ui.TEXT, true);
        icons.setGravity(Gravity.CENTER);
        card.addView(icons, mp(16));
        TextView ask = Ui.text(this,
                "Md AI Office আপনার Facebook Page আর Instagram "
                        + "পরিচালনা করতে চায়", 20, Ui.TEXT, true);
        ask.setGravity(Gravity.CENTER);
        card.addView(ask, mp(12));
        TextView sub = Ui.text(this,
                "নিচে অনুমতিগুলো দেখে নিন Boss:", 14, Ui.MUTED, false);
        sub.setGravity(Gravity.CENTER);
        card.addView(sub, mp(8));
        card.addView(permRow("📹", FB_BLUE, "Page-এ video upload"), mp(14));
        card.addView(permRow("💬", Ui.VIOLET, "Comment পড়া আর উত্তর"), mp(10));
        card.addView(permRow("📊", 0xFF0E9F6E, "Views report"), mp(10));
        card.addView(permRow("◎", IG_PINK, "Instagram Reel upload"), mp(10));

        Button allow = Ui.button(this, "f   অনুমতি দাও   →",
                FB_BLUE, FB_BLUE);
        allow.setTextSize(19);
        allow.setMinHeight(Ui.dp(this, 64));
        allow.setOnClickListener(v -> {
            String problem = MetaApi.startConnect(this);
            if (!problem.isEmpty()) {
                toast(problem);
                buildUi();
            } else {
                toast("Browser-এ Facebook খুলবে Boss। নিজের account-এ "
                        + "login করে সব অনুমতিতে টিক দিন।");
            }
        });
        card.addView(allow, mp(18));
        Button no = Ui.ghost(this, "না");
        no.setMinHeight(Ui.dp(this, 56));
        no.setOnClickListener(v -> buildUi());
        card.addView(no, mp(10));
        TextView note = Ui.text(this,
                "🛡 Password এখানে না, Facebook-এর নিজের screen-এ "
                        + "login হবে।", 13, Ui.MUTED, false);
        note.setGravity(Gravity.CENTER);
        card.addView(note, mp(14));
        c.addView(card);
        Ui.space(c, this, 12);
        TextView foot = Ui.text(this,
                "আপনার তথ্য নিরাপদ থাকবে • যেকোনো সময় Disconnect "
                        + "করতে পারবেন", 13, Ui.MUTED, false);
        foot.setGravity(Gravity.CENTER);
        c.addView(foot);

        setContentView(Ui.scroll(this, c));
        Ui.polishTree(c);
        Ui.enterAnim(c);
    }

    private View permRow(String icon, int color, String label) {
        LinearLayout row = Ui.card(this, Ui.BORDER);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView ic = Ui.text(this, icon, 20, Color.WHITE, true);
        ic.setGravity(Gravity.CENTER);
        ic.setBackground(Ui.grad(color, color, 14, this));
        ic.setLayoutParams(new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        row.addView(ic);
        TextView l = Ui.text(this, label, 17, Ui.TEXT, false);
        l.setPadding(Ui.dp(this, 14), 0, 0, 0);
        row.addView(l, weight());
        row.addView(Ui.text(this, "✓", 22, Ui.GREEN, true));
        return row;
    }

    private void buildWizard(LinearLayout c) {
        LinearLayout wiz = Ui.card(this, Ui.BORDER);
        wiz.addView(Ui.text(this, "📋 একবারের setup (সহজ ধাপ)", 18,
                Ui.TEXT, true));
        wiz.addView(Ui.text(this,
                "ধাপ ১ — Instagram তৈরি করুন:\n"
                        + "Instagram app > Settings > Account type > "
                        + "Creator (অথবা Business) করুন। তারপর Instagram-টা "
                        + "আপনার Facebook Page-এর সঙ্গে link করুন "
                        + "(Page Settings > Linked accounts, অথবা Instagram "
                        + "Settings > Accounts Centre থেকে)।\n\n"
                        + "ধাপ ২ — Meta developer app বানান (একবার, ফ্রি):\n"
                        + "Browser-এ developers.facebook.com খুলুন > "
                        + "My Apps > Create App > \"Other\" > \"Business\" "
                        + "বেছে নাম দিন (যেমন Md AI Office)। তারপর app-এর "
                        + "ভিতরে \"Facebook Login\" product যোগ করুন।\n\n"
                        + "ধাপ ৩ — Redirect URI বসান:\n"
                        + "Facebook Login > Settings > \"Valid OAuth "
                        + "Redirect URIs\" ঘরে নিচের লেখাটা হুবহু বসিয়ে "
                        + "Save করুন:",
                15, Ui.MUTED, false), mp(10));
        TextView redirect = Ui.text(this, Meta.REDIRECT_URI, 18,
                0xFF38BDF8, true);
        redirect.setBackground(Ui.glass(this, Ui.BORDER));
        redirect.setPadding(Ui.dp(this, 14), Ui.dp(this, 12),
                Ui.dp(this, 14), Ui.dp(this, 12));
        wiz.addView(redirect, mp(10));
        Button copy = Ui.ghost(this, "📋 Redirect URI copy করো");
        copy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(
                        "redirect", Meta.REDIRECT_URI));
            }
            toast("Copy হয়ে গেছে Boss 📋");
        });
        wiz.addView(copy, mp(8));
        wiz.addView(Ui.text(this,
                "\nধাপ ৪ — App ID বসান:\n"
                        + "Developer app-এর উপরে \"App ID\" নামে একটা নম্বর "
                        + "আছে। ওটা নিচের ঘরে বসান। App ID গোপন জিনিস না।\n"
                        + "⚠ \"App Secret\" কখনোই এই অ্যাপে দেবেন না Boss — "
                        + "ওটা লাগবেও না।\n\n"
                        + "ধাপ ৫ — Connect চাপুন:\n"
                        + "উপরের বড় 🔗 বাটনটা চাপুন। Browser-এ Facebook "
                        + "খুলবে, নিজের account-এ login করে Page আর "
                        + "Instagram-এর অনুমতিগুলোতে টিক দিন। হয়ে গেলেই "
                        + "এই অ্যাপে ফিরে আসবে।",
                15, Ui.MUTED, false), mp(6));
        appIdField = Ui.field(this, "Meta App ID (শুধু নম্বর)", false);
        appIdField.setText(Store.metaAppId(this));
        wiz.addView(appIdField, mp(12));
        Button saveId = Ui.ghost(this, "💾 App ID save করো");
        saveId.setOnClickListener(v -> {
            String id = appIdField.getText().toString().trim();
            if (!Meta.validAppId(id)) {
                toast("App ID-টা ঠিক মনে হচ্ছে না Boss — শুধু নম্বর হবে, "
                        + "developers.facebook.com-এ app-এর উপরে দেখুন।");
                return;
            }
            Store.saveMetaAppId(this, id);
            toast("App ID save হয়ে গেছে Boss ✅ এবার Connect চাপুন।");
        });
        wiz.addView(saveId, mp(8));
        Button openDev = Ui.ghost(this, "🌐 developers.facebook.com খোলো");
        openDev.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://developers.facebook.com/apps/")));
            } catch (Exception e) {
                toast("Browser খোলা গেল না Boss।");
            }
        });
        wiz.addView(openDev, mp(8));
        c.addView(wiz);
    }

    private void buildHonestNote(LinearLayout c) {
        LinearLayout note = Ui.card(this, Ui.BORDER);
        note.addView(Ui.text(this, "সৎ কথা Boss", 18, Ui.TEXT, true));
        note.addView(Ui.text(this,
                "• এটা আপনার নিজের Page + নিজের Instagram-এর জন্য। "
                        + "নিজের জিনিসের জন্য Meta-র বাড়তি অনুমতি "
                        + "(App Review) লাগে না। অন্য মানুষের account "
                        + "পরিচালনা করতে গেলে তখন লাগত।\n"
                        + "• Connect-এর মেয়াদ শেষ হলে আবার একবার Connect "
                        + "চাপতে হবে — অ্যাপ নিজেই বলে দেবে।\n"
                        + "• Token শুধু এই ফোনের ভিতরে থাকবে। কাউকে "
                        + "পাঠানো হবে না, দেখানোও হবে না। Disconnect "
                        + "চাপলেই মুছে যাবে।\n"
                        + "• Publish আর reply-তে আপনার Approve লাগবেই। "
                        + "Approve ছাড়া Roki/Bablu কিছুই পাঠাবে না।\n"
                        + "• DM নিজে নিজে পাঠানো যাবে না — Meta-র নিয়মে "
                        + "মানুষ আগে message করলে তবেই উত্তর দেওয়া যায়, "
                        + "তাও আপনার Approve নিয়ে। Guide DM-এর লেখা "
                        + "তৈরি থাকবে, Approve চাপলে copy হয়ে Instagram "
                        + "খুলবে।",
                14, Ui.MUTED, false), mp(8));
        c.addView(note);
    }

    private void refreshStatus() {
        if (statusText != null) statusText.setText(MetaApi.statusBn(this));
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private void handleIntent(Intent intent) {
        if (intent == null || intent.getData() == null) return;
        String url = intent.getData().toString();
        if (!url.startsWith("mdaioffice://auth")) return;
        statusText.setText("⏳ Connect হচ্ছে Boss, একটু অপেক্ষা করুন...");
        MetaApi.handleRedirect(this, url, new MetaApi.Cb<List<Meta.PageInfo>>() {
            @Override public void onOk(List<Meta.PageInfo> pages) {
                main.post(() -> pickPage(pages));
            }
            @Override public void onError(String msg) {
                main.post(() -> {
                    refreshStatus();
                    toast(msg);
                    new AlertDialog.Builder(ConnectActivity.this,
                            R.style.OfficeDialog)
                            .setTitle("Connect হলো না Boss")
                            .setMessage(msg)
                            .setPositiveButton("ঠিক আছে", null)
                            .show();
                });
            }
        });
    }

    private void pickPage(List<Meta.PageInfo> pages) {
        Meta.PageInfo chosen = Meta.choosePage(pages, Store.metaPageId(this));
        if (chosen != null) {
            finishConnect(chosen);
            return;
        }
        String[] names = new String[pages.size()];
        for (int i = 0; i < pages.size(); i++) {
            Meta.PageInfo p = pages.get(i);
            names[i] = p.label()
                    + (p.igUsername.isEmpty() ? "" : "  •  @" + p.igUsername);
        }
        new AlertDialog.Builder(this, R.style.OfficeDialog)
                .setTitle("কোন Page-টা Roki/Bablu দেখবে Boss?")
                .setItems(names, (d, which) -> finishConnect(pages.get(which)))
                .setNegativeButton("পরে করব", (d, w) -> refreshStatus())
                .show();
    }

    private void finishConnect(Meta.PageInfo page) {
        statusText.setText("⏳ Page আর Instagram মেলাচ্ছি Boss...");
        MetaApi.selectPage(this, page, new MetaApi.Cb<String>() {
            @Override public void onOk(String note) {
                main.post(() -> {
                    buildUi(); // switch to Connected dashboard (preview 2)
                    new AlertDialog.Builder(ConnectActivity.this,
                            R.style.OfficeDialog)
                            .setTitle("Connect হয়ে গেছে 🎉")
                            .setMessage(note)
                            .setPositiveButton("বাহ!", null)
                            .show();
                    if (voice != null) {
                        voice.speak(Agents.BABLU,
                                "Boss, connect হয়ে গেছে! এখন থেকে Facebook "
                                        + "আমি আর Instagram Roki নিজেরাই "
                                        + "দেখব। Publish আর reply-তে আপনার "
                                        + "Approve লাগবে।", null);
                    }
                });
            }
            @Override public void onError(String msg) {
                main.post(() -> {
                    refreshStatus();
                    toast(msg);
                });
            }
        });
    }
}
