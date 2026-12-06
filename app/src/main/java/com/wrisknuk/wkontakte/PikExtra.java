
package com.wrisknuk.wkontakte;

import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class PikExtra {

    public static class UserInfo {
        public final String uid, username, name, status;
        public UserInfo(String uid, String username, String name, String status) {
            this.uid = uid; this.username = username; this.name = name; this.status = status;
        }
    }

    public static class PostInfo {
        public final String author, text;
        public PostInfo(String author, String text) {
            this.author = author; this.text = text;
        }
    }

    public static class ChannelInfo {
        public final String slug, title;
        public ChannelInfo(String slug, String title) {
            this.slug = slug; this.title = title;
        }
    }

    private static String isoNow() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf.format(new Date());
    }

    private static void patch(String path, JSONObject fields) throws Exception {
        Request req = new Request.Builder()
                .url(PikApi.FIRESTORE_BASE + "/" + path)
                .addHeader("Authorization", "Bearer " + PikApi.idToken)
                .patch(RequestBody.create(PikApi.JSON, new JSONObject().put("fields", fields).toString()))
                .build();
        try (Response r = PikApi.getClient().newCall(req).execute()) {
            if (!r.isSuccessful()) throw new Exception("Ошибка записи (" + r.code() + ")");
        }
    }

    // ---------- Профили ----------

    public static List<UserInfo> loadUsers(int limit) throws Exception {
        JSONObject structured = new JSONObject();
        JSONArray from = new JSONArray();
        from.put(new JSONObject().put("collectionId", "users"));
        structured.put("from", from);
        structured.put("limit", limit);
        JSONObject query = new JSONObject().put("structuredQuery", structured);

        Request req = new Request.Builder()
                .url(PikApi.FIRESTORE_BASE + ":runQuery")
                .addHeader("Authorization", "Bearer " + PikApi.idToken)
                .post(RequestBody.create(PikApi.JSON, query.toString()))
                .build();

        List<UserInfo> result = new ArrayList<>();
        try (Response resp = PikApi.getClient().newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null)
                throw new Exception("Не удалось загрузить людей: " + resp.code());
            JSONArray arr = new JSONArray(resp.body().string());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject row = arr.getJSONObject(i);
                if (!row.has("document")) continue;
                JSONObject doc = row.getJSONObject("document");
                String docName = doc.getString("name");
                String uid = docName.substring(docName.lastIndexOf('/') + 1);
                if (uid.equals(PikApi.myUid)) continue;
                JSONObject f = doc.optJSONObject("fields");
                if (f == null) continue;
                String username = PikApi.fieldStr(f, "username");
                String name = PikApi.fieldStr(f, "name");
                String status = PikApi.fieldStr(f, "status");
                if (username.isEmpty()) username = uid;
                result.add(new UserInfo(uid, username, name, status));
            }
        }
        return result;
    }

    public static void updateProfile(String name, String status) throws Exception {
        JSONObject fields = new JSONObject();
        fields.put("name", new JSONObject().put("stringValue", name));
        fields.put("status", new JSONObject().put("stringValue", status));
        patch("users/" + PikApi.myUid, fields);
        PikApi.myName = name;
        PikApi.myStatus = status;
    }

    // ---------- Диалоги (строгая загрузка, без серверной сортировки — как в первой версии) ----------

    public static List<PikApi.ChatItem> loadChatsStrict() throws Exception {
        PikApi.ensureToken();
        JSONObject structured = new JSONObject();
        JSONArray from = new JSONArray();
        from.put(new JSONObject().put("collectionId", "chats"));
        structured.put("from", from);
        JSONObject ff = new JSONObject();
        ff.put("field", new JSONObject().put("fieldPath", "members"));
        ff.put("op", "ARRAY_CONTAINS");
        ff.put("value", PikApi.strVal(PikApi.myUid));
        structured.put("where", new JSONObject().put("fieldFilter", ff));
        structured.put("limit", 50);

        Request req = new Request.Builder()
                .url(PikApi.FIRESTORE_BASE + ":runQuery")
                .addHeader("Authorization", "Bearer " + PikApi.idToken)
                .post(RequestBody.create(PikApi.JSON, new JSONObject().put("structuredQuery", structured).toString()))
                .build();

        List<PikApi.ChatItem> result = new ArrayList<>();
        try (Response r = PikApi.getClient().newCall(req).execute()) {
            if (!r.isSuccessful() || r.body() == null)
                throw new Exception("сервер ответил " + r.code());
            JSONArray arr = new JSONArray(r.body().string());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject row = arr.getJSONObject(i);
                if (!row.has("document")) continue;
                JSONObject f = row.getJSONObject("document").optJSONObject("fields");
                if (f == null) continue;
                String id = row.getJSONObject("document").optString("name", "");
                id = id.substring(id.lastIndexOf('/') + 1);
                String type = PikApi.fieldStr(f, "type");
                if (type.isEmpty()) type = "direct";
                String lastText = PikApi.fieldStr(f, "lastMessage");
                String title;
                if ("channel".equals(type)) {
                    title = PikApi.fieldStr(f, "name");
                    if (title.isEmpty()) title = "Канал";
                } else {
                    String other = "";
                    if (f.has("members")) {
                        JSONArray vals = f.getJSONObject("members").getJSONObject("arrayValue").optJSONArray("values");
                        if (vals != null) {
                            for (int j = 0; j < vals.length(); j++) {
                                String v = vals.getJSONObject(j).optString("stringValue", "");
                                if (!v.equals(PikApi.myUid) && !v.isEmpty()) other = v;
                            }
                        }
                    }
                    if (other.isEmpty()) other = PikApi.myUid;
                    JSONObject uf = PikApi.getDocumentFields("users/" + other);
                    String name = uf == null ? "" : PikApi.fieldStr(uf, "name");
                    String un = uf == null ? "" : PikApi.fieldStr(uf, "username");
                    title = !name.isEmpty() ? name : ("@" + un);
                }
                result.add(new PikApi.ChatItem(id, type, title, lastText));
            }
        }
        return result;
    }

    // ---------- Стена ----------

    public static String wallIdForUser(String uid) { return "u_" + uid; }
    public static String wallIdForChannel(String slug) { return "c_" + slug; }

    public static void postToWall(String wallId, String text) throws Exception {
        PikApi.ensureToken();
        if (text == null || text.trim().isEmpty()) throw new Exception("Введите текст записи");
        String author = (PikApi.myName == null || PikApi.myName.isEmpty()) ? PikApi.myUsername : PikApi.myName;

        JSONObject fields = new JSONObject();
        fields.put("author", PikApi.strVal(author));
        fields.put("text", PikApi.strVal(text.trim()));
        fields.put("createdAt", new JSONObject().put("timestampValue", isoNow()));

        Request req = new Request.Builder()
                .url(PikApi.FIRESTORE_BASE + "/walls/" + wallId + "/posts")
                .addHeader("Authorization", "Bearer " + PikApi.idToken)
                .post(RequestBody.create(PikApi.JSON, new JSONObject().put("fields", fields).toString()))
                .build();
        try (Response r = PikApi.getClient().newCall(req).execute()) {
            if (!r.isSuccessful()) throw new Exception("Не удалось опубликовать: " + r.code());
        }
    }

    public static List<PostInfo> loadWall(String wallId, int limit) throws Exception {
        PikApi.ensureToken();
        JSONObject structured = new JSONObject();
        JSONArray from = new JSONArray();
        from.put(new JSONObject().put("collectionId", "posts"));
        structured.put("from", from);
        JSONArray orderBy = new JSONArray();
        orderBy.put(new JSONObject()
                .put("field", new JSONObject().put("fieldPath", "createdAt"))
                .put("direction", "DESCENDING"));
        structured.put("orderBy", orderBy);
        structured.put("limit", limit);

        Request req = new Request.Builder()
                .url(PikApi.FIRESTORE_BASE + ":runQuery")
                .addHeader("Authorization", "Bearer " + PikApi.idToken)
                .post(RequestBody.create(PikApi.JSON,
                        new JSONObject()
                                .put("parent", PikApi.FIRESTORE_BASE + "/walls/" + wallId)
                                .put("structuredQuery", structured).toString()))
                .build();

        List<PostInfo> result = new ArrayList<>();
        try (Response r = PikApi.getClient().newCall(req).execute()) {
            if (!r.isSuccessful() || r.body() == null)
                throw new Exception("сервер ответил " + r.code());
            JSONArray arr = new JSONArray(r.body().string());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject row = arr.getJSONObject(i);
                if (!row.has("document")) continue;
                JSONObject f = row.getJSONObject("document").optJSONObject("fields");
                if (f == null) continue;
                result.add(new PostInfo(PikApi.fieldStr(f, "author"), PikApi.fieldStr(f, "text")));
            }
        }
        return result;
    }

    // ---------- Каналы ----------

    public static String slugify(String raw) {
        String s = raw.trim().toLowerCase(Locale.US).replace(' ', '_').replace('-', '_');
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_'
                    || (c >= 'а' && c <= 'я') || c == 'ё';
            if (ok) b.append(c);
        }
        String slug = b.toString();
        if (slug.length() > 60) slug = slug.substring(0, 60);
        return slug;
    }

    public static List<ChannelInfo> loadChannels(int limit) throws Exception {
        PikApi.ensureToken();
        JSONObject structured = new JSONObject();
        JSONArray from = new JSONArray();
        from.put(new JSONObject().put("collectionId", "usernames"));
        structured.put("from", from);
        JSONObject ff = new JSONObject();
        ff.put("field", new JSONObject().put("fieldPath", "type"));
        ff.put("op", "EQUAL");
        ff.put("value", PikApi.strVal("channel"));
        structured.put("where", new JSONObject().put("fieldFilter", ff));
        structured.put("limit", limit);

        Request req = new Request.Builder()
                .url(PikApi.FIRESTORE_BASE + ":runQuery")
                .addHeader("Authorization", "Bearer " + PikApi.idToken)
                .post(RequestBody.create(PikApi.JSON, new JSONObject().put("structuredQuery", structured).toString()))
                .build();

        List<ChannelInfo> result = new ArrayList<>();
        try (Response r = PikApi.getClient().newCall(req).execute()) {
            if (!r.isSuccessful() || r.body() == null)
                throw new Exception("Не удалось загрузить каналы: " + r.code());
            JSONArray arr = new JSONArray(r.body().string());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject row = arr.getJSONObject(i);
                if (!row.has("document")) continue;
                JSONObject f = row.getJSONObject("document").optJSONObject("fields");
                if (f == null) continue;
                String full = row.getJSONObject("document").optString("name", "");
                String slug = full.substring(full.lastIndexOf('/') + 1);
                String title = PikApi.fieldStr(f, "title");
                if (title.isEmpty()) {
                    JSONObject ch = PikApi.getDocumentFields("chats/" + slug);
                    if (ch != null) title = PikApi.fieldStr(ch, "name");
                }
                if (title.isEmpty()) title = "@" + slug;
                result.add(new ChannelInfo(slug, title));
            }
        }
        return result;
    }

    public static String createOrOpenChannel(String rawSlug) throws Exception {
        PikApi.ensureToken();
        String slug = slugify(rawSlug);
        if (slug.isEmpty()) throw new Exception("Название канала не подходит");
        JSONObject un = PikApi.getDocumentFields("usernames/" + slug);
        if (un != null) {
            String type = PikApi.fieldStr(un, "type");
            if ("user".equals(type)) throw new Exception("Это имя занято пользователем");
            joinChannel(slug, PikApi.fieldStr(un, "title"));
            return slug;
        }
        String title = rawSlug.trim();

        JSONObject unFields = new JSONObject();
        unFields.put("uid", PikApi.strVal(PikApi.myUid));
        unFields.put("type", PikApi.strVal("channel"));
        unFields.put("title", PikApi.strVal(title));
        patch("usernames/" + slug, unFields);

        JSONObject chFields = new JSONObject();
        chFields.put("type", PikApi.strVal("channel"));
        chFields.put("name", PikApi.strVal(title));
        JSONArray members = new JSONArray();
        members.put(PikApi.strVal(PikApi.myUid));
        chFields.put("members", new JSONObject().put("arrayValue", new JSONObject().put("values", members)));
        chFields.put("lastMessage", PikApi.nullVal());
        chFields.put("createdAt", new JSONObject().put("timestampValue", isoNow()));
        chFields.put("updatedAt", new JSONObject().put("timestampValue", isoNow()));
        patch("chats/" + slug, chFields);
        return slug;
    }

    public static void joinChannel(String slug, String title) throws Exception {
        PikApi.ensureToken();
        JSONObject ch = PikApi.getDocumentFields("chats/" + slug);
        JSONArray vals = new JSONArray();
        boolean already = false;
        if (ch != null && ch.has("members")) {
            JSONArray cur = ch.getJSONObject("members").getJSONObject("arrayValue").optJSONArray("values");
            if (cur != null) {
                for (int i = 0; i < cur.length(); i++) {
                    String v = cur.getJSONObject(i).optString("stringValue", "");
                    if (v.equals(PikApi.myUid)) already = true;
                    if (!v.isEmpty()) vals.put(PikApi.strVal(v));
                }
            }
        }
        if (!already) {
            vals.put(PikApi.strVal(PikApi.myUid));
            JSONObject chFields = new JSONObject();
            chFields.put("members", new JSONObject().put("arrayValue", new JSONObject().put("values", vals)));
            if (ch == null) {
                chFields.put("type", PikApi.strVal("channel"));
                chFields.put("name", PikApi.strVal(title == null || title.isEmpty() ? slug : title));
                chFields.put("lastMessage", PikApi.nullVal());
                chFields.put("createdAt", new JSONObject().put("timestampValue", isoNow()));
            }
            chFields.put("updatedAt", new JSONObject().put("timestampValue", isoNow()));
            patch("chats/" + slug, chFields);
        }
    }
}
