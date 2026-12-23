package com.nova.ai;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.util.Base64;
import android.view.Gravity;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * v4.8 — 🎙 কণ্ঠ স্টুডিও (Voice Studio), red/black like the Menu.
 *
 * Md's reference screenshots: কী বানাবে? hub, কণ্ঠ বাছুন with
 * category chips + persona cards, কাজের ধরন ও স্ক্রিপ্ট (২৬ ধরন),
 * ভয়েস ক্লোন, নতুন কণ্ঠ, কথা থেকে লেখা (SRT), নয়েজ পরিষ্কার, জমা.
 * Only the working ability is added; NOVA's design stays.
 *
 * Safeguards: cloning only Md's own voice with explicit consent
 * checkbox + "এটা আমার নিজের গলা" confirmation; nothing uploads
 * or posts without his tap; keys only from Settings.
 */
public class VoiceStudioActivity extends Activity {

    private LinearLayout root;
    private String screen = "open";
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private MediaPlayer player;
    private SpeechRecognizer recognizer;
    private volatile boolean cancelled = false;

    // script screen state
    private String scriptType = "গল্প";
    private int scriptLength = 1;
    private String lastScript = "";
    private String lastScriptTopic = "";

    // clone screen state
    private MediaRecorder recorder;
    private File cloneSample;
    private long cloneStartedAt = 0;
    private boolean recording = false;

