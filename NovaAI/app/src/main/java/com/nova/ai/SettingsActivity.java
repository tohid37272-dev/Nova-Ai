package com.nova.ai;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.os.Build;
import android.net.Uri;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Locale;

/**
 * NOVA AI Settings - like the reference app's screens, in one scroll page:
 *  Profile, API Key (Gemini + ElevenLabs, with Show / Get key / Test),
 *  Models, Voice Pack (engine, load ElevenLabs voices, pitch),
 *  Personality, Conversation mode + wake word, Memory, and a Test section
 *  (1. Mic & listening, 2. AI answer, 3. Voice) to find problems step by step.
 *
 * Keys are saved ONLY in this app's private storage on the user's own phone.
 */
public class SettingsActivity extends Activity {

    public static final String PREFS = "nova_prefs";
    public static final String KEY_GEMINI = "gemini_key";
    public static final String KEY_ELEVEN = "eleven_key";
    public static final String KEY_VOICE = "eleven_voice";
    public static final String KEY_MODEL = "chat_model";
    public static final String KEY_USER_NAME = "user_name";
    public static final String KEY_PERSONALITY = "personality"; // friend | boss | care | teacher (v3.4)
    public static final String KEY_ENGINE = "voice_engine";     // auto | eleven | builtin
    public static final String KEY_PITCH = "voice_pitch";        // 50..200 (percent)
    public static final String KEY_CONVO = "conversation_mode";
    /** v3.8: voice stays ON until Md says stop. Default ON. */
    public static final String KEY_CONTINUOUS = "continuous_voice";

