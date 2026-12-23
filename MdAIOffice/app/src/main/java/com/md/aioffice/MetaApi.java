package com.md.aioffice;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

/**
 * Meta Graph API calls for Md's OWN Facebook Page + linked Instagram
 * professional account (Standard Access; Advanced Access/App Review is
 * only for other people's accounts). Implicit token flow, no App Secret
 * anywhere. Tokens are read from private prefs and sent only to
 * graph.facebook.com; they are never logged or shown.
 *
 * Every publish/reply still needs Md's explicit Approve in the UI;
 * this class only runs after that tap.
 */
public final class MetaApi {
    private MetaApi() {}

    public interface Cb<T> {
        void onOk(T value);
        void onError(String bengaliMessage);
    }

    public interface ProgressCb {
        void onProgress(int pct, String note);
        void onOk(String resultId);
        void onError(String bengaliMessage);
    }

    private static final class HttpResult {
        int code; String body = "";
    }

    // ---------------- connect ----------------
    /** Open Facebook Login in the browser. Returns "" or a Bengali reason. */
    public static String startConnect(Activity a) {
        String appId = Store.metaAppId(a);
        if (!Meta.validAppId(appId)) {
            return "আগে Meta App ID-টা বসান Boss (নিচের ঘরে)। "
                    + "App ID গোপন জিনিস না, কিন্তু App Secret কখনোই "
                    + "এই অ্যাপে দেবেন না।";
        }
        byte[] rnd = new byte[12];
        new SecureRandom().nextBytes(rnd);
        StringBuilder state = new StringBuilder();
        for (byte b : rnd) state.append(String.format("%02x", b));
        Store.saveMetaState(a, state.toString());
        try {
            Intent i = new Intent(Intent.ACTION_VIEW,
                    Uri.parse(Meta.oauthUrl(appId, state.toString())));
            a.startActivity(i);
            return "";
        } catch (Exception e) {
            return "Browser খোলা গেল না Boss। Chrome আছে কিনা দেখুন।";
        }
    }

    /**
     * Handle mdaioffice://auth redirect: verify state, save token
     * (private prefs only), fetch Pages. Cb gets the Page list; the UI
     * auto-picks a single Page or asks Boss when there are several.
     */
    public static void handleRedirect(Context ctx, String url,
                                      Cb<List<Meta.PageInfo>> cb) {
        Meta.Redirect r = Meta.parseRedirect(url);
        if (!r.ok()) {
            String why = "access_denied".equals(r.error)
                    || "user_denied".equals(r.error)
                    ? "Boss, আপনি অনুমতি দেন নাই, তাই Connect হলো না। "
                            + "আবার চেষ্টা করে সব অনুমতিতে টিক দিন।"
                    : "Connect শেষ হলো না Boss। আবার "
                            + "\"🔗 Facebook + Instagram Connect করো\" চাপুন।";
            cb.onError(why);
            return;
        }
        String savedState = Store.metaState(ctx);
        if (!savedState.isEmpty() && !savedState.equals(r.state)) {
            cb.onError("নিরাপত্তার জন্য Connect-টা থামিয়ে দিলাম Boss। "
                    + "আবার Connect চাপুন।");
            return;
        }
        long expiry = r.expiresInSec > 0
                ? System.currentTimeMillis() + r.expiresInSec * 1000L : 0;
        Store.saveMetaUserToken(ctx, r.token, expiry);
        fetchPages(ctx, cb);
    }

    public static void fetchPages(Context ctx, Cb<List<Meta.PageInfo>> cb) {
        String token = Store.metaUserToken(ctx);
        if (token.isEmpty()) {
            cb.onError("আগে Connect করুন Boss।");
            return;
        }
        new Thread(() -> {
            try {
                String fields = "id,name,access_token,"
                        + "instagram_business_account{id,username}";
                HttpResult res = get(Meta.GRAPH + "/me/accounts?limit=50&fields="
                        + Meta.enc(fields), token);
                Meta.ApiError err = Meta.extractError(res.body);
                if (err.has()) { cb.onError(Meta.errorBn(err)); return; }
                List<Meta.PageInfo> pages = Meta.parsePages(res.body);
                if (pages.isEmpty()) {
                    cb.onError("আপনার account-এ কোনো Facebook Page পেলাম না "
                            + "Boss। আগে একটা Page বানান, Instagram-টা "
                            + "Creator/Business করে Page-এর সঙ্গে link করুন, "
                            + "তারপর আবার Connect করুন।");
                    return;
                }
                cb.onOk(pages);
            } catch (Exception e) {
                cb.onError(Meta.errorBn(-1, 0, "network"));
            }
        }).start();
    }

