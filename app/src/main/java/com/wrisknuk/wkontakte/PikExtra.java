
package com.wrisknuk.wkontakte;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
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

    // Все люди из базы, кроме меня — для раздела «Люди»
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
            if (!resp.isSuccessful() || resp.body() == null) return result;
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
                String username = f.has("username") ? f.getJSONObject("username").optString("stringValue", "") : "";
                String name = f.has("name") ? f.getJSONObject("name").optString("stringValue", "") : "";
                String status = f.has("status") ? f.getJSONObject("status").optString("stringValue", "") : "";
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
        JSONObject doc = new JSONObject().put("fields", fields);

        Request req = new Request.Builder()
                .url(PikApi.FIRESTORE_BASE + "/users/" + PikApi.myUid)
                .addHeader("Authorization", "Bearer " + PikApi.idToken)
                .patch(RequestBody.create(PikApi.JSON, doc.toString()))
                .build();
        try (Response r = PikApi.getClient().newCall(req).execute()) {
            if (!r.isSuccessful()) throw new Exception("Не удалось сохранить профиль: " + r.code());
        }
        PikApi.myName = name;
        PikApi.myStatus = status;
    }
}
