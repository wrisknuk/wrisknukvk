package com.wrisknuk.wkontakte;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.security.KeyStore;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import okhttp3.ConnectionSpec;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.TlsVersion;

public class PikApi {
    public static final String API_KEY = "AIzaSyAj3vEkxJEAGLlwMSiNDf255vTVHHQ9boE";
    public static final String PROJECT_ID = "massage-6bf45";
    public static final String EMAIL_DOMAIN = "@users.pik.app";
    private static final String AUTH_BASE = "https://identitytoolkit.googleapis.com/v1";
    private static final String FIRESTORE_BASE = "https://firestore.googleapis.com/v1/projects/" + PROJECT_ID + "/databases/(default)/documents";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    public static String idToken = "", myUid = "", myUsername = "", myName = "", myStatus = "", myAvatar = "";
    private static final Map<String, String> nameCache = new HashMap<>();
    private static OkHttpClient client;

    public static OkHttpClient getClient() {
        if (client != null) return client;
        OkHttpClient.Builder builder = new OkHttpClient.Builder();
        if (Build.VERSION.SDK_INT >= 16 && Build.VERSION.SDK_INT < 22) {
            try {
                TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
                tmf.init((KeyStore) null);
                X509TrustManager tm = (X509TrustManager) tmf.getTrustManagers()[0];
                SSLContext sc = SSLContext.getInstance("TLSv1.2");
                sc.init(null, new TrustManager[]{tm}, null);
                builder.sslSocketFactory(new Tls12SocketFactory(sc.getSocketFactory()), tm);
                builder.connectionSpecs(Collections.singletonList(new ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS).tlsVersions(TlsVersion.TLS_1_2).build()));
            } catch (Exception ignored) {}
        }
        client = builder.build();
        return client;
    }

    public static String compressUriToBase64(Context ctx, Uri uri, int maxDim) throws Exception {
        InputStream is = ctx.getContentResolver().openInputStream(uri);
        Bitmap orig = BitmapFactory.decodeStream(is);
        if (is != null) is.close();
        if (orig == null) throw new Exception("Не удалось прочитать изображение");
        int w = orig.getWidth(), h = orig.getHeight();
        if (w > maxDim || h > maxDim) {
            float ratio = Math.min((float) maxDim / w, (float) maxDim / h);
            w = Math.round(w * ratio); h = Math.round(h * ratio);
        }
        Bitmap scaled = Bitmap.createScaledBitmap(orig, w, h, true);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        scaled.compress(Bitmap.CompressFormat.JPEG, 72, baos);
        return "data:image/jpeg;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
    }

    public static Bitmap decodeBase64Image(String dataUrl) {
        if (dataUrl == null || dataUrl.isEmpty()) return null;
        try {
            String pure = dataUrl.contains(",") ? dataUrl.substring(dataUrl.indexOf(',') + 1) : dataUrl;
            byte[] decoded = Base64.decode(pure, Base64.DEFAULT);
            return BitmapFactory.decodeByteArray(decoded, 0, decoded.length);
        } catch (Exception e) { return null; }
    }

    private static String authError(JSONObject json, String fallback) {
        try {
            String msg = json.getJSONObject("error").optString("message", fallback);
            if ("EMAIL_NOT_FOUND".equals(msg)) return "Аккаунт не найден";
            if ("INVALID_PASSWORD".equals(msg)) return "Неверный пароль";
            if ("EMAIL_EXISTS".equals(msg)) return "Этот юзернейм уже занят";
            if ("WEAK_PASSWORD".equals(msg)) return "Пароль слишком короткий (минимум 6 символов)";
            return msg;
        } catch (Exception e) { return fallback; }
    }

    public static void login(String rawUsername, String password) throws Exception {
        String username = rawUsername.trim().replaceFirst("^@", "").toLowerCase(Locale.US);
        if (username.isEmpty() || password.length() < 6) throw new Exception("Введите юзернейм и пароль от 6 символов");
        String email = username + EMAIL_DOMAIN;
        JSONObject unameDoc = getDocumentFields("usernames/" + username);
        if (unameDoc != null && unameDoc.has("email")) {
            String customEmail = unameDoc.getJSONObject("email").optString("stringValue", "");
            if (!customEmail.isEmpty()) email = customEmail;
        }
        JSONObject body = new JSONObject().put("email", email).put("password", password).put("returnSecureToken", true);
        Request req = new Request.Builder().url(AUTH_BASE + "/accounts:signInWithPassword?key=" + API_KEY).post(RequestBody.create(JSON, body.toString())).build();
        try (Response resp = getClient().newCall(req).execute()) {
            JSONObject json = new JSONObject(resp.body() != null ? resp.body().string() : "");
            if (!resp.isSuccessful()) throw new Exception(authError(json, "Ошибка входа"));
            idToken = json.getString("idToken"); myUid = json.getString("localId"); myUsername = username;
            refreshMyProfile();
        }
    }

    public static void refreshMyProfile() {
        try {
            JSONObject f = getDocumentFields("users/" + myUid);
            if (f != null) {
                myName = f.has("name") ? f.getJSONObject("name").optString("stringValue", myUsername) : myUsername;
                myStatus = f.has("status") ? f.getJSONObject("status").optString("stringValue", "") : "";
                myAvatar = f.has("avatar") ? f.getJSONObject("avatar").optString("stringValue", "") : "";
                nameCache.put(myUid, myName);
            } else myName = myUsername;
        } catch (Exception e) {
            myName = myUsername;
        }
    }

    public static void updateStatus(String status) throws Exception {
        patchFields("users/" + myUid, new JSONObject().put("status", strVal(status)), "status");
        myStatus = status;
    }

    public static void updateAvatar(String base64) throws Exception {
        patchFields("users/" + myUid, new JSONObject().put("avatar", strVal(base64)), "avatar");
        myAvatar = base64;
    }

    public static void register(String rawUsername, String rawName, String password) throws Exception {
        String username = rawUsername.trim().replaceFirst("^@", "").toLowerCase(Locale.US);
        String name = rawName.trim().isEmpty() ? username : rawName.trim();
        if (!username.matches("^[a-z][a-z0-9_]{2,31}$")) throw new Exception("Юзернейм: 3-32 символа, латиница, цифры и _, с буквы");
        if (password.length() < 6) throw new Exception("Пароль — минимум 6 символов");
        if (getDocumentFields("usernames/" + username) != null) throw new Exception("Этот юзернейм уже занят");
        JSONObject body = new JSONObject().put("email", username + EMAIL_DOMAIN).put("password", password).put("returnSecureToken", true);
        Request req = new Request.Builder().url(AUTH_BASE + "/accounts:signUp?key=" + API_KEY).post(RequestBody.create(JSON, body.toString())).build();
        try (Response resp = getClient().newCall(req).execute()) {
            JSONObject json = new JSONObject(resp.body() != null ? resp.body().string() : "");
            if (!resp.isSuccessful()) throw new Exception(authError(json, "Ошибка регистрации"));
            idToken = json.getString("idToken"); myUid = json.getString("localId"); myUsername = username; myName = name; myStatus = ""; myAvatar = "";
        }
        JSONObject uf = new JSONObject().put("username", strVal(username)).put("name", strVal(name)).put("avatar", strVal("")).put("createdAt", tsVal(isoNow()));
        patchDocument("users/" + myUid, uf);
        patchDocument("usernames/" + username, new JSONObject().put("uid", strVal(myUid)).put("type", strVal("user")));
    }

    public static String getUserName(String uid) {
        if (nameCache.containsKey(uid)) return nameCache.get(uid);
        try {
            JSONObject f = getDocumentFields("users/" + uid);
            if (f != null && f.has("name")) {
                String n = f.getJSONObject("name").optString("stringValue", uid);
                nameCache.put(uid, n); return n;
            }
        } catch (Exception e) {
            return uid;
        }
        return uid;
    }

    public static void publishWallPost(String text, String imageBase64) throws Exception {
        String wallId = "wall_" + myUid;
        if (getDocumentFields("chats/" + wallId) == null) {
            JSONObject cf = new JSONObject().put("type", strVal("wall")).put("name", strVal("Стена")).put("members", arrVal(new String[]{myUid})).put("updatedAt", tsVal(isoNow()));
            patchDocument("chats/" + wallId, cf);
        }
        sendMessage(wallId, text, imageBase64);
    }

    public static List loadMyWall() throws Exception {
        List list = loadMessages("wall_" + myUid);
        Collections.reverse(list);
        return list;
    }

    public static List loadRecommendations() throws Exception {
        JSONObject ff = new JSONObject().put("field", new JSONObject().put("fieldPath", "type")).put("op", "EQUAL").put("value", strVal("channel"));
        JSONObject st = new JSONObject().put("from", new JSONArray().put(new JSONObject().put("collectionId", "chats"))).put("where", new JSONObject().put("fieldFilter", ff)).put("limit", 25);
        Request req = new Request.Builder().url(FIRESTORE_BASE + ":runQuery").addHeader("Authorization", "Bearer " + idToken).post(RequestBody.create(JSON, new JSONObject().put("structuredQuery", st).toString())).build();
        List allPosts = new ArrayList<>();
        try (Response resp = getClient().newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return allPosts;
            JSONArray arr = new JSONArray(resp.body().string());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject row = arr.getJSONObject(i);
                if (!row.has("document")) continue;
                JSONObject doc = row.getJSONObject("document");
                String fullName = doc.getString("name");
                String channelId = fullName.substring(fullName.lastIndexOf('/') + 1);
                JSONObject f = doc.optJSONObject("fields");
                if (f == null) continue;
                String cName = f.has("name") ? f.getJSONObject("name").optString("stringValue", "Канал") : "Канал";
                for (Object o : loadChannelLastPosts(channelId)) {
                    MsgItem m = (MsgItem) o;
                    if (!m.text.isEmpty() || !m.image.isEmpty()) allPosts.add(new PostItem(cName, m.text, m.image, channelId, true));
                }
            }
        }
        Collections.shuffle(allPosts);
        return allPosts;
    }

    private static List loadChannelLastPosts(String channelId) {
        List list = new ArrayList<>();
        try {
            JSONObject st = new JSONObject().put("from", new JSONArray().put(new JSONObject().put("collectionId", "messages")))
                    .put("orderBy", new JSONArray().put(new JSONObject().put("field", new JSONObject().put("fieldPath", "createdAt")).put("direction", "DESCENDING"))).put("limit", 5);
            Request req = new Request.Builder().url(FIRESTORE_BASE + "/chats/" + channelId + ":runQuery").addHeader("Authorization", "Bearer " + idToken).post(RequestBody.create(JSON, new JSONObject().put("structuredQuery", st).toString())).build();
            try (Response resp = getClient().newCall(req).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) return list;
                JSONArray arr = new JSONArray(resp.body().string());
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject row = arr.getJSONObject(i);
                    if (!row.has("document")) continue;
                    JSONObject f = row.getJSONObject("document").optJSONObject("fields");
                    if (f == null) continue;
                    list.add(new MsgItem(f.has("senderId") ? f.getJSONObject("senderId").optString("stringValue", "") : "", f.has("text") ? f.getJSONObject("text").optString("stringValue", "") : "", f.has("image") ? f.getJSONObject("image").optString("stringValue", "") : "", false));
                }
            }
            return list;
        } catch (Exception e) { return new ArrayList<>(); }
    }

    public static String startDirectChatByUsername(String rawTarget) throws Exception {
        String target = rawTarget.trim().replaceFirst("^@", "").toLowerCase(Locale.US);
        if (target.isEmpty() || target.equals(myUsername)) throw new Exception("Укажите юзернейм собеседника");
        JSONObject unameDoc = getDocumentFields("usernames/" + target);
        if (unameDoc == null || !unameDoc.has("uid")) throw new Exception("Пользователь @" + target + " не найден");
        String otherUid = unameDoc.getJSONObject("uid").getString("stringValue");
        String[] pair = new String[]{myUid, otherUid};
        Arrays.sort(pair);
        String chatId = pair[0] + "_" + pair[1];
        if (getDocumentFields("chats/" + chatId) == null) {
            JSONObject cf = new JSONObject().put("type", strVal("direct")).put("members", arrVal(pair)).put("updatedAt", tsVal(isoNow()));
            patchDocument("chats/" + chatId, cf);
        }
        return chatId;
    }

    private static JSONObject getDocumentFields(String docPath) {
        try {
            Request.Builder rb = new Request.Builder().url(FIRESTORE_BASE + "/" + docPath).get();
            if (!idToken.isEmpty()) rb.addHeader("Authorization", "Bearer " + idToken);
            try (Response resp = getClient().newCall(rb.build()).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) return null;
                return new JSONObject(resp.body().string()).optJSONObject("fields");
            }
        } catch (Exception e) { return null; }
    }

    private static void patchDocument(String docPath, JSONObject fields) throws Exception {
        Request req = new Request.Builder().url(FIRESTORE_BASE + "/" + docPath).addHeader("Authorization", "Bearer " + idToken).patch(RequestBody.create(JSON, new JSONObject().put("fields", fields).toString())).build();
        try (Response resp = getClient().newCall(req).execute()) { if (!resp.isSuccessful()) throw new Exception("Ошибка записи: " + resp.code()); }
    }

    private static void patchFields(String docPath, JSONObject fields, String maskField) throws Exception {
        Request req = new Request.Builder().url(FIRESTORE_BASE + "/" + docPath + "?updateMask.fieldPaths=" + maskField).addHeader("Authorization", "Bearer " + idToken).patch(RequestBody.create(JSON, new JSONObject().put("fields", fields).toString())).build();
        try (Response resp = getClient().newCall(req).execute()) { if (!resp.isSuccessful()) throw new Exception("Ошибка обновления: " + resp.code()); }
    }

    public static List loadChats() throws Exception {
        JSONObject ff = new JSONObject().put("field", new JSONObject().put("fieldPath", "members")).put("op", "ARRAY_CONTAINS").put("value", strVal(myUid));
        JSONObject st = new JSONObject().put("from", new JSONArray().put(new JSONObject().put("collectionId", "chats"))).put("where", new JSONObject().put("fieldFilter", ff));
        Request req = new Request.Builder().url(FIRESTORE_BASE + ":runQuery").addHeader("Authorization", "Bearer " + idToken).post(RequestBody.create(JSON, new JSONObject().put("structuredQuery", st).toString())).build();
        List result = new ArrayList<>();
        try (Response resp = getClient().newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return result;
            JSONArray arr = new JSONArray(resp.body().string());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject row = arr.getJSONObject(i);
                if (!row.has("document")) continue;
                JSONObject doc = row.getJSONObject("document");
                String fullName = doc.getString("name");
                String chatId = fullName.substring(fullName.lastIndexOf('/') + 1);
                JSONObject f = doc.optJSONObject("fields");
                if (f == null) continue;
                String type = f.has("type") ? f.getJSONObject("type").optString("stringValue", "direct") : "direct";
                if (!"direct".equals(type)) continue;
                String title = "";
                String lastText = "Нет сообщений";
                if (f.has("lastMessage")) {
                    JSONObject lm = f.getJSONObject("lastMessage").optJSONObject("mapValue");
                    if (lm != null && lm.has("fields")) {
                        JSONObject lmf = lm.getJSONObject("fields");
                        if (lmf.has("text")) lastText = lmf.getJSONObject("text").optString("stringValue", "");
                        if (lastText.isEmpty() && lmf.has("image")) lastText = "[Фотография]";
                    }
                }
                if (f.has("members")) {
                    JSONArray members = f.getJSONObject("members").getJSONObject("arrayValue").optJSONArray("values");
                    if (members != null) {
                        for (int m = 0; m < members.length(); m++) {
                            String uid = members.getJSONObject(m).optString("stringValue", "");
                            if (!uid.equals(myUid)) { title = getUserName(uid); break; }
                        }
                    }
                }
                if (title.isEmpty()) title = "Диалог";
                result.add(new ChatItem(chatId, title, lastText, type));
            }
        }
        return result;
    }

    public static List loadMessages(String chatId) throws Exception {
        JSONObject st = new JSONObject().put("from", new JSONArray().put(new JSONObject().put("collectionId", "messages")))
                .put("orderBy", new JSONArray().put(new JSONObject().put("field", new JSONObject().put("fieldPath", "createdAt")).put("direction", "ASCENDING"))).put("limit", 100);
        Request req = new Request.Builder().url(FIRESTORE_BASE + "/chats/" + chatId + ":runQuery").addHeader("Authorization", "Bearer " + idToken).post(RequestBody.create(JSON, new JSONObject().put("structuredQuery", st).toString())).build();
        List list = new ArrayList<>();
        try (Response resp = getClient().newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return list;
            JSONArray arr = new JSONArray(resp.body().string());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject row = arr.getJSONObject(i);
                if (!row.has("document")) continue;
                JSONObject f = row.getJSONObject("document").optJSONObject("fields");
                if (f == null) continue;
                String sid = f.has("senderId") ? f.getJSONObject("senderId").optString("stringValue", "") : "";
                list.add(new MsgItem(sid, f.has("text") ? f.getJSONObject("text").optString("stringValue", "") : "", f.has("image") ? f.getJSONObject("image").optString("stringValue", "") : "", sid.equals(myUid)));
            }
        }
        return list;
    }

    public static void sendMessage(String chatId, String text, String imageBase64) throws Exception {
        String now = isoNow();
        JSONObject f = new JSONObject().put("senderId", strVal(myUid)).put("text", strVal(text)).put("createdAt", tsVal(now));
        f.put("image", (imageBase64 != null && !imageBase64.isEmpty()) ? strVal(imageBase64) : new JSONObject().put("nullValue", JSONObject.NULL));
        Request req = new Request.Builder().url(FIRESTORE_BASE + "/chats/" + chatId + "/messages").addHeader("Authorization", "Bearer " + idToken).post(RequestBody.create(JSON, new JSONObject().put("fields", f).toString())).build();
        try (Response resp = getClient().newCall(req).execute()) { if (!resp.isSuccessful()) throw new Exception("Не удалось отправить: " + resp.code()); }
        JSONObject lmMap = new JSONObject().put("mapValue", new JSONObject().put("fields", new JSONObject().put("senderId", strVal(myUid)).put("text", strVal(text.isEmpty() ? "[Фотография]" : text))));
        JSONObject cf = new JSONObject().put("lastMessage", lmMap).put("updatedAt", tsVal(now));
        Request upd = new Request.Builder().url(FIRESTORE_BASE + "/chats/" + chatId + "?updateMask.fieldPaths=lastMessage&updateMask.fieldPaths=updatedAt").addHeader("Authorization", "Bearer " + idToken).patch(RequestBody.create(JSON, new JSONObject().put("fields", cf).toString())).build();
        getClient().newCall(upd).execute().close();
    }

    private static JSONObject strVal(String s) throws Exception { return new JSONObject().put("stringValue", s); }
    private static JSONObject tsVal(String iso) throws Exception { return new JSONObject().put("timestampValue", iso); }
    private static JSONObject arrVal(String[] items) throws Exception {
        JSONArray arr = new JSONArray();
        for (String s : items) arr.put(strVal(s));
        return new JSONObject().put("arrayValue", new JSONObject().put("values", arr));
    }
    private static String isoNow() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf.format(new Date());
    }

    public static class ChatItem {
        public final String id, title, lastText, type;
        public ChatItem(String id, String title, String lastText, String type) { this.id = id; this.title = title; this.lastText = lastText; this.type = type; }
    }
    public static class MsgItem {
        public final String senderId, text, image; public final boolean mine;
        public MsgItem(String senderId, String text, String image, boolean mine) { this.senderId = senderId; this.text = text; this.image = image; this.mine = mine; }
    }
    public static class PostItem {
        public final String authorTitle, text, image, targetChatId; public final boolean isChannel;
        public PostItem(String authorTitle, String text, String image, String targetChatId, boolean isChannel) { this.authorTitle = authorTitle; this.text = text; this.image = image; this.targetChatId = targetChatId; this.isChannel = isChannel; }
    }

    private static class Tls12SocketFactory extends SSLSocketFactory {
        private static final String[] TLS_V12_ONLY = {"TLSv1.2"};
        final SSLSocketFactory delegate;
        Tls12SocketFactory(SSLSocketFactory base) { this.delegate = base; }
        @Override public String[] getDefaultCipherSuites() { return delegate.getDefaultCipherSuites(); }
        @Override public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }
        @Override public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException { return patch(delegate.createSocket(s, host, port, autoClose)); }
        @Override public Socket createSocket(String host, int port) throws IOException { return patch(delegate.createSocket(host, port)); }
        @Override public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException { return patch(delegate.createSocket(host, port, localHost, localPort)); }
        @Override public Socket createSocket(InetAddress host, int port) throws IOException { return patch(delegate.createSocket(host, port)); }
        @Override public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException { return patch(delegate.createSocket(address, port, localAddress, localPort)); }
        private Socket patch(Socket s) { if (s instanceof SSLSocket) ((SSLSocket) s).setEnabledProtocols(TLS_V12_ONLY); return s; }
    }
}
