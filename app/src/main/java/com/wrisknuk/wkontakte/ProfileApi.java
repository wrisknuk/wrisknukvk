package com.wrisknuk.wkontakte;

import org.json.JSONArray;
import org.json.JSONObject;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class ProfileApi {
    private static final String FIRESTORE_BASE = "https://firestore.googleapis.com/v1/projects/"
            + PikApi.PROJECT_ID + "/databases/(default)/documents";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    // Валидация как в оригинале: 3-32 символа, латиница/цифры/_, начинается с буквы
    public static boolean validUsername(String un) {
        return un != null && un.matches("[a-zA-Z][a-zA-Z0-9_]{2,31}");
    }

    private static boolean usernameExists(String un) throws Exception {
        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + "/usernames/" + un)
                .addHeader("Authorization", "Bearer " + PikApi.idToken)
                .get()
                .build();
        try (Response resp = PikApi.getClient().newCall(req).execute()) {
            return resp.isSuccessful();
        }
    }

    // Сохранить имя, аватар и статус: PATCH users/{uid}
    public static void saveProfile(String name, String avatarDataUrl, String status) throws Exception {
        if (name == null || name.trim().isEmpty()) throw new Exception("Введите имя");
        PikApi.ensureToken();

        JSONObject fields = new JSONObject();
        fields.put("name", new JSONObject().put("stringValue", name.trim()));
        fields.put("avatar", avatarDataUrl == null
                ? new JSONObject().put("nullValue", JSONObject.NULL)
                : new JSONObject().put("stringValue", avatarDataUrl));
        if (status != null) {
            fields.put("status", new JSONObject().put("stringValue", status.trim()));
        }
        JSONObject doc = new JSONObject().put("fields", fields);

        StringBuilder url = new StringBuilder(FIRESTORE_BASE + "/users/" + PikApi.myUid);
        url.append("?updateMask.fieldPaths=name&updateMask.fieldPaths=avatar");
        if (status != null) url.append("&updateMask.fieldPaths=status");

        Request req = new Request.Builder()
                .url(url.toString())
                .addHeader("Authorization", "Bearer " + PikApi.idToken)
                .patch(RequestBody.create(JSON, doc.toString()))
                .build();
        try (Response resp = PikApi.getClient().newCall(req).execute()) {
            if (!resp.isSuccessful()) throw new Exception("Ошибка сохранения: " + resp.code());
        }

        PikApi.myName = name.trim();
        if (avatarDataUrl != null) PikApi.myAvatar = avatarDataUrl;
    }

    // Смена юзернейма — атомарный batchWrite: удалить старый usernames/{old},
    // создать usernames/{new} = {uid, type:"user"}, обновить users/{uid}.username
    public static void changeUsername(String newUn) throws Exception {
        newUn = newUn.trim().replaceFirst("^@", "").toLowerCase();
        if (!validUsername(newUn)) {
            throw new Exception("Юзернейм: 3-32 символа, латиница, цифры и _, начинается с буквы");
        }
        if (newUn.equals(PikApi.myUsername)) return;
        if (usernameExists(newUn)) throw new Exception("Этот юзернейм уже занят");

        String base = "projects/" + PikApi.PROJECT_ID + "/databases/(default)/documents";

        JSONObject unFields = new JSONObject();
        unFields.put("uid", new JSONObject().put("stringValue", PikApi.myUid));
        unFields.put("type", new JSONObject().put("stringValue", "user"));

        JSONObject userFields = new JSONObject();
        userFields.put("username", new JSONObject().put("stringValue", newUn));

        JSONArray writes = new JSONArray();
        writes.put(new JSONObject().put("delete",
                new JSONObject().put("name", base + "/usernames/" + PikApi.myUsername)));
        writes.put(new JSONObject().put("update",
                new JSONObject().put("name", base + "/usernames/" + newUn).put("fields", unFields)));
        writes.put(new JSONObject().put("update",
                new JSONObject().put("name", base + "/users/" + PikApi.myUid).put("fields", userFields)));

        JSONObject body = new JSONObject().put("writes", writes);
        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + ":batchWrite")
                .addHeader("Authorization", "Bearer " + PikApi.idToken)
                .post(RequestBody.create(JSON, body.toString()))
                .build();
        try (Response resp = PikApi.getClient().newCall(req).execute()) {
            if (!resp.isSuccessful()) throw new Exception("Ошибка смены юзернейма: " + resp.code());
            JSONObject out = new JSONObject(resp.body().string());
            JSONArray results = out.optJSONArray("writeResults");
            if (results != null) {
                for (int i = 0; i < results.length(); i++) {
                    if (results.getJSONObject(i).has("error")) {
                        throw new Exception("Не удалось сменить юзернейм (возможно, его уже заняли)");
                    }
                }
            }
        }
        PikApi.myUsername = newUn;
    }
}