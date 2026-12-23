package com.nova.ai;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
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

import java.io.InputStream;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * NOVA AI v3.3 — Menu + the 8 new useful features (Md asked: menu-তে add).
 * Screens: menu | expenses | post | prayer | english | cleaner | notification
 * QR + Screenshot open through MainActivity (camera/gallery + Gemini vision).
 * Red/black glass style, plain Java, no external libraries.
 */
public class FeaturesActivity extends Activity {

    private String screen;
    private LinearLayout root;
    private TextToSpeech tts;
    private final Random rnd = new Random();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_hub);
        screen = savedInstanceState != null ? savedInstanceState.getString("screen") : getIntent().getStringExtra("screen");
        if (screen == null) screen = "menu";
        root = findViewById(R.id.hubRoot);
        tts = new TextToSpeech(this, s -> {
            if (s == TextToSpeech.SUCCESS) {
                try { tts.setLanguage(Locale.US); } catch (Exception ignored) { }
            }
        });
        build();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out); out.putString("screen", screen);
    }
    @Override public void onBackPressed() {
        if (!"menu".equals(screen)) { screen = "menu"; build(); }
        else super.onBackPressed();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions,
                grantResults);
        // v4.3: refresh permission status after Allow/deny.
        if ("handsfree".equals(screen) || "setup".equals(screen) || "voicenotes".equals(screen)) build();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Back from phone Accessibility settings: refresh on/off status.
        if ("appcontrol".equals(screen) || "messages".equals(screen)
                || "twostranger".equals(screen)
                || "handsfree".equals(screen) || "voicenotes".equals(screen)
                || "commandroutines".equals(screen) || "smart".equals(screen)
                || "setup".equals(screen)) build();
    }

    @Override
    protected void onDestroy() {
        if (tts != null) { try { tts.stop(); tts.shutdown(); } catch (Exception ignored) { } }
        super.onDestroy();
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private TextView label(String text, int sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text); tv.setTextSize(sp); tv.setTextColor(color);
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

    private void copy(String label, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(label, text));
        Toast.makeText(this, "Copy হলো ✓", Toast.LENGTH_SHORT).show();
    }

    private String title() {
        switch (screen) {
            case "expenses": return "💰 খরচের হিসাব";
            case "post": return "🎬 Post Helper";
            case "prayer": return "🕌 নামাজের সময়";
            case "english": return "🇬🇧 English শেখা";
            case "cleaner": return "🧹 Phone Cleaner";
            case "notification": return "🔔 Notification Reader";
            case "personality": return "🎭 Personality মোড";
            case "appcontrol": return "🖐 অ্যাপ কন্ট্রোল";
            case "messages": return "💬 মেসেজ সহকারী";
            case "twostranger": return "👋 Two Stranger চ্যাট";
            case "handsfree": return "🎙 Hands-free control";
            case "alwayson": return "🎙 সবসময় শুনবে";
            case "setup": return "✅ Setup চেক";
            case "voicenotes": return "🎙 Voice Notes";
            case "commandroutines": return "🔁 Command Routines";
            case "smart": return "🧠 Smart বোঝা + ফোনের অবস্থা";
            default: return "☰ Menu — সব Feature";
        }
    }

    private String subtitle() {
        switch (screen) {
            case "expenses": return "বললেই হিসাব — মাস শেষে মোট";
            case "post": return "Title / Description / Tags / Pinned comment";
            case "prayer": return "ফোনেই হিসাব, internet লাগে না";
            case "english": return "প্রতিদিন নতুন শব্দ + quiz";
            case "cleaner": return "বড় file আর duplicate খুঁজে দেবে — delete তুমি নিজে করবে";
            case "notification": return "কে মেসেজ পাঠালো মুখে বলবে";
            case "personality": return "উত্তর আর গলার style দুটোই বদলাবে";
            case "appcontrol": return "অন্য অ্যাপের ভিতরে ঢুকে কাজ করবে";
            case "messages": return "মেসেজ পড়বে, তুমি বললেই উত্তর লিখবে";
            case "twostranger": return "NOVA সাহায্য করবে, পাঠানো তোমার অনুমতিতে";
            case "handsfree": return "মোবাইল না ধরে মুখে বলে গান, টর্চ, volume, lock";
            case "alwayson": return "অ্যাপের বাইরেও শুনবে — সরাসরি বললেই হবে";
            case "setup": return "কোন permission বাকি আছে, এক স্ক্রিনে";
            case "voicenotes": return "রেকর্ড, শোনো, পড়ো — delete-এ অনুমতি লাগবে";
            case "commandroutines": return "এক নামে অনেক কাজ পরপর";
            case "smart": return "Gemini intent, battery/storage, find-my-phone";
            default: return "Tap করলেই খুলবে — voice বলতে হবে না";
        }
    }

    private ScrollView scrollWith(LinearLayout box) {
        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        sv.addView(box);
        return sv;
    }

    private void build() {
        root.removeAllViews();
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = label("←", 24, Color.WHITE, true);
        back.setBackgroundResource(R.drawable.glass_card);
        back.setGravity(Gravity.CENTER);
        back.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        back.setOnClickListener(v -> {
            if (screen.equals("menu")) finish();
            else { screen = "menu"; build(); }
        });
        head.addView(back);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMargins(dp(14), 0, 0, 0);
        titles.setLayoutParams(tlp);
        titles.addView(label(title(), 26, Color.WHITE, true));
        titles.addView(label(subtitle(), 14, 0xFFD9B8BF, false));
        head.addView(titles);
        root.addView(head);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(16), 0, dp(16));
        root.addView(scrollWith(box));

        switch (screen) {
            case "expenses": buildExpenses(box); break;
            case "post": buildPost(box); break;
            case "prayer": buildPrayer(box); break;
            case "english": buildEnglish(box); break;
            case "cleaner": buildCleaner(box); break;
            case "notification": buildNotification(box); break;
            case "personality": buildPersonality(box); break;
            case "appcontrol": buildAppControl(box); break;
            case "messages": buildMessages(box); break;
            case "twostranger": buildTwoStranger(box); break;
            case "handsfree": buildHandsFree(box); break;
            case "alwayson": buildAlwaysOn(box); break;
            case "setup": buildSetup(box); break;
            case "voicenotes": buildVoiceNotes(box); break;
            case "commandroutines": buildCommandRoutines(box); break;
            case "smart": buildSmart(box); break;
            default: buildMenu(box); break;
        }
        Ui.polishTree(root);
        Ui.animateIn(root);
    }

    private void openScreen(String s) { screen = s; build(); }

    private void openHub(String s) {
        Intent i = new Intent(this, HubActivity.class);
        i.putExtra("screen", s);
        startActivity(i);
    }

    private void openMainAction(String action) {
        Intent i = new Intent(this, MainActivity.class);
        i.putExtra("nova_action", action);
        i.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(i);
        finish();
    }

    // ---------- Menu grid ----------
    private void buildMenu(LinearLayout box) {
        // v3.5 (Md): Home message bar moved into Menu
        box.addView(label("💬 NOVA-কে মেসেজ লেখো", 16, 0xFFFF5A6A, true));
        LinearLayout msgRow = new LinearLayout(this);
        msgRow.setOrientation(LinearLayout.HORIZONTAL);
        msgRow.setGravity(Gravity.CENTER_VERTICAL);
        msgRow.setBackgroundResource(R.drawable.input_bg);
        msgRow.setPadding(dp(16), dp(6), dp(6), dp(6));
        LinearLayout.LayoutParams mrLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(60));
        mrLp.setMargins(0, dp(8), 0, dp(16));
        msgRow.setLayoutParams(mrLp);
        final EditText msgInput = new EditText(this);
        msgInput.setHint("Type a message...");
        msgInput.setTextColor(Color.WHITE);
        msgInput.setHintTextColor(0xFFB08D96);
        msgInput.setBackground(null);
        msgInput.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        msgRow.addView(msgInput);
        TextView msgSend = label("➤", 20, Color.WHITE, true);
        msgSend.setGravity(Gravity.CENTER);
        msgSend.setBackgroundResource(R.drawable.send_circle);
        msgSend.setLayoutParams(new LinearLayout.LayoutParams(dp(46), dp(46)));
        msgSend.setOnClickListener(v -> {
            String t = msgInput.getText().toString().trim();
            if (t.isEmpty()) { Toast.makeText(this, "আগে কিছু লেখো", Toast.LENGTH_SHORT).show(); return; }
            Intent i = new Intent(this, MainActivity.class);
            i.putExtra("nova_action", "message");
            i.putExtra("nova_message", t);
            i.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
            finish();
        });
        msgRow.addView(msgSend);
        box.addView(msgRow);

        // v4.9: Menu grouped by purpose (not version history),
        // every feature still here, no NEW tags shouting.
        box.addView(Ui.section(this, "🎬 YouTube ও ভিডিও"));
        addGrid(box, new String[][]{
            {"🎬", "AI Video Generator", "videogen"},
            {"🗂", "আমার বানানো ভিডিও", "videohistory"},
            {"🎞", "Post Helper", "post"},
            {"🎨", "ছবি বানাও", "imagegen"},
        }, true);
        box.addView(Ui.section(this, "🎙 কণ্ঠ ও Voice"));
        addGrid(box, new String[][]{
            {"🔴", "সবসময় শুনবে", "alwayson"},
            {"🎙", "কণ্ঠ স্টুডিও", "voicestudio"},
            {"🗂", "জমা (তৈরি ফাইল)", "studiojoma"},
            {"📞", "Voice Call", "voicecall"},
            {"🎤", "Voice", "voice"},
            {"🎙", "Voice Notes", "voicenotes"},
            {"🎭", "Personality", "personality"},
        }, true);
        box.addView(Ui.section(this, "💬 মেসেজ ও অ্যাপ"));
        addGrid(box, new String[][]{
            {"💬", "মেসেজ সহকারী", "messages"},
            {"👋", "Two Stranger চ্যাট", "twostranger"},
            {"🖐", "অ্যাপ কন্ট্রোল", "appcontrol"},
            {"🎙", "Hands-free control", "handsfree"},
            {"🔔", "Notification", "notification"},
            {"💬", "AI Chat", "chat"},
        }, false);
        box.addView(Ui.section(this, "🎯 বড় কাজ ও Smart"));
        addGrid(box, new String[][]{
            {"🎯", "বড় কাজ", "bigtask"},
            {"🔁", "Command Routines", "commandroutines"},
            {"🧠", "Smart বোঝা", "smart"},
            {"🔁", "Routines", "routines"},
            {"☀️", "আজকের ব্রিফিং", "briefing"},
            {"🌦", "আবহাওয়া", "weather"},
        }, false);
        box.addView(Ui.section(this, "🧠 মনে রাখা ও দেখা"));
        addGrid(box, new String[][]{
            {"🧠", "Memory", "memory"},
            {"📝", "Notes", "notes"},
            {"✅", "Tasks", "tasks"},
            {"⏰", "Reminders", "reminders"},
            {"🕘", "History", "history"},
            {"🧠", "মনে রাখো...", "remember"},
            {"👁", "ছবি দেখো", "vision"},
            {"🖼", "Screen বোঝাও", "screen"},
            {"📄", "ফাইল পড়ো", "file"},
            {"📷", "QR Scan", "qr"},
            {"🖼", "Screenshot", "screenshot"},
        }, false);
        box.addView(Ui.section(this, "🛠 আরও কাজে লাগবে"));
        addGrid(box, new String[][]{
            {"💰", "খরচের হিসাব", "expenses"},
            {"🕌", "নামাজের সময়", "prayer"},
            {"🇬🇧", "English শেখা", "english"},
            {"🧹", "Phone Cleaner", "cleaner"},
            {"🧮", "Tools / হিসাব", "tools"},
        }, false);
        box.addView(Ui.section(this, "⚙ সেটআপ"));
        addGrid(box, new String[][]{
            {"✅", "Setup চেক", "setup"},
            {"🔴", "Floating Orb", "floating"},
            {"⚙", "Settings", "settings"},
        }, false);
    }

    private void addGrid(LinearLayout box, String[][] items, boolean highlight) {
        for (int r = 0; r < items.length; r += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 2 && r + c < items.length; c++) {
                final String[] it = items[r + c];
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.HORIZONTAL);
                card.setGravity(Gravity.CENTER_VERTICAL);
                card.setBackground(Ui.glass(this, 22, highlight));
                card.setElevation(dp(3));
                Ui.pressable(card, 22);
                card.setPadding(dp(16), dp(14), dp(12), dp(14));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(78), 1f);
                lp.setMargins(dp(5), dp(5), dp(5), dp(5));
                card.setLayoutParams(lp);
                TextView icon = label(it[0], 26, Color.WHITE, false);
                icon.setGravity(Gravity.CENTER);
                card.addView(icon);
                TextView name = label(it[1], 15, Color.WHITE, true);
                name.setMaxLines(2);
                name.setPadding(dp(12), 0, 0, 0);
                card.addView(name);
                card.setContentDescription(it[1]);
                card.setOnClickListener(v -> onMenuTap(it[2]));
                row.addView(card);
            }
            if (items.length % 2 == 1 && r + 1 >= items.length) {
                View spacer = new View(this);
                spacer.setLayoutParams(new LinearLayout.LayoutParams(0, dp(78), 1f));
                row.addView(spacer);
            }
            box.addView(row);
        }
    }

    private void onMenuTap(String key) {
        switch (key) {
            case "qr": openMainAction("qr"); break;
            case "screenshot": openMainAction("screenshot"); break;
            case "chat": openMainAction("chat"); break;
            case "voice": openMainAction("voice"); break;
            case "vision": openMainAction("vision"); break;
            case "bigtask":
                startActivity(new Intent(this, BigTaskActivity.class));
                break;
            case "voicecall":
                startActivity(new Intent(this, VoiceConversationActivity.class));
                break;
            case "videogen":
                startActivity(new Intent(this, VideoGenActivity.class));
                break;
            case "videohistory": {
                Intent vi = new Intent(this, VideoGenActivity.class);
                vi.putExtra("history_only", true);
                startActivity(vi);
                break;
            }
            case "voicestudio":
                startActivity(new Intent(this, VoiceStudioActivity.class));
                break;
            case "studiojoma": {
                Intent si = new Intent(this, VoiceStudioActivity.class);
                si.putExtra("screen", "joma");
                startActivity(si);
                break;
            }
            case "screen": openMainAction("screen"); break;
            case "briefing": case "remember": case "weather":
            case "imagegen": case "file":
                openMainAction(key); break;
            case "floating": case "settings":
                startActivity(new Intent(this, SettingsActivity.class)); break;
            case "memory": case "notes": case "tasks":
            case "reminders": case "routines": case "tools": case "history":
                openHub(key); break;
            default: openScreen(key); break;
        }
    }



    private void buildVoiceNotes(LinearLayout box) {
        TextView info = label("বলো: voice note রাখো। শেষ হলে থামো বলো, চুপ থাকলেও থামবে, সর্বোচ্চ ২ মিনিট। Audio শুধু এই ফোনে থাকে, export-এ যায় না।", 15, Color.WHITE, false);
        info.setBackgroundResource(R.drawable.glass_card); info.setPadding(dp(18),dp(16),dp(18),dp(16)); box.addView(info);
        Button rec = glassBtn(VoiceNotes.isRecording() ? "⏹ রেকর্ড থামিয়ে সেভ করো" : "🎙 নতুন voice note রেকর্ড করো");
        rec.setOnClickListener(v -> {
            if (VoiceNotes.isRecording()) { VoiceNotes.stopAndSave(this); }
            else VoiceNotes.start(this, (state,msg,note) -> runOnUiThread(() -> {
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show(); build();
            }));
        });
        box.addView(rec);
        JSONArray arr = VoiceNotes.list(this);
        if (arr.length()==0) box.addView(Ui.empty(this, "🎙", "কোনো voice note নেই।\nউপরে চাপ দিয়ে প্রথমটা রেকর্ড করো।"));
        for (int i=arr.length()-1;i>=0;i--) {
            JSONObject o=arr.optJSONObject(i); if(o==null) continue;
            final long id=o.optLong("id");
            String tr=o.optString("transcript");
            TextView card=label((tr.isEmpty()?o.optString("text"):tr)+"\n"+Math.max(1,o.optLong("durationMs")/1000)+" সেকেন্ড",15,Color.WHITE,false);
            card.setBackgroundResource(R.drawable.glass_card); card.setPadding(dp(18),dp(16),dp(18),dp(16)); box.addView(card);
            LinearLayout row=new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            Button play=glassBtn("▶ শোনো"); play.setLayoutParams(new LinearLayout.LayoutParams(0,dp(52),1f));
            play.setOnClickListener(v->VoiceNotes.play(this,id,t->Toast.makeText(this,t,Toast.LENGTH_SHORT).show()));
            Button read=glassBtn("📖 পড়ো"); read.setLayoutParams(new LinearLayout.LayoutParams(0,dp(52),1f));
            read.setOnClickListener(v->{ if(tts!=null) tts.speak(tr.isEmpty()?"লেখা পাওয়া যায়নি":tr,TextToSpeech.QUEUE_FLUSH,null,"vn"); });
            Button del=glassBtn("🗑 মুছো"); del.setLayoutParams(new LinearLayout.LayoutParams(0,dp(52),1f));
            del.setOnClickListener(v->new AlertDialog.Builder(this, R.style.NovaDialog).setTitle("Voice note মুছবে?")
                .setMessage("Audio আর লেখা দুটোই মুছে যাবে।")
                .setNegativeButton("না",null)
                .setPositiveButton("হ্যাঁ, মুছো",(d,w)->{VoiceNotes.delete(this,id);build();}).show());
            row.addView(play); row.addView(read); row.addView(del); box.addView(row);
        }
    }

    private void buildCommandRoutines(LinearLayout box) {
        TextView info=label("এক নামে সর্বোচ্চ ১০টা কাজ পরপর চলবে। প্রতিটা কাজ normal নিয়মে চলবে; পাঠানো/মোছার মতো কাজে তোমার অনুমতি লাগবেই। থামাতে বলো: থামো",15,Color.WHITE,false);
        info.setBackgroundResource(R.drawable.glass_card); info.setPadding(dp(18),dp(16),dp(18),dp(16)); box.addView(info);
        EditText name=field("Routine-এর নাম, যেমন: সকাল"); box.addView(name);
        EditText steps=field("কাজগুলো ; দিয়ে আলাদা করো, যেমন: আবহাওয়া বলো; টর্চ জ্বালাও"); box.addView(steps);
        Button create=Ui.button(this,"🔁 Routine বানাও",true);
        create.setOnClickListener(v->{
            JSONObject made=CommandRoutines.create(this,name.getText().toString(),
                    CommandRoutines.parseSteps(steps.getText().toString()));
            Toast.makeText(this,made==null?"নাম আর অন্তত একটা কাজ দাও":"Routine বানালাম ✓",Toast.LENGTH_LONG).show();
            if(made!=null) build();
        }); box.addView(create);
        JSONArray arr=CommandRoutines.list(this);
        if(arr.length()==0) box.addView(Ui.empty(this, "🔁", "কোনো command routine নেই।\nউপরে নাম আর কাজ দিয়ে প্রথমটা বানাও।"));
        for(int i=0;i<arr.length();i++){
            JSONObject o=arr.optJSONObject(i); if(o==null) continue;
            final long id=o.optLong("id"); final JSONObject routine=o;
            JSONArray st=o.optJSONArray("steps");
            StringBuilder sb=new StringBuilder(o.optString("name")+"\n");
            if(st!=null) for(int j=0;j<st.length();j++) sb.append(j+1).append(". ").append(st.optString(j)).append("\n");
            TextView card=label(sb.toString().trim(),15,Color.WHITE,false);
            card.setBackgroundResource(R.drawable.glass_card); card.setPadding(dp(18),dp(16),dp(18),dp(16)); box.addView(card);
            LinearLayout row=new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            Button run=glassBtn("▶ চালাও"); run.setLayoutParams(new LinearLayout.LayoutParams(0,dp(52),1f));
            run.setOnClickListener(v->{
                Intent intent=new Intent(this,MainActivity.class);
                intent.putExtra("nova_action","message");
                intent.putExtra("nova_message","routine চালাও "+routine.optString("name"));
                intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(intent); finish();
            });
            Button del=glassBtn("🗑 মুছো"); del.setLayoutParams(new LinearLayout.LayoutParams(0,dp(52),1f));
            del.setOnClickListener(v->new AlertDialog.Builder(this, R.style.NovaDialog).setTitle("Routine মুছবে?")
                .setMessage(routine.optString("name")).setNegativeButton("না",null)
                .setPositiveButton("হ্যাঁ, মুছো",(d,w)->{CommandRoutines.deleteById(this,id);build();}).show());
            row.addView(run); row.addView(del); box.addView(row);
        }
    }

    private void buildSmart(LinearLayout box) {
        String key=getSharedPreferences(SettingsActivity.PREFS,MODE_PRIVATE)
                .getString(SettingsActivity.KEY_GEMINI,"");
        TextView info=label((key!=null&&!key.trim().isEmpty()?"✅ Gemini key আছে — Smart বোঝা চালু।":"⛔ Gemini key নেই — Settings-এ key বসালে Smart বোঝা চালু হবে।")
            +"\n\nLocal command না মিললে NOVA Gemini-কে শুধু fixed তালিকা থেকে intent বুঝতে বলবে: app খোলা, YouTube গান, call, SMS, note, reminder, timer, torch, volume, media, weather, news, big task। Call/SMS/মোছার মতো কাজে আগের মতোই তোমার হ্যাঁ লাগবে। অজানা কাজ Gemini বানাতে পারবে না।",15,Color.WHITE,false);
        info.setBackgroundResource(R.drawable.glass_card); info.setPadding(dp(18),dp(16),dp(18),dp(16)); box.addView(info);
        TextView status=label(PowerCommands.batteryStorageText(this),16,Color.WHITE,true);
        status.setBackgroundResource(R.drawable.glass_card); status.setPadding(dp(18),dp(16),dp(18),dp(16)); box.addView(status);
        Button refresh=glassBtn("🔋 Battery + storage আবার দেখো");
        refresh.setOnClickListener(v->status.setText(PowerCommands.batteryStorageText(this))); box.addView(refresh);
        Button ring=glassBtn("🔔 ফোন বাজাও (৩০ সেকেন্ড)");
        ring.setOnClickListener(v->Toast.makeText(this,PowerCommands.startFindRing(this),Toast.LENGTH_LONG).show()); box.addView(ring);
        Button stop=glassBtn("🔕 Ring বন্ধ করো");
        stop.setOnClickListener(v->{PowerCommands.stopFindRing(this);Toast.makeText(this,"Ring বন্ধ করলাম",Toast.LENGTH_SHORT).show();}); box.addView(stop);
        box.addView(label("Voice: ফোন খুঁজে দাও • ring বন্ধ করো • storage কত • ফোনের অবস্থা বলো",14,0xFFD9B8BF,false));
    }


    // ---------- v5.0: 🎙 সবসময় শুনবে ----------
    private void buildAlwaysOn(LinearLayout box) {
        boolean mic = WakeWordService.hasMicPermission(this);
        boolean notif = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        == PackageManager.PERMISSION_GRANTED;
        boolean on = WakeWordService.isEnabled(this);
        boolean paused = WakeWordService.isPaused(this);
        boolean battery = SetupCheck.batteryUnrestricted(this);
        TextView status = label(WakeWordService.statusText(this)
                + "\n" + (mic ? "✅" : "⛔") + " Mic permission"
                + "\n" + (notif ? "✅" : "⛔") + " Notification permission"
                + "\n" + (battery ? "✅" : "🟡") + " Battery unrestricted"
                + (battery ? "" : " — না দিলে ফোন শোনা মেরে ফেলতে পারে")
                + "\n\nঅ্যাপের বাইরে গেলেও উপরে 🔴 NOVA শুনছে notification "
                + "থাকবে। সরাসরি বললেই হবে: টর্চ জ্বালাও, গান চালাও, "
                + "আবহাওয়া বলো — Hey Nova লাগবে না, অ্যাপে ঢুকতেও হবে না।"
                + "\nথামাতে বলো: থামো (শোনা চলবে)। পুরো বন্ধ: voice বন্ধ করো।",
                15, Color.WHITE, false);
        status.setBackgroundResource(R.drawable.glass_card);
        status.setPadding(dp(16), dp(16), dp(16), dp(16));
        box.addView(status);

        if (!mic || !notif) {
            Button perm = glassBtn("🎙 Mic + Notification permission দাও");
            perm.setOnClickListener(v -> {
                java.util.ArrayList<String> need = new java.util.ArrayList<>();
                if (!mic) need.add(Manifest.permission.RECORD_AUDIO);
                if (!notif && Build.VERSION.SDK_INT >= 33) {
                    need.add(Manifest.permission.POST_NOTIFICATIONS);
                }
                requestPermissions(need.toArray(new String[0]), 502);
                Toast.makeText(this, "Allow করে এই screen-এ ফিরে এসো",
                        Toast.LENGTH_LONG).show();
            });
            box.addView(perm);
        }
        Button toggle = glassBtn(on
                ? "🌙 সবসময় শোনা বন্ধ করো"
                : "🔴 সবসময় শুনবে চালু করো");
        toggle.setOnClickListener(v -> {
            if (WakeWordService.isEnabled(this)) {
                WakeWordService.stop(this);
                Toast.makeText(this, "বন্ধ হলো। আবার চালু করতে এই বাটনেই চাপ দাও।",
                        Toast.LENGTH_LONG).show();
            } else if (!WakeWordService.hasMicPermission(this)) {
                requestPermissions(new String[]{
                        Manifest.permission.RECORD_AUDIO}, 502);
            } else {
                WakeWordService.setEnabled(this, true);
                WakeWordService.setPaused(this, false);
                boolean started = WakeWordService.start(this);
                Toast.makeText(this, started
                        ? "চালু হলো ✓ বাইরে গিয়ে বলো: টর্চ জ্বালাও"
                        : "চালু করা গেল না — battery unrestricted করে আবার চেষ্টা করো",
                        Toast.LENGTH_LONG).show();
            }
            build();
        });
        box.addView(toggle);
        if (on) {
            Button pauseBtn = glassBtn(paused
                    ? "▶ আবার শুনো" : "⏸ সাময়িক থামো");
            pauseBtn.setOnClickListener(v -> {
                if (WakeWordService.isPaused(this)) {
                    WakeWordService.resume(this);
                } else {
                    WakeWordService.pause(this);
                }
                build();
            });
            box.addView(pauseBtn);
        }
        CheckBox wakeOnly = new CheckBox(this);
        wakeOnly.setText("শুধু 'Hey Nova' শুনলেই জাগবে (wake-word mode)");
        wakeOnly.setTextColor(Color.WHITE);
        wakeOnly.setTextSize(15);
        wakeOnly.setMinHeight(dp(52));
        wakeOnly.setChecked(WakeWordService.isWakeOnly(this));
        wakeOnly.setOnCheckedChangeListener((b, checked) -> {
            WakeWordService.setWakeOnly(this, checked);
            Toast.makeText(this, checked
                    ? "এখন শুধু Hey Nova বললেই শুনবে"
                    : "এখন সরাসরি সব command শুনবে ✓",
                    Toast.LENGTH_SHORT).show();
        });
        box.addView(wakeOnly);
        if (!battery) {
            Button batt = glassBtn("🔋 Battery unrestricted করো (শোনা যেন না মরে)");
            batt.setOnClickListener(v -> {
                try {
                    startActivity(new Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:" + getPackageName())));
                } catch (Exception e) {
                    Toast.makeText(this,
                            "Settings → Apps → NOVA AI → Battery → Unrestricted",
                            Toast.LENGTH_LONG).show();
                }
            });
            box.addView(batt);
        }
        Button test = glassBtn("🧪 Test: বাইরে গিয়ে বলো — টর্চ জ্বালাও");
        test.setOnClickListener(v -> Toast.makeText(this,
                "এখন Home-এ যাও বা অন্য অ্যাপ খোলো, তারপর বলো: টর্চ জ্বালাও। "
                        + "উপরে 🔴 NOVA শুনছে notification থাকলেই ঠিক আছে।",
                Toast.LENGTH_LONG).show());
        box.addView(test);
        box.addView(label("সৎ কথা: notification আর mic-এর dot সবসময় দেখা যাবে "
                + "(Android-এর নিয়ম), battery একটু বেশি লাগবে। ফোন restart "
                + "বা force-stop-এর পর একবার notification-এ tap বা NOVA "
                + "খুলতে হবে — তারপর আবার সবসময় শুনবে। কিছু ফোনে autostart "
                + "Allow করতে হয় (Settings → Apps → NOVA AI)।",
                14, 0xFFD9B8BF, false));
    }

    // ---------- v4.2 Hands-free control ----------
    private void buildHandsFree(LinearLayout box) {
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        boolean bg = WakeWordService.isEnabled(this);
        boolean notif = DeviceControl.hasNotificationAccess(this);
        boolean access = NovaAccessibilityService.isEnabled(this);
        TextView status = label(
                (mic ? "✅" : "⛔") + " Mic permission"
                        + (mic ? " আছে" : " নেই — voice চলবে না") + "\n"
                        + (bg ? "🔴" : "⛔") + " সবসময় শুনবে (অ্যাপের বাইরেও)"
                        + (bg ? " চালু" : " বন্ধ") + "\n"
                        + (notif ? "✅" : "⛔") + " Notification access"
                        + (notif ? " আছে — গান কন্ট্রোল নিশ্চিত হবে"
                                : " নেই — গান কন্ট্রোল signal দিয়ে চেষ্টা হবে")
                        + "\n"
                        + (access ? "✅" : "⛔") + " অ্যাপ কন্ট্রোল"
                        + (access ? " চালু — lock/screenshot হবে"
                                : " বন্ধ — lock/screenshot হবে না"),
                15, Color.WHITE, false);
        status.setBackgroundResource(R.drawable.glass_card);
        status.setPadding(dp(16), dp(16), dp(16), dp(16));
        box.addView(status);

        final TextView result = label("", 14, Color.WHITE, false);
        result.setPadding(0, dp(10), 0, dp(10));

        Button bgBtn = glassBtn(bg
                ? "🌙 সবসময় শোনা বন্ধ করো"
                : "🎙 সবসময় শুনবে চালু করো");
        bgBtn.setOnClickListener(v -> {
            if (WakeWordService.isEnabled(this)) {
                WakeWordService.stop(this);
                Toast.makeText(this, "সবসময় শোনা বন্ধ হলো। "
                        + "আবার চালু করতে এই বাটনেই চাপ দাও।",
                        Toast.LENGTH_LONG).show();
            } else if (checkSelfPermission(
                    Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{
                        Manifest.permission.RECORD_AUDIO}, 421);
                result.setText("Mic permission Allow করো, তারপর "
                        + "আবার এই বাটনে চাপ দাও।");
            } else {
                WakeWordService.setEnabled(this, true);
                boolean started = WakeWordService.start(this);
                Toast.makeText(this, started
                        ? "চালু হলো ✓ এখন অ্যাপের বাইরে গিয়ে বলো: টর্চ জ্বালাও"
                        : "চালু করতে পারলাম না — ফোনের battery "
                                + "settings-এ NOVA-কে unrestricted করো।",
                        Toast.LENGTH_LONG).show();
            }
            build();
        });
        box.addView(bgBtn);

        if (!notif) {
            Button notifBtn = glassBtn(
                    "🔔 Notification access Allow করো (গান + notification + কল জানানো)");
            notifBtn.setOnClickListener(v -> {
                try {
                    startActivity(new Intent(
                            Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                } catch (Exception e) {
                    result.setText("Settings খুলতে পারলাম না।");
                }
            });
            box.addView(notifBtn);
        }
        if (!access) {
            Button accessBtn = glassBtn(
                    "🖐 অ্যাপ কন্ট্রোল চালু করো (lock/screenshot-এর জন্য)");
            accessBtn.setOnClickListener(
                    v -> NovaAccessibilityService.openSettings(this));
            box.addView(accessBtn);
        }

        box.addView(label("🎵 গান / video", 16, 0xFFFF5A6A, true));
        LinearLayout mediaRow = new LinearLayout(this);
        mediaRow.setOrientation(LinearLayout.HORIZONTAL);
        String[][] mediaBtns = {
            {"⏮ আগের", "prev"}, {"⏸ থামাও", "pause"},
            {"▶ চালাও", "play"}, {"⏭ পরের", "next"},
        };
        for (String[] mb : mediaBtns) {
            final String action = mb[1];
            Button b = glassBtn(mb[0]);
            b.setLayoutParams(new LinearLayout.LayoutParams(0, dp(52), 1f));
            b.setOnClickListener(v -> result.setText(
                    DeviceControl.media(this, action)));
            mediaRow.addView(b);
        }
        box.addView(mediaRow);

        box.addView(label("🔦 টর্চ / 🔊 volume", 16, 0xFFFF5A6A, true));
        LinearLayout devRow = new LinearLayout(this);
        devRow.setOrientation(LinearLayout.HORIZONTAL);
        Button torchBtn = glassBtn(DeviceControl.isTorchOn()
                ? "🔦 টর্চ বন্ধ করো" : "🔦 টর্চ জ্বালাও");
        torchBtn.setLayoutParams(new LinearLayout.LayoutParams(0, dp(52), 1f));
        torchBtn.setOnClickListener(v -> {
            Toast.makeText(this, DeviceControl.torch(this,
                    !DeviceControl.isTorchOn()), Toast.LENGTH_SHORT).show();
            build();
        });
        devRow.addView(torchBtn);
        Button volDown = glassBtn("🔉 Volume −");
        volDown.setLayoutParams(new LinearLayout.LayoutParams(0, dp(52), 1f));
        volDown.setOnClickListener(v -> result.setText(
                DeviceControl.volume(this, "down")));
        devRow.addView(volDown);
        Button volUp = glassBtn("🔊 Volume +");
        volUp.setLayoutParams(new LinearLayout.LayoutParams(0, dp(52), 1f));
        volUp.setOnClickListener(v -> result.setText(
                DeviceControl.volume(this, "up")));
        devRow.addView(volUp);
        box.addView(devRow);
        LinearLayout muteRow = new LinearLayout(this);
        muteRow.setOrientation(LinearLayout.HORIZONTAL);
        Button muteBtn = glassBtn("🔇 শব্দ বন্ধ (mute)");
        muteBtn.setLayoutParams(new LinearLayout.LayoutParams(0, dp(52), 1f));
        muteBtn.setOnClickListener(v -> result.setText(
                DeviceControl.volume(this, "mute")));
        muteRow.addView(muteBtn);
        Button unmuteBtn = glassBtn("🔊 শব্দ চালু");
        unmuteBtn.setLayoutParams(new LinearLayout.LayoutParams(0, dp(52), 1f));
        unmuteBtn.setOnClickListener(v -> result.setText(
                DeviceControl.volume(this, "unmute")));
        muteRow.addView(unmuteBtn);
        box.addView(muteRow);

        box.addView(label("🔒 ফোন / 📸 screenshot", 16, 0xFFFF5A6A, true));
        LinearLayout lockRow = new LinearLayout(this);
        lockRow.setOrientation(LinearLayout.HORIZONTAL);
        Button shotBtn = glassBtn("📸 Screenshot নাও");
        shotBtn.setLayoutParams(new LinearLayout.LayoutParams(0, dp(52), 1f));
        shotBtn.setOnClickListener(v -> result.setText(
                DeviceControl.screenshot(this)));
        lockRow.addView(shotBtn);
        Button lockBtn = glassBtn("🔒 ফোন lock করো");
        lockBtn.setLayoutParams(new LinearLayout.LayoutParams(0, dp(52), 1f));
        lockBtn.setOnClickListener(v -> {
            String problem = DeviceControl.lockProblem(this);
            if (problem != null) {
                result.setText(problem);
            } else {
                result.setText("Lock করছি...");
                new android.os.Handler(android.os.Looper.getMainLooper())
                        .postDelayed(() -> DeviceControl.lockNow(this), 800);
            }
        });
        lockRow.addView(lockBtn);
        box.addView(lockRow);
        box.addView(result);

        // ---------- v4.3 কল / SMS / notification / DND / brightness ----------
        box.addView(label("📞 কল / 📩 SMS / 🔔 notification (v4.3)",
                16, 0xFFFF5A6A, true));
        boolean contacts = PhoneControl.hasPerm(this,
                Manifest.permission.READ_CONTACTS);
        boolean callPerm = PhoneControl.hasPerm(this,
                Manifest.permission.CALL_PHONE);
        boolean answerPerm = PhoneControl.hasPerm(this,
                Manifest.permission.ANSWER_PHONE_CALLS);
        boolean sendSms = PhoneControl.hasPerm(this,
                Manifest.permission.SEND_SMS);
        boolean readSms = PhoneControl.hasPerm(this,
                Manifest.permission.READ_SMS);
        boolean dndAcc = PhoneControl.dndAccess(this);
        boolean brightAcc = PhoneControl.canWriteSettings(this);
        TextView phoneStatus = label(
                (contacts ? "✅" : "⛔") + " Contacts — নাম বলে কল/SMS\n"
                        + (callPerm ? "✅" : "⛔") + " সরাসরি কল"
                        + (callPerm ? "" : " (না থাকলে dialer খুলবে)") + "\n"
                        + (answerPerm ? "✅" : "⛔")
                        + " মুখে কল ধরা/কাটা\n"
                        + (sendSms ? "✅" : "⛔") + " SMS পাঠানো   "
                        + (readSms ? "✅" : "⛔") + " SMS পড়া\n"
                        + (notif ? "✅" : "⛔")
                        + " Notification পড়া/মোছা + কল আসলে জানানো\n"
                        + (dndAcc ? "✅" : "⛔") + " বিরক্ত করো না (DND)"
                        + (dndAcc
                                ? (PhoneControl.dndOn(this)
                                        ? " — এখন চালু" : " — এখন বন্ধ")
                                : " — Settings থেকে Allow লাগবে") + "\n"
                        + (brightAcc ? "✅" : "⛔")
                        + " Brightness বদলানো"
                        + (brightAcc ? ""
                                : " — Settings থেকে Allow লাগবে"),
                14, Color.WHITE, false);
        phoneStatus.setBackgroundResource(R.drawable.glass_card);
        phoneStatus.setPadding(dp(16), dp(16), dp(16), dp(16));
        box.addView(phoneStatus);
        final TextView phoneResult = label("", 14, Color.WHITE, false);
        phoneResult.setPadding(0, dp(10), 0, dp(10));
        box.addView(phoneResult);

        if (!contacts || !callPerm || !answerPerm) {
            Button callBtn = glassBtn(
                    "📞 কল permission Allow করো (contacts + কল + কল ধরা)");
            callBtn.setOnClickListener(v -> {
                requestPermissions(new String[]{
                        Manifest.permission.READ_CONTACTS,
                        Manifest.permission.CALL_PHONE,
                        Manifest.permission.ANSWER_PHONE_CALLS}, 430);
                phoneResult.setText("Allow চাপ দাও — তারপর বলতে পারবে: "
                        + "রহিমকে কল করো");
            });
            box.addView(callBtn);
        }
        if (!sendSms || !readSms) {
            Button smsBtn = glassBtn(
                    "📩 SMS permission Allow করো (পাঠানো + পড়া)");
            smsBtn.setOnClickListener(v -> {
                requestPermissions(new String[]{
                        Manifest.permission.SEND_SMS,
                        Manifest.permission.READ_SMS}, 434);
                phoneResult.setText("Allow চাপ দাও — তারপর বলতে পারবে: "
                        + "রহিমকে SMS পাঠাও আমি আসছি");
            });
            box.addView(smsBtn);
        }
        LinearLayout notifRow = new LinearLayout(this);
        notifRow.setOrientation(LinearLayout.HORIZONTAL);
        Button readNotifBtn = glassBtn("🔔 Notification পড়ো");
        readNotifBtn.setLayoutParams(
                new LinearLayout.LayoutParams(0, dp(52), 1f));
        readNotifBtn.setOnClickListener(v -> phoneResult.setText(
                PhoneControl.notificationListText(this)));
        notifRow.addView(readNotifBtn);
        Button clearNotifBtn = glassBtn("🗑 সব notification মুছো");
        clearNotifBtn.setLayoutParams(
                new LinearLayout.LayoutParams(0, dp(52), 1f));
        clearNotifBtn.setOnClickListener(v -> new AlertDialog.Builder(this, R.style.NovaDialog)
                .setTitle("সব notification মুছবে?")
                .setMessage("মোছা যায় এমন সব notification মুছে যাবে।")
                .setPositiveButton("হ্যাঁ, মুছো", (d, w) -> {
                    int n = PhoneControl.dismissNotifications(this, "");
                    phoneResult.setText(n < 0
                            ? "Notification access Allow করো আগে।"
                            : n == 0 ? "মোছার মতো notification নেই।"
                                    : "🗑 " + n + "টা notification "
                                            + "মুছে দিলাম।");
                })
                .setNegativeButton("না", null)
                .show());
        notifRow.addView(clearNotifBtn);
        box.addView(notifRow);

        LinearLayout dndRow = new LinearLayout(this);
        dndRow.setOrientation(LinearLayout.HORIZONTAL);
        Button dndBtn = glassBtn(PhoneControl.dndOn(this)
                ? "🔔 বিরক্ত করো না বন্ধ করো"
                : "🔕 বিরক্ত করো না চালু করো");
        dndBtn.setLayoutParams(
                new LinearLayout.LayoutParams(0, dp(52), 1f));
        dndBtn.setOnClickListener(v -> {
            if (!PhoneControl.dndAccess(this)) {
                PhoneControl.openDndSettings(this);
                phoneResult.setText("Settings-এ NOVA AI খুঁজে Allow/On "
                        + "করো, তারপর ফিরে এসো।");
            } else {
                phoneResult.setText(PhoneControl.setDnd(this,
                        !PhoneControl.dndOn(this)));
                build();
            }
        });
        dndRow.addView(dndBtn);
        Button brightDown = glassBtn("🔅 আলো কমাও");
        brightDown.setLayoutParams(
                new LinearLayout.LayoutParams(0, dp(52), 1f));
        brightDown.setOnClickListener(v -> phoneResult.setText(
                PhoneControl.brightness(this, "brightness কমাও")));
        dndRow.addView(brightDown);
        Button brightUp = glassBtn("🔆 আলো বাড়াও");
        brightUp.setLayoutParams(
                new LinearLayout.LayoutParams(0, dp(52), 1f));
        brightUp.setOnClickListener(v -> phoneResult.setText(
                PhoneControl.brightness(this, "brightness বাড়াও")));
        dndRow.addView(brightUp);
        box.addView(dndRow);

        // ---------- v4.4 গান/YouTube + প্রতিদিনের power ----------
        box.addView(label("🎵 গান / YouTube + লিস্ট / timer (v4.4)",
                16, 0xFFFF5A6A, true));
        TextView v44Status = label(
                (access ? "✅" : "⛔") + " YouTube auto-play"
                        + (access
                                ? " চালু — গানের নাম বললেই প্রথম "
                                        + "ভিডিও নিজে চালিয়ে দেবে"
                                : " বন্ধ — search খুলবে, প্রথম "
                                        + "ভিডিওতে তোমাকে চাপ দিতে হবে। "
                                        + "চালু করতে উপরে অ্যাপ কন্ট্রোল "
                                        + "Allow করো")
                        + "\n• youtube open করে গান নাম তুমি ছাড়া "
                        + "শূন্য শূন্য লাগে চালাও — নাম ধরে চালাবে"
                        + "\n• গান চালাও — নাম জিজ্ঞেস করবে, তারপর "
                        + "বললেই চালাবে (paused গান থাকলে সেটাই "
                        + "আবার চালাবে)"
                        + "\n• ইউটিউব থেকে গান চালাও / ভিডিও চালাও "
                        + "— নাম জিজ্ঞেস করে চালাবে"
                        + "\n• লিস্টে যোগ করো চাল / লিস্ট পড়ো / "
                        + "প্রথমটা শেষ / লিস্ট থেকে চাল মুছে দাও"
                        + "\n• নোটগুলো পড়ো / কাজের তালিকা পড়ো / "
                        + "reminder কী কী আছে বলো"
                        + "\n• ৫ মিনিটের timer দাও / timer বন্ধ করো "
                        + "/ alarm বন্ধ করো / আরো ১০ মিনিট ঘুমাই"
                        + "\n• আজকের খবর বলো — খবর খুঁজে শোনাবে"
                        + "\n• ঢাকায় যাওয়ার রাস্তা দেখাও — Maps "
                        + "চালু হবে"
                        + "\n• লম্বা কাজ একসাথে বললে (করে...তারপর...) "
                        + "নিজে ধাপে ধাপে করবে",
                14, Color.WHITE, false);
        v44Status.setBackgroundResource(R.drawable.glass_card);
        v44Status.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams v44Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        v44Lp.setMargins(0, dp(8), 0, dp(8));
        v44Status.setLayoutParams(v44Lp);
        box.addView(v44Status);

        TextView cmds = label("🎙 মুখে যা যা বলতে পারো:\n"
                + "• অ্যাপের বাইরেও সরাসরি command দাও — Hey Nova লাগবে না\n"
                + "• টর্চ জ্বালাও / টর্চ বন্ধ করো\n"
                + "• গান থামাও / গান আবার চালাও / পরের গান / আগের গান\n"
                + "• ভলিউম বাড়াও / কমাও / অর্ধেক করো / বন্ধ করো / চালু করো\n"
                + "• ফোন lock করো (খুলতে PIN/আঙুল তোমারই লাগবে)\n"
                + "• screenshot নাও / screenshot বুঝিয়ে বলো\n"
                + "• আবার বলো — শেষ উত্তর আবার শোনাবে\n"
                + "• আস্তে বলো / জোরে বলো / স্বাভাবিক গতিতে বলো\n"
                + "• Voice Call-এও এসব চলবে, নোট/reminder/আবহাওয়াও\n"
                + "• রহিমকে কল করো / আম্মুকে ফোন করো — নাম-নম্বর "
                + "শুনিয়ে হ্যাঁ বললেই কল\n"
                + "• নম্বরে কল করো ০১৭... — নম্বর বলেও কল\n"
                + "• কল এলে: কল ধরো / কল কেটে দাও / রিং বন্ধ করো\n"
                + "• রহিমকে SMS পাঠাও আমি আসছি — পড়ে শুনিয়ে "
                + "\"পাঠাও\" বললেই যাবে\n"
                + "• শেষ SMS পড়ো (OTP/ব্যাংক পড়বে না)\n"
                + "• notification পড়ো / notification মুছে দাও / "
                + "WhatsApp-এর notification মুছো\n"
                + "• বিরক্ত করো না চালু করো / বন্ধ করো\n"
                + "• brightness বাড়াও / কমাও / অর্ধেক করো / ৫০%\n"
                + "• Wi-Fi বন্ধ করো / Bluetooth চালু করো — panel "
                + "খুলবে, switch-এ চাপ তোমার (Android-এর নিয়ম)\n"
                + "• শুধু \"থামো\" বা \"বন্ধ করো\" একা বললেই শোনা বন্ধ হবে\n"
                + "• ঘুমাও — background শোনা বন্ধ; ফিরতে এই screen "
                + "থেকে চালু করো বা app খুলে ডাকো", 14, Color.WHITE, false);
        cmds.setBackgroundResource(R.drawable.glass_card);
        cmds.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        cLp.setMargins(0, dp(8), 0, dp(14));
        cmds.setLayoutParams(cLp);
        box.addView(cmds);
    }


    // ---------- v4.5 Setup check ----------
    private void buildSetup(LinearLayout box) {
        java.util.List<SetupCheck.Item> items = SetupCheck.items(this);
        int missing = 0;
        for (SetupCheck.Item it : items) if (!it.ok) missing++;
        TextView head = label(missing == 0
                ? "✅ সব ঠিক আছে — মুখে বললেই কাজ হবে।"
                : "⚠ " + missing + "টা জিনিস বাকি আছে। প্রতিটার পাশের "
                        + "বাটনে চাপ দিলেই ঠিক জায়গায় নিয়ে যাবে।",
                16, missing == 0 ? 0xFF4ADE80 : 0xFFFF5A6A, true);
        head.setBackgroundResource(R.drawable.glass_card);
        head.setPadding(dp(16), dp(16), dp(16), dp(16));
        box.addView(head);

        final TextView result = label("", 14, Color.WHITE, false);
        result.setPadding(0, dp(10), 0, dp(10));
        box.addView(result);

        for (SetupCheck.Item it : items) {
            final SetupCheck.Item item = it;
            TextView row = label((item.ok ? "✅ " : "⛔ ") + item.label
                    + (item.ok ? " — ঠিক আছে"
                            : "\n" + item.fixHint),
                    15, Color.WHITE, false);
            row.setBackgroundResource(R.drawable.glass_card);
            row.setPadding(dp(16), dp(12), dp(16), dp(12));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(8), 0, 0);
            row.setLayoutParams(lp);
            box.addView(row);
            if (!item.ok) {
                Button fix = glassBtn("🔧 ঠিক করো — " + item.label);
                fix.setOnClickListener(v -> {
                    String[] perms = SetupCheck.runtimePerms(item.key);
                    if (perms != null) {
                        requestPermissions(perms, 450);
                        result.setText("Allow চাপ দাও।");
                    } else if (item.key.equals("bg")) {
                        openScreen("handsfree");
                    } else if (!SetupCheck.openFix(this, item.key)) {
                        result.setText("Settings খুলতে পারলাম না — "
                                + "ফোনের Settings থেকে নিজে যাও।");
                    } else {
                        result.setText("Settings খুললাম — Allow/On করে "
                                + "ফিরে এসো, status নিজে বদলে যাবে।");
                    }
                });
                box.addView(fix);
            }
        }

        TextView note = label("🎙 Voice আলাদা, messenger আলাদা (v4.5)\n"
                + "• Mic / সবসময় শোনা / Voice Call-এ মুখে যা বলবে, তা "
                + "chat-এ message হবে না — শুধু voice screen-এ দেখাবে "
                + "আর মুখে উত্তর শুনবে।\n"
                + "• Messenger শুধু লেখা message-এর জন্য। Chat-এর "
                + "mic শুধু লেখা বসায়, পাঠাতে Send চাপতে হয়।\n"
                + "• মুখে বলো: setup ঠিক আছে কিনা বলো — NOVA মুখে "
                + "বলে দেবে কী বাকি।\n"
                + "• Quick Settings tile: ওপর থেকে টেনে নামিয়ে "
                + "tile যোগ করলে এক চাপে voice চালু হবে।\n"
                + "• ফোন restart-এর পর সবসময় শোনার জন্য একবার "
                + "notification-এ চাপ দিতে হতে পারে (Android-এর "
                + "নিয়ম, কোনো app-ই নিজে mic চালু করতে পারে না)।\n"
                + "• Restricted settings এলে: Settings → Apps → "
                + "NOVA AI → ⋮ → Allow restricted settings, তারপর "
                + "Accessibility চালু করো।",
                14, Color.WHITE, false);
        note.setBackgroundResource(R.drawable.glass_card);
        note.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        nLp.setMargins(0, dp(14), 0, dp(14));
        note.setLayoutParams(nLp);
        box.addView(note);
    }

    // ---------- v3.7 App Control (Accessibility) ----------
    private void buildAppControl(LinearLayout box) {
        boolean on = NovaAccessibilityService.isEnabled(this);
        TextView status = label(on
                ? "✅ অ্যাপ কন্ট্রোল চালু আছে — NOVA এখন অন্য অ্যাপের ভিতরে কাজ করতে পারবে।"
                : "⛔ অ্যাপ কন্ট্রোল বন্ধ আছে — চালু না করলে NOVA অন্য অ্যাপের ভিতরে কাজ করতে পারবে না।",
                16, on ? 0xFF4ADE80 : 0xFFFF5A6A, true);
        status.setBackgroundResource(R.drawable.glass_card);
        status.setPadding(dp(16), dp(16), dp(16), dp(16));
        box.addView(status);

        TextView how = label("চালু করার নিয়ম:\n"
                + "1. নিচের বাটনে চাপ দাও — ফোনের Accessibility settings খুলবে\n"
                + "2. Installed apps / Downloaded apps-এ যাও\n"
                + "3. NOVA AI বেছে On করো, Allow দাও\n"
                + "4. ফিরে এসে বলো: স্ক্রিনে কী আছে পড়ো\n\n"
                + "কিছু ফোনে (Xiaomi/Samsung) বাড়তি সতর্কবার্তা আসতে পারে — "
                + "তুমি নিজে Allow দিলেই চলবে।", 14, 0xFFD9B8BF, false);
        how.setPadding(0, dp(14), 0, dp(10));
        box.addView(how);

        Button openBtn = glassBtn(on
                ? "⚙ Accessibility settings খোলো (বন্ধ করতে)"
                : "🖐 অ্যাপ কন্ট্রোল চালু করো — Accessibility settings");
        openBtn.setOnClickListener(v -> NovaAccessibilityService.openSettings(this));
        box.addView(openBtn);

        TextView examples = label("যা যা বলতে পারো:\n"
                + "• স্ক্রিনে কী আছে পড়ো\n"
                + "• \"...\" লেখাটায় চাপ দাও\n"
                + "• লিখো ... (লেখার ঘরে লিখবে)\n"
                + "• নিচে স্ক্রল করো / উপরে যাও / পিছনে যাও / হোমে যাও\n"
                + "• যেকোনো অ্যাপের নাম বলে খোলো (যেমন: TikTok খোলো)\n"
                + "• YouTube খুলে ... search করো / চালাও\n"
                + "• Facebook-এ ... search করো, Google-এ ... খোঁজো\n"
                + "• Play Store-এ ... খোঁজো (Install আগে অনুমতি চাইবে)\n"
                + "• ছবি তোলো / গ্যালারি খোলো / সকাল ৭টায় অ্যালার্ম দাও\n"
                + "• ক্যালকুলেটরে ৫+৩\n"
                + "• WhatsApp খুলে নাম কে লিখো ...\n"
                + "• সেটিংসে Wi-Fi খোলো\n"
                + "• এই অ্যাপে কী কী আছে বলো — স্ক্রিন বুঝিয়ে দেবে\n"
                + "• কাজ করো: ... — নিজে ধাপে ধাপে করে দেবে\n"
                + "• ভয়েস একটানা চলবে, থামাতে বলো: থামো", 14, Color.WHITE, false);
        examples.setBackgroundResource(R.drawable.glass_card);
        examples.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams exLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        exLp.setMargins(0, dp(16), 0, dp(8));
        examples.setLayoutParams(exLp);
        box.addView(examples);

        TextView safety = label("🛡 নিরাপত্তা: মেসেজ পাঠানো, টাকা, delete, confirm — "
                + "এসব বাটনে চাপ দেওয়ার আগে NOVA তোমাকে জিজ্ঞেস করবে, "
                + "তুমি হ্যাঁ না বললে করবে না। ব্যাংক/টাকার অ্যাপে আর "
                + "password-এর ঘরে NOVA কাজ করবে না। কিছু অ্যাপ accessibility "
                + "আটকে দেয়, সেখানে কাজ নাও হতে পারে। অ্যাপের সাজানো অনুযায়ী "
                + "মাঝে মাঝে ভুল জায়গায় চাপ পড়তে পারে — থামাতে বলো: থামো।",
                13, 0xFFD9B8BF, false);
        safety.setPadding(0, dp(6), 0, dp(14));
        box.addView(safety);

        box.addView(label("🧪 Test — অন্য অ্যাপে গিয়ে voice-এ বললেই সবচেয়ে ভালো বুঝবে",
                15, 0xFFFF5A6A, true));
        final TextView result = label("", 14, Color.WHITE, false);
        result.setPadding(0, dp(10), 0, dp(10));

        Button readBtn = glassBtn("📱 এখনকার স্ক্রিন পড়ো");
        readBtn.setOnClickListener(v -> {
            NovaAccessibilityService svc = NovaAccessibilityService.get();
            if (svc == null) {
                result.setText("আগে অ্যাপ কন্ট্রোল চালু করো (উপরের বাটন)।");
                return;
            }
            java.util.List<String> texts = svc.readScreenTexts(25);
            if (texts.isEmpty()) {
                result.setText("লেখা পেলাম না।");
            } else {
                StringBuilder sb = new StringBuilder();
                for (String t : texts) sb.append("• ").append(t).append("\n");
                result.setText(sb.toString().trim());
            }
        });
        box.addView(readBtn);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(0, dp(10), 0, 0);
        row.setLayoutParams(rlp);
        Button scrollBtn = glassBtn("⬇ নিচে স্ক্রল");
        scrollBtn.setLayoutParams(new LinearLayout.LayoutParams(0, dp(52), 1f));
        scrollBtn.setOnClickListener(v -> {
            NovaAccessibilityService svc = NovaAccessibilityService.get();
            result.setText(svc != null && svc.scroll(true)
                    ? "স্ক্রল হলো ✓" : "আগে অ্যাপ কন্ট্রোল চালু করো।");
        });
        row.addView(scrollBtn);
        Button backBtn = glassBtn("⬅ পিছনে যাও");
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, dp(52), 1f);
        blp.setMargins(dp(10), 0, 0, 0);
        backBtn.setLayoutParams(blp);
        backBtn.setOnClickListener(v -> {
            NovaAccessibilityService svc = NovaAccessibilityService.get();
            result.setText(svc != null && svc.goBack()
                    ? "পিছনে গেলাম ✓" : "আগে অ্যাপ কন্ট্রোল চালু করো।");
        });
        row.addView(backBtn);
        box.addView(row);
        box.addView(result);

        String logText = NovaAccessibilityService.readLog(this);
        TextView logView = label("🕘 শেষ কাজগুলো:\n"
                + (logText.isEmpty() ? "এখনো কিছু করেনি।" : logText),
                13, 0xFFD9B8BF, false);
        logView.setBackgroundResource(R.drawable.glass_card);
        logView.setPadding(dp(18), dp(16), dp(18), dp(16));
        box.addView(logView);
    }

    // ---------- v3.4 Personality modes ----------
    private void buildPersonality(LinearLayout box) {
        String current = Personality.current(this);
        box.addView(label("এখন চলছে: " + Personality.label(current)
                + " মোড", 16, Color.WHITE, true));
        TextView hint = label("Tap করলেই মোড বদলাবে — উত্তর আর গলার "
                + "pitch/speed দুটোই। মুখেও বলতে পারো: বন্ধু মোড / বস মোড / "
                + "কেয়ার মোড / শিক্ষক মোড।", 14, 0xFFD9B8BF, false);
        hint.setPadding(0, dp(6), 0, dp(14));
        box.addView(hint);
        String[] modes = {Personality.FRIEND, Personality.BOSS,
                Personality.CARE, Personality.TEACHER};
        for (String mode : modes) {
            final String m = mode;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.glass_card);
            card.setPadding(dp(18), dp(16), dp(18), dp(16));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(5), 0, dp(5));
            card.setLayoutParams(lp);
            card.addView(label(Personality.label(m)
                    + (m.equals(current) ? "  ✓ চলছে" : ""), 18,
                    m.equals(current) ? 0xFFFF5A6A : Color.WHITE, true));
            card.addView(label(Personality.describe(m), 14, 0xFFD9B8BF, false));
            card.setOnClickListener(v -> {
                Personality.set(this, m);
                Toast.makeText(this, Personality.label(m) + " মোড চালু ✓",
                        Toast.LENGTH_SHORT).show();
                build();
            });
            box.addView(card);
        }
        Button call = glassBtn("📞 এই মোডে Voice Call করো");
        call.setOnClickListener(v ->
                startActivity(new Intent(this, VoiceConversationActivity.class)));
        box.addView(call);
    }

    // ---------- Expenses ----------
    private void buildExpenses(LinearLayout box) {
        TextView sum = label(Expenses.summary(this), 16, Color.WHITE, false);
        sum.setBackgroundResource(R.drawable.glass_card);
        sum.setPadding(dp(16), dp(16), dp(16), dp(16));
        box.addView(sum);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(0, dp(16), 0, dp(8));
        row.setLayoutParams(rlp);
        final EditText input = field("যেমন: ৫০০ বাজার");
        input.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(input);
        Button add = glassBtn("➕ যোগ করো");
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(52));
        alp.setMargins(dp(10), 0, 0, 0);
        add.setLayoutParams(alp);
        add.setPadding(dp(16), 0, dp(16), 0);
        add.setOnClickListener(v -> {
            String t = input.getText().toString().trim();
            if (t.isEmpty()) return;
            JSONObject o = Expenses.parseAndAdd(this, "খরচ " + t);
            if (o == null) {
                Toast.makeText(this, "টাকার পরিমাণ লেখো, যেমন: ৫০০ বাজার", Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, "খরচ সেভ হলো ✓", Toast.LENGTH_SHORT).show();
                build();
            }
        });
        row.addView(add);
        box.addView(row);

        JSONArray arr = Store.list(this, Store.EXPENSES);
        SimpleDateFormat f = new SimpleDateFormat("dd MMM, hh:mm a", Locale.US);
        for (int i = arr.length() - 1; i >= 0; i--) {
            final int idx = i;
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setBackgroundResource(R.drawable.glass_card);
            item.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ilp.setMargins(0, dp(4), 0, dp(4));
            item.setLayoutParams(ilp);
            TextView tv = label("💰 " + Expenses.fmt(o.optDouble("amount")) + " টাকা — "
                    + o.optString("category") + "\n" + f.format(new Date(o.optLong("ts"))),
                    15, Color.WHITE, false);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            item.addView(tv);
            Button del = glassBtn("🗑");
            del.setOnClickListener(v -> new AlertDialog.Builder(this, R.style.NovaDialog)
                    .setTitle("এই খরচ মুছবে?")
                    .setPositiveButton("মুছো", (d, w) -> {
                        Store.removeById(this, Store.EXPENSES, o.optLong("id")); build();
                    })
                    .setNegativeButton("না", null).show());
            item.addView(del);
            box.addView(item);
        }
    }

    // ---------- Post Helper ----------
    private void buildPost(LinearLayout box) {
        final EditText topic = field("ভিডিও/পোস্টের বিষয় লেখো…");
        box.addView(topic);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(54));
        rlp.setMargins(0, dp(12), 0, dp(8));
        row.setLayoutParams(rlp);
        Button yt = glassBtn("▶ YouTube");
        yt.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        Button fb = glassBtn("f Facebook");
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        flp.setMargins(dp(10), 0, 0, 0);
        fb.setLayoutParams(flp);
        row.addView(yt); row.addView(fb);
        box.addView(row);

        final LinearLayout result = new LinearLayout(this);
        result.setOrientation(LinearLayout.VERTICAL);
        box.addView(result);

        yt.setOnClickListener(v -> generatePost(topic.getText().toString().trim(), "YouTube", result));
        fb.setOnClickListener(v -> generatePost(topic.getText().toString().trim(), "Facebook", result));

        TextView h = label("সেভ করা draft", 16, 0xFFFF5A6A, true);
        h.setPadding(0, dp(18), 0, dp(6));
        box.addView(h);
        JSONArray drafts = Store.list(this, Store.POST_DRAFTS);
        if (drafts.length() == 0) box.addView(Ui.empty(this, "💬", "এখনো কোনো draft নেই।"));
        for (int i = drafts.length() - 1; i >= 0; i--) {
            final int idx = i;
            JSONObject o = drafts.optJSONObject(i);
            if (o == null) continue;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setBackgroundResource(R.drawable.glass_card);
            item.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ilp.setMargins(0, dp(4), 0, dp(4));
            item.setLayoutParams(ilp);
            item.addView(label(o.optString("text"), 14, Color.WHITE, false));
            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            Button cp = glassBtn("📋 Copy");
            cp.setOnClickListener(v -> copy("post draft", o.optString("text")));
            Button del = glassBtn("🗑 মুছো");
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            dlp.setMargins(dp(10), 0, 0, 0);
            del.setLayoutParams(dlp);
            del.setOnClickListener(v -> new AlertDialog.Builder(this, R.style.NovaDialog)
                    .setTitle("Draft মুছবে?").setNegativeButton("না", null)
                    .setPositiveButton("হ্যাঁ, মুছো", (d,w) -> {
                        Store.removeById(this, Store.POST_DRAFTS, o.optLong("id")); build();
                    }).show());
            btns.addView(cp); btns.addView(del);
            item.addView(btns);
            box.addView(item);
        }
    }

    private void generatePost(String topic, String platform, LinearLayout result) {
        if (topic.isEmpty()) {
            Toast.makeText(this, "আগে বিষয় লেখো", Toast.LENGTH_SHORT).show();
            return;
        }
        SharedPreferences sp = getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE);
        final String key = sp.getString(SettingsActivity.KEY_GEMINI, "");
        if (key.isEmpty()) {
            Toast.makeText(this, "Gemini API key লাগবে — ⚙ Settings-এ বসাও", Toast.LENGTH_LONG).show();
            return;
        }
        final String model = SettingsActivity.resolveModel(this);
        result.removeAllViews();
        result.addView(label("ভাবছি… 🤔", 15, Color.WHITE, false));
        new Thread(() -> {
            try {
                String prompt = "তুমি একজন Bengali YouTube/Facebook content helper। "
                        + platform + "-এর জন্য এই বিষয়ে বানাও: " + topic + "\n"
                        + "ঠিক এই format-এ দাও, অন্য কথা না:\n"
                        + "TITLE1: ...\nTITLE2: ...\nTITLE3: ...\n"
                        + "DESCRIPTION: ...\nTAGS: ...\nHASHTAGS: ...\nPINNED: ...\n"
                        + "Title আকর্ষণীয় Bengali, description ২-৩ লাইন, tags comma দিয়ে, "
                        + "hashtags ৫-৮টা, pinned comment দর্শককে প্রশ্ন করা।";
                String answer = GeminiClient.ask(this, key, model,
                        "You are NOVA, a helpful Bengali content assistant.", prompt);
                runOnUiThread(() -> showPostResult(topic, platform, answer, result));
            } catch (Exception e) {
                runOnUiThread(() -> {
                    result.removeAllViews();
                    result.addView(label("দুঃখিত, বানাতে পারিনি। " + e.getMessage(), 15, 0xFFFF5A6A, false));
                });
            }
        }).start();
    }

    private void showPostResult(String topic, String platform, String answer, LinearLayout result) {
        result.removeAllViews();
        String[] keys = {"TITLE1", "TITLE2", "TITLE3", "DESCRIPTION", "TAGS", "HASHTAGS", "PINNED"};
        String[] names = {"Title ১", "Title ২", "Title ৩", "Description", "Tags", "Hashtags", "Pinned comment"};
        boolean any = false;
        for (int i = 0; i < keys.length; i++) {
            String val = extractLine(answer, keys[i]);
            if (val.isEmpty()) continue;
            any = true;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setBackgroundResource(R.drawable.glass_card);
            item.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ilp.setMargins(0, dp(4), 0, dp(4));
            item.setLayoutParams(ilp);
            item.addView(label(names[i], 13, 0xFFFF5A6A, true));
            item.addView(label(val, 15, Color.WHITE, false));
            Button cp = glassBtn("📋 Copy");
            final String v = val;
            final String nm = names[i];
            cp.setOnClickListener(x -> copy(nm, v));
            item.addView(cp);
            result.addView(item);
        }
        if (!any) result.addView(label(answer, 15, Color.WHITE, false));
        Button save = Ui.button(this, "💾 Draft সেভ করো", true);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        slp.setMargins(0, dp(10), 0, 0);
        save.setLayoutParams(slp);
        save.setOnClickListener(v -> {
            Store.add(this, Store.POST_DRAFTS, platform + " • " + topic + "\n" + answer, 0);
            Toast.makeText(this, "Draft সেভ হলো ✓", Toast.LENGTH_SHORT).show();
            build();
        });
        result.addView(save);
    }

    private String extractLine(String text, String key) {
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (t.toUpperCase(Locale.ROOT).startsWith(key + ":")) {
                return t.substring(key.length() + 1).trim();
            }
        }
        return "";
    }

    // ---------- Prayer ----------
    private void buildPrayer(LinearLayout box) {
        long[] times = PrayerTimes.today(this);
        long now = System.currentTimeMillis();
        SimpleDateFormat f = new SimpleDateFormat("hh:mm a", Locale.US);
        int next = -1;
        for (int i = 0; i < 6; i++) if (next < 0 && times[i] > now && i != 1) next = i;
        for (int i = 0; i < 6; i++) {
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setBackgroundResource(R.drawable.glass_card);
            item.setPadding(dp(18), dp(16), dp(18), dp(16));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ilp.setMargins(0, dp(4), 0, dp(4));
            item.setLayoutParams(ilp);
            TextView name = label((i == next ? "▶ " : "") + PrayerTimes.NAMES[i], 17,
                    i == next ? 0xFFFF5A6A : Color.WHITE, i == next);
            name.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            item.addView(name);
            item.addView(label(f.format(new Date(times[i])), 17, Color.WHITE, i == next));
            box.addView(item);
        }
        if (next >= 0) {
            long mins = (times[next] - now) / 60000;
            TextView tv = label("পরের ওয়াক্ত: " + PrayerTimes.NAMES[next]
                    + " — আর " + (mins / 60) + " ঘণ্টা " + (mins % 60) + " মিনিট বাকি",
                    15, 0xFF4ADE80, true);
            tv.setPadding(0, dp(12), 0, 0);
            box.addView(tv);
        }
        CheckBox remind = new CheckBox(this);
        remind.setText("⏰ ওয়াক্তের ১০ মিনিট আগে reminder দাও");
        remind.setTextColor(Color.WHITE);
        remind.setTextSize(15);
        remind.setButtonTintList(android.content.res.ColorStateList.valueOf(0xFFFF2B40));
        remind.setChecked(PrayerTimes.reminderOn(this));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, dp(16), 0, 0);
        remind.setLayoutParams(clp);
        remind.setOnCheckedChangeListener((b, checked) -> {
            if (checked && Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 31);
            }
            PrayerTimes.setReminder(this, checked);
            Toast.makeText(this, checked ? "Prayer reminder চালু ✓" : "Prayer reminder বন্ধ",
                    Toast.LENGTH_SHORT).show();
        });
        box.addView(remind);
        TextView note = label("ফোনেই solar হিসাব (MWL) — internet লাগে না। Location permission থাকলে তোমার জায়গা অনুযায়ী, না হলে ঢাকা ধরে হিসাব। "
                + "আসর এখানে shadow factor 1 অনুযায়ী; হানাফি তালিকায় আসর কিছুটা পরে হতে পারে।",
                13, 0xFFD9B8BF, false);
        note.setPadding(0, dp(12), 0, 0);
        box.addView(note);
    }

    // ---------- English ----------
    private void buildEnglish(LinearLayout box) {
        int idx = EnglishLearn.todayIndex();
        String[] w = EnglishLearn.WORDS[idx];
        EnglishLearn.markLearned(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.glass_card);
        card.setPadding(dp(18), dp(18), dp(18), dp(18));
        card.addView(label("আজকের শব্দ", 13, 0xFFFF5A6A, true));
        card.addView(label(w[0], 32, Color.WHITE, true));
        card.addView(label(w[1], 18, Color.WHITE, false));
        card.addView(label(w[2], 15, 0xFFD9B8BF, false));
        Button speak = glassBtn("🔊 উচ্চারণ শোনো");
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        splp.setMargins(0, dp(14), 0, 0);
        speak.setLayoutParams(splp);
        speak.setOnClickListener(v -> {
            if (tts != null) tts.speak(w[0] + ". " + w[2],
                    TextToSpeech.QUEUE_FLUSH, null, "nova_word");
        });
        card.addView(speak);
        box.addView(card);

        TextView prog = label(EnglishLearn.progressText(this), 15, 0xFF4ADE80, true);
        prog.setPadding(0, dp(14), 0, dp(6));
        box.addView(prog);

        Button quizBtn = glassBtn("🎯 Quiz খেলো");
        quizBtn.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(54)));
        final LinearLayout quizBox = new LinearLayout(this);
        quizBox.setOrientation(LinearLayout.VERTICAL);
        quizBtn.setOnClickListener(v -> buildQuiz(quizBox));
        box.addView(quizBtn);
        box.addView(quizBox);
    }

    private void buildQuiz(LinearLayout quizBox) {
        quizBox.removeAllViews();
        int correct = rnd.nextInt(EnglishLearn.WORDS.length);
        List<Integer> opts = new ArrayList<>();
        opts.add(correct);
        while (opts.size() < 4) {
            int o = rnd.nextInt(EnglishLearn.WORDS.length);
            if (!opts.contains(o)) opts.add(o);
        }
        Collections.shuffle(opts);
        TextView q = label("“" + EnglishLearn.WORDS[correct][0] + "” মানে কী?",
                18, Color.WHITE, true);
        q.setPadding(0, dp(16), 0, dp(8));
        quizBox.addView(q);
        for (int o : opts) {
            Button b = glassBtn(EnglishLearn.WORDS[o][1]);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
            blp.setMargins(0, dp(4), 0, dp(4));
            b.setLayoutParams(blp);
            b.setOnClickListener(v -> {
                boolean right = o == correct;
                EnglishLearn.recordQuiz(this, right);
                new AlertDialog.Builder(this, R.style.NovaDialog)
                        .setTitle(right ? "✅ ঠিক হয়েছে!" : "❌ ভুল হয়েছে")
                        .setMessage(EnglishLearn.WORDS[correct][0] + " = "
                                + EnglishLearn.WORDS[correct][1] + "\n"
                                + EnglishLearn.WORDS[correct][2] + "\n\n"
                                + EnglishLearn.progressText(this))
                        .setPositiveButton("আরেকটা", (d, w2) -> buildQuiz(quizBox))
                        .setNegativeButton("বন্ধ", (d, w2) -> build())
                        .show();
            });
            quizBox.addView(b);
        }
    }

    // ---------- Cleaner (finder only, never deletes) ----------
    private void buildCleaner(LinearLayout box) {
        box.addView(label("NOVA শুধু খুঁজে দেবে — কোনো file delete করবে না। "
                + "Delete করতে file-এ চাপ দিয়ে নিজে মুছবে।", 14, 0xFFD9B8BF, false));
        Button scan = glassBtn("🔍 বড় file + duplicate ছবি খোঁজো");
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(54));
        slp.setMargins(0, dp(14), 0, dp(8));
        scan.setLayoutParams(slp);
        box.addView(scan);
        final LinearLayout result = new LinearLayout(this);
        result.setOrientation(LinearLayout.VERTICAL);
        box.addView(result);
        scan.setOnClickListener(v -> {
            if (!hasMediaPermission()) {
                requestMediaPermission();
                Toast.makeText(this, "আগে photo/video permission দাও, তারপর আবার চাপ দাও",
                        Toast.LENGTH_LONG).show();
                return;
            }
            result.removeAllViews();
            result.addView(label("খুঁজছি… 🔍", 15, Color.WHITE, false));
            new Thread(() -> {
                List<String[]> big = findBigFiles();
                List<String[]> dup = findDuplicates();
                runOnUiThread(() -> showCleanerResult(result, big, dup));
            }).start();
        });
    }

    private boolean hasMediaPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            return checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES)
                    == PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestMediaPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_AUDIO}, 32);
        } else {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, 32);
        }
    }

    private List<String[]> queryMedia(Uri uri, String[] projection, String sort) {
        List<String[]> out = new ArrayList<>();
        try (Cursor c = getContentResolver().query(uri, projection, null, null, sort)) {
            if (c == null) return out;
            int idI = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID);
            int nameI = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME);
            int sizeI = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE);
            while (c.moveToNext() && out.size() < 3000) {
                long size = c.getLong(sizeI);
                Uri item = Uri.withAppendedPath(uri, String.valueOf(c.getLong(idI)));
                out.add(new String[]{c.getString(nameI), String.valueOf(size), item.toString()});
            }
        } catch (Exception ignored) { }
        return out;
    }

    private List<String[]> findBigFiles() {
        List<String[]> all = new ArrayList<>();
        String[] proj = {MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE};
        all.addAll(queryMedia(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, proj,
                MediaStore.MediaColumns.SIZE + " DESC"));
        all.addAll(queryMedia(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, proj,
                MediaStore.MediaColumns.SIZE + " DESC"));
        all.addAll(queryMedia(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj,
                MediaStore.MediaColumns.SIZE + " DESC"));
        List<String[]> big = new ArrayList<>();
        for (String[] f : all) {
            if (Long.parseLong(f[1]) >= 20L * 1024 * 1024) big.add(f);
        }
        Collections.sort(big, (a, b) -> Long.compare(Long.parseLong(b[1]), Long.parseLong(a[1])));
        return big.size() > 30 ? big.subList(0, 30) : big;
    }

    private List<String[]> findDuplicates() {
        String[] proj = {MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE};
        List<String[]> imgs = queryMedia(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, proj, null);
        Map<Long, List<String[]>> bySize = new HashMap<>();
        for (String[] f : imgs) {
            long size = Long.parseLong(f[1]);
            if (size < 10000) continue;
            List<String[]> l = bySize.get(size);
            if (l == null) { l = new ArrayList<>(); bySize.put(size, l); }
            l.add(f);
        }
        List<String[]> dup = new ArrayList<>();
        for (List<String[]> group : bySize.values()) {
            if (group.size() < 2) continue;
            Map<String, List<String[]>> byHash = new HashMap<>();
            for (String[] f : group) {
                String h = hashOf(Uri.parse(f[2]));
                if (h == null) continue;
                List<String[]> l = byHash.get(h);
                if (l == null) { l = new ArrayList<>(); byHash.put(h, l); }
                l.add(f);
            }
            for (List<String[]> g : byHash.values()) {
                if (g.size() > 1) dup.addAll(g);
            }
            if (dup.size() > 60) break;
        }
        return dup;
    }

    private String hashOf(Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) return null;
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format(Locale.US, "%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private void showCleanerResult(LinearLayout result, List<String[]> big, List<String[]> dup) {
        result.removeAllViews();
        result.addView(label("📦 বড় file (20MB+, top " + big.size() + ")", 16, 0xFFFF5A6A, true));
        if (big.isEmpty()) result.addView(label("বড় file পাইনি।", 14, 0xFFD9B8BF, false));
        for (String[] f : big) result.addView(fileItem(f));
        TextView h = label("🖼 Duplicate ছবি (" + dup.size() + "টা)", 16, 0xFFFF5A6A, true);
        h.setPadding(0, dp(16), 0, 0);
        result.addView(h);
        if (dup.isEmpty()) result.addView(label("Duplicate ছবি পাইনি।", 14, 0xFFD9B8BF, false));
        for (String[] f : dup) result.addView(fileItem(f));
        TextView note = label("Android-এর scoped storage-এর কারণে শুধু photo/video/audio দেখা যায়, "
                + "সব folder না। File-এ চাপ দিলে খুলবে — delete তুমি নিজে করবে, NOVA করবে না।",
                13, 0xFFD9B8BF, false);
        note.setPadding(0, dp(12), 0, 0);
        result.addView(note);
    }

    private View fileItem(String[] f) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setBackgroundResource(R.drawable.glass_card);
        item.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ilp.setMargins(0, dp(3), 0, dp(3));
        item.setLayoutParams(ilp);
        double mb = Long.parseLong(f[1]) / (1024.0 * 1024.0);
        item.addView(label(f[0], 14, Color.WHITE, false));
        item.addView(label(String.format(Locale.US, "%.1f MB", mb), 13, 0xFFFF5A6A, true));
        item.setOnClickListener(v -> {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(Uri.parse(f[2]), "*/*");
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(i);
            } catch (Exception e) {
                Toast.makeText(this, "File খুলতে পারলাম না", Toast.LENGTH_SHORT).show();
            }
        });
        return item;
    }


    // ---------- v4.0 💬 মেসেজ সহকারী ----------
    private CheckBox msgCheck(LinearLayout box, String text, boolean checked,
                              java.util.function.Consumer<Boolean> onChange) {
        CheckBox c = new CheckBox(this);
        c.setText(text);
        c.setTextColor(Color.WHITE);
        c.setTextSize(15);
        c.setButtonTintList(
                android.content.res.ColorStateList.valueOf(0xFFFF2B40));
        c.setChecked(checked);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(10), 0, 0);
        c.setLayoutParams(lp);
        c.setOnCheckedChangeListener((b, v) -> onChange.accept(v));
        box.addView(c);
        return c;
    }

    private void buildMessages(LinearLayout box) {
        SharedPreferences sp = getSharedPreferences(
                SettingsActivity.PREFS, MODE_PRIVATE);
        boolean notifAccess = hasNotificationAccess();
        boolean accessOn = NovaAccessibilityService.isEnabled(this);
        boolean on = MessageAssistant.isOn(this);

        TextView status = label(
                (on ? "✅ মেসেজ সহকারী চালু" : "⛔ মেসেজ সহকারী বন্ধ")
                        + "\n" + (notifAccess
                                ? "✅ Notification access দেওয়া আছে"
                                : "⚠ Notification access দেওয়া হয়নি — "
                                        + "মেসেজ পড়তে এটা লাগবে")
                        + "\n" + (accessOn
                                ? "✅ অ্যাপ কন্ট্রোল চালু — উত্তরে লিখতে পারবে"
                                : "⚠ অ্যাপ কন্ট্রোল বন্ধ — উত্তর লিখতে "
                                        + "Accessibility লাগবে"),
                15, on && notifAccess ? 0xFF4ADE80 : 0xFFFF5A6A, true);
        status.setBackgroundResource(R.drawable.glass_card);
        status.setPadding(dp(16), dp(16), dp(16), dp(16));
        box.addView(status);

        TextView how = label("কীভাবে কাজ করে:\n"
                + "• WhatsApp/Messenger/Telegram/imo/Facebook/SMS-এ মেসেজ "
                + "এলেই NOVA পড়ে শোনাবে আর জিজ্ঞেস করবে: উত্তর দেবে?\n"
                + "• তুমি বলো হ্যাঁ, তারপর উত্তরটা মুখে বলো — NOVA ওই "
                + "অ্যাপের chat-এ লিখে দেখাবে\n"
                + "• তুমি \"পাঠাও\" বললেই পাঠাবে, আগে কখনো না\n"
                + "• সরাসরিও বলতে পারো: বলো আসছি / WhatsApp-এ রহিমকে "
                + "লিখো আমি আসছি / শেষ মেসেজটা আবার পড়ো / কোন কোন "
                + "মেসেজ এসেছে বলো / এই চ্যাটের মেসেজ পড়ো / মেসেজটা "
                + "অনুবাদ করো / পরে উত্তর দেব",
                14, 0xFFD9B8BF, false);
        how.setPadding(0, dp(14), 0, dp(4));
        box.addView(how);

        msgCheck(box, "💬 মেসেজ সহকারী চালু করো", on, v -> {
            sp.edit().putBoolean(MessageAssistant.KEY_ON, v).apply();
            if (v && !hasNotificationAccess()) {
                new AlertDialog.Builder(this, R.style.NovaDialog)
                        .setTitle("🔔 Notification access লাগবে")
                        .setMessage("মেসেজ পড়তে Android-এর Notification "
                                + "access permission লাগবে। পরের পেজে "
                                + "NOVA AI-এর জন্য Allow করে ফিরে আসো। "
                                + "মেসেজ শুধু তোমার ফোনেই থাকবে।")
                        .setPositiveButton("Permission দাও",
                                (d, w) -> openNotificationAccess())
                        .setNegativeButton("পরে", null)
                        .show();
            } else {
                Toast.makeText(this, v ? "মেসেজ সহকারী চালু ✓"
                        : "মেসেজ সহকারী বন্ধ", Toast.LENGTH_SHORT).show();
            }
            build();
        });

        Button permBtn = glassBtn("🔔 Notification access পেজ খোলো");
        permBtn.setOnClickListener(v -> openNotificationAccess());
        box.addView(permBtn);
        Button accessBtn = glassBtn(accessOn
                ? "⚙ Accessibility settings (অ্যাপ কন্ট্রোল)"
                : "🖐 অ্যাপ কন্ট্রোল চালু করো — উত্তর লিখতে লাগবে");
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(54));
        abLp.setMargins(0, dp(10), 0, 0);
        accessBtn.setLayoutParams(abLp);
        accessBtn.setOnClickListener(
                v -> NovaAccessibilityService.openSettings(this));
        box.addView(accessBtn);

        TextView appsHead = label("কোন অ্যাপের মেসেজ পড়বে?", 16,
                0xFFFF5A6A, true);
        appsHead.setPadding(0, dp(18), 0, 0);
        box.addView(appsHead);
        for (String[] a : MessageAssistant.APPS) {
            final String key = a[0];
            msgCheck(box, a[1], MessageAssistant.appAllowed(this, key),
                    v -> sp.edit().putBoolean(
                            MessageAssistant.appKey(key), v).apply());
        }
        msgCheck(box, "অন্য সব মেসেজ অ্যাপও (Viber/Signal/Instagram...)",
                sp.getBoolean(MessageAssistant.KEY_APP_ALL, false),
                v -> sp.edit().putBoolean(
                        MessageAssistant.KEY_APP_ALL, v).apply());

        TextView optHead = label("পড়ার নিয়ম", 16, 0xFFFF5A6A, true);
        optHead.setPadding(0, dp(18), 0, 0);
        box.addView(optHead);
        msgCheck(box, "পুরো মেসেজ পড়ে শোনাও (বন্ধ = শুধু কে পাঠালো)",
                MessageAssistant.readFull(this),
                v -> sp.edit().putBoolean(
                        MessageAssistant.KEY_READ_FULL, v).apply());
        msgCheck(box, "মেসেজ পড়ে জিজ্ঞেস করো: উত্তর দেবে?",
                MessageAssistant.askReply(this),
                v -> sp.edit().putBoolean(
                        MessageAssistant.KEY_ASK_REPLY, v).apply());
        box.addView(label("🛡 OTP/ব্যাংকের মেসেজ সবসময় গোপন থাকবে — বন্ধ করা যায় না", 15, Color.WHITE, false));
        msgCheck(box, "🌙 রাতে চুপ থাকো (রাত ১১টা – সকাল ৭টা, "
                        + "মেসেজ inbox-এ থাকবে)",
                sp.getBoolean(MessageAssistant.KEY_QUIET_ON, false),
                v -> sp.edit().putBoolean(MessageAssistant.KEY_QUIET_ON, v)
                        .putInt(MessageAssistant.KEY_QUIET_FROM, 23)
                        .putInt(MessageAssistant.KEY_QUIET_TO, 7).apply());
        TextView callNote = label("কলে কথা বলার সময় NOVA মেসেজ পড়বে "
                + "না, inbox-এ রেখে দেবে।", 13, 0xFFD9B8BF, false);
        callNote.setPadding(0, dp(8), 0, 0);
        box.addView(callNote);

        TextView autoHead = label("😴 ব্যস্ত মোড (auto-reply)", 16,
                0xFFFF5A6A, true);
        autoHead.setPadding(0, dp(18), 0, 0);
        box.addView(autoHead);
        TextView autoWarn = label("⚠ চালু থাকলে মেসেজ এলেই নিচের "
                + "লেখাটা তোমাকে না জিজ্ঞেস করেই পাঠিয়ে দেবে। "
                + "OTP/ব্যাংকের মেসেজে কখনো পাঠাবে না। মুখেও বলতে "
                + "পারো: ব্যস্ত মোড চালু / বন্ধ।",
                13, 0xFFD9B8BF, false);
        autoWarn.setPadding(0, dp(6), 0, dp(8));
        box.addView(autoWarn);
        final EditText autoField = field("ব্যস্ত মোডের উত্তর লেখো");
        autoField.setText(MessageAssistant.autoText(this));
        box.addView(autoField);
        msgCheck(box, "ব্যস্ত মোড চালু করো",
                MessageAssistant.autoReplyOn(this), v -> {
                    sp.edit().putBoolean(MessageAssistant.KEY_AUTO, v)
                            .putString(MessageAssistant.KEY_AUTO_TEXT,
                                    autoField.getText().toString().trim())
                            .apply();
                    Toast.makeText(this, v
                            ? "⚠ ব্যস্ত মোড চালু — মেসেজ এলেই উত্তর যাবে"
                            : "ব্যস্ত মোড বন্ধ", Toast.LENGTH_LONG).show();
                });
        Button saveAuto = glassBtn("💾 ব্যস্ত মোডের লেখা সেভ করো");
        saveAuto.setOnClickListener(v -> {
            sp.edit().putString(MessageAssistant.KEY_AUTO_TEXT,
                    autoField.getText().toString().trim()).apply();
            Toast.makeText(this, "সেভ হলো ✓", Toast.LENGTH_SHORT).show();
        });
        box.addView(saveAuto);

        TextView inboxHead = label("📥 আসা মেসেজ (শুধু এই ফোনে থাকে)",
                16, 0xFFFF5A6A, true);
        inboxHead.setPadding(0, dp(20), 0, dp(8));
        box.addView(inboxHead);
        JSONArray arr = MessageAssistant.inbox(this);
        if (arr.length() == 0) {
            box.addView(label("এখনো কোনো মেসেজ আসেনি। সহকারী চালু করে "
                    + "Notification access দিলে মেসেজ এখানে আসবে।",
                    14, 0xFFD9B8BF, false));
        }
        for (int i = arr.length() - 1; i >= 0; i--) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            final long id = o.optLong("id");
            final String appLabel = o.optString("appLabel");
            final String sender = o.optString("sender");
            final String text = o.optString("text");
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.glass_card);
            card.setPadding(dp(16), dp(12), dp(16), dp(12));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            clp.setMargins(0, dp(4), 0, dp(4));
            card.setLayoutParams(clp);
            card.addView(label((o.optBoolean("read") ? "" : "🔴 ")
                    + appLabel + " — " + sender + "  ·  "
                    + MessageAssistant.timeText(o.optLong("ts"))
                    + (o.optBoolean("replied") ? "  ·  উত্তর দেওয়া ✓" : ""),
                    14, 0xFFFF5A6A, true));
            card.addView(label(text, 15, Color.WHITE, false));
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            Button readBtn = glassBtn("🔊 পড়ো");
            readBtn.setLayoutParams(
                    new LinearLayout.LayoutParams(0, dp(48), 1f));
            readBtn.setOnClickListener(v -> speakBn(
                    appLabel + "-এ " + sender + ": " + text));
            row.addView(readBtn);
            Button replyBtn = glassBtn("↩ উত্তর দাও");
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    0, dp(48), 1f);
            rlp.setMargins(dp(10), 0, 0, 0);
            replyBtn.setLayoutParams(rlp);
            replyBtn.setOnClickListener(v -> replyDialog(id, appLabel,
                    sender));
            row.addView(replyBtn);
            card.addView(row);
            box.addView(card);
        }
        if (arr.length() > 0) {
            Button clearBtn = glassBtn("🗑 সব মেসেজ মুছে ফেলো");
            LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
            cbLp.setMargins(0, dp(12), 0, 0);
            clearBtn.setLayoutParams(cbLp);
            clearBtn.setOnClickListener(v -> new AlertDialog.Builder(this, R.style.NovaDialog)
                    .setTitle("সব মেসেজ মুছবে?")
                    .setMessage("Inbox-এর সব মেসেজ এই ফোন থেকে মুছে "
                            + "যাবে। অ্যাপের chat মুছবে না।")
                    .setPositiveButton("মুছো", (d, w) -> {
                        MessageAssistant.clearInbox(this);
                        build();
                    })
                    .setNegativeButton("না", null)
                    .show());
            box.addView(clearBtn);
        }

        TextView privacy = label("🔒 মেসেজ শুধু এই ফোনেই সেভ থাকে, "
                + "backup export-এ যায় না। উত্তর পাঠানোর আগে সবসময় "
                + "তোমার অনুমতি নেবে (ব্যস্ত মোড ছাড়া)। কিছু অ্যাপ "
                + "notification-এ পুরো মেসেজ দেখায় না, সেখানে যতটুকু "
                + "দেখায় ততটুকুই পড়বে।",
                13, 0xFFD9B8BF, false);
        privacy.setPadding(0, dp(14), 0, 0);
        box.addView(privacy);
    }

    private void speakBn(String text) {
        if (tts == null) return;
        try {
            tts.setLanguage(new Locale("bn", "BD"));
            VoiceOut.applyFemaleVoice(tts);
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nova_msg");
        } catch (Exception ignored) { }
    }

    private void replyDialog(long id, String appLabel, String sender) {
        final EditText input = field("উত্তর লেখো, বা voice-এ বলো");
        new AlertDialog.Builder(this, R.style.NovaDialog)
                .setTitle("↩ " + appLabel + " — " + sender)
                .setMessage("উত্তর লিখে দাও, NOVA chat-এ লিখে দেখাবে। "
                        + "পাঠানোর আগে তোমার অনুমতি নেবে। Voice-এ "
                        + "বলতে চাইলে এই box বন্ধ করে বলো: উত্তর দাও")
                .setView(input)
                .setPositiveButton("লিখে দাও", (d, w) -> {
                    String text = input.getText().toString().trim();
                    if (text.isEmpty()) {
                        MessageAssistant.beginReply(this, id);
                        Toast.makeText(this,
                                "এবার voice-এ উত্তরটা বলো",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    MessageAssistant.prepareReplyText(this, id, text,
                            msg -> Toast.makeText(this, msg,
                                    Toast.LENGTH_LONG).show());
                })
                .setNegativeButton("বাতিল", null)
                .show();
    }

// ---------- v4.1 👋 Two Stranger চ্যাট (assisted only) ----------
    private void tsSpeak(String text) {
        try {
            if (tts != null) {
                tts.setLanguage(new Locale("bn", "BD"));
                VoiceOut.applyFemaleVoice(tts);
                tts.setPitch(1.25f);
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ts");
            }
        } catch (Exception ignored) { }
    }

    private Button tsBtn(LinearLayout box, String text) {
        Button b = glassBtn(text);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(54));
        lp.setMargins(0, dp(10), 0, 0);
        b.setLayoutParams(lp);
        box.addView(b);
        return b;
    }

    private void buildTwoStranger(LinearLayout box) {
        boolean accessOn = NovaAccessibilityService.isEnabled(this);

        TextView status = label(
                "🌐 সাইট: twostrangers.bd (আসল সাইট, browser-এ খুলবে)\n"
                + (accessOn
                        ? "✅ অ্যাপ কন্ট্রোল চালু — মেসেজ পড়া/লেখা যাবে"
                        : "⚠ অ্যাপ কন্ট্রোল বন্ধ — মেসেজ পড়া/লেখার "
                                + "জন্য Accessibility চালু করো")
                + "\n🛡 NOVA নিজে নিজে কথা বলবে না — প্রতিটা মেসেজ "
                + "লিখে দেখাবে, তুমি \"পাঠাও\" বললেই শুধু পাঠাবে।",
                15, accessOn ? 0xFF4ADE80 : 0xFFFF5A6A, true);
        status.setBackgroundResource(R.drawable.glass_card);
        status.setPadding(dp(16), dp(16), dp(16), dp(16));
        box.addView(status);

        TextView how = label("কীভাবে কাজ করে:\n"
                + "1. নিচে নিজের নাম আর পরিচয় বসিয়ে Save করো\n"
                + "2. \"সাইট খোলো\" — তুমি নিজে Start chatting চাপ দাও, "
                + "18+ আর নিয়মের confirm নিজে করো\n"
                + "3. চ্যাট শুরু হলে \"নাম জিজ্ঞেস করো\" / \"পরিচয় দাও\" — "
                + "NOVA লিখে দেখাবে, \"পাঠাও\" বললেই পাঠাবে\n"
                + "4. মেসেজ এলে \"মেসেজ পড়ো\" — পড়ে শোনাবে। "
                + "\"উত্তর সাজাও\" বললে Gemini ভদ্র উত্তর সাজিয়ে দেবে, "
                + "তবু পাঠানো তোমার অনুমতিতে\n"
                + "5. মুখেও হয়: \"Two Stranger খোলো\", \"মেসেজ পড়ো\", "
                + "\"নাম জিজ্ঞেস করো\", \"উত্তর সাজাও\", \"নতুন চ্যাট\", "
                + "\"থামো\"\n\n"
                + "মনে রেখো: ওপাশের মানুষ ছেলে না মেয়ে NOVA জানতে "
                + "পারে না — নাম জিজ্ঞেস করে পরিচিত হও, কথা চালাবে "
                + "কিনা সিদ্ধান্ত তোমার, না চাইলে নতুন চ্যাট (Next)। "
                + "নিজের ফোন নম্বর, ঠিকানা, Facebook/WhatsApp দিও না। "
                + "কেউ টাকা চাইলে সেটা প্রতারণা — চ্যাট বন্ধ করে "
                + "সাইটে Report/Block করো। খারাপ আচরণ করো না, "
                + "না শুনলে সম্মান করে বিদায় বলো।",
                14, 0xFFD9B8BF, false);
        how.setPadding(0, dp(14), 0, dp(6));
        box.addView(how);

        // --- profile (Md's own words, saved only on this phone) ---
        TextView profHead = label("👤 আমার পরিচয় (তুমি নিজে লিখবে)",
                16, 0xFFFF5A6A, true);
        profHead.setPadding(0, dp(14), 0, dp(8));
        box.addView(profHead);

        final EditText nameField = field("তোমার নাম (যেমন: তৌহিদ)");
        nameField.setText(TwoStranger.myName(this));
        box.addView(nameField);
        final EditText introField = field(
                "আমার পরিচয় (যেমন: হাই, আমি তৌহিদ, বাংলাদেশ থেকে "
                        + "বলছি। তোমার নাম কী?)");
        introField.setText(TwoStranger.myIntro(this));
        LinearLayout.LayoutParams inLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        inLp.setMargins(0, dp(10), 0, 0);
        introField.setLayoutParams(inLp);
        box.addView(introField);
        final EditText openField = field(
                "প্রথম লাইন — {নাম} লিখলে তোমার নাম বসবে");
        openField.setText(TwoStranger.openingTemplate(this));
        LinearLayout.LayoutParams opLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        opLp.setMargins(0, dp(10), 0, 0);
        openField.setLayoutParams(opLp);
        box.addView(openField);

        final TextView result = label("", 15, Color.WHITE, false);
        result.setBackgroundResource(R.drawable.glass_card);
        result.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams resLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        resLp.setMargins(0, dp(16), 0, 0);
        result.setLayoutParams(resLp);

        final AppControl.Reply show = text -> runOnUiThread(() -> {
            result.setText(text);
            tsSpeak(text);
        });

        Button saveBtn = tsBtn(box, "💾 পরিচয় Save করো");
        saveBtn.setOnClickListener(v -> {
            TwoStranger.saveProfile(this,
                    nameField.getText().toString(),
                    introField.getText().toString(),
                    openField.getText().toString());
            result.setText("পরিচয় Save হলো ✓\nপ্রথম লাইন হবে: \""
                    + TwoStranger.openingText(this) + "\"");
            Toast.makeText(this, "Save হলো ✓", Toast.LENGTH_SHORT).show();
        });

        if (!accessOn) {
            Button accessBtn = tsBtn(box,
                    "🖐 অ্যাপ কন্ট্রোল চালু করো — মেসেজ পড়া/লেখার জন্য");
            accessBtn.setOnClickListener(
                    v -> NovaAccessibilityService.openSettings(this));
        }

        TextView actHead = label("💬 চ্যাট", 16, 0xFFFF5A6A, true);
        actHead.setPadding(0, dp(18), 0, 0);
        box.addView(actHead);

        Button openBtn = tsBtn(box, "🌐 সাইট খোলো (twostrangers.bd)");
        openBtn.setOnClickListener(v -> {
            TwoStranger.saveProfile(this,
                    nameField.getText().toString(),
                    introField.getText().toString(),
                    openField.getText().toString());
            TwoStranger.openSite(this, show);
        });
        Button readBtn = tsBtn(box, "🔊 মেসেজ পড়ো");
        readBtn.setOnClickListener(v -> TwoStranger.readChat(this, show));
        Button askBtn = tsBtn(box, "🙋 নাম জিজ্ঞেস করো (লিখে দেখাবে)");
        askBtn.setOnClickListener(v -> new Thread(() ->
                TwoStranger.prepareDraft(this,
                        TwoStranger.openingText(this), show)).start());
        Button introBtn = tsBtn(box, "👤 পরিচয় দাও (লিখে দেখাবে)");
        introBtn.setOnClickListener(v -> new Thread(() ->
                TwoStranger.prepareDraft(this,
                        TwoStranger.introText(this), show)).start());
        Button suggestBtn = tsBtn(box, "✨ উত্তর সাজাও (Gemini)");
        suggestBtn.setOnClickListener(
                v -> TwoStranger.suggestReply(this, show));
        Button byeBtn = tsBtn(box, "👋 বিদায় বলো (লিখে দেখাবে)");
        byeBtn.setOnClickListener(v -> new Thread(() ->
                TwoStranger.prepareDraft(this,
                        TwoStranger.byeText(), show)).start());
        Button nextBtn = tsBtn(box, "⏭ নতুন চ্যাট (Next)");
        nextBtn.setOnClickListener(v -> TwoStranger.nextChat(this, show));

        TextView ownHead = label("✍ নিজের উত্তর নিজে লেখো",
                16, 0xFFFF5A6A, true);
        ownHead.setPadding(0, dp(18), 0, dp(8));
        box.addView(ownHead);
        final EditText ownField = field("তোমার উত্তরটা এখানে লেখো");
        box.addView(ownField);
        Button ownBtn = tsBtn(box, "✍ লিখে দেখাও (এখনো পাঠাবে না)");
        ownBtn.setOnClickListener(v -> {
            String t = ownField.getText().toString().trim();
            if (t.isEmpty()) {
                result.setText("আগে উত্তরটা লেখো।");
                return;
            }
            new Thread(() -> TwoStranger.prepareDraft(this, t, show))
                    .start();
        });

        TextView confirmHead = label("✅ পাঠানোর অনুমতি (তুমি না বললে "
                + "কিছুই যাবে না)", 16, 0xFFFF5A6A, true);
        confirmHead.setPadding(0, dp(18), 0, 0);
        box.addView(confirmHead);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56));
        rowLp.setMargins(0, dp(10), 0, 0);
        row.setLayoutParams(rowLp);
        Button sendBtn = Ui.button(this, "📤 পাঠাও", true);
        sendBtn.setLayoutParams(
                new LinearLayout.LayoutParams(0, dp(56), 1f));
        sendBtn.setOnClickListener(
                v -> TwoStranger.confirmSend(this, show));
        row.addView(sendBtn);
        Button noBtn = glassBtn("🚫 পাঠাবো না");
        LinearLayout.LayoutParams noLp =
                new LinearLayout.LayoutParams(0, dp(56), 1f);
        noLp.setMargins(dp(10), 0, 0, 0);
        noBtn.setLayoutParams(noLp);
        noBtn.setOnClickListener(
                v -> TwoStranger.discardDraft(this, show));
        row.addView(noBtn);
        box.addView(row);

        Button stopBtn = tsBtn(box, "🛑 থামো — সব বন্ধ করো");
        stopBtn.setOnClickListener(v -> {
            TwoStranger.stopSession();
            result.setText("থামলাম। কিছু পাঠাইনি।");
        });

        box.addView(result);
        result.setText(TwoStranger.hasDraft()
                ? "তৈরি মেসেজ: \"" + TwoStranger.currentDraft()
                        + "\"\nপাঠাতে উপরে 📤 পাঠাও চাপ দাও, "
                        + "নয়তো মুখে বলো: পাঠাও"
                : "পরিচয় বসিয়ে Save করো, তারপর সাইট খোলো। "
                        + "প্রতিটা মেসেজ তোমার অনুমতি ছাড়া যাবে না।");
    }

    // ---------- Notification reader ----------
    private void buildNotification(LinearLayout box) {
        box.addView(label("চালু থাকলে SMS / WhatsApp / Messenger-এর notification এলে "
                + "NOVA মুখে বলবে কে পাঠিয়েছে। পুরো মেসেজ পড়া আর মুখে উত্তর লেখার "
                + "জন্য 💬 মেসেজ সহকারী ব্যবহার করো (Menu-তে আছে)।",
                15, Color.WHITE, false));
        CheckBox toggle = new CheckBox(this);
        toggle.setText("🔔 Notification reader চালু করো");
        toggle.setTextColor(Color.WHITE);
        toggle.setTextSize(16);
        toggle.setButtonTintList(android.content.res.ColorStateList.valueOf(0xFFFF2B40));
        toggle.setChecked(NovaNotificationListener.isReaderOn(this));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, dp(16), 0, 0);
        toggle.setLayoutParams(clp);
        toggle.setOnCheckedChangeListener((b, checked) -> {
            getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE).edit()
                    .putBoolean(SettingsActivity.KEY_NOTIF_READER, checked).apply();
            if (checked && !hasNotificationAccess()) {
                new AlertDialog.Builder(this, R.style.NovaDialog)
                        .setTitle("🔔 Notification access লাগবে")
                        .setMessage("Android-এর নিয়মে notification পড়তে system permission লাগবে। "
                                + "পরের পেজে NOVA AI-এর জন্য Allow করে ফিরে আসো।")
                        .setPositiveButton("Permission দাও", (d, w) -> openNotificationAccess())
                        .setNegativeButton("পরে", null)
                        .show();
            } else {
                Toast.makeText(this, checked ? "Notification reader চালু ✓"
                        : "Notification reader বন্ধ — আর বলবে না", Toast.LENGTH_SHORT).show();
            }
        });
        box.addView(toggle);
        Button perm = glassBtn("⚙ Notification access পেজ খোলো");
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(54));
        plp.setMargins(0, dp(14), 0, 0);
        perm.setLayoutParams(plp);
        perm.setOnClickListener(v -> openNotificationAccess());
        box.addView(perm);
        TextView status = label(hasNotificationAccess()
                ? "✅ Notification access দেওয়া আছে" : "⚠ Notification access এখনো দেওয়া হয়নি",
                14, 0xFF4ADE80, true);
        status.setPadding(0, dp(14), 0, 0);
        box.addView(status);
    }

    private boolean hasNotificationAccess() {
        String enabled = Settings.Secure.getString(getContentResolver(),
                "enabled_notification_listeners");
        return enabled != null && enabled.contains(getPackageName());
    }

    private void openNotificationAccess() {
        try {
            startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
        } catch (Exception e) {
            Toast.makeText(this, "পেজ খুলতে পারলাম না", Toast.LENGTH_SHORT).show();
        }
    }
}
