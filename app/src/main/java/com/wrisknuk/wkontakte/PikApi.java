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
    public static final String EMAIL_DOMAIN = "@users.pik.app";
    private static final String AUTH_BASE = "https://identitytoolkit.googleapis.com/v1";
    private static final String FIRESTORE_BASE = "https://firestore.googleapis.com/v1/projects/"
            + PROJECT_ID + "/databases/(default)/documents";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    public static String idToken = "";
    public static String myUid = "";
    public static String myUsername = "";
    public static String myName = "";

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
            String msg = json.getJSONObject("error").optString("message", fallback);
            if ("EMAIL_NOT_FOUND".equals(msg)) return "Аккаунт не найден";
            if ("INVALID_PASSWORD".equals(msg)) return "Неверный пароль";
            if ("EMAIL_EXISTS".equals(msg)) return "Этот юзернейм уже занят";
            if ("WEAK_PASSWORD".equals(msg)) return "Пароль слишком короткий (минимум 6 символов)";
            if ("TOO_MANY_ATTEMPTS_TRY_LATER".equals(msg)) return "Слишком много попыток, попробуйте позже";
            return msg;
        } catch (Exception e) {
            return fallback;
        }
    }

    public static void login(String rawUsername, String password) throws Exception {
        String username = rawUsername.trim().replaceFirst("^@", "").toLowerCase(Locale.US);
        if (username.isEmpty() || password.length() < 6) {
            throw new Exception("Введите корректный юзернейм и пароль от 6 символов");
        }
        String email = username + EMAIL_DOMAIN;
        JSONObject unameDoc = getDocumentFields("usernames/" + username);
        if (unameDoc != null && unameDoc.has("email")) {
            String customEmail = unameDoc.getJSONObject("email").optString("stringValue", "");
            if (!customEmail.isEmpty()) email = customEmail;
        }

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
            if (!resp.isSuccessful()) {
                throw new Exception(authError(json, "Ошибка входа"));
            }
            idToken = json.getString("idToken");
            myUid = json.getString("localId");
            myUsername = username;

            JSONObject userFields = getDocumentFields("users/" + myUid);
            if (userFields != null && userFields.has("name")) {
                myName = userFields.getJSONObject("name").optString("stringValue", username);
            } else {
                myName = username;
            }
        }
    }

    public static void register(String rawUsername, String rawName, String password) throws Exception {
        String username = rawUsername.trim().replaceFirst("^@", "").toLowerCase(Locale.US);
        String name = rawName.trim().isEmpty() ? username : rawName.trim();
        if (!username.matches("^[a-z][a-z0-9_]{2,31}$")) {
            throw new Exception("Юзернейм: 3-32 символа, латиница, цифры и _, с буквы");
        }
        if (password.length() < 6) {
            throw new Exception("Пароль — минимум 6 символов");
        }

        JSONObject existing = getDocumentFields("usernames/" + username);
        if (existing != null) {
            throw new Exception("Этот юзернейм уже занят");
        }

        JSONObject body = new JSONObject();
        body.put("email", username + EMAIL_DOMAIN);
        body.put("password", password);
        body.put("returnSecureToken", true);

        Request req = new Request.Builder()
                .url(AUTH_BASE + "/accounts:signUp?key=" + API_KEY)
                .post(RequestBody.create(JSON, body.toString()))
                .build();

        try (Response resp = getClient().newCall(req).execute()) {
            String respStr = resp.body() != null ? resp.body().string() : "";
            JSONObject json = new JSONObject(respStr);
            if (!resp.isSuccessful()) {
                throw new Exception(authError(json, "Ошибка регистрации"));
            }
            idToken = json.getString("idToken");
            myUid = json.getString("localId");
            myUsername = username;
            myName = name;
        }

        JSONObject userFields = new JSONObject();
        userFields.put("username", strVal(username));
        userFields.put("name", strVal(name));
        userFields.put("avatar", strVal(""));
        userFields.put("createdAt", tsVal(isoNow()));
        patchDocument("users/" + myUid, userFields);

        JSONObject unameFields = new JSONObject();
        unameFields.put("uid", strVal(myUid));
        unameFields.put("email", strVal(username + EMAIL_DOMAIN));
        unameFields.put("type", strVal("user"));
        patchDocument("usernames/" + username, unameFields);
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

        JSONObject existing = getDocumentFields("chats/" + chatId);
        if (existing == null) {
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

    private static JSONObject getDocumentFields(String docPath) {
        try {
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

    private static void patchDocument(String docPath, JSONObject fields) throws Exception {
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

    public static List<ChatItem> loadChats() throws Exception {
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

                String type = fields.has("type") ? fields.getJSONObject("type").optString("stringValue", "direct") : "direct";
                String title = fields.has("name") ? fields.getJSONObject("name").optString("stringValue", "") : "";
                String lastText = "Нет сообщений";
                if (fields.has("lastMessage")) {
                    JSONObject lm = fields.getJSONObject("lastMessage").optJSONObject("mapValue");
                    if (lm != null && lm.has("fields")) {
                        JSONObject lmf = lm.getJSONObject("fields");
                        if (lmf.has("text")) {
                            lastText = lmf.getJSONObject("text").optString("stringValue", "");
                        }
                    }
                }

                if ("direct".equals(type) && fields.has("members")) {
                    JSONArray members = fields.getJSONObject("members").getJSONObject("arrayValue").optJSONArray("values");
                    if (members != null) {
                        for (int m = 0; m < members.length(); m++) {
                            String uid = members.getJSONObject(m).optString("stringValue", "");
                            if (!uid.equals(myUid)) {
                                JSONObject uFields = getDocumentFields("users/" + uid);
                                if (uFields != null && uFields.has("name")) {
                                    title = uFields.getJSONObject("name").optString("stringValue", uid);
                                }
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
                String senderId = fields.has("senderId") ? fields.getJSONObject("senderId").optString("stringValue", "") : "";
                String text = fields.has("text") ? fields.getJSONObject("text").optString("stringValue", "") : "";
                list.add(new MsgItem(senderId, text, senderId.equals(myUid)));
            }
        }
        return list;
    }

    public static void sendMessage(String chatId, String text) throws Exception {
        String now = isoNow();
        JSONObject fields = new JSONObject();
        fields.put("senderId", strVal(myUid));
        fields.put("text", strVal(text));
        fields.put("createdAt", tsVal(now));
        JSONObject doc = new JSONObject().put("fields", fields);

        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + "/chats/" + chatId + "/messages")
                .addHeader("Authorization", "Bearer " + idToken)
                .post(RequestBody.create(JSON, doc.toString()))
                .build();
        try (Response resp = getClient().newCall(req).execute()) {
            if (!resp.isSuccessful()) throw new Exception("Не удалось отправить сообщение");
        }

        JSONObject lmFields = new JSONObject();
        lmFields.put("senderId", strVal(myUid));
        lmFields.put("text", strVal(text));
        JSONObject lmMap = new JSONObject().put("mapValue", new JSONObject().put("fields", lmFields));
        JSONObject chatFields = new JSONObject();
        chatFields.put("lastMessage", lmMap);
        chatFields.put("updatedAt", tsVal(now));
        JSONObject chatDoc = new JSONObject().put("fields", chatFields);

        Request upd = new Request.Builder()
                .url(FIRESTORE_BASE + "/chats/" + chatId + "?updateMask.fieldPaths=lastMessage&updateMask.fieldPaths=updatedAt")
                .addHeader("Authorization", "Bearer " + idToken)
                .patch(RequestBody.create(JSON, chatDoc.toString()))
                .build();
        getClient().newCall(upd).execute().close();
    }

    private static JSONObject strVal(String s) throws Exception {
        return new JSONObject().put("stringValue", s);
    }

    private static JSONObject tsVal(String iso) throws Exception {
        return new JSONObject().put("timestampValue", iso);
    }

    private static String isoNow() {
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