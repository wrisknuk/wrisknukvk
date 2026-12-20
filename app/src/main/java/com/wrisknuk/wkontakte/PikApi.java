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
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class PikApi {

    // ==== FIRESTORE REST ====
    private static final String FS = "https://firestore.googleapis.com/v1/projects/wkontakt-55a00/databases/(default)/documents";
    private static final String FIREBASE_API_KEY = "AIzaSyC5zl8Q_Io7n8ZS5naBEKV5gJWK2QJvtR0";
    private static final String EMAIL_DOMAIN = "@wkontakt.app";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    // Firestore не принимает документ больше 1 МБ, поэтому вложения свыше ~600 КБ base64
    // уходят чанками в коллекцию files
    public static final int CHUNK_THRESHOLD = 600000;

    // история чата грузится страницей: 50 сообщений — компромисс между полнотой и памятью
    private static final int MSG_PAGE = 50;

    // Списки грузятся лёгкими: тяжёлые поля (images/voice/video/circle) остаются в Firestore
    // и подгружаются отдельно через loadMessageFull/loadPostFull, когда элемент виден.
    private static final String[] MSG_LIGHT_FIELDS = {
            "text", "senderId", "senderName", "senderAvatar", "createdAt", "edited",
            "replyToId", "replyToText", "replyToName", "thumb", "circleThumb", "sticker",
            "pollQuestion", "pollOptions", "kind"
    };
    private static final String[] POST_LIGHT_FIELDS = {
            "text", "authorId", "authorName", "authorAvatar", "channelId", "channelName",
            "createdAt", "thumb", "audioName", "videoName", "videoThumb",
            "pollQuestion", "pollOptions", "kind"
    };

    private static final ExecutorService pool = Executors.newFixedThreadPool(6);
    public static final long STORY_TTL_MS = 24L * 60 * 60 * 1000;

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

    // ==== Модели ====
    public static class ChatItem {
        public String id = ""; public String title = ""; public String avatar = "";
        public String lastText = ""; public String lastSender = ""; public long updatedAt = 0;
        public int unread = 0;
        public List<String> members = new ArrayList<>();
    }
    public static class MsgItem {
        public String id = ""; public String senderId = ""; public String senderName = ""; public String avatar = "";
        public String text = ""; public String image = ""; public String thumb = "";
        public List<String> images = new ArrayList<>();
        public String voice = ""; public String audio = ""; public String audioName = "";
        public String video = ""; public String videoName = ""; public String videoThumb = "";
        public String circle = ""; public String circleThumb = "";
        public String sticker = "";
        public String pollQuestion = ""; public List<String> pollOptions = new ArrayList<>();
        public Map<Integer, Integer> pollCounts = new HashMap<>(); public int myPollVote = -1;
        public String replyToId = ""; public String replyToText = ""; public String replyToName = "";
        public boolean edited = false; public long createdAt = 0; public boolean mine = false;
        // элемент пришёл в «лёгком» виде: тяжёлые поля надо дозагрузить через loadMessageFull
        public boolean needsFull = false; public boolean fullLoaded = false;
        public boolean isMine() { return mine; }
    }
    public static class PostItem {
        public String id = ""; public String authorId = ""; public String author = "";
        public String authorName = ""; public String authorTitle = ""; public String authorAvatar = "";
        public String text = ""; public String image = ""; public String thumb = "";
        public List<String> images = new ArrayList<>();
        public String voice = ""; public String audio = ""; public String audioName = "";
        public String video = ""; public String videoName = ""; public String videoThumb = "";
        public String pollQuestion = ""; public List<String> pollOptions = new ArrayList<>();
        public Map<Integer, Integer> pollCounts = new HashMap<>(); public int myPollVote = -1;
        public Map<String, Integer> reactionCounts = new HashMap<>(); public String myReaction = "";
        public long createdAt = 0; public long time = 0;
        public boolean isChannel = false; public String targetChatId = "";
        public String channelId = ""; public String channelName = "";
        public boolean needsFull = false; public boolean fullLoaded = false;
    }
    public static class ChannelItem {
        public String id = ""; public String name = ""; public String about = ""; public String handle = "";
        public String avatar = ""; public String adminId = ""; public String adminName = "";
        public long createdAt = 0; public boolean mine = false; public boolean subscribed = false; public int subscribers = 0;
    }
    public static class UserInfoItem {
        public String uid = ""; public String name = ""; public String username = ""; public String status = ""; public String avatar = "";
    }
    public static class ReactionInfo {
        public Map<String, Integer> counts = new HashMap<>(); public String mine = "";
    }
    public static class StoryItem {
        public String id = ""; public String authorId = ""; public String authorName = "";
        public String type = "photo"; public long createdAt = 0;
    }
    public static class StickerPackItem {
        public String id = ""; public String name = "";
        public List<String> stickers = new ArrayList<>();
        public boolean isPublic = false; public String ownerUid = ""; public String ownerName = "";
    }

    private static final OkHttpClient http = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .build();

    private static final Map<String, String> userNames = new HashMap<>();
    private static final Map<String, String> userAvatars = new HashMap<>();
    private static final Map<String, String> channelNames = new HashMap<>();
    private static final Map<String, String> channelAvatars = new HashMap<>();

    public static String nameOf(String uid) { return cachedName(uid); }
    public static String avatarOf(String uid) { return cachedUserAvatar(uid); }

    /** Фоновый запуск без циклов жизни потоков в активити. */
    public static void background(Runnable r) { pool.submit(r); }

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
        if (!username.matches("^[a-z][a-z0-9_]{2,31}$"))
            throw new ApiError("Юзернейм: латиница/цифры/_, от 3 до 32 символов, начинается с буквы");
        if (password == null || password.length() < 6)
            throw new ApiError("Пароль слишком короткий (минимум 6 символов)");
        JSONObject body = new JSONObject()
                .put("email", username + EMAIL_DOMAIN)
                .put("password", password)
                .put("returnSecureToken", true);
        JSONObject j;
        try {
            j = postAuth("https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=" + FIREBASE_API_KEY, body);
        } catch (ApiError e) {
            String m = e.getMessage() == null ? "" : e.getMessage();
            if (m.contains("уже занят")) {
                // учётка осталась с прошлой попытки, когда правила Firestore были закрыты.
                // Входим по тому же паролю: если пароль совпал — это тот же человек,
                // дозаписываем профиль; если нет — ник правда занят другим.
                j = postAuth("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=" + FIREBASE_API_KEY, body);
            } else {
                throw e;
            }
        }
        idToken = j.getString("idToken");
        myUid = j.getString("localId");
        myName = name;
        myUsername = username;
        myStatus = "";
        myAvatar = "";
        fsSet("users/" + myUid, new JSONObject()
                .put("username", myUsername).put("name", myName)
                .put("status", "").put("avatar", ""));
        fsSet("usernames/" + myUsername, new JSONObject().put("uid", myUid));
    }

    private static void loadMyProfile() throws Exception {
        try {
            JSONObject f = fsGet("users/" + myUid);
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
        userNames.clear(); userAvatars.clear(); channelNames.clear(); channelAvatars.clear();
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
                throw new ApiError("Юзернейм: латиница/цифры/_, от 3 до 32 символов, начинается с буквы");
            JSONObject taken = fsGet("usernames/" + un);
            if (taken.length() > 0) throw new ApiError("Юзернейм @" + un + " уже занят");
            JSONObject chTaken = fsGet("channelHandles/" + un);
            if (chTaken.length() > 0) throw new ApiError("Юзернейм @" + un + " уже занят каналом");
        }

        // почту в Auth меняем первой: если шаг упадёт, Firestore не тронут,
        // и старый ник останется рабочим
        if (usernameChanged) changeAuthEmail(un);

        JSONObject upd = new JSONObject().put("name", n);
        if (usernameChanged) upd.put("username", un);
        fsSet("users/" + myUid, upd);
        if (usernameChanged) {
            fsSet("usernames/" + un, new JSONObject().put("uid", myUid));
            if (!myUsername.isEmpty()) fsDelete("usernames/" + myUsername);
            myUsername = un;
        }
        myName = n;
        userNames.put(myUid, myName);
    }

    // логин идёт по username@wkontakt.app, значит при смене юзернейма
    // надо менять и почту в Auth — иначе вход останется только по старому
    private static void changeAuthEmail(String newUsername) throws Exception {
        JSONObject body = new JSONObject()
                .put("idToken", idToken)
                .put("email", newUsername + EMAIL_DOMAIN)
                .put("returnSecureToken", true);
        JSONObject j = postAuth("https://identitytoolkit.googleapis.com/v1/accounts:update?key=" + FIREBASE_API_KEY, body);
        String fresh = j.optString("idToken", "");
        if (!fresh.isEmpty()) idToken = fresh;
    }

    public static void updateStatus(String st) throws Exception {
        myStatus = st == null ? "" : st;
        fsSet("users/" + myUid, new JSONObject().put("status", myStatus));
    }

    public static void updateAvatar(String b64) throws Exception {
        myAvatar = b64 == null ? "" : b64;
        fsSet("users/" + myUid, new JSONObject().put("avatar", myAvatar));
        userAvatars.put(myUid, myAvatar);
    }

    public static UserInfoItem loadUserInfo(String uid) throws Exception {
        JSONObject f = fsGet("users/" + uid);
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
        List<Object[]> docs = fsList("userChats/" + myUid + "/chats");
        List<ChatItem> out = new ArrayList<>();
        for (Object[] d : docs) {
            String chatId = (String) d[0];
            JSONObject e = (JSONObject) d[1];
            ChatItem c = new ChatItem();
            c.id = chatId;
            c.updatedAt = e.optLong("updatedAt");
            c.lastText = e.optString("lastText", "");
            c.unread = e.optInt("unread", 0);
            String other = e.optString("otherUid", "");
            if (!other.isEmpty()) {
                String nm = e.optString("otherName", "");
                if (!nm.isEmpty()) userNames.put(other, nm);
                String av = e.optString("otherAvatar", "");
                if (!av.isEmpty()) userAvatars.put(other, av);
                c.title = cachedName(other);
                c.avatar = cachedUserAvatar(other);
                c.members.add(myUid);
                c.members.add(other);
                out.add(c);
            } else {
                try {
                    JSONObject f = fsGet("chats/" + chatId);
                    JSONObject members = f.optJSONObject("members");
                    if (members != null) {
                        java.util.Iterator<String> m = members.keys();
                        while (m.hasNext()) c.members.add(m.next());
                    }
                    JSONObject lm = f.optJSONObject("lastMessage");
                    if (lm != null) {
                        c.lastText = lm.optString("text", "");
                        c.lastSender = lm.optString("senderId", "");
                    }
                    c.updatedAt = f.optLong("updatedAt", c.updatedAt);
                    String t = f.optString("title", "");
                    c.title = t.isEmpty() ? "Чат" : t;
                    c.avatar = f.optString("avatar", "");
                    if (c.members.size() < 2) c.title = t.isEmpty() ? "Чат" : t;
                    out.add(c);
                } catch (Exception ignored) {}
            }
        }
        Collections.sort(out, (a, b) -> Long.compare(b.updatedAt, a.updatedAt));
        return out;
    }

    private static String cachedName(String uid) {
        if (userNames.containsKey(uid)) return userNames.get(uid);
        try {
            JSONObject f = fsGet("users/" + uid);
            String n = f.optString("name", "");
            if (n.isEmpty()) n = "@" + f.optString("username", "");
            userNames.put(uid, n);
            return n;
        } catch (Exception e) { return "…"; }
    }

    private static String cachedUserAvatar(String uid) {
        if (userAvatars.containsKey(uid)) return userAvatars.get(uid);
        try {
            JSONObject f = fsGet("users/" + uid);
            String a = f.optString("avatar", "");
            userAvatars.put(uid, a);
            return a;
        } catch (Exception e) { return ""; }
    }

    private static String cachedChannelName(String channelId) {
        if (channelNames.containsKey(channelId)) return channelNames.get(channelId);
        try {
            JSONObject f = fsGet("channels/" + channelId);
            String n = f.optString("name", "");
            if (n.isEmpty()) return "";
            channelNames.put(channelId, n);
            return n;
        } catch (Exception e) { return ""; }
    }

    private static String cachedChannelAvatar(String channelId) {
        if (channelAvatars.containsKey(channelId)) return channelAvatars.get(channelId);
        try {
            JSONObject f = fsGet("channels/" + channelId);
            String a = f.optString("avatar", "");
            channelAvatars.put(channelId, a);
            return a;
        } catch (Exception e) { return ""; }
    }

    public static String startDirectChatByUsername(String username) throws Exception {
        username = username.trim().toLowerCase();
        JSONObject uDoc = fsGet("usernames/" + username);
        String otherUid = uDoc.optString("uid", "");
        if (otherUid.isEmpty()) throw new ApiError("Пользователь @" + username + " не найден");

        String a = myUid.compareTo(otherUid) < 0 ? myUid : otherUid;
        String b = myUid.compareTo(otherUid) < 0 ? otherUid : myUid;
        String chatId = "dm_" + a + "_" + b;
        long now = System.currentTimeMillis();

        fsSet("chats/" + chatId, new JSONObject()
                .put("members", new JSONObject().put(myUid, true).put(otherUid, true))
                .put("updatedAt", now));

        List<Object[]> myChats = fsList("userChats/" + myUid + "/chats");
        List<String> dupIds = new ArrayList<>();
        for (Object[] d : myChats) {
            String oldId = (String) d[0];
            if (oldId.equals(chatId)) continue;
            if (oldId.startsWith("dm_") && oldId.substring(3).contains(otherUid)) dupIds.add(oldId);
        }
        for (String dupId : dupIds) {
            try { fsDelete("userChats/" + myUid + "/chats/" + dupId); } catch (Exception ignored) {}
            try { fsDelete("userChats/" + otherUid + "/chats/" + dupId); } catch (Exception ignored) {}
            try { fsDelete("chats/" + dupId); } catch (Exception ignored) {}
        }

        fsSet("userChats/" + myUid + "/chats/" + chatId, new JSONObject()
                .put("otherUid", otherUid).put("otherName", cachedName(otherUid))
                .put("otherAvatar", cachedUserAvatar(otherUid)).put("lastText", "").put("updatedAt", now));
        fsSet("userChats/" + otherUid + "/chats/" + chatId, new JSONObject()
                .put("otherUid", myUid).put("otherName", myName)
                .put("otherAvatar", myAvatar).put("lastText", "").put("updatedAt", now));
        return chatId;
    }

    // ===================== ГРУППЫ И ПРОЧТЕНИЕ =====================

    // лимит кружка: запись в ChatActivity должна останавливать MediaRecorder по этому таймеру
    public static final long CIRCLE_MAX_MS = 30000L;

    public static String createGroup(String title, List<String> usernames) throws Exception {
        if (title == null || title.trim().isEmpty()) throw new ApiError("Введите название группы");
        if (usernames == null) usernames = new ArrayList<>();
        JSONObject members = new JSONObject().put(myUid, true);
        for (String raw : usernames) {
            String un = raw == null ? "" : raw.trim().toLowerCase().replaceFirst("^@", "");
            if (un.isEmpty() || un.equals(myUsername)) continue;
            String uid = fsGet("usernames/" + un).optString("uid", "");
            if (uid.isEmpty()) throw new ApiError("Пользователь @" + un + " не найден");
            members.put(uid, true);
        }
        if (members.length() < 2) throw new ApiError("Добавьте хотя бы одного участника");
        long now = System.currentTimeMillis();
        String chatId = "gr_" + now;
        fsSet("chats/" + chatId, new JSONObject()
                .put("type", "group").put("title", title.trim()).put("adminId", myUid)
                .put("members", members).put("createdAt", now).put("updatedAt", now));
        java.util.Iterator<String> it = members.keys();
        while (it.hasNext()) {
            String uid = it.next();
            fsSet("userChats/" + uid + "/chats/" + chatId, new JSONObject()
                    .put("isGroup", true).put("otherUid", "").put("title", title.trim())
                    .put("lastText", "").put("updatedAt", now).put("unread", 0));
        }
        return chatId;
    }

    public static void leaveGroup(String chatId) throws Exception {
        JSONObject f = fsGet("chats/" + chatId);
        JSONObject members = f.optJSONObject("members");
        if (members == null || !members.has(myUid)) throw new ApiError("Вы не участник этой группы");
        members.remove(myUid);
        if (members.length() == 0) {
            fsDelete("chats/" + chatId);
        } else {
            fsSet("chats/" + chatId, new JSONObject().put("members", members));
        }
        fsDelete("userChats/" + myUid + "/chats/" + chatId);
    }

    public static class ChatMeta {
        public String title = ""; public String avatar = ""; public String adminId = "";
        public List<String> members = new ArrayList<>();
    }

    public static ChatMeta loadChatMeta(String chatId) throws Exception {
        JSONObject f = fsGet("chats/" + chatId);
        ChatMeta m = new ChatMeta();
        m.title = f.optString("title", "");
        m.avatar = f.optString("avatar", "");
        m.adminId = f.optString("adminId", "");
        JSONObject members = f.optJSONObject("members");
        if (members != null) {
            java.util.Iterator<String> it = members.keys();
            while (it.hasNext()) m.members.add(it.next());
        }
        return m;
    }

    /** Открыл чат: отметил всё прочитанным и погасил бейдж. */
    public static void markMyRead(String chatId) throws Exception {
        markChatRead(chatId, myUid, System.currentTimeMillis());
        try {
            fsSet("userChats/" + myUid + "/chats/" + chatId, new JSONObject().put("unread", 0));
        } catch (Exception ignored) {}
    }

    /**
     * До какого момента все собеседники прочитали чат: 0 — кто-то ещё не читал.
     * Для галочек: createdAt сообщения <= peerReadTs — рисуем ✓✓.
     */
    public static long peerReadTs(String chatId) throws Exception {
        if (chatId.startsWith("dm_")) {
            String o = otherUidOf(chatId);
            return o.isEmpty() ? 0 : chatReadAt(chatId, o);
        }
        JSONObject f = fsGet("chats/" + chatId);
        JSONObject members = f.optJSONObject("members");
        if (members == null) return 0;
        long min = Long.MAX_VALUE;
        java.util.Iterator<String> it = members.keys();
        while (it.hasNext()) {
            String uid = it.next();
            if (uid.equals(myUid)) continue;
            long r = f.optLong("read_" + uid, 0);
            if (r <= 0) return 0;
            if (r < min) min = r;
        }
        return min == Long.MAX_VALUE ? 0 : min;
    }

    // ===================== СООБЩЕНИЯ =====================

    private static List<String> parseImages(JSONObject f) {
        List<String> out = new ArrayList<>();
        String one = f.optString("image", "");
        if (!one.isEmpty()) out.add(one);
        JSONArray arr = f.optJSONArray("images");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "");
                if (!s.isEmpty() && !out.contains(s)) out.add(s);
            }
        }
        return out;
    }

    private static List<String> parsePollOptions(JSONObject f) {
        List<String> out = new ArrayList<>();
        JSONArray arr = f.optJSONArray("pollOptions");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "");
                if (!s.isEmpty()) out.add(s);
            }
        }
        return out;
    }

    private static MsgItem parseMsg(String id, JSONObject f) { return parseMsg(id, f, false); }

    private static MsgItem parseMsg(String id, JSONObject f, boolean light) {
        MsgItem m = new MsgItem();
        m.id = id;
        m.senderId = f.optString("senderId", "");
        m.senderName = f.optString("senderName", "");
        if (m.senderName.isEmpty()) m.senderName = cachedName(m.senderId);
        m.avatar = f.optString("senderAvatar", "");
        if (m.avatar.isEmpty()) m.avatar = cachedUserAvatar(m.senderId);
        m.text = f.optString("text", "");
        m.images = parseImages(f);
        m.image = m.images.isEmpty() ? "" : m.images.get(0);
        m.thumb = f.optString("thumb", "");
        m.voice = f.optString("voice", "");
        m.audio = f.optString("audio", "");
        m.audioName = f.optString("audioName", "");
        m.video = f.optString("video", "");
        m.videoName = f.optString("videoName", "");
        m.videoThumb = f.optString("videoThumb", "");
        m.circle = f.optString("circle", "");
        m.circleThumb = f.optString("circleThumb", "");
        m.sticker = f.optString("sticker", "");
        m.pollQuestion = f.optString("pollQuestion", "");
        m.pollOptions = parsePollOptions(f);
        m.replyToId = f.optString("replyToId", "");
        m.replyToText = f.optString("replyToText", "");
        m.replyToName = f.optString("replyToName", "");
        m.edited = f.optBoolean("edited", false);
        m.createdAt = f.optLong("createdAt");
        m.mine = m.senderId.equals(myUid);
        if (light) {
            // в лёгком виде тяжёлых полей нет; если нечего показать — помечаем для ленивой догрузки
            boolean visible = !m.text.isEmpty() || !m.thumb.isEmpty() || !m.circleThumb.isEmpty()
                    || !m.sticker.isEmpty() || !m.pollQuestion.isEmpty() || !m.replyToId.isEmpty();
            if (!visible) m.needsFull = true;
        }
        return m;
    }

    public static List<MsgItem> loadMessages(String chatId) throws Exception {
        List<Object[]> docs = fsQueryOrdered("chats/" + chatId, "messages", "createdAt", true, MSG_PAGE, MSG_LIGHT_FIELDS);
        Collections.reverse(docs);
        List<MsgItem> out = new ArrayList<>();
        for (Object[] d : docs) out.add(parseMsg((String) d[0], (JSONObject) d[1], true));
        return out;
    }

    /** Полная версия сообщения: тяжёлые поля (фото, голосовое, видео, кружок). */
    public static MsgItem loadMessageFull(String chatId, String msgId) throws Exception {
        JSONObject f = fsGet("chats/" + chatId + "/messages/" + msgId);
        if (f.length() == 0) throw new ApiError("Сообщение не найдено");
        return parseMsg(msgId, f, false);
    }

    public static long chatUpdatedAt(String chatId) throws Exception {
        JSONObject f = fsGet("chats/" + chatId);
        return f.optLong("updatedAt");
    }

    public static List<String> loadMessageIds(String chatId) throws Exception {
        List<Object[]> docs = fsList("chats/" + chatId + "/messages");
        List<String> out = new ArrayList<>();
        for (Object[] d : docs) out.add((String) d[0]);
        return out;
    }

    public static List<MsgItem> loadNewMessages(String chatId, String afterKey) throws Exception {
        long after = 0;
        try { after = Long.parseLong(afterKey == null ? "" : afterKey.trim()); } catch (Exception ignored) {}
        if (after <= 0) return loadMessages(chatId);
        try {
            JSONObject where = new JSONObject().put("fieldFilter", new JSONObject()
                    .put("field", new JSONObject().put("fieldPath", "createdAt"))
                    .put("op", "GREATER_THAN")
                    .put("value", toFs(after)));
            List<Object[]> docs = fsQuery("chats/" + chatId, "messages", where, "createdAt", "ASCENDING", MSG_PAGE, MSG_LIGHT_FIELDS);
            List<MsgItem> out = new ArrayList<>();
            for (Object[] d : docs) out.add(parseMsg((String) d[0], (JSONObject) d[1], true));
            return out;
        } catch (Exception e) {
            return loadMessages(chatId);
        }
    }

    private static String otherUidOf(String chatId) {
        if (chatId == null || !chatId.startsWith("dm_")) return "";
        String rest = chatId.substring(3);
        int i = rest.indexOf('_');
        if (i <= 0) return "";
        String a = rest.substring(0, i), b = rest.substring(i + 1);
        return a.equals(myUid) ? b : (b.equals(myUid) ? a : "");
    }

    // ===================== ПРОЧИТАНО =====================
    // Метки хранятся в документе чата как поля read_<uid> = время последнего
    // прочитанного сообщения. fsSet с updateMask дописывает только это поле,
    // не трогая lastMessage/updatedAt/members.

    /** Отмечает, что uid прочитал все сообщения чата до момента at включительно. */
    public static void markChatRead(String chatId, String uid, long at) throws Exception {
        fsSet("chats/" + chatId, new JSONObject().put("read_" + uid, at));
    }

    /** Метка прочтения uid в чате: 0 — метки ещё нет. */
    public static long chatReadAt(String chatId, String uid) throws Exception {
        JSONObject f = fsGet("chats/" + chatId);
        return f.optLong("read_" + uid, 0);
    }

    /**
     * Число непрочитанных сообщений в чате для uid (устаревшее: грузит страницу сообщений).
     * В списках чатов используй поле unread из ChatItem — оно уже считается при отправке.
     */
    public static int unreadCount(String chatId, String uid) throws Exception {
        long myRead = chatReadAt(chatId, uid);
        if (myRead <= 0) return 0;
        int n = 0;
        List<MsgItem> page = loadMessages(chatId);
        for (MsgItem m : page) {
            if (m.createdAt > myRead && m.senderId != null && !m.senderId.equals(uid)) n++;
        }
        return n;
    }

    public static void sendMessage(String chatId, String text, String image) throws Exception {
        List<String> imgs = new ArrayList<>();
        if (image != null && !image.isEmpty()) imgs.add(image);
        sendMessage(chatId, text, imgs, null, null, null);
    }

    public static String sendMessage(String chatId, String text, List<String> images, String voice, String audio, String audioName) throws Exception {
        return sendMessage(chatId, text, images, voice, audio, audioName, null, null, "", "", "", "");
    }

    public static String sendMessage(String chatId, String text, List<String> images, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions) throws Exception {
        return sendMessage(chatId, text, images, voice, audio, audioName, pollQuestion, pollOptions, "", "", "", "");
    }

    public static String sendMessage(String chatId, String text, List<String> images, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions, String replyToId, String replyToText, String replyToName) throws Exception {
        return sendMessage(chatId, text, images, voice, audio, audioName, pollQuestion, pollOptions, replyToId, replyToText, replyToName, "");
    }

    public static String sendMessage(String chatId, String text, List<String> images, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions, String replyToId, String replyToText, String replyToName, String thumb) throws Exception {
        return sendMessage(chatId, text, images, voice, audio, audioName, pollQuestion, pollOptions, replyToId, replyToText, replyToName, thumb, null, null, null, "");
    }

    public static String sendMessage(String chatId, String text, List<String> images, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions, String replyToId, String replyToText, String replyToName, String thumb, String video, String videoName, String videoThumb) throws Exception {
        return sendMessage(chatId, text, images, voice, audio, audioName, pollQuestion, pollOptions, replyToId, replyToText, replyToName, thumb, video, videoName, videoThumb, "", "", "");
    }

    public static String sendMessage(String chatId, String text, List<String> images, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions, String replyToId, String replyToText, String replyToName, String thumb, String video, String videoName, String videoThumb, String sticker) throws Exception {
        return sendMessage(chatId, text, images, voice, audio, audioName, pollQuestion, pollOptions, replyToId, replyToText, replyToName, thumb, video, videoName, videoThumb, sticker, "", "");
    }

    // полная отправка: текст/фото/голос/аудио/опрос/ответ/видео/стикер/кружок
    // группы: рассылка lastText всем участникам с именем отправителя и +1 в unread
    public static String sendMessage(String chatId, String text, List<String> images, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions, String replyToId, String replyToText, String replyToName, String thumb, String video, String videoName, String videoThumb, String sticker, String circle, String circleThumb) throws Exception {
        if (text == null) text = "";
        boolean hasVoice = voice != null && !voice.isEmpty();
        boolean hasAudio = audio != null && !audio.isEmpty();
        boolean hasVideo = video != null && !video.isEmpty();
        boolean hasCircle = circle != null && !circle.isEmpty();
        boolean hasSticker = sticker != null && !sticker.isEmpty();
        boolean hasPoll = pollQuestion != null && !pollQuestion.isEmpty()
                && pollOptions != null && pollOptions.size() >= 2;
        boolean hasReply = replyToId != null && !replyToId.isEmpty();
        JSONArray imgsArr = new JSONArray();
        String firstImg = "";
        if (images != null) {
            for (String s : images) {
                if (s == null || s.isEmpty()) continue;
                imgsArr.put(s);
                if (firstImg.isEmpty()) firstImg = s;
            }
        }
        long now = System.currentTimeMillis();
        JSONObject fields = new JSONObject()
                .put("text", text).put("senderId", myUid)
                .put("senderName", myName).put("senderAvatar", myAvatar).put("createdAt", now);
        if (imgsArr.length() > 0) fields.put("images", imgsArr).put("image", firstImg);
        if (thumb != null && !thumb.isEmpty() && imgsArr.length() > 0) fields.put("thumb", thumb);
        if (hasVoice) fields.put("voice", voice);
        if (hasAudio) fields.put("audio", audio).put("audioName", audioName == null ? "" : audioName);
        if (hasVideo) {
            fields.put("video", video).put("videoName", videoName == null ? "" : videoName);
            if (videoThumb != null && !videoThumb.isEmpty()) fields.put("videoThumb", videoThumb);
        }
        if (hasCircle) {
            fields.put("circle", circle);
            if (circleThumb != null && !circleThumb.isEmpty()) fields.put("circleThumb", circleThumb);
        }
        if (hasSticker) fields.put("sticker", sticker);
        if (hasPoll) {
            JSONArray po = new JSONArray();
            for (String s : pollOptions) po.put(s);
            fields.put("pollQuestion", pollQuestion).put("pollOptions", po);
        }
        if (hasReply) {
            String rt = replyToText == null ? "" : replyToText;
            if (rt.length() > 120) rt = rt.substring(0, 120) + "…";
            fields.put("replyToId", replyToId).put("replyToText", rt)
                  .put("replyToName", replyToName == null ? "" : replyToName);
        }
        // kind: компактная пометка типов вложений — по ней лёгкая загрузка понимает,
        // что сообщение надо догрузить целиком
        StringBuilder kind = new StringBuilder();
        if (imgsArr.length() > 0) kind.append("img,");
        if (hasVoice) kind.append("voice,");
        if (hasAudio) kind.append("audio,");
        if (hasVideo) kind.append("video,");
        if (hasCircle) kind.append("circle,");
        if (hasSticker) kind.append("sticker,");
        if (hasPoll) kind.append("poll,");
        if (kind.length() > 0) fields.put("kind", kind.substring(0, kind.length() - 1));

        String previewTmp = text;
        if (previewTmp.isEmpty() && hasSticker) previewTmp = "Стикер";
        if (previewTmp.isEmpty() && hasPoll) previewTmp = "📊 " + pollQuestion;
        if (previewTmp.isEmpty() && hasCircle) previewTmp = "Кружок";
        if (previewTmp.isEmpty() && hasVoice) previewTmp = "Голосовое сообщение";
        if (previewTmp.isEmpty() && hasVideo) previewTmp = "Видео";
        if (previewTmp.isEmpty() && hasAudio) previewTmp = "Аудио: " + (audioName == null || audioName.isEmpty() ? "файл" : audioName);
        if (previewTmp.isEmpty() && imgsArr.length() > 1) previewTmp = "Фото (" + imgsArr.length() + ")";
        if (previewTmp.isEmpty() && imgsArr.length() == 1) previewTmp = "Фото";

        final String dmOther = chatId.startsWith("dm_") ? otherUidOf(chatId) : "";
        final boolean isGroup = dmOther.isEmpty();
        List<String> targets = new ArrayList<>();
        if (isGroup) {
            JSONObject f = fsGet("chats/" + chatId);
            JSONObject members = f.optJSONObject("members");
            if (members != null) {
                java.util.Iterator<String> it = members.keys();
                while (it.hasNext()) {
                    String uid = it.next();
                    if (!targets.contains(uid)) targets.add(uid);
                }
            }
        } else if (!dmOther.isEmpty()) {
            targets.add(dmOther);
        }

        final String preview = previewTmp;
        final String senderPrefix = isGroup && myName != null && !myName.isEmpty() ? myName + ": " : "";
        final JSONObject myEntry = new JSONObject()
                .put("lastText", preview).put("updatedAt", now).put("unread", 0);
        if (!isGroup) {
            myEntry.put("otherUid", dmOther)
                   .put("otherName", cachedName(dmOther))
                   .put("otherAvatar", cachedUserAvatar(dmOther));
        }
        final JSONObject chatUpdate = new JSONObject()
                .put("lastMessage", new JSONObject().put("text", preview).put("senderId", myUid))
                .put("updatedAt", now);

        final JSONObject[] resp = new JSONObject[1];
        final List<Exception> errs = java.util.Collections.synchronizedList(new ArrayList<Exception>());

        Thread t1 = new Thread(() -> {
            try { resp[0] = fsPost("chats/" + chatId + "/messages", fields); } catch (Exception e) { errs.add(e); }
        });
        Thread t2 = new Thread(() -> {
            try { fsSet("chats/" + chatId, chatUpdate); } catch (Exception e) { errs.add(e); }
        });
        Thread t3 = new Thread(() -> {
            try { fsSet("userChats/" + myUid + "/chats/" + chatId, myEntry); } catch (Exception e) { errs.add(e); }
        });
        t1.start(); t2.start(); t3.start();

        List<java.util.concurrent.Future<?>> futs = new ArrayList<>();
        for (final String uid : targets) {
            futs.add(pool.submit(() -> {
                try {
                    int unread = 0;
                    try {
                        unread = (int) fsGet("userChats/" + uid + "/chats/" + chatId).optLong("unread", 0);
                    } catch (Exception ignored) {}
                    JSONObject entry = new JSONObject()
                            .put("otherUid", isGroup ? "" : myUid)
                            .put("lastText", senderPrefix + preview)
                            .put("updatedAt", now)
                            .put("unread", unread + 1);
                    if (!isGroup) {
                        entry.put("otherName", myName).put("otherAvatar", myAvatar);
                    }
                    fsSet("userChats/" + uid + "/chats/" + chatId, entry);
                } catch (Exception e) { errs.add(e); }
            }));
        }
        try { t1.join(); } catch (InterruptedException ignored) {}
        try { t2.join(); } catch (InterruptedException ignored) {}
        try { t3.join(); } catch (InterruptedException ignored) {}
        for (java.util.concurrent.Future<?> f : futs) {
            try { f.get(); } catch (Exception ignored) {}
        }
        if (!errs.isEmpty()) throw errs.get(0);
        return resp[0] == null ? "" : resp[0].optString("id", "");
    }

    public static void deleteMessage(String chatId, String msgId) throws Exception {
        fsDelete("chats/" + chatId + "/messages/" + msgId);
        try { fsDelete("pollVotes/" + pollDocId(chatId, msgId)); } catch (Exception ignored) {}
        try { fsDelete("reactions/" + reactDocId(chatId, msgId)); } catch (Exception ignored) {}
    }

    public static void editMessage(String chatId, String msgId, String newText) throws Exception {
        fsSet("chats/" + chatId + "/messages/" + msgId,
                new JSONObject().put("text", newText == null ? "" : newText).put("edited", true));
    }

    // ===================== ИСТОРИИ =====================

    public static void publishStory(String type, String media, String thumb) throws Exception {
        if (media == null || media.isEmpty()) throw new ApiError("Пустая история");
        if (!"photo".equals(type) && !"video".equals(type)) type = "photo";
        JSONObject m = new JSONObject().put("media", media);
        if (thumb != null && !thumb.isEmpty()) m.put("thumb", thumb);
        JSONObject resp = fsPost("storyMedia", m);
        String id = resp.optString("id", "");
        if (id.isEmpty()) throw new ApiError("Не удалось сохранить историю");
        fsSet("stories/" + id, new JSONObject()
                .put("authorId", myUid).put("authorName", myName)
                .put("type", type).put("createdAt", System.currentTimeMillis()));
    }

    public static List<StoryItem> loadStoryIndex() throws Exception {
        List<Object[]> docs = fsQueryOrdered("", "stories", "createdAt", true, 50);
        long now = System.currentTimeMillis();
        List<StoryItem> out = new ArrayList<>();
        List<String> expired = new ArrayList<>();
        for (Object[] d : docs) {
            String id = (String) d[0];
            JSONObject f = (JSONObject) d[1];
            long created = f.optLong("createdAt");
            if (created > 0 && now - created > STORY_TTL_MS) { expired.add(id); continue; }
            StoryItem s = new StoryItem();
            s.id = id;
            s.authorId = f.optString("authorId", "");
            s.authorName = f.optString("authorName", "");
            s.type = f.optString("type", "photo");
            s.createdAt = created;
            out.add(s);
        }
        for (String id : expired) {
            try { fsDelete("stories/" + id); } catch (Exception ignored) {}
            try { fsDelete("storyMedia/" + id); } catch (Exception ignored) {}
        }
        return out;
    }

    public static String[] loadStoryMedia(String storyId) throws Exception {
        JSONObject f = fsGet("storyMedia/" + storyId);
        return new String[]{ f.optString("media", ""), f.optString("thumb", "") };
    }

    // ===================== ОПРОСЫ =====================
    // Документ pollVotes/{scopeId}__{msgId}: {scopeId, msgId, votes: {uid: вариант}}

    private static String pollDocId(String scopeId, String msgId) { return scopeId + "__" + msgId; }
    private static String reactDocId(String scopeId, String msgId) { return scopeId + "__" + msgId; }

    public static Map<String, Map<Integer, Integer>> loadAllPollVotes(String scopeId) throws Exception {
        JSONObject where = new JSONObject().put("fieldFilter", new JSONObject()
                .put("field", new JSONObject().put("fieldPath", "scopeId"))
                .put("op", "EQUAL").put("value", toFs(scopeId)));
        List<Object[]> docs = fsQuery("", "pollVotes", where, null, null, 500);
        Map<String, Map<Integer, Integer>> out = new HashMap<>();
        for (Object[] d : docs) {
            JSONObject f = (JSONObject) d[1];
            String msgId = f.optString("msgId", "");
            if (msgId.isEmpty()) {
                String did = (String) d[0];
                if (did.startsWith(scopeId + "__")) msgId = did.substring(scopeId.length() + 2);
            }
            if (msgId.isEmpty()) continue;
            JSONObject votes = f.optJSONObject("votes");
            Map<Integer, Integer> counts = new HashMap<>();
            if (votes != null) {
                java.util.Iterator<String> u = votes.keys();
                while (u.hasNext()) {
                    String uid = u.next();
                    int opt = (int) votes.optLong(uid, -1);
                    if (opt < 0) continue;
                    Integer c = counts.get(opt);
                    counts.put(opt, (c == null ? 0 : c) + 1);
                }
            }
            out.put(msgId, counts);
        }
        return out;
    }

    public static Map<String, Integer> loadMyPollVotes(String scopeId) throws Exception {
        JSONObject where = new JSONObject().put("fieldFilter", new JSONObject()
                .put("field", new JSONObject().put("fieldPath", "scopeId"))
                .put("op", "EQUAL").put("value", toFs(scopeId)));
        List<Object[]> docs = fsQuery("", "pollVotes", where, null, null, 500);
        Map<String, Integer> out = new HashMap<>();
        for (Object[] d : docs) {
            JSONObject f = (JSONObject) d[1];
            String msgId = f.optString("msgId", "");
            JSONObject votes = f.optJSONObject("votes");
            if (msgId.isEmpty() || votes == null) continue;
            if (votes.has(myUid)) out.put(msgId, (int) votes.optLong(myUid, -1));
        }
        return out;
    }

    public static Map<Integer, Integer> loadPollCounts(String scopeId, String msgId) throws Exception {
        JSONObject f = fsGet("pollVotes/" + pollDocId(scopeId, msgId));
        Map<Integer, Integer> out = new HashMap<>();
        JSONObject votes = f.optJSONObject("votes");
        if (votes != null) {
            java.util.Iterator<String> it = votes.keys();
            while (it.hasNext()) {
                String uid = it.next();
                int opt = (int) votes.optLong(uid, -1);
                if (opt < 0) continue;
                Integer c = out.get(opt);
                out.put(opt, (c == null ? 0 : c) + 1);
            }
        }
        return out;
    }

    public static int loadMyPollVote(String scopeId, String msgId) throws Exception {
        JSONObject f = fsGet("pollVotes/" + pollDocId(scopeId, msgId));
        JSONObject votes = f.optJSONObject("votes");
        if (votes == null) return -1;
        return (int) votes.optLong(myUid, -1);
    }

    public static void votePoll(String scopeId, String msgId, int optIdx) throws Exception {
        int my = -1;
        try { my = loadMyPollVote(scopeId, msgId); } catch (Exception ignored) {}
        if (my == optIdx) return;
        JSONObject votes = new JSONObject();
        try {
            JSONObject f = fsGet("pollVotes/" + pollDocId(scopeId, msgId));
            JSONObject v = f.optJSONObject("votes");
            if (v != null) votes = v;
        } catch (Exception ignored) {}
        votes.put(myUid, (long) optIdx);
        fsSet("pollVotes/" + pollDocId(scopeId, msgId), new JSONObject()
                .put("scopeId", scopeId).put("msgId", msgId).put("votes", votes));
    }

    // ===================== РЕАКЦИИ =====================
    // Документ reactions/{scopeId}__{postId}: {scopeId, postId, emoji: {emoji: {uid: true}}}

    public static Map<String, ReactionInfo> loadAllReactions(String scopeId) throws Exception {
        JSONObject where = new JSONObject().put("fieldFilter", new JSONObject()
                .put("field", new JSONObject().put("fieldPath", "scopeId"))
                .put("op", "EQUAL").put("value", toFs(scopeId)));
        List<Object[]> docs = fsQuery("", "reactions", where, null, null, 500);
        Map<String, ReactionInfo> out = new HashMap<>();
        for (Object[] d : docs) {
            JSONObject f = (JSONObject) d[1];
            String postId = f.optString("postId", "");
            if (postId.isEmpty()) continue;
            out.put(postId, parseReactionDoc(f));
        }
        return out;
    }

    private static ReactionInfo parseReactionDoc(JSONObject f) {
        ReactionInfo r = new ReactionInfo();
        JSONObject emoji = f.optJSONObject("emoji");
        if (emoji != null) {
            java.util.Iterator<String> eIt = emoji.keys();
            while (eIt.hasNext()) {
                String e = eIt.next();
                JSONObject uids = emoji.optJSONObject(e);
                if (uids == null) continue;
                r.counts.put(e, uids.length());
                if (uids.has(myUid)) r.mine = e;
            }
        }
        return r;
    }

    public static ReactionInfo loadReactions(String scopeId, String postId) throws Exception {
        JSONObject f = fsGet("reactions/" + reactDocId(scopeId, postId));
        return parseReactionDoc(f);
    }

    public static void toggleReaction(String scopeId, String postId, String emoji) throws Exception {
        String docPath = "reactions/" + reactDocId(scopeId, postId);
        JSONObject f = fsGet(docPath);
        JSONObject emojiMap = f.optJSONObject("emoji");
        if (emojiMap == null) emojiMap = new JSONObject();
        String mine = "";
        java.util.Iterator<String> eIt = emojiMap.keys();
        while (eIt.hasNext()) {
            String e = eIt.next();
            JSONObject uids = emojiMap.optJSONObject(e);
            if (uids != null && uids.has(myUid)) { mine = e; break; }
        }
        if (emoji.equals(mine)) {
            JSONObject bucket = emojiMap.optJSONObject(emoji);
            if (bucket != null) {
                bucket.remove(myUid);
                if (bucket.length() == 0) emojiMap.remove(emoji); else emojiMap.put(emoji, bucket);
            }
            fsSet(docPath, new JSONObject()
                    .put("scopeId", scopeId).put("postId", postId)
                    .put("emoji", emojiMap.length() == 0 ? new JSONObject() : emojiMap));
        } else {
            if (!mine.isEmpty()) {
                JSONObject prev = emojiMap.optJSONObject(mine);
                if (prev != null) {
                    prev.remove(myUid);
                    if (prev.length() == 0) emojiMap.remove(mine); else emojiMap.put(mine, prev);
                }
            }
            JSONObject bucket = emojiMap.optJSONObject(emoji);
            if (bucket == null) bucket = new JSONObject();
            bucket.put(myUid, true);
            emojiMap.put(emoji, bucket);
            fsSet(docPath, new JSONObject()
                    .put("scopeId", scopeId).put("postId", postId).put("emoji", emojiMap));
        }
    }

    // ===================== СТИКЕРЫ =====================
    // Паки юзера: users/{uid}/stickerPacks/{packId}: {name, stickers, public, ownerId, ownerName, updatedAt}
    // Лимиты защищают документ от 1 МБ: 24 стикера на пак, 10 паков на юзера.
    // Общие паки: флаг public=true — видны всем через выборку по подколлекциям (fsQueryGroup).
    // «Установить копию» перекачивает стикеры в свой пак: свои копии данных, чужое удаление не ломает твои стикеры.

    public static final int MAX_STICKERS_PER_PACK = 24;
    public static final int MAX_STICKER_PACKS = 10;
    public static final int STICKER_MAX_DIM = 180;

    public static List<StickerPackItem> loadStickerPacks() throws Exception {
        List<Object[]> docs = fsList("users/" + myUid + "/stickerPacks");
        List<StickerPackItem> out = new ArrayList<>();
        for (Object[] d : docs) out.add(parseStickerPack((String) d[0], myUid, (JSONObject) d[1]));
        return out;
    }

    private static StickerPackItem parseStickerPack(String id, String ownerUid, JSONObject f) {
        StickerPackItem p = new StickerPackItem();
        p.id = id;
        p.ownerUid = ownerUid;
        p.name = f.optString("name", "");
        if (p.name.isEmpty()) p.name = "Пак";
        p.isPublic = f.optBoolean("public", false);
        p.ownerName = f.optString("ownerName", "");
        JSONArray arr = f.optJSONArray("stickers");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "");
                if (!s.isEmpty()) p.stickers.add(s);
            }
        }
        return p;
    }

    private static List<String> loadPackStickers(String packId) throws Exception {
        JSONObject f = fsGet("users/" + myUid + "/stickerPacks/" + packId);
        List<String> list = new ArrayList<>();
        JSONArray arr = f.optJSONArray("stickers");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "");
                if (!s.isEmpty()) list.add(s);
            }
        }
        return list;
    }

    private static void saveStickerPackData(String packId, String name, List<String> stickers) throws Exception {
        JSONArray arr = new JSONArray();
        for (String s : stickers) if (s != null && !s.isEmpty()) arr.put(s);
        fsSet("users/" + myUid + "/stickerPacks/" + packId, new JSONObject()
                .put("name", name == null || name.isEmpty() ? "Пак" : name)
                .put("stickers", arr)
                .put("updatedAt", System.currentTimeMillis()));
    }

    public static String createStickerPack(String name) throws Exception {
        List<StickerPackItem> existing = loadStickerPacks();
        if (existing.size() >= MAX_STICKER_PACKS)
            throw new ApiError("Максимум " + MAX_STICKER_PACKS + " паков на пользователя");
        String id = "sp" + System.currentTimeMillis() + "_r" + (int) (Math.random() * 100000);
        JSONArray arr = new JSONArray();
        fsSet("users/" + myUid + "/stickerPacks/" + id, new JSONObject()
                .put("name", name == null || name.isEmpty() ? "Пак" : name)
                .put("stickers", arr)
                .put("public", false)
                .put("ownerId", myUid)
                .put("ownerName", myName)
                .put("updatedAt", System.currentTimeMillis()));
        return id;
    }

    public static void renameStickerPack(String packId, String name) throws Exception {
        List<String> stickers = loadPackStickers(packId);
        saveStickerPackData(packId, name, stickers);
    }

    // только поле public: маска updateMask не трогает name/stickers/ownerId
    public static void setStickerPackPublic(String packId, boolean makePublic) throws Exception {
        fsSet("users/" + myUid + "/stickerPacks/" + packId, new JSONObject().put("public", makePublic));
    }

    // все общие паки всех юзеров: collection group query по подколлекции stickerPacks
    public static List<StickerPackItem> loadPublicStickerPacks() throws Exception {
        JSONObject where = new JSONObject().put("fieldFilter", new JSONObject()
                .put("field", new JSONObject().put("fieldPath", "public"))
                .put("op", "EQUAL").put("value", toFs(true)));
        List<Object[]> docs = fsQueryGroup("stickerPacks", where, 100);
        List<StickerPackItem> out = new ArrayList<>();
        for (Object[] d : docs) {
            String name = (String) d[0];
            // name = .../documents/users/{uid}/stickerPacks/{packId}
            String ownerUid = "";
            try {
                String pathAfter = name.contains("/documents/")
                        ? name.substring(name.indexOf("/documents/") + "/documents/".length()) : name;
                String[] seg = pathAfter.split("/");
                if (seg.length >= 2) ownerUid = seg[1];
            } catch (Exception ignored) {}
            String packId = name.substring(name.lastIndexOf('/') + 1);
            StickerPackItem p = parseStickerPack(packId, ownerUid, (JSONObject) d[1]);
            out.add(p);
        }
        Collections.sort(out, (a, b) -> a.ownerName.compareTo(b.ownerName));
        return out;
    }

    // установка копии общего пака себе: каждая картинка перекачивается в собственные данные
    public static String installPublicPack(StickerPackItem src, String newName) throws Exception {
        String id = createStickerPack(newName);
        List<String> copied = new ArrayList<>();
        for (String s : src.stickers) {
            if (copied.size() >= MAX_STICKERS_PER_PACK) break;
            try { copied.add(resolveMedia(s)); } catch (Exception ignored) {}
        }
        saveStickerPackData(id, newName, copied);
        return id;
    }

    public static void addStickerToPack(String packId, String packName, String b64) throws Exception {
        if (b64 == null || b64.isEmpty()) throw new ApiError("Пустая картинка стикера");
        List<String> list = loadPackStickers(packId);
        if (list.size() >= MAX_STICKERS_PER_PACK)
            throw new ApiError("В паке максимум " + MAX_STICKERS_PER_PACK + " стикеров");
        if (b64.length() > CHUNK_THRESHOLD) {
            list.add("chunk:" + uploadFile(b64));
        } else {
            list.add(b64);
        }
        saveStickerPackData(packId, packName, list);
    }

    public static void removeStickerFromPack(String packId, String packName, int index) throws Exception {
        List<String> list = loadPackStickers(packId);
        if (index < 0 || index >= list.size()) throw new ApiError("Стикер не найден");
        String removed = list.remove(index);
        deleteFile(removed);
        saveStickerPackData(packId, packName, list);
    }

    public static void deleteStickerPack(String packId) throws Exception {
        try {
            List<String> list = loadPackStickers(packId);
            for (String s : list) deleteFile(s);
        } catch (Exception ignored) {}
        fsDelete("users/" + myUid + "/stickerPacks/" + packId);
    }

    // ===================== СТЕНА =====================

    public static void publishWallPost(String text, String image) throws Exception {
        List<String> imgs = new ArrayList<>();
        if (image != null && !image.isEmpty()) imgs.add(image);
        publishWallPost(text, imgs, null, null, null, null, null, "", null, null, null);
    }

    public static void publishWallPost(String text, String image, String thumb) throws Exception {
        List<String> imgs = new ArrayList<>();
        if (image != null && !image.isEmpty()) imgs.add(image);
        publishWallPost(text, imgs, null, null, null, null, null, thumb, null, null, null);
    }

    public static void publishWallPost(String text, List<String> images, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions, String thumb, String video, String videoName, String videoThumb) throws Exception {
        long now = System.currentTimeMillis();
        JSONArray imgsArr = new JSONArray();
        String firstImg = "";
        if (images != null) {
            for (String s : images) {
                if (s == null || s.isEmpty()) continue;
                imgsArr.put(s);
                if (firstImg.isEmpty()) firstImg = s;
            }
        }
        boolean hasPoll = pollQuestion != null && !pollQuestion.isEmpty()
                && pollOptions != null && pollOptions.size() >= 2;
        JSONObject fields = new JSONObject()
                .put("authorId", myUid).put("authorName", myName).put("authorAvatar", myAvatar)
                .put("text", text == null ? "" : text).put("createdAt", now);
        if (imgsArr.length() > 0) fields.put("images", imgsArr).put("image", firstImg);
        if (thumb != null && !thumb.isEmpty() && imgsArr.length() > 0) fields.put("thumb", thumb);
        if (voice != null && !voice.isEmpty()) fields.put("voice", voice);
        if (audio != null && !audio.isEmpty()) {
            fields.put("audio", audio).put("audioName", audioName == null ? "" : audioName);
        }
        if (hasPoll) {
            JSONArray po = new JSONArray();
            for (String s : pollOptions) po.put(s);
            fields.put("pollQuestion", pollQuestion).put("pollOptions", po);
        }
        if (video != null && !video.isEmpty()) {
            fields.put("video", video).put("videoName", videoName == null ? "" : videoName);
            if (videoThumb != null && !videoThumb.isEmpty()) fields.put("videoThumb", videoThumb);
        }
        StringBuilder kind = new StringBuilder();
        if (imgsArr.length() > 0) kind.append("img,");
        if (voice != null && !voice.isEmpty()) kind.append("voice,");
        if (audio != null && !audio.isEmpty()) kind.append("audio,");
        if (video != null && !video.isEmpty()) kind.append("video,");
        if (hasPoll) kind.append("poll,");
        if (kind.length() > 0) fields.put("kind", kind.substring(0, kind.length() - 1));
        JSONObject resp = fsPost("posts", fields);
        String id = resp.optString("id", "");
        if (!id.isEmpty()) {
            JSONObject idx = new JSONObject();
            try {
                JSONObject prev = fsGet("userPosts/" + myUid);
                java.util.Iterator<String> it = prev.keys();
                while (it.hasNext()) { String k = it.next(); idx.put(k, prev.opt(k)); }
            } catch (Exception ignored) {}
            idx.put(id, true);
            fsSet("userPosts/" + myUid, idx);
        }
    }

    public static List<PostItem> loadMyWall() throws Exception { return loadUserWall(myUid); }

    public static List<PostItem> loadUserWall(String uid) throws Exception {
        // быстро: один запрос по authorId вместо индекса + 50 отдельных fsGet
        try {
            JSONObject where = new JSONObject().put("fieldFilter", new JSONObject()
                    .put("field", new JSONObject().put("fieldPath", "authorId"))
                    .put("op", "EQUAL").put("value", toFs(uid)));
            List<Object[]> docs = fsQuery("", "posts", where, "createdAt", "DESCENDING", 30, POST_LIGHT_FIELDS);
            List<PostItem> out = new ArrayList<>();
            for (Object[] d : docs) out.add(parsePost((String) d[0], (JSONObject) d[1], true));
            return out;
        } catch (Exception e) {
            // откат на старый способ (нет индекса authorId+createdAt и т. п.)
            return loadUserWallLegacy(uid);
        }
    }

    private static List<PostItem> loadUserWallLegacy(String uid) throws Exception {
        JSONObject idx = fsGet("userPosts/" + uid);
        List<String> ids = new ArrayList<>();
        java.util.Iterator<String> it = idx.keys();
        while (it.hasNext()) ids.add(it.next());
        Collections.sort(ids, Collections.reverseOrder());
        if (ids.size() > 50) ids = ids.subList(0, 50);

        final Map<String, JSONObject> raw = new HashMap<>();
        final Object lock = new Object();
        List<java.util.concurrent.Future<?>> fs = new ArrayList<>();
        for (final String id : ids) {
            fs.add(pool.submit(() -> {
                try {
                    JSONObject f = fsGet("posts/" + id);
                    synchronized (lock) { if (f.length() > 0) raw.put(id, f); }
                } catch (Exception ignored) {}
            }));
        }
        for (java.util.concurrent.Future<?> f : fs) {
            try { f.get(); } catch (Exception ignored) {}
        }
        List<PostItem> out = new ArrayList<>();
        for (String id : ids) {
            JSONObject f = raw.get(id);
            if (f != null) out.add(parsePost(id, f));
        }
        Collections.sort(out, (a, b) -> Long.compare(b.createdAt, a.createdAt));
        return out;
    }

    /** Полная версия поста: тяжёлые поля (фото, аудио, видео). */
    public static PostItem loadPostFull(PostItem partial) throws Exception {
        JSONObject f = fsGet("posts/" + partial.id);
        if (f.length() == 0 && !partial.channelId.isEmpty())
            f = fsGet("channelPosts/" + partial.channelId + "/posts/" + partial.id);
        if (f.length() == 0) throw new ApiError("Пост не найден");
        return parsePost(partial.id, f, false);
    }

    public static void deleteWallPost(String postId) throws Exception {
        fsDelete("posts/" + postId);
        try {
            JSONObject idx = fsGet("userPosts/" + myUid);
            if (idx.has(postId)) {
                // с updateMask поле из документа удаляется записью null, а не отсутствием в теле
                idx.put(postId, JSONObject.NULL);
                fsSet("userPosts/" + myUid, idx);
            }
        } catch (Exception ignored) {}
    }

    public static List<PostItem> loadRecommendations() throws Exception {
        List<Object[]> docs = fsQueryOrdered("", "posts", "createdAt", true, 30, POST_LIGHT_FIELDS);
        List<PostItem> out = new ArrayList<>();
        for (Object[] d : docs) out.add(parsePost((String) d[0], (JSONObject) d[1], true));
        Collections.sort(out, (a, b) -> Long.compare(b.createdAt, a.createdAt));
        return out;
    }

    private static PostItem parsePost(String id, JSONObject f) { return parsePost(id, f, false); }

    private static PostItem parsePost(String id, JSONObject f, boolean light) {
        PostItem p = new PostItem();
        p.id = id;
        p.authorId = f.optString("authorId", "");
        p.authorName = f.optString("authorName", "");
        if (p.authorName.isEmpty()) p.authorName = cachedName(p.authorId);
        p.author = p.authorName;
        p.authorTitle = p.authorName;
        p.authorAvatar = f.optString("authorAvatar", "");
        if (p.authorAvatar.isEmpty()) p.authorAvatar = cachedUserAvatar(p.authorId);
        p.text = f.optString("text", "");
        p.images = parseImages(f);
        p.image = p.images.isEmpty() ? "" : p.images.get(0);
        p.thumb = f.optString("thumb", "");
        p.voice = f.optString("voice", "");
        p.audio = f.optString("audio", "");
        p.audioName = f.optString("audioName", "");
        p.video = f.optString("video", "");
        p.videoName = f.optString("videoName", "");
        p.videoThumb = f.optString("videoThumb", "");
        p.pollQuestion = f.optString("pollQuestion", "");
        p.pollOptions = parsePollOptions(f);
        p.createdAt = f.optLong("createdAt");
        p.time = p.createdAt;
        p.channelId = f.optString("channelId", "");
        p.channelName = f.optString("channelName", "");
        if (!p.channelId.isEmpty()) {
            p.isChannel = true;
            p.targetChatId = p.channelId;
            if (p.channelName.isEmpty()) p.channelName = cachedChannelName(p.channelId);
            if (!p.channelName.isEmpty()) {
                p.authorTitle = p.channelName;
                p.authorName = p.channelName;
                p.author = p.channelName;
            }
            String chAv = cachedChannelAvatar(p.channelId);
            if (!chAv.isEmpty()) p.authorAvatar = chAv;
        }
        if (light) {
            boolean visible = !p.text.isEmpty() || !p.thumb.isEmpty() || !p.pollQuestion.isEmpty()
                    || !p.audioName.isEmpty() || !p.videoName.isEmpty();
            if (!visible) p.needsFull = true;
        }
        return p;
    }

    // ===================== КАНАЛЫ =====================

    public static String createChannel(String name, String about) throws Exception {
        long now = System.currentTimeMillis();
        JSONObject resp = fsPost("channels", new JSONObject()
                .put("name", name).put("about", about == null ? "" : about)
                .put("adminId", myUid).put("createdAt", now));
        String id = resp.optString("id", "");
        if (!id.isEmpty()) {
            JSONObject idx = new JSONObject();
            try {
                JSONObject prev = fsGet("userChannels/" + myUid);
                java.util.Iterator<String> it = prev.keys();
                while (it.hasNext()) { String k = it.next(); idx.put(k, prev.opt(k)); }
            } catch (Exception ignored) {}
            idx.put(id, true);
            fsSet("userChannels/" + myUid, idx);
        }
        return id;
    }

    public static ChannelItem loadChannel(String channelId) throws Exception {
        JSONObject f = fsGet("channels/" + channelId);
        return parseChannel(channelId, f);
    }

    private static ChannelItem parseChannel(String id, JSONObject f) {
        ChannelItem c = new ChannelItem();
        c.id = id;
        c.name = f.optString("name", "");
        c.about = f.optString("about", "");
        c.handle = f.optString("handle", "");
        c.avatar = f.optString("avatar", "");
        c.adminId = f.optString("adminId", "");
        c.adminName = c.adminId.isEmpty() ? "" : cachedName(c.adminId);
        c.createdAt = f.optLong("createdAt");
        c.mine = c.adminId.equals(myUid);
        JSONObject subs = f.optJSONObject("subscribers");
        if (subs != null) {
            c.subscribers = subs.length();
            c.subscribed = subs.has(myUid);
        }
        channelNames.put(id, c.name);
        channelAvatars.put(id, c.avatar);
        return c;
    }

    public static void subscribeChannel(String channelId) throws Exception {
        JSONObject f = fsGet("channels/" + channelId);
        JSONObject subs = f.optJSONObject("subscribers");
        if (subs == null) subs = new JSONObject();
        subs.put(myUid, true);
        fsSet("channels/" + channelId, new JSONObject().put("subscribers", subs));
    }

    public static void unsubscribeChannel(String channelId) throws Exception {
        JSONObject f = fsGet("channels/" + channelId);
        JSONObject subs = f.optJSONObject("subscribers");
        if (subs == null) subs = new JSONObject();
        subs.remove(myUid);
        fsSet("channels/" + channelId, new JSONObject().put("subscribers", subs));
    }

    // ===================== НИКИ И НАСТРОЙКИ КАНАЛОВ =====================

    public static boolean isHandleTaken(String handle) throws Exception {
        handle = handle.trim().toLowerCase();
        if (fsGet("usernames/" + handle).length() > 0) return true;
        return fsGet("channelHandles/" + handle).length() > 0;
    }

    public static void validateHandle(String handle) throws Exception {
        if (handle == null || !handle.matches("^[a-z][a-z0-9_]{2,31}$"))
            throw new ApiError("Ник: латиница/цифры/_, от 3 до 32 символов, начинается с буквы");
        if (isHandleTaken(handle)) throw new ApiError("Ник @" + handle + " уже занят");
    }

    public static String createChannel(String name, String about, String handle) throws Exception {
        String h = (handle == null) ? "" : handle.trim().toLowerCase();
        if (!h.isEmpty()) validateHandle(h);
        String id = createChannel(name, about);
        if (!h.isEmpty()) {
            fsSet("channelHandles/" + h, new JSONObject().put("channelId", id));
            fsSet("channels/" + id, new JSONObject().put("handle", h));
        }
        return id;
    }

    public static void updateChannelInfo(String channelId, String name, String about) throws Exception {
        JSONObject ch = fsGet("channels/" + channelId);
        if (!myUid.equals(ch.optString("adminId", ""))) throw new ApiError("Только владелец может менять канал");
        JSONObject upd = new JSONObject();
        if (name != null && !name.isEmpty()) upd.put("name", name);
        if (about != null) upd.put("about", about);
        if (upd.length() > 0) fsSet("channels/" + channelId, upd);
        if (name != null && !name.isEmpty()) channelNames.put(channelId, name);
    }

    public static void updateChannelHandle(String channelId, String handle) throws Exception {
        String h = (handle == null) ? "" : handle.trim().toLowerCase();
        JSONObject ch = fsGet("channels/" + channelId);
        if (!myUid.equals(ch.optString("adminId", ""))) throw new ApiError("Только владелец может менять ник канала");
        String old = ch.optString("handle", "");
        if (!h.isEmpty() && !h.equals(old)) validateHandle(h);
        if (!old.isEmpty() && !old.equals(h)) fsDelete("channelHandles/" + old);
        if (!h.isEmpty()) {
            fsSet("channelHandles/" + h, new JSONObject().put("channelId", channelId));
            fsSet("channels/" + channelId, new JSONObject().put("handle", h));
        }
    }

    public static void updateChannelAvatar(String channelId, String b64) throws Exception {
        JSONObject ch = fsGet("channels/" + channelId);
        if (!myUid.equals(ch.optString("adminId", ""))) throw new ApiError("Только владелец может менять фото канала");
        fsSet("channels/" + channelId, new JSONObject().put("avatar", b64 == null ? "" : b64));
        channelAvatars.put(channelId, b64 == null ? "" : b64);
    }

    public static ChannelItem findChannelByHandle(String handle) throws Exception {
        handle = handle.trim().toLowerCase().replaceFirst("^@", "");
        JSONObject hDoc = fsGet("channelHandles/" + handle);
        String channelId = hDoc.optString("channelId", "");
        if (channelId.isEmpty()) throw new ApiError("Канал @" + handle + " не найден");
        return loadChannel(channelId);
    }

    public static void publishChannelPost(String channelId, String channelName, String text, String image) throws Exception {
        List<String> imgs = new ArrayList<>();
        if (image != null && !image.isEmpty()) imgs.add(image);
        publishChannelPost(channelId, channelName, text, imgs, null, null, null, null, null, "", null, null, null);
    }

    public static void publishChannelPost(String channelId, String channelName, String text, List<String> images, String voice, String audio, String audioName) throws Exception {
        publishChannelPost(channelId, channelName, text, images, voice, audio, audioName, null, null, "", null, null, null);
    }

    public static void publishChannelPost(String channelId, String channelName, String text, List<String> images, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions) throws Exception {
        publishChannelPost(channelId, channelName, text, images, voice, audio, audioName, pollQuestion, pollOptions, "", null, null, null);
    }

    public static void publishChannelPost(String channelId, String channelName, String text, List<String> images, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions, String thumb) throws Exception {
        publishChannelPost(channelId, channelName, text, images, voice, audio, audioName, pollQuestion, pollOptions, thumb, null, null, null);
    }

    public static void publishChannelPost(String channelId, String channelName, String text, List<String> images, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions, String thumb, String video, String videoName, String videoThumb) throws Exception {
        JSONObject ch = fsGet("channels/" + channelId);
        if (!myUid.equals(ch.optString("adminId", ""))) throw new ApiError("Писать в канал может только владелец");
        long now = System.currentTimeMillis();
        String author = (channelName == null || channelName.isEmpty()) ? ch.optString("name", "") : channelName;
        JSONArray imgsArr = new JSONArray();
        String firstImg = "";
        if (images != null) {
            for (String s : images) {
                if (s == null || s.isEmpty()) continue;
                imgsArr.put(s);
                if (firstImg.isEmpty()) firstImg = s;
            }
        }
        boolean hasPoll = pollQuestion != null && !pollQuestion.isEmpty()
                && pollOptions != null && pollOptions.size() >= 2;
        JSONObject fields = new JSONObject()
                .put("authorId", myUid).put("authorName", author).put("channelName", author)
                .put("authorAvatar", ch.optString("avatar", ""))
                .put("text", text == null ? "" : text).put("createdAt", now).put("channelId", channelId);
        if (imgsArr.length() > 0) fields.put("images", imgsArr).put("image", firstImg);
        if (thumb != null && !thumb.isEmpty() && imgsArr.length() > 0) fields.put("thumb", thumb);
        if (voice != null && !voice.isEmpty()) fields.put("voice", voice);
        if (audio != null && !audio.isEmpty()) {
            fields.put("audio", audio).put("audioName", audioName == null ? "" : audioName);
        }
        if (hasPoll) {
            JSONArray po = new JSONArray();
            for (String s : pollOptions) po.put(s);
            fields.put("pollQuestion", pollQuestion).put("pollOptions", po);
        }
        if (video != null && !video.isEmpty()) {
            fields.put("video", video).put("videoName", videoName == null ? "" : videoName);
            if (videoThumb != null && !videoThumb.isEmpty()) fields.put("videoThumb", videoThumb);
        }
        StringBuilder kind = new StringBuilder();
        if (imgsArr.length() > 0) kind.append("img,");
        if (voice != null && !voice.isEmpty()) kind.append("voice,");
        if (audio != null && !audio.isEmpty()) kind.append("audio,");
        if (video != null && !video.isEmpty()) kind.append("video,");
        if (hasPoll) kind.append("poll,");
        if (kind.length() > 0) fields.put("kind", kind.substring(0, kind.length() - 1));
        JSONObject resp = fsPost("channelPosts/" + channelId + "/posts", fields);
        String id = resp.optString("id", "");
        if (!id.isEmpty()) fsSet("posts/" + id, fields);
    }

    public static List<ChannelItem> loadChannels() throws Exception {
        List<Object[]> docs = fsList("channels");
        List<ChannelItem> out = new ArrayList<>();
        for (Object[] d : docs) out.add(parseChannel((String) d[0], (JSONObject) d[1]));
        Collections.sort(out, (a, b) -> Long.compare(a.createdAt, b.createdAt));
        return out;
    }

    public static List<PostItem> loadChannelPosts(String channelId) throws Exception {
        JSONObject chObj = fsGet("channels/" + channelId);
        String chName = chObj.optString("name", "");
        if (!chName.isEmpty()) channelNames.put(channelId, chName);
        String chAvatar = chObj.optString("avatar", "");
        channelAvatars.put(channelId, chAvatar);
        List<Object[]> docs = fsQueryOrdered("channelPosts/" + channelId, "posts", "createdAt", true, 30, POST_LIGHT_FIELDS);
        if (docs.isEmpty()) {
            // Миграция из RTDB могла положить посты полем-картой внутри документа, а не подколлекцией.
            try {
                JSONObject parent = fsGet("channelPosts/" + channelId);
                JSONObject postsMap = parent.optJSONObject("posts");
                if (postsMap != null) {
                    List<Object[]> tmp = new ArrayList<>();
                    java.util.Iterator<String> it = postsMap.keys();
                    while (it.hasNext()) {
                        String id = it.next();
                        JSONObject f = postsMap.optJSONObject(id);
                        if (f != null) tmp.add(new Object[]{ id, f });
                    }
                    Collections.sort(tmp, (a, b) -> Long.compare(
                            ((JSONObject) b[1]).optLong("createdAt", 0),
                            ((JSONObject) a[1]).optLong("createdAt", 0)));
                    docs = tmp;
                }
            } catch (Exception ignored) {}
        }
        List<PostItem> out = new ArrayList<>();
        for (Object[] d : docs) {
            JSONObject f = (JSONObject) d[1];
            PostItem p = parsePost((String) d[0], f, true);
            p.channelId = channelId;
            String name = chName;
            if (name.isEmpty()) name = f.optString("channelName", "");
            if (name.isEmpty()) name = f.optString("authorName", "");
            p.authorName = name; p.author = name; p.authorTitle = name;
            if (chAvatar != null && !chAvatar.isEmpty()) p.authorAvatar = chAvatar;
            p.isChannel = true;
            p.targetChatId = channelId;
            out.add(p);
        }
        return out;
    }

    public static void deleteChannelPost(String channelId, String postId) throws Exception {
        fsDelete("channelPosts/" + channelId + "/posts/" + postId);
        try { fsDelete("posts/" + postId); } catch (Exception ignored) {}
    }

    // ===================== БОЛЬШИЕ ФАЙЛЫ ЧАНКАМИ =====================
    // Firestore не принимает документ больше 1 МБ, поэтому файл режется на куски
    // по 500 КБ в коллекцию files/{id}/chunks/{n}. В поле сообщения остаётся метка "chunk:id".

    public static String uploadFile(String b64) throws Exception {
        if (b64 == null || b64.isEmpty()) throw new ApiError("Пустой файл");
        String fileId = "f" + System.currentTimeMillis() + "_r" + (int) (Math.random() * 100000);
        int CHUNK = 500000;
        int total = (b64.length() + CHUNK - 1) / CHUNK;
        for (int i = 0; i < total; i++) {
            int from = i * CHUNK;
            int to = Math.min(from + CHUNK, b64.length());
            fsSet("files/" + fileId + "/chunks/" + i, new JSONObject().put("data", b64.substring(from, to)));
        }
        fsSet("files/" + fileId, new JSONObject()
                .put("chunks", (long) total)
                .put("size", (long) b64.length())
                .put("createdAt", System.currentTimeMillis()));
        return fileId;
    }

    public static String loadFileData(String fileId) throws Exception {
        JSONObject meta = fsGet("files/" + fileId);
        int total = (int) meta.optLong("chunks", -1);
        if (total < 0) throw new ApiError("Файл не найден");
        final String[] parts = new String[total];
        List<java.util.concurrent.Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            final int idx = i;
            fs.add(pool.submit(() -> {
                try {
                    JSONObject c = fsGet("files/" + fileId + "/chunks/" + idx);
                    parts[idx] = c.optString("data", "");
                } catch (Exception ignored) {}
            }));
        }
        for (java.util.concurrent.Future<?> f : fs) { try { f.get(); } catch (Exception ignored) {} }
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p == null) throw new ApiError("Часть файла не загрузилась — попробуйте ещё раз");
            sb.append(p);
        }
        return sb.toString();
    }

    // Универсально: принимает либо обычный base64, либо метку "chunk:id", возвращает base64
    public static String resolveMedia(String s) throws Exception {
        if (s == null) return "";
        if (s.startsWith("chunk:")) return loadFileData(s.substring(6));
        return s;
    }

    public static void deleteFile(String ref) {
        if (ref == null || !ref.startsWith("chunk:")) return;
        final String id = ref.substring(6);
        new Thread(() -> {
            try {
                JSONObject meta = fsGet("files/" + id);
                int total = (int) meta.optLong("chunks", -1);
                for (int i = 0; i < total; i++) {
                    try { fsDelete("files/" + id + "/chunks/" + i); } catch (Exception ignored) {}
                }
                fsDelete("files/" + id);
            } catch (Exception ignored) {}
        }).start();
    }

    // ===================== ВРЕМЯ И ДАТА =====================

    public static String formatStamp(long ts) {
        if (ts <= 0) return "";
        java.util.Calendar now = java.util.Calendar.getInstance();
        java.util.Calendar t = java.util.Calendar.getInstance();
        t.setTimeInMillis(ts);
        String hm = String.format(java.util.Locale.getDefault(), "%02d:%02d",
                t.get(java.util.Calendar.HOUR_OF_DAY), t.get(java.util.Calendar.MINUTE));
        java.util.Calendar dayStart = (java.util.Calendar) now.clone();
        dayStart.set(java.util.Calendar.HOUR_OF_DAY, 0);
        dayStart.set(java.util.Calendar.MINUTE, 0);
        dayStart.set(java.util.Calendar.SECOND, 0);
        dayStart.set(java.util.Calendar.MILLISECOND, 0);
        long dayMs = 24L * 60 * 60 * 1000;
        if (ts >= dayStart.getTimeInMillis()) return hm;
        if (ts >= dayStart.getTimeInMillis() - dayMs) return "Вчера, " + hm;
        String[] months = {"янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек"};
        String s = t.get(java.util.Calendar.DAY_OF_MONTH) + " " + months[t.get(java.util.Calendar.MONTH)];
        if (t.get(java.util.Calendar.YEAR) != now.get(java.util.Calendar.YEAR)) s += " " + t.get(java.util.Calendar.YEAR);
        return s + ", " + hm;
    }

    // ===================== КАРТИНКИ =====================

    public static String compressUriToBase64(Context ctx, Uri uri, int maxDim) {
        return compress(ctx, uri, maxDim, 82);
    }

    public static String[] compressPost(Context ctx, Uri uri) {
        String full = compress(ctx, uri, 720, 75);
        String t = compress(ctx, uri, 180, 55);
        return new String[]{full, t};
    }

    private static String compress(Context ctx, Uri uri, int maxDim, int quality) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            InputStream in = ctx.getContentResolver().openInputStream(uri);
            BitmapFactory.decodeStream(in, null, o);
            if (in != null) in.close();
            int sample = 1;
            while (o.outWidth / (sample * 2) >= maxDim || o.outHeight / (sample * 2) >= maxDim) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            InputStream in2 = ctx.getContentResolver().openInputStream(uri);
            Bitmap bmp = BitmapFactory.decodeStream(in2, null, o2);
            if (in2 != null) in2.close();
            if (bmp == null) return "";
            if (bmp.getWidth() > maxDim || bmp.getHeight() > maxDim) {
                float scale = Math.min((float) maxDim / bmp.getWidth(), (float) maxDim / bmp.getHeight());
                bmp = Bitmap.createScaledBitmap(bmp, Math.round(bmp.getWidth() * scale), Math.round(bmp.getHeight() * scale), true);
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, quality, bos);
            return Base64.encodeToString(bos.toByteArray(), Base64.DEFAULT);
        } catch (Exception e) {
            return "";
        }
    }

    // стикер: маленький квадрат до 180px, PNG сохраняет прозрачность (у JPEG её нет)
    public static String compressSticker(Context ctx, Uri uri) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            InputStream in = ctx.getContentResolver().openInputStream(uri);
            BitmapFactory.decodeStream(in, null, o);
            if (in != null) in.close();
            int sample = 1;
            while (o.outWidth / (sample * 2) >= STICKER_MAX_DIM || o.outHeight / (sample * 2) >= STICKER_MAX_DIM) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            InputStream in2 = ctx.getContentResolver().openInputStream(uri);
            Bitmap bmp = BitmapFactory.decodeStream(in2, null, o2);
            if (in2 != null) in2.close();
            if (bmp == null) return "";
            if (bmp.getWidth() > STICKER_MAX_DIM || bmp.getHeight() > STICKER_MAX_DIM) {
                float scale = Math.min((float) STICKER_MAX_DIM / bmp.getWidth(), (float) STICKER_MAX_DIM / bmp.getHeight());
                bmp = Bitmap.createScaledBitmap(bmp, Math.round(bmp.getWidth() * scale), Math.round(bmp.getHeight() * scale), true);
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.PNG, 100, bos);
            return Base64.encodeToString(bos.toByteArray(), Base64.DEFAULT);
        } catch (Exception e) {
            return "";
        }
    }

    public static Bitmap decodeBase64Image(String b64) {
        return decodeBase64ImageScaled(b64, 0);
    }

    // декод с уменьшением до maxDim по большей стороне. maxDim = 0 — как есть.
    public static Bitmap decodeBase64ImageScaled(String b64, int maxDim) {
        if (b64 == null || b64.isEmpty()) return null;
        try {
            byte[] d = Base64.decode(b64, Base64.DEFAULT);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(d, 0, d.length, o);
            int sample = 1;
            if (maxDim > 0) {
                while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= maxDim) sample *= 2;
            }
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(d, 0, d.length, o2);
        } catch (Exception e) {
            return null;
        }
    }

    // ===================== FIRESTORE СЕТЬ И КОНВЕРТЕРЫ =====================

    private static Object toFs(Object v) throws Exception {
        if (v == null || v == JSONObject.NULL) return new JSONObject().put("nullValue", JSONObject.NULL);
        if (v instanceof String) return new JSONObject().put("stringValue", v);
        if (v instanceof Boolean) return new JSONObject().put("booleanValue", v);
        if (v instanceof Integer || v instanceof Long) return new JSONObject().put("integerValue", String.valueOf(v));
        if (v instanceof Double || v instanceof Float) return new JSONObject().put("doubleValue", v);
        if (v instanceof JSONObject) {
            JSONObject m = (JSONObject) v;
            JSONObject fields = new JSONObject();
            java.util.Iterator<String> it = m.keys();
            while (it.hasNext()) {
                String k = it.next();
                fields.put(k, toFs(m.opt(k)));
            }
            return new JSONObject().put("mapValue", new JSONObject().put("fields", fields));
        }
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            JSONArray vals = new JSONArray();
            for (int i = 0; i < a.length(); i++) vals.put(toFs(a.opt(i)));
            return new JSONObject().put("arrayValue", new JSONObject().put("values", vals));
        }
        return new JSONObject().put("nullValue", JSONObject.NULL);
    }

    private static Object fromFs(Object fv) throws Exception {
        if (!(fv instanceof JSONObject)) return null;
        JSONObject o = (JSONObject) fv;
        if (o.has("stringValue")) return o.optString("stringValue");
        if (o.has("booleanValue")) return o.optBoolean("booleanValue");
        if (o.has("integerValue")) return Long.parseLong(o.optString("integerValue", "0"));
        if (o.has("doubleValue")) return o.optDouble("doubleValue");
        if (o.has("nullValue")) return null;
        if (o.has("mapValue")) {
            JSONObject inner = o.optJSONObject("mapValue");
            JSONObject fields = inner == null ? null : inner.optJSONObject("fields");
            return fieldsToPlain(fields == null ? new JSONObject() : fields);
        }
        if (o.has("arrayValue")) {
            JSONObject inner = o.optJSONObject("arrayValue");
            JSONArray vals = inner == null ? null : inner.optJSONArray("values");
            JSONArray out = new JSONArray();
            if (vals != null) for (int i = 0; i < vals.length(); i++) out.put(fromFs(vals.opt(i)));
            return out;
        }
        return null;
    }

    private static JSONObject fieldsToPlain(JSONObject fields) throws Exception {
        JSONObject out = new JSONObject();
        java.util.Iterator<String> it = fields.keys();
        while (it.hasNext()) {
            String k = it.next();
            out.put(k, fromFs(fields.opt(k)));
        }
        return out;
    }

    private static JSONObject plainToFields(JSONObject plain) throws Exception {
        JSONObject out = new JSONObject();
        java.util.Iterator<String> it = plain.keys();
        while (it.hasNext()) {
            String k = it.next();
            out.put(k, toFs(plain.opt(k)));
        }
        return out;
    }

    private static Request.Builder req(String url) {
        return new Request.Builder().url(url).header("Authorization", "Bearer " + idToken);
    }

    private static JSONObject fsGet(String path) throws Exception {
        Request r = req(FS + "/" + path).get().build();
        Response resp = http.newCall(r).execute();
        String s = resp.body() == null ? "" : resp.body().string();
        if (resp.code() == 404) return new JSONObject();
        if (!resp.isSuccessful()) throw new ApiError(extractError(s));
        JSONObject fields = new JSONObject(s).optJSONObject("fields");
        return fields == null ? new JSONObject() : fieldsToPlain(fields);
    }

    // PATCH с updateMask: меняем только перечисленные поля, остальное в документе сохраняется.
    // Без маски Firestore заменяет документ целиком — так терялись adminId каналов и подписчики.
    private static void fsSet(String path, JSONObject plain) throws Exception {
        JSONObject body = new JSONObject().put("fields", plainToFields(plain));
        StringBuilder mask = new StringBuilder();
        java.util.Iterator<String> it = plain.keys();
        while (it.hasNext()) {
            if (mask.length() > 0) mask.append("&");
            mask.append("updateMask.fieldPaths=").append(java.net.URLEncoder.encode(it.next(), "UTF-8"));
        }
        Request r = req(FS + "/" + path + (mask.length() > 0 ? "?" + mask.toString() : ""))
                .patch(RequestBody.create(JSON, body.toString())).build();
        Response resp = http.newCall(r).execute();
        String s = resp.body() == null ? "" : resp.body().string();
        if (!resp.isSuccessful()) throw new ApiError(extractError(s));
    }

    private static JSONObject fsPost(String collectionPath, JSONObject plain) throws Exception {
        JSONObject body = new JSONObject().put("fields", plainToFields(plain));
        Request r = req(FS + "/" + collectionPath).post(RequestBody.create(JSON, body.toString())).build();
        Response resp = http.newCall(r).execute();
        String s = resp.body() == null ? "" : resp.body().string();
        if (!resp.isSuccessful()) throw new ApiError(extractError(s));
        String name = new JSONObject(s).optString("name", "");
        int i = name.lastIndexOf('/');
        return new JSONObject().put("id", i >= 0 ? name.substring(i + 1) : "");
    }

    private static void fsDelete(String path) throws Exception {
        Request r = req(FS + "/" + path).delete().build();
        Response resp = http.newCall(r).execute();
        String s = resp.body() == null ? "" : resp.body().string();
        if (!resp.isSuccessful() && resp.code() != 404) throw new ApiError(extractError(s));
    }

    private static List<Object[]> fsList(String collectionPath) throws Exception {
        Request r = req(FS + "/" + collectionPath + "?pageSize=200").get().build();
        Response resp = http.newCall(r).execute();
        String s = resp.body() == null ? "" : resp.body().string();
        if (!resp.isSuccessful()) throw new ApiError(extractError(s));
        List<Object[]> out = new ArrayList<>();
        JSONArray arr = new JSONObject(s).optJSONArray("documents");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject doc = arr.getJSONObject(i);
                String name = doc.optString("name", "");
                String id = name.substring(name.lastIndexOf('/') + 1);
                JSONObject fields = doc.optJSONObject("fields");
                out.add(new Object[]{ id, fields == null ? new JSONObject() : fieldsToPlain(fields) });
            }
        }
        return out;
    }

    private static List<Object[]> fsQueryOrdered(String parentPath, String collectionId, String orderByField, boolean desc, int limit) throws Exception {
        return fsQuery(parentPath, collectionId, null, orderByField, desc ? "DESCENDING" : "ASCENDING", limit);
    }

    private static List<Object[]> fsQuery(String parentPath, String collectionId, JSONObject where, String orderByField, String direction, int limit) throws Exception {
        return fsQueryInternal(parentPath, collectionId, false, where, orderByField, direction, limit, null);
    }

    private static List<Object[]> fsQueryOrdered(String parentPath, String collectionId, String orderByField, boolean desc, int limit, String[] select) throws Exception {
        return fsQuery(parentPath, collectionId, null, orderByField, desc ? "DESCENDING" : "ASCENDING", limit, select);
    }

    private static List<Object[]> fsQuery(String parentPath, String collectionId, JSONObject where, String orderByField, String direction, int limit, String[] select) throws Exception {
        return fsQueryInternal(parentPath, collectionId, false, where, orderByField, direction, limit, select);
    }

    // collection group query: все подколлекции с этим именем у всех документов (для общих паков)
    private static List<Object[]> fsQueryGroup(String collectionId, JSONObject where, int limit) throws Exception {
        return fsQueryInternal("", collectionId, true, where, null, null, limit, null);
    }

    private static List<Object[]> fsQueryInternal(String parentPath, String collectionId, boolean allDescendants, JSONObject where, String orderByField, String direction, int limit, String[] select) throws Exception {
        JSONObject from = new JSONObject().put("collectionId", collectionId);
        if (allDescendants) from.put("allDescendants", true);
        JSONObject q = new JSONObject().put("from", new JSONArray().put(from));
        if (where != null && where.length() > 0) q.put("where", where);
        if (orderByField != null) {
            q.put("orderBy", new JSONArray().put(new JSONObject()
                    .put("field", new JSONObject().put("fieldPath", orderByField))
                    .put("direction", direction)));
        }
        if (limit > 0) q.put("limit", limit);
        // select: сервер отдаёт только перечисленные поля — тяжёлые вложения в список не попадают
        if (select != null && select.length > 0) {
            JSONArray sf = new JSONArray();
            for (String fp : select) sf.put(new JSONObject().put("fieldPath", fp));
            q.put("select", new JSONObject().put("fields", sf));
        }
        String url = FS + (parentPath.isEmpty() ? "" : "/" + parentPath) + ":runQuery";
        JSONObject body = new JSONObject().put("structuredQuery", q);
        Request r = req(url).post(RequestBody.create(JSON, body.toString())).build();
        Response resp = http.newCall(r).execute();
        String s = resp.body() == null ? "" : resp.body().string();
        if (!resp.isSuccessful()) throw new ApiError(extractError(s));
        List<Object[]> out = new ArrayList<>();
        JSONArray arr = new JSONArray(s);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null || !item.has("document")) continue;
            JSONObject doc = item.getJSONObject("document");
            String name = doc.optString("name", "");
            String id = name.substring(name.lastIndexOf('/') + 1);
            JSONObject fields = doc.optJSONObject("fields");
            out.add(new Object[]{ id, fields == null ? new JSONObject() : fieldsToPlain(fields) });
        }
        return out;
    }

    private static JSONObject postAuth(String url, JSONObject body) throws Exception {
        Request r = new Request.Builder().url(url).post(RequestBody.create(JSON, body.toString())).build();
        Response resp = http.newCall(r).execute();
        String s = resp.body() == null ? "" : resp.body().string();
        if (!resp.isSuccessful()) throw new ApiError(extractError(s));
        return new JSONObject(s);
    }

    private static String extractError(String s) {
        try {
            JSONObject root = new JSONObject(s);
            JSONObject e = root.optJSONObject("error");
            String m = e == null ? "" : e.optString("message", "");
            if (m.contains("EMAIL_EXISTS")) return "Этот ник уже занят";
            if (m.contains("EMAIL_NOT_FOUND") || m.contains("INVALID_LOGIN_CREDENTIALS") || m.contains("INVALID_PASSWORD")) return "Неверный ник или пароль";
            if (m.contains("PERMISSION_DENIED") || m.contains("insufficient permissions") || m.contains("Missing or insufficient")) return "Доступ запрещён — правила Firestore";
            if (m.contains("index")) return "Нужен индекс: " + m;
            if (m.contains("WEAK_PASSWORD")) return "Пароль слишком короткий (минимум 6 символов)";
            if (m.isEmpty()) return "Ошибка сети";
            return m;
        } catch (Exception ex) {
            return (s == null || s.isEmpty()) ? "Ошибка сети" : "Ответ сервера: " + s.substring(0, Math.min(s.length(), 200));
        }
    }

    // ===================== НАСТРОЙКИ И УДАЛЕНИЕ ГРУПП =====================

    public static void updateGroupInfo(String chatId, String title, String avatar) throws Exception {
        JSONObject f = fsGet("chats/" + chatId);
        if (!myUid.equals(f.optString("adminId", ""))) throw new ApiError("Менять группу может только админ");
        JSONObject upd = new JSONObject();
        if (title != null && !title.trim().isEmpty()) upd.put("title", title.trim());
        if (avatar != null) upd.put("avatar", avatar);
        if (upd.length() > 0) fsSet("chats/" + chatId, upd);
    }

    public static void deleteGroup(String chatId) throws Exception {
        JSONObject f = fsGet("chats/" + chatId);
        if (!myUid.equals(f.optString("adminId", ""))) throw new ApiError("Удалить группу может только админ");
        JSONObject members = f.optJSONObject("members");
        if (members != null) {
            java.util.Iterator<String> it = members.keys();
            while (it.hasNext()) {
                try { fsDelete("userChats/" + it.next() + "/chats/" + chatId); } catch (Exception ignored) {}
            }
        }
        try {
            List<String> ids = loadMessageIds(chatId);
            for (String id : ids) {
                try { fsDelete("chats/" + chatId + "/messages/" + id); } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        fsDelete("chats/" + chatId);
    }

    // ===================== ПЕРЕВОД =====================
    // Публичный эндпоинт Google Translate (client=gtx): без ключа и оплаты.
    public static String translateText(String text, String targetLang) throws Exception {
        if (text == null || text.trim().isEmpty()) return "";
        String url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl="
                + targetLang + "&dt=t&q=" + java.net.URLEncoder.encode(text, "UTF-8");
        Request r = new Request.Builder().url(url).get().build();
        Response resp = http.newCall(r).execute();
        String s = resp.body() == null ? "" : resp.body().string();
        if (!resp.isSuccessful()) throw new ApiError("Перевод недоступен (" + resp.code() + ")");
        JSONArray arr = new JSONArray(s);
        StringBuilder sb = new StringBuilder();
        JSONArray parts = arr.optJSONArray(0);
        if (parts != null) {
            for (int i = 0; i < parts.length(); i++) {
                JSONArray seg = parts.optJSONArray(i);
                if (seg != null) sb.append(seg.optString(0, ""));
            }
        }
        return sb.toString();
    }
}
