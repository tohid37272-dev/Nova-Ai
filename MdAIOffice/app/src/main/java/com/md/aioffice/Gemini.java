package com.md.aioffice;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Gemini brain (persona chat) + image generation, Md's own key only. */
public final class Gemini {
    private Gemini() {}
    private static final String[] CHAT_MODELS = {
            "gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.5-pro"};
    private static final String IMAGE_MODEL = "gemini-2.5-flash-image";

    public interface Callback { void onResult(String text); } // null = failed
    public interface ImageCallback { void onResult(Bitmap bmp); }

    private static String post(String model, String key, JSONObject body) throws Exception {
        URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/"
                + model + ":generateContent");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(60000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("x-goog-api-key", key.trim());
        byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = conn.getOutputStream()) { os.write(bytes); }
        int code = conn.getResponseCode();
        InputStream in = code >= 200 && code < 300
                ? conn.getInputStream() : conn.getErrorStream();
        if (in == null) return null;
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            int total = 0;
            while ((line = r.readLine()) != null) {
                total += line.length();
                if (total > 8_000_000) break;
                sb.append(line);
            }
        }
        if (code < 200 || code >= 300) return null;
        return sb.toString();
    }

    /** Persona reply for one agent. Background thread; callback on same thread. */
    public static void agentReply(Context ctx, int agent, String bossSaid,
                                  String context, Callback cb) {
        String key = Store.geminiKey(ctx);
        if (key.isEmpty()) { cb.onResult(null); return; }
        new Thread(() -> {
            try {
                String prompt = Agents.personaPrompt(agent)
                        + "\n\nOffice-এর এখনকার তথ্য: " + context
                        + "\n\nBoss বললেন: \"" + bossSaid + "\""
                        + "\nশুধু তোমার মুখের উত্তরটা লেখো, নাম লিখো না।";
                JSONObject body = new JSONObject()
                        .put("contents", new JSONArray().put(new JSONObject()
                                .put("parts", new JSONArray().put(
                                        new JSONObject().put("text", prompt)))))
                        .put("generationConfig", new JSONObject()
                                .put("maxOutputTokens", 300)
                                .put("temperature", 0.9));
                for (String model : CHAT_MODELS) {
                    String resp = post(model, key, body);
                    String text = extractText(resp);
                    if (text != null && !text.trim().isEmpty()) {
                        cb.onResult(text.trim());
                        return;
                    }
                }
                cb.onResult(null);
            } catch (Exception e) {
                cb.onResult(null);
            }
        }).start();
    }

    private static String extractText(String resp) {
        if (resp == null) return null;
        try {
            JSONObject o = new JSONObject(resp);
            JSONArray cands = o.optJSONArray("candidates");
            if (cands == null || cands.length() == 0) return null;
            JSONArray parts = cands.getJSONObject(0)
                    .optJSONObject("content").optJSONArray("parts");
            if (parts == null) return null;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < parts.length(); i++) {
                sb.append(parts.getJSONObject(i).optString("text"));
            }
            return sb.toString();
        } catch (Exception e) { return null; }
    }

    /** Thumbnail background image via Gemini image model. */
    public static void generateImage(Context ctx, String prompt, ImageCallback cb) {
        String key = Store.geminiKey(ctx);
        if (key.isEmpty()) { cb.onResult(null); return; }
        new Thread(() -> {
            try {
                JSONObject body = new JSONObject()
                        .put("contents", new JSONArray().put(new JSONObject()
                                .put("parts", new JSONArray().put(
                                        new JSONObject().put("text", prompt)))))
                        .put("generationConfig", new JSONObject()
                                .put("responseModalities",
                                        new JSONArray().put("IMAGE")));
                String resp = post(IMAGE_MODEL, key, body);
                if (resp == null) { cb.onResult(null); return; }
                JSONObject o = new JSONObject(resp);
                JSONArray cands = o.optJSONArray("candidates");
                JSONArray parts = cands.getJSONObject(0)
                        .optJSONObject("content").optJSONArray("parts");
                for (int i = 0; i < parts.length(); i++) {
                    JSONObject inline = parts.getJSONObject(i).optJSONObject("inlineData");
                    if (inline != null) {
                        byte[] data = Base64.decode(
                                inline.optString("data"), Base64.DEFAULT);
                        cb.onResult(BitmapFactory.decodeByteArray(data, 0, data.length));
                        return;
                    }
                }
                cb.onResult(null);
            } catch (Exception e) {
                cb.onResult(null);
            }
        }).start();
    }

    /** Generic one-shot text (caption, reply draft). Callback null on failure. */
    public static void text(Context ctx, String prompt, Callback cb) {
        String key = Store.geminiKey(ctx);
        if (key.isEmpty()) { cb.onResult(null); return; }
        new Thread(() -> {
            try {
                JSONObject body = new JSONObject()
                        .put("contents", new JSONArray().put(new JSONObject()
                                .put("parts", new JSONArray().put(
                                        new JSONObject().put("text", prompt)))))
                        .put("generationConfig", new JSONObject()
                                .put("maxOutputTokens", 400)
                                .put("temperature", 0.8));
                for (String model : CHAT_MODELS) {
                    String text = extractText(post(model, key, body));
                    if (text != null && !text.trim().isEmpty()) {
                        cb.onResult(text.trim());
                        return;
                    }
                }
                cb.onResult(null);
            } catch (Exception e) {
                cb.onResult(null);
            }
        }).start();
    }
}
