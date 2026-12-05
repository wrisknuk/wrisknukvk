package com.wrisknuk.wkontakte;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.UUID;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class ChannelApi {
    private static final String FIRESTORE_BASE = "https://firestore.googleapis.com/v1/projects/"
            + PikApi.PROJECT_ID + "/databases/(default)/documents";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    public static boolean validHandle(String handle) {
        return handle != null && handle.matches("[a-zA-Z][a-zA-Z0-9_]{2,31}");
    }

    public static boolean handleExists(String handle) throws Exception {
        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + "/usernames/" + handle.toLowerCase())
                .addHeader("Authorization", "Bearer " + PikApi.idToken)
                .get()
                .build();
        try (Response resp = PikApi.getClient().newCall(req).execute()) {
            return resp.isSuccessful();
        }
    }

    // Создание канала атомарно (batchWrite):
    // chats/{id} с type=channel и usernames/{handle} = {uid, type:"channel", chatId}
    public static String createChannel(String name, String handle, String about, String avatarDataUrl) throws Exception {
        if (name == null || name.trim().isEmpty()) throw new Exception("Введите название канала");
        handle = handle.trim().replaceFirst("^@", "").toLowerCase();
        if (!validHandle(handle)) {
            throw new Exception("Юзернейм: 3-32 символа, латиница, цифры и _, начинается с буквы");
        }
        if (handleExists(handle)) throw new Exception("Этот юзернейм уже занят");
        PikApi.ensureToken();

        String chatId = UUID.randomUUID().toString().replace("-", "");

        JSONObject ch = new JSONObject();
        ch.put("type", new JSONObject().put("stringValue", "channel"));
        ch.put("name", new JSONObject().put("stringValue", name.trim()));
        ch.put("handle", new JSONObject().put("stringValue", handle));
        ch.put("about", about == null || about.trim().isEmpty()
                ? new JSONObject().put("nullValue", JSONObject.NULL)
                : new JSONObject().put("stringValue", about.trim()));
        ch.put("avatar", avatarDataUrl == null
                ? new JSONObject().put("nullValue", JSONObject.NULL)
                : new JSONObject().put("stringValue", avatarDataUrl));
        ch.put("ownerId", new JSONObject().put("stringValue", PikApi.myUid));
        JSONArray members = new JSONArray();
        members.put(new JSONObject().put("stringValue", PikApi.myUid));
        ch.put("members", new JSONObject().put("arrayValue", new JSONObject().put("values", members)));
        ch.put("lastMessage", new JSONObject().put("nullValue", JSONObject.NULL));
        ch.put("createdAt", new JSONObject().put("serverValue", "REQUEST_TIME"));
        ch.put("updatedAt", new JSONObject().put("serverValue", "REQUEST_TIME"));

        JSONObject un = new JSONObject();
        un.put("uid", new JSONObject().put("stringValue", PikApi.myUid));
        un.put("type", new JSONObject().put("stringValue", "channel"));
        un.put("chatId", new JSONObject().put("stringValue", chatId));

        String chatPath = "projects/" + PikApi.PROJECT_ID + "/databases/(default)/documents/chats/" + chatId;
        String unPath = "projects/" + PikApi.PROJECT_ID + "/databases/(default)/documents/usernames/" + handle;

        JSONArray writes = new JSONArray();
        writes.put(new JSONObject().put("update",
                new JSONObject().put("name", chatPath).put("fields", ch)));
        writes.put(new JSONObject().put("update",
                new JSONObject().put("name", unPath).put("fields", un)));
        JSONObject body = new JSONObject().put("writes", writes);

        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + ":batchWrite")
                .addHeader("Authorization", "Bearer " + PikApi.idToken)
                .post(RequestBody.create(JSON, body.toString()))
                .build();
        try (Response resp = PikApi.getClient().newCall(req).execute()) {
            if (!resp.isSuccessful()) throw new Exception("Ошибка создания канала: " + resp.code());
            JSONObject out = new JSONObject(resp.body().string());
            JSONArray results = out.optJSONArray("writeResults");
            if (results != null) {
                for (int i = 0; i < results.length(); i++) {
                    if (results.getJSONObject(i).has("error")) {
                        throw new Exception("Не удалось создать канал (возможно, юзернейм занят)");
                    }
                }
            }
        }
        return chatId;
    }
}