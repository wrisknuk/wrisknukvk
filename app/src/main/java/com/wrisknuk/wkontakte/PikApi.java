package com.wrisknuk.wkontakte;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class PikApi {

    // ==== Константы из конфига оригинального клиента ====
    private static final String PROJECT_ID = "massage-6bf45";
    private static final String FIREBASE_API_KEY = "AIzaSyAj3vEkxJEAGLlwMSiNDf255vTVHHQ9boE";
    private static final String EMAIL_DOMAIN = "@users.pik.app";
    private static final String FS =
        "https://firestore.googleapis.com/v1/projects/" + PROJECT_ID + "/databases/(default)/documents";

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private final OkHttpClient http = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build();

    // ==== Модели ====
    public static class Login { public String idToken; public String localId; }

    public static class UserProfile {
        public String uid; public String username; public String name; public String avatar;
    }

    public static class ChatItem {
        public String id;
        public List<String> members = new ArrayList<>();
        public String lastText = "";
        public String lastSender = "";
        public long updatedAt;
    }

    public static class MessageItem {
        public String id; public String senderId; public String text; public long createdAt;
    }

    /** Понятная ошибка с текстом от сервера — её показывает окно в MainActivity. */
    public static class ApiError extends Exception {
        public ApiError(String m) { super(m); }
    }

    // ===================== ВХОД =====================

    public Login login(String username, String password) throws Exception {
        JSONObject body = new JSONObject()
                .put("email", username.trim().toLowerCase() + EMAIL_DOMAIN)
                .put("password", password)
                .put("returnSecureToken", true);
        Response r = post("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=" + FIREBASE_API_KEY, body.toString());
        JSONObject j = new JSONObject(r.body().string());
        if (!r.isSuccessful()) throw new ApiError("Вход не удался: " + extractError(j));
        Login l = new Login();
        l.idToken = j.getString("idToken");
        l.localId = j.getString("localId");
        return l;
    }

    // ===================== ПРОФИЛЬ =====================

    public UserProfile loadProfile(String uid, String idToken) throws Exception {
        JSONObject doc = get(FS + "/users/" + uid, idToken);
        JSONObject f = doc.getJSONObject("fields");
        UserProfile p = new UserProfile();
        p.uid = uid;
        p.username = str(f, "username");
        p.name = str(f, "name");
        p.avatar = str(f, "avatar");
        return p;
    }

    /** Поиск пользователя по @юзернейму — возвращает uid или null. */
    public UserProfile findUser(String username, String idToken) throws Exception {
        JSONObject body = query(
                "users",
                filterEq("username", username.trim().toLowerCase()),
                1);
        JSONArray rows = new JSONArray(post(FS + ":runQuery", body.toString()).body().string());
        for (int i = 0; i < rows.length(); i++) {
            if (!rows.getJSONObject(i).has("document")) continue;
            JSONObject doc = rows.getJSONObject(i).getJSONObject("document");
            JSONObject f = doc.getJSONObject("fields");
            UserProfile p = new UserProfile();
            p.uid = doc.getString("name").substring(doc.getString("name").lastIndexOf('/') + 1);
            p.username = str(f, "username");
            p.name = str(f, "name");
            p.avatar = str(f, "avatar");
            return p;
        }
        return null;
    }

    // ===================== ЧАТЫ =====================

    /** Список чатов: коллекция "chats", фильтр members array-contains uid — как в оригинале. */
    public List<ChatItem> loadChats(String uid, String idToken) throws Exception {
        JSONObject body = query(
                "chats",
                filterArrayContains("members", uid),
                100);
        JSONArray rows = new JSONArray(post(FS + ":runQuery", body.toString()).body().string());

        List<ChatItem> out = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            if (!rows.getJSONObject(i).has("document")) continue; // пустая строка ответа — норма
            JSONObject doc = rows.getJSONObject(i).getJSONObject("document");
            String name = doc.getString("name");
            String chatId = name.substring(name.lastIndexOf('/') + 1);
            JSONObject f = doc.getJSONObject("fields");

            ChatItem c = new ChatItem();
            c.id = chatId;
            JSONArray arr = f.getJSONObject("members").getJSONObject("arrayValue").optJSONArray("values");
            if (arr != null) for (int k = 0; k < arr.length(); k++) c.members.add(arr.getJSONObject(k).getString("stringValue"));
            JSONObject lm = f.optJSONObject("lastMessage");
            if (lm != null && lm.has("fields")) {
                JSONObject lf = lm.getJSONObject("fields");
                c.lastText = str(lf, "text");
                c.lastSender = str(lf, "senderId");
            }
            c.updatedAt = lng(f, "updatedAt");
            out.add(c);
        }
        // сортировка по свежести — на клиенте, как в оригинале
        java.util.Collections.sort(out, (a, b) -> Long.compare(b.updatedAt, a.updatedAt));
        return out;
    }

    /** Открыть (или найти) личный чат с пользователем otherUid. */
    public String openChat(String myUid, String otherUid, String idToken) throws Exception {
        JSONObject sq = new JSONObject()
                .put("from", new JSONArray().put(new JSONObject().put("collectionId", "chats")))
                .put("where", new JSONObject().put("compositeFilter", new JSONObject()
                        .put("op", "AND")
                        .put("filters", new JSONArray()
                                .put(wrapFilter(filterArrayContains("members", myUid)))
                                .put(wrapFilter(filterArrayContains("members", otherUid)))))
                )
                .put("limit", 1);
        JSONArray rows = new JSONArray(post(FS + ":runQuery",
                new JSONObject().put("structuredQuery", sq).toString()).body().string());

        for (int i = 0; i < rows.length(); i++) {
            if (rows.getJSONObject(i).has("document")) {
                String n = rows.getJSONObject(i).getJSONObject("document").getString("name");
                return n.substring(n.lastIndexOf('/') + 1);
            }
        }
        // чата нет — создаём
        JSONObject fields = new JSONObject()
                .put("members", new JSONObject().put("arrayValue", new JSONObject().put("values", new JSONArray()
                        .put(new JSONObject().put("stringValue", myUid))
                        .put(new JSONObject().put("stringValue", otherUid)))))
                .put("createdAt", new JSONObject().put("integerValue", System.currentTimeMillis()))
                .put("updatedAt", new JSONObject().put("integerValue", System.currentTimeMillis()));
        JSONObject doc = post(FS + "/chats",
                new JSONObject().put("fields", fields).put("returnPath", true).toString()).body() == null ? null : null;
        Response r = post(FS + "/chats", new JSONObject().put("fields", fields).toString());
        JSONObject j = new JSONObject(r.body().string());
        if (!r.isSuccessful()) throw new ApiError("Не удалось создать чат: " + extractError(j));
        String n = j.getString("name");
        return n.substring(n.lastIndexOf('/') + 1);
    }

    // ===================== СООБЩЕНИЯ =====================

    /** Сообщения чата: вложенная коллекция chats/{chatId}/messages. */
    public List<MessageItem> loadMessages(String chatId, String idToken) throws Exception {
        JSONObject doc = get(FS + "/chats/" + chatId + "/messages?pageSize=100", idToken);
        List<MessageItem> out = new ArrayList<>();
        JSONArray docs = doc.optJSONArray("documents");
        if (docs != null) {
            for (int i = 0; i < docs.length(); i++) {
                JSONObject d = docs.getJSONObject(i);
                String name = d.getString("name");
                JSONObject f = d.getJSONObject("fields");
                MessageItem m = new MessageItem();
                m.id = name.substring(name.lastIndexOf('/') + 1);
                m.senderId = str(f, "senderId");
                m.text = str(f, "text");
                m.createdAt = lng(f, "createdAt");
                out.add(m);
            }
        }
        return out;
    }

    public void sendMessage(String chatId, String myUid, String text, String idToken) throws Exception {
        long now = System.currentTimeMillis();
        JSONObject fields = new JSONObject()
                .put("text", new JSONObject().put("stringValue", text))
                .put("senderId", new JSONObject().put("stringValue", myUid))
                .put("createdAt", new JSONObject().put("integerValue", now));

        Response r = post(FS + "/chats/" + chatId + "/messages",
                new JSONObject().put("fields", fields).toString());
        if (!r.isSuccessful()) throw new ApiError("Сообщение не отправлено: " + extractError(new JSONObject(r.body().string())));

        // обновляем превью чата, как делает оригинал (lastMessage + updatedAt)
        JSONObject patch = new JSONObject().put("fields", new JSONObject()
                .put("lastMessage", new JSONObject().put("mapValue", new JSONObject().put("fields", new JSONObject()
                        .put("text", new JSONObject().put("stringValue", text))
                        .put("senderId", new JSONObject().put("stringValue", myUid)))))
                .put("updatedAt", new JSONObject().put("integerValue", now)));
        Request req = new Request.Builder()
                .url(FS + "/chats/" + chatId + "?updateMask.fieldPaths=lastMessage&updateMask.fieldPaths=updatedAt")
                .header("Authorization", "Bearer " + idToken)
                .patch(RequestBody.create(patch.toString(), JSON))
                .build();
        try (Response rp = http.newCall(req).execute()) {
            if (!rp.isSuccessful()) throw new ApiError("Чат не обновился: " + extractError(new JSONObject(rp.body().string())));
        }
    }

    // ===================== НИЗКОУРОВНЕВОЕ =====================

    private static JSONObject query(String collectionId, JSONObject whereFilter, int limit) throws Exception {
        JSONObject sq = new JSONObject()
                .put("from", new JSONArray().put(new JSONObject().put("collectionId", collectionId)))
                .put("limit", limit);
        if (whereFilter != null) sq.put("where", wrapFilter(whereFilter));
        return new JSONObject().put("structuredQuery", sq);
    }

    private static JSONObject wrapFilter(JSONObject fieldFilter) {
        return new JSONObject().put("fieldFilter", fieldFilter);
    }

    private static JSONObject filterEq(String path, String value) throws Exception {
        return new JSONObject()
                .put("field", new JSONObject().put("fieldPath", path))
                .put("op", "EQUAL")
                .put("value", new JSONObject().put("stringValue", value));
    }

    private static JSONObject filterArrayContains(String path, String value) {
        return new JSONObject()
                .put("field", new JSONObject().put("fieldPath", path))
                .put("op", "ARRAY_CONTAINS")
                .put("value", new JSONObject().put("stringValue", value));
    }

    private Response get(String url, String idToken) throws Exception {
        Request req = new Request.Builder().url(url).header("Authorization", "Bearer " + idToken).get().build();
        Response r = http.newCall(req).execute();
        if (r.body() == null) throw new ApiError("Пустой ответ сервера");
        if (!r.isSuccessful()) throw new ApiError(extractError(new JSONObject(r.body().string())));
        return r;
    }

    private Response post(String url, String json) throws Exception {
        Request req = new Request.Builder().url(url).post(RequestBody.create(json, JSON)).build();
        Response r = http.newCall(req).execute();
        if (r.body() == null) throw new ApiError("Пустой ответ сервера");
        return r;
    }

    private static String str(JSONObject f, String key) {
        if (!f.has(key)) return "";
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
            try { return java.sql.Timestamp.valueOf(v.getString("timestampValue").replace("T", " ").replace("Z", "")).getTime(); }
            catch (Exception e) { return 0; }
        }
        return 0;
    }

    private static String extractError(JSONObject j) {
        try { return j.getJSONObject("error").getString("message"); }
        catch (Exception e) { return "Ошибка сети"; }
    }
}
