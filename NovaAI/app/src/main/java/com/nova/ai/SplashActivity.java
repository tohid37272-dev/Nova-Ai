package com.nova.ai;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.ScaleAnimation;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

/** NOVA AI splash: red planet zooms in, wordmark fades, loading bar fills, then Home. */
public class SplashActivity extends Activity {
    private Handler handler;
    private boolean navigated = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);

        ImageView planet = findViewById(R.id.splashPlanet);
        ScaleAnimation zoom = new ScaleAnimation(0.86f, 1.0f, 0.86f, 1.0f,
                Animation.RELATIVE_TO_SELF, 0.5f, Animation.RELATIVE_TO_SELF, 0.5f);
        zoom.setDuration(2000);
        zoom.setFillAfter(true);
        planet.startAnimation(zoom);

        TextView title = findViewById(R.id.splashTitle);
        // "NOVA" silver-white, "AI" red — like the design board.
        android.text.SpannableString span = new android.text.SpannableString("NOVA AI");
        span.setSpan(new android.text.style.ForegroundColorSpan(0xFFFF1E2D), 5, 7,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        title.setText(span);
        AlphaAnimation fade = new AlphaAnimation(0f, 1f);
        fade.setDuration(1300);
        title.startAnimation(fade);

        ProgressBar bar = findViewById(R.id.splashProgress);
        handler = new Handler(getMainLooper());
        final int[] progress = {0};
        Runnable tick = new Runnable() {
            @Override public void run() {
                progress[0] += 4;
                if (progress[0] > 100) progress[0] = 100;
                bar.setProgress(progress[0]);
                if (progress[0] < 100) handler.postDelayed(this, 70);
            }
        };
        handler.post(tick);

        handler.postDelayed(() -> {
            if (navigated || isFinishing() || isDestroyed()) return;
            navigated = true;
            Intent out = new Intent(this, MainActivity.class);
            String action = getIntent() == null ? null : getIntent().getStringExtra("nova_action");
            if ("voice".equals(action) || "chat".equals(action) || "vision".equals(action)) {
                out.putExtra("nova_action", action);
            }
            startActivity(out);
            overridePendingTransition(android.R.anim.fade_in,
                    android.R.anim.fade_out);
            finish();
        }, 2100);
    }

    @Override protected void onDestroy() {
        if (handler != null) handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
