package com.nova.ai;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.AlarmClock;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * NOVA AI v2 hub screens, opened with extra "screen":
 * memory | notes | tasks | reminders | history | tools
 * (tools = calculator + timer + stopwatch).
 * All data is local (Store). Same red/black glass style as Home.
 */
public class HubActivity extends Activity {

    private String screen;
    private LinearLayout root;
    private LinearLayout listBox;
    private EditText input;

    // Stopwatch state
    private TextView swLabel;
    private long swStart = 0, swElapsed = 0;
    private boolean swRunning = false;
    private final Handler handler = new Handler();
    private final Runnable swTick = new Runnable() {
        @Override public void run() {
            if (swRunning && swLabel != null) {
                swLabel.setText(formatMs(swElapsed + SystemClock.elapsedRealtime() - swStart));
                handler.postDelayed(this, 50);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_hub);
        screen = getIntent().getStringExtra("screen");
        if (screen == null) screen = "memory";
        root = findViewById(R.id.hubRoot);
        build();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private TextView label(String text, int sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(tv.getTypeface(), android.graphics.Typeface.BOLD);
        return tv;
    }

    private Button glassBtn(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        b.setBackgroundResource(R.drawable.glass_card);
        return b;
    }

    private String title() {
        switch (screen) {
            case "notes": return "📝 Notes — নোট";
            case "tasks": return "✅ Tasks — কাজের লিস্ট";
            case "reminders": return "⏰ Reminders — মনে করিয়ে দাও";
            case "history": return "🕘 Chat History";
            case "tools": return "🧮 Tools — হিসাব / টাইমার";
            case "routines": return "🔁 Routines — প্রতিদিনের কাজ";
            default: return "🧠 Memory — NOVA যা মনে রেখেছে";
        }
    }

    private String subtitle() {
        switch (screen) {
            case "notes": return "নোট লেখো, চাপ দিলে বদলানো যাবে";
            case "tasks": return "কাজ শেষ হলে টিক দাও";
            case "reminders": return "সময় হলে notification আসবে";
            case "history": return "আগের কথাবার্তা — ফোনেই সেভ থাকে";
            case "tools": return "Calculator • Timer • Stopwatch";
            case "routines": return "নির্দিষ্ট সময়ে প্রতিদিন: briefing / কথা / অ্যাপ / reminder";
            default: return "চ্যাটে বলো: \"মনে রাখো ...\" — উত্তর দেওয়ার সময় NOVA এগুলো ব্যবহার করে";
        }
    }

    private void build() {
        root.removeAllViews();

        // Header: back + title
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
        titles.addView(label(title(), 24, Color.WHITE, true));
        titles.addView(label(subtitle(), 13, 0xFFC9A3AB, false));
        head.addView(titles);
        root.addView(head);

        if (screen.equals("tools")) {
            buildTools();
            return;
        }
        if (screen.equals("routines")) {
            buildRoutines();
            return;
        }

        // Input row (not for history; reminders use date/time picker button)
        if (!screen.equals("history")) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(0, dp(18), 0, dp(6));
            row.setLayoutParams(rlp);

            input = new EditText(this);
            input.setHint(screen.equals("reminders") ? "কী মনে করিয়ে দেব?"
                    : screen.equals("tasks") ? "নতুন কাজ লেখো..."
                    : screen.equals("notes") ? "নতুন নোট লেখো..."
                    : "NOVA-কে মনে রাখতে বলো...");
            input.setTextColor(Color.WHITE);
            input.setHintTextColor(0xFF9A7B82);
            input.setBackgroundResource(R.drawable.field_bg);
            input.setPadding(dp(16), dp(14), dp(16), dp(14));
            input.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(input);

            Button add = glassBtn(screen.equals("reminders") ? "⏰ সময় বাছো" : "➕ যোগ করো");
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(52));
            alp.setMargins(dp(10), 0, 0, 0);
            add.setLayoutParams(alp);
            add.setPadding(dp(16), 0, dp(16), 0);
            add.setOnClickListener(v -> onAdd());
            row.addView(add);
            root.addView(row);
        } else {
            Button clear = glassBtn("🗑 সব history মুছে ফেলো");
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
            clp.setMargins(0, dp(18), 0, dp(6));
            clear.setLayoutParams(clp);
            clear.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("Chat history মুছবে?")
                    .setMessage("সব পুরনো কথাবার্তা মুছে যাবে।")
                    .setPositiveButton("মুছো", (d, w) -> { Store.clearChat(this); refresh(); })
                    .setNegativeButton("না", null).show());
            root.addView(clear);
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox);
        root.addView(scroll);

