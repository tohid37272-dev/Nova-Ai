package com.nova.ai;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.MotionEvent;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * NOVA AI v4.9 — one premium design system for every screen.
 *
 * Identity is unchanged (Md's red/black: black cosmic background,
 * red planet/orb, NOVA silver + AI red); this only makes spacing,
 * cards, buttons, chips, fields, typography and press feedback
 * consistent and polished everywhere instead of each screen
 * inventing its own values.
 */
final class Ui {

    private Ui() { }

    // ---- palette (single source of truth) ----
    static final int BG = 0xFF050103;
    static final int TEXT = 0xFFFFFFFF;
    static final int MUTED = 0xFFD9B8BF;      // readable secondary text
    static final int FAINT = 0xFFB08D96;      // hints / captions
    static final int ACCENT = 0xFFFF5A6A;     // soft red for headings
    static final int RED = 0xFFFF2B40;        // brand red
    static final int RED_DEEP = 0xFF8A0014;
    static final int BORDER = 0xFF7A1626;     // subtle red glass border
    static final int BORDER_SOFT = 0xFF4A101C;
    static final int SUCCESS = 0xFF4ADE80;
    static final int CARD_TOP = 0xFF2B0710;
    static final int CARD_BOTTOM = 0xFF12030A;
    static final int FIELD_BG = 0xFF17040C;

    static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    // ---- typography ----
    /** Style a label: comfortable Bengali line spacing, clear hierarchy. */
    static TextView styleLabel(TextView tv, int sp, boolean bold) {
        tv.setTextSize(sp);
        tv.setLineSpacing(0f, sp >= 20 ? 1.12f : 1.22f);
        if (bold) tv.setTypeface(Typeface.create("sans-serif-medium",
                Typeface.BOLD));
        return tv;
    }

    static TextView label(Context c, String text, int sp, int color,
                          boolean bold) {
        TextView tv = new TextView(c);
        tv.setText(text);
        tv.setTextColor(color);
        return styleLabel(tv, sp, bold);
    }

    /** Section heading with a small red rule feel (accent text + spacing). */
    static TextView section(Context c, String text) {
        TextView tv = label(c, text, 16, ACCENT, true);
        tv.setPadding(0, dp(c, 20), 0, dp(c, 8));
        return tv;
    }