    private static final int REQ_PICK_SRT = 481;
    private static final int REQ_PICK_NOISE = 482;
    private static final long SRT_MAX_BYTES = 15L * 1024 * 1024;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_hub);
        root = findViewById(R.id.hubRoot);
        String s = getIntent().getStringExtra("screen");
        if (s != null && !s.isEmpty()) screen = s;
        initTts();
        build();
    }

    @Override
    protected void onDestroy() {
        cancelled = true;
        stopPlayer();
        try { if (recorder != null) { recorder.release(); recorder = null; } }
        catch (Exception ignored) { }
        if (recognizer != null) {
            try { recognizer.destroy(); } catch (Exception ignored) { }
        }
        if (tts != null) {
            try { tts.stop(); tts.shutdown(); } catch (Exception ignored) { }
        }
        super.onDestroy();
    }

    // ---------- small UI helpers (red/black, like Menu/VideoGen) ----------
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

    private Button redBtn(String text) {
        return Ui.button(this, text, true);
    }

    private EditText field(String hint) {
        EditText et = new EditText(this);
        et.setHint(hint);
        Ui.styleField(et);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, dp(6));
        et.setLayoutParams(lp);
        return et;
    }

    private TextView card(String text) {
        return Ui.cardText(this, text);
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE);
    }

    private String geminiKey() {
        String k = prefs().getString(SettingsActivity.KEY_GEMINI, "");
        return k == null ? "" : k.trim();
    }

    private String elevenKey() {
        String k = prefs().getString(SettingsActivity.KEY_ELEVEN, "");
        return k == null ? "" : k.trim();
    }

    // ---------- screen scaffolding ----------
    private void build() {
        root.removeAllViews();
        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(box);
        root.addView(scroll);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = label("←", 24, Color.WHITE, true);
        back.setBackgroundResource(R.drawable.glass_card);
        back.setGravity(Gravity.CENTER);
        back.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        back.setOnClickListener(v -> {
            if ("open".equals(screen)) finish();
            else { screen = "open"; build(); }
        });
        head.addView(back);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMargins(dp(14), 0, 0, 0);
        titles.setLayoutParams(tlp);
        titles.addView(label("🎙 কণ্ঠ স্টুডিও", 26, Color.WHITE, true));
        titles.addView(label("কণ্ঠ বাছো, স্ক্রিপ্ট বানাও, গলা তৈরি করো",
                13, 0xFFD9B8BF, false));
        head.addView(titles);
        box.addView(head);

        switch (screen) {
            case "voices": buildVoices(box, VoiceStudio.CAT_ALL); break;
            case "script": buildScript(box); break;
            case "clone": buildClone(box); break;
            case "design": buildDesign(box); break;
            case "srt": buildSrt(box); break;
            case "noise": buildNoise(box); break;
            case "joma": buildJoma(box); break;
            default: buildHub(box); break;
        }
        Ui.polishTree(root);
        Ui.animateIn(root);
    }

    private void openScreen(String s) {
        screen = s;
        build();
    }

    // ---------- কী বানাবে? hub ----------
    private void buildHub(LinearLayout box) {
        TextView h = label("কী বানাবে?", 24, Color.WHITE, true);
        h.setPadding(0, dp(18), 0, dp(10));
        box.addView(h);
        VoiceStudio.Persona sel = VoiceStudio.selectedPersona(this);
        LinearLayout now = new LinearLayout(this);
        now.setOrientation(LinearLayout.HORIZONTAL);
        now.setGravity(Gravity.CENTER_VERTICAL);
        now.setBackground(Ui.glass(this, 22, true));
        now.setElevation(dp(3));
        now.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams nowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        nowLp.setMargins(0, 0, 0, dp(10));
        now.setLayoutParams(nowLp);
        now.addView(Ui.avatar(this, sel.name.substring(0, 1),
                sel.name.hashCode(), 52));
        LinearLayout nowText = new LinearLayout(this);
        nowText.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ntLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        ntLp.setMargins(dp(14), 0, 0, 0);
        nowText.setLayoutParams(ntLp);
        nowText.addView(label("এখনকার কণ্ঠ: " + sel.name + " (" + sel.style + ")",
                16, Color.WHITE, true));
        nowText.addView(label(elevenKey().isEmpty()
                        ? "ElevenLabs key নেই — ফোনের গলা দিয়ে চলবে। Settings-এ key বসালে আসল গলা পাবে।"
                        : "ElevenLabs key আছে ✓ আসল গলায় শুনবে।",
                13, 0xFFD9B8BF, false));
        now.addView(nowText);
        box.addView(now);

        String[][] cards = {
                {"🎙", "কণ্ঠ বাছুন", "মুখে চাপ দিয়ে শোনো, পছন্দের গলা বেছে নাও", "voices"},
                {"📝", "কাজের ধরন ও স্ক্রিপ্ট", "সেলস, খবর, টিপস, বিজ্ঞাপনসহ ২৬টা ধরন। টপিক দিলে লেখাও তৈরি", "script"},
                {"🧬", "ভয়েস ক্লোন", "একবার রেকর্ড করো, তারপর যা লিখবে তোমার গলায় শুনবে", "clone"},
                {"✨", "নতুন কণ্ঠ", "বর্ণনা লিখলেই কণ্ঠ তৈরি", "design"},
                {"📄", "কথা থেকে লেখা", "অডিও বা ভিডিও থেকে SRT subtitle", "srt"},
                {"🔇", "নয়েজ পরিষ্কার", "অডিওর পেছনের শব্দ কমিয়ে পরিষ্কার করা", "noise"},
                {"🗂", "জমা", "আমার তৈরি স্ক্রিপ্ট, অডিও, SRT আর ভিডিও", "joma"},
        };
        for (String[] c : cards) {
            final String target = c[3];
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            Ui.cardSurface(row);
            row.setPadding(dp(16), dp(16), dp(16), dp(16));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(5), 0, dp(5));
            row.setLayoutParams(lp);
            row.addView(Ui.avatar(this, c[0], c[1].hashCode(), 52));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            tLp.setMargins(dp(14), 0, dp(8), 0);
            texts.setLayoutParams(tLp);
            texts.addView(label(c[1], 17, Color.WHITE, true));
            texts.addView(label(c[2], 13, 0xFFD9B8BF, false));
            row.addView(texts);
            row.addView(label("›", 28, 0xFFFF5A6A, true));
            row.setContentDescription(c[1]);
            row.setOnClickListener(v -> openScreen(target));
            box.addView(row);
        }
    }

    // ---------- কণ্ঠ বাছুন ----------
    private void buildVoices(LinearLayout box, String category) {
        TextView h = label("কণ্ঠ বাছুন", 22, Color.WHITE, true);
        h.setPadding(0, dp(16), 0, 0);
        box.addView(h);
        box.addView(label("▶ চাপ দিয়ে শোনো, পছন্দ হলে বাছুন চাপো",
                13, 0xFFD9B8BF, false));

        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        for (String cat : VoiceStudio.CATEGORIES) {
            final String c = cat;
            Button chip = glassBtn(cat);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(dp(3), dp(8), dp(3), dp(8));
            chip.setLayoutParams(lp);
            Ui.chip(chip, cat.equals(category));
            chip.setOnClickListener(v -> {
                root.removeAllViews();
                ScrollView scroll = new ScrollView(this);
                scroll.setLayoutParams(new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.MATCH_PARENT));
                LinearLayout inner = new LinearLayout(this);
                inner.setOrientation(LinearLayout.VERTICAL);
                scroll.addView(inner);
                root.addView(scroll);
                LinearLayout head = new LinearLayout(this);
                head.setOrientation(LinearLayout.HORIZONTAL);
                head.setGravity(Gravity.CENTER_VERTICAL);
                TextView back = label("←", 24, Color.WHITE, true);
                back.setBackgroundResource(R.drawable.glass_card);
                back.setGravity(Gravity.CENTER);
                back.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
                back.setOnClickListener(vv -> { screen = "open"; build(); });
                head.addView(back);
                TextView t = label("  🎙 কণ্ঠ স্টুডিও", 22, Color.WHITE, true);
                head.addView(t);
                inner.addView(head);
                buildVoices(inner, c);
                Ui.polishTree(root);
            });
            chips.addView(chip);
        }
        box.addView(chips);

        List<VoiceStudio.Persona> list = VoiceStudio.filterByCategory(
                VoiceStudio.allPersonas(this), category);
        if (list.isEmpty()) {
            box.addView(card(VoiceStudio.CAT_MINE.equals(category)
                    ? "এখানে তোমার ক্লোন/তৈরি কণ্ঠ থাকবে। ভয়েস ক্লোন বা নতুন কণ্ঠ থেকে বানাও।"
                    : "এই ধরনে কোনো কণ্ঠ নেই।"));
            return;
        }
        String selectedId = prefs().getString(VoiceStudio.KEY_PERSONA, "");
        for (VoiceStudio.Persona persona : list) {
            final VoiceStudio.Persona p = persona;
            boolean isSel = p.id.equals(selectedId);
            LinearLayout cardBox = new LinearLayout(this);
            cardBox.setOrientation(LinearLayout.HORIZONTAL);
            cardBox.setGravity(Gravity.CENTER_VERTICAL);
            cardBox.setBackground(Ui.glass(this, 22, isSel));
            cardBox.setElevation(dp(3));
            cardBox.setPadding(dp(16), dp(14), dp(14), dp(14));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(5), 0, dp(5));
            cardBox.setLayoutParams(lp);
            cardBox.addView(Ui.avatar(this, p.name.substring(0, 1),
                    p.name.hashCode(), 60));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            tLp.setMargins(dp(14), 0, dp(8), 0);
            texts.setLayoutParams(tLp);
            texts.addView(label(p.name, 18, Color.WHITE, true));
            texts.addView(label(p.style
                    + ("female".equals(p.gender) ? " · নারী" : " · পুরুষ"),
                    13, 0xFFD9B8BF, false));
            cardBox.addView(texts);
            Button preview = glassBtn("▶");
            preview.setContentDescription(p.name + " শোনো");
            LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(
                    dp(52), dp(52));
            pvLp.setMargins(0, 0, dp(8), 0);
            preview.setLayoutParams(pvLp);
            preview.setOnClickListener(v -> previewPersona(p));
            cardBox.addView(preview);
            Button choose = isSel ? redBtn("✓ বাছাই করা") : glassBtn("বাছুন");
            choose.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(52)));
            choose.setOnClickListener(v -> {
                VoiceStudio.selectPersona(this, p);
                toast(p.name + "-এর গলা বাছাই হলো। এখন থেকে NOVA আর ভিডিও narration এই গলায় হবে।");
                build();
            });
            cardBox.addView(choose);
            if (p.custom) {
                Button del = glassBtn("🗑");
                del.setContentDescription(p.name + " মুছে দাও");
                LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                        dp(52), dp(52));
                dLp.setMargins(dp(8), 0, 0, 0);
                del.setLayoutParams(dLp);
                del.setOnClickListener(v -> confirmDeleteCustom(p));
                cardBox.addView(del);
            }
            box.addView(cardBox);
        }
    }

    private void confirmDeleteCustom(VoiceStudio.Persona p) {
        new AlertDialog.Builder(this, R.style.NovaDialog)
                .setTitle(p.name + " মুছে দেবে?")
                .setMessage("এই কণ্ঠটা জমা থেকে মুছে যাবে"
                        + (p.elevenId.isEmpty() ? "।"
                                : ", ElevenLabs থেকেও মুছতে চেষ্টা করব।"))
                .setPositiveButton("হ্যাঁ, মুছো", (d, w) -> deleteCustom(p))
                .setNegativeButton("না", null)
                .show();
    }

    private void deleteCustom(VoiceStudio.Persona p) {
        JSONArray arr = Store.list(this, Store.VOICE_CUSTOM);
        JSONArray keep = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && !p.id.equals(o.optString("id"))) keep.put(o);
        }
        Store.save(this, Store.VOICE_CUSTOM, keep);
        if (!p.elevenId.isEmpty() && !elevenKey().isEmpty()) {
            final String vid = p.elevenId;
            new Thread(() -> {
                try {
                    HttpURLConnection conn = (HttpURLConnection) new URL(
                            "https://api.elevenlabs.io/v1/voices/" + vid).openConnection();
                    conn.setRequestMethod("DELETE");
                    conn.setRequestProperty("xi-api-key", elevenKey());
                    conn.setConnectTimeout(12000);
                    conn.setReadTimeout(20000);
                    conn.getResponseCode();
                    conn.disconnect();
                } catch (Exception ignored) { }
            }).start();
        }
        toast(p.name + " মুছে গেল।");
        build();
    }

    // ---------- TTS preview / speak in persona ----------
    private void initTts() {
        try {
            tts = new TextToSpeech(this, status -> {
                ttsReady = status == TextToSpeech.SUCCESS;
                if (ttsReady) setTtsLanguage();
            });
        } catch (Exception ignored) { }
    }

    private void setTtsLanguage() {
        if (tts == null) return;
        int lang = tts.setLanguage(new Locale("bn", "BD"));
        if (lang == TextToSpeech.LANG_MISSING_DATA
                || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
            lang = tts.setLanguage(new Locale("bn", "IN"));
        }
        if (lang == TextToSpeech.LANG_MISSING_DATA
                || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.US);
        }
    }

    private void previewPersona(VoiceStudio.Persona p) {
        speakPersona(p, p.sampleLine());
    }

    private void speakPersona(VoiceStudio.Persona p, String text) {
        stopPlayer();
        if (tts != null) try { tts.stop(); } catch (Exception ignored) { }
        String key = elevenKey();
        if (!key.isEmpty() && !p.elevenId.isEmpty()) {
            VoiceOut.eleven(this, key, p.elevenId, p.pitchPercent, p.rate, text,
                    () -> { },
                    () -> runOnUiThread(() -> {
                        toast("ElevenLabs গলা পাওয়া গেল না, ফোনের গলায় শোনাচ্ছি।");
                        speakPhone(p, text);
                    }));
        } else {
            speakPhone(p, text);
        }
    }

    private void speakPhone(VoiceStudio.Persona p, String text) {
        if (tts == null || !ttsReady) {
            toast("ফোনের গলা এখনো তৈরি হয়নি, একটু পরে আবার চাপ দাও।");
            return;
        }
        setTtsLanguage();
        VoiceOut.applyGenderVoice(tts, "female".equals(p.gender));
        tts.setPitch(Math.max(0.5f, Math.min(2.0f, p.pitchPercent / 100f)));
        tts.setSpeechRate(Math.max(0.5f, Math.min(1.6f, p.rate)));
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "studio_preview");
    }

    private void stopPlayer() {
        try {
            if (player != null) {
                try { player.stop(); } catch (Exception ignored) { }
                player.release();
                player = null;
            }
        } catch (Exception ignored) { }
        VoiceOut.stop();
    }

    // ---------- কাজের ধরন ও স্ক্রিপ্ট ----------
    private void buildScript(LinearLayout box) {
        TextView h = label("কাজের ধরন ও স্ক্রিপ্ট", 22, Color.WHITE, true);
        h.setPadding(0, dp(16), 0, 0);
        box.addView(h);
        box.addView(label("ধরন বেছে টপিক দিলে লেখাও তৈরি",
                13, 0xFFD9B8BF, false));

        final TextView typeLabel = label("ধরন: " + scriptType, 16, 0xFFFF5A6A, true);
        typeLabel.setPadding(0, dp(12), 0, dp(4));
        box.addView(typeLabel);
        for (int r = 0; r < VoiceStudio.SCRIPT_TYPES.length; r += 3) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 3 && r + c < VoiceStudio.SCRIPT_TYPES.length; c++) {
                final String type = VoiceStudio.SCRIPT_TYPES[r + c];
                Button b = glassBtn(type);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                lp.setMargins(dp(3), dp(3), dp(3), dp(3));
                b.setLayoutParams(lp);
                Ui.chip(b, type.equals(scriptType));
                b.setOnClickListener(v -> {
                    scriptType = type;
                    typeLabel.setText("ধরন: " + scriptType);
                    build();
                });
                row.addView(b);
            }
            box.addView(row);
        }

        final EditText topic = field("টপিক লেখো — যেমন: রানা প্লাজা ধসের সত্যি ঘটনা");
        if (!lastScriptTopic.isEmpty()) topic.setText(lastScriptTopic);
        LinearLayout topicRow = new LinearLayout(this);
        topicRow.setOrientation(LinearLayout.HORIZONTAL);
        topic.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        topicRow.addView(topic);
        Button mic = Ui.button(this, "🎙", true);
        mic.setLayoutParams(new LinearLayout.LayoutParams(dp(56),
                LinearLayout.LayoutParams.WRAP_CONTENT));
        mic.setOnClickListener(v -> dictateInto(topic));
        topicRow.addView(mic);
        box.addView(topicRow);

        LinearLayout lenRow = new LinearLayout(this);
        lenRow.setOrientation(LinearLayout.HORIZONTAL);
        final int[] lens = {1, 2, 3};
        for (int len : lens) {
            final int l = len;
            Button b = glassBtn(len + " মিনিট");
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            b.setLayoutParams(lp);
            Ui.chip(b, len == scriptLength);
            b.setOnClickListener(v -> { scriptLength = l; build(); });
            lenRow.addView(b);
        }
        box.addView(lenRow);

        final TextView status = label("", 14, 0xFFD9B8BF, false);
        box.addView(status);
        final EditText scriptBox = field("স্ক্রিপ্ট এখানে আসবে");
        scriptBox.setMinLines(6);
        scriptBox.setGravity(Gravity.TOP);
        if (!lastScript.isEmpty()) scriptBox.setText(lastScript);
        box.addView(scriptBox);

        Button gen = redBtn("✍️ স্ক্রিপ্ট বানাও");
        gen.setOnClickListener(v -> {
            String t = topic.getText().toString().trim();
            if (t.isEmpty()) { toast("আগে টপিক লেখো বা 🎙 বলে দাও।"); return; }
            lastScriptTopic = t;
            status.setText("স্ক্রিপ্ট লিখছি...");
            cancelled = false;
            new Thread(() -> {
                String script;
                String note;
                String key = geminiKey();
                if (!key.isEmpty()) {
                    try {
                        script = GeminiClient.ask(this, key,
                                SettingsActivity.resolveModel(this),
                                "তুমি বাংলা YouTube স্ক্রিপ্ট লেখক।",
                                VoiceStudio.scriptPrompt(scriptType, t, scriptLength));
                        note = "AI স্ক্রিপ্ট তৈরি ✓";
                    } catch (Exception e) {
                        script = VoiceStudio.templateScript(scriptType, t, scriptLength);
                        note = "AI পাওয়া গেল না (" + e.getMessage()
                                + "), তৈরি কাঠামো দিয়ে স্ক্রিপ্ট বানালাম।";
                    }
                } else {
                    script = VoiceStudio.templateScript(scriptType, t, scriptLength);
                    note = "Gemini key নেই, তৈরি কাঠামো দিয়ে স্ক্রিপ্ট বানালাম। "
                            + "Settings-এ key বসালে AI স্ক্রিপ্ট পাবে।";
                }
                final String doneScript = script;
                final String doneNote = note;
                runOnUiThread(() -> {
                    lastScript = doneScript;
                    scriptBox.setText(doneScript);
                    status.setText(doneNote);
                });
            }).start();
        });
        box.addView(gen);

        Button listen = glassBtn("▶ শোনো (বাছাই করা কণ্ঠে)");
        listen.setOnClickListener(v -> {
            String s = scriptBox.getText().toString().trim();
            if (s.isEmpty()) { toast("আগে স্ক্রিপ্ট বানাও।"); return; }
            lastScript = s;
            speakPersona(VoiceStudio.selectedPersona(this),
                    s.length() > 900 ? s.substring(0, 900) : s);
        });
        box.addView(listen);

        Button audio = glassBtn("🎧 অডিও বানাও (Music/NOVA-তে সেভ)");
        audio.setOnClickListener(v -> {
            String s = scriptBox.getText().toString().trim();
            if (s.isEmpty()) { toast("আগে স্ক্রিপ্ট বানাও।"); return; }
            lastScript = s;
            status.setText("অডিও বানাচ্ছি...");
            makeScriptAudio(s, status);
        });
        box.addView(audio);

        Button video = Ui.button(this, "🎬 এই স্ক্রিপ্টে ভিডিও বানাও", true);
        video.setOnClickListener(v -> {
            String t = topic.getText().toString().trim();
            if (t.isEmpty()) t = lastScriptTopic;
            if (t.isEmpty()) { toast("আগে টপিক দাও।"); return; }
            Intent i = new Intent(this, VideoGenActivity.class);
            i.putExtra("topic", scriptType + ": " + t);
            startActivity(i);
        });
        box.addView(video);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button copy = glassBtn("📋 Copy");
        copy.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        copy.setOnClickListener(v -> copyText(scriptBox.getText().toString()));
        row.addView(copy);
        Button save = glassBtn("🗂 জমায় রাখো");
        save.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        save.setOnClickListener(v -> {
            String s = scriptBox.getText().toString().trim();
            if (s.isEmpty()) { toast("আগে স্ক্রিপ্ট বানাও।"); return; }
            saveStudioText("script", scriptType + " — " + lastScriptTopic, s, "txt");
            toast("জমায় রাখলাম ✓");
        });
        row.addView(save);
        box.addView(row);
    }

    private void dictateInto(EditText target) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 483);
            toast("Mic permission Allow করে আবার 🎙 চাপ দাও।");
            return;
        }
        try {
            if (recognizer != null) recognizer.destroy();
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD");
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle p) { toast("🎙 শুনছি, বলো..."); }
                @Override public void onBeginningOfSpeech() { }
                @Override public void onRmsChanged(float v) { }
                @Override public void onBufferReceived(byte[] b) { }
                @Override public void onEndOfSpeech() { }
                @Override public void onError(int e) {
                    toast("শুনতে পেলাম না, আবার 🎙 চাপ দাও বা লিখে দাও।");
                }
                @Override public void onResults(Bundle results) {
                    ArrayList<String> heard = results.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION);
                    if (heard != null && !heard.isEmpty()) {
                        target.setText(heard.get(0));
                    }
                }
                @Override public void onPartialResults(Bundle p) { }
                @Override public void onEvent(int t, Bundle p) { }
            });
            recognizer.startListening(intent);
        } catch (Exception e) {
            toast("Mic চালু করা গেল না, লিখে দাও।");
        }
    }

    private void copyText(String text) {
        if (text == null || text.trim().isEmpty()) { toast("Copy করার মতো কিছু নেই।"); return; }
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("NOVA", text));
            toast("Copy হলো ✓");
        }
    }

    /** Script -> audio file. ElevenLabs MP3 when key+voice, else phone TTS WAV. */
    private void makeScriptAudio(String script, TextView status) {
        VoiceStudio.Persona p = VoiceStudio.selectedPersona(this);
        String key = elevenKey();
        String name = "nova_script_" + stamp();
        if (!key.isEmpty() && !p.elevenId.isEmpty()) {
            new Thread(() -> {
                try {
                    byte[] mp3 = elevenTtsBytes(key, p.elevenId, script);
                    Uri uri = saveToMediaStore(mp3, name + ".mp3", "audio/mpeg",
                            Environment.DIRECTORY_MUSIC + "/NOVA");
                    addStudioFile("audio", p.name + " — " + lastScriptTopic,
                            uri == null ? "" : uri.toString(), name + ".mp3");
                    runOnUiThread(() -> status.setText(
                            "🎧 অডিও তৈরি ✓ Music/NOVA-তে আছে। জমা থেকে শুনতে পারবে।"));
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        status.setText("ElevenLabs অডিও হয়নি, ফোনের গলায় বানাচ্ছি...");
                        makePhoneTtsAudio(script, p, name, status);
                    });
                }
            }).start();
        } else {
            makePhoneTtsAudio(script, p, name, status);
        }
    }

    private byte[] elevenTtsBytes(String key, String voiceId, String text) throws Exception {
        String spoken = text.length() > 2500 ? text.substring(0, 2500) : text;
        HttpURLConnection conn = (HttpURLConnection) new URL(
                "https://api.elevenlabs.io/v1/text-to-speech/" + voiceId
                        + "?output_format=mp3_44100_128").openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("xi-api-key", key);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setDoOutput(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(60000);
        JSONObject body = new JSONObject()
                .put("text", spoken)
                .put("model_id", "eleven_multilingual_v2")
                .put("voice_settings", new JSONObject()
                        .put("stability", 0.5).put("similarity_boost", 0.75));
        OutputStream os = conn.getOutputStream();
        os.write(body.toString().getBytes("UTF-8"));
        os.close();
        int code = conn.getResponseCode();
        if (code != 200) {
            String err = readAll(conn.getErrorStream(), 4000);
            conn.disconnect();
            throw new Exception("ElevenLabs " + code + " " + err);
        }
        byte[] data = readAllBytes(conn.getInputStream(), 20_000_000);
        conn.disconnect();
        return data;
    }

    private void makePhoneTtsAudio(String script, VoiceStudio.Persona p,
                                   String name, TextView status) {
        if (tts == null || !ttsReady) {
            status.setText("ফোনের গলা তৈরি হয়নি, একটু পরে আবার চেষ্টা করো।");
            return;
        }
        setTtsLanguage();
        VoiceOut.applyGenderVoice(tts, "female".equals(p.gender));
        tts.setPitch(Math.max(0.5f, Math.min(2.0f, p.pitchPercent / 100f)));
        tts.setSpeechRate(Math.max(0.5f, Math.min(1.6f, p.rate)));
        File wav = new File(getCacheDir(), name + ".wav");
        String spoken = script.length() > 3000 ? script.substring(0, 3000) : script;
        tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onDone(String id) {
                new Thread(() -> {
                    try {
                        byte[] data = readFileBytes(wav, 30_000_000);
                        Uri uri = saveToMediaStore(data, name + ".wav", "audio/wav",
                                Environment.DIRECTORY_MUSIC + "/NOVA");
                        addStudioFile("audio", p.name + " — " + lastScriptTopic,
                                uri == null ? "" : uri.toString(), name + ".wav");
                        runOnUiThread(() -> status.setText(
                                "🎧 অডিও তৈরি ✓ Music/NOVA-তে আছে। জমা থেকে শুনতে পারবে।"));
                    } catch (Exception e) {
                        runOnUiThread(() -> status.setText(
                                "অডিও সেভ করা গেল না: " + e.getMessage()));
                    } finally {
                        try { wav.delete(); } catch (Exception ignored) { }
                    }
                }).start();
            }
            @Override public void onError(String id) {
                runOnUiThread(() -> status.setText(
                        "ফোনের গলায় অডিও বানানো গেল না।"));
            }
        });
        int r = tts.synthesizeToFile(spoken, new Bundle(), wav, "studio_audio");
        if (r != TextToSpeech.SUCCESS) {
            status.setText("ফোনের গলায় অডিও বানানো গেল না।");
        }
    }

    // ---------- ভয়েস ক্লোন (শুধু নিজের গলা, consent ছাড়া কখনো না) ----------
    private void buildClone(LinearLayout box) {
        TextView h = label("ভয়েস ক্লোন", 22, Color.WHITE, true);
        h.setPadding(0, dp(16), 0, 0);
        box.addView(h);
        box.addView(card("একবার রেকর্ড করো, তারপর যা লিখবে তোমার গলায় শুনবে।\n"
                + "⚠️ শুধু নিজের গলা ক্লোন করা যাবে। অন্য কারো গলা ক্লোন করা যাবে না।"));

        final EditText name = field("কণ্ঠের নাম — যেমন: আমার গলা");
        box.addView(name);
        final CheckBox consent = new CheckBox(this);
        consent.setText("এটা আমার নিজের গলা, আমি নিজে ক্লোন করতে রাজি");
        consent.setTextColor(Color.WHITE);
        box.addView(consent);
        final EditText confirm = field("নিশ্চিত করতে লেখো: এটা আমার নিজের গলা");
        box.addView(confirm);

        final TextView status = label(cloneSample != null && cloneSample.exists()
                ? "রেকর্ড তৈরি ✓ (" + (cloneSample.length() / 1024) + " KB)"
                : "30–60 সেকেন্ড নিজের গলায় পরিষ্কার করে কিছু বলো।",
                14, 0xFFD9B8BF, false);
        box.addView(status);

        final Button recBtn = redBtn(recording ? "⏹ রেকর্ড থামাও" : "🎙 রেকর্ড শুরু করো");
        recBtn.setOnClickListener(v -> {
            if (recording) {
                stopCloneRecording(status, recBtn);
            } else {
                startCloneRecording(status, recBtn);
            }
        });
        box.addView(recBtn);

        Button cloneBtn = redBtn("🧬 ক্লোন বানাও");
        cloneBtn.setOnClickListener(v -> {
            boolean hasSample = cloneSample != null && cloneSample.exists()
                    && cloneSample.length() > 1024;
            if (!VoiceStudio.canClone(consent.isChecked(),
                    confirm.getText().toString(), hasSample,
                    name.getText().toString())) {
                toast("ক্লোন করা যাবে না: নাম দাও, রেকর্ড করো, "
                        + "consent-এ টিক দাও আর \"এটা আমার নিজের গলা\" লেখো।");
                return;
            }
            doClone(name.getText().toString().trim(), status);
        });
        box.addView(cloneBtn);
        box.addView(card(elevenKey().isEmpty()
                ? "ElevenLabs key নেই: sample এই ফোনেই জমা থাকবে, "
                        + "Settings-এ key বসালে তখন ক্লোন বানানো যাবে।"
                : "ElevenLabs key আছে ✓ ক্লোন বানাতে sample ElevenLabs-এ যাবে। "
                        + "Plan/quota-তে আটকালে কারণটা দেখাব।"));
    }

    private void startCloneRecording(TextView status, Button recBtn) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 484);
            toast("Mic permission Allow করে আবার রেকর্ড চাপ দাও।");
            return;
        }
        try {
            File dir = new File(getFilesDir(), "voice_clone");
            if (!dir.exists()) dir.mkdirs();
            cloneSample = new File(dir, "sample_" + Store.newId() + ".m4a");
            recorder = Build.VERSION.SDK_INT >= 31
                    ? new MediaRecorder(this) : new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioEncodingBitRate(128000);
            recorder.setAudioSamplingRate(44100);
            recorder.setMaxDuration(90000);
            recorder.setOutputFile(cloneSample.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            recording = true;
            cloneStartedAt = System.currentTimeMillis();
            recBtn.setText("⏹ রেকর্ড থামাও");
            status.setText("🎙 রেকর্ড হচ্ছে... নিজের গলায় পরিষ্কার করে বলো। "
                    + "30–60 সেকেন্ড হলে থামাও।");
        } catch (Exception e) {
            recording = false;
            status.setText("রেকর্ড শুরু করা গেল না। Mic অন্য app ব্যবহার করছে কিনা দেখো।");
        }
    }

    private void stopCloneRecording(TextView status, Button recBtn) {
        long secs = (System.currentTimeMillis() - cloneStartedAt) / 1000;
        try { if (recorder != null) recorder.stop(); } catch (Exception ignored) { }
        try { if (recorder != null) recorder.release(); } catch (Exception ignored) { }
        recorder = null;
        recording = false;
        recBtn.setText("🎙 আবার রেকর্ড করো");
        if (cloneSample == null || !cloneSample.exists()
                || cloneSample.length() < 1024) {
            status.setText("শোনার মতো রেকর্ড পেলাম না, আবার রেকর্ড করো।");
            cloneSample = null;
        } else if (secs < 10) {
            status.setText("রেকর্ড মাত্র " + secs + " সেকেন্ড। ভালো ক্লোনের জন্য "
                    + "30–60 সেকেন্ড বলো, আবার রেকর্ড করো।");
        } else {
            status.setText("রেকর্ড তৈরি ✓ (" + secs + " সেকেন্ড) এখন ক্লোন বানাও চাপ দাও।");
        }
    }

    private void doClone(String name, TextView status) {
        String key = elevenKey();
        if (key.isEmpty()) {
            // Keep the sample on-phone for later; honest message.
            saveCustomVoice(name, "আমার গলা (sample জমা)", "male", "", 100, 1.0f);
            status.setText("Sample এই ফোনে জমা রাখলাম ✓ Settings-এ ElevenLabs "
                    + "key বসিয়ে আবার ক্লোন বানাও চাপ দিলে আসল ক্লোন হবে।");
            return;
        }
        status.setText("ক্লোন বানাচ্ছি... একটু অপেক্ষা করো।");
        cancelled = false;
        new Thread(() -> {
            try {
                String voiceId = elevenClone(key, name, cloneSample);
                saveCustomVoice(name, "আমার ক্লোন গলা", "male", voiceId, 100, 1.0f);
                runOnUiThread(() -> {
                    status.setText("🧬 ক্লোন তৈরি ✓ কণ্ঠ বাছুন → আমার-এ পাবে।");
                    toast("ক্লোন তৈরি: " + name);
                });
            } catch (Exception e) {
                runOnUiThread(() -> status.setText(
                        "ক্লোন হয়নি: " + e.getMessage()
                                + "\nSample জমা আছে, পরে আবার চেষ্টা করা যাবে।"));
            }
        }).start();
    }

    /** ElevenLabs instant voice cloning (multipart upload). */
    private String elevenClone(String key, String name, File sample) throws Exception {
        String boundary = "----NovaBoundary" + Store.newId();
        HttpURLConnection conn = (HttpURLConnection) new URL(
                "https://api.elevenlabs.io/v1/voices/add").openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("xi-api-key", key);
        conn.setRequestProperty("Content-Type",
                "multipart/form-data; boundary=" + boundary);
        conn.setDoOutput(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(90000);
        OutputStream os = conn.getOutputStream();
        writePart(os, boundary, "name", name);
        writePart(os, boundary, "description",
                "Md's own voice, cloned in NOVA AI with his consent");
        os.write(("--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"files\"; filename=\""
                + sample.getName() + "\"\r\n"
                + "Content-Type: audio/mp4\r\n\r\n").getBytes("UTF-8"));
        FileInputStream in = new FileInputStream(sample);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        in.close();
        os.write(("\r\n--" + boundary + "--\r\n").getBytes("UTF-8"));
        os.close();
        int code = conn.getResponseCode();
        String response = readAll(code == 200 || code == 201
                ? conn.getInputStream() : conn.getErrorStream(), 20000);
        conn.disconnect();
        if (code != 200 && code != 201) {
            throw new Exception("ElevenLabs " + code + " " + response);
        }
        String voiceId = new JSONObject(response).optString("voice_id", "");
        if (voiceId.isEmpty()) throw new Exception("voice_id পাওয়া গেল না: " + response);
        return voiceId;
    }

    private void writePart(OutputStream os, String boundary,
                           String fieldName, String value) throws Exception {
        os.write(("--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + fieldName
                + "\"\r\n\r\n" + value + "\r\n").getBytes("UTF-8"));
    }

    private void saveCustomVoice(String name, String style, String gender,
                                 String elevenId, int pitch, float rate) {
        try {
            JSONObject o = new JSONObject();
            o.put("id", "custom" + Store.newId());
            o.put("text", name);
            o.put("style", style);
            o.put("gender", gender);
            o.put("elevenId", elevenId == null ? "" : elevenId);
            o.put("pitch", pitch);
            o.put("rate", rate);
            o.put("ts", System.currentTimeMillis());
            o.put("done", false);
            o.put("when", 0);
            JSONArray arr = Store.list(this, Store.VOICE_CUSTOM);
            arr.put(o);
            Store.save(this, Store.VOICE_CUSTOM, arr);
        } catch (Exception ignored) { }
    }

    // ---------- নতুন কণ্ঠ ----------
    private void buildDesign(LinearLayout box) {
        TextView h = label("নতুন কণ্ঠ", 22, Color.WHITE, true);
        h.setPadding(0, dp(16), 0, 0);
        box.addView(h);
        box.addView(card("বর্ণনা লিখলেই কণ্ঠ তৈরি। যেমন: \"ভারী পুরুষ গলা, "
                + "গল্প বলার মতো\" বা \"মিষ্টি নারী গলা, খবর পড়ার মতো\"।"));
        final EditText name = field("কণ্ঠের নাম — যেমন: গল্পের গলা");
        box.addView(name);
        final EditText desc = field("কেমন গলা চাও বর্ণনা লেখো");
        desc.setMinLines(2);
        box.addView(desc);
        final TextView status = label("", 14, 0xFFD9B8BF, false);
        box.addView(status);
        Button make = redBtn("✨ কণ্ঠ তৈরি করো");
        make.setOnClickListener(v -> {
            String n = name.getText().toString().trim();
            String d = desc.getText().toString().trim();
            if (n.isEmpty() || d.isEmpty()) {
                toast("নাম আর বর্ণনা দুটোই লেখো।");
                return;
            }
            Object[] preset = VoiceStudio.presetFromDescription(d);
            String gender = (String) preset[0];
            int pitch = (Integer) preset[1];
            float rate = (Float) preset[2];
            String style = (String) preset[3];
            // Honest route: description-matched preset saved under
            // আমার. (ElevenLabs voice-design API is not used here;
            // the preset works offline and in video narration.)
            saveCustomVoice(n, style, gender, "", pitch, rate);
            status.setText("✨ \"" + n + "\" তৈরি ✓ (" + style + ") "
                    + "কণ্ঠ বাছুন → আমার-এ পাবে, ▶ শুনে বেছে নাও।\n"
                    + "এটা বর্ণনা মিলিয়ে বানানো গলার ধরন (pitch/speed), "
                    + "আলাদা AI গলা না — তাই offline-ও চলবে।");
            VoiceStudio.Persona preview = new VoiceStudio.Persona(
                    "preview", n, style, gender, "", pitch, rate, true, true);
            speakPersona(preview, preview.sampleLine());
        });
        box.addView(make);
    }

    // ---------- কথা থেকে লেখা (SRT) ----------
    private TextView srtStatus;
    private ProgressBar srtProgress;
    private String lastSrt = "";
    private String lastSrtPlain = "";

    private void buildSrt(LinearLayout box) {
        TextView h = label("কথা থেকে লেখা", 22, Color.WHITE, true);
        h.setPadding(0, dp(16), 0, 0);
        box.addView(h);
        box.addView(card("অডিও বা ভিডিও থেকে SRT subtitle বানাও।\n"
                + "Gemini key লাগবে, ফাইল সর্বোচ্চ 15 MB। বড় ফাইল হলে "
                + "ছোট করে আবার দাও।"));
        srtStatus = label("", 14, 0xFFD9B8BF, false);
        box.addView(srtStatus);
        srtProgress = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        srtProgress.setMax(100);
        srtProgress.setVisibility(android.view.View.GONE);
        box.addView(srtProgress);
        Button pick = redBtn("📁 অডিও / ভিডিও বাছো");
        pick.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES,
                    new String[]{"audio/*", "video/*"});
            try {
                startActivityForResult(i, REQ_PICK_SRT);
            } catch (Exception e) {
                toast("ফাইল বাছার screen খুলতে পারলাম না।");
            }
        });
        box.addView(pick);
        Button cancel = glassBtn("✋ বাতিল করো");
        cancel.setOnClickListener(v -> {
            cancelled = true;
            srtStatus.setText("বাতিল করলাম।");
            srtProgress.setVisibility(android.view.View.GONE);
        });
        box.addView(cancel);
        if (!lastSrt.isEmpty()) {
            box.addView(card(lastSrt.length() > 1200
                    ? lastSrt.substring(0, 1200) + "..." : lastSrt));
            Button copy = glassBtn("📋 SRT Copy");
            copy.setOnClickListener(v -> copyText(lastSrt));
            box.addView(copy);
        }
    }

    private void transcribeToSrt(Uri uri) {
        String key = geminiKey();
        if (key.isEmpty()) {
            srtStatus.setText("Gemini key নেই। Settings-এ key বসালে "
                    + "কথা থেকে লেখা বানানো যাবে।");
            return;
        }
        cancelled = false;
        srtProgress.setVisibility(android.view.View.VISIBLE);
        srtProgress.setProgress(10);
        srtStatus.setText("ফাইল পড়ছি...");
        new Thread(() -> {
            try {
                byte[] data = readUriBytes(uri, SRT_MAX_BYTES);
                if (cancelled) return;
                String mime = getContentResolver().getType(uri);
                if (mime == null || mime.isEmpty()) mime = "audio/mp4";
                runOnUiThread(() -> {
                    srtProgress.setProgress(45);
                    srtStatus.setText("কথা শুনে লেখা বানাচ্ছি...");
                });
                String prompt = "Transcribe this Bengali/English audio/video "
                        + "with timestamps. Output ONLY lines in this exact "
                        + "format, one subtitle per line:\n"
                        + "[MM:SS.mmm - MM:SS.mmm] spoken text\n"
                        + "No explanation, no markdown.";
                String out = GeminiClient.askWithAudio(this, key,
                        SettingsActivity.resolveModel(this), prompt,
                        Base64.encodeToString(data, Base64.NO_WRAP), mime);
                if (cancelled) return;
                List<Object[]> rows = VoiceStudio.parseTimedTranscript(out);
                if (rows.isEmpty()) throw new Exception("লেখা পাওয়া গেল না");
                lastSrt = VoiceStudio.buildSrt(rows);
                lastSrtPlain = VoiceStudio.plainFromRows(rows);
                String base = "nova_srt_" + stamp();
                Uri srtUri = saveToMediaStore(lastSrt.getBytes("UTF-8"),
                        base + ".srt", "application/x-subrip",
                        Environment.DIRECTORY_DOWNLOADS + "/NOVA");
                saveToMediaStore(lastSrtPlain.getBytes("UTF-8"),
                        base + ".txt", "text/plain",
                        Environment.DIRECTORY_DOWNLOADS + "/NOVA");
                addStudioFile("srt", "SRT — " + base,
                        srtUri == null ? "" : srtUri.toString(), base + ".srt");
                runOnUiThread(() -> {
                    srtProgress.setProgress(100);
                    srtProgress.setVisibility(android.view.View.GONE);
                    srtStatus.setText("📄 SRT তৈরি ✓ Downloads/NOVA-তে আছে, জমাতেও পাবে।");
                    build();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    srtProgress.setVisibility(android.view.View.GONE);
                    srtStatus.setText("SRT হয়নি: " + e.getMessage());
                });
            }
        }).start();
    }

    // ---------- নয়েজ পরিষ্কার ----------
    private TextView noiseStatus;
    private ProgressBar noiseProgress;

    private void buildNoise(LinearLayout box) {
        TextView h = label("নয়েজ পরিষ্কার", 22, Color.WHITE, true);
        h.setPadding(0, dp(16), 0, 0);
        box.addView(h);
        box.addView(card("অডিওর পেছনের শব্দ কমিয়ে গলা পরিষ্কার করা।\n"
                + "এটা সাধারণ cleanup, studio AI না — বেশি নয়েজে "
                + "পুরোপুরি পরিষ্কার নাও হতে পারে।"));
        noiseStatus = label("", 14, 0xFFD9B8BF, false);
        box.addView(noiseStatus);
        noiseProgress = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        noiseProgress.setMax(100);
        noiseProgress.setVisibility(android.view.View.GONE);
        box.addView(noiseProgress);
        Button pick = redBtn("📁 অডিও বাছো");
        pick.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("audio/*");
            try {
                startActivityForResult(i, REQ_PICK_NOISE);
            } catch (Exception e) {
                toast("ফাইল বাছার screen খুলতে পারলাম না।");
            }
        });
        box.addView(pick);
        Button cancel = glassBtn("✋ বাতিল করো");
        cancel.setOnClickListener(v -> {
            cancelled = true;
            noiseStatus.setText("বাতিল করলাম।");
            noiseProgress.setVisibility(android.view.View.GONE);
        });
        box.addView(cancel);
    }

    private void cleanNoise(Uri uri) {
        cancelled = false;
        noiseProgress.setVisibility(android.view.View.VISIBLE);
        noiseProgress.setProgress(10);
        noiseStatus.setText("অডিও পড়ছি...");
        new Thread(() -> {
            try {
                DecodedAudio audio = decodeAudio(uri);
                if (cancelled) return;
                runOnUiThread(() -> {
                    noiseProgress.setProgress(60);
                    noiseStatus.setText("নয়েজ পরিষ্কার করছি...");
                });
                short[] cleaned = VoiceStudio.cleanNoisePcm(
                        audio.samples, audio.sampleRate);
                if (cancelled) return;
                byte[] wav = wavBytes(cleaned, audio.sampleRate);
                String name = "nova_clean_" + stamp() + ".wav";
                Uri out = saveToMediaStore(wav, name, "audio/wav",
                        Environment.DIRECTORY_MUSIC + "/NOVA");
                addStudioFile("audio", "পরিষ্কার অডিও — " + name,
                        out == null ? "" : out.toString(), name);
                runOnUiThread(() -> {
                    noiseProgress.setProgress(100);
                    noiseProgress.setVisibility(android.view.View.GONE);
                    noiseStatus.setText("🔇 পরিষ্কার অডিও তৈরি ✓ Music/NOVA-তে আছে, "
                            + "জমা থেকে শুনতে পারবে।");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    noiseProgress.setVisibility(android.view.View.GONE);
                    noiseStatus.setText("নয়েজ পরিষ্কার হয়নি: " + e.getMessage());
                });
            }
        }).start();
    }

    private static class DecodedAudio {
        short[] samples;
        int sampleRate;
    }

    /** Decode mp3/m4a/wav etc. to mono 16-bit PCM via MediaCodec. */
    private DecodedAudio decodeAudio(Uri uri) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        extractor.setDataSource(this, uri, null);
        int track = -1;
        MediaFormat format = null;
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            MediaFormat f = extractor.getTrackFormat(i);
            String mime = f.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("audio/")) {
                track = i;
                format = f;
                break;
            }
        }
        if (track < 0 || format == null) {
            extractor.release();
            throw new Exception("এই ফাইলে অডিও পেলাম না");
        }
        extractor.selectTrack(track);
        String mime = format.getString(MediaFormat.KEY_MIME);
        int sampleRate = format.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                ? format.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
        int channels = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                ? format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 1;
        long durationUs = format.containsKey(MediaFormat.KEY_DURATION)
                ? format.getLong(MediaFormat.KEY_DURATION) : 0;
        if (durationUs > 10 * 60 * 1000000L) {
            extractor.release();
            throw new Exception("ফাইল 10 মিনিটের বেশি লম্বা, ছোট অডিও দাও");
        }
        MediaCodec codec = MediaCodec.createDecoderByType(mime);
        codec.configure(format, null, null, 0);
        codec.start();
        ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        boolean inputDone = false;
        boolean outputDone = false;
        long deadline = System.currentTimeMillis() + 120000;
        try {
            while (!outputDone) {
                if (cancelled) throw new Exception("বাতিল করা হয়েছে");
                if (System.currentTimeMillis() > deadline) {
                    throw new Exception("অনেক সময় লাগছে, ছোট ফাইল দাও");
                }
                if (!inputDone) {
                    int inIdx = codec.dequeueInputBuffer(10000);
                    if (inIdx >= 0) {
                        ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                        int size = inBuf == null ? -1
                                : extractor.readSampleData(inBuf, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size,
                                    extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                int outIdx = codec.dequeueOutputBuffer(info, 10000);
                if (outIdx >= 0) {
                    ByteBuffer outBuf = codec.getOutputBuffer(outIdx);
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset);
                        outBuf.limit(info.offset + info.size);
                        byte[] chunk = new byte[info.size];
                        outBuf.get(chunk);
                        pcm.write(chunk);
                        if (pcm.size() > 60_000_000) {
                            throw new Exception("ফাইল অনেক বড়");
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true;
                    }
                }
            }
        } finally {
            try { codec.stop(); } catch (Exception ignored) { }
            try { codec.release(); } catch (Exception ignored) { }
            extractor.release();
        }
        byte[] raw = pcm.toByteArray();
        int frames = raw.length / (2 * Math.max(1, channels));
        short[] mono = new short[frames];
        ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < frames; i++) {
            long sum = 0;
            for (int ch = 0; ch < channels; ch++) sum += bb.getShort();
            mono[i] = (short) (sum / Math.max(1, channels));
        }
        DecodedAudio out = new DecodedAudio();
        out.samples = mono;
        out.sampleRate = sampleRate;
        return out;
    }

    private byte[] wavBytes(short[] samples, int sampleRate) {
        int dataLen = samples.length * 2;
        ByteBuffer bb = ByteBuffer.allocate(44 + dataLen)
                .order(ByteOrder.LITTLE_ENDIAN);
        bb.put("RIFF".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        bb.putInt(36 + dataLen);
        bb.put("WAVE".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        bb.put("fmt ".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        bb.putInt(16);
        bb.putShort((short) 1);          // PCM
        bb.putShort((short) 1);          // mono
        bb.putInt(sampleRate);
        bb.putInt(sampleRate * 2);       // byte rate
        bb.putShort((short) 2);          // block align
        bb.putShort((short) 16);         // bits
        bb.put("data".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        bb.putInt(dataLen);
        for (short s : samples) bb.putShort(s);
        return bb.array();
    }

    // ---------- জমা ----------
    private void buildJoma(LinearLayout box) {
        TextView h = label("জমা", 22, Color.WHITE, true);
        h.setPadding(0, dp(16), 0, 0);
        box.addView(h);
        box.addView(label("আমার তৈরি স্ক্রিপ্ট, অডিও, SRT আর ভিডিও",
                13, 0xFFD9B8BF, false));
        JSONArray arr = Store.list(this, Store.STUDIO_FILES);
        JSONArray videos = Store.list(this, Store.VIDEOS);
        if (arr.length() == 0 && videos.length() == 0) {
            box.addView(card("এখনো কিছু জমা নেই। স্ক্রিপ্ট, অডিও, SRT বা "
                    + "ভিডিও বানালে এখানে পাবে।"));
            return;
        }
        for (int i = arr.length() - 1; i >= 0; i--) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            addJomaRow(box, o, false);
        }
        for (int i = videos.length() - 1; i >= 0; i--) {
            JSONObject o = videos.optJSONObject(i);
            if (o == null) continue;
            JSONObject v = new JSONObject();
            try {
                v.put("id", o.optLong("id"));
                v.put("kind", "video");
                v.put("text", "🎬 " + o.optString("title", o.optString("text", "ভিডিও")));
                v.put("uri", o.optString("uri", o.optString("videoUri", "")));
                v.put("file", o.optString("file", ""));
                v.put("ts", o.optLong("ts"));
            } catch (Exception ignored) { }
            addJomaRow(box, v, true);
        }
    }

    private void addJomaRow(LinearLayout box, JSONObject o, boolean isVideo) {
        final long id = o.optLong("id");
        final String kind = o.optString("kind", "file");
        final String uriStr = o.optString("uri", "");
        String when = o.optLong("ts") > 0
                ? new SimpleDateFormat("dd MMM, hh:mm a", Locale.US)
                        .format(new Date(o.optLong("ts"))) : "";
        LinearLayout cardBox = new LinearLayout(this);
        cardBox.setOrientation(LinearLayout.VERTICAL);
        cardBox.setBackgroundResource(R.drawable.glass_card);
        cardBox.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(5), 0, dp(5));
        cardBox.setLayoutParams(lp);
        cardBox.addView(label(iconFor(kind) + " " + o.optString("text", "ফাইল"),
                16, Color.WHITE, true));
        if (!when.isEmpty()) cardBox.addView(label(when, 13, 0xFFD9B8BF, false));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button open = glassBtn("▶ খোলো");
        open.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        open.setOnClickListener(v -> openUri(uriStr, kind));
        row.addView(open);
        Button share = glassBtn("↗ Share");
        share.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        share.setOnClickListener(v -> shareUri(uriStr, kind));
        row.addView(share);
        if (!isVideo) {
            Button del = glassBtn("🗑");
            del.setLayoutParams(new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            del.setOnClickListener(v -> new AlertDialog.Builder(this, R.style.NovaDialog)
                    .setTitle("জমা থেকে মুছে দেবে?")
                    .setMessage("তালিকা থেকে মুছবে। আসল ফাইল Gallery/Downloads-এ থেকে যেতে পারে।")
                    .setPositiveButton("হ্যাঁ, মুছো", (d, w) -> {
                        Store.removeById(this, Store.STUDIO_FILES, id);
                        build();
                    })
                    .setNegativeButton("না", null)
                    .show());
            row.addView(del);
        }
        cardBox.addView(row);
        box.addView(cardBox);
    }

    private String iconFor(String kind) {
        switch (kind) {
            case "script": return "📝";
            case "audio": return "🎧";
            case "srt": return "📄";
            case "video": return "🎬";
            default: return "🗂";
        }
    }

    private String mimeFor(String kind) {
        switch (kind) {
            case "audio": return "audio/*";
            case "video": return "video/*";
            case "srt": return "text/plain";
            default: return "*/*";
        }
    }

    private void openUri(String uriStr, String kind) {
        if (uriStr == null || uriStr.isEmpty()) {
            toast("ফাইলের ঠিকানা পেলাম না।");
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(Uri.parse(uriStr), mimeFor(kind));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        } catch (Exception e) {
            toast("ফাইলটা খুলতে পারলাম না।");
        }
    }

    private void shareUri(String uriStr, String kind) {
        if (uriStr == null || uriStr.isEmpty()) {
            toast("ফাইলের ঠিকানা পেলাম না।");
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType(mimeFor(kind));
            i.putExtra(Intent.EXTRA_STREAM, Uri.parse(uriStr));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "Share করো"));
        } catch (Exception e) {
            toast("Share করা গেল না।");
        }
    }

    // ---------- file helpers ----------
    private String stamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
    }

    private void addStudioFile(String kind, String title, String uri, String file) {
        try {
            JSONObject o = new JSONObject();
            o.put("id", Store.newId());
            o.put("kind", kind);
            o.put("text", title == null ? "ফাইল" : title);
            o.put("uri", uri == null ? "" : uri);
            o.put("file", file == null ? "" : file);
            o.put("ts", System.currentTimeMillis());
            o.put("done", false);
            o.put("when", 0);
            JSONArray arr = Store.list(this, Store.STUDIO_FILES);
            arr.put(o);
            while (arr.length() > 200) arr.remove(0);
            Store.save(this, Store.STUDIO_FILES, arr);
        } catch (Exception ignored) { }
    }

    private void saveStudioText(String kind, String title, String text, String ext) {
        String name = "nova_" + kind + "_" + stamp() + "." + ext;
        try {
            Uri uri = saveToMediaStore(text.getBytes("UTF-8"), name, "text/plain",
                    Environment.DIRECTORY_DOWNLOADS + "/NOVA");
            addStudioFile(kind, title, uri == null ? "" : uri.toString(), name);
        } catch (Exception e) {
            addStudioFile(kind, title, "", name);
        }
    }

    /** MediaStore save (no permission needed API 29+); app-dir fallback below. */
    private Uri saveToMediaStore(byte[] data, String name, String mime,
                                 String relativeDir) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir);
            Uri collection = relativeDir.startsWith(Environment.DIRECTORY_MUSIC)
                    ? MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                    : MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            Uri uri = getContentResolver().insert(collection, values);
            if (uri == null) throw new Exception("সেভ করা গেল না");
            OutputStream os = getContentResolver().openOutputStream(uri);
            if (os == null) throw new Exception("সেভ করা গেল না");
            os.write(data);
            os.close();
            return uri;
        }
        File dir = new File(getExternalFilesDir(null), "NOVA");
        if (!dir.exists()) dir.mkdirs();
        File f = new File(dir, name);
        FileOutputStream fos = new FileOutputStream(f);
        fos.write(data);
        fos.close();
        return Uri.fromFile(f);
    }

    private byte[] readUriBytes(Uri uri, long maxBytes) throws Exception {
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) throw new Exception("ফাইল পড়া গেল না");
        try {
            return readAllBytes(in, maxBytes);
        } finally {
            in.close();
        }
    }

    private byte[] readAllBytes(InputStream in, long maxBytes) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            if (out.size() + n > maxBytes) {
                throw new Exception("ফাইল অনেক বড় (সর্বোচ্চ "
                        + (maxBytes / (1024 * 1024)) + " MB)");
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private String readAll(InputStream in, int maxBytes) {
        if (in == null) return "";
        try {
            return new String(readAllBytes(in, maxBytes), "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private byte[] readFileBytes(File f, long maxBytes) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            return readAllBytes(in, maxBytes);
        } finally {
            in.close();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_PICK_SRT) transcribeToSrt(uri);
        else if (requestCode == REQ_PICK_NOISE) cleanNoise(uri);
    }
}
