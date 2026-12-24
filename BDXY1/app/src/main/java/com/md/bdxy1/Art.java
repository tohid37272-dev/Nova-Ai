package com.md.bdxy1;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

/** Canvas-drawn sprites (rear-view vehicles, buildings, signs) matching previews-v2. */
public final class Art {
    private Art() {}

    public static Paint paint(int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        return p;
    }

    public static void text(Canvas c, String s, float x, float y, float size, int color,
                            Paint.Align align, boolean bold) {
        Paint p = paint(color);
        p.setTextSize(size);
        p.setTextAlign(align);
        if (bold) p.setTypeface(Typeface.DEFAULT_BOLD);
        c.drawText(s, x, y, p);
    }

    public static void textShadow(Canvas c, String s, float x, float y, float size, int color,
                                  Paint.Align align) {
        text(c, s, x + size * 0.045f, y + size * 0.045f, size, 0xAA000000, align, true);
        text(c, s, x, y, size, color, align, true);
    }

    public static void roundRect(Canvas c, float l, float t, float r, float b, float rad, int color) {
        c.drawRoundRect(new RectF(l, t, r, b), rad, rad, paint(color));
    }

    public static void strokeRoundRect(Canvas c, float l, float t, float r, float b, float rad,
                                       int color, float w) {
        Paint p = paint(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(w);
        c.drawRoundRect(new RectF(l, t, r, b), rad, rad, p);
    }

    public static void circle(Canvas c, float x, float y, float r, int color) {
        c.drawCircle(x, y, r, paint(color));
    }

    public static void line(Canvas c, float x1, float y1, float x2, float y2, int color, float w) {
        Paint p = paint(color);
        p.setStrokeWidth(w);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x1, y1, x2, y2, p);
    }

    public static void poly(Canvas c, float[] xs, float[] ys, int color) {
        Path path = new Path();
        path.moveTo(xs[0], ys[0]);
        for (int i = 1; i < xs.length; i++) path.lineTo(xs[i], ys[i]);
        path.close();
        c.drawPath(path, paint(color));
    }

