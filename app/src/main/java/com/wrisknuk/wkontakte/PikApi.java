package com.wrisknuk.wkontakte;

import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.security.KeyStore;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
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
    public static final String LOGIN_DOMAIN = "@users.pik.app";
    public static final String FIRESTORE_BASE = "https://firestore.googleapis.com/v1/projects/"
            + PROJECT_ID + "/databases/(default)/documents";
    public static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final String AUTH_BASE = "https://identitytoolkit.googleapis.com/v1";

    public static String idToken = "";
    public static String refreshToken = "";
    public static String myUid = "";
    public static String myUsername = "";
    public static String myName = "";
    public static String myStatus = "";

    private static long tokenTime = 0;

    private static OkHttpClient client;

    public static OkHttpClient getClient() {
        if (client != null) return client;
        OkHttpClient.Builder builder = new OkHttpClient.Builder();
        if (Build.VERSION.SDK_INT >= 16 && Build.VERSION.SDK_INT < 22) {
            try {
                TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
                tmf.init((KeyStore) null);
                TrustManager[] trustManagers = tmf.getTrustManagers();
                X509TrustManager trustManager = (X509TrustManager) trustManagers[0];

                SSLContext sc = SSLContext.getInstance("TLSv1.2");
                sc.init(null, new TrustManager[]{trustManager}, null);
                builder.sslSocketFactory(new Tls12SocketFactory(sc.getSocketFactory()), trustManager);

                ConnectionSpec cs = new ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
                        .tlsVersions(TlsVersion.TLS_1_2)
                        .build();
                builder.connectionSpecs(Collections.singletonList(cs));
            } catch (Exception ignored) {
            }
        }
        client = builder.build();
        return client;
    }

    private static String authError(JSONObject json, String fallback) {
        try {
            String msg = json.optJSONObject("error").optString("message", fallback);
            if ("EMAIL_NOT_FOUND".equals(msg)) return "Аккаунт не найден";
            if ("INVALID_PASSWORD".equals(msg)) return "Неверный пароль";
            if ("INVALID_EMAIL".equals(msg)) return "Неверный адрес входа";
            if ("EMAIL_EXISTS".equals(msg)) return "Этот юзернейм уже занят";
            if ("WEAK_PASSWORD".equals(msg)) return "Пароль слишком короткий (минимум 6 символов)";
            if ("TOO_MANY_ATTEMPTS_TRY_LATER".equals(msg)) return "Слишком много попыток, попробуйте позже";
            return msg;
        } catch (Exception e) {
            return fallback;
        }
    }

    public static String getUsernameEmail(String username) {
        JSONObject f = getDocumentFields("usernames/" + username);
        if (f != null && f.has("email")) {
            String e = f.optJSONObject("email").optString("stringValue", "");
            return e.isEmpty() ? null : e;
        }
        return null;
    }

    public static synchronized void refreshIdToken() throws Exception {
        if (refreshToken.isEmpty()) throw new Exception("Нужно войти заново");
        JSONObject body = new JSONObject();
        body.put("grant_type", "refresh_token");
        body.put("refresh_token", refreshToken);
        Request req = new Request.Builder()
                .url("https://securetoken.googleapis.com/v1/token?key=" + API_KEY)
                .post(RequestBody.create(JSON, body.toString()))
                .build();
        try (Response resp = getClient().newCall(req).execute()) {
            String respStr = resp.body() != null ? resp.body().string() : "";
            JSONObject json = new JSONObject(respStr);
            if (!resp.isSuccessful()) throw new Exception("Сессия истекла, войдите заново");
            idToken = json.getString("id_token");
            refreshToken = json.optString("refresh_token", refreshToken);
            tokenTime = System.currentTimeMillis();
        }
    }

    public static synchronized void ensureFresh() throws Exception {
        if (idToken.isEmpty()) return;
        if (System.currentTimeMillis() - tokenTime < 45L * 60L * 1000L) return;
        refreshIdToken();
    }

    public static void login(String email, String password) throws Exception {
        JSONObject body = new JSONObject();
        body.put("email", email);
        body.put("password", password);
        body.put("returnSecureToken", true);

        Request req = new Request.Builder()
                .url(AUTH_BASE + "/accounts:signInWithPassword?key=" + API_KEY)
                .post(RequestBody.create(JSON, body.toString()))
                .build();

        try (Response resp = getClient().newCall(req).execute()) {
            String respStr = resp.body() != null ? resp.body().string() : "";
            JSONObject json = new JSONObject(respStr);
            if (!resp.isSuccessful()) throw new Exception(authError(json, "Ошибка входа"));
            idToken = json.getString("idToken");
            refreshToken = json.optString("refreshToken", "");
            tokenTime = System.currentTimeMillis();
            myUid = json.getString("localId");
            String emailIn = json.optString("email", "");
            myUsername = emailIn.endsWith(LOGIN_DOMAIN)
                    ? emailIn.substring(0, emailIn.length() - LOGIN_DOMAIN.length())
                    : emailIn;
            loadMyProfile();
        }
    }

    private static void loadMyProfile() {
        JSONObject f = getDocumentFields("users/" + myUid);
        if (f != null) {
            if (f.has("username")) {
                String u = f.optJSONObject("username").optString("stringValue", "");
                if (!u.isEmpty()) myUsername = u;
            }
            if (f.has("name")) {
                String n = f.optJSONObject("name").optString("stringValue", "");
                if (!n.isEmpty()) myName = n;
            }
            if (f.has("status")) {
                myStatus = f.optJSONObject("status").optString("stringValue", "");
            }
        }
        if (myName == null || myName.isEmpty()) myName = myUsername;
    }

    public static void register(String rawUsername, String rawName, String password) throws Exception {
        String username = rawUsername.trim().replaceFirst("^@", "").toLowerCase(Locale.US);
        String cleanName = rawName.trim().isEmpty() ? username : rawName.trim();
        if (!username.matches("^[a-z][a-z0-9_]{2,31}$")) {
            throw new Exception("Юзернейм: 3-32 символа, латиница, цифры и _, с буквы");
        }
        if (password.length() < 6) {
            throw new Exception("Пароль — минимум 6 символов");
        }
        if (getDocumentFields("usernames/" + username) != null) {
            throw new Exception("Этот юзернейм уже занят");
        }

        JSONObject body = new JSONObject();
        body.put("email", username + LOGIN_DOMAIN);
        body.put("password", password);
        body.put("returnSecureToken", true);

        Request req = new Request.Builder()
                .url(AUTH_BASE + "/accounts:signUp?key=" + API_KEY)
                .post(RequestBody.create(JSON, body.toString()))
                .build();

        try (Response resp = getClient().newCall(req).execute()) {
            String respStr = resp.body() != null ? resp.body().string() : "";
            JSONObject json = new JSONObject(respStr);
            if (!resp.isSuccessful()) throw new Exception(authError(json, "Ошибка регистрации"));
            idToken = json.getString("idToken");
            refreshToken = json.optString("refreshToken", "");
            tokenTime = System.currentTimeMillis();
            myUid = json.getString("localId");
            myUsername = username;
            myName = cleanName;
            myStatus = "";
        }

        JSONObject uf = new JSONObject();
        uf.put("username", strVal(username));
        uf.put("name", strVal(cleanName));
        uf.put("status", strVal(""));
        uf.put("createdAt", tsVal(isoNow()));
        patchDocument("users/" + myUid, uf);

        JSONObject unl = new JSONObject();
        unl.put("uid", strVal(myUid));
        unl.put("email", strVal(username + LOGIN_DOMAIN));
        unl.put("type", strVal("user"));
        patchDocument("usernames/" + username, unl);
    }

    public static void updateProfile(String name, String status) throws Exception {
        ensureFresh();
        String cleanName = name.trim();
        if (cleanName.isEmpty()) throw new Exception("Имя не может быть пустым");
        JSONObject f = new JSONObject();
        f.put("name", strVal(cleanName));
        f.put("status", strVal(status.trim()));
        patchDocumentWithMask("users/" + myUid, f, Arrays.asList("name", "status"));
        myName = cleanName;
        myStatus = status.trim();
    }

    public static void logout() {
        idToken = "";
        refreshToken = "";
        myUid = "";
        myUsername = "";
        myName = "";
        myStatus = "";
    }

    public static String startDirectChatByUsername(String rawTarget) throws Exception {
        String target = rawTarget.trim().replaceFirst("^@", "").toLowerCase(Locale.US);
        if (target.isEmpty() || target.equals(myUsername)) {
            throw new Exception("Укажите корректный юзернейм собеседника");
        }
        JSONObject unameDoc = getDocumentFields("usernames/" + target);
        if (unameDoc == null || !unameDoc.has("uid")) {
            throw new Exception("Пользователь @" + target + " не найден");
        }
        String otherUid = unameDoc.getJSONObject("uid").getString("stringValue");

        String[] pair = new String[]{myUid, otherUid};
        Arrays.sort(pair);
        String chatId = pair[0] + "_" + pair[1];

        if (getDocumentFields("chats/" + chatId) == null) {
            JSONArray membersArr = new JSONArray();
            membersArr.put(strVal(pair[0]));
            membersArr.put(strVal(pair[1]));
            JSONObject chatFields = new JSONObject();
            chatFields.put("type", strVal("direct"));
            chatFields.put("members", new JSONObject().put("arrayValue", new JSONObject().put("values", membersArr)));
            chatFields.put("updatedAt", tsVal(isoNow()));
            patchDocument("chats/" + chatId, chatFields);
        }
        return chatId;
    }

    public static String resolveDisplayName(String uid, String fallback) {
        if (uid == null || uid.isEmpty()) return fallback;
        if (uid.equals(myUid) && myName != null && !myName.isEmpty()) return myName;
        JSONObject f = getDocumentFields("users/" + uid);
        if (f != null && f.has("name")) {
            String n = f.optJSONObject("name").optString("stringValue", "");
            if (!n.isEmpty()) return n;
        }
        return fallback;
    }

    public static JSONObject getDocumentFields(String docPath) {
        try {
            ensureFresh();
            Request.Builder rb = new Request.Builder().url(FIRESTORE_BASE + "/" + docPath).get();
            if (!idToken.isEmpty()) rb.addHeader("Authorization", "Bearer " + idToken);
            try (Response resp = getClient().newCall(rb.build()).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) return null;
                JSONObject obj = new JSONObject(resp.body().string());
                return obj.optJSONObject("fields");
            }
        } catch (Exception e) {
            return null;
        }
    }

    public static void patchDocument(String docPath, JSONObject fields) throws Exception {
        ensureFresh();
        JSONObject doc = new JSONObject().put("fields", fields);
        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + "/" + docPath)
                .addHeader("Authorization", "Bearer " + idToken)
                .patch(RequestBody.create(JSON, doc.toString()))
                .build();
        try (Response resp = getClient().newCall(req).execute()) {
            if (!resp.isSuccessful()) {
                throw new Exception("Ошибка записи в базу: " + resp.code());
            }
        }
    }

    public static void patchDocumentWithMask(String docPath, JSONObject fields, List<String> maskFields) throws Exception {
        ensureFresh();
        StringBuilder sb = new StringBuilder(FIRESTORE_BASE).append("/").append(docPath);
        if (maskFields != null && !maskFields.isEmpty()) {
            sb.append("?");
            for (int i = 0; i < maskFields.size(); i++) {
                if (i > 0) sb.append("&");
                sb.append("updateMask.fieldPaths=").append(maskFields.get(i));
            }
        }
        JSONObject doc = new JSONObject().put("fields", fields);
        Request req = new Request.Builder()
                .url(sb.toString())
                .addHeader("Authorization", "Bearer " + idToken)
                .patch(RequestBody.create(JSON, doc.toString()))
                .build();
        try (Response resp = getClient().newCall(req).execute()) {
            if (!resp.isSuccessful()) {
                throw new Exception("Ошибка обновления документа: " + resp.code());
            }
        }
    }

    public static List<ChatItem> loadChats() throws Exception {
        ensureFresh();
        JSONObject query = new JSONObject();
        JSONObject structured = new JSONObject();
        JSONArray from = new JSONArray();
        from.put(new JSONObject().put("collectionId", "chats"));
        structured.put("from", from);
        JSONObject fieldFilter = new JSONObject();
        fieldFilter.put("field", new JSONObject().put("fieldPath", "members"));
        fieldFilter.put("op", "ARRAY_CONTAINS");
        fieldFilter.put("value", strVal(myUid));
        structured.put("where", new JSONObject().put("fieldFilter", fieldFilter));
        query.put("structuredQuery", structured);

        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + ":runQuery")
                .addHeader("Authorization", "Bearer " + idToken)
                .post(RequestBody.create(JSON, query.toString()))
                .build();

        List<ChatItem> result = new ArrayList<>();
        try (Response resp = getClient().newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return result;
            JSONArray arr = new JSONArray(resp.body().string());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject row = arr.getJSONObject(i);
                if (!row.has("document")) continue;
                JSONObject doc = row.getJSONObject("document");
                String fullName = doc.getString("name");
                String chatId = fullName.substring(fullName.lastIndexOf('/') + 1);
                JSONObject fields = doc.optJSONObject("fields");
                if (fields == null) continue;

                String type = fields.has("type") ? fields.optJSONObject("type").optString("stringValue", "direct") : "direct";
                if (!"direct".equals(type)) continue;

                String title = "";
                String lastText = "Нет сообщений";
                if (fields.has("lastMessage")) {
                    JSONObject lm = fields.getJSONObject("lastMessage").optJSONObject("mapValue");
                    if (lm != null && lm.has("fields")) {
                        JSONObject lmf = lm.getJSONObject("fields");
                        if (lmf.has("text")) {
                            lastText = lmf.optJSONObject("text").optString("stringValue", "");
                        }
                    }
                }

                if (fields.has("members")) {
                    JSONArray members = fields.getJSONObject("members")
                            .optJSONObject("arrayValue") != null
                            ? fields.getJSONObject("members").getJSONObject("arrayValue").optJSONArray("values")
                            : null;
                    if (members != null) {
                        for (int m = 0; m < members.length(); m++) {
                            String uid = members.getJSONObject(m).optString("stringValue", "");
                            if (!uid.isEmpty() && !uid.equals(myUid)) {
                                title = resolveDisplayName(uid, "@" + myUsername);
                                break;
                            }
                        }
                    }
                }

                if (title.isEmpty()) title = "Диалог";
                result.add(new ChatItem(chatId, title, lastText, type));
            }
        }
        return result;
    }

    public static List<MsgItem> loadMessages(String chatId) throws Exception {
        ensureFresh();
        JSONObject query = new JSONObject();
        JSONObject structured = new JSONObject();
        JSONArray from = new JSONArray();
        from.put(new JSONObject().put("collectionId", "messages"));
        structured.put("from", from);
        JSONArray orderBy = new JSONArray();
        orderBy.put(new JSONObject()
                .put("field", new JSONObject().put("fieldPath", "createdAt"))
                .put("direction", "ASCENDING"));
        structured.put("orderBy", orderBy);
        structured.put("limit", 100);
        query.put("structuredQuery", structured);

        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + "/chats/" + chatId + ":runQuery")
                .addHeader("Authorization", "Bearer " + idToken)
                .post(RequestBody.create(JSON, query.toString()))
                .build();

        List<MsgItem> list = new ArrayList<>();
        try (Response resp = getClient().newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return list;
            JSONArray arr = new JSONArray(resp.body().string());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject row = arr.getJSONObject(i);
                if (!row.has("document")) continue;
                JSONObject fields = row.getJSONObject("document").optJSONObject("fields");
                if (fields == null) continue;
                String senderId = fields.has("senderId") ? fields.optJSONObject("senderId").optString("stringValue", "") : "";
                String text = fields.has("text") ? fields.optJSONObject("text").optString("stringValue", "") : "";
                list.add(new MsgItem(senderId, text, senderId.equals(myUid)));
            }
        }
        return list;
    }

    public static void sendMessage(String chatId, String text) throws Exception {
        ensureFresh();
        String clean = text.trim();
        if (clean.isEmpty()) throw new Exception("Пустое сообщение");
        String now = isoNow();

        JSONObject fields = new JSONObject();
        fields.put("senderId", strVal(myUid));
        fields.put("text", strVal(clean));
        fields.put("createdAt", tsVal(now));
        JSONObject doc = new JSONObject().put("fields", fields);

        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + "/chats/" + chatId + "/messages")
                .addHeader("Authorization", "Bearer " + idToken)
                .post(RequestBody.create(JSON, doc.toString()))
                .build();
        try (Response resp = getClient().newCall(req).execute()) {
            if (!resp.isSuccessful()) throw new Exception("Не удалось отправить сообщение: " + resp.code());
        }

        JSONObject lmFields = new JSONObject();
        lmFields.put("senderId", strVal(myUid));
        lmFields.put("text", strVal(clean));
        JSONObject lmMap = new JSONObject().put("mapValue", new JSONObject().put("fields", lmFields));
        JSONObject chatFields = new JSONObject();
        chatFields.put("lastMessage", lmMap);
        chatFields.put("updatedAt", tsVal(now));
        patchDocumentWithMask("chats/" + chatId, chatFields, Arrays.asList("lastMessage", "updatedAt"));
    }

    public static List<UserInfo> loadUsers(int limit) throws Exception {
        ensureFresh();
        JSONObject query = new JSONObject();
        JSONObject structured = new JSONObject();
        JSONArray from = new JSONArray();
        from.put(new JSONObject().put("collectionId", "users"));
        structured.put("from", from);
        structured.put("limit", limit);
        query.put("structuredQuery", structured);

        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + ":runQuery")
                .addHeader("Authorization", "Bearer " + idToken)
                .post(RequestBody.create(JSON, query.toString()))
                .build();

        List<UserInfo> result = new ArrayList<>();
        try (Response resp = getClient().newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return result;
            JSONArray arr = new JSONArray(resp.body().string());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject row = arr.getJSONObject(i);
                if (!row.has("document")) continue;
                JSONObject doc = row.getJSONObject("document");
                String docName = doc.getString("name");
                String uid = docName.substring(docName.lastIndexOf('/') + 1);
                if (uid.equals(myUid)) continue;
                JSONObject f = doc.optJSONObject("fields");
                if (f == null) continue;
                String username = f.has("username") ? f.optJSONObject("username").optString("stringValue", "") : "";
                String name = f.has("name") ? f.optJSONObject("name").optString("stringValue", "") : "";
                String status = f.has("status") ? f.optJSONObject("status").optString("stringValue", "") : "";
                result.add(new UserInfo(uid, username, name, status));
            }
        }
        return result;
    }

    public static List<PostItem> loadWallPosts(String wallId) throws Exception {
        ensureFresh();
        JSONObject query = new JSONObject();
        JSONObject structured = new JSONObject();
        JSONArray from = new JSONArray();
        from.put(new JSONObject().put("collectionId", "posts"));
        structured.put("from", from);
        JSONArray orderBy = new JSONArray();
        orderBy.put(new JSONObject()
                .put("field", new JSONObject().put("fieldPath", "createdAt"))
                .put("direction", "DESCENDING"));
        structured.put("orderBy", orderBy);
        structured.put("limit", 100);
        query.put("structuredQuery", structured);

        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + "/walls/" + wallId + ":runQuery")
                .addHeader("Authorization", "Bearer " + idToken)
                .post(RequestBody.create(JSON, query.toString()))
                .build();

        List<PostItem> list = new ArrayList<>();
        try (Response resp = getClient().newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return list;
            JSONArray arr = new JSONArray(resp.body().string());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject row = arr.getJSONObject(i);
                if (!row.has("document")) continue;
                JSONObject fields = row.getJSONObject("document").optJSONObject("fields");
                if (fields == null) continue;
                String authorName = fields.has("authorName") ? fields.optJSONObject("authorName").optString("stringValue", "") : "";
                String text = fields.has("text") ? fields.optJSONObject("text").optString("stringValue", "") : "";
                String createdAt = fields.has("createdAt") ? fields.optJSONObject("createdAt").optString("timestampValue", "") : "";
                list.add(new PostItem(authorName, text, createdAt));
            }
        }
        return list;
    }

    public static void publishWallPost(String wallId, String text) throws Exception {
        ensureFresh();
        String clean = text.trim();
        if (clean.isEmpty()) throw new Exception("Введите текст записи");
        String now = isoNow();

        JSONObject fields = new JSONObject();
        fields.put("authorName", strVal(myName));
        fields.put("text", strVal(clean));
        fields.put("createdAt", tsVal(now));

        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + "/walls/" + wallId + "/posts")
                .addHeader("Authorization", "Bearer " + idToken)
                .post(RequestBody.create(JSON, new JSONObject().put("fields", fields).toString()))
                .build();
        try (Response resp = getClient().newCall(req).execute()) {
            if (!resp.isSuccessful()) throw new Exception("Не удалось добавить запись: " + resp.code());
        }

        if (wallId.startsWith("c_")) {
            JSONObject upd = new JSONObject();
            upd.put("lastPost", strVal(clean));
            patchDocumentWithMask("channels/" + wallId, upd, Arrays.asList("lastPost"));
        }
    }

    public static String normalizeChannelSlug(String raw) {
        String s = raw.trim().toLowerCase(Locale.US);
        String[] from = {"а","б","в","г","д","е","ё","ж","з","и","й","к","л","м","н","о","п","р","с","т","у","ф","х","ц","ч","ш","щ","ъ","ы","ь","э","ю","я"};
        String[] to = {"a","b","v","g","d","e","e","zh","z","i","y","k","l","m","n","o","p","r","s","t","u","f","h","c","ch","sh","sh","","y","","e","yu","ya"};
        StringBuilder sb = new StringBuilder();
        for (int ci = 0; ci < s.length(); ci++) {
            String cs = String.valueOf(s.charAt(ci));
            boolean replaced = false;
            for (int i = 0; i < from.length; i++) {
                if (cs.equals(from[i])) { sb.append(to[i]); replaced = true; break; }
            }
            if (!replaced) sb.append(cs);
        }
        s = sb.toString().replace(' ', '_').replaceAll("[^a-z0-9_]", "");
        while (s.startsWith("_")) s = s.substring(1);
        while (s.endsWith("_")) s = s.substring(0, s.length() - 1);
        return s;
    }

    public static String createOrOpenChannel(String raw) throws Exception {
        ensureFresh();
        String slug = normalizeChannelSlug(raw);
        if (slug.isEmpty()) {
            throw new Exception("Название канала: только латиница, цифры и _");
        }
        String id = "c_" + slug;
        if (getDocumentFields("channels/" + id) == null) {
            JSONObject f = new JSONObject();
            f.put("title", strVal(raw.trim()));
            f.put("ownerId", strVal(myUid));
            f.put("lastPost", strVal("Канал создан"));
            f.put("createdAt", tsVal(isoNow()));
            patchDocument("channels/" + id, f);
        }
        return id;
    }

    public static List<ChannelInfo> loadChannels() throws Exception {
        ensureFresh();
        JSONObject query = new JSONObject();
        JSONObject structured = new JSONObject();
        JSONArray from = new JSONArray();
        from.put(new JSONObject().put("collectionId", "channels"));
        structured.put("from", from);
        structured.put("limit", 50);
        query.put("structuredQuery", structured);

        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + ":runQuery")
                .addHeader("Authorization", "Bearer " + idToken)
                .post(RequestBody.create(JSON, query.toString()))
                .build();

        List<ChannelInfo> result = new ArrayList<>();
        try (Response resp = getClient().newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return result;
            JSONArray arr = new JSONArray(resp.body().string());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject row = arr.getJSONObject(i);
                if (!row.has("document")) continue;
                JSONObject doc = row.getJSONObject("document");
                String fullName = doc.getString("name");
                String id = fullName.substring(fullName.lastIndexOf('/') + 1);
                JSONObject f = doc.optJSONObject("fields");
                if (f == null) continue;
                String title = f.has("title") ? f.optJSONObject("title").optString("stringValue", "Канал") : "Канал";
                String lastPost = f.has("lastPost") ? f.optJSONObject("lastPost").optString("stringValue", "Нет постов") : "Нет постов";
                result.add(new ChannelInfo(id, title, lastPost));
            }
        }
        return result;
    }

    public static List<PostItem> loadFeed() throws Exception {
        ensureFresh();
        JSONObject query = new JSONObject();
        JSONObject structured = new JSONObject();
        JSONArray from = new JSONArray();
        from.put(new JSONObject().put("collectionId", "posts").put("allDescendants", true));
        structured.put("from", from);
        JSONArray orderBy = new JSONArray();
        orderBy.put(new JSONObject()
                .put("field", new JSONObject().put("fieldPath", "createdAt"))
                .put("direction", "DESCENDING"));
        structured.put("orderBy", orderBy);
        structured.put("limit", 100);
        query.put("structuredQuery", structured);

        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + ":runQuery")
                .addHeader("Authorization", "Bearer " + idToken)
                .post(RequestBody.create(JSON, query.toString()))
                .build();

        List<PostItem> list = new ArrayList<>();
        try (Response resp = getClient().newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return list;
            JSONArray arr = new JSONArray(resp.body().string());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject row = arr.getJSONObject(i);
                if (!row.has("document")) continue;
                JSONObject fields = row.getJSONObject("document").optJSONObject("fields");
                if (fields == null) continue;
                String authorName = fields.has("authorName") ? fields.optJSONObject("authorName").optString("stringValue", "") : "";
                String text = fields.has("text") ? fields.optJSONObject("text").optString("stringValue", "") : "";
                String createdAt = fields.has("createdAt") ? fields.optJSONObject("createdAt").optString("timestampValue", "") : "";
                list.add(new PostItem(authorName, text, createdAt));
            }
        }
        return list;
    }

    public static JSONObject strVal(String s) throws Exception {
        return new JSONObject().put("stringValue", s);
    }

    public static JSONObject tsVal(String iso) throws Exception {
        return new JSONObject().put("timestampValue", iso);
    }

    public static String isoNow() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf.format(new Date());
    }

    public static class ChatItem {
        public final String id, title, lastText, type;
        public ChatItem(String id, String title, String lastText, String type) {
            this.id = id; this.title = title; this.lastText = lastText; this.type = type;
        }
    }

    public static class MsgItem {
        public final String senderId, text;
        public final boolean mine;
        public MsgItem(String senderId, String text, boolean mine) {
            this.senderId = senderId; this.text = text; this.mine = mine;
        }
    }

    public static class UserInfo {
        public final String uid, username, name, status;
        public UserInfo(String uid, String username, String name, String status) {
            this.uid = uid; this.username = username; this.name = name; this.status = status;
        }
    }

    public static class PostItem {
        public final String authorName, text, createdAt;
        public PostItem(String authorName, String text, String createdAt) {
            this.authorName = authorName; this.text = text; this.createdAt = createdAt;
        }
    }

    public static class ChannelInfo {
        public final String id, title, lastPost;
        public ChannelInfo(String id, String title, String lastPost) {
            this.id = id; this.title = title; this.lastPost = lastPost;
        }
    }

    private static class Tls12SocketFactory extends SSLSocketFactory {
        private static final String[] TLS_V12_ONLY = {"TLSv1.2"};
        final SSLSocketFactory delegate;

        Tls12SocketFactory(SSLSocketFactory base) {
            this.delegate = base;
        }

        @Override public String[] getDefaultCipherSuites() { return delegate.getDefaultCipherSuites(); }
        @Override public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }

        @Override
        public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
            return patch(delegate.createSocket(s, host, port, autoClose));
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return patch(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            return patch(delegate.createSocket(host, port, localHost, localPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return patch(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
            return patch(delegate.createSocket(address, port, localAddress, localPort));
        }

        private Socket patch(Socket s) {
            if (s instanceof SSLSocket) {
                ((SSLSocket) s).setEnabledProtocols(TLS_V12_ONLY);
            }
            return s;
        }
    }
}