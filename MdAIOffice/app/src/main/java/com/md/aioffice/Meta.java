package com.md.aioffice;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure Meta Graph API logic (no Android imports, harness-testable):
 * OAuth URL + redirect parsing, tiny JSON parser, Page/IG selection,
 * posts/media/comments/insights parsing, reply payloads, approval +
 * rate-limit gates and simple Bengali error mapping.
 *
 * Scope: Md's OWN Facebook Page + its linked Instagram professional
 * account only (Standard Access). No App Secret is ever used or stored:
 * implicit token flow (response_type=token), token only in private prefs.
 */
public final class Meta {
    private Meta() {}

    public static final String REDIRECT_URI = "mdaioffice://auth";
    public static final String GRAPH = "https://graph.facebook.com/v21.0";
    public static final String GRAPH_VIDEO = "https://graph-video.facebook.com/v21.0";
    public static final String DIALOG = "https://www.facebook.com/v21.0/dialog/oauth";

    public static final String[] SCOPES = {
            "pages_show_list", "pages_read_engagement", "pages_read_user_content",
            "pages_manage_posts", "pages_manage_engagement", "publish_video",
            "read_insights", "instagram_basic", "instagram_content_publish",
            "instagram_manage_comments", "instagram_manage_insights"};

    public static String scopeCsv() {
        StringBuilder b = new StringBuilder();
        for (String s : SCOPES) {
            if (b.length() > 0) b.append(',');
            b.append(s);
        }
        return b.toString();
    }

    public static boolean validAppId(String appId) {
        return appId != null && appId.trim().matches("[0-9]{8,20}");
    }

    /** Facebook Login dialog URL, implicit token flow (no server/secret). */
    public static String oauthUrl(String appId, String state) {
        return DIALOG
                + "?client_id=" + enc(appId == null ? "" : appId.trim())
                + "&redirect_uri=" + enc(REDIRECT_URI)
                + "&response_type=token"
                + "&scope=" + enc(scopeCsv())
                + "&state=" + enc(state == null ? "" : state);
    }