        refresh();
    }

    private String storeKey() {
        switch (screen) {
            case "notes": return Store.NOTES;
            case "tasks": return Store.TASKS;
            case "reminders": return Store.REMINDERS;
            case "history": return Store.CHAT;
            default: return Store.MEMORIES;
        }
    }

    private void onAdd() {
        String text = input.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "আগে কিছু লেখো", Toast.LENGTH_SHORT).show();
            return;
        }
        if (screen.equals("reminders")) {
            pickDateTime(text);
        } else {
            Store.add(this, storeKey(), text, 0);
            input.setText("");
            refresh();
        }
    }

    private void pickDateTime(String text) {
        Calendar now = Calendar.getInstance();
        new DatePickerDialog(this, (view, y, m, d) -> {
            new TimePickerDialog(this, (v2, hh, mm) -> {
                Calendar when = Calendar.getInstance();
                when.set(y, m, d, hh, mm, 0);
                when.set(Calendar.MILLISECOND, 0);
                if (when.getTimeInMillis() <= System.currentTimeMillis()) {
                    Toast.makeText(this, "ওই সময়টা তো পেরিয়ে গেছে — সামনের সময় বাছো", Toast.LENGTH_LONG).show();
                    return;
                }
                askNotificationPermission();
                JSONObject item = Store.add(this, Store.REMINDERS, text, when.getTimeInMillis());
                Reminders.schedule(this, item.optLong("id"), text, when.getTimeInMillis());
                input.setText("");
                Toast.makeText(this, "⏰ Reminder সেট হয়েছে", Toast.LENGTH_SHORT).show();
                refresh();
            }, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), false).show();
        }, now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH)).show();
    }

    private void askNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 9);
        }
    }

    private void refresh() {
        if (listBox == null) return;
        listBox.removeAllViews();
        JSONArray arr = Store.list(this, storeKey());
        if (arr.length() == 0) {
            TextView empty = label(screen.equals("history")
                    ? "এখনো কোনো কথাবার্তা সেভ হয়নি।"
                    : "এখনো কিছু নেই — উপরে লিখে যোগ করো, অথবা চ্যাটে বলো।",
                    15, 0xFFC9A3AB, false);
            empty.setPadding(dp(6), dp(24), dp(6), 0);
            listBox.addView(empty);
            return;
        }
        // Newest first (history: oldest first, like a conversation)
        boolean history = screen.equals("history");
        for (int n = 0; n < arr.length(); n++) {
            int i = history ? n : arr.length() - 1 - n;
            JSONObject o = arr.optJSONObject(i);
            if (o != null) listBox.addView(rowView(i, o));
        }
    }

    private View rowView(final int index, JSONObject o) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.glass_card);
        row.setPadding(dp(16), dp(14), dp(12), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, dp(6));
        row.setLayoutParams(lp);

        if (screen.equals("tasks")) {
            CheckBox cb = new CheckBox(this);
            cb.setChecked(o.optBoolean("done"));
            cb.setButtonTintList(android.content.res.ColorStateList.valueOf(0xFFFF2B40));
            cb.setOnCheckedChangeListener((b, checked) -> {
                JSONArray all = Store.list(this, Store.TASKS);
                for (int i = 0; i < all.length(); i++) {
                    JSONObject it = all.optJSONObject(i);
                    if (it != null && it.optLong("id") == o.optLong("id")) {
                        Store.setDone(this, Store.TASKS, i, checked); break;
                    }
                }
                refresh();
            });
            row.addView(cb);
        }

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        String main;
        String sub = "";
        if (screen.equals("history")) {
            main = (o.optBoolean("user") ? "🧑 তুমি: " : "🔴 NOVA: ") + o.optString("text");
            sub = new SimpleDateFormat("dd MMM, hh:mm a", Locale.US)
                    .format(new Date(o.optLong("ts")));
        } else {
            main = o.optString("text");
            if (screen.equals("reminders")) {
                sub = "⏰ " + new SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US)
                        .format(new Date(o.optLong("when")));
            } else {
                sub = new SimpleDateFormat("dd MMM, hh:mm a", Locale.US)
                        .format(new Date(o.optLong("ts")));
            }
        }
        TextView tv = label(main, 16, Color.WHITE, false);
        if (screen.equals("tasks") && o.optBoolean("done")) {
            tv.setPaintFlags(tv.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            tv.setTextColor(0xFF9A7B82);
        }
        texts.addView(tv);
        if (!sub.isEmpty()) texts.addView(label(sub, 12, 0xFFC9A3AB, false));
        row.addView(texts);

        if (!screen.equals("history")) {
            TextView del = label("✕", 18, 0xFFFF5A6A, true);
            del.setPadding(dp(12), dp(6), dp(8), dp(6));
            del.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("মুছে দেবে?").setMessage(o.optString("text"))
                    .setNegativeButton("না", null)
                    .setPositiveButton("হ্যাঁ, মুছো", (d, w) -> {
                        if (screen.equals("reminders")) Reminders.cancel(this, o.optLong("id"));
                        Store.removeById(this, storeKey(), o.optLong("id"));
                        refresh();
                    }).show());
            row.addView(del);

            // Tap to edit (notes / memory / tasks)
            if (!screen.equals("reminders")) {
                row.setOnClickListener(v -> editDialog(o.optLong("id"), o.optString("text")));
            }
        }
        return row;
    }

    private void editDialog(final long id, String current) {
        EditText box = new EditText(this);
        box.setText(current);
        box.setSelection(current.length());
        new AlertDialog.Builder(this)
                .setTitle("বদলাও")
                .setView(box)
                .setPositiveButton("সেভ", (d, w) -> {
                    String t = box.getText().toString().trim();
                    if (!t.isEmpty()) {
                        JSONArray all = Store.list(this, storeKey());
                        for (int i = 0; i < all.length(); i++) {
                            JSONObject it = all.optJSONObject(i);
                            if (it != null && it.optLong("id") == id) {
                                Store.setText(this, storeKey(), i, t); break;
                            }
                        }
                        refresh();
                    }
                })
                .setNegativeButton("বাতিল", null)
                .show();
    }

    // ---------- Tools: calculator / timer / stopwatch ----------
    // ---------- v3.2: routines ----------
    private void buildRoutines() {
        Button add = glassBtn("➕ নতুন routine যোগ করো");
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(54));
        alp.setMargins(0, dp(18), 0, dp(6));
        add.setLayoutParams(alp);
        add.setOnClickListener(v -> addRoutineDialog());
        root.addView(add);
        TextView hint = label("উদাহরণ: প্রতিদিন সকাল ৭টায় briefing, রাত ১০টায় 'ঘুমানোর সময়' বলবে, "
                + "সকাল ৯টায় YouTube খুলবে (notification-এ চাপ দিলে)।", 13, 0xFFC9A3AB, false);
        hint.setPadding(0, dp(4), 0, dp(8));
        root.addView(hint);
        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox);
        root.addView(scroll);
        refreshRoutines();
    }

    private void addRoutineDialog() {
        String[] actions = {"☀️ Daily briefing", "🔊 কথা বলবে (নিজের লেখা)",
                "📱 অ্যাপ খুলবে", "⏰ Reminder"};
        String[] keys = {"briefing", "speak", "open", "reminder"};
        new AlertDialog.Builder(this)
                .setTitle("Routine-এ কী হবে?")
                .setItems(actions, (d, which) -> {
                    String action = keys[which];
                    if (action.equals("briefing")) {
                        pickRoutineTime(action, "", "Daily briefing");
                    } else {
                        EditText box = new EditText(this);
                        box.setHint(action.equals("open") ? "অ্যাপের নাম, যেমন YouTube"
                                : action.equals("speak") ? "NOVA কী বলবে?"
                                : "কী মনে করিয়ে দেবে?");
                        box.setTextColor(Color.WHITE);
                        box.setHintTextColor(0xFF9A7B82);
                        new AlertDialog.Builder(this)
                                .setTitle(actions[which])
                                .setView(box)
                                .setPositiveButton("সময় বাছো", (d2, w2) -> {
                                    String payload = box.getText().toString().trim();
                                    if (payload.isEmpty()) {
                                        Toast.makeText(this, "আগে লেখো", Toast.LENGTH_SHORT).show();
                                        return;
                                    }
                                    pickRoutineTime(action, payload, payload);
                                })
                                .setNegativeButton("না", null)
                                .show();
                    }
                })
                .show();
    }

    private void pickRoutineTime(String action, String payload, String labelText) {
        Calendar now = Calendar.getInstance();
        new TimePickerDialog(this, (v, hh, mm) -> {
            askNotificationPermission();
            Routines.add(this, labelText, hh, mm, action, payload);
            Toast.makeText(this, "🔁 Routine সেট হয়েছে — প্রতিদিন "
                    + String.format(Locale.US, "%02d:%02d", hh, mm), Toast.LENGTH_LONG).show();
            refreshRoutines();
        }, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), false).show();
    }

    private void refreshRoutines() {
        if (listBox == null) return;
        listBox.removeAllViews();
        JSONArray arr = Store.list(this, Store.ROUTINES);
        if (arr.length() == 0) {
            TextView empty = label("এখনো কোনো routine নেই। উপরের বাটনে যোগ করো, "
                    + "অথবা চ্যাটে বলো: প্রতিদিন সকাল ৭টায় ব্রিফিং দাও", 14, 0xFFC9A3AB, false);
            empty.setPadding(dp(6), dp(18), dp(6), dp(6));
            listBox.addView(empty);
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            final int index = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundResource(R.drawable.glass_card);
            row.setPadding(dp(14), dp(10), dp(10), dp(10));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(0, dp(5), 0, dp(5));
            row.setLayoutParams(rlp);
            CheckBox on = new CheckBox(this);
            on.setChecked(o.optBoolean("enabled", true));
            on.setButtonTintList(android.content.res.ColorStateList.valueOf(0xFFFF2B40));
            on.setOnCheckedChangeListener((b, checked) -> {
                try {
                    JSONArray all = Store.list(this, Store.ROUTINES);
                    JSONObject item = null;
                    for (int j = 0; j < all.length(); j++) {
                        JSONObject it = all.optJSONObject(j);
                        if (it != null && it.optLong("id") == o.optLong("id")) item = it;
                    }
                    if (item != null) {
                        item.put("enabled", checked);
                        Store.save(this, Store.ROUTINES, all);
                        if (checked) Routines.schedule(this, item);
                        else Routines.cancel(this, item);
                    }
                } catch (Exception ignored) { }
            });
            row.addView(on);
            String when = String.format(Locale.US, "%02d:%02d",
                    o.optInt("hour", 7), o.optInt("minute", 0));
            TextView tv = label("🕐 " + when + "  " + Routines.actionLabel(o.optString("action"))
                    + "\n" + o.optString("text"), 15, Color.WHITE, false);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(tv);
            Button del = glassBtn("🗑");
            del.setLayoutParams(new LinearLayout.LayoutParams(dp(52), dp(48)));
            del.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("Routine মুছবে?").setMessage(o.optString("text"))
                    .setNegativeButton("না", null)
                    .setPositiveButton("হ্যাঁ, মুছো", (d, w) -> {
                        Routines.cancel(this, o);
                        Store.removeById(this, Store.ROUTINES, o.optLong("id"));
                        refreshRoutines();
                    }).show());
            row.addView(del);
            listBox.addView(row);
        }
    }

    private void buildTools() {
        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(col);
        root.addView(scroll);

        // Calculator
        TextView calcTitle = label("🧮 Calculator — হিসাব", 19, 0xFFFF5A6A, true);
        calcTitle.setPadding(0, dp(20), 0, dp(10));
        col.addView(calcTitle);
        final EditText expr = new EditText(this);
        expr.setHint("যেমন: 250 + 175 × 2");
        expr.setTextColor(Color.WHITE);
        expr.setHintTextColor(0xFF9A7B82);
        expr.setBackgroundResource(R.drawable.field_bg);
        expr.setPadding(dp(16), dp(16), dp(16), dp(16));
        expr.setTextSize(20);
        col.addView(expr);
        final TextView calcOut = label("", 22, Color.WHITE, true);
        calcOut.setPadding(dp(4), dp(12), 0, dp(4));
        col.addView(calcOut);
        String[] keys = {"7", "8", "9", "÷", "4", "5", "6", "×",
                "1", "2", "3", "-", "0", ".", "=", "+"};
        for (int r = 0; r < 4; r++) {
            LinearLayout kr = new LinearLayout(this);
            kr.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 4; c++) {
                final String k = keys[r * 4 + c];
                Button b = glassBtn(k);
                b.setTextSize(20);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, dp(58), 1f);
                blp.setMargins(dp(4), dp(4), dp(4), dp(4));
                b.setLayoutParams(blp);
                b.setOnClickListener(v -> {
                    if (k.equals("=")) {
                        try {
                            double val = Calc.eval(expr.getText().toString());
                            calcOut.setText("= " + Calc.pretty(val));
                        } catch (Exception e) {
                            calcOut.setText("হিসাবটা বুঝলাম না — আবার দেখো");
                        }
                    } else {
                        expr.append(k);
                    }
                });
                kr.addView(b);
            }
            col.addView(kr);
        }
        Button clearCalc = glassBtn("C — মুছো");
        clearCalc.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(50)));
        clearCalc.setOnClickListener(v -> { expr.setText(""); calcOut.setText(""); });
        col.addView(clearCalc);

        // Timer
        TextView timerTitle = label("⏲ Timer — টাইমার", 19, 0xFFFF5A6A, true);
        timerTitle.setPadding(0, dp(26), 0, dp(10));
        col.addView(timerTitle);
        LinearLayout tRow = new LinearLayout(this);
        tRow.setOrientation(LinearLayout.HORIZONTAL);
        final EditText mins = new EditText(this);
        mins.setHint("কত মিনিট?");
        mins.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        mins.setTextColor(Color.WHITE);
        mins.setHintTextColor(0xFF9A7B82);
        mins.setBackgroundResource(R.drawable.field_bg);
        mins.setPadding(dp(16), dp(14), dp(16), dp(14));
        mins.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        tRow.addView(mins);
        Button tStart = glassBtn("▶ টাইমার চালু");
        LinearLayout.LayoutParams tslp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(52));
        tslp.setMargins(dp(10), 0, 0, 0);
        tStart.setLayoutParams(tslp);
        tStart.setPadding(dp(16), 0, dp(16), 0);
        tStart.setOnClickListener(v -> {
            try {
                int m = Integer.parseInt(mins.getText().toString().trim());
                if (m <= 0) throw new Exception();
                Intent i = new Intent(AlarmClock.ACTION_SET_TIMER);
                i.putExtra(AlarmClock.EXTRA_LENGTH, m * 60);
                i.putExtra(AlarmClock.EXTRA_MESSAGE, "NOVA Timer");
                i.putExtra(AlarmClock.EXTRA_SKIP_UI, false);
                startActivity(i);
            } catch (Exception e) {
                Toast.makeText(this, "মিনিটের সংখ্যা লেখো", Toast.LENGTH_SHORT).show();
            }
        });
        tRow.addView(tStart);
        col.addView(tRow);

        // Stopwatch
        TextView swTitle = label("⏱ Stopwatch", 19, 0xFFFF5A6A, true);
        swTitle.setPadding(0, dp(26), 0, dp(6));
        col.addView(swTitle);
        swLabel = label("00:00.0", 44, Color.WHITE, true);
        swLabel.setGravity(Gravity.CENTER);
        col.addView(swLabel);
        LinearLayout swRow = new LinearLayout(this);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        final Button swBtn = glassBtn("▶ শুরু");
        swBtn.setLayoutParams(new LinearLayout.LayoutParams(0, dp(54), 1f));
        swBtn.setOnClickListener(v -> {
            if (swRunning) {
                swElapsed += SystemClock.elapsedRealtime() - swStart;
                swRunning = false;
                swBtn.setText("▶ আবার শুরু");
            } else {
                swStart = SystemClock.elapsedRealtime();
                swRunning = true;
                swBtn.setText("⏸ থামাও");
                handler.post(swTick);
            }
        });
        swRow.addView(swBtn);
        Button swReset = glassBtn("↺ Reset");
        LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(0, dp(54), 1f);
        srlp.setMargins(dp(10), 0, 0, 0);
        swReset.setLayoutParams(srlp);
        swReset.setOnClickListener(v -> {
            swRunning = false;
            swElapsed = 0;
            swBtn.setText("▶ শুরু");
            if (swLabel != null) swLabel.setText("00:00.0");
        });
        swRow.addView(swReset);
        col.addView(swRow);
    }

    private String formatMs(long ms) {
        long totalSec = ms / 1000;
        return String.format(Locale.US, "%02d:%02d.%d",
                totalSec / 60, totalSec % 60, (ms % 1000) / 100);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(swTick);
        super.onDestroy();
    }
}
