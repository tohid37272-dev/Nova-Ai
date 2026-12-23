package com.nova.ai;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.WindowManager;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import android.app.Activity;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Bundle;
import android.provider.AlarmClock;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.animation.Animation;
import android.view.animation.ScaleAnimation;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * NOVA AI FINAL (v3) - red/black premium personal AI companion (Md's chosen design).
 * v2 adds Muse-like assistant features, all on-phone: Memory, chat history,
 * Notes, Tasks, Reminders (notification + boot reschedule), daily briefing
 * card + suggestion chips, Camera Vision, translate/search-answer via Gemini,
 * calculator/timer/stopwatch, call/SMS/email/navigation/music/volume actions,
 * export/import in Settings. v3.1 adds background listening: a foreground
 * service hears "Hey Nova" outside the app too (Settings toggle).
 * Honest limits: no server brain, no WhatsApp auto-reply or
 * accessibility automation.
 * Screens: Home (planet hero + briefing + chips + cards), Chat, Listening (voice),
 * Triggers (smart commands), Settings (separate activity).
 *
 * Offline commands (no API key needed): open YouTube / Facebook / WhatsApp /
 * Gmail / Maps / Play Store / Camera / Settings, open almost any installed
 * app by name ("open <app name>"), flashlight, time, date, battery, Google
 * search, set an alarm, open the dialer.
 *
 * Brain and voice (set up by the user inside the app, Settings screen):
 *  - Brain/chat: Gemini API key (free from Google AI Studio, aistudio.google.com)
 *  - Voice: ElevenLabs API key + Voice ID (elevenlabs.io) - spoken replies use
 *    ElevenLabs when a key is set, otherwise the phone's built-in voice.
 * Keys live only in the app's private storage on the user's own phone.
 */
public class MainActivity extends Activity {

    private View homePanel, chatPanel, triggersPanel, listeningPanel;
    private LinearLayout chatBox;
    private ScrollView chatScroll;
    private EditText chatInput;
    private TextToSpeech tts;
    private boolean torchOn = false;
    private boolean asleep = false;
    private boolean convoBusy = false;
    private boolean greeted = false;
    private boolean resumed = false;
    private boolean voiceActive = false;
    private boolean voiceSession = false; // v3.8: stays on until Md says stop
    // v4.5 (Md, asked twice): voice and messenger are SEPARATE
    // systems. Spoken words/replies live only on the voice screen
    // and are never written to typed-chat history/bubbles.
    private boolean voiceOrigin = false;
    private final java.util.List<String> voiceHistory =
            new java.util.ArrayList<>();
    private int listenErrorRounds = 0;
    private boolean speakingActive = false;
    private boolean ttsReady = false;
    private String lastSpoken = "";      // v4.2 "আবার বলো"
    private int speakGen = 0;            // v4.2 watchdog generation
    private boolean watchdogNotice = false;
    private boolean pendingWakeListen = false; // "বলো" then mic opens
    private int busyWaitRounds = 0;
    private long lastWakeHandledAt = 0;
    private static final int VOICE_REQUEST = 101;
    private static final int CAMERA_REQUEST = 201;
    private static final int PICK_REQUEST = 202;
    private static final int FILE_REQUEST = 203;
    private boolean voiceTyping = false;
    private SpeechRecognizer inAppRecognizer; // v3.6: voice stays inside NOVA
    private String lastDocText = "";
    private String lastDocName = "";
    private Uri pendingPhotoUri = null;
    private String imageMode = "vision"; // vision | qr | screenshot (v3.3)
    private boolean pendingFileVoice = false;
    private long screenshotStartedAt = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        Ui.polishTree(findViewById(android.R.id.content));

        homePanel = findViewById(R.id.homePanel);
        chatPanel = findViewById(R.id.chatPanel);
        triggersPanel = findViewById(R.id.triggersPanel);
        listeningPanel = findViewById(R.id.listeningPanel);
        chatBox = findViewById(R.id.chatBox);
        chatScroll = findViewById(R.id.chatScroll);
        chatInput = findViewById(R.id.chatInput);

        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true;
                int r = tts.setLanguage(new Locale("bn", "BD"));
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(Locale.US);
                }
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { }
                    @Override public void onError(String id) {
                        runOnUiThread(() -> {
                            if (!isCurrentUtterance(id)) return;
                            speakingActive = false;
                            continueConversation();
                        });
                    }
                    @Override public void onDone(String id) {
                        runOnUiThread(() -> {
                            if (!isCurrentUtterance(id)) return;
                            speakingActive = false;
                            setStatus("● Online");
                            continueConversation();
                        });
                    }
                });
            } else {
                ttsReady = false;
            }
        });

        // Greeting with red NOVA, like the design board.
        TextView greeting = findViewById(R.id.greetingText);
        SpannableString g = new SpannableString("Hello, I'm NOVA.");
        g.setSpan(new ForegroundColorSpan(0xFFFF1E2D), 11, 15, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        greeting.setText(g);
        // Two-colour "NOVA AI" wordmark (NOVA silver-white, AI red) on every screen.
        for (int id : new int[]{R.id.homeTitle, R.id.chatTitle, R.id.listenTitle}) {
            TextView t = findViewById(id);
            if (t != null) {
                SpannableString wm = new SpannableString("NOVA AI");
                wm.setSpan(new ForegroundColorSpan(0xFFFF1E2D), 5, 7, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                t.setText(wm);
            }
        }

        // Home cards
        findViewById(R.id.cardChat).setOnClickListener(v -> showPanel(chatPanel));
        findViewById(R.id.cardVoice).setOnClickListener(v -> startVoiceInput());
        findViewById(R.id.cardApps).setOnClickListener(v -> showPanel(triggersPanel));
        findViewById(R.id.cardCommands).setOnClickListener(v -> showPanel(triggersPanel));
        // v3.5 (Md): top-left Menu button opens Menu (chips/input moved there)
        findViewById(R.id.menuBtnTop).setOnClickListener(v -> openFeatures("menu"));

        // Chat
        findViewById(R.id.chatSend).setOnClickListener(v -> sendFrom(chatInput));
        findViewById(R.id.chatMic).setOnClickListener(v -> startVoiceTyping()); // v3.2 voice typing
        findViewById(R.id.chatSettingsBtn).setOnClickListener(v -> openSettings());

        // Listening
        findViewById(R.id.stopBtn).setOnClickListener(v -> { if (VoiceNotes.isRecording()) VoiceNotes.stopAndSave(this); else stopVoiceSession(); });
        findViewById(R.id.listenBack).setOnClickListener(v -> stopVoiceSession());
        findViewById(R.id.listenSettings).setOnClickListener(v -> openSettings());
        buildWaveform();

        // Triggers
        findViewById(R.id.trgYoutube).setOnClickListener(v -> handleUiMessage("Open YouTube"));
        findViewById(R.id.trgFacebook).setOnClickListener(v -> handleUiMessage("Open Facebook"));
        findViewById(R.id.trgWhatsapp).setOnClickListener(v -> handleUiMessage("Open WhatsApp"));
        findViewById(R.id.trgCamera).setOnClickListener(v -> handleUiMessage("ক্যামেরা খোলো"));
        findViewById(R.id.trgTorch).setOnClickListener(v -> handleUiMessage(DeviceControl.isTorchOn() ? "টর্চ বন্ধ করো" : "টর্চ জ্বালাও"));
        findViewById(R.id.trgMaps).setOnClickListener(v -> handleUiMessage("Open Maps"));
        findViewById(R.id.trgGmail).setOnClickListener(v -> handleUiMessage("Open Gmail"));
        findViewById(R.id.trgPlay).setOnClickListener(v -> handleUiMessage("Open Play Store"));
        findViewById(R.id.trgDial).setOnClickListener(v -> {
            voiceOrigin = false;
            try { startActivity(new Intent(Intent.ACTION_DIAL)); } catch (Exception ignored) { }
            showPanel(chatPanel);
            reply("ডায়ালার খুলছি — নম্বর বসিয়ে কল করো।", false);
        });
        findViewById(R.id.trgAlarm).setOnClickListener(v -> handleUiMessage("alarm"));
        findViewById(R.id.trgTime).setOnClickListener(v -> handleUiMessage("সময় কত"));
        findViewById(R.id.trgBattery).setOnClickListener(v -> handleUiMessage("ব্যাটারি কত"));

        // Bottom nav
        findViewById(R.id.navHome).setOnClickListener(v -> showPanel(homePanel));
        findViewById(R.id.navChat).setOnClickListener(v -> showPanel(chatPanel));
        findViewById(R.id.navTriggers).setOnClickListener(v -> showPanel(triggersPanel));
        findViewById(R.id.navSettings).setOnClickListener(v -> openSettings());
        findViewById(R.id.navMic).setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            startVoiceInput();
        });

        // Premium life: planet breathes, mic halo pulses.
        try {
            ScaleAnimation breathe = new ScaleAnimation(1.0f, 1.06f, 1.0f, 1.06f,
                    Animation.RELATIVE_TO_SELF, 0.5f, Animation.RELATIVE_TO_SELF, 0.5f);
            breathe.setDuration(4200);
            breathe.setRepeatMode(Animation.REVERSE);
            breathe.setRepeatCount(Animation.INFINITE);
            findViewById(R.id.planetImage).startAnimation(breathe);
            findViewById(R.id.listenPlanet).startAnimation(breathe);

            ScaleAnimation pulse = new ScaleAnimation(0.9f, 1.15f, 0.9f, 1.15f,
                    Animation.RELATIVE_TO_SELF, 0.5f, Animation.RELATIVE_TO_SELF, 0.5f);
            pulse.setDuration(1300);
            pulse.setRepeatMode(Animation.REVERSE);
            pulse.setRepeatCount(Animation.INFINITE);
            findViewById(R.id.micHalo).startAnimation(pulse);
        } catch (Exception ignored) { }

        findViewById(R.id.chatCam).setOnClickListener(v -> startVision());
        findViewById(R.id.briefingCard).setOnClickListener(v -> {
            voiceOrigin = false;
            showPanel(chatPanel);
            reply(briefingText(), false);
        });

        restoreHistory();
        updateOnlineLabel();
        updateBriefing();
        handleWakeIntent(getIntent());
        handleExternalIntent(getIntent());
        // v5.0: always-on voice — auto-start / one-time permission card
        maybeAlwaysOnSetup();
        // v4.9: press animation on every tappable (cards, nav, mic)
        Ui.polishTree(findViewById(android.R.id.content));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleWakeIntent(intent);
        handleExternalIntent(intent);
    }

    // v3.1: woken by background listening ("Hey Nova" outside the app),
    // or tapped the resume notification after a reboot.
    private void handleWakeIntent(Intent intent) {
        if (intent == null) return;
        if (intent.getBooleanExtra(WakeWordService.EXTRA_START_BG, false)) {
            intent.removeExtra(WakeWordService.EXTRA_START_BG);
            if (WakeWordService.isEnabled(this)
                    && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                            == PackageManager.PERMISSION_GRANTED
                    && !WakeWordService.isRunning()) {
                WakeWordService.start(this);
            }
        }
        if (intent.getBooleanExtra(WakeWordService.EXTRA_WAKE, false)) {
            intent.removeExtra(WakeWordService.EXTRA_WAKE);
            long now = System.currentTimeMillis();
            if (now - lastWakeHandledAt < 5000 || voiceActive) return;
            lastWakeHandledAt = now;
            asleep = false;
            voiceSession = true; // v3.8: stays on until Md says stop
            WakeWordService.setAppBusy(true);
            // v3.4: wake + command in one breath ("Hey Nova, YouTube খোলো")
            String wakeCmd = intent.getStringExtra(WakeWordService.EXTRA_COMMAND);
            intent.removeExtra(WakeWordService.EXTRA_COMMAND);
            if (wakeCmd != null && wakeCmd.trim().length() >= 2) {
                // v4.5: background voice never writes to messenger.
                showPanel(listeningPanel);
                final String c = wakeCmd.trim();
                chatScroll.postDelayed(() -> handleVoiceMessage(c), 400);
                return;
            }
            showPanel(listeningPanel);
            TextView listenText = findViewById(R.id.listenText);
            if (listenText != null) listenText.setText("বলো... শুনছি");
            // v4.2: spoken acknowledgement, then the mic opens.
            pendingWakeListen = true;
            speak("বলো, কী করতে হবে?");
        }
    }

    private void openFeatures(String screen) {
        Intent i = new Intent(this, FeaturesActivity.class);
        i.putExtra("screen", screen);
        startActivity(i);
    }

    private void openHub(String screen) {
        Intent i = new Intent(this, HubActivity.class);
        i.putExtra("screen", screen);
        startActivity(i);
    }

    // ---------- v2: daily briefing + proactive chips ----------
    private String dayPart() {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return hour < 12 ? "সুপ্রভাত" : hour < 17 ? "শুভ দুপুর" : hour < 20 ? "শুভ বিকেল" : "শুভ রাত";
    }

    private int batteryLevel() {
        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery == null) return -1;
        int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        return level < 0 || scale <= 0 ? -1 : Math.round(level * 100f / scale);
    }
    private void handleUiMessage(String text) {
        voiceOrigin = false;
        showPanel(chatPanel);
        handleUserMessage(text);
    }

    private String briefingText() {
        String userName = pref(SettingsActivity.KEY_USER_NAME);
        StringBuilder sb = new StringBuilder();
        sb.append(dayPart()).append(userName.isEmpty() ? "" : " " + userName).append("! ☀️\n");
        sb.append("📅 ").append(new SimpleDateFormat("EEEE, dd MMMM yyyy", new Locale("bn", "BD")).format(new Date()));
        sb.append("  🕐 ").append(new SimpleDateFormat("hh:mm a", Locale.US).format(new Date())).append("\n");
        int bat = batteryLevel();
        if (bat >= 0) sb.append("🔋 ব্যাটারি ").append(bat).append("%");
        int pending = Store.pendingTasks(this);
        sb.append("   ✅ বাকি কাজ: ").append(pending).append("টা");
        org.json.JSONObject next = Store.nextReminder(this);
        if (next != null) {
            sb.append("\n⏰ পরের reminder: ").append(next.optString("text"))
              .append(" (").append(new SimpleDateFormat("hh:mm a", Locale.US)
                      .format(new Date(next.optLong("when")))).append(")");
        } else {
            sb.append("\n⏰ কোনো reminder নেই");
        }
        int mem = Store.count(this, Store.MEMORIES);
        if (mem > 0) sb.append("\n🧠 ").append(mem).append("টা জিনিস মনে রেখেছি");
        return sb.toString();
    }

    private void updateBriefing() {
        // v3.5: suggestion chips moved into Menu; Home keeps only briefing card.
        TextView card = findViewById(R.id.briefingCard);
        if (card != null) card.setText(briefingText());
    }

    // ---------- v2: chat history restore ----------
    private void restoreHistory() {
        org.json.JSONArray arr = Store.list(this, Store.CHAT);
        if (arr.length() == 0) return;
        greeted = true;
        int start = Math.max(0, arr.length() - 30);
        for (int i = start; i < arr.length(); i++) {
            org.json.JSONObject o = arr.optJSONObject(i);
            if (o != null) addBubble(o.optString("text"), o.optBoolean("user"), false);
        }
    }

    private void openSettings() {
        startActivity(new Intent(this, SettingsActivity.class));
    }

    private View currentPanel;

    private void showPanel(View panel) {
        boolean changed = currentPanel != panel;
        currentPanel = panel;
        homePanel.setVisibility(panel == homePanel ? View.VISIBLE : View.GONE);
        chatPanel.setVisibility(panel == chatPanel ? View.VISIBLE : View.GONE);
        triggersPanel.setVisibility(panel == triggersPanel ? View.VISIBLE : View.GONE);
        listeningPanel.setVisibility(panel == listeningPanel ? View.VISIBLE : View.GONE);
        if (changed && panel != null) Ui.animateIn(panel);
        // Bottom nav: selected tab glows red, others stay soft.
        int[][] nav = {{R.id.navHome, 0}, {R.id.navChat, 1},
                {R.id.navTriggers, 2}};
        View[] panels = {homePanel, chatPanel, triggersPanel};
        for (int[] n : nav) {
            View tab = findViewById(n[0]);
            if (tab instanceof android.view.ViewGroup) {
                boolean sel = panel == panels[n[1]];
                android.view.ViewGroup g = (android.view.ViewGroup) tab;
                for (int i = 0; i < g.getChildCount(); i++) {
                    if (g.getChildAt(i) instanceof TextView) {
                        ((TextView) g.getChildAt(i)).setTextColor(
                                sel ? 0xFFFF5A6A : 0xFFD9B8BF);
                    }
                }
            }
        }
        if (panel == chatPanel && !greeted) {
            greeted = true;
            String userName = pref(SettingsActivity.KEY_USER_NAME);
            addBubble(dayPart() + (userName.isEmpty() ? "" : " " + userName) +
                    "! আমি NOVA, তোমার Personal AI। বলো — 'Open YouTube', 'টর্চ জ্বালাও', 'সময় কত', " +
                    "যেকোনো অ্যাপের নাম বলে 'খোলো' বললেই খুলে দেব। আসল AI উত্তর আর ElevenLabs গলার জন্য " +
                    "⚙ Settings-এ গিয়ে নিজের Gemini আর ElevenLabs API key বসাও।", false, false);
        }
    }

    private void sendFrom(EditText box) {
        String text = box.getText().toString().trim();
        if (!text.isEmpty()) {
            box.setText("");
            voiceOrigin = false; // typed messenger message
            showPanel(chatPanel);
            handleUserMessage(text);
        }
    }

    /** v4.5: voice entry point — transcript/reply stay on voice screen. */
    private void handleVoiceMessage(String raw) {
        voiceOrigin = true;
        showPanel(listeningPanel);
        setVoiceTranscript(raw);
        handleUserMessage(raw);
    }

    private void setVoiceTranscript(String text) {
        TextView lt = findViewById(R.id.listenText);
        if (lt != null) lt.setText(text);
    }

    private void setVoiceReply(String text) {
        TextView vr = findViewById(R.id.voiceReplyText);
        if (vr != null) vr.setText(text);
    }

    /** Show input/reply in the right system: voice vs messenger. */
    private void notice(String text, boolean isUser) { notice(text, isUser, voiceOrigin); }
    private void notice(String text, boolean isUser, boolean voice) {
        if (voice) {
            showPanel(listeningPanel);
            if (isUser) setVoiceTranscript(text);
            else setVoiceReply(text);
        } else {
            addBubble(text, isUser);
        }
    }

    // Red waveform bars on the Listening screen, animated like the design.
    private void buildWaveform() {
        LinearLayout row = findViewById(R.id.waveRow);
        Random rnd = new Random(7);
        for (int i = 0; i < 36; i++) {
            View bar = new View(this);
            int h = Ui.dp(this, 10 + rnd.nextInt(38));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    Ui.dp(this, 4), h);
            lp.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
            bar.setLayoutParams(lp);
            android.graphics.drawable.GradientDrawable barBg =
                    new android.graphics.drawable.GradientDrawable(
                            android.graphics.drawable.GradientDrawable
                                    .Orientation.BOTTOM_TOP,
                            new int[]{0xFF8A0014, 0xFFFF2B40, 0xFFFF7A88});
            barBg.setCornerRadius(Ui.dp(this, 4));
            bar.setBackground(barBg);
            row.addView(bar);
            ScaleAnimation wave = new ScaleAnimation(1f, 1f, 0.35f, 1f,
                    Animation.RELATIVE_TO_SELF, 0.5f, Animation.RELATIVE_TO_SELF, 0.5f);
            wave.setDuration(420 + rnd.nextInt(520));
            wave.setRepeatMode(Animation.REVERSE);
            wave.setRepeatCount(Animation.INFINITE);
            bar.startAnimation(wave);
        }
    }

    // ---------- Chat UI: bubbles with timestamps ----------
    private void addBubble(String text, boolean isUser) {
        addBubble(text, isUser, true);
    }

    private void addBubble(String text, boolean isUser, boolean save) {
        if (save) Store.addChat(this, isUser, text);
        TextView tv = new TextView(this);
        String time = new SimpleDateFormat("hh:mm a", Locale.US).format(new Date());
        SpannableString full = new SpannableString(text + "\n" + time);
        int start = text.length() + 1;
        full.setSpan(new RelativeSizeSpan(0.68f), start, full.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        full.setSpan(new ForegroundColorSpan(isUser ? 0xFFFFC9CF : 0xFFB9A8B0),
                start, full.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        tv.setText(full);
        tv.setTextSize(16);
        tv.setLineSpacing(0f, 1.25f);
        tv.setTextColor(Color.WHITE);
        int padH = Ui.dp(this, 18), padV = Ui.dp(this, 13);
        tv.setPadding(padH, padV, padH, padV);
        tv.setElevation(Ui.dp(this, 3));
        tv.setBackgroundResource(isUser ? R.drawable.bubble_user : R.drawable.bubble_ai);
        tv.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.72));
        // Row: glowing orb avatar beside NOVA bubbles, bubble right-aligned for user.
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(isUser ? Gravity.END : Gravity.START);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.setMargins(Ui.dp(this, 2), Ui.dp(this, 5), Ui.dp(this, 2), Ui.dp(this, 5));
        row.setLayoutParams(rowLp);
        if (!isUser) {
            android.widget.ImageView avatar = new android.widget.ImageView(this);
            int sz = (int) (40 * getResources().getDisplayMetrics().density);
            LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(sz, sz);
            avLp.setMargins(0, Ui.dp(this, 2), Ui.dp(this, 10), 0);
            avatar.setLayoutParams(avLp);
            avatar.setImageResource(R.drawable.nova_avatar);
            row.addView(avatar);
        }
        row.addView(tv);
        chatBox.addView(row);
        row.setAlpha(0f);
        row.setTranslationY(26f);
        row.animate().alpha(1f).translationY(0f).setDuration(260).start();
        chatScroll.post(() -> chatScroll.fullScroll(ScrollView.FOCUS_DOWN));
    }

    private String pref(String key) {
        SharedPreferences p = getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE);
        return p.getString(key, "").trim();
    }

    private void setStatus(String text) {
        TextView label = findViewById(R.id.statusLabel);
        if (label != null) label.setText(text);
    }

    private void updateOnlineLabel() {
        boolean ready = !pref(SettingsActivity.KEY_GEMINI).isEmpty();
        TextView label = findViewById(R.id.onlineLabel);
        if (label != null) {
            label.setText(ready ? "● Online" : "● Offline — Settings-এ key বসাও");
            label.setTextColor(ready ? 0xFF4ADE80 : 0xFFB08D96);
        }
    }

    private void reply(String text) { reply(text, voiceOrigin); }
    private void reply(String text, boolean voice) {
        if (text == null) text = "";
        if (voice) {
            // v4.5: voice reply — voice screen + spoken, never a
            // messenger bubble, never saved to chat history.
            showPanel(listeningPanel);
            setVoiceReply(text);
            speak(text);
            return;
        }
        showPanel(chatPanel);
        addBubble(text, false);
        speak(text);
    }

    private boolean isCurrentUtterance(String id) {
        return id != null && id.equals("nova_" + speakGen);
    }

    // Voice out: engine chosen in Settings (Auto / ElevenLabs / phone voice).
    private void speak(String text) {
        speakInternal(text, false);
    }

    private void speakInternal(String text, boolean isWatchdogNotice) {
        if (!isWatchdogNotice) {
            lastSpoken = text;
            watchdogNotice = false;
        }
        boolean readAloud = getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE)
                .getBoolean(SettingsActivity.KEY_READ_ALOUD, true);
        if (!readAloud) {
            speakingActive = false;
            setStatus("● Online");
            continueConversation();
            return;
        }
        speakingActive = true;
        WakeWordService.setAppBusy(true);
        setStatus("● বলছি... 🔊");
        final int gen = ++speakGen;
        // v4.2 watchdog: if TTS/ElevenLabs hangs and onDone never
        // comes, NOVA must not stay silent with a dead mic. After a
        // generous timeout she says so and listens again.
        long timeout = Math.min(60000L, 9000L + text.length() * 160L);
        chatScroll.postDelayed(() -> {
            if (gen != speakGen || !speakingActive) return;
            speakingActive = false;
            VoiceOut.stop();
            if (tts != null) {
                try { tts.stop(); } catch (Exception ignored) { }
            }
            if (!watchdogNotice) {
                watchdogNotice = true;
                notice("শুনতে/বলতে সমস্যা হচ্ছে, আবার বলো।", false);
                speakInternal("শুনতে সমস্যা হচ্ছে, আবার বলো।", true);
            } else {
                setStatus("● Online");
                continueConversation();
            }
        }, timeout);
        String elevenKey = pref(SettingsActivity.KEY_ELEVEN);
        String enginePref = pref(SettingsActivity.KEY_ENGINE);
        if (enginePref.isEmpty()) enginePref = "auto";
        boolean useEleven = enginePref.equals("eleven") || (enginePref.equals("auto") && !elevenKey.isEmpty());
        int pitch = Personality.effectivePitch(this);
        if (useEleven && !elevenKey.isEmpty()) {
            VoiceOut.eleven(this, elevenKey, pref(SettingsActivity.KEY_VOICE), pitch,
                    Personality.effectiveRate(this), text,
                    () -> runOnUiThread(() -> {
                        if (gen != speakGen) return;
                        speakingActive = false;
                        setStatus("● Online");
                        continueConversation();
                    }),
                    () -> runOnUiThread(() -> {
                        if (gen == speakGen) builtinSpeak(text);
                    }));
        } else {
            builtinSpeak(text);
        }
    }

    private void builtinSpeak(String text) {
        if (tts != null && ttsReady) {
            VoiceOut.applyFemaleVoice(tts);
            tts.setPitch(Math.max(1.15f, Personality.effectivePitch(this) / 100f));
            tts.setSpeechRate(Personality.effectiveRate(this));
            int r = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null,
                    "nova_" + speakGen);
            if (r == TextToSpeech.ERROR) {
                speakingActive = false;
                notice("গলা চালু হচ্ছে না — উত্তরটা লিখে দিলাম। "
                        + "আবার বলো, আমি শুনছি।", false);
                continueConversation();
            }
        } else {
            // No working voice: never hang silently, reopen the mic.
            speakingActive = false;
            continueConversation();
        }
    }

    /** v3.8: voice stays ON until Md says stop / taps stop. */
    private void stopVoiceSession() {
        voiceSession = false;
        voiceActive = false;
        pendingWakeListen = false;
        if (inAppRecognizer != null) {
            try { inAppRecognizer.cancel(); } catch (Exception ignored) { }
        }
        if (!speakingActive) WakeWordService.setAppBusy(false);
        showPanel(homePanel);
    }

    private void continueConversation() {
        if (AppControl.isBusy() || BigTaskEngine.isBusy()) {
            // Multi-step app task still running: wait, don't fight for mic.
            // v4.2 watchdog: never wait forever on a stuck busy flag.
            busyWaitRounds++;
            if (busyWaitRounds > 300) {
                busyWaitRounds = 0;
                notice("কাজটা অনেকক্ষণ ধরে আটকে আছে মনে হচ্ছে — "
                        + "আমি আবার শুনছি। থামাতে বলো: থামো", false);
            } else {
                chatScroll.postDelayed(this::continueConversation, 2000);
                return;
            }
        } else {
            busyWaitRounds = 0;
        }
        // v4.2: after "Hey Nova" -> "বলো", mic opens even if the
        // continuous-voice toggle is off.
        if (pendingWakeListen && resumed && !speakingActive && !asleep) {
            pendingWakeListen = false;
            voiceSession = true;
            convoBusy = true;
            voiceActive = true;
            WakeWordService.setAppBusy(true);
            chatScroll.postDelayed(() -> { convoBusy = false; startVoiceInput(); }, 350);
            return;
        }
        if (!resumed) {
            // Command opened another app / user left: hand mic back to
            // background "Hey Nova" listening.
            voiceSession = false;
            voiceActive = false;
            pendingWakeListen = false;
            if (!speakingActive) WakeWordService.setAppBusy(false);
            return;
        }
        if (voiceSession && SettingsActivity.continuousVoice(this)
                && !convoBusy && !asleep && !speakingActive) {
            convoBusy = true;
            voiceActive = true;
            WakeWordService.setAppBusy(true);
            chatScroll.postDelayed(() -> { convoBusy = false; startVoiceInput(); }, 400);
        }
    }

    // ---------- Commands ----------
    private void handleUserMessage(String raw) { handleUserMessage(raw, true); }
    private void handleUserMessage(String raw, boolean showInput) {
        if (raw == null) return;
        final boolean originVoice = voiceOrigin;
        final AppControl.Reply replyCb = text -> reply(text, originVoice);
        String cmd = raw.toLowerCase(Locale.ROOT).trim();

        // v5.0: always-on commands (সবসময় শুনো চালু করো / শোনা
        // বন্ধ করো / তুমি কি শুনছো) work on every voice surface.
        if (AlwaysOn.handleCommand(this, raw, replyCb)) {
            if (showInput) notice(raw, true, originVoice);
            return;
        }

        // Wake word (Settings toggle): "Hey Nova" wakes, "Sleep Nova" sleeps.
        boolean wakeOn = getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE)
                .getBoolean(SettingsActivity.KEY_WAKE, false);
        if (wakeOn && (cmd.equals("sleep nova") || cmd.equals("ঘুমাও") || cmd.equals("ঘুমাও নোভা") || cmd.startsWith("sleep nova "))) {
            asleep = true;
            WakeWordService.stop(this);
            if (showInput) notice(raw, true, originVoice);
            // v4.2: always leave a clear way back (no one-way trap).
            reply("ঠিক আছে, ঘুমাচ্ছি। Background listening বন্ধ হলো, "
                    + "তাই বাইরে থেকে Hey Nova শুনব না। আবার জাগাতে "
                    + "NOVA app খুলে আমাকে ডাকো, বা Menu → Hands-free "
                    + "control থেকে Background listening চালু করো।");
            return;
        }
        if (asleep) {
            String normWake = VoiceSafety.normalize(raw);
            if (normWake.equals("hey nova") || normWake.equals("হেই নোভা")
                    || normWake.equals("হে নোভা") || normWake.equals("নোভা") || normWake.equals("nova")
                    || normWake.startsWith("hey nova ") || normWake.startsWith("হেই নোভা ")) {
                asleep = false;
                if (showInput) notice(raw, true, originVoice);
                // v4.2: waking by name also restores background listening.
                WakeWordService.setEnabled(this, true);
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED
                        && !WakeWordService.isRunning()) {
                    WakeWordService.start(this);
                }
                reply("জেগে গেছি! Background listening-ও আবার চালু "
                        + "করলাম। বলো, কী করতে হবে?");
            } else if (!originVoice) {
                if (showInput) notice(raw, true, false);
                reply("আমি ঘুমিয়ে আছি। জাগাতে লেখো: Hey Nova", false);
            }
            return;
        }

        // v4.2: only a BARE stop phrase ends the voice session.
        // "টর্চ বন্ধ করো" / "গান বন্ধ করো" must reach their handler.
        if (VoiceSafety.isStopPhrase(raw)) {
            if (showInput) notice(raw, true, originVoice);
            if (VoiceNotes.isRecording()) {
                VoiceNotes.stopAndSave(this);
                return;
            }
            CommandRoutines.stop();
            VoiceNotes.cancelPending();
            VoiceNotes.stopPlayback();
            voiceSession = false;
            NovaAccessibilityService.cancelTask();
            BigTaskEngine.cancel();
            MessageAssistant.cancelPending();
            TwoStranger.stopSession();
            PhoneControl.cancelPending();
            MusicControl.cancelPending();
            PowerCommands.cancelPending();
            VideoMaker.cancel();
            reply("ঠিক আছে, থামলাম। আবার কথা বলতে mic-এ চাপ দাও, "
                    + "বা বাইরে থাকলে সরাসরি বললেই আমি শুনব");
            if (voiceOrigin) {
                chatScroll.postDelayed(() -> showPanel(homePanel), 1600);
            }
            return;
        }

        if (showInput) notice(raw, true, originVoice);

        // v4.6 pending delete confirmations first.
        if ((VoiceNotes.hasPending() && VoiceNotes.handle(this, raw, replyCb, () -> startVoiceNote(originVoice)))
                || (CommandRoutines.hasPending() && CommandRoutines.handle(this, raw, replyCb,
                        (command, r) -> routeCanonical(command, originVoice), this::hasAnyPending))) return;

        // v3.7: App Control — work inside other apps (Accessibility)
        // (pending confirmations/dictation are checked inside first)
        if (AppControl.handle(this, raw, replyCb)) return;
        if (VoiceNotes.handle(this, raw, replyCb, () -> startVoiceNote(originVoice))) return;
        if (CommandRoutines.handle(this, raw, replyCb,
                (command, r) -> routeCanonical(command, originVoice), this::hasAnyPending)) return;
        if (PowerCommands.handleStatus(this, raw, replyCb)) return;

        // v4.8: কণ্ঠ স্টুডিও ("কণ্ঠ স্টুডিও খোলো", "রাফির গলা বাছো")
        if (VoiceStudio.handle(this, raw, replyCb)) return;

        // v4.7: AI Video Generator ("ভিডিও বানাও <topic>")
        if (VideoGen.handle(this, raw, replyCb)) return;

        // v4.4: smart music/YouTube intent + everyday power
        // (lists, timer, news, navigation, read-aloud). Before
        // the old youtube/music fallbacks that dropped titles.
        if (MusicControl.handle(this, raw, replyCb)) return;
        if (PowerCommands.handle(this, raw, replyCb)) return;

        // v4.3: call/SMS/notifications/DND/brightness (shared with
        // Voice Call + background Hey Nova, which opens this screen)
        if (SharedCommands.handlePhone(this, raw, replyCb)) return;

        // v4.2: repeat last reply / speech rate
        if (containsAny(cmd, "আবার বলো", "আবার শোনাও", "কী বললে", "কি বললে") || cmd.equals("repeat") || cmd.equals("repeat please")) {
            if (lastSpoken.isEmpty()) {
                reply("আগে তো কিছু বলিনি। বলো, কী করতে হবে?");
            } else {
                notice(lastSpoken, false);
                speak(lastSpoken);
            }
            return;
        }
        if (SharedCommands.handleRate(this, raw, replyCb)) return;

        // v4.2: screenshot + explain without Md picking the file
        if (containsAny(cmd, "screenshot বুঝিয়ে", "স্ক্রিনশট বুঝিয়ে",
                "screenshot বোঝাও", "স্ক্রিনশট বোঝাও",
                "screenshot explain")) {
            explainScreenshotNow();
            return;
        }

        // v4.2: media / torch / volume / lock / screenshot
        if (DeviceControl.handle(this, raw, replyCb)) {
            torchOn = DeviceControl.isTorchOn();
            return;
        }

        // v4.5: "setup ঠিক আছে কিনা বলো"
        if (SetupCheck.handle(this, raw, replyCb)) return;

        if (handleV2Command(raw, cmd)) return;

        // v4.5: app names need word-boundary mention + command
        // verb. "আমি ইউটিউবার হতে চাই" / portfolio talk stays in
        // chat; bare time/date/battery words are not commands.
        if (IntentGuard.isAppOpenCommand(raw, "youtube", "ইউটিউব")) {
            openApp("com.google.android.youtube", "https://www.youtube.com", "YouTube খুলছি...");
        } else if (IntentGuard.isAppOpenCommand(raw, "facebook", "ফেসবুক", "ফেইসবুক")) {
            openApp("com.facebook.katana", "https://www.facebook.com", "Facebook খুলছি...");
        } else if (IntentGuard.isAppOpenCommand(raw, "whatsapp", "হোয়াটসঅ্যাপ")) {
            openApp("com.whatsapp", "https://www.whatsapp.com", "WhatsApp খুলছি...");
        } else if (IntentGuard.isAppOpenCommand(raw, "gmail", "জিমেইল")
                || containsAny(cmd, "ইমেইল খোলো", "ইমেইল দেখাও")) {
            openApp("com.google.android.gm", "https://mail.google.com", "Gmail খুলছি...");
        } else if (IntentGuard.isAppOpenCommand(raw, "maps", "map", "ম্যাপ")) {
            openApp("com.google.android.apps.maps", "https://maps.google.com", "Google Maps খুলছি...");
        } else if (containsAny(cmd, "play store খোলো", "প্লে স্টোর খোলো",
                "open play store")) {
            openApp("com.android.vending", "https://play.google.com/store", "Play Store খুলছি...");
        } else if (containsAny(cmd, "ক্যামেরা খোলো", "camera খোলো",
                "open camera")) {
            startActivity(new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE));
            reply("ক্যামেরা খুলছি");
        } else if (containsAny(cmd, "settings খোলো", "সেটিংস খোলো",
                "সেটিং খোলো", "open settings")) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
            reply("Settings খুলছি");
        } else if (IntentGuard.torchCommand(raw) != 0) {
            toggleTorch(IntentGuard.torchCommand(raw) > 0);
        } else if (containsAny(cmd, "ব্যাটারি কত", "battery কত",
                "চার্জ কত", "ব্যাটারি দেখো")) {
            int level = batteryLevel();
            reply(level >= 0 ? "ব্যাটারিতে এখন " + level + "% চার্জ আছে।" : "ব্যাটারির তথ্য পেলাম না।");
        } else if (containsAny(cmd, "সময় কত", "কয়টা বাজে",
                "what time", "সময় বলো")) {
            reply("এখন সময় " + new SimpleDateFormat("hh:mm a", Locale.US).format(new Date()));
        } else if (containsAny(cmd, "তারিখ কত", "আজ কত তারিখ",
                "what date", "তারিখ বলো")) {
            reply("আজ " + new SimpleDateFormat("dd MMMM yyyy, EEEE", new Locale("bn", "BD")).format(new Date()));
        } else if (containsAny(cmd, "alarm দাও", "অ্যালার্ম দাও",
                "alarm খোলো", "অ্যালার্ম খোলো")) {
            Intent i = new Intent(AlarmClock.ACTION_SET_ALARM);
            i.putExtra(AlarmClock.EXTRA_SKIP_UI, false);
            startActivity(i);
            reply("অ্যালার্মের পেজ খুলছি — সময় বসিয়ে দাও।");
        } else if (cmd.startsWith("search ") || cmd.startsWith("খোঁজো ") || cmd.startsWith("খুঁজো ")) {
            String q = raw.substring(raw.indexOf(' ') + 1);
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))));
            reply("Google-এ খুঁজছি: " + q);
        } else if (containsAny(cmd, "খোলো", "খুলো", "open")
                && !VoiceSafety.hasNegation(raw) && !cmd.contains("?")) {
            String name = cmd.replace("খোলো", "").replace("খুলো", "").replace("open", "").trim();
            if (name.isEmpty() || !openAppByName(name)) {
                reply("'" + name + "' নামে কোনো অ্যাপ ফোনে পেলাম না।");
            }
        } else if (containsAny(cmd, "তোমার নাম", "your name")) {
            reply("আমার নাম NOVA — তোমার Personal AI।");
        } else if (containsAny(cmd, "হ্যালো", "হেলো", "hello", "আসসালামু") || cmd.equals("hi") || cmd.startsWith("hi ")) {
            reply("Hello! I'm NOVA. How can I help you today?");
        } else if (PowerCommands.handleComplex(this, raw, replyCb)) {
            // v4.4: multi-step speech -> big-task planner
        } else if (IntentFallback.tryHandle(this, raw,
                command -> routeCanonical(command, originVoice),
                () -> { voiceOrigin = originVoice; askAi(raw); })) {
            // v4.6: Gemini classification only; local router executes.
            setStatus("● বুঝছি... 🤔");
        } else {
            askAi(raw);
        }
    }


    private boolean routeCanonical(String command, boolean originVoice) {
        voiceOrigin = originVoice;
        handleUserMessage(command, false);
        return true;
    }
    private boolean hasAnyPending() {
        return AppControl.hasPending() || MessageAssistant.hasPending()
                || TwoStranger.hasPending() || PhoneControl.hasPending()
                || MusicControl.hasPending() || PowerCommands.hasPendingDelete()
                || VoiceNotes.hasPending() || CommandRoutines.hasPending()
                || BigTaskEngine.isWaitingConfirm() || BigTaskEngine.isWaitingAnswer();
    }
    private void startVoiceNote(boolean originVoice) {
        if (inAppRecognizer != null) {
            try { inAppRecognizer.cancel(); } catch (Exception ignored) { }
        }
        voiceOrigin = originVoice;
        if (originVoice) showPanel(listeningPanel);
        WakeWordService.setAppBusy(true);
        VoiceNotes.start(this, (state, message, note) -> {
            if (state == VoiceNotes.State.RECORDING) {
                setVoiceTranscript("🎙 Voice note রেকর্ড হচ্ছে...");
                setVoiceReply(message);
            } else {
                reply(message, originVoice);
                if (state == VoiceNotes.State.SAVED || state == VoiceNotes.State.ERROR) {
                    continueConversation();
                }
            }
        });
    }

    // ---------- v2 commands: memory / notes / tasks / reminders / tools ----------
    private String bnToEn(String t) {
        String bn = "০১২৩৪৫৬৭৮৯";
        StringBuilder sb = new StringBuilder();
        for (char c : t.toCharArray()) {
            int i = bn.indexOf(c);
            sb.append(i >= 0 ? (char) ('0' + i) : c);
        }
        return sb.toString();
    }

    private String stripCmd(String raw, String... prefixes) {
        String out = raw.trim();
        String low = out.toLowerCase(Locale.ROOT);
        for (String pre : prefixes) {
            int i = low.indexOf(pre);
            if (i >= 0) {
                out = out.substring(i + pre.length()).trim();
                low = out.toLowerCase(Locale.ROOT);
            }
        }
        return out.replaceFirst("^[:\\-–—]\\s*", "").trim();
    }

    private boolean handleV2Command(String raw, String cmd) {
        if (handleV33Command(raw, cmd)) return true;
        if (handleV32Command(raw, cmd)) return true;
        // --- Memory ---
        if (containsAny(cmd, "কি মনে আছে", "কী মনে আছে", "what do you remember", "মেমোরি দেখাও")) {
            java.util.List<String> mem = Store.memoryTexts(this);
            if (mem.isEmpty()) reply("এখনো কিছু মনে রাখিনি। বলো: মনে রাখো ...");
            else {
                StringBuilder sb = new StringBuilder("🧠 যা যা মনে রেখেছি:\n");
                for (int i = 0; i < mem.size(); i++) sb.append(i + 1).append(". ").append(mem.get(i)).append("\n");
                reply(sb.toString().trim());
            }
            return true;
        }
        if (containsAny(cmd, "মনে রাখো", "মনে রেখো", "remember")) {
            String fact = stripCmd(raw, "মনে রাখো", "মনে রেখো", "remember that", "remember");
            if (fact.isEmpty()) { reply("কী মনে রাখব? বলো: মনে রাখো ..."); return true; }
            Store.add(this, Store.MEMORIES, fact, 0);
            updateBriefing();
            reply("🧠 মনে রাখলাম: " + fact);
            return true;
        }
        if (containsAny(cmd, "ভুলে যাও", "forget")) {
            String what = stripCmd(raw, "ভুলে যাও", "forget");
            org.json.JSONArray arr = Store.list(this, Store.MEMORIES);
            boolean removed = false;
            for (int i = arr.length() - 1; i >= 0; i--) {
                org.json.JSONObject o = arr.optJSONObject(i);
                if (o != null && (what.isEmpty() || o.optString("text").contains(what))) {
                    Store.removeAt(this, Store.MEMORIES, i);
                    removed = true;
                    break;
                }
            }
            updateBriefing();
            reply(removed ? "ঠিক আছে, ভুলে গেলাম।" : "ওরকম কিছু মনে রাখিনি তো।");
            return true;
        }

        // --- Reminders (before notes/tasks: "মনে করিয়ে দিও") ---
        if (containsAny(cmd, "মনে করিয়ে দিও", "মনে করিয়ে দিও", "remind me", "reminder দাও", "রিমাইন্ডার")) {
            setReminderFromText(raw, cmd);
            return true;
        }
        if (containsAny(cmd, "reminder দেখাও", "রিমাইন্ডার দেখাও", "আমার reminder")) {
            openHub("reminders");
            reply("⏰ তোমার reminder গুলো দেখাচ্ছি।");
            return true;
        }

        // --- Notes ---
        if (containsAny(cmd, "নোট লেখো", "নোট করো", "note লেখো", "take a note", "write a note")) {
            String note = stripCmd(raw, "নোট লেখো", "নোট করো", "note লেখো", "take a note", "write a note");
            if (note.isEmpty()) { openHub("notes"); reply("📝 Notes খুলছি — লিখে ফেলো।"); return true; }
            Store.add(this, Store.NOTES, note, 0);
            reply("📝 নোট সেভ হলো: " + note);
            return true;
        }
        if (containsAny(cmd, "নোট দেখাও", "আমার নোট", "show notes", "my notes")) {
            openHub("notes");
            reply("📝 তোমার নোটগুলো দেখাচ্ছি।");
            return true;
        }

        // --- Tasks ---
        if (containsAny(cmd, "কাজ যোগ করো", "টাস্ক যোগ", "task যোগ", "add task", "কাজের লিস্টে")) {
            String task = stripCmd(raw, "কাজ যোগ করো", "টাস্ক যোগ করো", "task যোগ করো", "add task", "কাজের লিস্টে যোগ করো", "কাজের লিস্টে");
            if (task.isEmpty()) { openHub("tasks"); reply("✅ Tasks খুলছি।"); return true; }
            Store.add(this, Store.TASKS, task, 0);
            updateBriefing();
            reply("✅ কাজ যোগ হলো: " + task);
            return true;
        }
        if (containsAny(cmd, "কাজের লিস্ট", "আমার কাজ", "show tasks", "my tasks", "কি কি কাজ")) {
            int pending = Store.pendingTasks(this);
            openHub("tasks");
            reply(pending > 0 ? "✅ " + pending + "টা কাজ বাকি আছে — লিস্ট দেখাচ্ছি।"
                    : "✅ কোনো কাজ বাকি নেই। লিস্ট দেখাচ্ছি।");
            return true;
        }

        // --- Daily briefing ---
        if (containsAny(cmd, "ব্রিফিং", "briefing")) {
            reply(briefingText());
            return true;
        }

        // --- Vision ---
        if (containsAny(cmd, "ছবি দেখো", "ছবি দেখ", "vision", "what is in this photo")) {
            startVision();
            return true;
        }

        // --- Translate (Gemini) ---
        if (containsAny(cmd, "অনুবাদ করো", "অনুবাদ", "translate")) {
            String text = stripCmd(raw, "অনুবাদ করো", "অনুবাদ", "translate");
            if (text.isEmpty()) { reply("কী অনুবাদ করব? বলো: অনুবাদ করো ..."); return true; }
            askAi("Translate this text. If it is Bengali, translate to English; "
                    + "if English, translate to Bengali. Give only the translation, "
                    + "then one short line of meaning if helpful:\n" + text);
            return true;
        }

        // --- Search and answer (Gemini, no extra key) ---
        if (containsAny(cmd, "খুঁজে উত্তর", "খুজে উত্তর", "search and answer", "জেনে বলো")) {
            String q = stripCmd(raw, "খুঁজে উত্তর দাও", "খুজে উত্তর দাও", "search and answer", "জেনে বলো");
            askAi("Answer this question with the best information you know. "
                    + "If the answer may have changed recently, say so honestly and "
                    + "suggest checking Google search. Question: " + q);
            return true;
        }

        // --- Calculator ---
        if (containsAny(cmd, "হিসাব", "calculate", "কত হয়", "কত হয়")) {
            String expr = bnToEn(raw).replaceAll("[^0-9+\\-*/().%×÷ ]", " ").trim();
            try {
                double v = Calc.eval(expr);
                reply("🧮 " + expr.replaceAll("\\s+", " ") + " = " + Calc.pretty(v));
            } catch (Exception e) {
                openHub("tools");
                reply("🧮 Calculator খুলছি — হিসাবটা বসাও।");
            }
            return true;
        }
        String bare = bnToEn(raw.trim());
        if (bare.matches("[0-9][0-9+\\-*/().%×÷ ]*[+\\-*/×÷][0-9+\\-*/().%×÷ ]*")) {
            try {
                reply("🧮 " + bare + " = " + Calc.pretty(Calc.eval(bare)));
                return true;
            } catch (Exception ignored) { }
        }

        // --- Timer / stopwatch ---
        if (containsAny(cmd, "টাইমার", "timer")) {
            int mins = extractNumber(cmd);
            if (mins > 0 && mins <= 10080) {
                try {
                    Intent i = new Intent(AlarmClock.ACTION_SET_TIMER);
                    i.putExtra(AlarmClock.EXTRA_LENGTH, mins * 60);
                    i.putExtra(AlarmClock.EXTRA_MESSAGE, "NOVA Timer");
                    i.putExtra(AlarmClock.EXTRA_SKIP_UI, false);
                    startActivity(i);
                    reply("⏲ " + mins + " মিনিটের টাইমার চালু করছি।");
                } catch (Exception e) {
                    openHub("tools");
                    reply("⏲ Tools খুলছি — টাইমার বসাও।");
                }
            } else {
                openHub("tools");
                reply("⏲ Tools খুলছি — কত মিনিটের টাইমার বসাও।");
            }
            return true;
        }
        if (containsAny(cmd, "স্টপওয়াচ", "stopwatch")) {
            openHub("tools");
            reply("⏱ Stopwatch Tools-এ আছে — খুলছি।");
            return true;
        }

        // --- Call / SMS / Email ---
        if (containsAny(cmd, "কল করো", "ফোন করো", "call ")) {
            String num = extractPhone(raw);
            Intent i = new Intent(Intent.ACTION_DIAL);
            if (!num.isEmpty()) i.setData(Uri.parse("tel:" + num));
            startActivity(i);
            reply(num.isEmpty() ? "📞 ডায়ালার খুলছি।" : "📞 " + num + " নম্বরে কল করার জন্য ডায়ালার খুলছি — কল বাটনে চাপ দাও।");
            return true;
        }
        if (containsAny(cmd, "sms", "মেসেজ পাঠাও", "message পাঠাও")) {
            String num = extractPhone(raw);
            String body = "";
            int li = raw.indexOf("লিখে");
            if (li >= 0) body = raw.substring(li + 4).trim();
            Intent i = new Intent(Intent.ACTION_SENDTO,
                    Uri.parse("smsto:" + num));
            if (!body.isEmpty()) i.putExtra("sms_body", body);
            try { startActivity(i); reply("💬 SMS লেখার পেজ খুলছি।"); }
            catch (Exception e) { reply("SMS অ্যাপ খুলতে পারলাম না।"); }
            return true;
        }
        if (containsAny(cmd, "ইমেইল পাঠাও", "email পাঠাও", "send email", "mail করো")) {
            Matcher m = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}").matcher(raw);
            String addr = m.find() ? m.group() : "";
            Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + addr));
            try { startActivity(i); reply("✉️ ইমেইল লেখার পেজ খুলছি।"); }
            catch (Exception e) { reply("ইমেইল অ্যাপ খুলতে পারলাম না।"); }
            return true;
        }

        // --- Navigation ---
        if (containsAny(cmd, "নেভিগেশন", "রাস্তা দেখাও", "directions to", "navigate")) {
            String place = stripCmd(raw, "নেভিগেশন", "রাস্তা দেখাও", "directions to", "navigate to", "navigate");
            if (place.isEmpty()) place = "Dhaka";
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("google.navigation:q=" + Uri.encode(place))));
            } catch (Exception e) {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("geo:0,0?q=" + Uri.encode(place))));
            }
            reply("📍 " + place + " যাওয়ার রাস্তা দেখাচ্ছি।");
            return true;
        }

        // --- Music ---
        if (containsAny(cmd, "গান চালাও", "গান বাজাও", "play music", "music চালাও")) {
            try {
                Intent i = new Intent(MediaStore.INTENT_ACTION_MUSIC_PLAYER);
                startActivity(i);
                reply("🎵 গানের অ্যাপ খুলছি।");
            } catch (Exception e) {
                if (!openAppByName("music")) reply("গানের অ্যাপ পেলাম না।");
            }
            return true;
        }

        // --- Volume / brightness / wifi / bluetooth ---
        if (containsAny(cmd, "ভলিউম বাড়াও", "volume বাড়াও", "volume up", "সাউন্ড বাড়াও")) {
            adjustVolume(true);
            return true;
        }
        if (containsAny(cmd, "ভলিউম কমাও", "volume কমাও", "volume down", "সাউন্ড কমাও")) {
            adjustVolume(false);
            return true;
        }
        if (containsAny(cmd, "ব্রাইটনেস বাড়াও", "brightness বাড়াও", "brightness up")) {
            adjustBrightness(0.2f);
            return true;
        }
        if (containsAny(cmd, "ব্রাইটনেস কমাও", "brightness কমাও", "brightness down")) {
            adjustBrightness(-0.2f);
            return true;
        }
        if (containsAny(cmd, "wifi", "ওয়াইফাই", "ওয়াইফাই")) {
            startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
            reply("📶 Wi-Fi Settings খুলছি।");
            return true;
        }
        if (containsAny(cmd, "bluetooth", "ব্লুটুথ")) {
            startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
            reply("🔵 Bluetooth Settings খুলছি।");
            return true;
        }

        return false;
    }

    private int extractNumber(String cmd) {
        Matcher m = Pattern.compile("\\d{1,6}").matcher(bnToEn(cmd));
        if (!m.find()) return -1;
        try { return Integer.parseInt(m.group()); } catch (Exception e) { return -1; }
    }

    private String extractPhone(String raw) {
        Matcher m = Pattern.compile("\\+?[0-9][0-9\\- ]{4,}[0-9]").matcher(bnToEn(raw));
        return m.find() ? m.group().replaceAll("[\\- ]", "") : "";
    }

    private void adjustVolume(boolean up) {
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    up ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI);
            reply(up ? "🔊 ভলিউম বাড়িয়ে দিলাম।" : "🔉 ভলিউম কমিয়ে দিলাম।");
        } catch (Exception e) {
            reply("ভলিউম বদলাতে পারলাম না।");
        }
    }

    private void adjustBrightness(float delta) {
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            float cur = lp.screenBrightness < 0 ? 0.5f : lp.screenBrightness;
            lp.screenBrightness = Math.max(0.05f, Math.min(1f, cur + delta));
            getWindow().setAttributes(lp);
            reply(delta > 0 ? "☀️ এই অ্যাপের ব্রাইটনেস বাড়িয়ে দিলাম।"
                    : "🌙 এই অ্যাপের ব্রাইটনেস কমিয়ে দিলাম।");
        } catch (Exception e) {
            reply("ব্রাইটনেস বদলাতে পারলাম না।");
        }
    }

    // Reminder time parsing: "১০ মিনিট পরে", "2 ঘণ্টা পরে", "in 5 minutes",
    // "সকাল ৯টা", "রাত ১০:৩০", "9 am", "কালকে সকাল ৯টা". Default: +1 hour.
    private void setReminderFromText(String raw, String cmd) {
        String text = stripCmd(raw, "মনে করিয়ে দিও", "মনে করিয়ে দিও", "remind me to",
                "remind me", "reminder দাও", "রিমাইন্ডার দাও", "রিমাইন্ডার");
        String en = bnToEn(cmd);
        long when = -1;
        Matcher rel = Pattern.compile("(\\d{1,7})\\s*(মিনিট|minute|min|ঘণ্টা|ঘন্টা|hour|সেকেন্ড|second)").matcher(en);
        if (rel.find()) {
            long nLong = Long.parseLong(rel.group(1));
            if (nLong <= 0 || nLong > 525600) { reply("Reminder-এর সময়টা ঠিক বুঝলাম না। যেমন বলো: ১০ মিনিট পরে মনে করিয়ে দিও"); return; }
            int n = (int) nLong;
            String unit = rel.group(2);
            long mult = unit.contains("ঘ") || unit.contains("hour") ? 3600000L
                    : unit.contains("সেকেন্ড") || unit.contains("second") ? 1000L : 60000L;
            when = System.currentTimeMillis() + n * mult;
        } else {
            Matcher clock = Pattern.compile("(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm)?").matcher(en);
            // Skip numbers that are part of other words: require টা/:/am/pm or day-part word nearby
            boolean hasClockHint = en.contains("টা") || en.contains("am") || en.contains("pm")
                    || en.contains(":") || containsAny(en, "সকাল", "দুপুর", "বিকেল", "সন্ধ্যা", "রাত");
            if (hasClockHint && clock.find()) {
                int hh = Integer.parseInt(clock.group(1));
                int mm = clock.group(2) != null ? Integer.parseInt(clock.group(2)) : 0;
                String ap = clock.group(3);
                if ("pm".equals(ap) && hh < 12) hh += 12;
                if ("am".equals(ap) && hh == 12) hh = 0;
                if (ap == null) {
                    if (containsAny(en, "দুপুর", "বিকেল", "সন্ধ্যা", "রাত") && hh < 12) hh += 12;
                    if (en.contains("রাত") && hh == 24) hh = 0;
                }
                Calendar cal = Calendar.getInstance();
                cal.set(Calendar.HOUR_OF_DAY, hh % 24);
                cal.set(Calendar.MINUTE, Math.max(0, Math.min(59, mm)));
                cal.set(Calendar.SECOND, 0);
                if (containsAny(en, "কালকে", "আগামীকাল", "tomorrow")
                        || cal.getTimeInMillis() <= System.currentTimeMillis()) {
                    cal.add(Calendar.DAY_OF_MONTH, 1);
                }
                when = cal.getTimeInMillis();
            }
        }
        if (when < 0) when = System.currentTimeMillis() + 3600000L;
        text = text.replaceAll("([0-9]+|[০-৯]+)\\s*(মিনিট|ঘণ্টা|ঘন্টা|সেকেন্ড)\\s*পরে", "")
                   .replaceAll("(সকাল|দুপুর|বিকেল|সন্ধ্যা|রাত)\\s*([0-9]+|[০-৯]+)([:.][0-9০-৯]+)?\\s*টা(য়|য়)?", "")
                   .replaceAll("কালকে|আগামীকাল", "")
                   .trim();
        if (text.isEmpty()) text = "Reminder";
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 9);
        }
        org.json.JSONObject item = Store.add(this, Store.REMINDERS, text, when);
        Reminders.schedule(this, item.optLong("id"), text, when);
        updateBriefing();
        reply("⏰ ঠিক আছে! " + new SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(new Date(when))
                + " সময় মনে করিয়ে দেব: " + text);
    }

    // ---------- v2: Camera Vision ----------
    private void startVision() {
        imageMode = "vision";
        new AlertDialog.Builder(this, R.style.NovaDialog)
                .setTitle("👁 ছবি দেখো")
                .setItems(new String[]{"📷 ক্যামেরা দিয়ে ছবি তোলো", "🖼 গ্যালারি থেকে ছবি বাছো"}, (d, which) -> {
                    if (which == 0) takePhoto();
                    else pickPhoto();
                })
                .setOnCancelListener(d -> continueConversation())
                .show();
    }

    private void takePhoto() {
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, "nova_" + System.currentTimeMillis() + ".jpg");
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            pendingPhotoUri = getContentResolver().insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            if (pendingPhotoUri != null) {
                i.putExtra(MediaStore.EXTRA_OUTPUT, pendingPhotoUri);
                i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    for (android.content.pm.ResolveInfo ri : getPackageManager()
                            .queryIntentActivities(i, PackageManager.MATCH_DEFAULT_ONLY)) {
                        grantUriPermission(ri.activityInfo.packageName, pendingPhotoUri,
                                Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    }
                } catch (Exception ignored) { }
            }
            startActivityForResult(i, CAMERA_REQUEST);
        } catch (Exception e) {
            try {
                pendingPhotoUri = null;
                startActivityForResult(new Intent(MediaStore.ACTION_IMAGE_CAPTURE), CAMERA_REQUEST);
            } catch (Exception e2) {
                reply("ক্যামেরা খুলতে পারলাম না।");
            }
        }
    }

    private void pickPhoto() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        try {
            startActivityForResult(Intent.createChooser(i, "ছবি বাছো"), PICK_REQUEST);
        } catch (Exception e) {
            reply("গ্যালারি খুলতে পারলাম না।");
        }
    }

    private void startQr() {
        imageMode = "qr";
        new AlertDialog.Builder(this, R.style.NovaDialog)
                .setTitle("📷 QR Scan")
                .setMessage("QR code-এর ছবি তোলো বা গ্যালারি থেকে বাছো — NOVA পড়ে link/লেখা বের করে দেবে। (Photo-based scan, live camera scan না।)")
                .setItems(new String[]{"📷 ক্যামেরা দিয়ে ছবি তোলো", "🖼 গ্যালারি থেকে ছবি বাছো"}, (d, which) -> {
                    if (which == 0) takePhoto(); else pickPhoto();
                })
                .setOnCancelListener(d -> continueConversation())
                .show();
    }

    private void startScreenshot() {
        imageMode = "screenshot";
        new AlertDialog.Builder(this, R.style.NovaDialog)
                .setTitle("🖼 Screenshot বোঝা")
                .setMessage("Screenshot বাছো — লেখা পড়ে বাংলায় বুঝিয়ে দেব। অন্য অ্যাপ থেকে screenshot Share করলেও হবে।")
                .setItems(new String[]{"🖼 গ্যালারি থেকে screenshot বাছো"}, (d, which) -> pickPhoto())
                .setOnCancelListener(d -> continueConversation())
                .show();
    }

    /**
     * v4.2: "screenshot বুঝিয়ে বলো" — NOVA takes the screenshot
     * herself (Accessibility), reads the newest gallery image and
     * explains it. Falls back to the picker when that is not
     * possible (no অ্যাপ কন্ট্রোল / old Android / protected screen).
     */
    private void explainScreenshotNow() {
        NovaAccessibilityService svc = NovaAccessibilityService.get();
        if (android.os.Build.VERSION.SDK_INT < 28 || svc == null
                || !NovaAccessibilityService.isEnabled(this)) {
            notice("নিজে screenshot নিতে অ্যাপ কন্ট্রোল চালু লাগবে "
                    + "(Menu → অ্যাপ কন্ট্রোল)। আপাতত screenshot-টা "
                    + "বেছে দাও, বুঝিয়ে বলছি।", false);
            startScreenshot();
            return;
        }
        if (svc.isBankingApp() || svc.screenHasPassword()) {
            reply("এটা ব্যাংক/টাকার বা password-এর স্ক্রিন — এখানে screenshot নেব না, "
                    + "পড়বও না।");
            return;
        }
        String perm = android.os.Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_IMAGES
                : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{perm}, 402);
            reply("Screenshot পড়তে ছবির permission Allow করো, "
                    + "তারপর আবার বলো: screenshot বুঝিয়ে বলো");
            return;
        }
        screenshotStartedAt = System.currentTimeMillis();
        boolean ok = svc.performGlobalAction(9);
        if (!ok) {
            notice("Screenshot নিতে পারলাম না — স্ক্রিনটা হয়তো "
                    + "সুরক্ষিত। screenshot বেছে দাও, বুঝিয়ে বলছি।", false);
            startScreenshot();
            return;
        }
        NovaAccessibilityService.log(this, "Screenshot নিয়ে বুঝিয়ে বলছি");
        reply("📸 Screenshot নিলাম, দেখে বুঝিয়ে বলছি...");
        chatScroll.postDelayed(() -> {
            Bitmap bmp = latestScreenshotBitmap();
            if (bmp == null) {
                notice("Screenshot-টা gallery-তে পেলাম না। "
                        + "বেছে দাও, বুঝিয়ে বলছি।", false);
                startScreenshot();
                return;
            }
            imageMode = "screenshot";
            analyzePhoto(bmp);
        }, 2200);
    }

    /** Newest gallery image if it was added in the last 2 minutes. */
    private Bitmap latestScreenshotBitmap() {
        android.database.Cursor c = null;
        try {
            c = getContentResolver().query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.Images.Media._ID,
                            MediaStore.Images.Media.DATE_ADDED},
                    null, null,
                    MediaStore.Images.Media.DATE_ADDED + " DESC");
            if (c == null || !c.moveToFirst()) return null;
            long added = c.getLong(1);
            long nowSec = System.currentTimeMillis() / 1000;
            if (added * 1000L < screenshotStartedAt - 5000 || nowSec - added > 120) return null;
            Uri uri = Uri.withAppendedPath(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    String.valueOf(c.getLong(0)));
            return decodeSampled(uri, 1600);
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.close();
        }
    }

    private Bitmap decodeSampled(Uri uri, int maxDim) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            InputStream in = getContentResolver().openInputStream(uri);
            BitmapFactory.decodeStream(in, null, bounds);
            if (in != null) in.close();
            int sample = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight) / sample > maxDim) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            in = getContentResolver().openInputStream(uri);
            Bitmap bmp = BitmapFactory.decodeStream(in, null, opts);
            if (in != null) in.close();
            return bmp;
        } catch (Exception e) { return null; }
    }

    private void analyzePhoto(Bitmap bmp) {
        if ("qr".equals(imageMode)) {
            imageMode = "vision";
            analyzeBitmap(bmp,
                    "You are NOVA. This photo may contain a QR code. Read the QR code content exactly. "
                            + "Reply in Bengali in this format: first line 'QR: <exact content>' if found, "
                            + "then one short line saying what it is (link / text / payment / wifi). "
                            + "If no QR code is visible, reply only: QR পাইনি — আরেকটু কাছ থেকে পরিষ্কার ছবি দাও।",
                    "📷 QR code-এর ছবি পাঠিয়েছি — পড়ো তো");
            return;
        }
        if ("screenshot".equals(imageMode)) {
            imageMode = "vision";
            analyzeBitmap(bmp,
                    "You are NOVA. This is a screenshot. First extract ALL readable text exactly under heading 'লেখা:', "
                            + "then explain in simple Bengali under heading 'মানে:' what it says and anything the user should do. Keep it clear.",
                    "🖼 Screenshot পাঠিয়েছি — লেখা পড়ে বুঝিয়ে দাও");
            return;
        }
        analyzeBitmap(bmp,
                "You are NOVA, a personal AI. Describe this photo in Bengali: "
                        + "what is in it, any text you can read, and anything useful. "
                        + "Keep it short enough to speak aloud.",
                "📷 ছবি পাঠিয়েছি — দেখো তো এটা কী?");
    }

    private void analyzeBitmap(Bitmap bmp, String prompt, String userBubble) {
        final boolean originVoice = voiceOrigin;
        if (bmp == null) { reply("ছবিটা পড়তে পারলাম না।", originVoice); return; }
        showPanel(originVoice ? listeningPanel : chatPanel);
        notice(userBubble, true, originVoice);
        final String geminiKey = pref(SettingsActivity.KEY_GEMINI);
        if (geminiKey.isEmpty()) {
            reply("ছবি দেখতে Gemini API key লাগবে — ⚙ Settings-এ বসাও।", originVoice);
            return;
        }
        // Scale down to max 1024px and JPEG-encode for the API.
        int max = 1024;
        Bitmap scaled = bmp;
        if (bmp.getWidth() > max || bmp.getHeight() > max) {
            float ratio = Math.min((float) max / bmp.getWidth(), (float) max / bmp.getHeight());
            scaled = Bitmap.createScaledBitmap(bmp,
                    Math.max(1, (int) (bmp.getWidth() * ratio)),
                    Math.max(1, (int) (bmp.getHeight() * ratio)), true);
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos);
        final String b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
        final String model = getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE)
                .getString(SettingsActivity.KEY_MODEL, SettingsActivity.DEFAULT_MODEL);
        setStatus("● ছবি দেখছি... 👁");
        new Thread(() -> {
            try {
                String answer = GeminiClient.askWithImage(this, geminiKey, model, prompt, b64);
                runOnUiThread(() -> { reply(answer, originVoice); maybeQrAction(answer); });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    notice("দুঃখিত, ছবিটা বুঝতে পারিনি। " + e.getMessage(), false, originVoice);
                    setStatus("● Online");
                    continueConversation(); // v4.2: mic reopens after error
                });
            }
        }).start();
    }

    private boolean containsAny(String text, String... words) {
        for (String w : words) if (text.contains(w)) return true;
        return false;
    }

    // ---------- Phone actions ----------
    private void openApp(String pkg, String webFallback, String say) {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) startActivity(i);
            else startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(webFallback)));
            reply(say);
        } catch (Exception e) {
            reply("দুঃখিত, অ্যাপটা খুলতে পারলাম না।");
        }
    }

    private boolean openAppByName(String name) {
        try {
            PackageManager pm = getPackageManager();
            List<ApplicationInfo> apps = pm.getInstalledApplications(PackageManager.GET_META_DATA);
            for (ApplicationInfo app : apps) {
                String label = pm.getApplicationLabel(app).toString().toLowerCase(Locale.ROOT);
                if (label.contains(name) || name.contains(label)) {
                    Intent i = pm.getLaunchIntentForPackage(app.packageName);
                    if (i != null) {
                        startActivity(i);
                        reply("Opening " + pm.getApplicationLabel(app) + "...");
                        return true;
                    }
                }
            }
        } catch (Exception ignored) { }
        return false;
    }

    private void toggleTorch(boolean on) {
        try {
            CameraManager cm = (CameraManager) getSystemService(CAMERA_SERVICE);
            cm.setTorchMode(cm.getCameraIdList()[0], on);
            torchOn = on;
            reply(on ? "টর্চ জ্বালিয়ে দিলাম" : "টর্চ বন্ধ করে দিলাম");
        } catch (Exception e) {
            reply("এই ফোনে টর্চ চালাতে পারলাম না।");
        }
    }

    // ---------- Voice input ----------
    private void startVoiceInput() {
        voiceOrigin = true;
        voiceSession = true;
        voiceActive = true;
        WakeWordService.setAppBusy(true);
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showPanel(listeningPanel);
            TextView lt = findViewById(R.id.listenText);
            if (lt != null) lt.setText("Mic permission Allow করো — "
                    + "না হলে আমি শুনতে পারব না");
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        showPanel(listeningPanel);
        TextView listenText = findViewById(R.id.listenText);
        if (listenText != null) listenText.setText("শুনছি... থামাতে বলো 'থামো'");
        listenInApp();
    }

    /**
     * v3.6: speech recognition INSIDE NOVA (SpeechRecognizer), never the
     * external RecognizerIntent activity — that handed voice over to the
     * Google app, which could jump to Play Store for updates/data.
     * Play Store will never open from voice again.
     */
    private void listenInApp() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            voiceActive = false;
            voiceTyping = false;
            if (!resumed) WakeWordService.setAppBusy(false);
            showPanel(homePanel);
            Toast.makeText(this, "এই ফোনে voice input নেই — Play Store খুলবে না। "
                    + "ফোনের Google app থাকলে voice কাজ করবে।", Toast.LENGTH_LONG).show();
            return;
        }
        if (inAppRecognizer != null) inAppRecognizer.destroy();
        inAppRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
        inAppRecognizer.setRecognitionListener(new RecognitionListener() {
            public void onReadyForSpeech(Bundle p) { }
            public void onBeginningOfSpeech() { }
            public void onRmsChanged(float r) { }
            public void onBufferReceived(byte[] b) { }
            public void onEndOfSpeech() { }
            public void onError(int error) {
                if (voiceTyping) {
                    voiceActive = false;
                    voiceTyping = false;
                    if (!resumed) WakeWordService.setAppBusy(false);
                    showPanel(homePanel);
                    Toast.makeText(MainActivity.this,
                            "শুনতে পাইনি, আবার mic চাপ দাও 🎙",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                // v3.8: silence/error never ends the session — restart
                // quietly and keep listening until Md says stop.
                if (voiceSession && resumed
                        && error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    listenErrorRounds++;
                    TextView lt = findViewById(R.id.listenText);
                    if (lt != null) lt.setText("শুনছি... থামাতে বলো 'থামো'");
                    long delay = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                            ? 1500 : Math.min(8000L, 400L << Math.min(4, listenErrorRounds));
                    chatScroll.postDelayed(() -> {
                        if (voiceSession && resumed) listenInApp();
                    }, delay);
                    return;
                }
                voiceActive = false;
                voiceSession = false;
                if (!resumed) WakeWordService.setAppBusy(false);
                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    // v4.2: say it plainly instead of silent death.
                    reply("Mic permission বন্ধ আছে, তাই শুনতে পারছি না। "
                            + "ফোনের Settings → Apps → NOVA AI → "
                            + "Permissions → Microphone → Allow করো, "
                            + "তারপর mic-এ চাপ দাও।");
                } else {
                    showPanel(homePanel);
                }
            }
            public void onResults(Bundle results) {
                voiceActive = false;
                listenErrorRounds = 0;
                ArrayList<String> heard = results.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION);
                if (heard != null && !heard.isEmpty()) {
                    if (voiceTyping) {
                        showPanel(chatPanel);
                        voiceTyping = false;
                        String existing = chatInput.getText().toString().trim();
                        chatInput.setText(existing.isEmpty() ? heard.get(0)
                                : existing + " " + heard.get(0));
                        chatInput.setSelection(chatInput.getText().length());
                        Toast.makeText(MainActivity.this,
                                "লেখা বসেছে — Send চাপ দাও বা বদলাও",
                                Toast.LENGTH_SHORT).show();
                    } else {
                        // v4.5: spoken words are NOT messenger messages.
                        handleVoiceMessage(heard.get(0));
                    }
                } else if (!voiceTyping && voiceSession && resumed) {
                    // Heard nothing: keep listening (v3.8).
                    chatScroll.postDelayed(() -> {
                        if (voiceSession && resumed) listenInApp();
                    }, 400);
                } else {
                    voiceTyping = false;
                    showPanel(homePanel);
                }
            }
            public void onPartialResults(Bundle p) {
                ArrayList<String> partial = p.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION);
                TextView listenText = findViewById(R.id.listenText);
                if (listenText != null && partial != null && !partial.isEmpty()) {
                    listenText.setText(partial.get(0));
                }
            }
            public void onEvent(int t, Bundle p) { }
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        try {
            inAppRecognizer.startListening(i);
        } catch (Exception e) {
            if (!voiceTyping && voiceSession && resumed) {
                chatScroll.postDelayed(() -> {
                    if (voiceSession && resumed) listenInApp();
                }, 900);
                return;
            }
            voiceActive = false;
            voiceTyping = false;
            showPanel(homePanel);
            Toast.makeText(this, "Voice চালু করা গেল না", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_REQUEST && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            readPickedFile(data.getData());
        }
        if (requestCode == CAMERA_REQUEST && resultCode == RESULT_OK) {
            Bitmap bmp = null;
            try {
                if (pendingPhotoUri != null) {
                    bmp = decodeSampled(pendingPhotoUri, 1600);
                }
            } catch (Exception ignored) { }
            if (bmp == null && data != null && data.getExtras() != null) {
                bmp = (Bitmap) data.getExtras().get("data");
            }
            analyzePhoto(bmp);
        }
        if (requestCode == PICK_REQUEST && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Bitmap bmp = null;
            try {
                bmp = decodeSampled(data.getData(), 1600);
            } catch (Exception ignored) { }
            analyzePhoto(bmp);
        }
        // v4.2: backing out of camera/gallery/file reopens the mic.
        if ((requestCode == CAMERA_REQUEST || requestCode == PICK_REQUEST
                || requestCode == FILE_REQUEST)
                && resultCode != RESULT_OK) {
            if (requestCode == CAMERA_REQUEST && pendingPhotoUri != null) {
                try { getContentResolver().delete(pendingPhotoUri, null, null); } catch (Exception ignored) { }
                pendingPhotoUri = null;
            }
            continueConversation();
        }
    }

    // ---------- v3.2: external intents (widget / shortcuts / bubble / share / routine) ----------
    private void handleExternalIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getStringExtra("nova_action");
        if (action != null) {
            intent.removeExtra("nova_action");
            // v4.5: only voice/msgreply are voice-originated; every
            // tapped/typed external action is messenger-side.
            if (!action.equals("voice") && !action.equals("msgreply")) {
                voiceOrigin = false;
            }
            if (action.equals("voice")) {
                showPanel(listeningPanel);
                chatScroll.postDelayed(() -> startVoiceInput(), 500);
                return;
            } else if (action.equals("chat")) {
                showPanel(chatPanel);
                chatInput.requestFocus();
                return;
            } else if (action.equals("vision")) {
                showPanel(chatPanel);
                chatScroll.postDelayed(() -> startVision(), 400);
                return;
            } else if (action.equals("qr")) {
                showPanel(chatPanel);
                chatScroll.postDelayed(() -> startQr(), 400);
                return;
            } else if (action.equals("screenshot")) {
                showPanel(chatPanel);
                chatScroll.postDelayed(() -> startScreenshot(), 400);
                return;
            } else if (action.equals("menu")) {
                openFeatures("menu");
                return;
            } else if (action.equals("messages")) {
                openFeatures("messages");
                return;
            } else if (action.equals("msgreply")) {
                voiceOrigin = true;
                showPanel(listeningPanel);
                org.json.JSONObject lastMsg =
                        MessageAssistant.lastMessage(this);
                if (lastMsg != null) {
                    MessageAssistant.beginReply(this,
                            lastMsg.optLong("id"));
                    reply(lastMsg.optString("appLabel") + "-এ "
                            + lastMsg.optString("sender") + ": "
                            + lastMsg.optString("text")
                            + "\nকী উত্তর লিখব? মুখে বলো।");
                    chatScroll.postDelayed(() -> startVoiceInput(), 900);
                } else {
                    reply("উত্তর দেওয়ার মতো মেসেজ নেই।");
                }
                return;
            } else if (action.equals("voicecall")) {
                openVoiceCall();
                return;
            } else if (action.equals("screen")) {
                explainScreen();
                return;
            } else if (action.equals("personality")) {
                openFeatures("personality");
                return;
            } else if (action.equals("briefing")) {
                showPanel(chatPanel);
                reply(briefingText());
                return;
            } else if (action.equals("remember")) {
                showPanel(chatPanel);
                reply("বলো, কী মনে রাখব? যেমন: মনে রাখো আমার চ্যানেলের নাম Vynora");
                return;
            } else if (action.equals("weather")) {
                showPanel(chatPanel);
                handleUserMessage("আবহাওয়া কেমন");
                return;
            } else if (action.equals("imagegen")) {
                showPanel(chatPanel);
                reply("🎨 কীসের ছবি বানাব? বলো যেমন: ছবি বানাও লাল গ্রহের উপর রোবট");
                return;
            } else if (action.equals("file")) {
                showPanel(chatPanel);
                chatScroll.postDelayed(() -> pickFile(), 400);
                return;
            } else if (action.equals("message")) {
                String msg = intent.getStringExtra("nova_message");
                intent.removeExtra("nova_message");
                showPanel(chatPanel);
                if (msg != null && !msg.trim().isEmpty()) {
                    final String m = msg.trim();
                    chatScroll.postDelayed(() -> handleUserMessage(m), 300);
                } else {
                    chatInput.requestFocus();
                }
                return;
            }
        }
        String routineText = intent.getStringExtra("routine_text");
        if (routineText != null && !routineText.isEmpty()) {
            intent.removeExtra("routine_text");
            voiceOrigin = false;
            showPanel(chatPanel);
            reply(routineText, false);
            return;
        }
        // Share to NOVA via ShareActivity (fresh internal extras only)
        String sharedText = intent.getStringExtra("shared_text");
        Uri stream = intent.getParcelableExtra("shared_image");
        if (sharedText != null || stream != null) {
            String subject = null;
            intent.removeExtra("shared_text");
            intent.removeExtra("shared_image");
            showPanel(chatPanel);
            if (stream != null) {
                Bitmap bmp = null;
                try {
                    bmp = decodeSampled(stream, 1600);
                } catch (Exception ignored) { }
                String prompt = "You are NOVA, a personal AI. The user shared this image"
                        + (sharedText != null && !sharedText.isEmpty()
                                ? " with this text: " + sharedText : "")
                        + ". Describe it in Bengali, read any text in it, and say "
                        + "anything useful. Keep it short enough to speak aloud.";
                analyzeBitmap(bmp, prompt, "📤 অন্য অ্যাপ থেকে ছবি পাঠিয়েছি — দেখো তো");
                return;
            }
            if (sharedText != null && !sharedText.trim().isEmpty()) {
                String shown = sharedText.trim();
                if (shown.length() > 600) shown = shown.substring(0, 600) + "…";
                voiceOrigin = false; // shared text = messenger
                addBubble("📤 শেয়ার করেছি:\n" + shown, true);
                String full = (subject != null && !subject.isEmpty() ? subject + "\n" : "")
                        + sharedText.trim();
                askAi("The user shared this text with you from another app. "
                        + "Explain/summarise it in Bengali in short, and if it is a "
                        + "question or link, say what it is about:\n" + full);
            }
        }
    }

    private void maybeQrAction(String answer) {
        if (answer == null || !answer.contains("QR:")) return;
        String content = "";
        for (String line : answer.split("\n")) {
            String t = line.trim();
            if (t.startsWith("QR:")) { content = t.substring(3).trim(); break; }
        }
        if (content.isEmpty()) return;
        final String c = content;
        boolean isLink = c.startsWith("http://") || c.startsWith("https://");
        AlertDialog.Builder b = new AlertDialog.Builder(this, R.style.NovaDialog)
                .setTitle("📷 QR পড়া হয়েছে")
                .setMessage(c)
                .setPositiveButton("📋 Copy", (d, w) -> {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager)
                            getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(
                            android.content.ClipData.newPlainText("QR", c));
                    Toast.makeText(this, "Copy হলো ✓", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("বন্ধ", null);
        if (isLink) {
            b.setNeutralButton("🔗 Link খোলো", (d, w) -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(c))); }
                catch (Exception e) { reply("Link খুলতে পারলাম না।"); }
            });
        }
        b.show();
    }

    // ---------- v3.3 commands: 8 useful features + Menu ----------
    // ---------- v3.4: voice call / personality / screen help ----------
    private void openVoiceCall() {
        WakeWordService.setAppBusy(true);
        startActivity(new Intent(this, VoiceConversationActivity.class));
    }

    private void explainScreen() {
        // Honest Android limit: no silent screen capture. User takes a
        // screenshot, then picks/shares it and NOVA explains it.
        showPanel(chatPanel);
        new AlertDialog.Builder(this, R.style.NovaDialog)
                .setTitle("🖼 এই স্ক্রিন বোঝাও")
                .setMessage("Android চুপিচুপি স্ক্রিনের ছবি তুলতে দেয় না। "
                        + "যে স্ক্রিনটা বোঝাতে চাও সেটার screenshot নাও "
                        + "(Power + Volume Down), তারপর এখানে বেছে দাও — "
                        + "NOVA লেখা পড়ে বাংলায় বুঝিয়ে দেবে।\n\n"
                        + "অথবা অন্য অ্যাপ থেকে screenshot Share → NOVA AI।")
                .setPositiveButton("Screenshot বাছো", (d, w) -> startScreenshot())
                .setNegativeButton("পরে", null)
                .show();
    }

    private boolean handleV34Command(String raw, String cmd) {
        String mode = Personality.parseCommand(raw);
        if (mode != null) {
            Personality.set(this, mode);
            reply(Personality.switchedText(mode,
                    pref(SettingsActivity.KEY_USER_NAME)));
            return true;
        }
        if (containsAny(cmd, "voice call", "ভয়েস কল", "কথা বলো আমার সাথে",
                "কথা বলতে চাই", "voice conversation", "কল করো নোভা")) {
            reply("📞 Voice Conversation খুলছি — orb-এ চাপ দিলে আমাকে থামিয়ে "
                    + "তুমি বলতে পারবে।");
            chatScroll.postDelayed(this::openVoiceCall, 700);
            return true;
        }
        if (containsAny(cmd, "এই স্ক্রিন বোঝাও", "স্ক্রিন বোঝাও",
                "এই স্ক্রিনটা বোঝাও", "explain this screen", "screen বোঝাও")) {
            explainScreen();
            return true;
        }
        if (containsAny(cmd, "personality", "পার্সোনালিটি", "মোড দেখাও")) {
            openFeatures("personality");
            reply("🎭 Personality খুলছি — Friend / Boss / Care / Teacher বাছো, "
                    + "বা বলো: বন্ধু মোড, বস মোড, কেয়ার মোড, শিক্ষক মোড।");
            return true;
        }
        return false;
    }

    private boolean handleV33Command(String raw, String cmd) {
        if (handleV34Command(raw, cmd)) return true;
        if (containsAny(cmd, "মেনু", "menu খোলো", "open menu")) {
            openFeatures("menu");
            reply("☰ Menu খুলছি — সব feature এক জায়গায়।");
            return true;
        }
        if (containsAny(cmd, "qr পড়ো", "qr পড়ো", "qr scan", "qr code", "কিউআর")) {
            startQr();
            return true;
        }
        if (containsAny(cmd, "screenshot বোঝাও", "স্ক্রিনশট বোঝাও", "screenshot পড়ো",
                "স্ক্রিনশট পড়ো", "screenshot explain")) {
            startScreenshot();
            return true;
        }
        // Expenses: summary first, then add
        if (containsAny(cmd, "এই মাসের খরচ", "খরচ কত", "খরচ দেখাও", "মোট খরচ", "expense summary")) {
            reply(Expenses.summary(this));
            return true;
        }
        if (containsAny(cmd, "খরচ", "expense", "spent") && cmd.matches(".*[0-9০-৯].*")) {
            org.json.JSONObject o = Expenses.parseAndAdd(this, raw);
            if (o != null) {
                reply("💰 খরচ সেভ হলো: " + Expenses.fmt(o.optDouble("amount"))
                        + " টাকা — " + o.optString("category")
                        + "\n" + Expenses.summary(this));
            } else {
                openFeatures("expenses");
                reply("💰 খরচের হিসাব খুলছি। বলতে পারো: খরচ ৫০০ বাজার");
            }
            return true;
        }
        // Post helper
        if (containsAny(cmd, "post helper", "title বানাও", "টাইটেল বানাও",
                "description বানাও", "tags বানাও", "পোস্ট বানাও")) {
            String topic = stripCmd(raw, "title বানাও", "টাইটেল বানাও",
                    "description বানাও", "tags বানাও", "পোস্ট বানাও", "post helper");
            if (topic.isEmpty()) {
                openFeatures("post");
                reply("🎬 Post Helper খুলছি — বিষয় লিখে YouTube/Facebook বাছো।");
            } else {
                askAi("তুমি Bengali content helper। এই বিষয়ে YouTube-এর জন্য বানাও: " + topic
                        + "\nFormat: TITLE1/TITLE2/TITLE3 (আকর্ষণীয় Bengali title), "
                        + "DESCRIPTION (২-৩ লাইন), TAGS (comma দিয়ে), HASHTAGS (৫-৮টা), "
                        + "PINNED (দর্শককে প্রশ্ন করা comment)। অন্য কথা না।");
            }
            return true;
        }
        // Prayer
        if (containsAny(cmd, "নামাজের সময়", "নামাজ কয়টায়", "নামাজ কখন", "prayer time", "নামাজের ওয়াক্ত")) {
            reply(PrayerTimes.summary(this));
            return true;
        }
        // English
        if (containsAny(cmd, "english quiz", "ইংরেজি quiz", "quiz খেলো")) {
            openFeatures("english");
            reply("🇬🇧 English শেখা খুলছি — Quiz বাটনে চাপ দাও।");
            return true;
        }
        if (containsAny(cmd, "english শেখাও", "ইংরেজি শেখাও", "আজকের শব্দ",
                "english word", "নতুন শব্দ শেখাও")) {
            reply(EnglishLearn.dailyText(this));
            return true;
        }
        // Cleaner
        if (containsAny(cmd, "phone cleaner", "ফোন পরিষ্কার", "বড় file খোঁজো",
                "duplicate ছবি", "cleaner খোলো")) {
            openFeatures("cleaner");
            reply("🧹 Phone Cleaner খুলছি — বড় file আর duplicate ছবি খুঁজে দেব, delete তুমি নিজে করবে।");
            return true;
        }
        // Notification reader
        if (containsAny(cmd, "notification reader", "নোটিফিকেশন পড়ো", "কে মেসেজ পাঠালো বলো")) {
            openFeatures("notification");
            reply("🔔 Notification Reader খুলছি — toggle চালু করে permission দাও।");
            return true;
        }
        return false;
    }

    // ---------- v3.2 commands ----------
    private boolean handleV32Command(String raw, String cmd) {
        // Read-aloud toggle by voice/text
        if (containsAny(cmd, "পড়ে শোনাও বন্ধ", "পড়ে শোনাও বন্ধ", "read aloud off",
                "কথা বলা বন্ধ করো")) {
            getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE).edit()
                    .putBoolean(SettingsActivity.KEY_READ_ALOUD, false).apply();
            notice("🔇 ঠিক আছে, এখন থেকে উত্তর শুধু লিখে দেব, পড়ে শোনাব না। "
                    + "আবার চালু করতে বলো: পড়ে শোনাও চালু করো", false);
            continueConversation(); // v4.2: mic reopens, voice stays on
            return true;
        }
        if (containsAny(cmd, "পড়ে শোনাও চালু", "পড়ে শোনাও চালু", "read aloud on")) {
            getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE).edit()
                    .putBoolean(SettingsActivity.KEY_READ_ALOUD, true).apply();
            reply("🔊 চালু হলো — এখন থেকে উত্তর পড়ে শোনাব।");
            return true;
        }

        // Image generation
        if (containsAny(cmd, "ছবি বানাও", "ছবি বানিয়ে", "ছবি বানিয়ে", "ছবি তৈরি",
                "image বানাও", "generate image", "ছবি আঁকো") || cmd.startsWith("draw ")) {
            String prompt = stripCmd(raw, "ছবি বানাও", "ছবি বানিয়ে দাও", "ছবি বানিয়ে দাও",
                    "ছবি বানিয়ে", "ছবি বানিয়ে", "ছবি তৈরি করো", "ছবি তৈরি",
                    "image বানাও", "generate image", "ছবি আঁকো", "draw");
            if (prompt.isEmpty()) {
                reply("🎨 কীসের ছবি বানাব? বলো যেমন: ছবি বানাও লাল গ্রহের উপর রোবট");
                return true;
            }
            generateImageCommand(prompt);
            return true;
        }

        // File / document reading
        if (containsAny(cmd, "ফাইল পড়ো", "ফাইল পড়ো", "ডকুমেন্ট পড়ো", "ডকুমেন্ট পড়ো",
                "read file", "ফাইল খোলো", "pdf পড়ো", "pdf পড়ো", "ফাইল দেখো")) {
            pickFile();
            return true;
        }
        if (!lastDocText.isEmpty()
                && containsAny(cmd, "ওই ফাইল", "ফাইলটা নিয়ে", "ফাইলটা নিয়ে",
                        "ডকুমেন্টটা নিয়ে", "ডকুমেন্টটা নিয়ে", "ওই ডকুমেন্ট")) {
            askAi("Answer in Bengali using this document (" + lastDocName + "). "
                    + "Question: " + raw + "\n\nDocument:\n"
                    + lastDocText.substring(0, Math.min(12000, lastDocText.length())));
            return true;
        }

        // Weather
        if (containsAny(cmd, "আবহাওয়া কেমন", "আবহাওয়া কেমন", "আবহাওয়া কী", "আবহাওয়া বলো", "আজকের আবহাওয়া", "weather কেমন")) {
            weatherCommand(raw, cmd);
            return true;
        }

        // Clipboard helper (foreground only — Android rule)
        if (containsAny(cmd, "কপি করা", "clipboard", "কপি লেখা", "কপি টেক্সট")) {
            clipboardCommand(cmd);
            return true;
        }

        // Routines
        if (containsAny(cmd, "routine", "রুটিন")
                || (containsAny(cmd, "প্রতিদিন", "daily")
                        && containsAny(cmd, "ব্রিফিং", "briefing"))) {
            if (containsAny(cmd, "প্রতিদিন", "daily")
                    && containsAny(cmd, "ব্রিফিং", "briefing")) {
                int[] hm = parseClock(cmd);
                Routines.add(this, "Daily briefing", hm[0], hm[1], "briefing", "");
                reply("🔁 ঠিক আছে! প্রতিদিন " + String.format(Locale.US, "%02d:%02d", hm[0], hm[1])
                        + " সময় briefing routine চালু হলো। Routines পেজে বদলাতে/বন্ধ করতে পারবে।");
            } else {
                openHub("routines");
                reply("🔁 তোমার routine গুলো দেখাচ্ছি — নতুন যোগও করতে পারবে।");
            }
            return true;
        }
        return false;
    }

    private int[] parseClock(String cmd) {
        String en = bnToEn(cmd);
        Matcher m = Pattern.compile("(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm)?").matcher(en);
        int hh = 7, mm = 0;
        if (m.find()) {
            hh = Integer.parseInt(m.group(1));
            mm = m.group(2) != null ? Integer.parseInt(m.group(2)) : 0;
            String ap = m.group(3);
            if ("pm".equals(ap) && hh < 12) hh += 12;
            if ("am".equals(ap) && hh == 12) hh = 0;
            if (ap == null && containsAny(en, "দুপুর", "বিকেল", "সন্ধ্যা", "রাত") && hh < 12) hh += 12;
        }
        return new int[]{hh % 24, mm};
    }

    // ---------- v3.2: image generation ----------
    private void generateImageCommand(String prompt) {
        final boolean originVoice = voiceOrigin;
        final String geminiKey = pref(SettingsActivity.KEY_GEMINI);
        if (geminiKey.isEmpty()) {
            reply("🎨 ছবি বানাতে Gemini API key লাগবে — ⚙ Settings-এ বসাও।");
            return;
        }
        setStatus("● ছবি বানাচ্ছি... 🎨");
        notice("🎨 ছবি বানাচ্ছি: " + prompt, false, originVoice);
        new Thread(() -> {
            try {
                GeminiClient.ImageResult res = GeminiClient.generateImage(geminiKey,
                        prompt + " (high quality, detailed)");
                Bitmap bmp = BitmapFactory.decodeByteArray(res.bytes, 0, res.bytes.length);
                boolean saved = saveImageToGallery(res.bytes, res.mime);
                runOnUiThread(() -> {
                    if (bmp != null && !originVoice) addImageBubble(bmp);
                    reply("🎨 হয়ে গেছে!" + (saved ? " গ্যালারিতে সেভও করলাম (Pictures/NOVA)।" : "")
                            + (res.text.isEmpty() ? "" : "\n" + res.text), originVoice);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    notice("দুঃখিত, ছবি বানাতে পারিনি। " + e.getMessage(), false, originVoice);
                    setStatus("● Online");
                    continueConversation();
                });
            }
        }).start();
    }

    private void addImageBubble(Bitmap bmp) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.START);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.setMargins(Ui.dp(this, 2), Ui.dp(this, 5), Ui.dp(this, 2), Ui.dp(this, 5));
        row.setLayoutParams(rowLp);
        android.widget.ImageView avatar = new android.widget.ImageView(this);
        int sz = (int) (40 * getResources().getDisplayMetrics().density);
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(sz, sz);
        avLp.setMargins(0, Ui.dp(this, 2), Ui.dp(this, 10), 0);
        avatar.setLayoutParams(avLp);
        avatar.setImageResource(R.drawable.nova_avatar);
        row.addView(avatar);
        android.widget.ImageView img = new android.widget.ImageView(this);
        int w = (int) (getResources().getDisplayMetrics().widthPixels * 0.68);
        int h = bmp.getWidth() > 0 ? (int) ((float) w * bmp.getHeight() / bmp.getWidth()) : w;
        img.setLayoutParams(new LinearLayout.LayoutParams(w, Math.max(80, h)));
        img.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        img.setBackgroundResource(R.drawable.bubble_ai);
        img.setPadding(10, 10, 10, 10);
        img.setImageBitmap(bmp);
        row.addView(img);
        chatBox.addView(row);
        chatScroll.post(() -> chatScroll.fullScroll(ScrollView.FOCUS_DOWN));
    }

    private boolean saveImageToGallery(byte[] bytes, String mime) {
        try {
            boolean png = mime == null || mime.contains("png");
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME,
                    "nova_" + System.currentTimeMillis() + (png ? ".png" : ".jpg"));
            values.put(MediaStore.Images.Media.MIME_TYPE, png ? "image/png" : "image/jpeg");
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/NOVA");
            }
            Uri uri = getContentResolver().insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) return false;
            java.io.OutputStream os = getContentResolver().openOutputStream(uri);
            if (os == null) return false;
            os.write(bytes);
            os.close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- v3.2: file / document reading ----------
    private void pickFile() {
        pendingFileVoice = voiceOrigin;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "text/plain", "text/markdown", "text/csv", "application/json",
                "application/pdf",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "image/*"});
        try {
            startActivityForResult(i, FILE_REQUEST);
            reply("📄 ফাইল বাছো — txt, pdf, docx, xlsx, csv, json বা ছবি পড়তে পারি।");
        } catch (Exception e) {
            reply("ফাইল বাছার পেজ খুলতে পারলাম না।");
        }
    }

    private void readPickedFile(Uri uri) {
        String name = "file";
        String mime = getContentResolver().getType(uri);
        try {
            android.database.Cursor c = getContentResolver().query(uri,
                    new String[]{android.provider.OpenableColumns.DISPLAY_NAME},
                    null, null, null);
            if (c != null) {
                if (c.moveToFirst()) name = c.getString(0);
                c.close();
            }
        } catch (Exception ignored) { }
        final String fileName = name;
        final String lower = name.toLowerCase(Locale.ROOT);
        final boolean originVoice = pendingFileVoice;
        voiceOrigin = originVoice;
        showPanel(originVoice ? listeningPanel : chatPanel);
        notice("📄 ফাইল দিয়েছি: " + fileName, true, originVoice);
        setStatus("● ফাইল পড়ছি... 📄");
        new Thread(() -> {
            try {
                if (lower.endsWith(".pdf") || "application/pdf".equals(mime)) {
                    Bitmap page = renderPdfFirstPage(uri);
                    runOnUiThread(() -> analyzeBitmap(page,
                            "You are NOVA. This is the first page of a PDF document ("
                                    + fileName + "). Read it and summarise in Bengali, "
                                    + "including any important text/numbers. Note: only "
                                    + "the first page was read.",
                            "📄 PDF-এর প্রথম পেজ দেখছি: " + fileName));
                    return;
                }
                if (mime != null && mime.startsWith("image/")) {
                    Bitmap bmp = decodeSampled(uri, 1600);
                    runOnUiThread(() -> analyzeBitmap(bmp,
                            "You are NOVA. Describe this image in Bengali and read any text.",
                            "📄 ছবি ফাইল: " + fileName));
                    return;
                }
                String text;
                if (lower.endsWith(".docx")) text = readZipXml(uri, "word/document.xml");
                else if (lower.endsWith(".xlsx")) text = readZipXml(uri, "xl/sharedStrings.xml");
                else text = readTextStream(uri);
                if (text == null || text.trim().isEmpty()) {
                    runOnUiThread(() -> reply("ফাইলটা থেকে লেখা বের করতে পারলাম না। "
                            + "txt/md/csv/json/pdf/docx/xlsx হলে পড়তে পারি।"));
                    return;
                }
                lastDocText = text.length() > 60000 ? text.substring(0, 60000) : text;
                lastDocName = fileName;
                runOnUiThread(() -> askAi("Summarise this document in Bengali, short and clear. "
                        + "Then say the user can ask questions by saying 'ওই ফাইল নিয়ে ...'. "
                        + "Document (" + fileName + "):\n"
                        + lastDocText.substring(0, Math.min(12000, lastDocText.length()))));
            } catch (Exception e) {
                runOnUiThread(() -> reply("ফাইল পড়তে সমস্যা: " + e.getMessage()));
            }
        }).start();
    }

    private String readTextStream(Uri uri) throws Exception {
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) return null;
        java.io.BufferedReader br = new java.io.BufferedReader(
                new java.io.InputStreamReader(in, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[4096];
        int n;
        while ((n = br.read(buf)) > 0 && sb.length() < 60000) sb.append(buf, 0, n);
        br.close();
        return sb.toString();
    }

    private String readZipXml(Uri uri, String entryName) throws Exception {
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) return null;
        java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(in);
        java.util.zip.ZipEntry entry;
        String xml = null;
        while ((entry = zip.getNextEntry()) != null) {
            if (entryName.equals(entry.getName())) {
                java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = zip.read(buf)) > 0 && baos.size() < 2000000) baos.write(buf, 0, n);
                xml = baos.toString("UTF-8");
                break;
            }
        }
        zip.close();
        if (xml == null) return null;
        return xml.replaceAll("</w:p>", "\n").replaceAll("<[^>]+>", " ")
                .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replaceAll("[ \\t]+", " ").trim();
    }

    private Bitmap renderPdfFirstPage(Uri uri) throws Exception {
        android.os.ParcelFileDescriptor fd =
                getContentResolver().openFileDescriptor(uri, "r");
        if (fd == null) return null;
        android.graphics.pdf.PdfRenderer renderer =
                new android.graphics.pdf.PdfRenderer(fd);
        if (renderer.getPageCount() == 0) {
            renderer.close();
            fd.close();
            return null;
        }
        android.graphics.pdf.PdfRenderer.Page page = renderer.openPage(0);
        int w = 1000;
        int h = Math.max(200, (int) ((float) w * page.getHeight() / page.getWidth()));
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        bmp.eraseColor(Color.WHITE);
        page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
        page.close();
        renderer.close();
        fd.close();
        return bmp;
    }

    // ---------- v3.2: weather (Open-Meteo, no key) ----------
    private void weatherCommand(String raw, String cmd) {
        final boolean originVoice = voiceOrigin;
        String city = cmd.replace("আবহাওয়া", "").replace("আবহাওয়া", "")
                .replace("weather", "").replace("কেমন", "").replace("আজকের", "")
                .replace("এখন", "").replace("বলো", "").replace("জানাও", "")
                .replace("কি", "").replace("?", "").trim();
        city = city.replaceAll("^(এর|তে|র)\\s+", "").replaceAll("\\s+(এর|তে|র)$", "").trim();
        if (city.length() >= 2 && !city.equals("আজ")) {
            final String c = city;
            setStatus("● আবহাওয়া দেখছি... 🌦");
            new Thread(() -> {
                try {
                    Weather.Place p = Weather.searchCity(c);
                    if (p == null) {
                        runOnUiThread(() -> reply("'" + c + "' জায়গাটা খুঁজে পেলাম না। "
                                + "ইংরেজিতে শহরের নাম বলো, যেমন: Dhaka weather"));
                        return;
                    }
                    String text = Weather.forecastText(p);
                    runOnUiThread(() -> reply(text, originVoice));
                } catch (Exception e) {
                    runOnUiThread(() -> reply("আবহাওয়া আনতে পারলাম না — ইন্টারনেট দেখো।", originVoice));
                }
            }).start();
            return;
        }
        // No city named: use phone location if allowed, else Dhaka.
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED) {
            Weather.Place p = lastKnownPlace();
            fetchWeather(p != null ? p : Weather.dhaka(),
                    p != null ? "" : "\n(লোকেশন পাইনি, ঢাকারটা দেখালাম)");
        } else {
            requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, 301);
            fetchWeather(Weather.dhaka(),
                    "\n(তোমার এলাকারটা পেতে লোকেশন Allow করো — আপাতত ঢাকারটা দেখালাম)");
        }
    }

    private Weather.Place lastKnownPlace() {
        try {
            android.location.LocationManager lm =
                    (android.location.LocationManager) getSystemService(LOCATION_SERVICE);
            if (lm == null) return null;
            android.location.Location loc = null;
            try {
                loc = lm.getLastKnownLocation(
                        android.location.LocationManager.NETWORK_PROVIDER);
            } catch (Exception ignored) { }
            if (loc == null) {
                try {
                    loc = lm.getLastKnownLocation(
                            android.location.LocationManager.GPS_PROVIDER);
                } catch (Exception ignored) { }
            }
            if (loc == null) return null;
            return new Weather.Place("তোমার এলাকা", loc.getLatitude(), loc.getLongitude());
        } catch (Exception e) {
            return null;
        }
    }

    private void fetchWeather(Weather.Place place, String note) {
        final boolean originVoice = voiceOrigin;
        setStatus("● আবহাওয়া দেখছি... 🌦");
        new Thread(() -> {
            try {
                String text = Weather.forecastText(place);
                runOnUiThread(() -> reply(text + note, originVoice));
            } catch (Exception e) {
                runOnUiThread(() -> reply("আবহাওয়া আনতে পারলাম না — ইন্টারনেট দেখো।", originVoice));
            }
        }).start();
    }

    // ---------- v3.2: clipboard helper ----------
    private void clipboardCommand(String cmd) {
        String text = "";
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()
                    && cm.getPrimaryClip() != null
                    && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                if (cs != null) text = cs.toString().trim();
            }
        } catch (Exception ignored) { }
        if (text.isEmpty()) {
            reply("📋 Clipboard-এ কোনো লেখা পেলাম না। আগে কোথাও থেকে লেখা copy করো, "
                    + "তারপর NOVA খুলে বলো: কপি করা লেখা ব্যাখ্যা করো। "
                    + "(Android-এর নিয়মে clipboard শুধু অ্যাপ সামনে থাকলেই পড়া যায়।)");
            return;
        }
        if (MessageAssistant.isSensitive("clipboard", text)
                || text.toLowerCase(Locale.ROOT).contains("password")
                || text.matches("(?s).*\\b\\d{4,8}\\b.*")) {
            reply("📋 Clipboard-এর লেখাটা OTP/password/ব্যাংকের মতো গোপন মনে হচ্ছে, তাই পড়ছি না বা AI-কে পাঠাচ্ছি না। নিজে দেখে নাও।");
            return;
        }
        if (text.length() > 8000) text = text.substring(0, 8000);
        if (containsAny(cmd, "ব্যাখ্যা", "বুঝিয়ে", "explain", "মানে")) {
            askAi("Explain this copied text in simple Bengali:\n" + text);
        } else if (containsAny(cmd, "অনুবাদ", "translate")) {
            askAi("Translate this copied text. Bengali to English or English to Bengali. "
                    + "Give only the translation:\n" + text);
        } else if (containsAny(cmd, "সারাংশ", "summar")) {
            askAi("Summarise this copied text in Bengali, short:\n" + text);
        } else {
            String shown = text.length() > 2000 ? text.substring(0, 2000) + "…" : text;
            reply("📋 কপি করা লেখা:\n" + shown);
        }
    }

    // ---------- v3.2: voice typing into chat input ----------
    private void startVoiceTyping() {
        voiceTyping = true;
        voiceActive = true;
        WakeWordService.setAppBusy(true);
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        showPanel(listeningPanel);
        listenInApp(); // v3.6: in-app, no Play Store jump
    }


    // ---------- Real AI brain: Gemini API (key + model set in Settings) ----------
    private void askAi(String question) {
        final boolean voice = voiceOrigin;
        final String geminiKey = pref(SettingsActivity.KEY_GEMINI);
        if (geminiKey.isEmpty()) {
            notice("এটা আমার offline command-এর বাইরে। আসল AI উত্তরের জন্য ⚙ Settings-এ গিয়ে " +
                    "নিজের Gemini API key বসাও। আপাতত আমি যেকোনো অ্যাপ খোলা, টর্চ, সময়-তারিখ, " +
                    "ব্যাটারি, অ্যালার্ম আর Google search করতে পারি।", false, voice);
            continueConversation();
            return;
        }
        setStatus("● ভাবছি... 🤔");
        SharedPreferences sp = getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE);
        final String model = SettingsActivity.resolveModel(this);
        String userName = sp.getString(SettingsActivity.KEY_USER_NAME, "");
        String persona = Personality.prompt(Personality.current(this));
        StringBuilder sys = new StringBuilder(
                "You are NOVA, a personal AI companion who lives on the user's phone. ");
        if (!userName.isEmpty()) sys.append("The user's name is ").append(userName).append(". ");
        sys.append(persona);
        java.util.List<String> memories = Store.memoryTexts(this);
        if (!memories.isEmpty()) {
            sys.append(" Things you remember about the user: ");
            for (String m : memories) sys.append("[").append(m).append("] ");
            sys.append("Use these naturally when relevant.");
        }
        int pending = Store.pendingTasks(this);
        if (pending > 0) sys.append(" The user has ").append(pending).append(" unfinished tasks.");
        sys.append(" Always reply in the same language the user used (Bengali, Hindi or English).")
           .append(" Keep answers short enough to be spoken aloud.");
        // Recent conversation for context. v4.5: voice and
        // messenger keep separate context — voice turns are held
        // in memory only, never in typed-chat history.
        StringBuilder context = new StringBuilder();
        if (voice) {
            int from = Math.max(0, voiceHistory.size() - 6);
            for (int i = from; i < voiceHistory.size(); i++) {
                context.append(voiceHistory.get(i)).append("\n");
            }
        } else {
            org.json.JSONArray hist = Store.list(this, Store.CHAT);
            int from = Math.max(0, hist.length() - 7);
            for (int i = from; i < hist.length() - 1; i++) {
                org.json.JSONObject o = hist.optJSONObject(i);
                if (o != null) {
                    context.append(o.optBoolean("user") ? "User: " : "NOVA: ")
                           .append(o.optString("text")).append("\n");
                }
            }
        }
        final String system = sys.toString();
        final String fullQuestion = (context.length() > 0
                ? "Recent conversation:\n" + context + "\nNow answer: " : "") + question;
        new Thread(() -> {
            try {
                String answer = GeminiClient.ask(this, geminiKey, model, system, fullQuestion);
                runOnUiThread(() -> {
                    if (voice) {
                        voiceHistory.add("User: " + question);
                        voiceHistory.add("NOVA: " + answer);
                        while (voiceHistory.size() > 12) {
                            voiceHistory.remove(0);
                        }
                    }
                    reply(answer, voice);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    notice("দুঃখিত, AI উত্তর আনতে পারিনি। " + e.getMessage(), false, voice);
                    setStatus("● Online");
                    continueConversation();
                });
            }
        }).start();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 501) {
            // v5.0 always-on setup: mic granted -> start immediately.
            if (WakeWordService.hasMicPermission(this)
                    && WakeWordService.isEnabled(this)) {
                WakeWordService.start(this);
                Toast.makeText(this,
                        "🔴 চালু হলো — এখন অ্যাপের বাইরে গিয়ে বলো: টর্চ জ্বালাও",
                        Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this,
                        "Mic permission ছাড়া বাইরে শুনতে পারব না — "
                                + "Menu → 🎙 সবসময় শুনবে থেকে আবার দাও",
                        Toast.LENGTH_LONG).show();
            }
        }
        if (requestCode == 1) {
            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (voiceTyping) startVoiceTyping();
                else startVoiceInput();
            } else {
                // v4.2: clear Bengali explanation, never silence.
                voiceActive = false;
                voiceSession = false;
                voiceTyping = false;
                if (!resumed) WakeWordService.setAppBusy(false);
                reply("Mic permission Allow না করলে আমি শুনতে পারব না। "
                        + "আবার mic-এ চাপ দিয়ে Allow করো, বা ফোনের "
                        + "Settings → Apps → NOVA AI → Permissions → "
                        + "Microphone থেকে Allow করো।");
            }
        }
        if (requestCode == 461) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startVoiceNote(voiceOrigin);
            } else {
                reply("Mic permission Allow না করলে voice note রেকর্ড করতে পারব না। Menu → 🎙 Voice Notes থেকে আবার চেষ্টা করো।", voiceOrigin);
            }
        }
        if (requestCode == 402) {
            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                explainScreenshotNow();
            } else {
                reply("ছবির permission ছাড়া screenshot পড়তে পারব না। "
                        + "Allow করে আবার বলো: screenshot বুঝিয়ে বলো");
            }
        }
    }

    // ---------- v5.0: always-on first-run setup ----------
    private void maybeAlwaysOnSetup() {
        SharedPreferences sp = getSharedPreferences(
                SettingsActivity.PREFS, MODE_PRIVATE);
        boolean mic = WakeWordService.hasMicPermission(this);
        boolean notif = android.os.Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        == PackageManager.PERMISSION_GRANTED;
        if (mic && WakeWordService.isEnabled(this)
                && !WakeWordService.isRunning()) {
            WakeWordService.start(this);
        }
        if (sp.getBoolean("always_on_setup_seen_v5", false)) return;
        if (mic && notif) {
            sp.edit().putBoolean("always_on_setup_seen_v5", true).apply();
            Toast.makeText(this,
                    "🔴 সবসময় শুনবে চালু — অ্যাপের বাইরে গেলেও সরাসরি বললেই হবে",
                    Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this, R.style.NovaDialog)
                .setTitle("🎙 সবসময় শুনবে — একবার permission দাও")
                .setMessage("এখন থেকে NOVA অ্যাপের বাইরে গেলেও শুনবে। "
                        + "উপরে 🔴 NOVA শুনছে notification থাকবে, আর সরাসরি "
                        + "বললেই হবে — Hey Nova বলতে হবে না, অ্যাপে ঢুকে "
                        + "voice চালুও করতে হবে না।\n\n"
                        + "শুধু একবার Mic + Notification permission Allow করো।\n"
                        + "• থামাতে বলো: থামো (শোনা চলবে)\n"
                        + "• পুরো বন্ধ করতে বলো: voice বন্ধ করো\n"
                        + "• Battery একটু বেশি লাগবে, mic-এর dot জ্বলবে "
                        + "(Android-এর নিয়ম)")
                .setPositiveButton("Permission দাও", (d, w) -> {
                    sp.edit().putBoolean("always_on_setup_seen_v5", true).apply();
                    java.util.ArrayList<String> need = new java.util.ArrayList<>();
                    if (!mic) need.add(Manifest.permission.RECORD_AUDIO);
                    if (!notif && android.os.Build.VERSION.SDK_INT >= 33) {
                        need.add(Manifest.permission.POST_NOTIFICATIONS);
                    }
                    if (!need.isEmpty()) {
                        requestPermissions(need.toArray(new String[0]), 501);
                    }
                })
                .setNeutralButton("Battery ছাড় দাও", (d, w) -> {
                    try {
                        Intent i = new Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:" + getPackageName()));
                        startActivity(i);
                    } catch (Exception ignored) { }
                })
                .setNegativeButton("পরে", (d, w) ->
                        sp.edit().putBoolean("always_on_setup_seen_v5", true).apply())
                .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        WakeWordService.setAppForeground(true);
        WakeWordService.setAppBusy(true);
        // v5.0: always-on voice is ON by default — (re)start it on
        // every app launch/resume so leaving the app never kills
        // voice. Only an explicit off choice stops this.
        if (WakeWordService.isEnabled(this) && !WakeWordService.isRunning()
                && WakeWordService.hasMicPermission(this)) {
            WakeWordService.start(this);
        }
        updateOnlineLabel();
        updateBriefing();
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        WakeWordService.setAppForeground(false);
        if (voiceSession && !speakingActive) {
            // Left NOVA (e.g. command opened another app): background
            // "Hey Nova" takes the mic again.
            voiceSession = false;
            voiceActive = false;
            if (inAppRecognizer != null) {
                try { inAppRecognizer.cancel(); } catch (Exception ignored) { }
            }
        }
        if (!voiceActive && !speakingActive) {
            // Leaving the app: background listening takes over again.
            WakeWordService.setAppBusy(false);
        }
    }

    @Override
    protected void onDestroy() {
        chatScroll.removeCallbacks(null);
        if (VoiceNotes.isRecording()) VoiceNotes.cancelRecording();
        if (tts != null) { try { tts.stop(); tts.shutdown(); } catch (Exception ignored) { } }
        VoiceOut.stop();
        if (inAppRecognizer != null) { try { inAppRecognizer.destroy(); } catch (Exception ignored) { } }
        super.onDestroy();
    }
}
