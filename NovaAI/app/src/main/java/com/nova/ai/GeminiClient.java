package com.nova.ai;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import android.util.Base64;
import java.io.ByteArrayOutputStream;

/** Small Gemini API client (chat + vision) with clear Bengali error messages. */
public class GeminiClient {

    public static class ApiException extends Exception {
        public ApiException(String msg) { super(msg); }
    }

    public static String ask(String key, String model, String systemPrompt, String userText) throws Exception {
        return ask(null, key, model, systemPrompt, userText);
    }

    public static String ask(android.content.Context ctx, String key, String model,
                             String systemPrompt, String userText) throws Exception {
        JSONArray parts = new JSONArray().put(new JSONObject().put("text", userText == null ? "" : userText));
        return callWithFallback(ctx, key, model, parts, systemPrompt);
    }

    public static String askWithImage(String key, String model, String prompt, String base64Jpeg) throws Exception {
        return askWithImage(null, key, model, prompt, base64Jpeg);
    }

    public static String askWithImage(android.content.Context ctx, String key, String model,
                                      String prompt, String base64Jpeg) throws Exception {
        JSONArray parts = new JSONArray()
                .put(new JSONObject().put("text", prompt))
                .put(new JSONObject().put("inline_data", new JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", base64Jpeg)));
        return callWithFallback(ctx, key, model, parts, "");
    }

    public static String askWithAudio(android.content.Context ctx, String key, String model,
                                      String prompt, String base64Audio, String mime) throws Exception {
        JSONArray parts = new JSONArray()
                .put(new JSONObject().put("text", prompt))
                .put(new JSONObject().put("inline_data", new JSONObject()
                        .put("mime_type", mime == null ? "audio/mp4" : mime)
                        .put("data", base64Audio)));
        return callWithFallback(ctx, key, model, parts, "Transcribe exactly. Reply only transcript.");
    }

    /**
     * v3.6: if the chosen model is gone (404 / not found), automatically
     * retry the next known model and save the one that works, so a dead
     * model name never breaks NOVA again.
     */
    private static String callWithFallback(android.content.Context ctx, String key,
                                           String model, JSONArray parts, String systemPrompt) throws Exception {
        java.util.List<String> tries = new java.util.ArrayList<>();
        if (model != null && !model.trim().isEmpty()
                && !model.trim().startsWith("gemini-2.0")) tries.add(model.trim());
        for (String m : SettingsActivity.MODELS) if (!tries.contains(m) && tries.size() < 3) tries.add(m);
        Exception last = null;
        for (String m : tries) {
            try {
                String out = call(key, m, parts, systemPrompt);
                SettingsActivity.saveWorkingModel(ctx, m);
                return out;
            } catch (ApiException e) {
                last = e;
                String msg = e.getMessage() == null ? "" : e.getMessage().toLowerCase();
                boolean modelGone = msg.contains("404") || msg.contains("not found")
                        || msg.contains("no longer available") || msg.contains("not supported");
                if (!modelGone) throw e;
            }
        }
        throw last != null ? last : new ApiException("AI মডেল পাওয়া গেল না।");
    }

    private static String validModel(String model) throws Exception {
        String m = model == null ? "" : model.trim();
        if (!m.matches("[A-Za-z0-9._-]{3,80}")) throw new ApiException("AI model-এর নাম ঠিক নেই। Settings-এ model দেখো।");
        return m;
    }
    private static String readBounded(InputStream stream, int maxBytes) throws Exception {
        if (stream == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        try {
            while ((n = stream.read(buf)) > 0) {
                if (out.size() + n > maxBytes) throw new ApiException("AI উত্তর অনেক বড় হয়ে গেছে, আবার চেষ্টা করো।");
                out.write(buf, 0, n);
            }
        } finally { try { stream.close(); } catch (Exception ignored) { } }
        return out.toString("UTF-8");
    }
    private static String serverMessage(String text) {
        try { return new JSONObject(text).optJSONObject("error") == null ? "" : new JSONObject(text).getJSONObject("error").optString("message"); }
        catch (Exception e) { return ""; }
    }
    private static String call(String key, String model, JSONArray parts, String systemPrompt) throws Exception {
        if (key == null || key.trim().isEmpty()) throw new ApiException("Gemini API key নেই। Settings-এ key বসাও।");
        String m = validModel(model);
        URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/" + m + ":generateContent");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        try {
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("x-goog-api-key", key.trim());
            conn.setDoOutput(true);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(45000);
            JSONObject body = new JSONObject().put("contents",
                    new JSONArray().put(new JSONObject().put("role", "user").put("parts", parts)))
                    .put("generationConfig", new JSONObject()
                            .put("maxOutputTokens", 2048)
                            .put("temperature", 0.7));
            if (systemPrompt != null && !systemPrompt.trim().isEmpty()) {
                body.put("systemInstruction", new JSONObject().put("parts",
                        new JSONArray().put(new JSONObject().put("text", systemPrompt))));
            }
            OutputStream os = conn.getOutputStream();
            try { os.write(body.toString().getBytes("UTF-8")); } finally { os.close(); }
            int code = conn.getResponseCode();
            String response = readBounded(code == 200 ? conn.getInputStream() : conn.getErrorStream(), 2_000_000);
            if (code != 200) {
                String serverMsg = serverMessage(response);
                String low = serverMsg.toLowerCase(java.util.Locale.ROOT);
                if (code == 429) throw new ApiException("Gemini quota/rate limit শেষ (429)। একটু পরে আবার চেষ্টা করো। " + serverMsg);
                if (code == 503) throw new ApiException("সার্ভারে সমস্যা (503): মডেলটা এখন খুব ব্যস্ত। একটু পরে আবার চেষ্টা করো। " + serverMsg);
                if ((code == 400 || code == 401 || code == 403) && low.contains("api key")) {
                    throw new ApiException("API key ঠিক নেই (" + code + ")। Settings-এ key আবার দেখে বসাও।");
                }
                throw new ApiException("সার্ভারে সমস্যা (" + code + "): " + serverMsg);
            }
            JSONObject res = new JSONObject(response);
            JSONObject feedback = res.optJSONObject("promptFeedback");
            if (feedback != null && feedback.has("blockReason")) {
                throw new ApiException("দুঃখিত, এই অনুরোধটা AI safety-তে আটকে গেছে। অন্যভাবে বলো।");
            }
            JSONArray candidates = res.optJSONArray("candidates");
            if (candidates == null || candidates.length() == 0) {
                throw new ApiException("AI কোনো উত্তর দিল না। আবার চেষ্টা করো।");
            }
            JSONObject cand = candidates.optJSONObject(0);
            if (cand == null) throw new ApiException("AI উত্তর পড়তে পারলাম না।");
            JSONObject content = cand.optJSONObject("content");
            JSONArray outParts = content == null ? null : content.optJSONArray("parts");
            StringBuilder text = new StringBuilder();
            if (outParts != null) {
                for (int i = 0; i < outParts.length(); i++) {
                    JSONObject part = outParts.optJSONObject(i);
                    if (part != null) text.append(part.optString("text"));
                }
            }
            String out = text.toString().trim();
            if (out.isEmpty()) throw new ApiException("AI খালি উত্তর দিল। আবার চেষ্টা করো।");
            if ("MAX_TOKENS".equals(cand.optString("finishReason"))) out = cleanTruncated(out);
            return out;
        } finally { conn.disconnect(); }
    }

    /**
     * If the model still ran out of budget, trim to the last
     * complete sentence instead of speaking a cut-off fragment.
     * Pure function — harness-tested.
     */
    public static String cleanTruncated(String text) {
        if (text == null) return "";
        String t = text.trim();
        if (t.isEmpty()) return t;
        char last = t.charAt(t.length() - 1);
        if (last == '।' || last == '.' || last == '!' || last == '?'
                || last == '…' || last == '"') {
            return t;
        }
        int cut = Math.max(t.lastIndexOf('।'),
                Math.max(t.lastIndexOf('.'),
                        Math.max(t.lastIndexOf('!'),
                                t.lastIndexOf('?'))));
        if (cut >= 8 && cut > t.length() * 0.2) return t.substring(0, cut + 1).trim();
        return t + "…";
    }

    public static class ImageResult {
        public byte[] bytes;
        public String mime;
        public String text;
    }

    /**
     * v3.2 image generation with the user's own Gemini key.
     * Tries current image models; clear Bengali error if the key/model
     * does not support image generation (quota/billing/access).
     */
    public static ImageResult generateImage(String key, String prompt) throws Exception {
        String[] models = {"gemini-2.5-flash-image"};
        Exception last = null;
        for (String model : models) {
            try {
                return generateImageWithModel(key, model, prompt);
            } catch (ApiException e) {
                last = e;
                String m = e.getMessage() == null ? "" : e.getMessage().toLowerCase();
                // Only try the next model for model/access problems.
                if (!(m.contains("404") || m.contains("400") || m.contains("403")
                        || m.contains("not found") || m.contains("not supported")
                        || m.contains("permission"))) {
                    throw e;
                }
            }
        }
        throw new ApiException("ছবি বানানো গেল না। তোমার Gemini key/model-এ image generation "
                + "চালু নাও থাকতে পারে (quota/billing/access লাগতে পারে)। "
                + "Google AI Studio-তে key-টা দেখো। শেষ error: "
                + (last == null ? "" : last.getMessage()));
    }

    private static ImageResult generateImageWithModel(String key, String model,
                                                      String prompt) throws Exception {
        if (key == null || key.trim().isEmpty()) throw new ApiException("Gemini API key নেই। Settings-এ key বসাও।");
        URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/"
                + validModel(model) + ":generateContent");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("x-goog-api-key", key.trim());
        conn.setDoOutput(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(90000);
        JSONObject body = new JSONObject()
                .put("contents", new JSONArray().put(new JSONObject().put("parts",
                        new JSONArray().put(new JSONObject().put("text", prompt)))))
                .put("generationConfig", new JSONObject().put("responseModalities",
                        new JSONArray().put("TEXT").put("IMAGE")));
        OutputStream os = conn.getOutputStream();
        os.write(body.toString().getBytes("UTF-8"));
        os.close();
        int code = conn.getResponseCode();
        InputStream stream = code == 200 ? conn.getInputStream() : conn.getErrorStream();
        String text;
        try { text = readBounded(stream, 20_000_000); }
        finally { conn.disconnect(); }
        if (code != 200) {
            String serverMsg = "";
            try {
                serverMsg = new JSONObject(text).getJSONObject("error").optString("message");
            } catch (Exception ignored) { }
            throw new ApiException("সার্ভারে সমস্যা (" + code + "): " + serverMsg);
        }
        JSONObject res = new JSONObject(text);
        JSONArray candidates = res.optJSONArray("candidates");
        if (candidates == null || candidates.length() == 0) throw new ApiException("মডেল ছবি ফেরত দিল না।");
        JSONObject cand = candidates.optJSONObject(0);
        JSONObject content = cand == null ? null : cand.optJSONObject("content");
        JSONArray parts = content == null ? null : content.optJSONArray("parts");
        if (parts == null) throw new ApiException("মডেল ছবি ফেরত দিল না।");
        ImageResult out = new ImageResult();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.optJSONObject(i);
            if (part == null) continue;
            if (part.has("text")) sb.append(part.optString("text"));
            JSONObject inline = part.optJSONObject("inlineData");
            if (inline == null) inline = part.optJSONObject("inline_data");
            if (inline != null && inline.has("data")) {
                out.mime = inline.optString("mimeType",
                        inline.optString("mime_type", "image/png"));
                String data = inline.optString("data", "");
                if (data.length() > 20_000_000) throw new ApiException("ছবিটা অনেক বড়।");
                out.bytes = Base64.decode(data, Base64.DEFAULT);
            }
        }
        out.text = sb.toString().trim();
        if (out.bytes == null) {
            throw new ApiException("মডেল ছবি ফেরত দিল না"
                    + (out.text.isEmpty() ? "।" : ": " + out.text));
        }
        return out;
    }
}
