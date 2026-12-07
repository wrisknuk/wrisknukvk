package com.wrisknuk.wkontakte;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Base64;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class PikApi {

    private static final String DB = "https://wkontakt-default-rtdb.firebaseio.com";
    private static final String FIREBASE_API_KEY = "AIzaSyAdMfOvatve4ZhWV4ty3fnWI5IeWjB83CQ";
    private static final String EMAIL_DOMAIN = "@wkontakt.app";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    // ==== Сессия ====
    public static String idToken = "";
    public static String myUid = "";
    public static String myName = "";
    public static String myUsername = "";
    public static String myStatus = "";
    public static String myAvatar = "";

    public static class ApiError extends Exception {
        public ApiError(String m) { super(m); }
    }

    public static class ChatItem {
        public String id = "";
        public String title = "";
        public String avatar = "";
        public String lastText = "";
        public String lastSender = "";
        public long updatedAt = 0;
        public List<String> members = new ArrayList<>();
    }

    public static class MsgItem {
        public String id = "";
        public String senderId = "";
        public String senderName = "";
        public String avatar = "";
        public String text = "";
        public String image = "";
        public long createdAt = 0;
        public boolean mine = false;
        public boolean isMine() { return mine; }
    }

    public static class PostItem {
        public String id = "";
        public String authorId = "";
        public String author = "";
        public String authorName = "";
        public String authorTitle = "";
        public String authorAvatar = "";
        public String text = "";
        public String image = "";
        public long createdAt = 0;
        public long time = 0;
        public boolean isChannel = false;
        public String targetChatId = "";
        public String targetChannelId = "";
        public String channelId = "";
        public String channelName = "";
    }

    public static class ChannelItem {
        public String id = "";
        public String name = "";
        public String about = "";
        public String handle = "";
        public String avatar = "";
        public String adminId = "";
        public String adminName = "";
        public long createdAt = 0;
        public boolean mine = false;
        public boolean subscribed = false;
        public int subscribers = 0;
    }

    public static class UserInfoItem {
        public String uid = "";
        public String name = "";
        public String username = "";
        public String status = "";
        public String avatar = "";
    }

    private static final OkHttpClient http = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
    .build();

    private static final Map<String, String> userNames = new HashMap<>();
    private static final Map<String, String> userAvatars = new HashMap<>();
    private static final Map<String, String> channelNames = new HashMap<>();

    // ===================== ВХОД / РЕГИСТРАЦИЯ =====================

    public static void login(String username, String password) throws Exception {
        JSONObject body = new JSONObject()
                .put("email", username.trim().toLowerCase() + EMAIL_DOMAIN)
                .put("password", password)
                .put("returnSecureToken", true);
        JSONObject j = postAuth("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=" + FIREBASE_API_KEY, body);
        idToken = j.getString("idToken");
        myUid = j.getString("localId");
        loadMyProfile();
    }

    public static void register(String username, String name, String password) throws Exception {
        username = username.trim().toLowerCase();
        JSONObject body = new JSONObject()
                .put("email", username + EMAIL_DOMAIN)
                .put("password", password)
                .put("returnSecureToken", true);
        JSONObject j = postAuth("https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=" + FIREBASE_API_KEY, body);
        idToken = j.getString("idToken");
        myUid = j.getString("localId");
        myName = name;
        myUsername = username;
        myStatus = "";
        myAvatar = "";
        writeJson("PUT", "/users/" + myUid, new JSONObject()
                .put("username", myUsername)
                .put("name", myName)
                .put("status", "")
                .put("avatar", ""));
        writeJson("PATCH", "/usernames", new JSONObject().put(myUsername, myUid));
    }

    private static void loadMyProfile() throws Exception {
        try {
            JSONObject f = jsonGet("/users/" + myUid);
            myName = f.optString("name", "");
            myUsername = f.optString("username", "");
            myStatus = f.optString("status", "");
            myAvatar = f.optString("avatar", "");
        } catch (Exception e) {
            myName = ""; myUsername = ""; myStatus = ""; myAvatar = "";
        }
    }

    public static void logout() {
        idToken = ""; myUid = ""; myName = ""; myUsername = ""; myStatus = ""; myAvatar = "";
        userNames.clear();
        userAvatars.clear();
        channelNames.clear();
    }

    // ===================== ПРОФИЛЬ =====================

    public static void updateProfile(String name, String newUsername) throws Exception {
        String n = (name == null) ? "" : name.trim();
        if (n.isEmpty()) throw new ApiError("Имя не может быть пустым");
        if (n.length() > 64) throw new ApiError("Имя слишком длинное");
        String un = (newUsername == null) ? "" : newUsername.trim().toLowerCase().replaceFirst("^@", "");
        boolean usernameChanged = !un.equals(myUsername);
        if (usernameChanged) {
            if (!un.matches("^[a-z][a-z0-9_]{2,31}$"))
                throw new ApiError("Юзернейм: латиница/цифры/_, от 3 до 32 символов, должен начинаться с буквы");
            if (!httpGet(DB + "/usernames/" + un + ".json?auth=" + idToken).equals("null"))
                throw new ApiError("Юзернейм @" + un + " уже занят");
            if (!httpGet(DB + "/channelHandles/" + un + ".json?auth=" + idToken).equals("null"))
                throw new ApiError("Юзернейм @" + un + " уже занят каналом");
        }
        if (!n.equals(myName) || usernameChanged) {
            writeJson("PATCH", "/users/" + myUid, new JSONObject().put("name", n).put("username", un));
        }
        if (usernameChanged) {
            // сначала занимаем новый, потом освобождаем старый
            writeRaw("PUT", "/usernames/" + un, "\"" + myUid + "\"");
            if (!myUsername.isEmpty()) httpDelete("/usernames/" + myUsername);
            myUsername = un;
        }
        myName = n;
        userNames.put(myUid, myName);
    }

    public static void updateStatus(String st) throws Exception {
        myStatus = st == null ? "" : st;
        writeJson("PATCH", "/users/" + myUid, new JSONObject().put("status", myStatus));
    }

    public static void updateAvatar(String b64) throws Exception {
        myAvatar = b64 == null ? "" : b64;
        writeJson("PATCH", "/users/" + myUid, new JSONObject().put("avatar", myAvatar));
        userAvatars.put(myUid, myAvatar);
    }

    public static UserInfoItem loadUserInfo(String uid) throws Exception {
        JSONObject f = jsonGet("/users/" + uid);
        UserInfoItem u = new UserInfoItem();
        u.uid = uid;
        u.name = f.optString("name", "");
        u.username = f.optString("username", "");
        u.status = f.optString("status", "");
        u.avatar = f.optString("avatar", "");
        userNames.put(uid, u.name.isEmpty() ? "@" + u.username : u.name);
        userAvatars.put(uid, u.avatar);
        return u;
    }

    // ===================== ЧАТЫ =====================

    public static List<ChatItem> loadChats() throws Exception {
        JSONObject myChats = jsonGet("/userChats/" + myUid);
        List<ChatItem> out = new ArrayList<>();
        Iterator<String> it = myChats.keys();
        while (it.hasNext()) {
            String chatId = it.next();
            JSONObject f;
            try { f = jsonGet("/chats/" + chatId); } catch (Exception e) { continue; } // мёртвая запись — пропускаем
            if (f.length() == 0) continue;
            ChatItem c = new ChatItem();
            c.id = chatId;
            JSONObject members = f.optJSONObject("members");
            if (members != null) {
                Iterator<String> m = members.keys();
                while (m.hasNext()) c.members.add(m.next());
            }
            JSONObject lm = f.optJSONObject("lastMessage");
            if (lm != null) {
                c.lastText = lm.optString("text", "");
                c.lastSender = lm.optString("senderId", "");
            }
            c.updatedAt = f.optLong("updatedAt");
            out.add(c);
        }
        for (ChatItem c : out) {
            if (c.members.size() >= 2) {
                String other = c.members.get(0).equals(myUid) ? c.members.get(1) : c.members.get(0);
                c.title = cachedName(other);
                c.avatar = cachedUserAvatar(other);
            } else {
                c.title = "Чат";
            }
        }
        Collections.sort(out, (a, b) -> Long.compare(b.updatedAt, a.updatedAt));
        return out;
    }

    private static String cachedName(String uid) {
        if (userNames.containsKey(uid)) return userNames.get(uid);
        try {
            JSONObject f = jsonGet("/users/" + uid);
            String n = f.optString("name", "");
            if (n.isEmpty()) n = "@" + f.optString("username", "");
            userNames.put(uid, n);
            return n;
        } catch (Exception e) {
            return "…";
        }
    }

    private static String cachedUserAvatar(String uid) {
        if (userAvatars.containsKey(uid)) return userAvatars.get(uid);
        try {
            JSONObject f = jsonGet("/users/" + uid);
            String a = f.optString("avatar", "");
            userAvatars.put(uid, a);
            return a;
        } catch (Exception e) {
            return "";
        }
    }

    private static String cachedChannelName(String channelId) {
        if (channelNames.containsKey(channelId)) return channelNames.get(channelId);
        try {
            JSONObject f = jsonGet("/channels/" + channelId);
            String n = f.optString("name", "");
            if (n.isEmpty()) return "";
            channelNames.put(channelId, n);
            return n;
        } catch (Exception e) {
            return "";
        }
    }

    public static String startDirectChatByUsername(String username) throws Exception {
        username = username.trim().toLowerCase();
        String s = httpGet(DB + "/usernames/" + username + ".json?auth=" + idToken);
        if (s.isEmpty() || s.equals("null")) throw new ApiError("Пользователь @" + username + " не найден");
        String otherUid = s.replace("\"", "");

        // детерминированный id: одинаковый у обоих, кто бы чат ни начал.
        // Никакого чтения несуществующего чата — база запрещает читать путь
        // без members. Сначала PATCH с members, всё остальное потом.
        String a = myUid.compareTo(otherUid) < 0 ? myUid : otherUid;
        String b = myUid.compareTo(otherUid) < 0 ? otherUid : myUid;
        String chatId = "dm_" + a + "_" + b;
        long now = System.currentTimeMillis();

        writeJson("PATCH", "/chats/" + chatId, new JSONObject()
                .newDataHint… 
