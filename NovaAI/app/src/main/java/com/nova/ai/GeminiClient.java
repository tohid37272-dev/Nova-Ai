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
        JSONArray parts = new JSONArray().put(new JSONObject().put("text", systemPrompt + "\n\nUser: " + userText));
        return callWithFallback(ctx, key, model, parts);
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
        return callWithFallback(ctx, key, model, parts);
    }

    /**
     * v3.6: if the chosen model is gone (404 / not found), automatically
     * retry the next known model and save the one that works, so a dead
     * model name never breaks NOVA again.
     */
    private static String callWithFallback(android.content.Context ctx, String key,
                                           String model, JSONArray parts) throws Exception {
        java.util.List<String> tries = new java.util.ArrayList<>();
        if (model != null && !model.trim().isEmpty()
                && !model.trim().startsWith("gemini-2.0")) tries.add(model.trim());
        for (String m : SettingsActivity.MODELS) if (!tries.contains(m)) tries.add(m);
        Exception last = null;
        for (String m : tries) {
            try {
                String out = call(key, m, parts);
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

    private static String call(String key, String model, JSONArray parts) throws Exception {
        URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent?key=" + key);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setDoOutput(true);
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(60000);

        // v4.5: explicit output budget. Without it, thinking models
        // could spend the default budget and replies arrived cut
        // mid-sentence ("আরে দোস্ত! এমন"). 2048 tokens is plenty for
        // a spoken reply and keeps sentences complete.
        JSONObject body = new JSONObject().put("contents",
                new JSONArray().put(new JSONObject().put("parts", parts)))
                .put("generationConfig", new JSONObject()
                        .put("maxOutputTokens", 2048)
                        .put("temperature", 0.7));
        OutputStream os = conn.getOutputStream();
        os.write(body.toString().getBytes("UTF-8"));
        os.close();

        int code = conn.getResponseCode();
        InputStream stream = code == 200 ? conn.getInputStream() : conn.getErrorStream();
        BufferedReader br = new BufferedReader(new InputStreamReader(stream, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);

        if (code != 200) {
            String serverMsg = "";
            try {
                serverMsg = new JSONObject(sb.toString()).getJSONObject("error").optString("message");
            } catch (Exception ignored) { }
            if (code == 503) {
                throw new ApiException("সার্ভারে সমস্যা (503): মডেলটা এখন খুব ব্যস্ত। " +
                        "একটু পরে আবার চেষ্টা করো, অথবা সেটিংসে মডেল বদলে " + SettingsActivity.DEFAULT_MODEL + " দাও। " + serverMsg);
            }
            if (code == 400 && serverMsg.toLowerCase().contains("api key")) {
                throw new ApiException("API key ঠিক নেই (400)। সেটিংসে key আবার দেখে বসাও।");
            }
            throw new ApiException("সার্ভারে সমস্যা (" + code + "): " + serverMsg);
        }

        JSONObject res = new JSONObject(sb.toString());
        JSONObject cand = res.getJSONArray("candidates").getJSONObject(0);
        StringBuilder text = new StringBuilder();
        JSONArray outParts = cand.getJSONObject("content")
                .optJSONArray("parts");
        if (outParts != null) {
            for (int i = 0; i < outParts.length(); i++) {
                JSONObject part = outParts.optJSONObject(i);
                if (part != null) text.append(part.optString("text"));
            }
        }
        String out = text.toString().trim();
        if ("MAX_TOKENS".equals(cand.optString("finishReason"))) {
            out = cleanTruncated(out);
        }
        return out;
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
        String[] models = {"gemini-2.5-flash-image",
                "gemini-2.5-flash-image"};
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
        URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/"
                + model + ":generateContent?key=" + key);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setDoOutput(true);
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(120000);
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
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = stream.read(buf)) > 0) baos.write(buf, 0, n);
        String text = baos.toString("UTF-8");
        if (code != 200) {
            String serverMsg = "";
            try {
                serverMsg = new JSONObject(text).getJSONObject("error").optString("message");
            } catch (Exception ignored) { }
            throw new ApiException("সার্ভারে সমস্যা (" + code + "): " + serverMsg);
        }
        JSONObject res = new JSONObject(text);
        JSONArray parts = res.getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts");
        ImageResult out = new ImageResult();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.getJSONObject(i);
            if (part.has("text")) sb.append(part.optString("text"));
            JSONObject inline = part.optJSONObject("inlineData");
            if (inline == null) inline = part.optJSONObject("inline_data");
            if (inline != null && inline.has("data")) {
                out.mime = inline.optString("mimeType",
                        inline.optString("mime_type", "image/png"));
                out.bytes = Base64.decode(inline.getString("data"), Base64.DEFAULT);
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
