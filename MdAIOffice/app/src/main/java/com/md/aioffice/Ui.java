package com.md.aioffice;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.OvershootInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** One design system matching the approved previews. */
public final class Ui {
    private Ui() {}
    public static final int BG = 0xFF07061A;
    public static final int CARD = 0xFF141233;
    public static final int CARD2 = 0xFF1D1A45;
    public static final int BORDER = 0xFF3A3670;
    public static final int TEXT = 0xFFFFFFFF;
    public static final int MUTED = 0xFFB9B6D9;
    public static final int RED = 0xFFFF2B40;
    public static final int VIOLET = 0xFF7C3AED;
    public static final int GREEN = 0xFF22C55E;

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable grad(int c1, int c2, float radiusDp, Context ctx) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{c1, c2});
        g.setCornerRadius(dp(ctx, radiusDp));
        return g;
    }

    public static GradientDrawable glass(Context ctx, int borderColor) {
        GradientDrawable g = grad(CARD2, CARD, 22, ctx);
        g.setStroke(dp(ctx, 1), borderColor);
        return g;
    }

    /** Press animation: scale 0.96 + ripple + spring back. Returns false on
     *  touch so clicks/scrolling/accessibility keep working. */
    public static void pressable(final View v) {
        if (v.getTag(R.id.tag_pressable) != null) return;
        v.setTag(R.id.tag_pressable, Boolean.TRUE);
        if (v.getBackground() != null && !(v.getBackground() instanceof RippleDrawable)) {
            v.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(0x44FF5A6A), v.getBackground(), null));
        }
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        view.animate().scaleX(0.96f).scaleY(0.96f)
                                .setDuration(90).start();
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        view.animate().scaleX(1f).scaleY(1f)
                                .setDuration(220)
                                .setInterpolator(new OvershootInterpolator(2.2f)).start();
                        break;
                    default: break;
                }
                return false;
            }
        });
    }

    public static void polishTree(View v) {
        if (v == null) return;
        if (v.isClickable()) pressable(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) polishTree(g.getChildAt(i));
        }
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    public static Button button(Context c, String s, int c1, int c2) {
        Button b = new Button(c);
        b.setText(s);
        b.setTextColor(Color.WHITE);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        b.setBackground(grad(c1, c2, 18, c));
        b.setMinHeight(dp(c, 52));
        b.setPadding(dp(c, 16), dp(c, 10), dp(c, 16), dp(c, 10));
        pressable(b);
        return b;
    }

    public static Button primary(Context c, String s) { return button(c, s, RED, VIOLET); }
    public static Button ghost(Context c, String s) { return button(c, s, CARD2, CARD); }

    public static EditText field(Context c, String hint, boolean multiline) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(0xFF8B88B8);
        e.setTextColor(TEXT);
        e.setTextSize(16);
        e.setBackground(glass(c, BORDER));
        e.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        if (multiline) { e.setMinLines(3); e.setGravity(Gravity.TOP); }
        return e;
    }

    public static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout card(Context c, int borderColor) {
        LinearLayout l = column(c);
        l.setBackground(glass(c, borderColor));
        l.setPadding(dp(c, 16), dp(c, 16), dp(c, 16), dp(c, 16));
        return l;
    }

    public static void space(LinearLayout parent, Context c, int hDp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, hDp)));
        parent.addView(v);
    }

    public static LinearLayout.LayoutParams lp(Context c, int w, int h, int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = dp(c, topDp);
        return p;
    }

    public static ImageView avatar(Context c, int agent, int sizeDp) {
        ImageView iv = new ImageView(c);
        int res = c.getResources().getIdentifier(
                Agents.AVATARS[agent], "drawable", c.getPackageName());
        if (res != 0) iv.setImageResource(res);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        int s = dp(c, sizeDp);
        iv.setLayoutParams(new LinearLayout.LayoutParams(s, s));
        iv.setClipToOutline(true);
        iv.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setOval(0, 0, v.getWidth(), v.getHeight());
            }
        });
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(Agents.COLORS_DARK[agent]);
        ring.setStroke(dp(c, 2), Agents.COLORS[agent]);
        iv.setBackground(ring);
        iv.setPadding(dp(c, 2), dp(c, 2), dp(c, 2), dp(c, 2));
        return iv;
    }

    public static ScrollView scroll(Context c, View content) {
        ScrollView sv = new ScrollView(c);
        sv.setFillViewport(true);
        sv.setBackgroundColor(BG);
        sv.addView(content);
        return sv;
    }

    public static void enterAnim(View v) {
        v.setAlpha(0f);
        v.setTranslationY(24f);
        v.animate().alpha(1f).translationY(0f).setDuration(320).start();
    }

    /** Bottom navigation: Home / Meeting / Work / Settings (preview order). */
    public interface NavListener { void onNav(int index); }
    public static final String[] NAV_LABELS = {"🏠 Home", "🎥 Meeting", "💼 Work", "⚙ Settings"};

    public static LinearLayout bottomNav(Activity a, int selected, final NavListener l) {
        LinearLayout nav = row(a);
        nav.setBackground(glass(a, BORDER));
        nav.setPadding(dp(a, 6), dp(a, 6), dp(a, 6), dp(a, 6));
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            Button b = new Button(a);
            b.setText(NAV_LABELS[i]);
            b.setAllCaps(false);
            b.setTextSize(13);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setTextColor(i == selected ? Color.WHITE : MUTED);
            b.setBackground(i == selected ? grad(RED, VIOLET, 16, a)
                    : grad(Color.TRANSPARENT, Color.TRANSPARENT, 16, a));
            b.setMinHeight(dp(a, 48));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            b.setLayoutParams(p);
            b.setOnClickListener(v -> l.onNav(idx));
            pressable(b);
            nav.addView(b);
        }
        return nav;
    }
}