    /** Save chosen Page; fetch linked IG if the accounts call missed it. */
    public static void selectPage(Context ctx, Meta.PageInfo page,
                                  Cb<String> cb) {
        new Thread(() -> {
            try {
                String igId = page.igId, igUser = page.igUsername;
                if (igId.isEmpty()) {
                    String fields = "instagram_business_account{id,username}";
                    HttpResult res = get(Meta.GRAPH + "/" + page.id
                            + "?fields=" + Meta.enc(fields), page.accessToken);
                    String[] ig = Meta.parseIgAccount(res.body);
                    igId = ig[0]; igUser = ig[1];
                }
                Store.saveMetaPage(ctx, page.id, page.name,
                        page.accessToken, igId, igUser);
                String note = "✅ Connect হয়ে গেছে Boss!\n"
                        + Meta.connectedLabel(page.name, igUser)
                        + (igId.isEmpty()
                                ? "\n⚠ Instagram পাই নাই — Instagram-টা "
                                        + "Creator/Business করে এই Page-এর "
                                        + "সঙ্গে link করুন, তারপর আবার "
                                        + "Connect করুন। Bablu Facebook "
                                        + "দেখবে, Roki তখন Instagram-ও দেখবে।"
                                : "\nএখন Roki Instagram আর Bablu Facebook "
                                        + "নিজেরাই পরিচালনা করবে। Publish/reply-তে "
                                        + "আপনার Approve লাগবেই।");
                Store.logDay(ctx, Agents.BABLU, "connected", page.name, 1);
                Store.logDay(ctx, Agents.ROKI, "connected", igUser, 1);
                Store.addHistory(ctx, "report", -1,
                        "Facebook + Instagram connect করা", "",
                        Meta.connectedLabel(page.name, igUser)
                                .replace("\n", " • "));
                cb.onOk(note);
            } catch (Exception e) {
                cb.onError(Meta.errorBn(-1, 0, "network"));
            }
        }).start();
    }

    public static String statusBn(Context ctx) {
        if (Store.metaConnected(ctx)) {
            String ig = Store.metaIgUsername(ctx);
            return "✅ Connect করা আছে Boss\n"
                    + Meta.connectedLabel(Store.metaPageName(ctx), ig)
                    + (Store.metaIgId(ctx).isEmpty()
                            ? "\n⚠ Instagram link নাই — Creator/Business করে "
                                    + "Page-এর সঙ্গে link করে আবার Connect করুন।"
                            : "")
                    + "\n⏰ মেয়াদ: " + Meta.expiryBn(
                            Store.metaTokenExpiry(ctx),
                            System.currentTimeMillis());
        }
        if (Store.metaTokenExpired(ctx)) {
            return "⚠ Connect-এর মেয়াদ শেষ Boss। আবার Connect চাপলেই "
                    + "Roki/Bablu আবার কাজ শুরু করবে।";
        }
        return "Connect করা নাই Boss। Connect করলে Roki Instagram আর "
                + "Bablu Facebook নিজেরাই পরিচালনা করবে — আপনার নিজের "
                + "Page আর তার সঙ্গে link করা Instagram-এর জন্য।";
    }

    // ---------------- Bablu: Facebook Page ----------------
    public static void fbPosts(Context ctx, Cb<List<Meta.PostInfo>> cb) {
        String token = Store.metaPageToken(ctx);
        String pageId = Store.metaPageId(ctx);
        if (!Store.metaConnected(ctx)) { cb.onError(notConnected()); return; }
        new Thread(() -> {
            try {
                String fields = "id,message,created_time,permalink_url,"
                        + "reactions.summary(true),comments.summary(true)";
                HttpResult res = get(Meta.GRAPH + "/" + pageId
                        + "/posts?limit=10&fields=" + Meta.enc(fields), token);
                Meta.ApiError err = Meta.extractError(res.body);
                if (err.has()) { cb.onError(Meta.errorBn(err)); return; }
                List<Meta.PostInfo> posts = Meta.parseFbPosts(res.body);
                // per-post video views where Meta allows (best effort)
                for (Meta.PostInfo p : posts) {
                    p.views = postViews(token, p.id);
                }
                cb.onOk(posts);
            } catch (Exception e) {
                cb.onError(Meta.errorBn(-1, 0, "network"));
            }
        }).start();
    }

