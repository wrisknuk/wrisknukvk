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
import java.util.Iterator;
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

    private static final String DB = "https://wkontakt-default-rtdb.firebaseio.com";
    private static final String FIREBASE_API_KEY = "AIzaSyAdMfOvatve4ZhWV4ty3fnWI5IeWjB83CQ";
    private static final String EMAIL_DOMAIN = "@wkontakt.app";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    // пул для параллельной догрузки постов
    private static final ExecutorService pool = Executors.newFixedThreadPool(6);

    // время жизни истории: 24 часа, как у больших соцсетей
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
        public String thumb = "";
        public List<String> images = new ArrayList<>();
        public String voice = "";
        public String audio = "";
        public String audioName = "";
        public String video = "";
        public String videoName = "";
        public String videoThumb = "";
        public String pollQuestion = "";
        public List<String> pollOptions = new ArrayList<>();
        public Map<Integer, Integer> pollCounts = new HashMap<>();
        public int myPollVote = -1;
        public String replyToId = "";
        public String replyToText = "";
        public String replyToName = "";
        public boolean edited = false;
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
        public String thumb = "";
        public List<String> images = new ArrayList<>();
        public String voice = "";
        public String audio = "";
        public String audioName = "";
        public String video = "";
        public String videoName = "";
        public String videoThumb = "";
        public String pollQuestion = "";
        public List<String> pollOptions = new ArrayList<>();
        public Map<Integer, Integer> pollCounts = new HashMap<>();
        public int myPollVote = -1;
        public Map<String, Integer> reactionCounts = new HashMap<>();
        public String myReaction = "";
        public long createdAt = 0;
        public long time = 0;
        public boolean isChannel = false;
        public String targetChatId = "";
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

    public static class ReactionInfo {
        public Map<String, Integer> counts = new HashMap<>();
        public String mine = "";
    }

    // история в индексе: только лёгкие поля, медиа лежит отдельно в /storyMedia
    public static class StoryItem {
        public String id = "";
        public String authorId = "";
        public String authorName = "";
        public String type = "photo"; // photo | video
        public long createdAt = 0;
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

    // публичные обёртки над кешем: для кружков историй и прочего UI
    public static String nameOf(String uid) { return cachedName(uid); }
    public static String avatarOf(String uid) { return cachedUserAvatar(uid); }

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
        channelAvatars.clear();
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
            if (!httpGet(DB + "/usernames/" + un + ".json?auth=" + idToken).equals("null"))
                throw new ApiError("Юзернейм @" + un + " уже занят");
            if (!httpGet(DB + "/channelHandles/" + un + ".json?auth=" + idToken).equals("null"))
                throw new ApiError("Юзернейм @" + un + " уже занят каналом");
        }
        if (!n.equals(myName) || usernameChanged) {
            writeJson("PATCH", "/users/" + myUid, new JSONObject().put("name", n).put("username", un));
        }
        if (usernameChanged) {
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

    // Список чатов одним запросом: данные денормализованы в userChats.
    // Сортировка по updatedAt (убывание): свежий чат сверху, при новом
    // сообщении чат поднимается.
    public static List<ChatItem> loadChats() throws Exception {
        JSONObject myChats = jsonGet("/userChats/" + myUid);
        List<ChatItem> out = new ArrayList<>();
        Iterator<String> it = myChats.keys();
        while (it.hasNext()) {
            String chatId = it.next();
            JSONObject e = myChats.optJSONObject(chatId);
            if (e == null) {
                // старая запись вида true — классический путь через /chats
                if (!myChats.optBoolean(chatId)) continue;
                try {
                    JSONObject f = jsonGet("/chats/" + chatId);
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
                    if (c.members.size() >= 2) {
                        String o = c.members.get(0).equals(myUid) ? c.members.get(1) : c.members.get(0);
                        c.title = cachedName(o);
                        c.avatar = cachedUserAvatar(o);
                    } else {
                        c.title = "Чат";
                    }
                    out.add(c);
                } catch (Exception ex) { /* мёртвая запись */ }
                continue;
            }
            ChatItem c = new ChatItem();
            c.id = chatId;
            c.updatedAt = e.optLong("updatedAt", e.optLong("time"));
            c.lastText = e.optString("lastText", "");
            String other = e.optString("otherUid", "");
            if (!other.isEmpty()) {
                // быстрый путь: имя и аватар уже здесь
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
                // старая денормализованная запись — классический путь, поправится при следующем сообщении
                try {
                    JSONObject f = jsonGet("/chats/" + chatId);
                    if (f.length() == 0) continue;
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
                    c.updatedAt = f.optLong("updatedAt", c.updatedAt);
                    if (c.members.size() >= 2) {
                        String o = c.members.get(0).equals(myUid) ? c.members.get(1) : c.members.get(0);
                        c.title = cachedName(o);
                        c.avatar = cachedUserAvatar(o);
                    } else {
                        c.title = "Чат";
                    }
                    out.add(c);
                } catch (Exception ex) { /* мёртвая запись */ }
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

    private static String cachedChannelAvatar(String channelId) {
        if (channelAvatars.containsKey(channelId)) return channelAvatars.get(channelId);
        try {
            JSONObject f = jsonGet("/channels/" + channelId);
            String a = f.optString("avatar", "");
            channelAvatars.put(channelId, a);
            return a;
        } catch (Exception e) {
            return "";
        }
    }

    public static String startDirectChatByUsername(String username) throws Exception {
        username = username.trim().toLowerCase();
        String s = httpGet(DB + "/usernames/" + username + ".json?auth=" + idToken);
        if (s.isEmpty() || s.equals("null")) throw new ApiError("Пользователь @" + username + " не найден");
        String otherUid = s.replace("\"", "");

        // детерминированный id: одинаковый у обоих, кто бы чат ни начал
        String a = myUid.compareTo(otherUid) < 0 ? myUid : otherUid;
        String b = myUid.compareTo(otherUid) < 0 ? otherUid : myUid;
        String chatId = "dm_" + a + "_" + b;
        long now = System.currentTimeMillis();

        writeJson("PATCH", "/chats/" + chatId, new JSONObject()
                .put("members", new JSONObject().put(myUid, true).put(otherUid, true))
                .put("updatedAt", now));

        // вычищаем ТОЛЬКО дубликаты комнат с этим же человеком.
        // Чужие чаты не трогаем — они остаются в списке на своих местах.
        JSONObject myChats = jsonGet("/userChats/" + myUid);
        List<String> dupIds = new ArrayList<>();
        Iterator<String> it = myChats.keys();
        while (it.hasNext()) {
            String oldId = it.next();
            if (oldId.equals(chatId)) continue;
            if (oldId.startsWith("dm_") && oldId.substring(3).contains(otherUid)) dupIds.add(oldId);
        }
        for (String dupId : dupIds) {
            try { writeJson("PATCH", "/userChats/" + myUid, new JSONObject().put(dupId, JSONObject.NULL)); } catch (Exception e) {}
            try { writeJson("PATCH", "/userChats/" + otherUid, new JSONObject().put(dupId, JSONObject.NULL)); } catch (Exception e) {}
            try { httpDelete("/chats/" + dupId); } catch (Exception e) {}
        }

        // сразу денормализованные записи — чат появляется в списке у обоих без первого сообщения
        writeJson("PATCH", "/userChats/" + myUid + "/" + chatId, new JSONObject()
                .put("otherUid", otherUid)
                .put("otherName", cachedName(otherUid))
                .put("otherAvatar", cachedUserAvatar(otherUid))
                .put("lastText", "")
                .put("updatedAt", now));
        writeJson("PATCH", "/userChats/" + otherUid + "/" + chatId, new JSONObject()
                .put("otherUid", myUid)
                .put("otherName", myName)
                .put("otherAvatar", myAvatar)
                .put("lastText", "")
                .put("updatedAt", now));
        return chatId;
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

    private static MsgItem parseMsg(String id, JSONObject f) {
        MsgItem m = new MsgItem();
        m.id = id;
        m.senderId = f.optString("senderId", "");
        m.senderName = cachedName(m.senderId);
        m.avatar = cachedUserAvatar(m.senderId);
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
        m.pollQuestion = f.optString("pollQuestion", "");
        m.pollOptions = parsePollOptions(f);
        m.replyToId = f.optString("replyToId", "");
        m.replyToText = f.optString("replyToText", "");
        m.replyToName = f.optString("replyToName", "");
        m.edited = f.optBoolean("edited", false);
        m.createdAt = f.optLong("createdAt");
        m.mine = m.senderId.equals(myUid);
        return m;
    }

    // Полная загрузка (первое открытие чата и кнопка ⟳)
    public static List<MsgItem> loadMessages(String chatId) throws Exception {
        String s = httpGet(DB + "/chats/" + chatId + "/messages.json?auth=" + idToken + "&orderBy=%22%24key%22&limitToLast=100");
        JSONObject obj = asObject(s);
        List<String> ids = new ArrayList<>();
        Iterator<String> it = obj.keys();
        while (it.hasNext()) ids.add(it.next());
        Collections.sort(ids);
        List<MsgItem> out = new ArrayList<>();
        for (String id : ids) out.add(parseMsg(id, obj.getJSONObject(id)));
        return out;
    }

    // Дёшево: только метка времени чата, без сообщений
    public static long chatUpdatedAt(String chatId) throws Exception {
        JSONObject f = jsonGet("/chats/" + chatId);
        return f.optLong("updatedAt");
    }

    // Дёшево: только список идентификаторов сообщений (для отслеживания удалений)
    public static List<String> loadMessageIds(String chatId) throws Exception {
        String s = httpGet(DB + "/chats/" + chatId + "/messages.json?auth=" + idToken + "&shallow=true");
        JSONObject obj = asObject(s);
        List<String> out = new ArrayList<>();
        Iterator<String> it = obj.keys();
        while (it.hasNext()) out.add(it.next());
        return out;
    }

    // Инкрементально: только сообщения СТРОЖЕ afterKey (по идентификатору)
    public static List<MsgItem> loadNewMessages(String chatId, String afterKey) throws Exception {
        if (afterKey == null) afterKey = "";
        String s = httpGet(DB + "/chats/" + chatId + "/messages.json?auth=" + idToken
                + "&orderBy=%22%24key%22&startAt=%22" + afterKey + "%22&limitToFirst=100");
        JSONObject obj = asObject(s);
        List<String> ids = new ArrayList<>();
        Iterator<String> it = obj.keys();
        while (it.hasNext()) ids.add(it.next());
        Collections.sort(ids);
        List<MsgItem> out = new ArrayList<>();
        for (String id : ids) out.add(parseMsg(id, obj.getJSONObject(id)));
        return out;
    }

    // otherUid из детерминированного id dm-чата
    private static String otherUidOf(String chatId) {
        if (chatId == null || !chatId.startsWith("dm_")) return "";
        String rest = chatId.substring(3);
        int i = rest.indexOf('_');
        if (i <= 0) return "";
        String a = rest.substring(0, i), b = rest.substring(i + 1);
        return a.equals(myUid) ? b : (b.equals(myUid) ? a : "");
    }

    public static void sendMessage(String chatId, String text, String image) throws Exception {
        List<String> imgs = new ArrayList<>();
        if (image != null && !image.isEmpty()) imgs.add(image);
        sendMessage(chatId, text, imgs, null, null, null, null, null, "", "", "", "");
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
        return sendMessage(chatId, text, images, voice, audio, audioName, pollQuestion, pollOptions, replyToId, replyToText, replyToName, thumb, null, null, null);
    }

    // полная отправка: фото (до 6), голос, аудио, опрос, ответ-цитата, видео
    public static String sendMessage(String chatId, String text, List<String> images, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions, String replyToId, String replyToText, String replyToName, String thumb, String video, String videoName, String videoThumb) throws Exception {
        if (text == null) text = "";
        final boolean hasVoice = voice != null && !voice.isEmpty();
        final boolean hasAudio = audio != null && !audio.isEmpty();
        final boolean hasVideo = video != null && !video.isEmpty();
        final boolean hasPoll = pollQuestion != null && !pollQuestion.isEmpty()
                && pollOptions != null && pollOptions.size() >= 2;
        final boolean hasReply = replyToId != null && !replyToId.isEmpty();
        final JSONArray imgsArr = new JSONArray();
        String firstImg = "";
        if (images != null) {
            for (String s : images) {
                if (s == null || s.isEmpty()) continue;
                imgsArr.put(s);
                if (firstImg.isEmpty()) firstImg = s;
            }
        }
        final long now = System.currentTimeMillis();
        JSONObject fields = new JSONObject()
                .put("text", text)
                .put("senderId", myUid)
                .put("createdAt", now);
        if (imgsArr.length() > 0) {
            fields.put("images", imgsArr);
            fields.put("image", firstImg); // совместимость со старыми сборками
        }
        if (thumb != null && !thumb.isEmpty() && imgsArr.length() > 0) fields.put("thumb", thumb);
        if (hasVoice) fields.put("voice", voice);
        if (hasAudio) {
            fields.put("audio", audio);
            fields.put("audioName", audioName == null ? "" : audioName);
        }
        if (hasVideo) {
            fields.put("video", video);
            fields.put("videoName", videoName == null ? "" : videoName);
            if (videoThumb != null && !videoThumb.isEmpty()) fields.put("videoThumb", videoThumb);
        }
        if (hasPoll) {
            JSONArray po = new JSONArray();
            for (String s : pollOptions) po.put(s);
            fields.put("pollQuestion", pollQuestion);
            fields.put("pollOptions", po);
        }
        if (hasReply) {
            String rt = replyToText == null ? "" : replyToText;
            if (rt.length() > 120) rt = rt.substring(0, 120) + "…";
            fields.put("replyToId", replyToId)
                  .put("replyToText", rt)
                  .put("replyToName", replyToName == null ? "" : replyToName);
        }

        // превью без картинки — список чатов не будет таскать фото при каждом открытии
        String previewTmp = text;
        if (previewTmp.isEmpty() && hasPoll) previewTmp = "📊 " + pollQuestion;
        if (previewTmp.isEmpty() && hasVoice) previewTmp = "Голосовое сообщение";
        if (previewTmp.isEmpty() && hasVideo) previewTmp = "Видео";
        if (previewTmp.isEmpty() && hasAudio) previewTmp = "Аудио: " + (audioName == null || audioName.isEmpty() ? "файл" : audioName);
        if (previewTmp.isEmpty() && imgsArr.length() > 1) previewTmp = "Фото (" + imgsArr.length() + ")";
        if (previewTmp.isEmpty() && imgsArr.length() == 1) previewTmp = "Фото";
        final String preview = previewTmp; // final-копия для лямбд

        // денормализация списка чатов: патчим userChats обоих участников.
        // updatedAt поднимает чат на верх списка при каждом новом сообщении.
        final String other = otherUidOf(chatId);
        JSONObject myEntry = new JSONObject()
                .put("otherUid", other)
                .put("otherName", cachedName(other))
                .put("otherAvatar", cachedUserAvatar(other))
                .put("lastText", preview)
                .put("updatedAt", now);

        // четыре запроса летят параллельно, а не друг за другом
        final JSONObject[] resp = new JSONObject[1];
        final Exception[] err = new Exception[4];
        Thread t1 = new Thread(() -> { try { resp[0] = writeJson("POST", "/chats/" + chatId + "/messages", fields); } catch (Exception e) { err[0] = e; } });
        Thread t2 = new Thread(() -> { try { writeJson("PATCH", "/chats/" + chatId, new JSONObject()
                .put("lastMessage", new JSONObject().put("text", preview).put("senderId", myUid))
                .put("updatedAt", now)); } catch (Exception e) { err[1] = e; } });
        Thread t3 = new Thread(() -> { try { writeJson("PATCH", "/userChats/" + myUid + "/" + chatId, myEntry); } catch (Exception e) { err[2] = e; } });
        Thread t4 = new Thread(() -> {
            if (other.isEmpty()) return;
            try {
                writeJson("PATCH", "/userChats/" + other + "/" + chatId, new JSONObject()
                        .put("otherUid", myUid)
                        .put("otherName", myName)
                        .put("otherAvatar", myAvatar)
                        .put("lastText", preview)
                        .put("updatedAt", now));
            } catch (Exception e) { err[3] = e; }
        });
        t1.start(); t2.start(); t3.start(); t4.start();
        try { t1.join(); } catch (InterruptedException ignored) {}
        try { t2.join(); } catch (InterruptedException ignored) {}
        try { t3.join(); } catch (InterruptedException ignored) {}
        try { t4.join(); } catch (InterruptedException ignored) {}
        if (err[0] != null) throw err[0];
        if (err[1] != null) throw err[1];
        if (err[2] != null) throw err[2];
        if (err[3] != null) throw err[3];
        return resp[0] == null ? "" : resp[0].optString("name", "");
    }

    public static void deleteMessage(String chatId, String msgId) throws Exception {
        httpDelete("/chats/" + chatId + "/messages/" + msgId);
        try { httpDelete("/pollVotes/" + chatId + "/" + msgId); } catch (Exception ignored) {}
    }

    // правка своего сообщения: перезаписываем текст, ставим пометку
    public static void editMessage(String chatId, String msgId, String newText) throws Exception {
        writeJson("PATCH", "/chats/" + chatId + "/messages/" + msgId,
                new JSONObject().put("text", newText == null ? "" : newText).put("edited", true));
    }

    // ===================== ИСТОРИИ =====================

    // публикация: сначала медиа (получаем push-id), потом лёгкий индекс.
    // Если приложение умрёт между шагами — останется мусор в storyMedia без
    // записи в индексе, который никто не увидит; обратное сломало бы кружочки.
    public static void publishStory(String type, String media, String thumb) throws Exception {
        if (media == null || media.isEmpty()) throw new ApiError("Пустая история");
        if (!"photo".equals(type) && !"video".equals(type)) type = "photo";
        JSONObject m = new JSONObject().put("media", media);
        if (thumb != null && !thumb.isEmpty()) m.put("thumb", thumb);
        JSONObject resp = writeJson("POST", "/storyMedia", m);
        String id = resp.optString("name", "");
        if (id.isEmpty()) throw new ApiError("Не удалось сохранить историю");
        writeJson("PUT", "/stories/" + id, new JSONObject()
                .put("authorId", myUid)
                .put("authorName", myName)
                .put("type", type)
                .put("createdAt", System.currentTimeMillis()));
    }

    // лёгкий индекс одним GET: id, автор, тип, время. Просроченные (>24ч)
    // вычищаем тут же, молча — серверного крона у нас нет, чистит первый клиент.
    public static List<StoryItem> loadStoryIndex() throws Exception {
        JSONObject obj = jsonGet("/stories");
        long now = System.currentTimeMillis();
        List<StoryItem> out = new ArrayList<>();
        List<String> expired = new ArrayList<>();
        Iterator<String> it = obj.keys();
        while (it.hasNext()) {
            String id = it.next();
            JSONObject f = obj.optJSONObject(id);
            if (f == null) { expired.add(id); continue; }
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
            try { httpDelete("/stories/" + id); } catch (Exception ignored) {}
            try { httpDelete("/storyMedia/" + id); } catch (Exception ignored) {}
        }
        return out;
    }

    // медиа истории грузим только в момент просмотра: [полное медиа, миниатюра]
    public static String[] loadStoryMedia(String storyId) throws Exception {
        JSONObject f = jsonGet("/storyMedia/" + storyId);
        return new String[]{ f.optString("media", ""), f.optString("thumb", "") };
    }

    // ===================== ОПРОСЫ =====================

    // один запрос на весь scope: msgId → (вариант → количество)
    public static Map<String, Map<Integer, Integer>> loadAllPollVotes(String scopeId) throws Exception {
        JSONObject obj = jsonGet("/pollVotes/" + scopeId);
        Map<String, Map<Integer, Integer>> out = new HashMap<>();
        Iterator<String> msgIt = obj.keys();
        while (msgIt.hasNext()) {
            String msgId = msgIt.next();
            JSONObject per = obj.optJSONObject(msgId);
            if (per == null) continue;
            Map<Integer, Integer> counts = new HashMap<>();
            Iterator<String> u = per.keys();
            while (u.hasNext()) {
                String uid = u.next();
                int opt = per.optInt(uid, -1);
                if (opt < 0) continue; // мусор от старой схемы игнорируем
                Integer c = counts.get(opt);
                counts.put(opt, (c == null ? 0 : c) + 1);
            }
            out.put(msgId, counts);
        }
        return out;
    }

    // один запрос на весь scope: msgId → мой вариант
    public static Map<String, Integer> loadMyPollVotes(String scopeId) throws Exception {
        JSONObject obj = jsonGet("/pollVotes/" + scopeId);
        Map<String, Integer> out = new HashMap<>();
        Iterator<String> msgIt = obj.keys();
        while (msgIt.hasNext()) {
            String msgId = msgIt.next();
            JSONObject per = obj.optJSONObject(msgId);
            if (per != null && per.has(myUid)) out.put(msgId, per.optInt(myUid, -1));
        }
        return out;
    }

    public static Map<Integer, Integer> loadPollCounts(String scopeId, String msgId) throws Exception {
        JSONObject obj = jsonGet("/pollVotes/" + scopeId + "/" + msgId);
        Map<Integer, Integer> out = new HashMap<>();
        Iterator<String> it = obj.keys();
        while (it.hasNext()) {
            String uid = it.next();
            int opt = obj.optInt(uid, -1);
            if (opt < 0) continue;
            Integer c = out.get(opt);
            out.put(opt, (c == null ? 0 : c) + 1);
        }
        return out;
    }

    public static int loadMyPollVote(String scopeId, String msgId) throws Exception {
        JSONObject obj = jsonGet("/pollVotes/" + scopeId + "/" + msgId);
        return obj.optInt(myUid, -1);
    }

    // один голос на человека: тап по другому варианту перезаписывает прежний голос
    public static void votePoll(String scopeId, String msgId, int optIdx) throws Exception {
        int my = -1;
        try { my = loadMyPollVote(scopeId, msgId); } catch (Exception ignored) {}
        if (my == optIdx) return;
        writeRaw("PUT", "/pollVotes/" + scopeId + "/" + msgId + "/" + myUid, String.valueOf(optIdx));
    }

    // ===================== РЕАКЦИИ =====================

    // один запрос на весь scope: postId → агрегат (счётчики + моя реакция)
    public static Map<String, ReactionInfo> loadAllReactions(String scopeId) throws Exception {
        JSONObject obj = jsonGet("/reactions/" + scopeId);
        Map<String, ReactionInfo> out = new HashMap<>();
        Iterator<String> pIt = obj.keys();
        while (pIt.hasNext()) {
            String postId = pIt.next();
            JSONObject per = obj.optJSONObject(postId);
            if (per == null) continue;
            ReactionInfo r = new ReactionInfo();
            Iterator<String> eIt = per.keys();
            while (eIt.hasNext()) {
                String emoji = eIt.next();
                JSONObject uids = per.optJSONObject(emoji);
                if (uids == null) continue;
                r.counts.put(emoji, uids.length());
                if (uids.has(myUid)) r.mine = emoji;
            }
            out.put(postId, r);
        }
        return out;
    }

    public static ReactionInfo loadReactions(String scopeId, String postId) throws Exception {
        JSONObject obj = jsonGet("/reactions/" + scopeId + "/" + postId);
        ReactionInfo r = new ReactionInfo();
        Iterator<String> it = obj.keys();
        while (it.hasNext()) {
            String emoji = it.next();
            JSONObject uids = obj.optJSONObject(emoji);
            if (uids == null) continue;
            r.counts.put(emoji, uids.length());
            if (uids.has(myUid)) r.mine = emoji;
        }
        return r;
    }

    public static void toggleReaction(String scopeId, String postId, String emoji) throws Exception {
        ReactionInfo r = loadReactions(scopeId, postId);
        if (emoji.equals(r.mine)) {
            httpDelete("/reactions/" + scopeId + "/" + postId + "/" + emoji + "/" + myUid);
        } else {
            if (!r.mine.isEmpty()) {
                try { httpDelete("/reactions/" + scopeId + "/" + postId + "/" + r.mine + "/" + myUid); } catch (Exception ignored) {}
            }
            writeJson("PUT", "/reactions/" + scopeId + "/" + postId + "/" + emoji + "/" + myUid,
                    new JSONObject().put("v", true));
        }
    }

    // ===================== СТЕНА =====================

    // старые перегрузки для совместимости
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

    // полная публикация на стене: фото (до 6), голос, аудио, опрос, видео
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
                .put("authorId", myUid)
                .put("authorName", myName)
                .put("text", text == null ? "" : text)
                .put("createdAt", now);
        if (imgsArr.length() > 0) {
            fields.put("images", imgsArr);
            fields.put("image", firstImg); // совместимость со старыми сборками
        }
        if (thumb != null && !thumb.isEmpty() && imgsArr.length() > 0) fields.put("thumb", thumb);
        if (voice != null && !voice.isEmpty()) fields.put("voice", voice);
        if (audio != null && !audio.isEmpty()) {
            fields.put("audio", audio);
            fields.put("audioName", audioName == null ? "" : audioName);
        }
        if (hasPoll) {
            JSONArray po = new JSONArray();
            for (String s : pollOptions) po.put(s);
            fields.put("pollQuestion", pollQuestion);
            fields.put("pollOptions", po);
        }
        if (video != null && !video.isEmpty()) {
            fields.put("video", video);
            fields.put("videoName", videoName == null ? "" : videoName);
            if (videoThumb != null && !videoThumb.isEmpty()) fields.put("videoThumb", videoThumb);
        }
        JSONObject resp = writeJson("POST", "/posts", fields);
        String id = resp.optString("name", "");
        if (!id.isEmpty()) writeJson("PATCH", "/userPosts/" + myUid, new JSONObject().put(id, true));
    }

    public static List<PostItem> loadMyWall() throws Exception {
        return loadUserWall(myUid);
    }

    // параллельная догрузка постов: пул из 6 потоков вместо очереди по одному
    public static List<PostItem> loadUserWall(String uid) throws Exception {
        JSONObject idx = jsonGet("/userPosts/" + uid);
        List<String> ids = new ArrayList<>();
        Iterator<String> it = idx.keys();
        while (it.hasNext()) ids.add(it.next());
        Collections.sort(ids, Collections.reverseOrder());
        if (ids.size() > 50) ids = ids.subList(0, 50);

        final Map<String, JSONObject> raw = new HashMap<>();
        final Object lock = new Object();
        List<java.util.concurrent.Future<?>> fs = new ArrayList<>();
        for (final String id : ids) {
            fs.add(pool.submit(() -> {
                try {
                    JSONObject f = jsonGet("/posts/" + id);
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

    public static void deleteWallPost(String postId) throws Exception {
        httpDelete("/posts/" + postId);
        httpDelete("/userPosts/" + myUid + "/" + postId);
    }

    public static List<PostItem> loadRecommendations() throws Exception {
        String s = httpGet(DB + "/posts.json?auth=" + idToken + "&orderBy=%22%24key%22&limitToLast=30");
        JSONObject obj = asObject(s);
        List<String> ids = new ArrayList<>();
        Iterator<String> it = obj.keys();
        while (it.hasNext()) ids.add(it.next());
        Collections.sort(ids, Collections.reverseOrder());
        List<PostItem> out = new ArrayList<>();
        for (String id : ids) out.add(parsePost(id, obj.getJSONObject(id)));
        Collections.sort(out, (a, b) -> Long.compare(b.createdAt, a.createdAt));
        return out;
    }

    private static PostItem parsePost(String id, JSONObject f) {
        PostItem p = new PostItem();
        p.id = id;
        p.authorId = f.optString("authorId", "");
        p.authorName = f.optString("authorName", "");
        if (p.authorName.isEmpty()) p.authorName = cachedName(p.authorId);
        p.author = p.authorName;
        p.authorTitle = p.authorName;
        p.authorAvatar = cachedUserAvatar(p.authorId);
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
            // аватар — из канала, а не из профиля владельца; fallback на владельца, если у канала фото нет
            String chAv = cachedChannelAvatar(p.channelId);
            if (!chAv.isEmpty()) p.authorAvatar = chAv;
        }
        return p;
    }

    // ===================== КАНАЛЫ =====================

    public static String createChannel(String name, String about) throws Exception {
        long now = System.currentTimeMillis();
        JSONObject resp = writeJson("POST", "/channels", new JSONObject()
                .put("name", name)
                .put("about", about == null ? "" : about)
                .put("adminId", myUid)
                .put("createdAt", now));
        String id = resp.optString("name", "");
        if (!id.isEmpty()) writeJson("PATCH", "/userChannels/" + myUid, new JSONObject().put(id, true));
        return id;
    }

    public static ChannelItem loadChannel(String channelId) throws Exception {
        JSONObject f = jsonGet("/channels/" + channelId);
        ChannelItem c = new ChannelItem();
        c.id = channelId;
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
        channelNames.put(channelId, c.name);
        channelAvatars.put(channelId, c.avatar);
        return c;
    }

    public static void subscribeChannel(String channelId) throws Exception {
        writeJson("PATCH", "/channels/" + channelId + "/subscribers", new JSONObject().put(myUid, true));
    }

    public static void unsubscribeChannel(String channelId) throws Exception {
        writeJson("PATCH", "/channels/" + channelId + "/subscribers", new JSONObject().put(myUid, JSONObject.NULL));
    }

    // ===================== НИКИ И НАСТРОЙКИ КАНАЛОВ =====================

    public static boolean isHandleTaken(String handle) throws Exception {
        handle = handle.trim().toLowerCase();
        if (httpGet(DB + "/usernames/" + handle + ".json?auth=" + idToken).length() > 4) return true;
        return !httpGet(DB + "/channelHandles/" + handle + ".json?auth=" + idToken).equals("null");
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
            writeJson("PUT", "/channelHandles/" + h, new JSONObject().put("channelId", id));
            writeJson("PATCH", "/channels/" + id, new JSONObject().put("handle", h));
        }
        return id;
    }

    public static void updateChannelInfo(String channelId, String name, String about) throws Exception {
        JSONObject ch = jsonGet("/channels/" + channelId);
        if (!myUid.equals(ch.optString("adminId", ""))) throw new ApiError("Только владелец может менять канал");
        JSONObject upd = new JSONObject();
        if (name != null && !name.isEmpty()) upd.put("name", name);
        if (about != null) upd.put("about", about);
        if (upd.length() > 0) writeJson("PATCH", "/channels/" + channelId, upd);
        channelNames.put(channelId, name == null ? "" : name);
    }

    public static void updateChannelHandle(String channelId, String handle) throws Exception {
        String h = (handle == null) ? "" : handle.trim().toLowerCase();
        JSONObject ch = jsonGet("/channels/" + channelId);
        if (!myUid.equals(ch.optString("adminId", ""))) throw new ApiError("Только владелец может менять ник канала");
        String old = ch.optString("handle", "");
        if (!h.isEmpty() && !h.equals(old)) validateHandle(h);
        if (!old.isEmpty() && !old.equals(h)) httpDelete("/channelHandles/" + old);
        if (!h.isEmpty()) {
            writeJson("PUT", "/channelHandles/" + h, new JSONObject().put("channelId", channelId));
            writeJson("PATCH", "/channels/" + channelId, new JSONObject().put("handle", h));
        }
    }

    public static void updateChannelAvatar(String channelId, String b64) throws Exception {
        JSONObject ch = jsonGet("/channels/" + channelId);
        if (!myUid.equals(ch.optString("adminId", ""))) throw new ApiError("Только владелец может менять фото канала");
        writeJson("PATCH", "/channels/" + channelId, new JSONObject().put("avatar", b64 == null ? "" : b64));
        channelAvatars.put(channelId, b64 == null ? "" : b64);
    }

    public static ChannelItem findChannelByHandle(String handle) throws Exception {
        handle = handle.trim().toLowerCase().replaceFirst("^@", "");
        String s = httpGet(DB + "/channelHandles/" + handle + ".json?auth=" + idToken);
        if (s.equals("null") || s.isEmpty()) throw new ApiError("Канал @" + handle + " не найден");
        String channelId = new JSONObject(s).optString("channelId", "");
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

    // полная публикация в канале: фото (до 6), голос, аудио, опрос, видео
    public static void publishChannelPost(String channelId, String channelName, String text, List<String> images, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions, String thumb, String video, String videoName, String videoThumb) throws Exception {
        JSONObject ch = jsonGet("/channels/" + channelId);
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
                .put("authorId", myUid)
                .put("authorName", author)
                .put("channelName", author)
                .put("text", text == null ? "" : text)
                .put("createdAt", now)
                .put("channelId", channelId);
        if (imgsArr.length() > 0) {
            fields.put("images", imgsArr);
            fields.put("image", firstImg); // совместимость со старыми сборками
        }
        if (thumb != null && !thumb.isEmpty() && imgsArr.length() > 0) fields.put("thumb", thumb);
        if (voice != null && !voice.isEmpty()) fields.put("voice", voice);
        if (audio != null && !audio.isEmpty()) {
            fields.put("audio", audio);
            fields.put("audioName", audioName == null ? "" : audioName);
        }
        if (hasPoll) {
            JSONArray po = new JSONArray();
            for (String s : pollOptions) po.put(s);
            fields.put("pollQuestion", pollQuestion);
            fields.put("pollOptions", po);
        }
        if (video != null && !video.isEmpty()) {
            fields.put("video", video);
            fields.put("videoName", videoName == null ? "" : videoName);
            if (videoThumb != null && !videoThumb.isEmpty()) fields.put("videoThumb", videoThumb);
        }
        JSONObject resp = writeJson("POST", "/channelPosts/" + channelId, fields);
        String id = resp.optString("name", "");
        if (!id.isEmpty()) writeJson("PUT", "/posts/" + id, fields);
    }

    public static List<ChannelItem> loadChannels() throws Exception {
        JSONObject obj = jsonGet("/channels");
        List<ChannelItem> out = new ArrayList<>();
        Iterator<String> it = obj.keys();
        while (it.hasNext()) {
            String id = it.next();
            JSONObject f = obj.getJSONObject(id);
            ChannelItem c = new ChannelItem();
            c.id = id;
            c.name = f.optString("name", "");
            c.about = f.optString("about", "");
            c.handle = f.optString("handle", "");
            c.avatar = f.optString("avatar", "");
            c.adminId = f.optString("adminId", "");
            c.adminName = cachedName(c.adminId);
            c.createdAt = f.optLong("createdAt");
            c.mine = c.adminId.equals(myUid);
            JSONObject subs = f.optJSONObject("subscribers");
            if (subs != null) {
                c.subscribers = subs.length();
                c.subscribed = subs.has(myUid);
            }
            channelNames.put(id, c.name);
            channelAvatars.put(id, c.avatar);
            out.add(c);
        }
        Collections.sort(out, (a, b) -> Long.compare(a.createdAt, b.createdAt));
        return out;
    }

    public static List<PostItem> loadChannelPosts(String channelId) throws Exception {
        JSONObject chObj = jsonGet("/channels/" + channelId);
        String chName = chObj.optString("name", "");
        if (!chName.isEmpty()) channelNames.put(channelId, chName);
        String chAvatar = chObj.optString("avatar", "");
        channelAvatars.put(channelId, chAvatar);
        JSONObject obj = jsonGet("/channelPosts/" + channelId);
        List<String> ids = new ArrayList<>();
        Iterator<String> it = obj.keys();
        while (it.hasNext()) ids.add(it.next());
        Collections.sort(ids, Collections.reverseOrder());
        if (ids.size() > 30) ids = ids.subList(0, 30);
        List<PostItem> out = new ArrayList<>();
        for (String id : ids) {
            JSONObject f = obj.getJSONObject(id);
            PostItem p = new PostItem();
            p.id = id;
            p.authorId = f.optString("authorId", "");
            String name = chName;
            if (name.isEmpty()) name = f.optString("channelName", "");
            if (name.isEmpty()) name = f.optString("authorName", "");
            p.authorName = name;
            p.author = name;
            p.authorTitle = name;
            p.authorAvatar = chAvatar;
            p.channelId = channelId;
            p.channelName = name;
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
            p.isChannel = true;
            p.targetChatId = channelId;
            out.add(p);
        }
        return out;
    }

    public static void deleteChannelPost(String channelId, String postId) throws Exception {
        writeJson("PATCH", "/posts", new JSONObject().put(postId, JSONObject.NULL));
        writeJson("PATCH", "/channelPosts/" + channelId, new JSONObject().put(postId, JSONObject.NULL));
    }

    // ===================== ВРЕМЯ И ДАТА =====================

    // «11:20» сегодня, «Вчера, 22:41», «3 дек, 18:05», «3 дек 2024, 18:05» для прошлого года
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

    // пара для постов/сообщений: [полное фото 720px, миниатюра 180px]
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

    public static Bitmap decodeBase64Image(String b64) {
        if (b64 == null || b64.isEmpty()) return null;
        try {
            byte[] d = Base64.decode(b64, Base64.DEFAULT);
            return BitmapFactory.decodeByteArray(d, 0, d.length);
        } catch (Exception e) {
            return null;
        }
    }

    // ===================== СЕТЬ И HELPERS =====================

    private static String httpGet(String url) throws Exception {
        Request req = new Request.Builder().url(url).get().build();
        Response r = http.newCall(req).execute();
        String s = r.body() == null ? "" : r.body().string();
        if (!r.isSuccessful()) throw new ApiError(extractError(s));
        return s;
    }

    private static void httpDelete(String path) throws Exception {
        Request req = new Request.Builder().url(DB + path + ".json?auth=" + idToken).delete().build();
        Response r = http.newCall(req).execute();
        String s = r.body() == null ? "" : r.body().string();
        if (!r.isSuccessful()) throw new ApiError(extractError(s));
    }

    private static void writeRaw(String method, String path, String body) throws Exception {
        Request.Builder b = new Request.Builder().url(DB + path + ".json?auth=" + idToken);
        if (method.equals("PUT")) b.put(RequestBody.create(JSON, body));
        else if (method.equals("PATCH")) b.patch(RequestBody.create(JSON, body));
        else b.post(RequestBody.create(JSON, body));
        Response r = http.newCall(b.build()).execute();
        String s = r.body() == null ? "" : r.body().string();
        if (!r.isSuccessful()) throw new ApiError(extractError(s));
    }

    private static JSONObject jsonGet(String path) throws Exception {
        return asObject(httpGet(DB + path + ".json?auth=" + idToken));
    }

    private static JSONObject writeJson(String method, String path, JSONObject body) throws Exception {
        Request.Builder b = new Request.Builder().url(DB + path + ".json?auth=" + idToken);
        if (method.equals("PUT")) b.put(RequestBody.create(JSON, body.toString()));
        else if (method.equals("PATCH")) b.patch(RequestBody.create(JSON, body.toString()));
        else b.post(RequestBody.create(JSON, body.toString()));
        Response r = http.newCall(b.build()).execute();
        String s = r.body() == null ? "" : r.body().string();
        if (!r.isSuccessful()) throw new ApiError(extractError(s));
        return asObject(s);
    }

    private static JSONObject postAuth(String url, JSONObject body) throws Exception {
        Request req = new Request.Builder().url(url).post(RequestBody.create(JSON, body.toString())).build();
        Response r = http.newCall(req).execute();
        String s = r.body() == null ? "" : r.body().string();
        if (!r.isSuccessful()) throw new ApiError(extractError(s));
        return new JSONObject(s);
    }

    private static JSONObject asObject(String s) throws Exception {
        if (s == null || s.isEmpty() || s.equals("null")) return new JSONObject();
        return new JSONObject(s);
    }

    private static String extractError(String s) {
        try {
            String e = new JSONObject(s).optString("error", "");
            if (e.contains("EMAIL_EXISTS")) return "Этот ник уже занят";
            if (e.contains("EMAIL_NOT_FOUND") || e.contains("INVALID_LOGIN_CREDENTIALS") || e.contains("INVALID_PASSWORD")) return "Неверный ник или пароль";
            if (e.contains("PERMISSION_DENIED")) return "Доступ запрещён";
            if (e.contains("WEAK_PASSWORD")) return "Пароль слишком короткий (минимум 6 символов)";
            if (e.isEmpty()) return "Ошибка сети";
            return e;
        } catch (Exception ex) {
            return "Ошибка сети";
        }
    }
}
