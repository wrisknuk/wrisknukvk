package com.wrisknuk.wkontakte;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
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
    public static final String FIRESTORE_BASE = "https://firestore.googleapis.com/v1/projects/" + PROJECT_ID + "/databases/(default)/documents";
    public static final String AUTH_SIGNUP = "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=" + API_KEY;
    public static final String AUTH_SIGNIN = "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=" + API_KEY;
    public static final String AUTH_REFRESH = "https://securetoken.googleapis.com/v1/token?key=" + API_KEY;
    private static final String PREFS_NAME = "wkontakte_prefs";
    private static final MediaType JSON_MEDIA = MediaType.parse("application/json; charset=utf-8");
    private static final MediaType FORM_MEDIA = MediaType.parse("application/x-www-form-urlencoded; charset=utf-8");

    private static OkHttpClient client;

    public static synchronized OkHttpClient getClient() {
        if (client == null) {
            OkHttpClient.Builder b = new OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(20, TimeUnit.SECONDS)
                    .writeTimeout(20, TimeUnit.SECONDS);
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
                try {
                    SSLContext sc = SSLContext.getInstance("TLSv1.2");
                    sc.init(null, null, null);
                    b.sslSocketFactory(new Tls12SocketFactory(sc.getSocketFactory()));
                    ConnectionSpec cs = new ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
                            .tlsVersions(TlsVersion.TLS_1_2).build();
                    List<ConnectionSpec> specs = new ArrayList<>();
                    specs.add(cs);
                    specs.add(ConnectionSpec.COMPATIBLE_TLS);
                    b.connectionSpecs(specs);
                } catch (Exception e) { e.printStackTrace(); }
            }
            client = b.build();
        }
        return client;
    }

    public static class Tls12SocketFactory extends SSLSocketFactory {
        private static final String[] TLS12 = {"TLSv1.2"};
        private final SSLSocketFactory delegate;
        public Tls12SocketFactory(SSLSocketFactory base) { this.delegate = base; }
        @Override public String[] getDefaultCipherSuites() { return delegate.getDefaultCipherSuites(); }
        @Override public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }
        @Override public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException { return patch(delegate.createSocket(s, host, port, autoClose)); }
        @Override public Socket createSocket(String host, int port) throws IOException { return patch(delegate.createSocket(host, port)); }
        @Override public Socket createSocket(String host, int port, InetAddress lh, int lp) throws IOException { return patch(delegate.createSocket(host, port, lh, lp)); }
        @Override public Socket createSocket(InetAddress host, int port) throws IOException { return patch(delegate.createSocket(host, port)); }
        @Override public Socket createSocket(InetAddress a, int p, InetAddress la, int lp) throws IOException { return patch(delegate.createSocket(a, p, la, lp)); }
        private Socket patch(Socket s) { if (s instanceof SSLSocket) ((SSLSocket) s).setEnabledProtocols(TLS12); return s; }
    }

    public static class AuthResult {
        public boolean success;
        public String errorMessage;
        public String uid;
        public String idToken;
        public String refreshToken;
    }

    public static class ChatItem {
        public String id;
        public String type;
        public String title;
        public List<String> participants = new ArrayList<>();
    }

    public static class MessageItem {
        public String id;
        public String chatId;
        public String authorId;
        public String authorName;
        public String text;
        public String createdAt;
    }

    public static class UserItem {
        public String uid;
        public String username;
        public String email;
        public String name;
        public String status;
    }

    public static SharedPreferences getPrefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static void saveSession(Context ctx, String username, String password, String uid, String idToken, String refreshToken) {
        getPrefs(ctx).edit()
                .putString("username", username)
                .putString("password", password)
                .putString("uid", uid)
                .putString("idToken", idToken)
                .putString("refreshToken", refreshToken)
                .apply();
    }

    public static void clearSession(Context ctx) { getPrefs(ctx).edit().clear().apply(); }
    public static String getUid(Context ctx) { return getPrefs(ctx).getString("uid", ""); }
    public static String getUsername(Context ctx) { return getPrefs(ctx).getString("username", ""); }
    public static String getIdToken(Context ctx) { return getPrefs(ctx).getString("idToken", ""); }

    public static String getCurrentIsoTime() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf.format(new Date());
    }

    public static String translateAuthError(String code) {
        if (code == null) return "Ошибка авторизации";
        if (code.contains("EMAIL_NOT_FOUND")) return "Аккаунт не найден";
        if (code.contains("INVALID_PASSWORD") || code.contains("INVALID_LOGIN_CREDENTIALS")) return "Неверный пароль";
        if (code.contains("EMAIL_EXISTS")) return "Этот юзернейм уже занят";
        if (code.contains("WEAK_PASSWORD")) return "Пароль слишком короткий (минимум 6 символов)";
        if (code.contains("TOO_MANY_ATTEMPTS_TRY_LATER")) return "Слишком много попыток, попробуйте позже";
        if (code.contains("USER_DISABLED")) return "Аккаунт отключён";
        return "Ошибка: " + code;
    }

    private static JSONObject authPayload(String username, String password) throws Exception {
        String email = username.trim().toLowerCase(Locale.US) + LOGIN_DOMAIN;
        JSONObject payload = new JSONObject();
        payload.put("email", email);
        payload.put("password", password);
        payload.put("returnSecureToken", true);
        return payload;
    }

    public static AuthResult login(Context ctx, String rawUsername, String password) {
        AuthResult res = new AuthResult();
        String username = rawUsername.trim().toLowerCase(Locale.US);
        try {
            Request req = new Request.Builder().url(AUTH_SIGNIN)
                    .post(RequestBody.create(JSON_MEDIA, authPayload(username, password).toString())).build();
            Response resp = getClient().newCall(req).execute();
            String body = resp.body() != null ? resp.body().string() : "";
            JSONObject json = new JSONObject(body);
            if (resp.isSuccessful()) {
                res.success = true;
                res.uid = json.optString("localId", "");
                res.idToken = json.optString("idToken", "");
                res.refreshToken = json.optString("refreshToken", "");
                saveSession(ctx, username, password, res.uid, res.idToken, res.refreshToken);
            } else {
                JSONObject err = json.optJSONObject("error");
                String msg = err != null ? err.optString("message", "") : "";
                res.errorMessage = translateAuthError(msg);
            }
        } catch (Exception e) { res.errorMessage = "Ошибка сети: " + e.getMessage(); }
        return res;
    }

    public static AuthResult register(Context ctx, String rawUsername, String password) {
        AuthResult res = new AuthResult();
        String username = rawUsername.trim().toLowerCase(Locale.US);
        if (username.isEmpty() || !username.matches("^[a-z0-9_]+$")) {
            res.errorMessage = "Юзернейм: только латиница, цифры и _";
            return res;
        }
        String email = username + LOGIN_DOMAIN;
        try {
            Request req = new Request.Builder().url(AUTH_SIGNUP)
                    .post(RequestBody.create(JSON_MEDIA, authPayload(username, password).toString())).build();
            Response resp = getClient().newCall(req).execute();
            String body = resp.body() != null ? resp.body().string() : "";
            JSONObject json = new JSONObject(body);
            if (resp.isSuccessful()) {
                res.success = true;
                res.uid = json.optString("localId", "");
                res.idToken = json.optString("idToken", "");
                res.refreshToken = json.optString("refreshToken", "");
                saveSession(ctx, username, password, res.uid, res.idToken, res.refreshToken);

                JSONObject uf = new JSONObject();
                uf.put("username", wrapString(username));
                uf.put("email", wrapString(email));
                uf.put("name", wrapString(username));
                uf.put("status", wrapString("В сети"));
                setDocument(ctx, "users/" + res.uid, uf);

                JSONObject un = new JSONObject();
                un.put("email", wrapString(email));
                setDocument(ctx, "usernames/" + username, un);

                List<String> parts = new ArrayList<>();
                parts.add(res.uid);
                JSONObject wf = new JSONObject();
                wf.put("type", wrapString("wall"));
                wf.put("title", wrapString("Стена " + username));
                wf.put("participants", wrapStringArray(parts));
                setDocument(ctx, "chats/wall_" + res.uid, wf);
            } else {
                JSONObject err = json.optJSONObject("error");
                String msg = err != null ? err.optString("message", "") : "";
                res.errorMessage = translateAuthError(msg);
            }
        } catch (Exception e) { res.errorMessage = "Ошибка сети: " + e.getMessage(); }
        return res;
    }

    public static boolean refreshToken(Context ctx) {
        SharedPreferences prefs = getPrefs(ctx);
        String refToken = prefs.getString("refreshToken", "");
        if (refToken.isEmpty()) return false;
        try {
            String formBody = "grant_type=refresh_token&refresh_token=" + refToken;
            Request req = new Request.Builder().url(AUTH_REFRESH)
                    .post(RequestBody.create(FORM_MEDIA, formBody)).build();
            Response resp = getClient().newCall(req).execute();
            String body = resp.body() != null ? resp.body().string() : "";
            if (resp.isSuccessful()) {
                JSONObject json = new JSONObject(body);
                String newIdToken = json.optString("id_token", "");
                String newRefToken = json.optString("refresh_token", refToken);
                String uid = json.optString("user_id", getUid(ctx));
                if (!newIdToken.isEmpty()) {
                    prefs.edit()
                            .putString("idToken", newIdToken)
                            .putString("refreshToken", newRefToken)
                            .putString("uid", uid)
                            .apply();
                    return true;
                }
            }
        } catch (Exception e) { e.printStackTrace(); }
        return false;
    }

    private static Response executeAuthorized(Context ctx, Request.Builder builder) throws IOException {
        String token = getIdToken(ctx);
        Request first = builder.build().newBuilder().header("Authorization", "Bearer " + token).build();
        Response resp = getClient().newCall(first).execute();
        if (resp.code() == 401) {
            resp.close();
            if (refreshToken(ctx)) {
                String newToken = getIdToken(ctx);
                Request retry = builder.build().newBuilder().header("Authorization", "Bearer " + newToken).build();
                return getClient().newCall(retry).execute();
            }
        }
        return resp;
    }

    public static JSONObject wrapString(String val) {
        JSONObject obj = new JSONObject();
        try { obj.put("stringValue", val != null ? val : ""); } catch (Exception ignored) {}
        return obj;
    }

    public static JSONObject wrapTimestamp(String iso) {
        JSONObject obj = new JSONObject();
        try { obj.put("timestampValue", iso); } catch (Exception ignored) {}
        return obj;
    }

    public static JSONObject wrapStringArray(List<String> list) {
        JSONObject root = new JSONObject();
        JSONObject arrayVal = new JSONObject();
        JSONArray values = new JSONArray();
        try {
            for (String s : list) values.put(wrapString(s));
            arrayVal.put("values", values);
            root.put("arrayValue", arrayVal);
        } catch (Exception ignored) {}
        return root;
    }

    public static JSONObject getDocumentFields(Context ctx, String docPath) {
        try {
            String url = FIRESTORE_BASE + "/" + docPath + "?key=" + API_KEY;
            Response resp = executeAuthorized(ctx, new Request.Builder().url(url).get());
            String body = resp.body() != null ? resp.body().string() : "";
            if (resp.isSuccessful()) {
                return new JSONObject(body).optJSONObject("fields");
            }
        } catch (Exception e) { e.printStackTrace(); }
        return null;
    }

    public static boolean setDocument(Context ctx, String docPath, JSONObject fields) {
        try {
            JSONObject root = new JSONObject();
            root.put("fields", fields);
            String url = FIRESTORE_BASE + "/" + docPath + "?key=" + API_KEY;
            Response resp = executeAuthorized(ctx, new Request.Builder().url(url)
                    .patch(RequestBody.create(JSON_MEDIA, root.toString())));
            boolean ok = resp.isSuccessful();
            resp.close();
            return ok;
        } catch (Exception e) { e.printStackTrace(); return false; }
    }

    public static JSONArray listCollection(Context ctx, String collection) {
        try {
            String url = FIRESTORE_BASE + "/" + collection + "?pageSize=300&key=" + API_KEY;
            Response resp = executeAuthorized(ctx, new Request.Builder().url(url).get());
            String body = resp.body() != null ? resp.body().string() : "";
            if (resp.isSuccessful()) {
                JSONArray docs = new JSONObject(body).optJSONArray("documents");
                return docs != null ? docs : new JSONArray();
            }
        } catch (Exception e) { e.printStackTrace(); }
        return new JSONArray();
    }

    public static String extractDocId(String fullName) {
        if (fullName == null) return "";
        int idx = fullName.lastIndexOf('/');
        return idx >= 0 ? fullName.substring(idx + 1) : fullName;
    }

    public static String extractString(JSONObject fields, String key) {
        if (fields == null) return "";
        JSONObject f = fields.optJSONObject(key);
        if (f == null) return "";
        if (f.has("stringValue")) return f.optString("stringValue", "");
        if (f.has("timestampValue")) return f.optString("timestampValue", "");
        if (f.has("integerValue")) return f.optString("integerValue", "");
        return "";
    }

    public static List<String> extractStringArray(JSONObject fields, String key) {
        List<String> list = new ArrayList<>();
        if (fields == null) return list;
        JSONObject f = fields.optJSONObject(key);
        if (f == null) return list;
        JSONObject arr = f.optJSONObject("arrayValue");
        if (arr == null) return list;
        JSONArray values = arr.optJSONArray("values");
        if (values == null) return list;
        for (int i = 0; i < values.length(); i++) {
            JSONObject item = values.optJSONObject(i);
            if (item != null) {
                String val = item.optString("stringValue", "");
                if (!val.isEmpty()) list.add(val);
            }
        }
        return list;
    }

    public static List<ChatItem> loadChats(Context ctx) {
        List<ChatItem> result = new ArrayList<>();
        JSONArray docs = listCollection(ctx, "chats");
        for (int i = 0; i < docs.length(); i++) {
            JSONObject doc = docs.optJSONObject(i);
            if (doc == null) continue;
            ChatItem item = new ChatItem();
            item.id = extractDocId(doc.optString("name", ""));
            JSONObject fields = doc.optJSONObject("fields");
            item.type = extractString(fields, "type");
            item.title = extractString(fields, "title");
            item.participants = extractStringArray(fields, "participants");
            result.add(item);
        }
        return result;
    }

    public static List<ChatItem> loadChannels(Context ctx) {
        List<ChatItem> channels = new ArrayList<>();
        for (ChatItem c : loadChats(ctx)) {
            if ("channel".equals(c.type)) channels.add(c);
        }
        return channels;
    }

    public static String transliterateSlug(String input) {
        if (input == null) return "channel_" + System.currentTimeMillis();
        String lower = input.toLowerCase(Locale.US).trim();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lower.length(); i++) {
            char ch = lower.charAt(i);
            switch (ch) {
                case 'а': sb.append('a'); break;
                case 'б': sb.append('b'); break;
                case 'в': sb.append('v'); break;
                case 'г': sb.append('g'); break;
                case 'д': sb.append('d'); break;
                case 'е': case 'ё': sb.append('e'); break;
                case 'ж': sb.append("zh"); break;
                case 'з': sb.append('z'); break;
                case 'и': sb.append('i'); break;
                case 'й': sb.append('y'); break;
                case 'к': sb.append('k'); break;
                case 'л': sb.append('l'); break;
                case 'м': sb.append('m'); break;
                case 'н': sb.append('n'); break;
                case 'о': sb.append('o'); break;
                case 'п': sb.append('p'); break;
                case 'р': sb.append('r'); break;
                case 'с': sb.append('s'); break;
                case 'т': sb.append('t'); break;
                case 'у': sb.append('u'); break;
                case 'ф': sb.append('f'); break;
                case 'х': sb.append("kh"); break;
                case 'ц': sb.append("ts"); break;
                case 'ч': sb.append("ch"); break;
                case 'ш': sb.append("sh"); break;
                case 'щ': sb.append("shch"); break;
                case 'ъ': case 'ь': break;
                case 'ы': sb.append('y'); break;
                case 'э': sb.append('e'); break;
                case 'ю': sb.append("yu"); break;
                case 'я': sb.append("ya"); break;
                case ' ': case '-': sb.append('_'); break;
                default:
                    if ((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9')) sb.append(ch);
                    break;
            }
        }
        String slug = sb.toString().replaceAll("_{2,}", "_").replaceAll("^_+|_+$", "");
        if (slug.isEmpty()) slug = "ch_" + (System.currentTimeMillis() % 100000);
        return slug;
    }

    public static String createChannel(Context ctx, String title) {
        String myUid = getUid(ctx);
        String chatId = "ch_" + transliterateSlug(title) + "_" + (System.currentTimeMillis() % 10000);
        List<String> parts = new ArrayList<>();
        parts.add(myUid);
        JSONObject fields = new JSONObject();
        try {
            fields.put("type", wrapString("channel"));
            fields.put("title", wrapString(title.trim()));
            fields.put("participants", wrapStringArray(parts));
        } catch (Exception ignored) {}
        return setDocument(ctx, "chats/" + chatId, fields) ? chatId : null;
    }

    public static String getOrCreateDmChat(Context ctx, String otherUid) {
        String myUid = getUid(ctx);
        List<String> ids = new ArrayList<>();
        ids.add(myUid);
        ids.add(otherUid);
        Collections.sort(ids);
        String chatId = ids.get(0) + "_" + ids.get(1);
        if (getDocumentFields(ctx, "chats/" + chatId) != null) return chatId;
        JSONObject fields = new JSONObject();
        try {
            fields.put("type", wrapString("dm"));
            fields.put("participants", wrapStringArray(ids));
        } catch (Exception ignored) {}
        return setDocument(ctx, "chats/" + chatId, fields) ? chatId : null;
    }

    public static List<MessageItem> loadMessages(Context ctx, String targetChatId) {
        List<MessageItem> result = new ArrayList<>();
        JSONArray docs = listCollection(ctx, "messages");
        for (int i = 0; i < docs.length(); i++) {
            JSONObject doc = docs.optJSONObject(i);
            if (doc == null) continue;
            JSONObject fields = doc.optJSONObject("fields");
            String cId = extractString(fields, "chatId");
            if (targetChatId == null || targetChatId.equals(cId)) {
                MessageItem m = new MessageItem();
                m.id = extractDocId(doc.optString("name", ""));
                m.chatId = cId;
                m.authorId = extractString(fields, "authorId");
                m.authorName = extractString(fields, "authorName");
                m.text = extractString(fields, "text");
                m.createdAt = extractString(fields, "createdAt");
                result.add(m);
            }
        }
        Collections.sort(result, new Comparator<MessageItem>() {
            @Override public int compare(MessageItem o1, MessageItem o2) {
                return o1.createdAt.compareTo(o2.createdAt);
            }
        });
        return result;
    }

    public static boolean sendMessage(Context ctx, String chatId, String text) {
        String myUid = getUid(ctx);
        String authorName = getPrefs(ctx).getString("displayName", "");
        if (authorName.isEmpty()) authorName = getUsername(ctx);
        String msgId = "msg_" + System.currentTimeMillis() + "_"
                + myUid.substring(0, Math.min(4, myUid.length()));
        JSONObject fields = new JSONObject();
        try {
            fields.put("chatId", wrapString(chatId));
            fields.put("authorId", wrapString(myUid));
            fields.put("authorName", wrapString(authorName));
            fields.put("text", wrapString(text));
            fields.put("createdAt", wrapTimestamp(getCurrentIsoTime()));
        } catch (Exception ignored) {}
        return setDocument(ctx, "messages/" + msgId, fields);
    }

    public static List<UserItem> loadUsers(Context ctx) {
        List<UserItem> result = new ArrayList<>();
        JSONArray docs = listCollection(ctx, "users");
        for (int i = 0; i < docs.length(); i++) {
            JSONObject doc = docs.optJSONObject(i);
            if (doc == null) continue;
            JSONObject fields = doc.optJSONObject("fields");
            UserItem u = new UserItem();
            u.uid = extractDocId(doc.optString("name", ""));
            u.username = extractString(fields, "username");
            u.email = extractString(fields, "email");
            u.name = extractString(fields, "name");
            u.status = extractString(fields, "status");
            result.add(u);
        }
        return result;
    }

    public static Map<String, UserItem> loadUsersMap(Context ctx) {
        Map<String, UserItem> map = new HashMap<>();
        for (UserItem u : loadUsers(ctx)) map.put(u.uid, u);
        return map;
    }

    public static String formatDisplayTime(String iso) {
        if (iso == null || iso.length() < 16) return "";
        return iso.substring(5, 10) + " " + iso.substring(11, 16);
    }
}