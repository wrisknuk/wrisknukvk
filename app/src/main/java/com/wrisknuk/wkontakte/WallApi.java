package com.wrisknuk.wkontakte;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class WallApi {
    private static final String FIRESTORE_BASE = "https://firestore.googleapis.com/v1/projects/"
            + PikApi.PROJECT_ID + "/databases/(default)/documents";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    // Публикация записи на СВОЮ стену — как в оригинале: users/{uid}/wall
    public static void createPost(String text, String imageDataUrl) throws Exception {
        if ((text == null || text.trim().isEmpty()) && imageDataUrl == null) {
            throw new Exception("Запись пустая");
        }
        PikApi.ensureToken();
        JSONObject fields = new JSONObject();
        fields.put("authorId", PikApi.strVal(PikApi.myUid));
        fields.put("text", (text == null || text.trim().isEmpty()) ? PikApi.nullVal() : PikApi.strVal(text.trim()));
        fields.put("image", imageDataUrl == null ? PikApi.nullVal() : PikApi.strVal(imageDataUrl));
        fields.put("createdAt", new JSONObject().put("serverValue", "REQUEST_TIME"));
        JSONObject doc = new JSONObject().put("fields", fields);

        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + "/users/" + PikApi.myUid + "/wall")
                .addHeader("Authorization", "Bearer " + PikApi.idToken)
                .post(RequestBody.create(JSON, doc.toString()))
                .build();
        try (Response resp = PikApi.getClient().newCall(req).execute()) {
            if (!resp.isSuccessful()) throw new Exception("Ошибка публикации: " + resp.code());
        }
    }

    // Моя стена: подколлекция users/{uid}/wall
    public static List<WallPost> loadMyWall() throws Exception {
        List<WallPost> posts = runQuery(FIRESTORE_BASE + "/users/" + PikApi.myUid, "wall", false);
        attachAuthors(posts);
        return posts;
    }

    // Рекомендации: collectionGroup по всем подколлекциям "wall" —
    // посты со всех стен перемешаны, отсортированы по дате
    public static List<WallPost> loadRecommendations() throws Exception {
        List<WallPost> posts = runQuery(FIRESTORE_BASE, "wall", true);
        attachAuthors(posts);
        return posts;
    }

    private static List<WallPost> runQuery(String parent, String collectionId, boolean allDescendants) throws Exception {
        JSONObject structured = new JSONObject();
        JSONArray from = new JSONArray();
        JSONObject fromItem = new JSONObject().put("collectionId", collectionId);
        if (allDescendants) fromItem.put("allDescendants", true);
        from.put(fromItem);
        structured.put("from", from);
        JSONArray orderBy = new JSONArray();
        orderBy.put(new JSONObject()
                .put("field", new JSONObject().put("fieldPath", "createdAt"))
                .put("direction", "DESCENDING"));
        structured.put("orderBy", orderBy);
        structured.put("limit", 50);

        JSONObject query = new JSONObject();
        query.put("parent", parent);
        query.put("structuredQuery", structured);

        Request req = new Request.Builder()
                .url(FIRESTORE_BASE + ":runQuery")
                .addHeader("Authorization", "Bearer " + PikApi.idToken)
                .post(RequestBody.create(JSON, query.toString()))
                .build();

        List<WallPost> result = new ArrayList<>();
        try (Response resp = PikApi.getClient().newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return result;
            JSONArray arr = new JSONArray(resp.body().string());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject row = arr.getJSONObject(i);
                if (!row.has("document")) continue;
                JSONObject fields = row.getJSONObject("document").optJSONObject("fields");
                if (fields == null) continue;
                String authorId = fields.has("authorId") ? fields.getJSONObject("authorId").optString("stringValue", "") : "";
                String text = fields.has("text") ? fields.getJSONObject("text").optString("stringValue", "") : "";
                String image = fields.has("image") ? fields.getJSONObject("image").optString("stringValue", "") : "";
                String createdAt = fields.has("createdAt") ? fields.getJSONObject("createdAt").optString("timestampValue", "") : "";
                if (authorId.isEmpty()) continue;
                result.add(new WallPost(authorId, "", "", text, image, createdAt));
            }
        }
        return result;
    }

    // Имена авторов берём из users/{authorId}, как в оригинале
    private static void attachAuthors(List<WallPost> posts) {
        Map<String, String[]> cache = new HashMap<>();
        Set<String> ids = new HashSet<>();
        for (WallPost p : posts) ids.add(p.authorId);
        for (String uid : ids) {
            JSONObject f = PikApi.getDocumentFields("users/" + uid);
            String name = f == null ? "" : PikApi.fieldStr(f, "name");
            String username = f == null ? "" : PikApi.fieldStr(f, "username");
            cache.put(uid, new String[]{name, username});
        }
        for (WallPost p : posts) {
            String[] info = cache.get(p.authorId);
            if (info != null) { p.name = info[0]; p.username = info[1]; }
        }
    }

    // Сжатие фото до 1280px и конвертация в data URL — как compressImage в оригинале
    public static String makeImageDataUrl(Context ctx, Uri uri) throws Exception {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        InputStream in = ctx.getContentResolver().openInputStream(uri);
        BitmapFactory.decodeStream(in, null, opts);
        if (in != null) in.close();

        int sample = 1;
        while (Math.max(opts.outWidth, opts.outHeight) / sample > 1280) sample *= 2;

        opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        in = ctx.getContentResolver().openInputStream(uri);
        Bitmap bmp = BitmapFactory.decodeStream(in, null, opts);
        if (in != null) in.close();
        if (bmp == null) throw new Exception("Не удалось прочитать изображение");

        int w = bmp.getWidth(), h = bmp.getHeight();
        double scale = Math.min(1.0, 1280.0 / Math.max(w, h));
        if (scale < 1.0) bmp = Bitmap.createScaledBitmap(bmp, (int) (w * scale), (int) (h * scale), true);

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, 75, bos);
        return "data:image/jpeg;base64," + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
    }

    // Квадратный кроп заданного размера — для аватаров (как square:true в оригинале)
    public static String makeImageDataUrlSquare(Context ctx, Uri uri, int size) throws Exception {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        InputStream in = ctx.getContentResolver().openInputStream(uri);
        BitmapFactory.decodeStream(in, null, opts);
        if (in != null) in.close();
        int sample = 1;
        while (Math.max(opts.outWidth, opts.outHeight) / sample > size) sample *= 2;
        opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        in = ctx.getContentResolver().openInputStream(uri);
        Bitmap bmp = BitmapFactory.decodeStream(in, null, opts);
        if (in != null) in.close();
        if (bmp == null) throw new Exception("Не удалось прочитать изображение");
        int w = bmp.getWidth(), h = bmp.getHeight();
        int side = Math.min(w, h);
        bmp = Bitmap.createBitmap(bmp, (w - side) / 2, (h - side) / 2, side, side);
        bmp = Bitmap.createScaledBitmap(bmp, size, size, true);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, 80, bos);
        return "data:image/jpeg;base64," + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
    }

    // Декодирование data URL обратно в Bitmap для показа
    public static Bitmap decodeDataUrl(String dataUrl) {
        if (dataUrl == null || !dataUrl.contains(",")) return null;
        try {
            String b64 = dataUrl.substring(dataUrl.indexOf(",") + 1);
            byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        } catch (Exception e) {
            return null;
        }
    }

    public static class WallPost {
        public final String authorId;
        public String name, username;
        public final String text, image, createdAt;
        public WallPost(String authorId, String username, String name, String text, String image, String createdAt) {
            this.authorId = authorId; this.username = username; this.name = name;
            this.text = text; this.image = image; this.createdAt = createdAt;
        }
    }
}