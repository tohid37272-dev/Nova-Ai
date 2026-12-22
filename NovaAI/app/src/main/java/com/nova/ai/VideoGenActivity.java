package com.nova.ai;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * v4.7 — 🎬 AI Video Generator screen (red/black, like the Menu).
 *
 * Topic → format/type/length → Generate → progress → result with
 * Play / Share / copy title-description-tags. History of generated
 * videos below. Nothing uploads automatically; Md shares/uploads
 * himself. Honest note in UI: scene দিয়ে সাজানো ভিডিও, Veo-র মতো
 * চলমান AI ভিডিও না।
 */
public class VideoGenActivity extends Activity {

    private LinearLayout root;
    private EditText topicField;
    private TextView statusText;
    private ProgressBar progressBar;
    private Button generateBtn;
    private Button cancelBtn;
    private LinearLayout resultBox;
    private LinearLayout historyBox;
    private SpeechRecognizer recognizer;

    private int format = VideoGen.FORMAT_WIDE;
    private int type = VideoGen.TYPE_STORY;
    private int length = VideoGen.LEN_1MIN;
    private final List<Button> formatBtns = new ArrayList<>();
    private final List<Button> typeBtns = new ArrayList<>();
    private final List<Button> lengthBtns = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_hub);
        root = findViewById(R.id.hubRoot);
        if (getIntent().getBooleanExtra("shorts", false)) {
            format = VideoGen.FORMAT_SHORTS;
            length = VideoGen.LEN_SHORT;
        }
        build();
        String topic = getIntent().getStringExtra("topic");
        if (topic != null && !topic.trim().isEmpty()) {
            topicField.setText(topic.trim());
        }
        if (getIntent().getBooleanExtra("autostart", false)
                && topic != null && !topic.trim().isEmpty()
                && !VideoMaker.isRunning()) {
            root.postDelayed(this::startGenerate, 500);
        }
        if (getIntent().getBooleanExtra("history_only", false)) {
            Toast.makeText(this, "নিচে তোমার বানানো ভিডিওগুলো আছে।",
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onDestroy() {
        if (recognizer != null) {
            try { recognizer.destroy(); } catch (Exception ignored) { }
        }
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

    private void build() {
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
        titles.addView(label("🎬 AI Video Generator", 24, Color.WHITE, true));
        titles.addView(label("YouTube-এর জন্য topic বললেই ভিডিও তৈরি",
                13, 0xFFC9A3AB, false));
        head.addView(titles);
        root.addView(head);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(16), 0, dp(16));
        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        sv.addView(box);
        root.addView(sv);

        TextView honest = label("সৎ কথা: এটা scene ছবি, বাংলা narration আর "
                + "subtitle দিয়ে সাজানো ভিডিও — Veo-র মতো চলমান AI ভিডিও না। "
                + "তবে সত্যিকারের MP4 ফাইল তৈরি হবে, YouTube-এ upload করা যাবে। "
                + "কিছুই নিজে নিজে upload হবে না, তুমি নিজে share/upload করবে।",
                14, 0xFFFFC9CF, false);
        honest.setBackgroundResource(R.drawable.glass_card);
        honest.setPadding(dp(16), dp(14), dp(16), dp(14));
        box.addView(honest);

        box.addView(spacer(16));
        box.addView(label("ভিডিওর topic", 16, 0xFFFF5A6A, true));
        LinearLayout topicRow = new LinearLayout(this);
        topicRow.setOrientation(LinearLayout.HORIZONTAL);
        topicRow.setGravity(Gravity.CENTER_VERTICAL);
        topicField = new EditText(this);
        topicField.setHint("যেমন: রানা প্লাজা ধসের সত্যি ঘটনা");
        topicField.setTextColor(Color.WHITE);
        topicField.setHintTextColor(0xFF9A7B82);
        topicField.setBackgroundResource(R.drawable.field_bg);
        topicField.setPadding(dp(16), dp(14), dp(16), dp(14));
        topicField.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        topicRow.addView(topicField);
        Button mic = glassBtn("🎙");
        mic.setLayoutParams(new LinearLayout.LayoutParams(dp(56), dp(56)));
        mic.setOnClickListener(v -> dictateTopic());
        topicRow.addView(mic);
        box.addView(topicRow);

        box.addView(spacer(14));
        box.addView(label("Format", 16, 0xFFFF5A6A, true));
        box.addView(chipRow(formatBtns,
                new String[]{"▶ YouTube 16:9", "📱 Shorts 9:16"},
                idx -> { format = idx; refreshChips(); }));
        box.addView(spacer(10));
        box.addView(label("ধরন", 16, 0xFFFF5A6A, true));
        box.addView(chipRow(typeBtns,
                new String[]{"📖 গল্প", "🎥 তথ্যচিত্র", "💡 তথ্য-ভিডিও"},
                idx -> { type = idx; refreshChips(); }));
        box.addView(spacer(10));
        box.addView(label("দৈর্ঘ্য", 16, 0xFFFF5A6A, true));
        box.addView(chipRow(lengthBtns,
                new String[]{"⚡ Short ~40s", "🕐 1 মিনিট", "🕒 3 মিনিট"},
                idx -> { length = idx; refreshChips(); }));
        refreshChips();

        box.addView(spacer(18));
        generateBtn = glassBtn("🎬 ভিডিও বানাও");
        generateBtn.setTextSize(18);
        generateBtn.setBackgroundResource(R.drawable.btn_red);
        generateBtn.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(58)));
        generateBtn.setOnClickListener(v -> startGenerate());
        box.addView(generateBtn);

        cancelBtn = glassBtn("⏹ থামাও (Cancel)");
        cancelBtn.setVisibility(View.GONE);
        cancelBtn.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)));
        cancelBtn.setOnClickListener(v -> {
            VideoMaker.cancel();
            statusText.setText("থামাচ্ছি...");
        });
        box.addView(cancelBtn);

        progressBar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setVisibility(View.GONE);
        box.addView(progressBar);
        statusText = label("", 15, Color.WHITE, false);
        statusText.setPadding(0, dp(8), 0, dp(8));
        box.addView(statusText);

        resultBox = new LinearLayout(this);
        resultBox.setOrientation(LinearLayout.VERTICAL);
        box.addView(resultBox);

        box.addView(spacer(20));
        box.addView(label("🗂 আমার বানানো ভিডিও", 16, 0xFFFF5A6A, true));
        historyBox = new LinearLayout(this);
        historyBox.setOrientation(LinearLayout.VERTICAL);
        box.addView(historyBox);
        buildHistory();

        if (VideoMaker.isRunning()) {
            setGeneratingUi(true);
            statusText.setText("একটা ভিডিও তৈরি হচ্ছে...");
        }
    }

    private View spacer(int h) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(h)));
        return v;
    }

    private interface ChipPick { void pick(int idx); }

    private LinearLayout chipRow(List<Button> store, String[] labels,
                                 ChipPick pick) {
        store.clear();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            Button b = glassBtn(labels[i]);
            b.setTextSize(14);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1f);
            lp.setMargins(dp(3), dp(4), dp(3), dp(4));
            b.setLayoutParams(lp);
            b.setOnClickListener(v -> pick.pick(idx));
            store.add(b);
            row.addView(b);
        }
        return row;
    }

    private void refreshChips() {
        markSelected(formatBtns, format);
        markSelected(typeBtns, type);
        markSelected(lengthBtns, length);
    }

    private void markSelected(List<Button> btns, int selected) {
        for (int i = 0; i < btns.size(); i++) {
            btns.get(i).setBackgroundResource(i == selected
                    ? R.drawable.btn_red : R.drawable.glass_card);
        }
    }

    // ---------- Dictation into topic field ----------

    private void dictateTopic() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 71);
            Toast.makeText(this, "Mic-এর অনুমতি দাও, তারপর আবার 🎙 চাপ দাও।",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "এই ফোনে voice typing পাওয়া যাচ্ছে না, "
                    + "topic লিখে দাও।", Toast.LENGTH_LONG).show();
            return;
        }
        if (recognizer != null) {
            try { recognizer.destroy(); } catch (Exception ignored) { }
        }
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle p) {
                statusText.setText("🎙 শুনছি... topic বলো");
            }
            @Override public void onBeginningOfSpeech() { }
            @Override public void onRmsChanged(float rms) { }
            @Override public void onBufferReceived(byte[] b) { }
            @Override public void onEndOfSpeech() { }
            @Override public void onError(int error) {
                statusText.setText("শুনতে পারলাম না, আবার 🎙 চাপ দাও বা লিখে দাও।");
            }
            @Override public void onResults(Bundle results) {
                ArrayList<String> heard = results.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION);
                if (heard != null && !heard.isEmpty()) {
                    topicField.setText(heard.get(0));
                    statusText.setText("Topic বসেছে ✓ এখন 🎬 ভিডিও বানাও চাপ দাও।");
                }
            }
            @Override public void onPartialResults(Bundle p) { }
            @Override public void onEvent(int t, Bundle p) { }
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD");
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        recognizer.startListening(i);
    }

    // ---------- Generate ----------

    private void setGeneratingUi(boolean generating) {
        generateBtn.setEnabled(!generating);
        generateBtn.setVisibility(generating ? View.GONE : View.VISIBLE);
        cancelBtn.setVisibility(generating ? View.VISIBLE : View.GONE);
        progressBar.setVisibility(generating ? View.VISIBLE : View.GONE);
        if (!generating) progressBar.setProgress(0);
    }

    private void startGenerate() {
        String topic = topicField.getText().toString().trim();
        if (topic.isEmpty()) {
            Toast.makeText(this, "আগে topic লেখো বা 🎙 বলে দাও।",
                    Toast.LENGTH_LONG).show();
            return;
        }
        VideoGen.Options o = new VideoGen.Options();
        o.topic = topic;
        o.format = format;
        o.type = type;
        o.length = length;
        resultBox.removeAllViews();
        setGeneratingUi(true);
        statusText.setText("শুরু করছি...");
        VideoMaker.generate(this, o, new VideoMaker.Listener() {
            @Override public void onProgress(String stepBn, int percent) {
                statusText.setText(stepBn + "  (" + percent + "%)");
                progressBar.setProgress(percent);
            }
            @Override public void onDone(VideoMaker.Result r) {
                setGeneratingUi(false);
                StringBuilder sb = new StringBuilder("✅ ভিডিও তৈরি! ");
                sb.append(r.durationSec).append(" সেকেন্ড, ")
                        .append(r.scenes).append("টা scene, Movies/NOVA-তে সেভ হয়েছে।");
                if (r.fromTemplate) {
                    sb.append(" (Gemini script পাওয়া যায়নি, তৈরি template দিয়ে বানানো — "
                            + "Settings-এ Gemini key থাকলে আরো ভালো হবে।)");
                }
                if (r.aiImages == 0) {
                    sb.append(" Scene ছবি AI দিয়ে হয়নি, সাজানো card ব্যবহার হয়েছে।");
                }
                if (!r.ttsOk) {
                    sb.append(" গলা পাওয়া যায়নি, subtitle-সহ নীরব ভিডিও হয়েছে।");
                }
                statusText.setText(sb.toString());
                showResult(r);
                buildHistory();
            }
            @Override public void onError(String messageBn) {
                setGeneratingUi(false);
                statusText.setText(messageBn);
            }
        });
    }

    private void showResult(VideoMaker.Result r) {
        resultBox.removeAllViews();
        if (!r.thumbUri.isEmpty()) {
            ImageView iv = new ImageView(this);
            iv.setImageURI(Uri.parse(r.thumbUri));
            iv.setAdjustViewBounds(true);
            iv.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            resultBox.addView(iv);
        }
        TextView title = label(r.title, 19, Color.WHITE, true);
        title.setPadding(0, dp(12), 0, dp(6));
        resultBox.addView(title);
        resultBox.addView(label(r.description, 15, 0xFFE8D5DA, false));
        StringBuilder tags = new StringBuilder();
        for (int i = 0; i < r.tags.size(); i++) {
            if (i > 0) tags.append(", ");
            tags.append(r.tags.get(i));
        }
        TextView tagView = label("Tags: " + tags, 14, 0xFFC9A3AB, false);
        tagView.setPadding(0, dp(8), 0, dp(8));
        resultBox.addView(tagView);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        Button play = glassBtn("▶ Play");
        play.setLayoutParams(new LinearLayout.LayoutParams(0, dp(54), 1f));
        play.setOnClickListener(v -> playVideo(r.videoUri));
        row1.addView(play);
        Button share = glassBtn("↗ Share / Upload");
        share.setLayoutParams(new LinearLayout.LayoutParams(0, dp(54), 1f));
        share.setOnClickListener(v -> shareVideo(r.videoUri, r.title));
        row1.addView(share);
        resultBox.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.addView(copyBtn("Title copy", r.title));
        row2.addView(copyBtn("Description copy", r.description));
        row2.addView(copyBtn("Tags copy", tags.toString()));
        resultBox.addView(row2);
        resultBox.addView(label("Upload করার সময় AI content disclosure-এ "
                + "Yes দিও। Thumbnail আর upload-notes-ও সেভ হয়েছে "
                + "(Pictures/NOVA আর Download/NOVA)।", 13, 0xFFC9A3AB, false));
    }

    private Button copyBtn(String labelText, String text) {
        Button b = glassBtn("📋 " + labelText);
        b.setTextSize(13);
        b.setLayoutParams(new LinearLayout.LayoutParams(0, dp(50), 1f));
        b.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(labelText, text));
            }
            Toast.makeText(this, "Copy হলো ✓", Toast.LENGTH_SHORT).show();
        });
        return b;
    }

    private void playVideo(String uri) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(Uri.parse(uri), "video/mp4");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "ভিডিও চালানো গেল না। Gallery-র "
                    + "Movies/NOVA folder-এ দেখো।", Toast.LENGTH_LONG).show();
        }
    }

    private void shareVideo(String uri, String title) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("video/mp4");
            i.putExtra(Intent.EXTRA_STREAM, Uri.parse(uri));
            i.putExtra(Intent.EXTRA_TITLE, title);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "ভিডিও share / upload করো"));
        } catch (Exception e) {
            Toast.makeText(this, "Share করা গেল না।", Toast.LENGTH_LONG).show();
        }
    }

    // ---------- History ----------

    private void buildHistory() {
        historyBox.removeAllViews();
        JSONArray arr = Store.list(this, Store.VIDEOS);
        if (arr.length() == 0) {
            historyBox.addView(label("এখনো কোনো ভিডিও বানানো হয়নি। "
                    + "উপরে topic দিয়ে প্রথমটা বানাও।", 14, 0xFFC9A3AB, false));
            return;
        }
        SimpleDateFormat fmt = new SimpleDateFormat("dd MMM, hh:mm a", Locale.US);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null) continue;
            final JSONObject it = item;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.glass_card);
            card.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(5), 0, dp(5));
            card.setLayoutParams(lp);
            String thumb = it.optString("thumb", "");
            if (!thumb.isEmpty()) {
                ImageView iv = new ImageView(this);
                iv.setImageURI(Uri.parse(thumb));
                iv.setAdjustViewBounds(true);
                card.addView(iv);
            }
            card.addView(label(it.optString("text", "ভিডিও"), 16, Color.WHITE, true));
            card.addView(label(fmt.format(new Date(it.optLong("ts", 0)))
                    + "  •  " + it.optLong("duration", 0) + " সেকেন্ড"
                    + (it.optInt("format", 0) == VideoGen.FORMAT_SHORTS
                    ? "  •  Shorts" : "  •  YouTube"),
                    13, 0xFFC9A3AB, false));
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            Button play = glassBtn("▶ Play");
            play.setLayoutParams(new LinearLayout.LayoutParams(0, dp(50), 1f));
            play.setOnClickListener(v -> playVideo(it.optString("uri", "")));
            row.addView(play);
            Button share = glassBtn("↗ Share");
            share.setLayoutParams(new LinearLayout.LayoutParams(0, dp(50), 1f));
            share.setOnClickListener(v -> shareVideo(it.optString("uri", ""),
                    it.optString("text", "")));
            row.addView(share);
            Button del = glassBtn("🗑 মুছো");
            del.setLayoutParams(new LinearLayout.LayoutParams(0, dp(50), 1f));
            del.setOnClickListener(v -> confirmDelete(it));
            row.addView(del);
            card.addView(row);
            historyBox.addView(card);
        }
    }

    private void confirmDelete(JSONObject item) {
        new AlertDialog.Builder(this)
                .setTitle("ভিডিও মুছবে?")
                .setMessage("\"" + item.optString("text", "") + "\" মুছে ফেললে "
                        + "ফোন থেকে ভিডিওটাও চলে যাবে। নিশ্চিত?")
                .setPositiveButton("হ্যাঁ, মুছো", (d, w) -> {
                    deleteUri(item.optString("uri", ""));
                    deleteUri(item.optString("thumb", ""));
                    deleteUri(item.optString("notes", ""));
                    Store.removeById(this, Store.VIDEOS, item.optLong("id", -1));
                    buildHistory();
                    Toast.makeText(this, "মুছে ফেললাম।", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("না, থাক", null)
                .show();
    }

    private void deleteUri(String uri) {
        if (uri == null || uri.isEmpty()) return;
        try {
            getContentResolver().delete(Uri.parse(uri), null, null);
        } catch (Exception ignored) { }
    }
}