    private static long postViews(String token, String postId) {
        try {
            HttpResult res = get(Meta.GRAPH + "/" + postId
                    + "/insights?metric=post_video_views,post_impressions",
                    token);
            if (Meta.extractError(res.body).has()) return -1;
            return Meta.firstInsight(res.body,
                    "post_video_views", "post_impressions");
        } catch (Exception e) {
            return -1;
        }
    }

    public static void fbComments(Context ctx, String postId,
                                  Cb<List<Meta.ApiComment>> cb) {
        if (!Store.metaConnected(ctx)) { cb.onError(notConnected()); return; }
        String token = Store.metaPageToken(ctx);
        new Thread(() -> {
            try {
                String fields = "id,message,from{name},created_time";
                HttpResult res = get(Meta.GRAPH + "/" + postId
                        + "/comments?limit=50&order=reverse_chronological&fields="
                        + Meta.enc(fields), token);
                Meta.ApiError err = Meta.extractError(res.body);
                if (err.has()) { cb.onError(Meta.errorBn(err)); return; }
                cb.onOk(Meta.parseComments(res.body, false));
            } catch (Exception e) {
                cb.onError(Meta.errorBn(-1, 0, "network"));
            }
        }).start();
    }

    /** Reply as the Page. Caller must have Boss Approve + gate pass. */
    public static void fbReply(Context ctx, String commentId, String message,
                               Cb<String> cb) {
        if (!Store.metaConnected(ctx)) { cb.onError(notConnected()); return; }
        String token = Store.metaPageToken(ctx);
        new Thread(() -> {
            try {
                HttpResult res = postForm(Meta.GRAPH + Meta.fbReplyPath(commentId),
                        token, Meta.replyBody(message));
                Meta.ApiError err = Meta.extractError(res.body);
                if (err.has()) { cb.onError(Meta.errorBn(err)); return; }
                Store.metaMarkReplySent(ctx);
                Store.logDay(ctx, Agents.BABLU, "replies_sent", "api", 1);
                cb.onOk("✅ Bablu উত্তর পাঠিয়ে দিয়েছে Boss (Page থেকে)।");
            } catch (Exception e) {
                cb.onError(Meta.errorBn(-1, 0, "network"));
            }
        }).start();
    }

