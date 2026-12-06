package com.wrisknuk.wkontakte;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class PikApi {

    private static final String PROJECT_ID = "massage-6bf45";
    private static final String FIREBASE_API_KEY = "AIzaSyAj3vEkxJEAGLlwMSiNDf255vTVHHQ9boE";
    private static final String EMAIL_DOMAIN = "@users.pik.app";
    private static final String FS = "https://firestore.googleapis.com/v1/projects/" + PROJECT_ID + "/databases/(default)/documents";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    // ==== Сессия ====
    public static String idToken = "";
    public static String myUid = "";
    public static String myName = "";
    public static String myUsername = "";
    public static String myStatus = "";
    public static String myAvatar = "";

    public static class ApiError extends Exception {
        public ApiError(String m) { super(m); }
    }

    public static class ChatItem {
        public String id = "";
        public String title = "";
        public String lastText = "";
        public String lastSender = "";
        public long updatedAt = 0;
        public List<String> members = new ArrayList<>();
    }

    public static class MsgItem {
        public String id = "";
        public String senderId = "";
        public String senderName = "";
        public String text = "";
        public String image = "";
        public long createdAt = 0;
        public boolean mine = false;
        public boolean isMine() { return mine; }
    }

    public static class PostItem {
        public String id = "";
        public String authorId = "";
        public String author = "";
        public String authorName = "";
        public String authorTitle = "";
        public String text = "";
        public String image = "";
        public long createdAt = 0;
        public long time = 0;
        public boolean isChannel = false;
        public String targetChatId = "";
    }

    private static final OkHttpClient http = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build();

    private static final Map<String, String> userNames = new HashMap<>();

    // ===================== ВХОД / РЕГИСТРАЦИЯ =====================

    public static void login(String username, String password) throws Exception {
        JSONObject body = new JSONObject()
                .put("email", username.trim().toLowerCase() + EMAIL_DOMAIN)
                .put("password", password)
                .put("returnSecureToken", true);
        JSONObject j = postJson("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=" + FIREBASE_API_KEY, body, null);
        idToken = j.getString("idToken");
        myUid = j.getString("localId");
        loadMyProfile();
    }

    public static void register(String username, String name, String password) throws Exception {
        username = username.trim().toLowerCase();
        JSONObject body = new JSONObject()
                .put("email", username + EMAIL_DOMAIN)
                .put("password", password)
                .put("returnSecureToken", true);
        JSONObject j = postJson("https://identitytoolkit.googleapis.com/v1/accounts:signUpNewUser?key=" + FIREBASE_API_KEY, body, null);
        idToken = j.getString("idToken");
        myUid = j.getString("localId");
        myName = name;
        myUsername = username;
        myStatus = "";
        myAvatar = "";
        JSONObject fields = new JSONObject()
                .put("username", sv(myUsername))
                .put("name", sv(myName))
                .put("status", sv(""))
                .put("avatar", sv(""));
        patchJson(FS + "/users/" + myUid, new JSONObject().put("fields", fields));
    }

    private static void loadMyProfile() throws Exception {
        try {
            JSONObject doc = getJson(FS + "/users/" + myUid);
            JSONObject f = doc.getJSONObject("fields");
            myName = str(f, "name");
            myUsername = str(f, "username");
            myStatus = str(f, "status");
            myAvatar = str(f, "avatar");
        } catch (Exception e) {
            myName = ""; myUsername = ""; myStatus = ""; myAvatar = "";
        }
    }

    public static void logout() {
        idToken = ""; myUid = ""; myName = ""; myUsername = ""; myStatus = ""; myAvatar = "";
        userNames.clear();
    }

    // ===================== ЧАТЫ =====================

    /** Чаты: коллекция chats, фильтр members array-contains — как в оригинале. */
    public static List<ChatItem> loadChats() throws Exception {
        JSONArray rows = runQuery(FS, "chats", wrap(fArr("members", myUid)), null, 100);
        List<ChatItem> out = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            if (!rows.getJSONObject(i).has("document")) continue;
            JSONObject doc = rows.getJSONObject(i).getJSONObject("document");
            JSONObject f = doc.getJSONObject("fields");
            ChatItem c = new ChatItem();
            String name = doc.getString("name");
            c.id = name.substring(name.lastIndexOf('/') + 1);
            JSONObject membersField = f.optJSONObject("members");
            if (membersField != null) {
                JSONArray arr = membersField.getJSONObject("arrayValue").optJSONArray("values");
                if (arr != null)
                    for (int k = 0; k < arr.length(); k++) c.members.add(arr.getJSONObject(k).getString("stringValue"));
            }
            JSONObject lm = f.optJSONObject("lastMessage");
            if (lm != null && lm.optJSONObject("fields") != null) {
                JSONObject lf = lm.getJSONObject("fields");
                c.lastText = str(lf, "text");
                c.lastSender = str(lf, "senderId");
            }
            c.updatedAt = lng(f, "updatedAt");
            out.add(c);
        }
        for (ChatItem c : out) {
            if (c.members.size() >= 2) {
                String other = c.members.get(0).equals(myUid) ? c.members.get(1) : c.members.get(0);
                c.title = cachedName(other);
            } else {
                c.title = "Чат";
            }
        }
        Collections.sort(out, (a, b) -> Long.compare(b.updatedAt, a.updatedAt));
        return out;
    }

    private static String cachedName(String uid) {
        if (userNames.containsKey(uid)) return userNames.get(uid);
        try {
            JSONObject doc = getJson(FS + "/users/" + uid);
            JSONObject f = doc.getJSONObject("fields");
            String n = str(f, "name");
            if (n.isEmpty()) n = "@" + str(f, "username");
            userNames.put(uid, n);
            return n;
        } catch (Exception e) {
            return "…";
        }
    }

    public static String startDirectChatByUsername(String username) throws Exception {
        JSONArray rows = runQuery(FS, "users", wrap(fEq("username", username.trim().toLowerCase())), null, 1);
        String otherUid = null;
        for (int i = 0; i < rows.length(); i++) {
            if (rows.getJSONObject(i).has("document")) {
                String n = rows.getJSONObject(i).getJSONObject("document").getString("name");
                otherUid = n.substring(n.lastIndexOf('/') + 1);
            }
        }
        if (otherUid == null) throw new ApiError("Пользователь @" + username + " не найден");

        JSONObject where = new JSONObject().put("compositeFilter", new JSONObject()
                .put("op", "AND")
                .put("filters", new JSONArray()
                        .put(wrap(fArr("members", myUid)))
                        .put(wrap(fArr("members", otherUid)))));
        rows = runQuery(FS, "chats", where, null, 1);
        for (int i = 0; i < rows.length(); i++) {
            if (rows.getJSONObject(i).has("document")) {
                String n = rows.getJSONObject(i).getJSONObject("document").getString("name");
                return n.substring(n.lastIndexOf('/') + 1);
            }
        }
        long now = System.currentTimeMillis();
        JSONObject fields = new JSONObject()
                .put("members", new JSONObject().put("arrayValue", new JSONObject().put("values",
                        new JSONArray()
                                .put(new JSONObject().put("stringValue", myUid))
                                .put(new JSONObject().put("stringValue", otherUid)))))
                .put("createdAt", iv(now))
                .put("updatedAt", iv(now));
        JSONObject created = postJson(FS + "/chats", new JSONObject().put("fields", fields), idToken);
        String n = created.getString("name");
        return n.substring(n.lastIndexOf('/') + 1);
    }

    // ===================== СООБЩЕНИЯ =====================

    public static List<MsgItem> loadMessages(String chatId) throws Exception {
        JSONArray rows = runQuery(FS + "/chats/" + chatId, "messages", null, ord("createdAt", "ASCENDING"), 200);
        List<MsgItem> out = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            if (!rows.getJSONObject(i).has("document")) continue;
            JSONObject doc = rows.getJSONObject(i).getJSONObject("document");
            JSONObject f = doc.getJSONObject("fields");
            MsgItem m = new MsgItem();
            String name = doc.getString("name");
            m.id = name.substring(name.lastIndexOf('/') + 1);
            m.senderId = str(f, "senderId");
            m.senderName = cachedName(m.senderId);
            m.text = str(f, "text");
            m.image = str(f, "image");
            m.createdAt = lng(f, "createdAt");
            m.mine = m.senderId.equals(myUid);
            out.add(m);
        }
        return out;
    }

    public static void sendMessage(String chatId, String text, String image) throws Exception {
        if (text == null) text = "";
        long now = System.currentTimeMillis();
        JSONObject fields = new JSONObject()
                .put("text", sv(text))
                .put("senderId", sv(myUid))
                .put("createdAt", iv(now));
        if (image != null && !image.isEmpty()) fields.put("image", sv(image));
        postJson(FS + "/chats/" + chatId + "/messages", new JSONObject().put("fields", fields), idToken);

        JSONObject patch = new JSONObject().put("fields", new JSONObject()
                .put("lastMessage", new JSONObject().put("mapValue", new JSONObject().put("fields", new JSONObject()
                        .put("text", sv(text))
                        .put("senderId", sv(myUid))
                        .put("image", sv(image == null ? "" : image)))))
                .put("updatedAt", iv(now)));
        patchJson(FS + "/chats/" + chatId, patch, "lastMessage", "updatedAt");
    }

    // ===================== ПРОФИЛЬ =====================

    public static void updateStatus(String st) throws Exception {
        myStatus = st == null ? "" : st;
        patchJson(FS + "/users/" + myUid, new JSONObject().put("fields", new JSONObject().put("status", sv(myStatus))), "status");
    }

    public static void updateAvatar(String b64) throws Exception {
        myAvatar = b64 == null ? "" : b64;
        patchJson(FS + "/users/" + myUid, new JSONObject().put("fields", new JSONObject().put("avatar", sv(myAvatar))), "avatar");
    }

    // ===================== СТЕНА =====================

    public static void publishWallPost(String text, String image) throws Exception {
        long now = System.currentTimeMillis();
        JSONObject fields = new JSONObject()
                .put("authorId", sv(myUid))
                .put("authorName", sv(myName))
                .put("text", sv(text == null ? "" : text))
                .put("createdAt", iv(now));
        if (image != null && !image.isEmpty()) fields.put("image", sv(image));
        postJson(FS + "/posts", new JSONObject().put("fields", fields), idToken);
    }

    public static List<PostItem> loadMyWall() throws Exception {
        JSONArray rows = runQuery(FS, "posts", wrap(fEq("authorId", myUid)), null, 100);
        List<PostItem> out = parsePosts(rows);
        Collections.sort(out, (a, b) -> Long.compare(b.createdAt, a.createdAt));
        return out;
    }

    public static List<PostItem> loadRecommendations() throws Exception {
        JSONArray rows = runQuery(FS, "posts", null, ord("createdAt", "DESCENDING"), 50);
        return parsePosts(rows);
    }

    private static List<PostItem> parsePosts(JSONArray rows) throws Exception {
        List<PostItem> out = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            if (!rows.getJSONObject(i).has("document")) continue;
            JSONObject doc = rows.getJSONObject(i).getJSONObject("document");
            JSONObject f = doc.getJSONObject("fields");
            PostItem p = new PostItem();
            String name = doc.getString("name");
            p.id = name.substring(name.lastIndexOf('/') + 1);
            p.authorId = str(f, "authorId");
            p.authorName = str(f, "authorName");
            if (p.authorName.isEmpty()) p.authorName = cachedName(p.authorId);
            p.author = p.authorName;
            p.authorTitle = p.authorName;
            p.text = str(f, "text");
            p.image = str(f, "image");
            p.createdAt = lng(f, "createdAt");
            p.time = p.createdAt;
            out.add(p);
        }
        return out;
    }

    // ===================== КАРТИНКИ =====================

    public static String compressUriToBase64(Context ctx, Uri uri, int maxDim) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            InputStream in = ctx.getContentResolver().openInputStream(uri);
            BitmapFactory.decodeStream(in, null, o);
            if (in != null) in.close();
            int sample = 1;
            while (o.outWidth / (sample * 2) >= maxDim || o.outHeight / (sample * 2) >= maxDim) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            InputStream in2 = ctx.getContentResolver().openInputStream(uri);
            Bitmap bmp = BitmapFactory.decodeStream(in2, null, o2);
            if (in2 != null) in2.close();
            if (bmp == null) return "";
            if (bmp.getWidth() > maxDim || bmp.getHeight() > maxDim) {
                float scale = Math.min((float) maxDim / bmp.getWidth(), (float) maxDim / bmp.getHeight());
                bmp = Bitmap.createScaledBitmap(bmp, Math.round(bmp.getWidth() * scale), Math.round(bmp.getHeight() * scale), true);
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, 85, bos);
            return Base64.encodeToString(bos.toByteArray(), Base64.DEFAULT);
        } catch (Exception e) {
            return "";
        }
    }

    public static Bitmap decodeBase64Image(String b64) {
        if (b64 == null || b64.isEmpty()) return null;
        try {
            byte[] d = Base64.decode(b64, Base64.DEFAULT);
            return BitmapFactory.decodeByteArray(d, 0, d.length);
        } catch (Exception e) {
            return null;
        }
    }

    // ===================== СЕТЬ И HELPERS =====================

    private static JSONArray runQuery(String parentUrl, String collectionId, JSONObject where, JSONArray orderBy, int limit) throws Exception {
        JSONObject sq = new JSONObject()
                .put("from", new JSONArray().put(new JSONObject().put("collectionId", collectionId)))
                .put("limit", limit);
        if (where != null) sq.put("where", where);
        if (orderBy != null) sq.put("orderBy", orderBy);
        JSONObject body = new JSONObject().put("structuredQuery", sq);
        Request req = new Request.Builder()
                .url(parentUrl + ":runQuery")
                .header("Authorization", "Bearer " + idToken)
                .post(RequestBody.create(JSON, body.toString()))
                .build();
        Response r = http.newCall(req).execute();
        String s = r.body() == null ? "" : r.body().string();
        if (!r.isSuccessful()) throw new ApiError(s.isEmpty() ? "Ошибка HTTP " + r.code() : extractError(new JSONObject(s)));
        return new JSONArray(s);
    }

    private static JSONObject wrap(JSONObject fieldFilter) throws Exception {
        return new JSONObject().put("fieldFilter", fieldFilter);
    }

    private static JSONObject fEq(String path, String value) throws Exception {
        return new JSONObject()
                .put("field", new JSONObject().put("fieldPath", path))
                .put("op", "EQUAL")
                .put("value", new JSONObject().put("stringValue", value));
    }

    private static JSONObject fArr(String path, String value) throws Exception {
        return new JSONObject()
                .put("field", new JSONObject().put("fieldPath", path))
                .put("op", "ARRAY_CONTAINS")
                .put("value", new JSONObject().put("stringValue", value));
    }

    private static JSONArray ord(String path, String dir) throws Exception {
        return new JSONArray().put(new JSONObject()
                .put("field", new JSONObject().put("fieldPath", path))
                .put("direction", dir));
    }

    private static JSONObject postJson(String url, JSONObject body, String token) throws Exception {
        Request.Builder b = new Request.Builder().url(url).post(RequestBody.create(JSON, body.toString()));
        if (token != null && !token.isEmpty()) b.header("Authorization", "Bearer " + token);
        Response r = http.newCall(b.build()).execute();
        String s = r.body() == null ? "" : r.body().string();
        if (!r.isSuccessful()) throw new ApiError(s.isEmpty() ? "Ошибка HTTP " + r.code() : extractError(new JSONObject(s)));
        return new JSONObject(s);
    }

    private static JSONObject patchJson(String url, JSONObject body, String... fieldPaths) throws Exception {
        StringBuilder u = new StringBuilder(url);
        for (int i = 0; i < fieldPaths.length; i++)
            u.append(i == 0 ? "?" : "&").append("updateMask.fieldPaths=").append(fieldPaths[i]);
        Request req = new Request.Builder().url(u.toString())
                .header("Authorization", "Bearer " + idToken)
                .patch(RequestBody.create(JSON, body.toString()))
                .build();
        Response r = http.newCall(req).execute();
        String s = r.body() == null ? "" : r.body().string();
        if (!r.isSuccessful()) throw new ApiError(s.isEmpty() ? "Ошибка HTTP " + r.code() : extractError(new JSONObject(s)));
        return new JSONObject(s);
    }

    private static JSONObject getJson(String url) throws Exception {
        Request req = new Request.Builder().url(url).header("Authorization", "Bearer " + idToken).get().build();
        Response r = http.newCall(req).execute();
        String s = r.body() == null ? "" : r.body().string();
        if (!r.isSuccessful()) throw new ApiError(s.isEmpty() ? "Ошибка HTTP " + r.code() : extractError(new JSONObject(s)));
        return new JSONObject(s);
    }

    private static JSONObject sv(String v) throws Exception { return new JSONObject().put("stringValue", v); }
    private static JSONObject iv(long v) throws Exception { return new JSONObject().put("integerValue", v); }

    private static String str(JSONObject f, String key) {
        JSONObject v = f.optJSONObject(key);
        if (v == null) return "";
        if (v.has("stringValue")) return v.optString("stringValue", "");
        if (v.has("integerValue")) return v.optString("integerValue", "");
        return "";
    }

    private static long lng(JSONObject f, String key) {
        JSONObject v = f.optJSONObject(key);
        if (v == null) return 0;
        if (v.has("integerValue")) return Long.parseLong(v.optString("integerValue", "0"));
        if (v.has("doubleValue")) return (long) v.optDouble("doubleValue", 0);
        if (v.has("timestampValue")) {
            try {
                return java.sql.Timestamp.valueOf(v.getString("timestampValue").replace("T", " ").replace("Z", "")).getTime();
            } catch (Exception e) { return 0; }
        }
        return 0;
    }

    private static String extractError(JSONObject j) {
        try { return j.getJSONObject("error").getString("message"); }
        catch (Exception e) { return "Ошибка сети"; }
    }
}