    /** True unless Md turned it off in Settings (default ON, v3.8). */
    public static boolean continuousVoice(android.content.Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS,
                android.content.Context.MODE_PRIVATE);
        if (sp.contains(KEY_CONTINUOUS)) return sp.getBoolean(KEY_CONTINUOUS, true);
        if (sp.contains(KEY_CONVO)) return sp.getBoolean(KEY_CONVO, true);
        return true;
    }
    public static final String KEY_WAKE = "wake_word";
    public static final String KEY_BG_LISTEN = "background_listening";
    public static final String KEY_FLOATING = "floating_nova";
    public static final String KEY_FLOAT_STYLE = "floating_style"; // bubble | orb (v3.4)
    public static final String KEY_READ_ALOUD = "read_aloud";
    public static final String KEY_PRAYER_REMIND = "prayer_reminder";
    public static final String KEY_NOTIF_READER = "notification_reader";
    public static final String KEY_RATE = "speech_rate_factor"; // v4.2 "আস্তে বলো" 0.5..1.6
    public static final String DEFAULT_MODEL = "gemini-2.5-flash";
    /** v3.6: models that still work. gemini-2.0-flash was shut down (404). */
    public static final String[] MODELS = {"gemini-2.5-flash", "gemini-2.5-flash-lite" ,
            "gemini-2.5-pro"};
    public static final int DEFAULT_PITCH = 125; // female-sounding default

    /** Saved model, auto-migrating dead/empty values to the default. */
    public static String resolveModel(android.content.Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE);
        String m = sp.getString(KEY_MODEL, DEFAULT_MODEL);
        if (m == null) m = "";
        m = m.trim().replace("models/", "");
        if (m.isEmpty() || m.startsWith("gemini-2.0") || m.startsWith("gemini-1.")) {
            m = DEFAULT_MODEL;
            sp.edit().putString(KEY_MODEL, m).apply();
        }
        return m;
    }

    public static void saveWorkingModel(android.content.Context ctx, String model) {
        if (ctx != null && model != null && !model.isEmpty()) {
            ctx.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
                    .edit().putString(KEY_MODEL, model).apply();
        }
    }

    private SharedPreferences prefs;
    private EditText geminiBox, elevenBox, voiceBox, modelBox, userNameBox;
    private TextView testResult, voiceListLabel;
    private ListView voiceList;
    private TextToSpeech tts;
    private MediaPlayer player;
    private android.speech.SpeechRecognizer micTestRecognizer;
    private final ArrayList<String> voiceNames = new ArrayList<>();
    private final ArrayList<String> voiceIds = new ArrayList<>();
    private static final int VOICE_REQUEST = 77;
    private static final int BG_PERM_REQUEST = 55;
    private CheckBox bgListenBox;
    private CheckBox floatingBox;
    private boolean updatingFloatingBox = false;
    private boolean updatingBgBox = false;
    private static final int EXPORT_REQUEST = 201;
    private static final int IMPORT_REQUEST = 202;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        Ui.polishTree(findViewById(android.R.id.content));
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);

        tts = new TextToSpeech(this, s -> {
            if (s == TextToSpeech.SUCCESS) {
                int r = tts.setLanguage(new Locale("bn", "BD"));
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) tts.setLanguage(Locale.US);
            }
        });

        userNameBox = findViewById(R.id.userNameBox);
        geminiBox = findViewById(R.id.geminiKeyBox);
        elevenBox = findViewById(R.id.elevenKeyBox);
        voiceBox = findViewById(R.id.voiceIdBox);
        modelBox = findViewById(R.id.modelBox);
        testResult = findViewById(R.id.testResult);
        voiceList = findViewById(R.id.voiceList);
        voiceListLabel = findViewById(R.id.voiceListLabel);

        userNameBox.setText(prefs.getString(KEY_USER_NAME, ""));
        geminiBox.setText(prefs.getString(KEY_GEMINI, ""));
        elevenBox.setText(prefs.getString(KEY_ELEVEN, ""));
        voiceBox.setText(prefs.getString(KEY_VOICE, ""));
        modelBox.setText(resolveModel(this));
        modelBox.setOnClickListener(v -> new AlertDialog.Builder(this, R.style.NovaDialog)
                .setTitle("🤖 Chat Model বাছো")
                .setItems(MODELS, (d, which) -> { modelBox.setText(MODELS[which]); saveAll(); })
                .show());

        // Show / hide key buttons
        ((Button) findViewById(R.id.showGeminiBtn)).setOnClickListener(v -> toggleShow(geminiBox, (Button) v));
        ((Button) findViewById(R.id.showElevenBtn)).setOnClickListener(v -> toggleShow(elevenBox, (Button) v));
        ((Button) findViewById(R.id.getGeminiBtn)).setOnClickListener(v -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://aistudio.google.com/apikey"))); } catch (Exception e) { showTest("Browser খুলতে পারলাম না।", false); } });
        ((Button) findViewById(R.id.getElevenBtn)).setOnClickListener(v -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://elevenlabs.io/app/settings/api-keys"))); } catch (Exception e) { showTest("Browser খুলতে পারলাম না।", false); } });

        // Personality radios
        RadioGroup personality = findViewById(R.id.personalityGroup);
        String mode = prefs.getString(KEY_PERSONALITY, "friend");
        personality.check(mode.equals("boss") ? R.id.modeBoss
                : mode.equals("care") ? R.id.modeCare
                : mode.equals("teacher") ? R.id.modeTeacher : R.id.modeFriend);
        personality.setOnCheckedChangeListener((g, id) ->
                Personality.set(this, id == R.id.modeBoss ? "boss"
                        : id == R.id.modeCare ? "care"
                        : id == R.id.modeTeacher ? "teacher" : "friend"));

        // Voice engine radios
        RadioGroup engine = findViewById(R.id.engineGroup);
        String eng = prefs.getString(KEY_ENGINE, "auto");
        engine.check(eng.equals("eleven") ? R.id.engineEleven : eng.equals("builtin") ? R.id.engineBuiltin : R.id.engineAuto);
        engine.setOnCheckedChangeListener((g, id) ->
                prefs.edit().putString(KEY_ENGINE, id == R.id.engineEleven ? "eleven" : id == R.id.engineBuiltin ? "builtin" : "auto").apply());

        // Pitch slider (50%..200%)
        SeekBar pitch = findViewById(R.id.pitchBar);
        pitch.setMax(150);
        pitch.setProgress(prefs.getInt(KEY_PITCH, DEFAULT_PITCH) - 50);
        TextView pitchLabel = findViewById(R.id.pitchLabel);
        pitchLabel.setText("Voice pitch: " + prefs.getInt(KEY_PITCH, DEFAULT_PITCH) + "%");
        pitch.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                int val = p + 50;
                pitchLabel.setText("Voice pitch: " + val + "%");
                prefs.edit().putInt(KEY_PITCH, val).apply();
            }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });

        // Conversation + wake word toggles
        CheckBox convo = findViewById(R.id.convoBox);
        convo.setChecked(continuousVoice(this));
        convo.setOnCheckedChangeListener((b, checked) -> prefs.edit()
                .putBoolean(KEY_CONTINUOUS, checked)
                .putBoolean(KEY_CONVO, checked).apply());
        // v5.0: optional wake-word-only mode (default OFF = direct
        // listening, Md's demand). The old wake_word pref is retired.
        CheckBox wake = findViewById(R.id.wakeBox);
        wake.setText("শুধু 'Hey Nova' শুনলেই জাগবে (wake-word mode) — "
                + "বন্ধ থাকলে সরাসরি সব command শুনবে");
        wake.setChecked(WakeWordService.isWakeOnly(this));
        wake.setOnCheckedChangeListener((b, checked) ->
                WakeWordService.setWakeOnly(this, checked));

        // v3.1: background listening — "Hey Nova" works outside the app.
        bgListenBox = findViewById(R.id.bgListenBox);
        bgListenBox.setText("🎙 সবসময় শুনবে — অ্যাপের বাইরেও, সরাসরি বললেই হবে");
        bgListenBox.setChecked(WakeWordService.isEnabled(this));
        bgListenBox.setOnCheckedChangeListener((b, checked) -> {
            if (updatingBgBox) return;
            if (checked) {
                confirmBackgroundListening();
            } else {
                WakeWordService.stop(this);
                Toast.makeText(this, "সবসময় শোনা বন্ধ — অ্যাপের বাইরে আর শুনবে না",
                        Toast.LENGTH_SHORT).show();
            }
        });

        // v3.2: floating bubble toggle (overlay permission flow)
        floatingBox = findViewById(R.id.floatingBox);
        floatingBox.setChecked(prefs.getBoolean(KEY_FLOATING, false)
                && FloatingBubbleService.canDraw(this));
        floatingBox.setOnCheckedChangeListener((b, checked) -> {
            if (updatingFloatingBox) return;
            if (checked) {
                if (FloatingBubbleService.canDraw(this)) {
                    FloatingBubbleService.setEnabled(this, true);
                    if (FloatingBubbleService.start(this)) {
                        Toast.makeText(this, "Bubble চালু ✓ অন্য অ্যাপে গিয়ে দেখো",
                                Toast.LENGTH_LONG).show();
                    } else {
                        setFloatingBoxChecked(false);
                        Toast.makeText(this, "Bubble চালু করা গেল না", Toast.LENGTH_LONG).show();
                    }
                } else {
                    new AlertDialog.Builder(this, R.style.NovaDialog)
                            .setTitle("🔴 Floating bubble")
                            .setMessage("Bubble অন্য অ্যাপের উপরে দেখাতে Android-এর "
                                    + "'Display over other apps' permission লাগবে। "
                                    + "পরের পেজে NOVA AI-এর জন্য Allow করে ফিরে আসো।")
                            .setPositiveButton("Permission দাও", (d, w) -> {
                                try {
                                    Intent i = new Intent(
                                            android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:" + getPackageName()));
                                    startActivity(i);
                                } catch (Exception e) {
                                    Toast.makeText(this, "Permission পেজ খুলতে পারলাম না",
                                            Toast.LENGTH_LONG).show();
                                }
                            })
                            .setNegativeButton("না", (d, w) -> setFloatingBoxChecked(false))
                            .setOnCancelListener(d -> setFloatingBoxChecked(false))
                            .show();
                }
            } else {
                FloatingBubbleService.stop(this);
                Toast.makeText(this, "Bubble বন্ধ", Toast.LENGTH_SHORT).show();
            }
        });

        // v3.4: floating style — Off / Bubble / Orb character
        RadioGroup floatStyle = findViewById(R.id.floatStyleGroup);
        boolean floatOn = prefs.getBoolean(KEY_FLOATING, false);
        floatStyle.check(!floatOn ? R.id.styleOff
                : "orb".equals(FloatingBubbleService.style(this))
                        ? R.id.styleOrb : R.id.styleBubble);
        floatStyle.setOnCheckedChangeListener((g, id) -> {
            if (id == R.id.styleOff) {
                FloatingBubbleService.stop(this);
                setFloatingBoxChecked(false);
                Toast.makeText(this, "Floating NOVA বন্ধ", Toast.LENGTH_SHORT).show();
                return;
            }
            FloatingBubbleService.setStyle(this,
                    id == R.id.styleOrb ? "orb" : "bubble");
            if (FloatingBubbleService.canDraw(this)) {
                FloatingBubbleService.setEnabled(this, true);
                setFloatingBoxChecked(true);
                // Restart so the new style shows at once.
                FloatingBubbleService.stopServiceOnly(this);
                new android.os.Handler(getMainLooper()).postDelayed(() -> {
                    FloatingBubbleService.setEnabled(this, true);
                    FloatingBubbleService.start(this);
                }, 400);
                Toast.makeText(this, id == R.id.styleOrb
                        ? "Orb character চালু ✓ চাপ দিলেই Voice Call"
                        : "Bubble চালু ✓", Toast.LENGTH_LONG).show();
            } else {
                setFloatingBoxChecked(true);
                // Trigger the same overlay-permission dialog as the checkbox.
                floatingBox.performClick();
                floatingBox.performClick();
            }
        });

        // v3.2: read-aloud toggle for replies
        CheckBox readAloud = findViewById(R.id.readAloudBox);
        readAloud.setChecked(prefs.getBoolean(KEY_READ_ALOUD, true));
        readAloud.setOnCheckedChangeListener((b, checked) ->
                prefs.edit().putBoolean(KEY_READ_ALOUD, checked).apply());

        // v3.3: prayer reminder + notification reader toggles
        CheckBox prayerBox = findViewById(R.id.prayerBox);
        prayerBox.setChecked(prefs.getBoolean(KEY_PRAYER_REMIND, false));
        prayerBox.setOnCheckedChangeListener((b, checked) -> {
            PrayerTimes.setReminder(this, checked);
            Toast.makeText(this, checked ? "Prayer reminder চালু ✓" : "Prayer reminder বন্ধ",
                    Toast.LENGTH_SHORT).show();
        });
        CheckBox notifBox = findViewById(R.id.notifReaderBox);
        notifBox.setChecked(prefs.getBoolean(KEY_NOTIF_READER, false));
        notifBox.setOnCheckedChangeListener((b, checked) -> {
            prefs.edit().putBoolean(KEY_NOTIF_READER, checked).apply();
            if (checked) {
                Intent i = new Intent(this, FeaturesActivity.class);
                i.putExtra("screen", "notification");
                startActivity(i);
            } else {
                Toast.makeText(this, "Notification reader বন্ধ", Toast.LENGTH_SHORT).show();
            }
        });

        // v4.0: Message Assistant — checkbox reflects toggle, tap
        // opens Menu > মেসেজ সহকারী for apps/inbox/auto-reply setup.
        CheckBox msgAssistantBox = findViewById(R.id.msgAssistantBox);
        msgAssistantBox.setChecked(MessageAssistant.isOn(this));
        msgAssistantBox.setOnClickListener(v -> {
            Intent i = new Intent(this, FeaturesActivity.class);
            i.putExtra("screen", "messages");
            startActivity(i);
        });

        // v3.7: App Control (Accessibility) — checkbox reflects real
        // system state; tapping opens phone Accessibility settings.
        CheckBox appControlBox = findViewById(R.id.appControlBox);
        appControlBox.setChecked(NovaAccessibilityService.isEnabled(this));
        appControlBox.setOnClickListener(v -> {
            Intent i = new Intent(this, FeaturesActivity.class);
            i.putExtra("screen", "appcontrol");
            startActivity(i);
        });

        // Load ElevenLabs voices
        ((Button) findViewById(R.id.loadVoicesBtn)).setOnClickListener(v -> loadVoices());
        voiceList.setOnItemClickListener((parent, view, pos, id) -> {
            voiceBox.setText(voiceIds.get(pos));
            Toast.makeText(this, "Voice: " + voiceNames.get(pos), Toast.LENGTH_SHORT).show();
        });

        // Test section
        ((Button) findViewById(R.id.testMicBtn)).setOnClickListener(v -> testMicInApp());
        ((Button) findViewById(R.id.testAiBtn)).setOnClickListener(v -> testAi());
        ((Button) findViewById(R.id.testVoiceBtn)).setOnClickListener(v -> testVoice());


        // ---- v2: export / import / clear data ----
        ((Button) findViewById(R.id.exportBtn)).setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "nova-ai-backup.json");
            try { startActivityForResult(i, EXPORT_REQUEST); }
            catch (Exception e) { showTest("Export খুলতে পারলাম না।", false); }
        });
        ((Button) findViewById(R.id.importBtn)).setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            try { startActivityForResult(i, IMPORT_REQUEST); }
            catch (Exception e) { showTest("Import খুলতে পারলাম না।", false); }
        });
        ((Button) findViewById(R.id.clearHistoryBtn)).setOnClickListener(v ->
                new AlertDialog.Builder(this, R.style.NovaDialog)
                        .setTitle("Chat history মুছবে?")
                        .setMessage("সব পুরনো কথাবার্তা মুছে যাবে। Memory, Notes, Tasks থাকবে।")
                        .setPositiveButton("মুছো", (d, w) -> {
                            Store.clearChat(this);
                            Toast.makeText(this, "Chat history মুছে গেছে", Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton("না", null).show());
        ((Button) findViewById(R.id.clearDataBtn)).setOnClickListener(v ->
                new AlertDialog.Builder(this, R.style.NovaDialog)
                        .setTitle("⚠ সব data মুছবে?")
                        .setMessage("Memory, Notes, Tasks, Reminders আর Chat history — সব মুছে যাবে। "
                                + "API key আর Settings থাকবে। আগে Export করে backup রাখতে পারো।")
                        .setPositiveButton("সব মুছো", (d, w) -> {
                            org.json.JSONArray rems = Store.list(this, Store.REMINDERS);
                            for (int i = 0; i < rems.length(); i++) {
                                org.json.JSONObject o = rems.optJSONObject(i);
                                if (o != null) Reminders.cancel(this, o.optLong("id"));
                            }
                            org.json.JSONArray rts = Store.list(this, Store.ROUTINES);
                            for (int i = 0; i < rts.length(); i++) {
                                org.json.JSONObject o = rts.optJSONObject(i);
                                if (o != null) Routines.cancel(this, o);
                            }
                            Store.clearAllData(this);
                            Toast.makeText(this, "সব data মুছে গেছে", Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton("না", null).show());

        ((Button) findViewById(R.id.saveBtn)).setOnClickListener(v -> { saveAll(); Toast.makeText(this, "সেভ হয়েছে ✓", Toast.LENGTH_SHORT).show(); finish(); });
        Ui.polishTree(findViewById(android.R.id.content));
    }


    private void setFloatingBoxChecked(boolean checked) {
        updatingFloatingBox = true;
        if (floatingBox != null) floatingBox.setChecked(checked);
        updatingFloatingBox = false;
    }

    @Override
    protected void onResume() {
        super.onResume();
        // v3.7: refresh App Control checkbox from real system state
        CheckBox acBox = findViewById(R.id.appControlBox);
        if (acBox != null) acBox.setChecked(
                NovaAccessibilityService.isEnabled(this));
        CheckBox msgBox = findViewById(R.id.msgAssistantBox);
        if (msgBox != null) msgBox.setChecked(
                MessageAssistant.isOn(this));
        // Back from overlay-permission page: start bubble if now allowed.
        if (floatingBox != null && floatingBox.isChecked()
                && FloatingBubbleService.canDraw(this)
                && !FloatingBubbleService.isRunning()) {
            FloatingBubbleService.setEnabled(this, true);
            if (FloatingBubbleService.start(this)) {
                Toast.makeText(this, "Bubble চালু ✓", Toast.LENGTH_SHORT).show();
            }
        } else if (floatingBox != null && floatingBox.isChecked()
                && !FloatingBubbleService.canDraw(this)) {
            setFloatingBoxChecked(false);
        }
    }

    // ---------- v3.1: background listening toggle ----------
    private void setBgBoxChecked(boolean checked) {
        updatingBgBox = true;
        if (bgListenBox != null) bgListenBox.setChecked(checked);
        updatingBgBox = false;
    }

    private void confirmBackgroundListening() {
        new AlertDialog.Builder(this, R.style.NovaDialog)
                .setTitle("🎙 সবসময় শুনবে চালু করবে?")
                .setMessage("চালু থাকলে অ্যাপের বাইরে গেলেও NOVA শুনবে — "
                        + "সরাসরি বললেই হবে, Hey Nova বলতে হবে না, অ্যাপে "
                        + "ঢুকে voice চালুও করতে হবে না।\n\n"
                        + "• উপরে 🔴 NOVA শুনছে notification সবসময় থাকবে, mic-এর dot জ্বলবে\n"
                        + "• Battery একটু বেশি লাগবে\n"
                        + "• Mic + Notification permission Allow করতে হবে\n"
                        + "• থামাতে বলো: থামো • পুরো বন্ধ: voice বন্ধ করো, "
                        + "notification-এর বন্ধ করো, বা এই toggle off")
                .setPositiveButton("চালু করো", (d, w) -> requestBgPermissions())
                .setNegativeButton("না", (d, w) -> setBgBoxChecked(false))
                .setOnCancelListener(d -> setBgBoxChecked(false))
                .show();
    }

    private void requestBgPermissions() {
        java.util.ArrayList<String> need = new java.util.ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.RECORD_AUDIO);
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (need.isEmpty()) {
            startBackgroundListening();
        } else {
            requestPermissions(need.toArray(new String[0]), BG_PERM_REQUEST);
        }
    }

    private void startBackgroundListening() {
        WakeWordService.setEnabled(this, true);
        WakeWordService.setPaused(this, false);
        if (WakeWordService.start(this)) {
            Toast.makeText(this, "চালু হয়েছে ✓ এখন অ্যাপের বাইরে গিয়ে বলো: টর্চ জ্বালাও",
                    Toast.LENGTH_LONG).show();
        } else {
            setBgBoxChecked(false);
            WakeWordService.setEnabled(this, false);
            Toast.makeText(this, "Android চালু করতে দিল না — আবার চেষ্টা করো",
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != BG_PERM_REQUEST) return;
        boolean micOk = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        if (micOk) {
            startBackgroundListening();
        } else {
            setBgBoxChecked(false);
            Toast.makeText(this, "Mic permission Allow না করলে সবসময় শোনা চলবে না",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void toggleShow(EditText box, Button btn) {
        boolean hidden = box.getInputType() != InputType.TYPE_CLASS_TEXT;
        box.setInputType(hidden ? InputType.TYPE_CLASS_TEXT : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
        btn.setText(hidden ? "Hide" : "Show");
        box.setSelection(box.getText().length());
    }

    private void saveAll() {
        prefs.edit()
                .putString(KEY_USER_NAME, userNameBox.getText().toString().trim())
                .putString(KEY_GEMINI, geminiBox.getText().toString().trim())
                .putString(KEY_ELEVEN, elevenBox.getText().toString().trim())
                .putString(KEY_VOICE, voiceBox.getText().toString().trim())
                .putString(KEY_MODEL, modelBox.getText().toString().trim().isEmpty()
                        || modelBox.getText().toString().trim().startsWith("gemini-2.0")
                        ? DEFAULT_MODEL : modelBox.getText().toString().trim())
                .apply();
    }

    private void showTest(String msg, boolean ok) {
        testResult.setText(msg);
        testResult.setTextColor(ok ? Color.parseColor("#4ADE80") : Color.parseColor("#F87171"));
        testResult.setVisibility(View.VISIBLE);
    }

    // ---------- Test 2: AI answer (Gemini) ----------
    private void testAi() {
        saveAll();
        String key = prefs.getString(KEY_GEMINI, "");
        String model = resolveModel(this);
        if (key.isEmpty()) { showTest("AI টেস্ট: আগে Gemini API key বসিয়ে Save করো।", false); return; }
        showTest("AI টেস্ট চলছে...", true);
        new Thread(() -> {
            try {
                String answer = GeminiClient.ask(this, key, model, "You are NOVA AI. Reply in Bengali.",
                        "হ্যালো, এক লাইনে নিজের পরিচয় দাও।");
                runOnUiThread(() -> showTest("AI উত্তর ঠিক আছে ✓\n" + answer, true));
            } catch (GeminiClient.ApiException e) {
                runOnUiThread(() -> showTest("AI ত্রুটি: " + e.getMessage(), false));
            } catch (Exception e) {
                runOnUiThread(() -> showTest("AI ত্রুটি: ইন্টারনেটে সমস্যা।", false));
            }
        }).start();
    }

    // ---------- Load ElevenLabs voices ----------
    private void loadVoices() {
        saveAll();
        String key = prefs.getString(KEY_ELEVEN, "");
        if (key.isEmpty()) { showTest("আগে ElevenLabs API key বসিয়ে Save করো।", false); return; }
        voiceListLabel.setText("গলা লোড হচ্ছে...");
        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL("https://api.elevenlabs.io/v1/voices").openConnection();
                conn.setRequestProperty("xi-api-key", key);
                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
                StringBuilder sb = new StringBuilder(); String line;
                while ((line = br.readLine()) != null) sb.append(line);
                JSONArray arr = new JSONObject(sb.toString()).getJSONArray("voices");
                voiceNames.clear(); voiceIds.clear();
                // v3.6: মেয়ে গলা আগে, label-এ মেয়ে/ছেলে স্পষ্ট।
                java.util.List<String[]> rows = new java.util.ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject v = arr.getJSONObject(i);
                    String gender = "";
                    JSONObject labels = v.optJSONObject("labels");
                    if (labels != null) gender = labels.optString("gender", "");
                    boolean female = gender.toLowerCase().contains("female");
                    boolean male = !female && gender.toLowerCase().contains("male");
                    String tag = female ? "👩 মেয়ে — " : male ? "👨 ছেলে — " : "";
                    rows.add(new String[]{tag + v.optString("name"),
                            v.optString("voice_id"), female ? "0" : male ? "2" : "1"});
                }
                java.util.Collections.sort(rows, (a, b) -> a[2].compareTo(b[2]));
                for (String[] r : rows) { voiceNames.add(r[0]); voiceIds.add(r[1]); }
                runOnUiThread(() -> {
                    voiceList.setAdapter(new ArrayAdapter<String>(this,
                            android.R.layout.simple_list_item_1, voiceNames) {
                        @Override public android.view.View getView(int pos,
                                android.view.View convert,
                                android.view.ViewGroup parent) {
                            android.view.View v = super.getView(pos, convert, parent);
                            if (v instanceof TextView) {
                                TextView tv = (TextView) v;
                                tv.setTextColor(Color.WHITE);
                                tv.setTextSize(15);
                                Ui.styleLabel(tv, 15, false);
                                tv.setMinHeight(Ui.dp(SettingsActivity.this, 52));
                                tv.setGravity(android.view.Gravity.CENTER_VERTICAL);
                                tv.setPadding(Ui.dp(SettingsActivity.this, 16), 0,
                                        Ui.dp(SettingsActivity.this, 16), 0);
                            }
                            return v;
                        }
                    });
                    voiceListLabel.setText("👩 মেয়ে গলা সবার উপরে। যেকোনো গলায় চাপ দিলে সেটা বসে যাবে (" + voiceNames.size() + "টা গলা):");
                });
            } catch (Exception e) {
                runOnUiThread(() -> voiceListLabel.setText("গলা লোড হয়নি — key বা ইন্টারনেট দেখো।"));
            }
        }).start();
    }

    // ---------- Test 3: Voice ----------
    private void testVoice() {
        saveAll();
        String text = "আসসালামু আলাইকুম! আমি NOVA AI, তোমার AI সঙ্গী।";
        String elevenKey = prefs.getString(KEY_ELEVEN, "");
        String enginePref = prefs.getString(KEY_ENGINE, "auto");
        boolean useEleven = enginePref.equals("eleven") || (enginePref.equals("auto") && !elevenKey.isEmpty());
        if (useEleven && !elevenKey.isEmpty()) {
            VoiceOut.eleven(this, elevenKey, prefs.getString(KEY_VOICE, ""), prefs.getInt(KEY_PITCH, DEFAULT_PITCH), text,
                    () -> showTest("কথা বলা ঠিক আছে ✓ (ElevenLabs)", true),
                    () -> { showTest("ElevenLabs হয়নি, ফোনের গলা দিয়ে বলছি...", false); builtinSpeak(text); });
        } else {
            builtinSpeak(text);
            showTest("কথা বলা ঠিক আছে ✓ (ফোনের গলা)", true);
        }
    }

    private void builtinSpeak(String text) {
        if (tts != null) {
            VoiceOut.applyFemaleVoice(tts);
            tts.setPitch(Math.max(1.15f, prefs.getInt(KEY_PITCH, DEFAULT_PITCH) / 100f));
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "test");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            if (requestCode == EXPORT_REQUEST) {
                try {
                    OutputStream os = getContentResolver().openOutputStream(uri);
                    if (os == null) throw new Exception("file খুলতে পারলাম না");
                    os.write(Store.exportJson(this).getBytes("UTF-8"));
                    os.close();
                    showTest("Export হয়েছে ✓ (API key ফাইলে নেই)", true);
                } catch (Exception e) {
                    showTest("Export হয়নি: " + e.getMessage(), false);
                }
            } else if (requestCode == IMPORT_REQUEST) {
                try {
                    InputStream in = getContentResolver().openInputStream(uri);
                    if (in == null) throw new Exception("file পড়তে পারলাম না");
                    BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
                    StringBuilder sb = new StringBuilder();
                    char[] buf = new char[8192];
                    int n;
                    while ((n = br.read(buf)) > 0) {
                        sb.append(buf, 0, n);
                        if (sb.length() > 2000000) { br.close(); throw new Exception("backup file খুব বড়"); }
                    }
                    br.close();
                    boolean ok = Store.importJson(this, sb.toString());
                    showTest(ok ? "Import হয়েছে ✓ — Memory, Notes, Tasks, Reminders ফিরে এসেছে"
                            : "Import হয়নি — ফাইলটা ঠিক NOVA backup তো?", ok);
                    if (ok) {
                        userNameBox.setText(prefs.getString(KEY_USER_NAME, ""));
                        modelBox.setText(resolveModel(this));
                    }
                } catch (Exception e) {
                    showTest("Import হয়নি: " + e.getMessage(), false);
                }
            }
        }
    }

    /** v3.6: mic test inside the app — never opens Play Store/Google app. */
    private void testMicInApp() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 91);
            showTest("মাইক permission Allow করে আবার 1. Mic চাপ দাও।", false);
            return;
        }
        if (!android.speech.SpeechRecognizer.isRecognitionAvailable(this)) {
            showTest("মাইক টেস্ট: এই ফোনে speech recognition নেই। Play Store খুলবে না — ফোনের Google app update থাকলে কাজ করবে।", false);
            return;
        }
        showTest("শুনছি... কিছু বলো 🎙", true);
        if (micTestRecognizer != null) micTestRecognizer.destroy();
        micTestRecognizer = android.speech.SpeechRecognizer.createSpeechRecognizer(this);
        micTestRecognizer.setRecognitionListener(new android.speech.RecognitionListener() {
            public void onReadyForSpeech(android.os.Bundle p) { }
            public void onBeginningOfSpeech() { }
            public void onRmsChanged(float r) { }
            public void onBufferReceived(byte[] b) { }
            public void onEndOfSpeech() { }
            public void onError(int e) {
                showTest("মাইক টেস্ট: শুনতে পাইনি (error " + e + ")। আবার চেষ্টা করো।", false);
            }
            public void onResults(android.os.Bundle results) {
                java.util.ArrayList<String> r = results.getStringArrayList(
                        android.speech.SpeechRecognizer.RESULTS_RECOGNITION);
                if (r != null && !r.isEmpty()) {
                    showTest("শুনেছি: \"" + r.get(0) + "\"। মাইক ঠিক আছে ✓", true);
                } else {
                    showTest("মাইক টেস্ট: কিছু শুনতে পাইনি।", false);
                }
            }
            public void onPartialResults(android.os.Bundle p) { }
            public void onEvent(int t, android.os.Bundle p) { }
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD");
        micTestRecognizer.startListening(i);
    }

    @Override
    protected void onDestroy() {
        if (tts != null) { tts.stop(); tts.shutdown(); }
        if (player != null) player.release();
        if (micTestRecognizer != null) micTestRecognizer.destroy();
        super.onDestroy();
    }
}
