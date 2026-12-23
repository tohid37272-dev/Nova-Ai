package com.md.aioffice;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** Tuktuk: 3 thumbnail options. Gemini image background if key works,
 *  else drawn premium cards. Big Bengali title always burned in. */
public final class Thumb {
    private Thumb() {}
    public static final int W = 1280, H = 720;
    // style: {bg1, bg2, titleColor, badge}
    private static final int[][] STYLES = {
            {0xFF2A0505, 0xFF7A0A0A, 0xFFFFD400},
            {0xFF041A3A, 0xFF0B4D8A, 0xFFFFFFFF},
            {0xFF1A0533, 0xFF5B21B6, 0xFFFFE600}};

    public static Bitmap draw(String title, int style, Bitmap bgImage,
                              boolean biggerText, boolean redTheme) {
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        int[] st = STYLES[Math.abs(style) % STYLES.length];
        if (redTheme) st = new int[]{0xFF330000, 0xFFB3001B, 0xFFFFFF00};
        if (bgImage != null) {
            // center-crop fill
            float scale = Math.max((float) W / bgImage.getWidth(),
                    (float) H / bgImage.getHeight());
            float dw = bgImage.getWidth() * scale, dh = bgImage.getHeight() * scale;
            cv.drawBitmap(bgImage, null,
                    new RectF((W - dw) / 2, (H - dh) / 2, (W + dw) / 2, (H + dh) / 2),
                    new Paint(Paint.FILTER_BITMAP_FLAG));
            Paint dim = new Paint();
            dim.setColor(0x66000000);
            cv.drawRect(0, 0, W, H, dim);
        } else {
            Paint bg = new Paint();
            bg.setShader(new LinearGradient(0, 0, W, H, st[0], st[1], Shader.TileMode.CLAMP));
            cv.drawRect(0, 0, W, H, bg);
            // glow circles
            Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
            glow.setColor(0x33FFFFFF);
            cv.drawCircle(W * 0.82f, H * 0.22f, 190, glow);
            glow.setColor(0x22FFFFFF);
            cv.drawCircle(W * 0.12f, H * 0.88f, 240, glow);
            // diagonal stripes
            Paint stripe = new Paint(Paint.ANTI_ALIAS_FLAG);
            stripe.setColor(0x18FFFFFF);
            stripe.setStrokeWidth(26);
            for (int i = -2; i < 8; i++) {
                cv.drawLine(i * 220, H, i * 220 + 320, 0, stripe);
            }
        }
        // bottom scrim
        Paint scrim = new Paint();
        scrim.setShader(new LinearGradient(0, H * 0.35f, 0, H,
                0x00000000, 0xCC000000, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, W, H, scrim);

        // badge
        Paint badge = new Paint(Paint.ANTI_ALIAS_FLAG);
        badge.setColor(0xFFFF2B40);
        cv.drawRoundRect(new RectF(48, 44, 330, 118), 36, 36, badge);
        Paint badgeText = new Paint(Paint.ANTI_ALIAS_FLAG);
        badgeText.setColor(Color.WHITE);
        badgeText.setTypeface(Typeface.DEFAULT_BOLD);
        badgeText.setTextSize(44);
        cv.drawText("পুরা ভিডিও", 78, 98, badgeText);

        // title, wrapped, huge
        String t = title == null || title.trim().isEmpty() ? "আমার নতুন ভিডিও" : title.trim();
        float size = biggerText ? 150f : 122f;
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTypeface(Typeface.DEFAULT_BOLD);
        List<String> lines;
        while (true) {
            tp.setTextSize(size);
            lines = wrap(tp, t, W - 110);
            if (lines.size() <= 3 || size <= 64) break;
            size -= 12;
        }
        float lineH = size * 1.22f;
        float y = H - 56 - lineH * (lines.size() - 1);
        Paint stroke = new Paint(tp);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(size / 9f);
        stroke.setColor(0xFF000000);
        tp.setColor(st[2]);
        tp.setShadowLayer(18, 0, 8, 0xAA000000);
        for (String line : lines) {
            cv.drawText(line, 56, y, stroke);
            cv.drawText(line, 56, y, tp);
            y += lineH;
        }
        return bmp;
    }

    static List<String> wrap(Paint p, String text, float maxW) {
        List<String> lines = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String word : text.split("\\s+")) {
            String trial = cur.length() == 0 ? word : cur + " " + word;
            if (p.measureText(trial) <= maxW || cur.length() == 0) {
                cur = new StringBuilder(trial);
            } else {
                lines.add(cur.toString());
                cur = new StringBuilder(word);
            }
        }
        if (cur.length() > 0) lines.add(cur.toString());
        if (lines.isEmpty()) lines.add(text);
        return lines;
    }

    /** Save to Pictures/MdAIOffice (MediaStore API29+, app folder before). */
    public static Uri save(Context ctx, Bitmap bmp, String title) {
        String name = Agents.safeFileName(title, "jpg");
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MdAIOffice");
                Uri uri = ctx.getContentResolver().insert(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                if (uri != null) {
                    try (OutputStream os = ctx.getContentResolver().openOutputStream(uri)) {
                        bmp.compress(Bitmap.CompressFormat.JPEG, 92, os);
                    }
                    return uri;
                }
            }
            File dir = new File(ctx.getExternalFilesDir(null), "thumbnails");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, name);
            try (FileOutputStream os = new FileOutputStream(f)) {
                bmp.compress(Bitmap.CompressFormat.JPEG, 92, os);
            }
            return Uri.fromFile(f);
        } catch (Exception e) {
            return null;
        }
    }
}