    public static void gradientRect(Canvas c, float l, float t, float r, float b,
                                    int top, int bottom) {
        Paint p = paint(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, t, 0, b, top, bottom, Shader.TileMode.CLAMP));
        c.drawRect(l, t, r, b, p);
    }

    private static int shade(int color, float f) {
        int a = (color >>> 24) & 0xFF;
        int r = Math.min(255, (int) (((color >> 16) & 0xFF) * f));
        int g = Math.min(255, (int) (((color >> 8) & 0xFF) * f));
        int b = Math.min(255, (int) ((color & 0xFF) * f));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    // ---------------------------------------------------------------- vehicles (rear view)
    /** Draws vehicle rear centred cx, wheels at baseY, body width w. kind per Data. */
    public static void vehicleRear(Canvas c, int kind, float cx, float baseY, float w, int color,
                                   float lean) {
        if (w < 4f) return;
        float h;
        switch (kind) {
            case 3: h = w * 1.02f; break;   // bus tall
            case 2: h = w * 1.25f; break;   // motorcycle + rider
            case 0: h = w * 1.28f; break;   // rickshaw canopy
            case 1: h = w * 1.05f; break;   // CNG
            default: h = w * 0.72f;         // car
        }
        c.save();
        c.translate(cx, baseY);
        if (lean != 0f) c.rotate(lean);
        // shadow
        Paint sh = paint(0x55000000);
        c.drawOval(new RectF(-w * 0.56f, -h * 0.045f, w * 0.56f, h * 0.045f), sh);
        switch (kind) {
            case 0: rickshaw(c, w, h, color); break;
            case 1: cng(c, w, h, color); break;
            case 2: motorcycle(c, w, h, color); break;
            case 3: bus(c, w, h, color); break;
            default: car(c, w, h, color); break;
        }
        c.restore();
    }

    private static void wheel(Canvas c, float x, float y, float r) {
        circle(c, x, y, r, 0xFF151515);
        circle(c, x, y, r * 0.45f, 0xFF9E9E9E);
        circle(c, x, y, r * 0.18f, 0xFF424242);
    }

    private static void rickshaw(Canvas c, float w, float h, int color) {
        float hw = w / 2f;
        wheel(c, -hw * 0.82f, -h * 0.06f, w * 0.085f);
        wheel(c, hw * 0.82f, -h * 0.06f, w * 0.085f);
        // decorated back panel (red, peacock art)
        roundRect(c, -hw * 0.88f, -h * 0.52f, hw * 0.88f, -h * 0.05f, w * 0.05f, color);
        roundRect(c, -hw * 0.78f, -h * 0.46f, hw * 0.78f, -h * 0.12f, w * 0.04f, shade(color, 0.72f));
        // peacocks: teal bodies + fan tails
        for (int s = -1; s <= 1; s += 2) {
            float px = s * hw * 0.38f, py = -h * 0.27f;
            for (int i = -2; i <= 2; i++)
                line(c, px, py, px + i * w * 0.045f, py - h * 0.13f, 0xFF00BFA5, w * 0.016f);
            circle(c, px, py, w * 0.055f, 0xFF1565C0);
            circle(c, px, py - h * 0.07f, w * 0.032f, 0xFF00BCD4);
        }
        circle(c, 0, -h * 0.20f, w * 0.045f, 0xFFFFC107);
        text(c, "ঢাকা", 0, -h * 0.085f, w * 0.085f, 0xFFFFFFFF, Paint.Align.CENTER, true);
        // tassels
        int[] tc = {0xFFFF4081, 0xFFFFC107, 0xFF00E5FF, 0xFF76FF03};
        for (int i = 0; i < 9; i++) {
            float tx = -hw * 0.84f + i * hw * 0.21f;
            line(c, tx, -h * 0.05f, tx, -h * 0.005f, tc[i % 4], w * 0.02f);
        }
        // driver (check shirt) + head
        roundRect(c, -w * 0.16f, -h * 0.72f, w * 0.16f, -h * 0.50f, w * 0.05f, 0xFF2E7D32);
        for (int i = 0; i < 3; i++)
            line(c, -w * 0.16f, -h * (0.56f + i * 0.055f), w * 0.16f, -h * (0.56f + i * 0.055f),
                    0x88FFFFFF, w * 0.012f);
        circle(c, 0, -h * 0.775f, w * 0.085f, 0xFF8D5524);
        c.drawArc(new RectF(-w * 0.085f, -h * 0.86f, w * 0.085f, -h * 0.69f), 180, 180, true,
                paint(0xFF1A1A1A));
        // colourful canopy arch
        Paint can = paint(0xFFC62828);
        Path arch = new Path();
        arch.moveTo(-hw * 0.96f, -h * 0.55f);
        arch.quadTo(-hw * 0.98f, -h * 1.02f, 0, -h * 1.0f);
        arch.quadTo(hw * 0.98f, -h * 1.02f, hw * 0.96f, -h * 0.55f);
        arch.quadTo(0, -h * 0.78f, -hw * 0.96f, -h * 0.55f);
        arch.close();
        c.drawPath(arch, can);
        int[] cc = {0xFFFFC107, 0xFF00BCD4, 0xFF76FF03, 0xFFFF4081, 0xFFFF9800};
        for (int row = 0; row < 2; row++)
            for (int i = 0; i < 7; i++) {
                float t = i / 6f;
                float ax = -hw * 0.82f + t * hw * 1.64f;
                float ay = -h * (0.70f + row * 0.11f + 0.10f * (float) Math.sin(t * Math.PI));
                circle(c, ax, ay, w * 0.026f, cc[(i + row) % 5]);
            }
        // driver head/shoulders visible under canopy (preview)
        roundRect(c, -w * 0.17f, -h * 0.68f, w * 0.17f, -h * 0.50f, w * 0.05f, 0xFF2E7D32);
        for (int i = 0; i < 3; i++)
            line(c, -w * 0.17f, -h * (0.55f + i * 0.05f), w * 0.17f, -h * (0.55f + i * 0.05f),
                    0x99FFFFFF, w * 0.012f);
        circle(c, 0, -h * 0.73f, w * 0.085f, 0xFF8D5524);
        c.drawArc(new RectF(-w * 0.085f, -h * 0.815f, w * 0.085f, -h * 0.645f), 180, 180, true,
                paint(0xFF1A1A1A));
        // canopy side tassels
        for (int s = -1; s <= 1; s += 2)
            for (int i = 0; i < 4; i++)
                line(c, s * hw * 0.94f, -h * (0.60f + i * 0.07f), s * hw * 0.94f,
                        -h * (0.55f + i * 0.07f), tc[i % 4], w * 0.018f);
        // number plate
        roundRect(c, -w * 0.13f, -h * 0.045f, w * 0.13f, h * 0.01f, w * 0.015f, 0xFFF5F5F5);
        text(c, "ঢাকা মেট্রো", 0, -h * 0.008f, w * 0.045f, 0xFF212121, Paint.Align.CENTER, true);
    }

    private static void cng(Canvas c, float w, float h, int color) {
        float hw = w / 2f;
        wheel(c, -hw * 0.78f, -h * 0.055f, w * 0.075f);
        wheel(c, hw * 0.78f, -h * 0.055f, w * 0.075f);
        roundRect(c, -hw * 0.92f, -h * 0.88f, hw * 0.92f, -h * 0.06f, w * 0.10f, color);
        roundRect(c, -hw * 0.92f, -h * 0.88f, hw * 0.92f, -h * 0.70f, w * 0.10f, 0xFF6D4C41);
        // rear window + driver silhouette
        roundRect(c, -hw * 0.52f, -h * 0.80f, hw * 0.52f, -h * 0.52f, w * 0.05f, 0xFF263238);
        circle(c, 0, -h * 0.62f, w * 0.075f, 0xFF10181C);
        roundRect(c, -hw * 0.92f, -h * 0.30f, hw * 0.92f, -h * 0.06f, w * 0.04f, shade(color, 0.8f));
        circle(c, -hw * 0.72f, -h * 0.20f, w * 0.045f, 0xFFFF5252);
        circle(c, hw * 0.72f, -h * 0.20f, w * 0.045f, 0xFFFF5252);
        text(c, "CNG", 0, -h * 0.36f, w * 0.11f, 0xFFFFFFFF, Paint.Align.CENTER, true);
        roundRect(c, -w * 0.14f, -h * 0.16f, w * 0.14f, -h * 0.07f, w * 0.015f, 0xFFF5F5F5);
        text(c, "ঢাকা", 0, -h * 0.095f, w * 0.055f, 0xFF212121, Paint.Align.CENTER, true);
    }

    private static void motorcycle(Canvas c, float w, float h, int color) {
        wheel(c, 0, -h * 0.07f, w * 0.16f);
        roundRect(c, -w * 0.20f, -h * 0.42f, w * 0.20f, -h * 0.10f, w * 0.07f, color);
        circle(c, 0, -h * 0.30f, w * 0.05f, 0xFFFF5252);
        roundRect(c, -w * 0.13f, -h * 0.16f, w * 0.13f, -h * 0.08f, w * 0.02f, 0xFFF5F5F5);
        // rider legs + jacket + helmet
        line(c, -w * 0.10f, -h * 0.48f, -w * 0.30f, -h * 0.20f, 0xFF263238, w * 0.11f);
        line(c, w * 0.10f, -h * 0.48f, w * 0.30f, -h * 0.20f, 0xFF263238, w * 0.11f);
        roundRect(c, -w * 0.27f, -h * 0.82f, w * 0.27f, -h * 0.44f, w * 0.09f, 0xFF1565C0);
        line(c, -w * 0.24f, -h * 0.76f, -w * 0.46f, -h * 0.52f, 0xFF1565C0, w * 0.10f);
        line(c, w * 0.24f, -h * 0.76f, w * 0.46f, -h * 0.52f, 0xFF1565C0, w * 0.10f);
        circle(c, 0, -h * 0.92f, w * 0.19f, 0xFFD32F2F);
        c.drawArc(new RectF(-w * 0.19f, -h * 1.11f, w * 0.19f, -h * 0.73f), 200, 140, true,
                paint(0xFFFFFFFF));
    }

    private static void bus(Canvas c, float w, float h, int color) {
        float hw = w / 2f;
        wheel(c, -hw * 0.80f, -h * 0.05f, w * 0.07f);
        wheel(c, hw * 0.80f, -h * 0.05f, w * 0.07f);
        roundRect(c, -hw * 0.96f, -h * 0.98f, hw * 0.96f, -h * 0.05f, w * 0.045f, color);
        roundRect(c, -hw * 0.96f, -h * 0.98f, hw * 0.96f, -h * 0.88f, w * 0.045f, 0xFFFFC107);
        text(c, "মিরপুর ১০", 0, -h * 0.905f, w * 0.075f, 0xFF212121, Paint.Align.CENTER, true);
        // rear window with passengers
        roundRect(c, -hw * 0.82f, -h * 0.85f, hw * 0.82f, -h * 0.58f, w * 0.03f, 0xFF263238);
        int[] skin = {0xFF8D5524, 0xFFC68642, 0xFF6B4423, 0xFFA0662C};
        for (int i = 0; i < 5; i++) {
            float px = -hw * 0.62f + i * hw * 0.31f;
            circle(c, px, -h * 0.68f, w * 0.045f, skin[i % 4]);
            c.drawArc(new RectF(px - w * 0.045f, -h * 0.725f, px + w * 0.045f, -h * 0.635f),
                    180, 180, true, paint(0xFF1A1A1A));
        }
        // ad panel + flag stripe
        roundRect(c, -hw * 0.80f, -h * 0.52f, hw * 0.80f, -h * 0.24f, w * 0.03f, 0xFFFFF8E1);
        circle(c, -hw * 0.55f, -h * 0.38f, w * 0.085f, 0xFF006A4E);
        circle(c, -hw * 0.55f, -h * 0.38f, w * 0.05f, 0xFFF42A41);
        text(c, "গ্রিন লাইন", hw * 0.12f, -h * 0.40f, w * 0.085f, 0xFF2E7D32,
                Paint.Align.CENTER, true);
        text(c, "পরিবহন", hw * 0.12f, -h * 0.30f, w * 0.07f, 0xFF616161,
                Paint.Align.CENTER, true);
        roundRect(c, -hw * 0.96f, -h * 0.20f, hw * 0.96f, -h * 0.05f, w * 0.03f, shade(color, 0.75f));
        roundRect(c, -hw * 0.90f, -h * 0.17f, -hw * 0.68f, -h * 0.09f, w * 0.02f, 0xFFFF5252);
        roundRect(c, hw * 0.68f, -h * 0.17f, hw * 0.90f, -h * 0.09f, w * 0.02f, 0xFFFF5252);
        roundRect(c, -w * 0.13f, -h * 0.15f, w * 0.13f, -h * 0.07f, w * 0.015f, 0xFFF5F5F5);
        text(c, "ঢাকা মেট্রো", 0, -h * 0.095f, w * 0.045f, 0xFF212121, Paint.Align.CENTER, true);
    }

    private static void car(Canvas c, float w, float h, int color) {
        float hw = w / 2f;
        wheel(c, -hw * 0.80f, -h * 0.08f, w * 0.085f);
        wheel(c, hw * 0.80f, -h * 0.08f, w * 0.085f);
        roundRect(c, -hw * 0.98f, -h * 0.62f, hw * 0.98f, -h * 0.07f, w * 0.09f, color);
        // cabin + rear glass
        Path cab = new Path();
        cab.moveTo(-hw * 0.78f, -h * 0.60f);
        cab.lineTo(-hw * 0.58f, -h * 0.98f);
        cab.lineTo(hw * 0.58f, -h * 0.98f);
        cab.lineTo(hw * 0.78f, -h * 0.60f);
        cab.close();
        c.drawPath(cab, paint(shade(color, 0.85f)));
        Path glass = new Path();
        glass.moveTo(-hw * 0.66f, -h * 0.62f);
        glass.lineTo(-hw * 0.50f, -h * 0.92f);
        glass.lineTo(hw * 0.50f, -h * 0.92f);
        glass.lineTo(hw * 0.66f, -h * 0.62f);
        glass.close();
        c.drawPath(glass, paint(0xFF263238));
        roundRect(c, -hw * 0.92f, -h * 0.48f, -hw * 0.58f, -h * 0.36f, w * 0.03f, 0xFFFF5252);
        roundRect(c, hw * 0.58f, -h * 0.48f, hw * 0.92f, -h * 0.36f, w * 0.03f, 0xFFFF5252);
        roundRect(c, -w * 0.15f, -h * 0.34f, w * 0.15f, -h * 0.20f, w * 0.02f, 0xFFF5F5F5);
        text(c, "ঢাকা", 0, -h * 0.245f, w * 0.07f, 0xFF212121, Paint.Align.CENTER, true);
        roundRect(c, -hw * 0.98f, -h * 0.16f, hw * 0.98f, -h * 0.07f, w * 0.03f, shade(color, 0.7f));
    }

    // ---------------------------------------------------------------- roadside
    private static final String[] SIGNS = {
            "চা কফি ক্যাফে", "সিটি সুপার মার্কেট", "হাতিরঝিল রেস্টুরেন্ট", "আড়ং",
            "সিটি কলেজ বুক সেন্টার", "ঢাকা হোটেল", "মোবাইল বাজার", "ফার্মেসি"};
    private static final int[] SIGN_BG = {
            0xFF2E7D32, 0xFF00897B, 0xFFC62828, 0xFFFFC107,
            0xFFFF8F00, 0xFF1565C0, 0xFF6A1B9A, 0xFF00838F};
    private static final int[] BLDG = {
            0xFFEFEBE9, 0xFFFFE0B2, 0xFFD7CCC8, 0xFFCFD8DC, 0xFFF8BBD0, 0xFFC8E6C9};

    /** Building/shop block: base centre x, ground y, width w, height h, seed. */
    public static void building(Canvas c, float cx, float baseY, float w, float h, int seed) {
        if (w < 6f) return;
        int col = BLDG[Math.abs(seed) % BLDG.length];
        roundRect(c, cx - w / 2f, baseY - h, cx + w / 2f, baseY, w * 0.02f, col);
        roundRect(c, cx - w / 2f, baseY - h, cx + w / 2f, baseY - h * 0.94f, w * 0.02f,
                shade(col, 0.75f));
        // windows
        int cols = 3, rows = 4;
        for (int i = 0; i < cols; i++)
            for (int j = 0; j < rows; j++) {
                float wx = cx - w * 0.36f + i * w * 0.30f;
                float wy = baseY - h * 0.86f + j * h * 0.15f;
                roundRect(c, wx, wy, wx + w * 0.17f, wy + h * 0.095f, w * 0.015f,
                        ((seed + i * 7 + j * 13) % 5 == 0) ? 0xFFFFD54F : 0xFF37474F);
            }
        // shop sign at street level
        int si = Math.abs(seed * 3 + 1) % SIGNS.length;
        float sh = h * 0.20f;
        roundRect(c, cx - w * 0.52f, baseY - sh, cx + w * 0.52f, baseY - sh * 0.25f,
                w * 0.02f, SIGN_BG[si]);
        if (w > 46f)
            text(c, SIGNS[si], cx, baseY - sh * 0.42f, Math.min(w * 0.115f, sh * 0.52f),
                    si == 3 ? 0xFFB71C1C : 0xFFFFFFFF, Paint.Align.CENTER, true);
        // awning stripes
        for (int i = 0; i < 6; i++)
            c.drawRect(cx - w * 0.5f + i * w / 6f, baseY - sh * 0.25f,
                    cx - w * 0.5f + (i + 1) * w / 6f, baseY - sh * 0.08f,
                    paint(i % 2 == 0 ? 0xFFD32F2F : 0xFFFFFFFF));
    }

    public static void tree(Canvas c, float cx, float baseY, float s) {
        if (s < 5f) return;
        line(c, cx, baseY, cx, baseY - s * 0.45f, 0xFF5D4037, s * 0.07f);
        circle(c, cx, baseY - s * 0.72f, s * 0.34f, 0xFF2E7D32);
        circle(c, cx - s * 0.24f, baseY - s * 0.55f, s * 0.24f, 0xFF388E3C);
        circle(c, cx + s * 0.24f, baseY - s * 0.55f, s * 0.24f, 0xFF43A047);
        circle(c, cx, baseY - s * 0.88f, s * 0.22f, 0xFF66BB6A);
    }

    public static void lamp(Canvas c, float cx, float baseY, float s, int dir) {
        if (s < 5f) return;
        line(c, cx, baseY, cx, baseY - s, 0xFF455A64, Math.max(1.5f, s * 0.035f));
        line(c, cx, baseY - s, cx + dir * s * 0.34f, baseY - s * 1.02f, 0xFF455A64,
                Math.max(1.5f, s * 0.03f));
        circle(c, cx + dir * s * 0.36f, baseY - s * 1.02f, s * 0.055f, 0xFFFFF59D);
    }

    /** Blue place signboard like preview "হাতিরঝিল Hatirjheel Lake". */
    public static void signBoard(Canvas c, float cx, float baseY, float w, String bn, String en) {
        if (w < 8f) return;
        float h = w * 0.62f;
        line(c, cx - w * 0.3f, baseY, cx - w * 0.3f, baseY - h * 0.45f, 0xFF607D8B, w * 0.035f);
        line(c, cx + w * 0.3f, baseY, cx + w * 0.3f, baseY - h * 0.45f, 0xFF607D8B, w * 0.035f);
        roundRect(c, cx - w / 2f, baseY - h, cx + w / 2f, baseY - h * 0.38f, w * 0.04f, 0xFF1565C0);
        strokeRoundRect(c, cx - w / 2f, baseY - h, cx + w / 2f, baseY - h * 0.38f, w * 0.04f,
                0xFFFFFFFF, Math.max(1f, w * 0.02f));
        if (w > 40f) {
            text(c, bn, cx, baseY - h * 0.72f, w * 0.17f, 0xFFFFFFFF, Paint.Align.CENTER, true);
            text(c, en, cx, baseY - h * 0.50f, w * 0.105f, 0xFFFFFFFF, Paint.Align.CENTER, true);
        }
    }

    /** Gold coin with ৳ like preview. */
    public static void coin(Canvas c, float cx, float cy, float r, float spin) {
        if (r < 2f) return;
        float rx = Math.max(r * 0.22f, r * Math.abs((float) Math.cos(spin)));
        Paint glow = paint(0x55FFC107);
        c.drawOval(new RectF(cx - r * 1.5f, cy - r * 1.5f, cx + r * 1.5f, cy + r * 1.5f), glow);
        c.drawOval(new RectF(cx - rx, cy - r, cx + rx, cy + r), paint(0xFFFFC107));
        c.drawOval(new RectF(cx - rx * 0.78f, cy - r * 0.78f, cx + rx * 0.78f, cy + r * 0.78f),
                paint(0xFFFFD54F));
        if (rx > r * 0.5f && r > 9f)
            text(c, "৳", cx, cy + r * 0.36f, r * 0.95f, 0xFF8D6E00, Paint.Align.CENTER, true);
    }

    /** Bangladesh flag mini. */
    public static void flag(Canvas c, float x, float y, float w) {
        float h = w * 0.6f;
        roundRect(c, x, y, x + w, y + h, w * 0.06f, 0xFF006A4E);
        circle(c, x + w * 0.45f, y + h / 2f, h * 0.32f, 0xFFF42A41);
    }
}