    public static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return "";
        }
    }

    public static String dec(String s) {
        try {
            return URLDecoder.decode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return s == null ? "" : s;
        }
    }

    // ---------------- OAuth redirect ----------------
    public static final class Redirect {
        public String token = "";
        public long expiresInSec = 0;
        public String state = "";
        public String error = "";
        public String errorDescription = "";
        public boolean ok() { return !token.isEmpty() && error.isEmpty(); }
    }

    /** Parse mdaioffice://auth#access_token=...&expires_in=... (or ?error=...). */
    public static Redirect parseRedirect(String url) {
        Redirect r = new Redirect();
        if (url == null) { r.error = "empty"; return r; }
        String frag = "";
        int hash = url.indexOf('#');
        int q = url.indexOf('?');
        if (hash >= 0) frag = url.substring(hash + 1);
        else if (q >= 0) frag = url.substring(q + 1);
        // error may arrive in query while token would be in fragment
        String both = frag;
        if (hash >= 0 && q >= 0 && q < hash) {
            both = url.substring(q + 1, hash) + "&" + frag;
        }
        for (String pair : both.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            String k = dec(pair.substring(0, eq));
            String v = dec(pair.substring(eq + 1));
            switch (k) {
                case "access_token": r.token = v; break;
                case "expires_in":
                    try { r.expiresInSec = Long.parseLong(v.trim()); }
                    catch (NumberFormatException ignored) { r.expiresInSec = 0; }
                    break;
                case "state": r.state = v; break;
                case "error": r.error = v; break;
                case "error_description": r.errorDescription = v; break;
                case "error_reason":
                    if (r.error.isEmpty()) r.error = v;
                    break;
                default: break;
            }
        }
        if (r.token.isEmpty() && r.error.isEmpty()) r.error = "no_token";
        return r;
    }

    public static boolean tokenExpired(long expiryMillis, long nowMillis) {
        return expiryMillis > 0 && nowMillis >= expiryMillis;
    }

    /** Human Bengali expiry line; never shows the token itself. */
    public static String expiryBn(long expiryMillis, long nowMillis) {
        if (expiryMillis <= 0) return "মেয়াদ জানা নাই";
        if (tokenExpired(expiryMillis, nowMillis)) {
            return "মেয়াদ শেষ — আবার Connect করুন Boss";
        }
        long mins = (expiryMillis - nowMillis) / 60000L;
        if (mins < 60) return "আর প্রায় " + Math.max(1, mins) + " মিনিট চলবে";
        long hours = mins / 60;
        if (hours < 48) return "আর প্রায় " + hours + " ঘণ্টা চলবে";
        return "আর প্রায় " + (hours / 24) + " দিন চলবে";
    }

    // ---------------- tiny JSON parser ----------------
    // Map<String,Object> / List<Object> / String / Double / Boolean / null.
    public static Object parseJson(String s) {
        if (s == null) return null;
        int[] p = {0};
        Object v = readValue(s, p);
        return v;
    }

    private static void skipWs(String s, int[] p) {
        while (p[0] < s.length()) {
            char c = s.charAt(p[0]);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') p[0]++;
            else break;
        }
    }

    private static Object readValue(String s, int[] p) {
        skipWs(s, p);
        if (p[0] >= s.length()) return null;
        char c = s.charAt(p[0]);
        if (c == '{') {
            p[0]++;
            Map<String, Object> m = new LinkedHashMap<>();
            skipWs(s, p);
            if (p[0] < s.length() && s.charAt(p[0]) == '}') { p[0]++; return m; }
            while (p[0] < s.length()) {
                skipWs(s, p);
                String key = readString(s, p);
                skipWs(s, p);
                if (p[0] < s.length() && s.charAt(p[0]) == ':') p[0]++;
                m.put(key, readValue(s, p));
                skipWs(s, p);
                if (p[0] < s.length() && s.charAt(p[0]) == ',') { p[0]++; continue; }
                if (p[0] < s.length() && s.charAt(p[0]) == '}') p[0]++;
                break;
            }
            return m;
        }
        if (c == '[') {
            p[0]++;
            List<Object> list = new ArrayList<>();
            skipWs(s, p);
            if (p[0] < s.length() && s.charAt(p[0]) == ']') { p[0]++; return list; }
            while (p[0] < s.length()) {
                list.add(readValue(s, p));
                skipWs(s, p);
                if (p[0] < s.length() && s.charAt(p[0]) == ',') { p[0]++; continue; }
                if (p[0] < s.length() && s.charAt(p[0]) == ']') p[0]++;
                break;
            }
            return list;
        }
        if (c == '"') return readString(s, p);
        if (s.startsWith("true", p[0])) { p[0] += 4; return Boolean.TRUE; }
        if (s.startsWith("false", p[0])) { p[0] += 5; return Boolean.FALSE; }
        if (s.startsWith("null", p[0])) { p[0] += 4; return null; }
        int start = p[0];
        while (p[0] < s.length()
                && "-+0123456789.eE".indexOf(s.charAt(p[0])) >= 0) p[0]++;
        try {
            return Double.parseDouble(s.substring(start, p[0]));
        } catch (Exception e) {
            return null;
        }
    }

    private static String readString(String s, int[] p) {
        StringBuilder b = new StringBuilder();
        if (p[0] >= s.length() || s.charAt(p[0]) != '"') return "";
        p[0]++;
        while (p[0] < s.length()) {
            char c = s.charAt(p[0]++);
            if (c == '"') break;
            if (c == '\\' && p[0] < s.length()) {
                char e = s.charAt(p[0]++);
                switch (e) {
                    case 'n': b.append('\n'); break;
                    case 't': b.append('\t'); break;
                    case 'r': b.append('\r'); break;
                    case 'b': b.append('\b'); break;
                    case 'f': b.append('\f'); break;
                    case 'u':
                        if (p[0] + 4 <= s.length()) {
                            try {
                                b.append((char) Integer.parseInt(
                                        s.substring(p[0], p[0] + 4), 16));
                            } catch (NumberFormatException ignored) {}
                            p[0] += 4;
                        }
                        break;
                    default: b.append(e); break;
                }
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> asMap(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    @SuppressWarnings("unchecked")
    public static List<Object> asList(Object o) {
        return o instanceof List ? (List<Object>) o : null;
    }

    public static String str(Map<String, Object> m, String key) {
        if (m == null) return "";
        Object v = m.get(key);
        if (v == null) return "";
        if (v instanceof Double) {
            double d = (Double) v;
            return d == Math.floor(d) ? String.valueOf((long) d) : String.valueOf(d);
        }
        return String.valueOf(v);
    }

    public static long num(Map<String, Object> m, String key) {
        if (m == null) return -1;
        Object v = m.get(key);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try { return Long.parseLong(((String) v).trim()); }
            catch (NumberFormatException e) { return -1; }
        }
        return -1;
    }

    // ---------------- Graph error -> simple Bengali ----------------
    public static final class ApiError {
        public int code = 0;
        public int subcode = 0;
        public String message = "";
        public String type = "";
        public boolean has() { return code != 0 || !message.isEmpty(); }
    }

    public static ApiError extractError(String json) {
        ApiError e = new ApiError();
        Map<String, Object> root = asMap(parseJson(json));
        Map<String, Object> err = root == null ? null : asMap(root.get("error"));
        if (err != null) {
            e.code = (int) Math.max(0, num(err, "code"));
            e.subcode = (int) Math.max(0, num(err, "error_subcode"));
            e.message = str(err, "message");
            e.type = str(err, "type");
        }
        return e;
    }

    /** Simple Bengali next step for a Graph error. Never includes tokens. */
    public static String errorBn(int code, int subcode, String message) {
        String m = message == null ? "" : message.toLowerCase(Locale.ROOT);
        if (code == -1 || m.contains("network") || m.contains("timeout")
                || m.contains("unable to resolve")) {
            return "ইন্টারনেট পেলাম না Boss। Net চালু করে আবার চেষ্টা করুন।";
        }
        if (code == 190 || subcode == 463 || subcode == 467
                || m.contains("session has expired")
                || m.contains("access token") && m.contains("expired")) {
            return "Connect-এর মেয়াদ শেষ হয়ে গেছে Boss। "
                    + "\"🔗 Facebook + Instagram Connect করো\" আবার চাপুন, "
                    + "এক মিনিটেই ঠিক হয়ে যাবে।";
        }
        if (code == 4 || code == 17 || code == 32 || code == 613
                || m.contains("rate limit") || m.contains("too many")) {
            return "Meta একটু থামতে বলছে Boss (বেশি request হয়ে গেছে)। "
                    + "কিছুক্ষণ পরে আবার চেষ্টা করুন।";
        }
        if (code == 368 || m.contains("spam") || m.contains("blocked")) {
            return "Meta সাময়িকভাবে এই কাজটা আটকে দিয়েছে Boss "
                    + "(spam সন্দেহ)। আজ আর reply পাঠাব না, কাল আবার দেখব।";
        }
        if (m.contains("instagram") && (m.contains("not") || m.contains("no ")
                || m.contains("business") || m.contains("professional"))) {
            return "Instagram account-টা Page-এর সঙ্গে যুক্ত নাই অথবা "
                    + "Creator/Business করা নাই Boss। Instagram app > "
                    + "Settings > Account type থেকে Creator করুন, তারপর "
                    + "Facebook Page-এর সঙ্গে link করে আবার Connect করুন।";
        }
        if (code == 200 || code == 10 || code == 3 || code == 299
                || m.contains("permission") || m.contains("not authorized")
                || m.contains("requires")) {
            return "এই কাজের অনুমতি Meta দেয় নাই Boss। Connect করার সময় "
                    + "সব অনুমতিতে টিক দিয়ে আবার Connect করুন। তাতেও না হলে "
                    + "Meta developer app-এ ওই permission যোগ করা আছে কিনা "
                    + "দেখতে হবে।";
        }
        if (code == 100) {
            return "Meta এই তথ্যটা দিল না Boss। Page/Instagram ঠিকমতো "
                    + "link করা আছে কিনা দেখুন, তারপর আবার Connect করুন।";
        }
        if (code == 803 || code == 33 || m.contains("does not exist")) {
            return "ওই post/comment-টা খুঁজে পেলাম না Boss, হয়তো মুছে গেছে। "
                    + "তালিকা আবার টেনে নিন।";
        }
        return "কাজটা হলো না Boss। একটু পরে আবার চেষ্টা করুন। "
                + "বারবার হলে আবার Connect করে দেখুন।";
    }

    public static String errorBn(ApiError e) {
        return e == null ? errorBn(0, 0, "") : errorBn(e.code, e.subcode, e.message);
    }

    // ---------------- Page / IG selection ----------------
    public static final class PageInfo {
        public String id = "", name = "", accessToken = "";
        public String igId = "", igUsername = "";
        public String label() {
            return name.isEmpty() ? ("Page " + id) : name;
        }
    }

    /** Parse GET /me/accounts (data[]: id, name, access_token, instagram...). */
    public static List<PageInfo> parsePages(String json) {
        List<PageInfo> out = new ArrayList<>();
        Map<String, Object> root = asMap(parseJson(json));
        List<Object> data = root == null ? null : asList(root.get("data"));
        if (data == null) return out;
        for (Object o : data) {
            Map<String, Object> m = asMap(o);
            if (m == null) continue;
            PageInfo p = new PageInfo();
            p.id = str(m, "id");
            p.name = str(m, "name");
            p.accessToken = str(m, "access_token");
            Map<String, Object> ig = asMap(m.get("instagram_business_account"));
            if (ig != null) {
                p.igId = str(ig, "id");
                p.igUsername = str(ig, "username");
            }
            if (!p.id.isEmpty()) out.add(p);
        }
        return out;
    }

    /** Preferred page if still present, else the only/first page, else null. */
    public static PageInfo choosePage(List<PageInfo> pages, String preferredId) {
        if (pages == null || pages.isEmpty()) return null;
        if (preferredId != null && !preferredId.isEmpty()) {
            for (PageInfo p : pages) if (preferredId.equals(p.id)) return p;
        }
        return pages.size() == 1 ? pages.get(0) : null; // several: Boss picks
    }

    /** Parse GET /{page-id}?fields=instagram_business_account{id,username}. */
    public static String[] parseIgAccount(String json) {
        Map<String, Object> root = asMap(parseJson(json));
        Map<String, Object> ig = root == null ? null
                : asMap(root.get("instagram_business_account"));
        if (ig == null || str(ig, "id").isEmpty()) return new String[]{"", ""};
        return new String[]{str(ig, "id"), str(ig, "username")};
    }

    // ---------------- posts / media / insights ----------------
    public static final class PostInfo {
        public String id = "", title = "", created = "", permalink = "";
        public long views = -1, likes = -1, comments = -1, reach = -1;
        public String label() {
            String t = title == null ? "" : title.trim();
            if (t.length() > 70) t = t.substring(0, 70) + "…";
            return t.isEmpty() ? "(caption নাই)" : t;
        }
    }

    /** Insights edge value for one metric, or -1. Handles values[] shapes. */
    public static long insightValue(Object insightsObj, String metric) {
        Map<String, Object> ins = asMap(insightsObj);
        List<Object> data = ins == null ? null : asList(ins.get("data"));
        if (data == null) return -1;
        long best = -1;
        for (Object o : data) {
            Map<String, Object> m = asMap(o);
            if (m == null || !metric.equals(str(m, "name"))) continue;
            List<Object> values = asList(m.get("values"));
            if (values != null) {
                for (Object v : values) {
                    Map<String, Object> vm = asMap(v);
                    long n = vm == null ? -1 : num(vm, "value");
                    if (n > best) best = n;
                }
            }
            long total = num(m, "total_value");
            if (total > best) best = total;
            Map<String, Object> tv = asMap(m.get("total_value"));
            if (tv != null) {
                long n = num(tv, "value");
                if (n > best) best = n;
            }
        }
        return best;
    }

    public static long insightValueFromJson(String json, String metric) {
        Map<String, Object> root = asMap(parseJson(json));
        if (root == null) return -1;
        // insights endpoint root itself is {data:[...]}
        return insightValue(root, metric);
    }

    /** First present metric value from an insights response, else -1. */
    public static long firstInsight(String json, String... metrics) {
        for (String metric : metrics) {
            long v = insightValueFromJson(json, metric);
            if (v >= 0) return v;
        }
        return -1;
    }

    private static long summaryCount(Map<String, Object> m, String key) {
        Map<String, Object> edge = asMap(m.get(key));
        Map<String, Object> summary = edge == null ? null : asMap(edge.get("summary"));
        return summary == null ? -1 : num(summary, "total_count");
    }

    /** Parse GET /{page}/posts or /{page}/videos. */
    public static List<PostInfo> parseFbPosts(String json) {
        List<PostInfo> out = new ArrayList<>();
        Map<String, Object> root = asMap(parseJson(json));
        List<Object> data = root == null ? null : asList(root.get("data"));
        if (data == null) return out;
        for (Object o : data) {
            Map<String, Object> m = asMap(o);
            if (m == null) continue;
            PostInfo p = new PostInfo();
            p.id = str(m, "id");
            p.title = str(m, "message");
            if (p.title.isEmpty()) p.title = str(m, "title");
            if (p.title.isEmpty()) p.title = str(m, "description");
            p.created = str(m, "created_time");
            p.permalink = str(m, "permalink_url");
            p.likes = summaryCount(m, "reactions");
            if (p.likes < 0) p.likes = summaryCount(m, "likes");
            p.comments = summaryCount(m, "comments");
            Object ins = m.get("insights");
            p.views = insightValue(ins, "post_video_views");
            if (p.views < 0) p.views = num(m, "views");
            p.reach = insightValue(ins, "post_impressions_unique");
            if (p.reach < 0) p.reach = insightValue(ins, "post_impressions");
            if (!p.id.isEmpty()) out.add(p);
        }
        return out;
    }

    /** Parse GET /{ig-id}/media. */
    public static List<PostInfo> parseIgMedia(String json) {
        List<PostInfo> out = new ArrayList<>();
        Map<String, Object> root = asMap(parseJson(json));
        List<Object> data = root == null ? null : asList(root.get("data"));
        if (data == null) return out;
        for (Object o : data) {
            Map<String, Object> m = asMap(o);
            if (m == null) continue;
            PostInfo p = new PostInfo();
            p.id = str(m, "id");
            p.title = str(m, "caption");
            p.created = str(m, "timestamp");
            p.permalink = str(m, "permalink");
            p.likes = num(m, "like_count");
            p.comments = num(m, "comments_count");
            Object ins = m.get("insights");
            p.views = insightValue(ins, "views");
            if (p.views < 0) p.views = insightValue(ins, "video_views");
            if (p.views < 0) p.views = insightValue(ins, "plays");
            p.reach = insightValue(ins, "reach");
            if (!p.id.isEmpty()) out.add(p);
        }
        return out;
    }

    public static long sumViews(List<PostInfo> posts) {
        long total = -1;
        if (posts == null) return -1;
        for (PostInfo p : posts) {
            if (p.views >= 0) total = (total < 0 ? 0 : total) + p.views;
        }
        return total;
    }

    // ---------------- comments ----------------
    public static final class ApiComment {
        public String id = "", author = "", text = "", created = "";
        public Social.Comment toSocial() {
            return new Social.Comment(author, text);
        }
    }

    /** FB: data[] {id, message, from{name}, created_time}. IG: {id,text,username}. */
    public static List<ApiComment> parseComments(String json, boolean instagram) {
        List<ApiComment> out = new ArrayList<>();
        Map<String, Object> root = asMap(parseJson(json));
        List<Object> data = root == null ? null : asList(root.get("data"));
        if (data == null) return out;
        for (Object o : data) {
            Map<String, Object> m = asMap(o);
            if (m == null) continue;
            ApiComment c = new ApiComment();
            c.id = str(m, "id");
            if (instagram) {
                c.text = str(m, "text");
                c.author = str(m, "username");
                c.created = str(m, "timestamp");
            } else {
                c.text = str(m, "message");
                Map<String, Object> from = asMap(m.get("from"));
                c.author = from == null ? "" : str(from, "name");
                c.created = str(m, "created_time");
            }
            if (!c.id.isEmpty() && !c.text.trim().isEmpty()) out.add(c);
        }
        return out;
    }

    // ---------------- reply / publish payloads + gates ----------------
    public static String formBody(String... keyValues) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            if (b.length() > 0) b.append('&');
            b.append(enc(keyValues[i])).append('=').append(enc(keyValues[i + 1]));
        }
        return b.toString();
    }

    /** POST /{comment-id}/comments (Facebook, as the Page). */
    public static String fbReplyPath(String commentId) {
        return "/" + commentId + "/comments";
    }

    /** POST /{comment-id}/replies (Instagram). */
    public static String igReplyPath(String commentId) {
        return "/" + commentId + "/replies";
    }

    public static String replyBody(String message) {
        return formBody("message", Social.sanitizeReply(message));
    }

    /**
     * Approval + rate-limit gate for API replies/publishes. Nothing is
     * sent without Boss's explicit Approve tap, replies are spaced out
     * and capped per batch so Meta does not flag spam.
     */
    public static final class SendGate {
        public static final int MAX_BATCH = Social.MAX_REPLY_BATCH;
        public static final long MIN_GAP_MS = 15000L;
        private int sentThisBatch = 0;
        private long lastSentAt = 0;
        private boolean stopped = false;

        public SendGate(long lastSentAt, int sentThisBatch) {
            this.lastSentAt = lastSentAt;
            this.sentThisBatch = sentThisBatch;
        }

        /** "" = allowed, else simple Bengali reason it is blocked. */
        public String blockReason(boolean bossApproved, String text, long now) {
            if (!bossApproved) {
                return "Boss, আগে Approve চাপুন — Approve ছাড়া কিছুই পাঠাব না।";
            }
            if (stopped) return "Boss, আপনি reply থামিয়ে দিয়েছেন।";
            if (!Social.replySafe(text)) {
                return "এই লেখাটা পাঠানো যাবে না Boss — link, নম্বর "
                        + "বা খারাপ কথা আছে। বদলে দিন।";
            }
            if (sentThisBatch >= MAX_BATCH) {
                return "Boss, একবারে সর্বোচ্চ ১০টা উত্তর। একটু পরে "
                        + "আবার Approve করুন, spam যাতে না ধরে।";
            }
            long wait = MIN_GAP_MS - (now - lastSentAt);
            if (lastSentAt > 0 && wait > 0) {
                return "Boss, আর " + Math.max(1, wait / 1000)
                        + " সেকেন্ড পরে পাঠান — একটার পর একটা তাড়াতাড়ি "
                        + "পাঠালে Meta spam ধরতে পারে।";
            }
            return "";
        }

        public boolean canSend(boolean bossApproved, String text, long now) {
            return blockReason(bossApproved, text, now).isEmpty();
        }

        public void markSent(long now) {
            sentThisBatch++;
            lastSentAt = now;
        }

        public void stop() { stopped = true; }
        public int sentThisBatch() { return sentThisBatch; }
        public long lastSentAt() { return lastSentAt; }
    }

    /** Publish needs Boss approval + a video + a caption. "" = allowed. */
    public static String publishBlockReason(boolean bossApproved,
                                            boolean hasVideo, String caption,
                                            boolean connected) {
        if (!connected) {
            return "আগে Facebook + Instagram Connect করুন Boss, "
                    + "তাহলেই সরাসরি publish করতে পারব।";
        }
        if (!hasVideo) return "আগে video বেছে নিন Boss 🎬";
        if (caption == null || caption.trim().isEmpty()) {
            return "Caption লিখুন Boss, তারপর publish করব।";
        }
        if (!bossApproved) {
            return "Boss, আগে Approve চাপুন — Approve ছাড়া publish হবে না।";
        }
        return "";
    }

    /** Views-down alert line from real insights ("" when fine/unknown). */
    public static String viewsAlertBn(long nowViews, long prevViews, String where) {
        if (nowViews < 0 || prevViews <= 0 || nowViews >= prevViews) return "";
        long pct = Math.round((prevViews - nowViews) * 100.0 / prevViews);
        return "⚠ Boss, " + where + " views কমেছে: আগে " + prevViews
                + ", এখন " + nowViews + " (" + pct + "% কম)। "
                + "Post করার সময়টা বদলে দেখতে পারেন।";
    }

    public static String connectedLabel(String pageName, String igUsername) {
        StringBuilder b = new StringBuilder();
        if (pageName != null && !pageName.isEmpty()) {
            b.append("Facebook Page: ").append(pageName);
        }
        if (igUsername != null && !igUsername.isEmpty()) {
            if (b.length() > 0) b.append("\n");
            b.append("Instagram: @").append(igUsername.replace("@", ""));
        }
        return b.length() == 0 ? "Connect করা নাই Boss" : b.toString();
    }
}
