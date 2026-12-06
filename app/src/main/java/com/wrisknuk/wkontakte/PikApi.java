package com.wrisknuk.wkontakte;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class PikApi {
    public static final String API_KEY = "AIzaSyAj3vEkxJEAGLlwMSiNDf255vTVHHQ9boE";
    public static final String PROJECT_ID = "massage-6bf45";
    public static final String FIRESTORE_BASE =
            "https://firestore.googleapis.com/v1/projects/" + PROJECT_ID + "/databases/(default)/documents";
    public static final String IDENTITY_BASE =
            "https://identitytoolkit.googleapis.com/v1/accounts:";

    public static String idToken = "";
    public static String refreshToken = "";
    public static String myUid = "";
    public static String myUsername = "";
    public static String myName = "";
    public static String myStatus = "";
    public static String myAvatar = "";

    private static OkHttpClient client;

    public static OkHttpClient getClient() {
        if (client == null) {
            client = new OkHttpClient.Builder()
                    .connectTimeout(60, TimeUnit.SECONDS)
                    .readTimeout(60, TimeUnit.SECONDS)
                    .writeTimeout(40, TimeUnit.SECONDS)
                    .build();
        }
        return client;
    }

    public static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    // ---------- Auth ----------

    public static void login(String email, String password) throws Exception {
        JSONObject body = new JSONObject()
                .put("email", email)
                .put("password", password)
                .put("returnSecureToken", true);
        JSONObject out = postIdentity("signInWithPassword", body);
        applyAuth(out);
        loadMe();
    }

    public static void register(String email, String password, String name, String username) throws Exception {
        if (email == null || !email.contains("@")) throw new Exception("Неверный формат логина");
        if (password == null || password.length() < 6) throw new Exception("Пароль слишком короткий: минимум 6 символов");
        JSONObject body = new JSONObject()
                .put("email", email)
                .put("password", password)
                .put("returnSecureToken", true);
        try {
            JSONObject out = postIdentity("signUp", body);
            applyAuth(out);
        } catch (Exception e) {
            String m = e.getMessage() == null ? "" : e.getMessage();
            if (m.contains("уже существует")) {
                // аккаунт уже создан прошлой попыткой — входим под тем же паролем и дозаписываем профиль
                signInOnly(email, password);
            } else {
                throw e;
            }
        }

        JSONObject userFields = new JSONObject();
        userFields.put("username", strVal(username));
        userFields.put("name", strVal(name));
        userFields.put("avatar", nullVal());
        userFields.put("status", strVal(""));
        userFields.put("createdAt", tsVal());
        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + "/users/" + myUid)
                .addHeader("Authorization", "Bearer " + idToken)
                .patch(RequestBody.create(JSON, new JSONObject().put("fields", userFields).toString()))
                .build();
        try (Response r = getClient().newCall(req).execute()) {
            if (!r.isSuccessful()) throw new Exception("Не удалось создать профиль: " + r.code());
        }

        JSONObject existingUn = getDocumentFields("usernames/" + username);
        if (existingUn != null) {
            String owner = fieldStr(existingUn, "uid");
            if (!owner.isEmpty() && !owner.equals(myUid)) throw new Exception("Юзернейм занят другим аккаунтом");
        }
        JSONObject unFields = new JSONObject();
        unFields.put("uid", strVal(myUid));
        unFields.put("type", strVal("user"));
        req = new Request.Builder()
                .url(FIRESTORE_BASE + "/usernames/" + username)
                .addHeader("Authorization", "Bearer " + idToken)
                .patch(RequestBody.create(JSON, new JSONObject().put("fields", unFields).toString()))
                .build();
        try (Response r = getClient().newCall(req).execute()) {
            if (!r.isSuccessful()) throw new Exception("Юзернейм уже занят или недоступен (" + r.code() + ")");
        }

        myUsername = username;
        myName = name;
    }

    private static JSONObject postIdentity(String op, JSONObject body) throws Exception {
        Request req = new Request.Builder()
                .url(IDENTITY_BASE + op + "?key=" + API_KEY)
                .post(RequestBody.create(JSON, body.toString()))
                .build();
        try (Response r = getClient().newCall(req).execute()) {
            String s = r.body() == null ? "" : r.body().string();
            if (!r.isSuccessful()) {
                String msg = "Ошибка авторизации (" + r.code() + ")";
                try { msg = new JSONObject(s).getJSONObject("error").getString("message"); } catch (Exception ignored) {}
                throw new Exception(human(msg));
            }
            return new JSONObject(s);
        }
    }

    private static void applyAuth(JSONObject out) {
        idToken = out.optString("idToken", "");
        refreshToken = out.optString("refreshToken", "");
        myUid = out.optString("localId", "");
    }

    public static boolean refreshIdToken() {
        try {
            Request req = new Request.Builder()
                    .url("https://securetoken.googleapis.com/v1/token?key=" + API_KEY)
                    .post(RequestBody.create(MediaType.parse("application/json"),
                            new JSONObject().put("grant_type", "refresh_token")
                                    .put("refresh_token", refreshToken).toString()))
                    .build();
            try (Response r = getClient().newCall(req).execute()) {
                if (!r.isSuccessful()) return false;
                JSONObject o = new JSONObject(r.body().string());
                idToken = o.optString("id_token", idToken);
                refreshToken = o.optString("refresh_token", refreshToken);
                return true;
            }
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- Профиль ----------


    // Метка времени в формате Firestore (serverValue тут не работает — отсюда была ошибка 400)
    public static JSONObject tsVal() throws JSONException {
        return new JSONObject().put("timestampValue", isoNow());
    }

    // Как в веб-клиенте: у зарегистрированных через веб аккаунтов настоящий email лежит в usernames
    public static String getUsernameEmail(String username) {
        try {
            JSONObject f = getDocumentFields("usernames/" + username);
            if (f == null) return null;
            String email = fieldStr(f, "email");
            return email.isEmpty() ? null : email;
        } catch (Exception e) {
            return null;
        }
    }

    private static String human(String msg) {
        if (msg == null) return "Ошибка авторизации";
        if (msg.contains("EMAIL_NOT_FOUND") || msg.contains("INVALID_LOGIN_CREDENTIALS"))
            return "Аккаунт не найден или пароль неверный. Если аккаунта ещё нет — создайте его ниже";
        if (msg.contains("INVALID_PASSWORD")) return "Неверный пароль";
        if (msg.contains("EMAIL_EXISTS")) return "Аккаунт уже существует — попробуйте войти";
        if (msg.contains("INVALID_EMAIL") || msg.contains("EMAIL_INVALID")) return "Неверный формат логина";
        if (msg.contains("WEAK_PASSWORD")) return "Пароль слишком короткий: минимум 6 символов";
        if (msg.contains("TOO_MANY_ATTEMPTS")) return "Слишком много попыток, подождите 30-60 минут";
        if (msg.contains("OPERATION_NOT_ALLOWED")) return "Вход по паролю отключён в настройках проекта";
        return msg;
    }

    // Вход без загрузки профиля (для дозаписи после прерванной регистрации)
    private static void signInOnly(String email, String password) throws Exception {
        JSONObject body = new JSONObject()
                .put("email", email)
                .put("password", password)
                .put("returnSecureToken", true);
        applyAuth(postIdentity("signInWithPassword", body));
    }

    public static void loadMe() throws Exception {
        JSONObject f = getDocumentFields("users/" + myUid);
        if (f == null) throw new Exception("Профиль не найден");
        myUsername = fieldStr(f, "username");
        myName = fieldStr(f, "name");
        myStatus = fieldStr(f, "status");
        myAvatar = fieldStr(f, "avatar");
    }

    public static String fieldStr(JSONObject f, String key) {
        try {
            return f.has(key) ? f.getJSONObject(key).optString("stringValue", "") : "";
        } catch (JSONException e) {
            return "";
        }
    }

    public static JSONObject getDocumentFields(String path) {
        try {
            Request.Builder rb = new Request.Builder().url(FIRESTORE_BASE + "/" + path);
            if (idToken != null && !idToken.isEmpty()) rb.addHeader("Authorization", "Bearer " + idToken);
            Request req = rb.get().build();
            try (Response r = getClient().newCall(req).execute()) {
                if (!r.isSuccessful() || r.body() == null) return null;
                return new JSONObject(r.body().string()).optJSONObject("fields");
            }
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- Диалоги ----------

    public static class ChatItem {
        public final String id, type, title, lastText;
        public ChatItem(String id, String type, String title, String lastText) {
            this.id = id; this.type = type; this.title = title; this.lastText = lastText;
        }
    }

    public static List<ChatItem> loadChats() throws Exception {
        ensureToken();

        JSONObject structured = new JSONObject();
        JSONArray from = new JSONArray();
        from.put(new JSONObject().put("collectionId", "chats"));
        structured.put("from", from);
        JSONArray orderBy = new JSONArray();
        orderBy.put(new JSONObject()
                .put("field", new JSONObject().put("fieldPath", "updatedAt"))
                .put("direction", "DESCENDING"));
        structured.put("orderBy", orderBy);
        JSONObject ff = new JSONObject();
        ff.put("field", new JSONObject().put("fieldPath", "members"));
        ff.put("op", "ARRAY_CONTAINS");
        ff.put("value", strVal(myUid));
        structured.put("where", new JSONObject().put("fieldFilter", ff));
        structured.put("limit", 50);

        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + ":runQuery")
                .addHeader("Authorization", "Bearer " + idToken)
                .post(RequestBody.create(JSON, new JSONObject().put("structuredQuery", structured).toString()))
                .build();

        List<ChatItem> result = new ArrayList<>();
        try (Response r = getClient().newCall(req).execute()) {
            if (!r.isSuccessful() || r.body() == null) return result;
            JSONArray arr = new JSONArray(r.body().string());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject row = arr.getJSONObject(i);
                if (!row.has("document")) continue;
                JSONObject fields = row.getJSONObject("document").optJSONObject("fields");
                if (fields == null) continue;
                String id = row.getJSONObject("document").optString("name", "");
                id = id.substring(id.lastIndexOf('/') + 1);
                String type = fields.has("type") ? fields.getJSONObject("type").optString("stringValue", "direct") : "direct";
                String title, lastText = "";
                if (type.equals("channel")) {
                    title = fields.has("name") ? fields.getJSONObject("name").optString("stringValue", "Канал") : "Канал";
                } else {
                    String other = "";
                    if (fields.has("members")) {
                        JSONArray vals = fields.getJSONObject("members").getJSONObject("arrayValue").optJSONArray("values");
                        if (vals != null) {
                            for (int j = 0; j < vals.length(); j++) {
                                String v = vals.getJSONObject(j).optString("stringValue", "");
                                if (!v.equals(myUid) && !v.isEmpty()) other = v;
                            }
                        }
                    }
                    if (other.isEmpty()) other = myUid;
                    JSONObject uf = getDocumentFields("users/" + other);
                    String name = uf == null ? "" : fieldStr(uf, "name");
                    String un = uf == null ? "" : fieldStr(uf, "username");
                    title = !name.isEmpty() ? name : ("@" + un);
                }
                if (fields.has("lastMessage") && fields.getJSONObject("lastMessage").has("stringValue")) {
                    lastText = fields.getJSONObject("lastMessage").optString("stringValue", "");
                }
                result.add(new ChatItem(id, type, title, lastText));
            }
        }
        return result;
    }

    public static String startDirectChatByUsername(String handleRaw) throws Exception {
        ensureToken();
        String handle = handleRaw.trim().replaceFirst("^@", "").toLowerCase();
        if (handle.isEmpty()) throw new Exception("Введите юзернейм");

        JSONObject s = getDocumentFields("usernames/" + handle);
        if (s == null) throw new Exception("Пользователь не найден");
        String type = s.has("type") ? s.getJSONObject("type").optString("stringValue", "") : "";
        if (!type.equals("user")) throw new Exception("Это юзернейм канала, а не пользователя");
        String uid = s.has("uid") ? s.getJSONObject("uid").optString("stringValue", "") : "";
        if (uid.isEmpty()) throw new Exception("Пользователь не найден");
        if (uid.equals(myUid)) throw new Exception("Это ваш собственный профиль");

        List<String> pair = new ArrayList<>();
        pair.add(myUid); pair.add(uid);
        Collections.sort(pair);
        String chatId = pair.get(0) + "_" + pair.get(1);

        JSONObject existing = getDocumentFields("chats/" + chatId);
        if (existing == null) {
            JSONObject fields = new JSONObject();
            fields.put("type", strVal("direct"));
            JSONArray members = new JSONArray();
            members.put(strVal(myUid)).put(strVal(uid));
            fields.put("members", new JSONObject().put("arrayValue", new JSONObject().put("values", members)));
            fields.put("lastMessage", nullVal());
            fields.put("createdAt", tsVal());
            fields.put("updatedAt", tsVal());
            Request req = new Request.Builder()
                    .url(FIRESTORE_BASE + "/chats/" + chatId)
                    .addHeader("Authorization", "Bearer " + idToken)
                    .patch(RequestBody.create(JSON, new JSONObject().put("fields", fields).toString()))
                    .build();
            try (Response r = getClient().newCall(req).execute()) {
                if (!r.isSuccessful()) throw new Exception("Не удалось создать диалог: " + r.code());
            }
        }
        return chatId;
    }

    // ---------- Сообщения ----------

    public static void sendMessage(String chatId, String text) throws Exception {
        ensureToken();
        if (text == null || text.trim().isEmpty()) return;

        JSONObject fields = new JSONObject();
        fields.put("sender", strVal(myUid));
        fields.put("text", strVal(text.trim()));
        fields.put("createdAt", tsVal());
        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + "/chats/" + chatId + "/messages")
                .addHeader("Authorization", "Bearer " + idToken)
                .post(RequestBody.create(JSON, new JSONObject().put("fields", fields).toString()))
                .build();
        try (Response r = getClient().newCall(req).execute()) {
            if (!r.isSuccessful()) throw new Exception("Не удалось отправить: " + r.code());
        }

        JSONObject upd = new JSONObject();
        upd.put("fields", new JSONObject()
                .put("lastMessage", strVal(text.trim()))
                .put("updatedAt", tsVal()));
        req = new Request.Builder()
                .url(FIRESTORE_BASE + "/chats/" + chatId
                        + "?updateMask.fieldPaths=lastMessage&updateMask.fieldPaths=updatedAt")
                .addHeader("Authorization", "Bearer " + idToken)
                .patch(RequestBody.create(JSON, upd.toString()))
                .build();
        try (Response r = getClient().newCall(req).execute()) {
            // обновление шапки диалога — не критично, если не прошло
        }
    }

    public static class Msg {
        public final String sender, text, createdAt;
        public Msg(String sender, String text, String createdAt) {
            this.sender = sender; this.text = text; this.createdAt = createdAt;
        }
    }

    // Берём ПОСЛЕДНИЕ 60 сообщений (DESCENDING), потом разворачиваем:
    // в итоге в списке старые сверху, новые внизу — конец переписки виден сразу
    public static List<Msg> loadMessages(String chatId) throws Exception {
        ensureToken();
        JSONObject structured = new JSONObject();
        JSONArray from = new JSONArray();
        from.put(new JSONObject().put("collectionId", "messages"));
        structured.put("from", from);
        JSONArray orderBy = new JSONArray();
        orderBy.put(new JSONObject()
                .put("field", new JSONObject().put("fieldPath", "createdAt"))
                .put("direction", "DESCENDING"));
        structured.put("orderBy", orderBy);
        structured.put("limit", 60);

        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + ":runQuery")
                .addHeader("Authorization", "Bearer " + idToken)
                .post(RequestBody.create(JSON,
                        new JSONObject()
                                .put("parent", FIRESTORE_BASE + "/chats/" + chatId)
                                .put("structuredQuery", structured).toString()))
                .build();

        List<Msg> result = new ArrayList<>();
        try (Response r = getClient().newCall(req).execute()) {
            if (!r.isSuccessful() || r.body() == null) return result;
            JSONArray arr = new JSONArray(r.body().string());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject row = arr.getJSONObject(i);
                if (!row.has("document")) continue;
                JSONObject f = row.getJSONObject("document").optJSONObject("fields");
                if (f == null) continue;
                String sender = f.has("sender") ? f.getJSONObject("sender").optString("stringValue", "") : "";
                String text = f.has("text") ? f.getJSONObject("text").optString("stringValue", "") : "";
                String t = f.has("createdAt") ? f.getJSONObject("createdAt").optString("timestampValue", "") : "";
                result.add(new Msg(sender, text, t));
            }
        }
        Collections.reverse(result);
        return result;
    }

    public static void ensureToken() {
        if (idToken.isEmpty() && !refreshToken.isEmpty()) refreshIdToken();
    }

    // ---------- Утилиты ----------

    public static JSONObject strVal(String s) {
        try {
            return new JSONObject().put("stringValue", s == null ? "" : s);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    public static JSONObject nullVal() {
        try {
            return new JSONObject().put("nullValue", JSONObject.NULL);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    public static String isoNow() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf.format(new Date());
    }

    public static String formatTime(String iso) {
        if (iso == null || iso.isEmpty()) return "только что";
        try {
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            in.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date d = in.parse(iso.substring(0, 19));
            SimpleDateFormat out = new SimpleDateFormat("d MMMM yyyy, HH:mm", new Locale("ru"));
            return out.format(d);
        } catch (Exception e) {
            return "";
        }
    }
}