    static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(BORDER_SOFT);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1)));
        lp.setMargins(0, dp(c, 14), 0, dp(c, 2));
        v.setLayoutParams(lp);
        return v;
    }

    // ---- surfaces ----
    static GradientDrawable glass(Context c) {
        return glass(c, 22, false);
    }

    static GradientDrawable glass(Context c, int radiusDp, boolean selected) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                selected
                        ? new int[]{0xFF4A0A16, 0xFF1E040B}
                        : new int[]{CARD_TOP, CARD_BOTTOM});
        g.setCornerRadius(dp(c, radiusDp));
        g.setStroke(Math.max(1, dp(c, 1)), selected ? RED : BORDER);
        return g;
    }

    static GradientDrawable primary(Context c) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{RED, 0xFFC40E26, RED_DEEP});
        g.setCornerRadius(dp(c, 20));
        g.setStroke(Math.max(1, dp(c, 1)), 0xFFFF7A88);
        return g;
    }

    static GradientDrawable fieldBg(Context c) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF1E0510, FIELD_BG});
        g.setCornerRadius(dp(c, 18));
        g.setStroke(Math.max(1, dp(c, 1)), BORDER);
        return g;
    }

    private static final java.util.Set<View> PRESS_READY =
            java.util.Collections.newSetFromMap(
                    new java.util.WeakHashMap<View, Boolean>());

    /**
     * Md: "যেন চাপ দিলে এনিমেশন হয়" — every tappable element
     * scales down to ~0.96 with a soft red ripple + glow lift on
     * press, then springs back on release. The touch listener
     * always returns false, so click handlers, scrolling and
     * accessibility are untouched.
     */
    static void pressable(View v, int radiusDp) {
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(dp(v.getContext(), radiusDp));
        mask.setColor(Color.WHITE);
        RippleDrawable ripple = new RippleDrawable(
                ColorStateList.valueOf(0x40FF5A6A), null, mask);
        v.setForeground(ripple);
        v.setClickable(true);
        if (!PRESS_READY.add(v)) return;
        final float baseElevation = v.getElevation();
        v.setOnTouchListener((view, event) -> {
            if (!view.isEnabled()) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.animate().cancel();
                    view.animate().scaleX(0.96f).scaleY(0.96f)
                            .setDuration(90)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                    view.setElevation(baseElevation
                            + dp(view.getContext(), 5));
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    view.animate().cancel();
                    view.animate().scaleX(1f).scaleY(1f)
                            .setDuration(240)
                            .setInterpolator(new OvershootInterpolator(2.2f))
                            .start();
                    view.setElevation(baseElevation);
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    /** Glass card surface + ripple + gentle elevation. */
    static void cardSurface(View v) {
        v.setBackground(glass(v.getContext()));
        v.setElevation(dp(v.getContext(), 3));
        pressable(v, 22);
    }

    // ---- controls ----
    static Button styleButton(Button b, boolean primary) {
        Context c = b.getContext();
        b.setAllCaps(false);
        b.setTextColor(TEXT);
        if (b.getTextSize() <= 0) b.setTextSize(15);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setMinHeight(dp(c, 56));
        b.setMinimumHeight(dp(c, 56));
        b.setPadding(dp(c, 18), dp(c, 12), dp(c, 18), dp(c, 12));
        b.setBackground(primary ? primary(c) : glass(c, 20, false));
        b.setElevation(dp(c, primary ? 6 : 2));
        b.setStateListAnimator(null);
        pressable(b, 20);
        return b;
    }

    static Button button(Context c, String text, boolean primary) {
        Button b = new Button(c);
        b.setText(text);
        b.setTextSize(15);
        styleButton(b, primary);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(c, 5), 0, dp(c, 5));
        b.setLayoutParams(lp);
        return b;
    }

    /** Chip look for selectable rows (format/type/category/personality). */
    static void chip(Button b, boolean selected) {
        Context c = b.getContext();
        b.setAllCaps(false);
        b.setTextColor(selected ? TEXT : MUTED);
        b.setTypeface(Typeface.create("sans-serif-medium",
                selected ? Typeface.BOLD : Typeface.NORMAL));
        b.setMinHeight(dp(c, 52));
        b.setMinimumHeight(dp(c, 52));
        b.setPadding(dp(c, 10), dp(c, 10), dp(c, 10), dp(c, 10));
        b.setBackground(selected ? primary(c) : glass(c, 18, false));
        b.setElevation(dp(c, selected ? 5 : 1));
        b.setStateListAnimator(null);
        pressable(b, 18);
    }

    static EditText styleField(EditText e) {
        Context c = e.getContext();
        e.setTextColor(TEXT);
        e.setHintTextColor(FAINT);
        e.setTextSize(16);
        e.setLineSpacing(0f, 1.2f);
        e.setBackground(fieldBg(c));
        e.setPadding(dp(c, 18), dp(c, 15), dp(c, 18), dp(c, 15));
        e.setMinHeight(dp(c, 56));
        return e;
    }

    static TextView cardText(Context c, String text) {
        TextView tv = label(c, text, 15, TEXT, false);
        tv.setBackground(glass(c));
        tv.setElevation(dp(c, 3));
        tv.setPadding(dp(c, 18), dp(c, 16), dp(c, 18), dp(c, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(c, 6), 0, dp(c, 6));
        tv.setLayoutParams(lp);
        return tv;
    }

    /** Empty-state card: friendly, centred, never a bare line of text. */
    static TextView empty(Context c, String emoji, String text) {
        TextView tv = label(c, emoji + "\n" + text, 15, MUTED, false);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(glass(c));
        tv.setPadding(dp(c, 20), dp(c, 24), dp(c, 20), dp(c, 24));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(c, 8), 0, dp(c, 8));
        tv.setLayoutParams(lp);
        return tv;
    }

    /**
     * Persona/avatar disc: gradient circle + ring + initial.
     * Seed varies the red-family gradient so each voice feels distinct
     * without leaving the red/black identity.
     */
    static TextView avatar(Context c, String initial, int seed, int sizeDp) {
        int[][] palettes = {
                {0xFFFF2B40, 0xFF7A000F},
                {0xFFFF5A6A, 0xFF8A0014},
                {0xFFE8112D, 0xFF4A000A},
                {0xFFFF7A88, 0xFFA30016},
                {0xFFC40E26, 0xFF2B0008},
                {0xFFFF4055, 0xFF5E0010},
        };
        int[] pair = palettes[Math.abs(seed) % palettes.length];
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, pair);
        g.setShape(GradientDrawable.OVAL);
        g.setStroke(Math.max(2, dp(c, 2)), 0xFFFF8A96);
        TextView tv = label(c, initial, Math.max(18, sizeDp / 2), TEXT, true);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(g);
        tv.setElevation(dp(c, 5));
        tv.setLayoutParams(new LinearLayout.LayoutParams(
                dp(c, sizeDp), dp(c, sizeDp)));
        return tv;
    }

    // ---- dialogs ----
    /** Dark glass dialog with red actions, matching the app. */
    static AlertDialog styleDialog(AlertDialog d) {
        try {
            if (d.getWindow() != null) {
                GradientDrawable bg = new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        new int[]{0xFF2B0710, 0xFF0D0207});
                bg.setCornerRadius(dp(d.getContext(), 24));
                bg.setStroke(Math.max(1, dp(d.getContext(), 1)), BORDER);
                d.getWindow().setBackgroundDrawable(bg);
            }
            Button pos = d.getButton(AlertDialog.BUTTON_POSITIVE);
            if (pos != null) {
                pos.setTextColor(ACCENT);
                pos.setAllCaps(false);
                pos.setTypeface(Typeface.create("sans-serif-medium",
                        Typeface.BOLD));
            }
            Button neg = d.getButton(AlertDialog.BUTTON_NEGATIVE);
            if (neg != null) {
                neg.setTextColor(MUTED);
                neg.setAllCaps(false);
            }
            Button neu = d.getButton(AlertDialog.BUTTON_NEUTRAL);
            if (neu != null) {
                neu.setTextColor(MUTED);
                neu.setAllCaps(false);
            }
        } catch (Exception ignored) { }
        return d;
    }

    /** Show + style in one call. */
    static AlertDialog show(AlertDialog.Builder builder) {
        AlertDialog d = builder.create();
        d.setOnShowListener(dialog -> styleDialog(d));
        d.show();
        styleDialog(d);
        return d;
    }

    /**
     * Final consistency pass over a built screen: breathing room
     * between side-by-side buttons, minimum tap targets on
     * clickable text, and no scrollbars stealing the edge.
     */
    static void polishTree(View v) {
        if (v == null) return;
        if (v instanceof android.widget.ScrollView) {
            ((android.widget.ScrollView) v).setVerticalScrollBarEnabled(false);
            ((android.widget.ScrollView) v).setOverScrollMode(
                    View.OVER_SCROLL_NEVER);
        }
        if (v instanceof LinearLayout) {
            LinearLayout ll = (LinearLayout) v;
            if (ll.getOrientation() == LinearLayout.HORIZONTAL) {
                for (int i = 0; i < ll.getChildCount(); i++) {
                    View child = ll.getChildAt(i);
                    if (child instanceof Button
                            && child.getLayoutParams()
                                    instanceof LinearLayout.LayoutParams) {
                        LinearLayout.LayoutParams lp =
                                (LinearLayout.LayoutParams)
                                        child.getLayoutParams();
                        if (lp.leftMargin == 0 && i > 0) {
                            lp.leftMargin = dp(v.getContext(), 4);
                        }
                        if (lp.rightMargin == 0
                                && i < ll.getChildCount() - 1) {
                            lp.rightMargin = dp(v.getContext(), 4);
                        }
                        child.setLayoutParams(lp);
                    }
                }
            }
        }
        if (v.isClickable() && v.isEnabled()) {
            pressable(v, 20);
        }
        if (v instanceof TextView && !(v instanceof Button)
                && v.isClickable()) {
            TextView tv = (TextView) v;
            if (tv.getMinHeight() < dp(v.getContext(), 48)) {
                tv.setMinHeight(dp(v.getContext(), 48));
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                polishTree(g.getChildAt(i));
            }
        }
    }

    // ---- motion ----
    /** Gentle fade + rise when a screen's content is (re)built. */
    static void animateIn(View root) {
        if (root == null) return;
        root.setAlpha(0f);
        root.setTranslationY(dp(root.getContext(), 14));
        root.animate().alpha(1f).translationY(0f)
                .setDuration(260)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }
}