    /** Publish video/Reel to the Page (multipart). Boss Approve required. */
    public static void fbPublishVideo(Context ctx, Uri video, String caption,
                                      ProgressCb cb) {
        if (!Store.metaConnected(ctx)) { cb.onError(notConnected()); return; }
        String token = Store.metaPageToken(ctx);
        String pageId = Store.metaPageId(ctx);
        new Thread(() -> {
            try {
                String boundary = "MdAiOffice" + System.currentTimeMillis();
                URL url = new URL(Meta.GRAPH_VIDEO + "/" + pageId + "/videos");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(30000);
                conn.setReadTimeout(300000);
                conn.setDoOutput(true);
                conn.setChunkedStreamingMode(64 * 1024);
                conn.setRequestProperty("Content-Type",
                        "multipart/form-data; boundary=" + boundary);
                conn.setRequestProperty("Authorization", "Bearer " + token);
                long size = fileSize(ctx, video);
                try (OutputStream os = conn.getOutputStream()) {
                    writePart(os, boundary, "description", caption);
                    writePart(os, boundary, "published", "true");
                    String head = "--" + boundary + "\r\n"
                            + "Content-Disposition: form-data; name=\"source\"; "
                            + "filename=\"video.mp4\"\r\n"
                            + "Content-Type: video/mp4\r\n\r\n";
                    os.write(head.getBytes(StandardCharsets.UTF_8));
                    long sent = 0;
                    try (InputStream in = ctx.getContentResolver()
                            .openInputStream(video)) {
                        if (in == null) throw new Exception("no stream");
                        byte[] buf = new byte[64 * 1024];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            os.write(buf, 0, n);
                            sent += n;
                            int pct = size > 0
                                    ? (int) Math.min(99, sent * 100 / size) : -1;
                            cb.onProgress(pct, "Facebook-এ upload হচ্ছে Boss...");
                        }
                    }
                    os.write(("\r\n--" + boundary + "--\r\n")
                            .getBytes(StandardCharsets.UTF_8));
                }
                String body = readBody(conn);
                Meta.ApiError err = Meta.extractError(body);
                if (err.has()) { cb.onError(Meta.errorBn(err)); return; }
                java.util.Map<String, Object> root =
                        Meta.asMap(Meta.parseJson(body));
                String id = root == null ? "" : Meta.str(root, "id");
                Store.logDay(ctx, Agents.BABLU, "upload_done", caption, 1);
                Store.addHistory(ctx, "upload", Agents.BABLU,
                        "Facebook Page-এ video publish", "", caption);
                cb.onProgress(100, "হয়ে গেছে Boss!");
                cb.onOk(id);
            } catch (Exception e) {
                cb.onError(Meta.errorBn(-1, 0, "network"));
            }
        }).start();
    }

    // ---------------- Roki: Instagram ----------------
    public static void igMedia(Context ctx, Cb<List<Meta.PostInfo>> cb) {
        if (!Store.metaConnected(ctx) || Store.metaIgId(ctx).isEmpty()) {
            cb.onError(igMissing());
            return;
        }
        String token = Store.metaPageToken(ctx);
        String igId = Store.metaIgId(ctx);
        new Thread(() -> {
            try {
                String fields = "id,caption,media_type,permalink,timestamp,"
                        + "like_count,comments_count";
                HttpResult res = get(Meta.GRAPH + "/" + igId
                        + "/media?limit=10&fields=" + Meta.enc(fields), token);
                Meta.ApiError err = Meta.extractError(res.body);
                if (err.has()) { cb.onError(Meta.errorBn(err)); return; }
                List<Meta.PostInfo> media = Meta.parseIgMedia(res.body);
                for (Meta.PostInfo p : media) {
                    long[] ins = igInsights(token, p.id);
                    p.views = ins[0];
                    p.reach = ins[1];
                }
                cb.onOk(media);
            } catch (Exception e) {
                cb.onError(Meta.errorBn(-1, 0, "network"));
            }
        }).start();
    }

    /** {views, reach}; metric names differ by media type, try fallbacks. */
    private static long[] igInsights(String token, String mediaId) {
        String[] tries = {"views,reach", "reach", "impressions,reach"};
        for (String metric : tries) {
            try {
                HttpResult res = get(Meta.GRAPH + "/" + mediaId
                        + "/insights?metric=" + metric, token);
                if (Meta.extractError(res.body).has()) continue;
                long views = Meta.firstInsight(res.body,
                        "views", "video_views", "plays", "impressions");
                long reach = Meta.insightValueFromJson(res.body, "reach");
                return new long[]{views, reach};
            } catch (Exception ignored) {}
        }
        return new long[]{-1, -1};
    }

    public static void igComments(Context ctx, String mediaId,
                                  Cb<List<Meta.ApiComment>> cb) {
        if (!Store.metaConnected(ctx) || Store.metaIgId(ctx).isEmpty()) {
            cb.onError(igMissing());
            return;
        }
        String token = Store.metaPageToken(ctx);
        new Thread(() -> {
            try {
                String fields = "id,text,username,timestamp,like_count";
                HttpResult res = get(Meta.GRAPH + "/" + mediaId
                        + "/comments?limit=50&fields=" + Meta.enc(fields), token);
                Meta.ApiError err = Meta.extractError(res.body);
                if (err.has()) { cb.onError(Meta.errorBn(err)); return; }
                cb.onOk(Meta.parseComments(res.body, true));
            } catch (Exception e) {
                cb.onError(Meta.errorBn(-1, 0, "network"));
            }
        }).start();
    }

    /** Reply to an IG comment. Caller must have Boss Approve + gate pass. */
    public static void igReply(Context ctx, String commentId, String message,
                               Cb<String> cb) {
        if (!Store.metaConnected(ctx) || Store.metaIgId(ctx).isEmpty()) {
            cb.onError(igMissing());
            return;
        }
        String token = Store.metaPageToken(ctx);
        new Thread(() -> {
            try {
                HttpResult res = postForm(Meta.GRAPH + Meta.igReplyPath(commentId),
                        token, Meta.replyBody(message));
                Meta.ApiError err = Meta.extractError(res.body);
                if (err.has()) { cb.onError(Meta.errorBn(err)); return; }
                Store.metaMarkReplySent(ctx);
                Store.logDay(ctx, Agents.ROKI, "replies_sent", "api", 1);
                cb.onOk("✅ Roki উত্তর পাঠিয়ে দিয়েছে Boss (Instagram থেকে)।");
            } catch (Exception e) {
                cb.onError(Meta.errorBn(-1, 0, "network"));
            }
        }).start();
    }

    /**
     * Direct IG Reel publish via resumable upload:
     * POST /{ig}/media (media_type=REELS, upload_type=resumable)
     * -> POST rupload URI with the file -> poll status -> media_publish.
     * Real flow, but unproven on Md's account until his first test, so
     * the UI labels it পরীক্ষামূলক and keeps the share-intent fallback.
     * Boss Approve required before calling.
     */
    public static void igPublishReel(Context ctx, Uri video, String caption,
                                     ProgressCb cb) {
        if (!Store.metaConnected(ctx) || Store.metaIgId(ctx).isEmpty()) {
            cb.onError(igMissing());
            return;
        }
        String token = Store.metaPageToken(ctx);
        String igId = Store.metaIgId(ctx);
        new Thread(() -> {
            try {
                cb.onProgress(2, "Instagram-এ জায়গা বানাচ্ছি Boss...");
                HttpResult create = postForm(Meta.GRAPH + "/" + igId + "/media",
                        token, Meta.formBody("media_type", "REELS",
                                "upload_type", "resumable",
                                "caption", caption));
                Meta.ApiError err = Meta.extractError(create.body);
                if (err.has()) { cb.onError(Meta.errorBn(err)); return; }
                java.util.Map<String, Object> root =
                        Meta.asMap(Meta.parseJson(create.body));
                String containerId = root == null ? "" : Meta.str(root, "id");
                String uploadUri = root == null ? "" : Meta.str(root, "uri");
                if (containerId.isEmpty() || uploadUri.isEmpty()) {
                    cb.onError("Instagram upload শুরু হলো না Boss। "
                            + "Share দিয়ে পাঠানোর পুরনো উপায়টা ব্যবহার করুন, "
                            + "অথবা আবার Connect করে চেষ্টা করুন।");
                    return;
                }
                long size = fileSize(ctx, video);
                if (size <= 0) {
                    cb.onError("Video-র size বুঝলাম না Boss। অন্য video "
                            + "বেছে নিন, অথবা Share দিয়ে পাঠান।");
                    return;
                }
                HttpURLConnection up = (HttpURLConnection)
                        new URL(uploadUri).openConnection();
                up.setRequestMethod("POST");
                up.setConnectTimeout(30000);
                up.setReadTimeout(300000);
                up.setDoOutput(true);
                up.setChunkedStreamingMode(64 * 1024);
                up.setRequestProperty("Authorization", "OAuth " + token);
                up.setRequestProperty("offset", "0");
                up.setRequestProperty("file_size", String.valueOf(size));
                long sent = 0;
                try (OutputStream os = up.getOutputStream();
                     InputStream in = ctx.getContentResolver()
                             .openInputStream(video)) {
                    if (in == null) throw new Exception("no stream");
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        os.write(buf, 0, n);
                        sent += n;
                        cb.onProgress((int) Math.min(90, sent * 90 / size),
                                "Instagram-এ upload হচ্ছে Boss...");
                    }
                }
                String upBody = readBody(up);
                Meta.ApiError upErr = Meta.extractError(upBody);
                if (upErr.has()) { cb.onError(Meta.errorBn(upErr)); return; }
                // wait until Instagram finishes processing
                boolean ready = false;
                for (int i = 0; i < 30 && !ready; i++) {
                    cb.onProgress(92, "Instagram video-টা সাজাচ্ছে Boss...");
                    Thread.sleep(4000);
                    HttpResult st = get(Meta.GRAPH + "/" + containerId
                            + "?fields=status_code", token);
                    java.util.Map<String, Object> sroot =
                            Meta.asMap(Meta.parseJson(st.body));
                    String status = sroot == null ? ""
                            : Meta.str(sroot, "status_code");
                    if ("FINISHED".equals(status)) ready = true;
                    else if ("ERROR".equals(status) || "EXPIRED".equals(status)) {
                        cb.onError("Instagram video-টা নিল না Boss "
                                + "(format/size সমস্যা হতে পারে)। ছোট্ট "
                                + "video দিয়ে আবার চেষ্টা করুন, অথবা Share "
                                + "দিয়ে পাঠান।");
                        return;
                    }
                }
                if (!ready) {
                    cb.onError("Instagram এখনো video সাজাচ্ছে Boss। একটু পরে "
                            + "Instagram-এ দেখুন, publish না হলে Share দিয়ে "
                            + "পাঠান।");
                    return;
                }
                cb.onProgress(97, "Publish করছি Boss...");
                HttpResult pub = postForm(Meta.GRAPH + "/" + igId
                                + "/media_publish", token,
                        Meta.formBody("creation_id", containerId));
                Meta.ApiError pubErr = Meta.extractError(pub.body);
                if (pubErr.has()) { cb.onError(Meta.errorBn(pubErr)); return; }
                java.util.Map<String, Object> proot =
                        Meta.asMap(Meta.parseJson(pub.body));
                String mediaId = proot == null ? "" : Meta.str(proot, "id");
                Store.logDay(ctx, Agents.ROKI, "upload_done", caption, 1);
                Store.addHistory(ctx, "upload", Agents.ROKI,
                        "Instagram Reel publish", "", caption);
                cb.onProgress(100, "হয়ে গেছে Boss!");
                cb.onOk(mediaId);
            } catch (Exception e) {
                cb.onError(Meta.errorBn(-1, 0, "network"));
            }
        }).start();
    }

    // ---------------- real report refresh (meeting/day-end) ----------------
    /**
     * Pull real FB + IG numbers, cache plain-Bengali report lines for
     * the meeting, update views + repeated questions. Best effort:
     * partial failures still cache what worked. Cb gets combined note.
     */
    public static void refreshReports(Context ctx, Cb<String> cb) {
        if (!Store.metaConnected(ctx)) { cb.onError(notConnected()); return; }
        String token = Store.metaPageToken(ctx);
        String pageId = Store.metaPageId(ctx);
        String igId = Store.metaIgId(ctx);
        new Thread(() -> {
            String fbLine = "", igLine = "";
            try {
                // Facebook: recent posts + page video views insight
                HttpResult postsRes = get(Meta.GRAPH + "/" + pageId
                        + "/posts?limit=5&fields=" + Meta.enc(
                        "id,message,created_time,comments.summary(true)"),
                        token);
                List<Meta.PostInfo> posts = Meta.extractError(postsRes.body).has()
                        ? new ArrayList<>() : Meta.parseFbPosts(postsRes.body);
                long fbViews = -1;
                HttpResult ins = get(Meta.GRAPH + "/" + pageId
                        + "/insights?metric=page_video_views&period=day", token);
                if (!Meta.extractError(ins.body).has()) {
                    fbViews = Meta.insightValueFromJson(ins.body,
                            "page_video_views");
                }
                if (fbViews < 0) {
                    for (Meta.PostInfo p : posts) p.views = postViews(token, p.id);
                    fbViews = Meta.sumViews(posts);
                }
                long fbComments = 0;
                for (Meta.PostInfo p : posts) {
                    if (p.comments > 0) fbComments += p.comments;
                }
                if (fbViews >= 0) Store.saveMetaBabluViewsIfChanged(ctx, fbViews);
                String alert = Meta.viewsAlertBn(fbViews,
                        Store.babluPrevViews(ctx), "Facebook");
                fbLine = "Facebook Page \"" + Store.metaPageName(ctx)
                        + "\"-এর আসল হিসাব: শেষ " + posts.size() + "টা post"
                        + (fbViews >= 0 ? ", views " + fbViews : "")
                        + ", comment " + fbComments + "টা।"
                        + (alert.isEmpty() ? "" : " " + alert);
                if (!posts.isEmpty()) {
                    fbCommentsToRepeated(ctx, token, posts.get(0).id, false);
                }
            } catch (Exception ignored) {}
            try {
                if (!igId.isEmpty()) {
                    HttpResult mediaRes = get(Meta.GRAPH + "/" + igId
                            + "/media?limit=5&fields=" + Meta.enc(
                            "id,caption,comments_count,like_count"), token);
                    List<Meta.PostInfo> media =
                            Meta.extractError(mediaRes.body).has()
                                    ? new ArrayList<>()
                                    : Meta.parseIgMedia(mediaRes.body);
                    long igComments = 0;
                    for (Meta.PostInfo p : media) {
                        if (p.comments > 0) igComments += p.comments;
                        long[] one = igInsights(token, p.id);
                        p.views = one[0];
                    }
                    long igViews = Meta.sumViews(media);
                    if (igViews >= 0) Store.saveMetaIgViews(ctx, igViews);
                    String alert = Meta.viewsAlertBn(igViews,
                            Store.metaIgPrevViews(ctx), "Instagram");
                    igLine = "Instagram @" + Store.metaIgUsername(ctx)
                            + "-এর আসল হিসাব: শেষ " + media.size() + "টা post"
                            + (igViews >= 0 ? ", views " + igViews : "")
                            + ", comment " + igComments + "টা।"
                            + (alert.isEmpty() ? "" : " " + alert);
                    if (!media.isEmpty()) {
                        fbCommentsToRepeated(ctx, token, media.get(0).id, true);
                    }
                }
            } catch (Exception ignored) {}
            if (fbLine.isEmpty() && igLine.isEmpty()) {
                cb.onError(Meta.errorBn(-1, 0, "network"));
                return;
            }
            Store.saveMetaReports(ctx, fbLine, igLine);
            cb.onOk((fbLine + " " + igLine).trim());
        }).start();
    }

    private static void fbCommentsToRepeated(Context ctx, String token,
                                             String postId, boolean ig) {
        try {
            String fields = ig ? "id,text,username" : "id,message,from{name}";
            HttpResult res = get(Meta.GRAPH + "/" + postId
                    + "/comments?limit=50&fields=" + Meta.enc(fields), token);
            if (Meta.extractError(res.body).has()) return;
            List<Meta.ApiComment> comments = Meta.parseComments(res.body, ig);
            List<String> texts = new ArrayList<>();
            for (Meta.ApiComment c : comments) texts.add(c.text);
            List<Agents.Repeated> repeated = Agents.repeatedQuestions(texts);
            String topQ = repeated.isEmpty() ? "" : repeated.get(0).sample;
            int topC = repeated.isEmpty() ? 0 : repeated.get(0).count;
            if (ig) Store.saveRoki(ctx, comments.size(), topQ, topC);
            else Store.saveBabluComments(ctx, comments.size(), topQ, topC);
        } catch (Exception ignored) {}
    }

    // ---------------- HTTP helpers (token never logged) ----------------
    private static String notConnected() {
        return "আগে Facebook + Instagram Connect করুন Boss। "
                + "Home screen-এর 🔗 বাটনটা চাপুন।";
    }

    private static String igMissing() {
        return "Instagram link করা নাই Boss। Instagram-টা Creator/Business "
                + "করে Facebook Page-এর সঙ্গে link করুন, তারপর আবার "
                + "Connect করুন।";
    }

    private static HttpResult get(String url, String token) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(60000);
        conn.setRequestProperty("Authorization", "Bearer " + token);
        HttpResult r = new HttpResult();
        r.body = readBody(conn);
        r.code = conn.getResponseCode();
        return r;
    }

    private static HttpResult postForm(String url, String token, String body)
            throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(60000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Authorization", "Bearer " + token);
        conn.setRequestProperty("Content-Type",
                "application/x-www-form-urlencoded");
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = conn.getOutputStream()) { os.write(bytes); }
        HttpResult r = new HttpResult();
        r.body = readBody(conn);
        r.code = conn.getResponseCode();
        return r;
    }

    private static String readBody(HttpURLConnection conn) throws Exception {
        int code = conn.getResponseCode();
        InputStream in = code >= 200 && code < 300
                ? conn.getInputStream() : conn.getErrorStream();
        if (in == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            int total = 0;
            while ((line = r.readLine()) != null) {
                total += line.length();
                if (total > 4_000_000) break;
                sb.append(line);
            }
        }
        return sb.toString();
    }

    private static void writePart(OutputStream os, String boundary,
                                  String name, String value) throws Exception {
        String part = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n"
                + (value == null ? "" : value) + "\r\n";
        os.write(part.getBytes(StandardCharsets.UTF_8));
    }

    private static long fileSize(Context ctx, Uri uri) {
        try (Cursor c = ctx.getContentResolver().query(uri,
                new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0 && !c.isNull(idx)) return c.getLong(idx);
            }
        } catch (Exception ignored) {}
        return -1;
    }
}
