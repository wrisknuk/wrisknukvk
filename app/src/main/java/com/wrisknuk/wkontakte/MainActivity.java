package com.wrisknuk.wkontakte;

import android.Manifest;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

public class MainActivity extends AppCompatActivity {
    private static final int REQ_WALL_PHOTO = 101;
    private static final int REQ_AVATAR_PHOTO = 102;
    private static final int REQ_CHANNEL_PHOTO = 103;
    private static final int REQ_CHANNEL_AVATAR = 104;
    private static final int REQ_CHANNEL_AUDIO = 401;
    private static final int REQ_MIC = 301;
    private static final int MAX_PHOTOS = 6;
    private static final long MAX_AUDIO_BYTES = 6L * 1024 * 1024; // 6 МБ
    private static final String[] REACTIONS = {"👍", "❤️", "🔥", "😂", "😮"};

    private DrawerLayout drawer;
    private TextView tvTopTitle, tvDrawerName, tvDrawerUser, tvWallPhotoState, tvChannelPhotoState;
    private TextView tvOtherName, tvOtherUser, tvOtherStatus;
    private ImageView ivDrawerAvatar, ivProfileAvatar, ivOtherAvatar;
    private View viewProfile, viewMessages, viewRecs, viewChannels, viewUserProfile, viewAbout;
    private List<PikApi.ChatItem> chats = new ArrayList<>();
    private List<PikApi.ChannelItem> channels = new ArrayList<>();
    private ListView lvDialogs, lvWall, lvRecs, lvChannels, lvOtherWall;
    private EditText etSearchUser, etStatus, etWallPost;
    private String pendingWallImage = null;

    // вложения публикации канала
    private final List<String> pendingChannelImages = new ArrayList<>();
    private String pendingChannelVoice = null;
    private String pendingChannelAudio = null;
    private String pendingChannelAudioName = "";
    private String pendingChannelPollQuestion = null;
    private List<String> pendingChannelPollOptions = null;
    private TextView tvChannelAttachState = null; // живёт, пока открыт диалог публикации
    private Button btnClipInDialog = null;       // скрепка внутри диалога

    private PostAdapter wallAdapter, recsAdapter, channelPostsAdapter, otherWallAdapter;

    private String currentChannelId = null;
    private String currentChannelName = null;
    private String currentChannelHandle = null;
    private String currentChannelAvatar = null;
    private String pendingAvatarChannelId = null;
    private boolean inChannelView = false;
    private boolean currentSubscribed = false;
    private String currentSection = "messages";
    private String prevSection = "messages";

    // запись голоса (каналы)
    private MediaRecorder recorder;
    private String voicePath;
    private boolean recording = false;
    // воспроизведение (лента и каналы)
    private MediaPlayer player;
    private String playingId = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        drawer = findViewById(R.id.drawerLayout);
        tvTopTitle = findViewById(R.id.tvTopTitle);
        tvDrawerName = findViewById(R.id.tvDrawerName);
        tvDrawerUser = findViewById(R.id.tvDrawerUser);
        ivDrawerAvatar = findViewById(R.id.ivDrawerAvatar);
        ivProfileAvatar = findViewById(R.id.ivProfileAvatar);
        viewProfile = findViewById(R.id.viewProfile);
        viewMessages = findViewById(R.id.viewMessages);
        viewRecs = findViewById(R.id.viewRecs);
        viewChannels = findViewById(R.id.viewChannels);
        viewUserProfile = findViewById(R.id.viewUserProfile);
        viewAbout = findViewById(R.id.viewAbout);
        lvDialogs = findViewById(R.id.lvDialogs);
        lvWall = findViewById(R.id.lvWall);
        lvRecs = findViewById(R.id.lvRecs);
        lvChannels = findViewById(R.id.lvChannels);
        lvOtherWall = findViewById(R.id.lvOtherWall);
        etSearchUser = findViewById(R.id.etSearchUser);
        etStatus = findViewById(R.id.etStatus);
        etWallPost = findViewById(R.id.etWallPost);
        tvWallPhotoState = findViewById(R.id.tvWallPhotoState);
        tvChannelPhotoState = findViewById(R.id.tvChannelPhotoState);
        tvOtherName = findViewById(R.id.tvOtherName);
        tvOtherUser = findViewById(R.id.tvOtherUser);
        tvOtherStatus = findViewById(R.id.tvOtherStatus);
        ivOtherAvatar = findViewById(R.id.ivOtherAvatar);

        findViewById(R.id.btnMenu).setOnClickListener(v -> {
            if (drawer != null) drawer.openDrawer(Gravity.LEFT);
        });
        findViewById(R.id.navMessages).setOnClickListener(v -> { drawer.closeDrawers(); showSection("messages"); });
        findViewById(R.id.navProfile).setOnClickListener(v -> { drawer.closeDrawers(); showSection("profile"); });
        findViewById(R.id.navRecs).setOnClickListener(v -> { drawer.closeDrawers(); showSection("recs"); });
        findViewById(R.id.navChannels).setOnClickListener(v -> { drawer.closeDrawers(); showSection("channels"); });
        findViewById(R.id.navAbout).setOnClickListener(v -> { drawer.closeDrawers(); showSection("about"); });
        findViewById(R.id.navLogout).setOnClickListener(v -> {
            getSharedPreferences("wk_auth", MODE_PRIVATE).edit().clear().apply();
            startActivity(new Intent(this, LoginActivity.class));
            finish();
        });

        findViewById(R.id.btnRefreshChats).setOnClickListener(v -> loadChats());
        findViewById(R.id.btnStartChat).setOnClickListener(v -> startNewChat());
        findViewById(R.id.btnRefreshRecs).setOnClickListener(v -> loadRecs());
        findViewById(R.id.btnCreateChannel).setOnClickListener(v -> showCreateChannelDialog());
        findViewById(R.id.btnChannelBack).setOnClickListener(v -> showChannelList());
        findViewById(R.id.btnChannelPost).setOnClickListener(v -> showChannelPostDialog());
        findViewById(R.id.btnChannelAttach).setOnClickListener(v -> pickChannelPhotos());
        findViewById(R.id.btnSubscribe).setOnClickListener(v -> toggleSubscribe());
        findViewById(R.id.btnRefreshChannels).setOnClickListener(v -> { if (inChannelView) loadChannelPosts(); else loadChannels(); });
        findViewById(R.id.btnOtherBack).setOnClickListener(v -> showSection(prevSection));

        findViewById(R.id.tvProfileName).setOnClickListener(v -> showEditProfileDialog());
        findViewById(R.id.tvProfileUser).setOnClickListener(v -> showEditProfileDialog());

        findViewById(R.id.btnSaveStatus).setOnClickListener(v -> {
            String st = etStatus.getText().toString().trim();
            new Thread(() -> {
                try {
                    PikApi.updateStatus(st);
                    runOnUiThread(() -> Toast.makeText(this, "Статус обновлён", Toast.LENGTH_SHORT).show());
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }).start();
        });
        findViewById(R.id.btnChangeAvatar).setOnClickListener(v -> pickImage(REQ_AVATAR_PHOTO));
        findViewById(R.id.btnWallAttach).setOnClickListener(v -> pickImage(REQ_WALL_PHOTO));
        findViewById(R.id.btnWallSend).setOnClickListener(v -> {
            String txt = etWallPost.getText().toString().trim(), img = pendingWallImage;
            if (txt.isEmpty() && img == null) return;
            etWallPost.setText(""); pendingWallImage = null; tvWallPhotoState.setVisibility(View.GONE);
            new Thread(() -> {
                try { PikApi.publishWallPost(txt, img); loadWall(); }
                catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show()); }
            }).start();
        });

        lvDialogs.setOnItemClickListener((parent, view, position, id) -> {
            PikApi.ChatItem item = chats.get(position);
            Intent i = new Intent(this, ChatActivity.class);
            i.putExtra("chatId", item.id);
            i.putExtra("chatTitle", item.title);
            startActivity(i);
        });

        lvChannels.setOnItemClickListener((parent, view, position, id) -> {
            if (inChannelView) return;
            PikApi.ChannelItem c = channels.get(position);
            openChannel(c.id, c.name);
        });

        lvChannels.setOnItemLongClickListener((parent, view, position, id) -> {
            if (inChannelView) return false;
            PikApi.ChannelItem c = channels.get(position);
            if (!c.mine) return false;
            showChannelSettingsDialog(c);
            return true;
        });

        updateHeaderInfo();
        showSection("messages");
    }

    private void showEditProfileDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 0);
        final EditText etName = new EditText(this);
        etName.setHint("Имя");
        etName.setText(PikApi.myName);
        box.addView(etName);
        final EditText etUser = new EditText(this);
        etUser.setHint("Юзернейм (латиница/цифры/_)");
        etUser.setText(PikApi.myUsername);
        box.addView(etUser);
        new AlertDialog.Builder(this)
                .setTitle("Редактировать профиль")
                .setView(box)
                .setPositiveButton("Сохранить", (d, w) -> {
                    final String name = etName.getText().toString().trim();
                    final String user = etUser.getText().toString().trim();
                    new Thread(() -> {
                        try {
                            PikApi.updateProfile(name, user);
                            runOnUiThread(() -> {
                                updateHeaderInfo();
                                Toast.makeText(this, "Профиль обновлён", Toast.LENGTH_SHORT).show();
                            });
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + rootMessage(e), Toast.LENGTH_SHORT).show());
                        }
                    }).start();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null) t = t.getCause();
        return t.getMessage() == null ? "Ошибка" : t.getMessage();
    }

    private void updateHeaderInfo() {
        tvDrawerName.setText(PikApi.myName);
        tvDrawerUser.setText("@" + PikApi.myUsername);
        ((TextView) findViewById(R.id.tvProfileName)).setText(PikApi.myName);
        ((TextView) findViewById(R.id.tvProfileUser)).setText("@" + PikApi.myUsername);
        etStatus.setText(PikApi.myStatus);
        Bitmap bmp = PikApi.decodeBase64Image(PikApi.myAvatar);
        if (bmp != null) { ivDrawerAvatar.setImageBitmap(bmp); ivProfileAvatar.setImageBitmap(bmp); }
    }

    private void showOnly(String sec) {
        viewProfile.setVisibility("profile".equals(sec) ? View.VISIBLE : View.GONE);
        viewMessages.setVisibility("messages".equals(sec) ? View.VISIBLE : View.GONE);
        viewRecs.setVisibility("recs".equals(sec) ? View.VISIBLE : View.GONE);
        viewChannels.setVisibility("channels".equals(sec) ? View.VISIBLE : View.GONE);
        viewUserProfile.setVisibility("user".equals(sec) ? View.VISIBLE : View.GONE);
        viewAbout.setVisibility("about".equals(sec) ? View.VISIBLE : View.GONE);
    }

    private void showSection(String sec) {
        currentSection = sec;
        showOnly(sec);
        if ("profile".equals(sec)) { tvTopTitle.setText("Моя страница"); loadWall(); }
        else if ("messages".equals(sec)) { tvTopTitle.setText("Сообщения"); loadChats(); }
        else if ("recs".equals(sec)) { tvTopTitle.setText("Новости"); loadRecs(); }
        else if ("channels".equals(sec)) { tvTopTitle.setText("Каналы"); showChannelList(); }
        else if ("about".equals(sec)) { tvTopTitle.setText("О нас"); }
    }

    private void openOtherProfile(String uid) {
        if (uid == null || uid.isEmpty()) return;
        if (uid.equals(PikApi.myUid)) { showSection("profile"); return; }
        prevSection = currentSection;
        currentSection = "user";
        showOnly("user");
        tvTopTitle.setText("Профиль");
        new Thread(() -> {
            try {
                final PikApi.UserInfoItem u = PikApi.loadUserInfo(uid);
                final List<PikApi.PostItem> wall = PikApi.loadUserWall(uid);
                runOnUiThread(() -> {
                    if (!"user".equals(currentSection)) return;
                    String n = u.name.isEmpty() ? "Профиль" : u.name;
                    tvTopTitle.setText(n);
                    tvOtherName.setText(n);
                    tvOtherUser.setText("@" + u.username);
                    tvOtherStatus.setText(u.status == null ? "" : u.status);
                    Bitmap bmp = PikApi.decodeBase64Image(u.avatar);
                    if (bmp != null) ivOtherAvatar.setImageBitmap(bmp); else ivOtherAvatar.setImageDrawable(null);
                    otherWallAdapter = new PostAdapter(wall);
                    lvOtherWall.setAdapter(otherWallAdapter);
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void showChannelList() {
        inChannelView = false;
        currentChannelId = null;
        currentSection = "channels";
        showOnly("channels");
        tvTopTitle.setText("Каналы");
        findViewById(R.id.btnCreateChannel).setVisibility(View.VISIBLE);
        findViewById(R.id.btnChannelBack).setVisibility(View.GONE);
        findViewById(R.id.btnChannelPost).setVisibility(View.GONE);
        findViewById(R.id.btnChannelAttach).setVisibility(View.GONE);
        findViewById(R.id.btnSubscribe).setVisibility(View.GONE);
        tvChannelPhotoState.setVisibility(View.GONE);
        ((TextView) findViewById(R.id.tvChannelsCaption)).setText("Каналы сети");
        loadChannels();
    }

    private void openChannel(final String channelId, final String fallbackName) {
        inChannelView = true;
        currentChannelId = channelId;
        currentSection = "channels";
        showOnly("channels");
        pendingChannelImages.clear();
        pendingChannelVoice = null;
        pendingChannelAudio = null;
        pendingChannelAudioName = "";
        pendingChannelPollQuestion = null;
        pendingChannelPollOptions = null;
        tvChannelPhotoState.setVisibility(View.GONE);
        String n = (fallbackName == null || fallbackName.isEmpty()) ? "Канал" : fallbackName;
        tvTopTitle.setText(n);
        findViewById(R.id.btnCreateChannel).setVisibility(View.GONE);
        findViewById(R.id.btnChannelBack).setVisibility(View.VISIBLE);
        findViewById(R.id.btnChannelPost).setVisibility(View.GONE);
        findViewById(R.id.btnChannelAttach).setVisibility(View.GONE);
        findViewById(R.id.btnSubscribe).setVisibility(View.GONE);
        ((TextView) findViewById(R.id.tvChannelsCaption)).setText(n);
        new Thread(() -> {
            try {
                final PikApi.ChannelItem c = PikApi.loadChannel(channelId);
                runOnUiThread(() -> {
                    if (!channelId.equals(currentChannelId)) return;
                    currentChannelName = c.name;
                    currentChannelHandle = c.handle;
                    currentChannelAvatar = c.avatar;
                    currentSubscribed = c.subscribed;
                    String nm = c.name.isEmpty() ? n : c.name;
                    if (c.handle != null && !c.handle.isEmpty()) nm = nm + " · @" + c.handle;
                    tvTopTitle.setText(nm);
                    ((TextView) findViewById(R.id.tvChannelsCaption)).setText(nm);
                    int postVisibility = c.mine ? View.VISIBLE : View.GONE;
                    findViewById(R.id.btnChannelPost).setVisibility(postVisibility);
                    findViewById(R.id.btnChannelAttach).setVisibility(postVisibility);
                    View sb = findViewById(R.id.btnSubscribe);
                    if (c.mine) {
                        sb.setVisibility(View.GONE);
                    } else {
                        sb.setVisibility(View.VISIBLE);
                        ((Button) sb).setText(c.subscribed ? "✓ Вы подписаны" : "Подписаться");
                    }
                    loadChannelPosts();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
        loadChannelPosts();
    }

    private String channelAvatarById(String channelId) {
        if (channelId == null) return "";
        if (channelId.equals(currentChannelId) && currentChannelAvatar != null) return currentChannelAvatar;
        for (PikApi.ChannelItem c : channels) if (channelId.equals(c.id)) return c.avatar;
        return "";
    }

    private void toggleSubscribe() {
        if (currentChannelId == null) return;
        final String ch = currentChannelId;
        final boolean unsub = currentSubscribed;
        new Thread(() -> {
            try {
                if (unsub) PikApi.unsubscribeChannel(ch); else PikApi.subscribeChannel(ch);
                runOnUiThread(() -> {
                    currentSubscribed = !unsub;
                    ((Button) findViewById(R.id.btnSubscribe)).setText(currentSubscribed ? "✓ Вы подписаны" : "Подписаться");
                    Toast.makeText(this, currentSubscribed ? "Вы подписались" : "Вы отписались", Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private class DialogAdapter extends ArrayAdapter<PikApi.ChatItem> {
        DialogAdapter(List<PikApi.ChatItem> items) { super(MainActivity.this, 0, items); }
        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            PikApi.ChatItem c = getItem(position);
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(12, 10, 12, 10);
            row.setBackgroundColor(0xFFFFFFFF);

            ImageView iv = new ImageView(MainActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(100, 100);
            lp.setMargins(0, 0, 16, 0);
            iv.setLayoutParams(lp);
            Bitmap bmp = PikApi.decodeBase64Image(c.avatar);
            if (bmp != null) {
                iv.setImageBitmap(bmp);
                iv.setBackgroundColor(0xFFEDEDED);
            } else {
                iv.setBackgroundColor(0xFF5181B8);
            }
            row.addView(iv);

            LinearLayout texts = new LinearLayout(MainActivity.this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView tvName = new TextView(MainActivity.this);
            tvName.setText(c.title == null || c.title.isEmpty() ? "Чат" : c.title);
            tvName.setTextColor(0xFF2A5885); tvName.setTextSize(15);
            texts.addView(tvName);
            TextView tvLast = new TextView(MainActivity.this);
            String last = c.lastText == null ? "" : c.lastText;
            if (c.lastSender != null && c.lastSender.equals(PikApi.myUid) && !last.isEmpty()) last = "Вы: " + last;
            tvLast.setText(last);
            tvLast.setTextColor(0xFF777777); tvLast.setTextSize(12);
            texts.addView(tvLast);
            row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            return row;
        }
    }

    private class ChannelListAdapter extends ArrayAdapter<PikApi.ChannelItem> {
        ChannelListAdapter(List<PikApi.ChannelItem> items) { super(MainActivity.this, 0, items); }
        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            PikApi.ChannelItem c = getItem(position);
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(12, 10, 12, 10);
            row.setBackgroundColor(0xFFFFFFFF);

            ImageView iv = new ImageView(MainActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(100, 100);
            lp.setMargins(0, 0, 16, 0);
            iv.setLayoutParams(lp);
            Bitmap bmp = PikApi.decodeBase64Image(c.avatar);
            if (bmp != null) {
                iv.setImageBitmap(bmp);
                iv.setBackgroundColor(0xFFEDEDED);
            } else {
                iv.setBackgroundColor(0xFF5181B8);
            }
            row.addView(iv);

            LinearLayout texts = new LinearLayout(MainActivity.this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView tvName = new TextView(MainActivity.this);
            String nm = c.name.isEmpty() ? "Канал" : c.name;
            if (c.handle != null && !c.handle.isEmpty()) nm += " · @" + c.handle;
            tvName.setText(nm);
            tvName.setTextColor(0xFF2A5885); tvName.setTextSize(15);
            texts.addView(tvName);
            TextView tvSub = new TextView(MainActivity.this);
            String sub = c.about.isEmpty() ? "" : c.about + " · ";
            sub += "подписчиков: " + c.subscribers;
            if (c.mine) sub += " · ваш канал";
            tvSub.setText(sub); tvSub.setTextColor(0xFF777777); tvSub.setTextSize(12);
            texts.addView(tvSub);
            row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            return row;
        }
    }

    private void loadChannels() {
        new Thread(() -> {
            try {
                channels = PikApi.loadChannels();
                runOnUiThread(() -> lvChannels.setAdapter(new ChannelListAdapter(channels)));
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        }).start();
    }

    private void loadChannelPosts() {
        if (currentChannelId == null) return;
        final String ch = currentChannelId;
        new Thread(() -> {
            try {
                List<PikApi.PostItem> posts = PikApi.loadChannelPosts(ch);
                enrichPosts(posts);
                runOnUiThread(() -> {
                    if (ch.equals(currentChannelId)) {
                        channelPostsAdapter = new PostAdapter(posts);
                        lvChannels.setAdapter(channelPostsAdapter);
                    }
                });
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка канала: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        }).start();
    }

    // подтягивает реакции и голоса опросов к постам (фоновый поток, мелкие запросы)
    private void enrichPosts(List<PikApi.PostItem> posts) {
        int limit = Math.min(posts.size(), 30);
        for (int i = 0; i < limit; i++) {
            PikApi.PostItem p = posts.get(i);
            if (!p.isChannel) continue;
            boolean hasPoll = p.pollQuestion != null && !p.pollQuestion.isEmpty() && p.pollOptions.size() >= 2;
            try {
                if (p.reactionCounts.isEmpty()) {
                    PikApi.ReactionInfo ri = PikApi.loadReactions(p.channelId, p.id);
                    p.reactionCounts = ri.counts;
                    p.myReaction = ri.mine;
                }
            } catch (Exception ignored) {}
            if (hasPoll && p.pollCounts.isEmpty()) {
                try {
                    p.pollCounts = PikApi.loadPollCounts(p.channelId, p.id);
                    p.myPollVote = PikApi.loadMyPollVote(p.channelId, p.id);
                } catch (Exception ignored) {}
            }
        }
    }

    // перезагрузить тот список, где пользователь сейчас
    private void reloadCurrentList() {
        if ("channels".equals(currentSection) && inChannelView) loadChannelPosts();
        else if ("recs".equals(currentSection)) loadRecs();
        else if ("profile".equals(currentSection)) loadWall();
    }

    private void showCreateChannelDialog() {
        final EditText etName = new EditText(this);
        etName.setHint("Название канала");
        final EditText etHandle = new EditText(this);
        etHandle.setHint("Ник канала, например news (необязательно)");
        final EditText etAbout = new EditText(this);
        etAbout.setHint("Описание (необязательно)");
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 0);
        box.addView(etName);
        box.addView(etHandle);
        box.addView(etAbout);
        new AlertDialog.Builder(this)
                .setTitle("Создать канал")
                .setView(box)
                .setPositiveButton("Создать", (d, w) -> {
                    final String name = etName.getText().toString().trim();
                    if (name.isEmpty()) { Toast.makeText(this, "Введите название", Toast.LENGTH_SHORT).show(); return; }
                    final String about = etAbout.getText().toString().trim();
                    final String handle = etHandle.getText().toString().trim().toLowerCase().replaceFirst("^@", "");
                    new Thread(() -> {
                        try {
                            PikApi.createChannel(name, about, handle);
                            runOnUiThread(() -> { Toast.makeText(this, "Канал создан", Toast.LENGTH_SHORT).show(); loadChannels(); });
                        } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
                    }).start();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void showChannelSettingsDialog(final PikApi.ChannelItem c) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 0);

        ImageView ivPreview = new ImageView(this);
        ivPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivPreview.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 300));
        Bitmap cur = PikApi.decodeBase64Image(c.avatar);
        if (cur != null) ivPreview.setImageBitmap(cur); else ivPreview.setBackgroundColor(0xFF5181B8);
        box.addView(ivPreview);
        Button btnPhoto = new Button(this);
        btnPhoto.setText("Фото канала");
        btnPhoto.setOnClickListener(v -> {
            pendingAvatarChannelId = c.id;
            pickImage(REQ_CHANNEL_AVATAR);
        });
        box.addView(btnPhoto);

        final EditText etName = new EditText(this);
        etName.setHint("Название канала");
        etName.setText(c.name);
        box.addView(etName);
        final EditText etHandle = new EditText(this);
        etHandle.setHint("Ник канала (@…), пусто — убрать ник");
        etHandle.setText(c.handle == null ? "" : c.handle);
        box.addView(etHandle);
        final EditText etAbout = new EditText(this);
        etAbout.setHint("Описание");
        etAbout.setText(c.about);
        box.addView(etAbout);
        new AlertDialog.Builder(this)
                .setTitle("Настройки канала")
                .setView(box)
                .setPositiveButton("Сохранить", (d, w) -> {
                    final String name = etName.getText().toString().trim();
                    final String about = etAbout.getText().toString().trim();
                    final String handle = etHandle.getText().toString().trim().toLowerCase().replaceFirst("^@", "");
                    new Thread(() -> {
                        try {
                            PikApi.updateChannelHandle(c.id, handle);
                            PikApi.updateChannelInfo(c.id, name, about);
                            runOnUiThread(() -> { Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show(); loadChannels(); });
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + rootMessage(e), Toast.LENGTH_SHORT).show());
                        }
                    }).start();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    // ===== ЧАСТЬ 2 ПРОДОЛЖАЕТСЯ ЗДЕСЬ — НЕ СТАВЬ ЗАКРЫВАЮЩЕЙ СКОБКИ КЛАССА =====
    // ===================== ПУБЛИКАЦИЯ В КАНАЛЕ =====================

    private void pickChannelPhotos() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(Intent.createChooser(intent, "Выберите фото (до 6)"), REQ_CHANNEL_PHOTO);
    }

    private String displayName(Uri uri) {
        try {
            Cursor c = getContentResolver().query(uri, null, null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                        if (idx >= 0) {
                            String n = c.getString(idx);
                            if (n != null) return n;
                        }
                    }
                } finally { c.close(); }
            }
        } catch (Exception e) {}
        return "";
    }

    private String buildAttachSummary() {
        StringBuilder sb = new StringBuilder();
        if (!pendingChannelImages.isEmpty()) sb.append("Фото: ").append(pendingChannelImages.size()).append(". ");
        if (pendingChannelVoice != null) sb.append("Голос приложен. ");
        if (pendingChannelAudio != null) sb.append("Аудио: ").append(pendingChannelAudioName.isEmpty() ? "файл" : pendingChannelAudioName).append(". ");
        if (pendingChannelPollQuestion != null) sb.append("Опрос: ").append(pendingChannelPollQuestion).append(". ");
        return sb.toString().trim();
    }

    private void updateChannelAttachHint() {
        String s = buildAttachSummary();
        if (tvChannelAttachState != null) {
            tvChannelAttachState.setText(s.isEmpty() ? "Вложений нет" : s);
        }
        if (s.isEmpty()) tvChannelPhotoState.setVisibility(View.GONE);
        else { tvChannelPhotoState.setText(s); tvChannelPhotoState.setVisibility(View.VISIBLE); }
    }

    private void startRecording() {
        try {
            File f = new File(getCacheDir(), "voice_" + System.currentTimeMillis() + ".aac");
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(16000);
            recorder.setAudioEncodingBitRate(32000);
            recorder.setAudioChannels(1);
            recorder.setMaxDuration(60000);
            recorder.setOutputFile(f.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            voicePath = f.getAbsolutePath();
            recording = true;
            if (btnClipInDialog != null) btnClipInDialog.setText("■");
            updateChannelAttachHint();
        } catch (Exception e) {
            recording = false;
            if (btnClipInDialog != null) btnClipInDialog.setText("📎");
            Toast.makeText(this, "Микрофон недоступен: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void stopChannelRecording() {
        if (!recording || recorder == null) return;
        try { recorder.stop(); } catch (Exception e) { voicePath = null; }
        try { recorder.release(); } catch (Exception e) {}
        recorder = null;
        recording = false;
        if (btnClipInDialog != null) btnClipInDialog.setText("📎");
        final String path = voicePath;
        voicePath = null;
        if (path == null) return;
        try {
            File f = new File(path);
            FileInputStream in = new FileInputStream(f);
            byte[] buf = new byte[(int) f.length()];
            int read = in.read(buf);
            in.close();
            f.delete();
            if (read > 0) pendingChannelVoice = Base64.getEncoder().encodeToString(buf);
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка записи: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
        updateChannelAttachHint();
    }

    private void discardRecording() {
        if (!recording || recorder == null) return;
        try { recorder.stop(); } catch (Exception e) {}
        try { recorder.release(); } catch (Exception e) {}
        recorder = null;
        recording = false;
        if (voicePath != null) new File(voicePath).delete();
        voicePath = null;
        if (btnClipInDialog != null) btnClipInDialog.setText("📎");
    }

    private void handleChannelAudioPick(Uri uri) {
        new Thread(() -> {
            try {
                InputStream in = getContentResolver().openInputStream(uri);
                if (in == null) return;
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                long total = 0;
                boolean tooBig = false;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_AUDIO_BYTES) { tooBig = true; break; }
                    bos.write(buf, 0, n);
                }
                in.close();
                if (tooBig) {
                    runOnUiThread(() -> Toast.makeText(this, "Аудио больше 6 МБ — уменьшите или обрежьте файл", Toast.LENGTH_SHORT).show());
                    return;
                }
                pendingChannelAudio = Base64.getEncoder().encodeToString(bos.toByteArray());
                pendingChannelAudioName = displayName(uri);
                runOnUiThread(() -> updateChannelAttachHint());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка аудио: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void showChannelPollDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 0);
        final EditText etQ = new EditText(this);
        etQ.setHint("Вопрос опроса");
        if (pendingChannelPollQuestion != null) etQ.setText(pendingChannelPollQuestion);
        box.addView(etQ);
        final EditText[] opts = new EditText[4];
        for (int i = 0; i < 4; i++) {
            opts[i] = new EditText(this);
            opts[i].setHint("Вариант " + (i + 1) + (i < 2 ? " (обязательно)" : " (необязательно)"));
            if (pendingChannelPollOptions != null && i < pendingChannelPollOptions.size()) {
                opts[i].setText(pendingChannelPollOptions.get(i));
            }
            box.addView(opts[i]);
        }
        new AlertDialog.Builder(this)
                .setTitle("Опрос")
                .setView(box)
                .setPositiveButton("Готово", (d, w) -> {
                    String q = etQ.getText().toString().trim();
                    List<String> os = new ArrayList<>();
                    for (EditText e : opts) {
                        String s = e.getText().toString().trim();
                        if (!s.isEmpty()) os.add(s);
                    }
                    if (q.isEmpty() || os.size() < 2) {
                        Toast.makeText(this, "Нужен вопрос и минимум 2 варианта", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    pendingChannelPollQuestion = q;
                    pendingChannelPollOptions = os;
                    updateChannelAttachHint();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void showChannelAttachMenu() {
        new AlertDialog.Builder(this)
                .setTitle("Прикрепить к записи")
                .setItems(new CharSequence[]{
                        "Фото (до " + MAX_PHOTOS + ")",
                        "Аудио (до 6 МБ)",
                        pendingChannelVoice == null && !recording ? "Голосовое сообщение" : "Записать заново",
                        pendingChannelPollQuestion == null ? "Опрос" : "Опрос (изменить)"
                }, (d, which) -> {
                    if (which == 0) {
                        pickChannelPhotos();
                    } else if (which == 1) {
                        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                        intent.setType("audio/*");
                        startActivityForResult(Intent.createChooser(intent, "Выберите аудио (до 6 МБ)"), REQ_CHANNEL_AUDIO);
                    } else if (which == 2) {
                        if (recording) {
                            stopChannelRecording();
                        } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                                == PackageManager.PERMISSION_GRANTED) {
                            startRecording();
                        } else {
                            ActivityCompat.requestPermissions(this,
                                    new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                        }
                    } else {
                        showChannelPollDialog();
                    }
                })
                .show();
    }

    private void showChannelPostDialog() {
        if (currentChannelId == null) return;
        final String ch = currentChannelId;
        final EditText etText = new EditText(this);
        etText.setHint("Текст поста (можно только вложения)");
        etText.setMinLines(3);
        etText.setGravity(Gravity.TOP);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 0);
        box.addView(etText);

        Button btnClip = new Button(this);
        btnClip.setText("📎");
        btnClipInDialog = btnClip;
        btnClip.setOnClickListener(v -> {
            if (recording) {
                stopChannelRecording();
                return;
            }
            showChannelAttachMenu();
        });
        box.addView(btnClip);

        tvChannelAttachState = new TextView(this);
        tvChannelAttachState.setTextSize(12);
        tvChannelAttachState.setTextColor(0xFF5181B8);
        tvChannelAttachState.setText(buildAttachSummary().isEmpty() ? "Вложений нет" : buildAttachSummary());
        box.addView(tvChannelAttachState);

        new AlertDialog.Builder(this)
                .setTitle("Запись в «" + currentChannelName + "»")
                .setView(box)
                .setPositiveButton("Опубликовать", (d, w) -> {
                    stopChannelRecording();
                    final String text = etText.getText().toString().trim();
                    if (text.isEmpty() && pendingChannelImages.isEmpty()
                            && pendingChannelVoice == null && pendingChannelAudio == null
                            && pendingChannelPollQuestion == null) return;
                    final List<String> imgs = new ArrayList<>(pendingChannelImages);
                    final String vc = pendingChannelVoice;
                    final String au = pendingChannelAudio, auName = pendingChannelAudioName;
                    final String pq = pendingChannelPollQuestion;
                    final List<String> po = (pendingChannelPollOptions == null) ? null : new ArrayList<>(pendingChannelPollOptions);
                    pendingChannelImages.clear();
                    pendingChannelVoice = null;
                    pendingChannelAudio = null;
                    pendingChannelAudioName = "";
                    pendingChannelPollQuestion = null;
                    pendingChannelPollOptions = null;
                    tvChannelPhotoState.setVisibility(View.GONE);
                    new Thread(() -> {
                        try {
                            PikApi.publishChannelPost(ch, currentChannelName, text, imgs, vc, au, auName, pq, po);
                            runOnUiThread(() -> { Toast.makeText(this, "Опубликовано", Toast.LENGTH_SHORT).show(); loadChannelPosts(); });
                        } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
                    }).start();
                })
                .setNegativeButton("Отмена", (d, w) -> {
                    discardRecording();
                    tvChannelAttachState = null;
                    btnClipInDialog = null;
                })
                .setOnDismissListener(d -> {
                    if (recording) discardRecording();
                    tvChannelAttachState = null;
                    btnClipInDialog = null;
                })
                .show();
    }

    private void pickImage(int code) {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        startActivityForResult(Intent.createChooser(intent, "Выберите фото"), code);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode == REQ_CHANNEL_PHOTO) {
            final List<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) {
                ClipData cd = data.getClipData();
                for (int i = 0; i < cd.getItemCount(); i++) uris.add(cd.getItemAt(i).getUri());
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            if (uris.isEmpty()) return;
            new Thread(() -> {
                for (Uri u : uris) {
                    if (pendingChannelImages.size() >= MAX_PHOTOS) break;
                    String b64 = PikApi.compressUriToBase64(this, u, 900);
                    if (!b64.isEmpty()) pendingChannelImages.add(b64);
                }
                runOnUiThread(() -> updateChannelAttachHint());
            }).start();
            return;
        }
        if (requestCode == REQ_CHANNEL_AUDIO) {
            if (data.getData() == null) return;
            handleChannelAudioPick(data.getData());
            return;
        }
        if (data.getData() == null) return;
        Uri uri = data.getData();
        new Thread(() -> {
            try {
                if (requestCode == REQ_WALL_PHOTO) {
                    pendingWallImage = PikApi.compressUriToBase64(this, uri, 900);
                    runOnUiThread(() -> { tvWallPhotoState.setText("Фото прикреплено"); tvWallPhotoState.setVisibility(View.VISIBLE); });
                } else if (requestCode == REQ_AVATAR_PHOTO) {
                    String b64 = PikApi.compressUriToBase64(this, uri, 320);
                    PikApi.updateAvatar(b64);
                    runOnUiThread(() -> { updateHeaderInfo(); Toast.makeText(this, "Аватар обновлён", Toast.LENGTH_SHORT).show(); });
                } else if (requestCode == REQ_CHANNEL_AVATAR) {
                    if (pendingAvatarChannelId == null) return;
                    final String chId = pendingAvatarChannelId;
                    pendingAvatarChannelId = null;
                    String b64 = PikApi.compressUriToBase64(this, uri, 320);
                    PikApi.updateChannelAvatar(chId, b64);
                    runOnUiThread(() -> {
                        Toast.makeText(this, "Фото канала обновлено", Toast.LENGTH_SHORT).show();
                        if (chId.equals(currentChannelId)) currentChannelAvatar = b64;
                        loadChannels();
                    });
                }
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка фото: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_MIC && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startRecording();
        }
    }

    // ===================== РЕАКЦИИ И ОПРОСЫ =====================

    private void showReactionPicker(final PikApi.PostItem p) {
        CharSequence[] items = new CharSequence[REACTIONS.length + 1];
        for (int i = 0; i < REACTIONS.length; i++) items[i] = REACTIONS[i];
        items[REACTIONS.length] = "Убрать мою реакцию";
        new AlertDialog.Builder(this)
                .setTitle("Реакция")
                .setItems(items, (d, which) -> {
                    final String em = which < REACTIONS.length ? REACTIONS[which] : "";
                    new Thread(() -> {
                        try {
                            PikApi.toggleReaction(p.channelId, p.id, em);
                            runOnUiThread(() -> reloadCurrentList());
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                        }
                    }).start();
                })
                .show();
    }

    private void toggleReaction(final PikApi.PostItem p, final String emoji) {
        new Thread(() -> {
            try {
                PikApi.toggleReaction(p.channelId, p.id, emoji);
                runOnUiThread(() -> reloadCurrentList());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void voteInPoll(final PikApi.PostItem p, final int optionIndex) {
        new Thread(() -> {
            try {
                PikApi.votePoll(p.channelId, p.id, optionIndex);
                p.pollCounts = PikApi.loadPollCounts(p.channelId, p.id);
                p.myPollVote = PikApi.loadMyPollVote(p.channelId, p.id);
                runOnUiThread(() -> reloadCurrentList());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка голосования: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    // ===================== ВОСПРОИЗВЕДЕНИЕ =====================

    private void playMedia(String msgId, String b64, String name) {
        try {
            stopPlayback();
            byte[] d = Base64.getDecoder().decode(b64);
            String ext = ".mp3";
            if (name != null && name.contains(".")) {
                ext = name.substring(name.lastIndexOf('.'));
                if (ext.length() > 8) ext = ".mp3";
            }
            File f = new File(getCacheDir(), "play_" + msgId + ext);
            FileOutputStream fo = new FileOutputStream(f);
            fo.write(d);
            fo.close();
            player = new MediaPlayer();
            player.setAudioStreamType(AudioManager.STREAM_MUSIC);
            player.setDataSource(f.getAbsolutePath());
            player.prepare();
            player.setOnCompletionListener(mp -> {
                playingId = "";
                if (player != null) { player.release(); player = null; }
            });
            player.start();
            playingId = msgId;
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка воспроизведения: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void stopPlayback() {
        if (player == null) return;
        try { player.stop(); } catch (Exception e) {}
        try { player.release(); } catch (Exception e) {}
        player = null;
        playingId = "";
    }

    @Override
    protected void onPause() {
        stopPlayback();
        if (recording) discardRecording();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopPlayback();
        if (recording) discardRecording();
        super.onDestroy();
    }

    private void startNewChat() {
        String target = etSearchUser.getText().toString().trim();
        if (target.isEmpty()) return;
        new Thread(() -> {
            try {
                String chatId = PikApi.startDirectChatByUsername(target);
                runOnUiThread(() -> {
                    etSearchUser.setText("");
                    Intent i = new Intent(this, ChatActivity.class);
                    i.putExtra("chatId", chatId);
                    i.putExtra("chatTitle", "@" + target.replaceFirst("^@", ""));
                    startActivity(i);
                });
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show()); }
        }).start();
    }

    private void loadChats() {
        new Thread(() -> {
            try {
                chats = PikApi.loadChats();
                runOnUiThread(() -> lvDialogs.setAdapter(new DialogAdapter(chats)));
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        }).start();
    }

    private void loadWall() {
        new Thread(() -> {
            try {
                List<PikApi.PostItem> posts = PikApi.loadMyWall();
                runOnUiThread(() -> {
                    wallAdapter = new PostAdapter(posts);
                    lvWall.setAdapter(wallAdapter);
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void loadRecs() {
        new Thread(() -> {
            try {
                List<PikApi.PostItem> posts = PikApi.loadRecommendations();
                enrichPosts(posts);
                runOnUiThread(() -> {
                    recsAdapter = new PostAdapter(posts);
                    lvRecs.setAdapter(recsAdapter);
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка ленты: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void confirmDeletePost(final PikApi.PostItem p) {
        new AlertDialog.Builder(this)
                .setTitle("Удалить пост?")
                .setMessage("Пост исчезнет из ленты и со стены.")
                .setPositiveButton("Удалить", (d, w) -> {
                    new Thread(() -> {
                        try {
                            if (p.isChannel && p.channelId != null && !p.channelId.isEmpty()) {
                                PikApi.deleteChannelPost(p.channelId, p.id);
                            } else {
                                PikApi.deleteWallPost(p.id);
                            }
                            runOnUiThread(() -> {
                                if ("profile".equals(currentSection)) loadWall();
                                else if ("recs".equals(currentSection)) loadRecs();
                                else if ("channels".equals(currentSection) && inChannelView) loadChannelPosts();
                            });
                        } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
                    }).start();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private class PostAdapter extends ArrayAdapter<PikApi.PostItem> {
        PostAdapter(List<PikApi.PostItem> items) { super(MainActivity.this, 0, items); }
        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            final PikApi.PostItem p = getItem(position);
            LinearLayout card = new LinearLayout(MainActivity.this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundColor(0xFFFFFFFF);
            card.setPadding(24, 20, 24, 20);

            LinearLayout authorRow = new LinearLayout(MainActivity.this);
            authorRow.setOrientation(LinearLayout.HORIZONTAL);
            authorRow.setGravity(Gravity.CENTER_VERTICAL);
            String av = p.isChannel ? channelAvatarById(p.channelId) : p.authorAvatar;
            Bitmap cab = PikApi.decodeBase64Image(av);
            if (cab != null) {
                ImageView iv = new ImageView(MainActivity.this);
                iv.setImageBitmap(cab);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(64, 64);
                lp.setMargins(0, 0, 12, 0);
                iv.setLayoutParams(lp);
                authorRow.addView(iv);
            }
            TextView tvAuthor = new TextView(MainActivity.this);
            tvAuthor.setText(p.authorTitle); tvAuthor.setTextColor(0xFF2A5885); tvAuthor.setTextSize(15);
            tvAuthor.setOnClickListener(v -> {
                if (p.isChannel && p.channelId != null && !p.channelId.isEmpty()) {
                    openChannel(p.channelId, p.channelName == null ? "" : p.channelName);
                } else if (p.authorId != null && !p.authorId.isEmpty()) {
                    openOtherProfile(p.authorId);
                }
            });
            authorRow.addView(tvAuthor);
            card.addView(authorRow);

            if (p.voice != null && !p.voice.isEmpty()) {
                Button btnVoice = new Button(MainActivity.this);
                btnVoice.setText(p.id.equals(playingId) ? "■" : "▶");
                btnVoice.setTextSize(16);
                final String pid = p.id, vb64 = p.voice;
                btnVoice.setOnClickListener(v -> {
                    if (pid.equals(playingId)) {
                        stopPlayback();
                        btnVoice.setText("▶");
                    } else {
                        playMedia(pid, vb64, "voice.aac");
                        btnVoice.setText("■");
                    }
                });
                card.addView(btnVoice);
            }

            if (p.audio != null && !p.audio.isEmpty()) {
                Button btnAudio = new Button(MainActivity.this);
                String label = (p.audioName == null || p.audioName.isEmpty()) ? "Аудио" : p.audioName;
                btnAudio.setText((p.id.equals(playingId) ? "■ " : "▶ ") + label);
                btnAudio.setTextSize(14);
                final String pid = p.id, ab64 = p.audio, nm = label;
                btnAudio.setOnClickListener(v -> {
                    if (pid.equals(playingId)) {
                        stopPlayback();
                        btnAudio.setText("▶ " + nm);
                    } else {
                        playMedia(pid, ab64, nm);
                        btnAudio.setText("■ " + nm);
                    }
                });
                card.addView(btnAudio);
            }

            if (p.text != null && !p.text.isEmpty()) {
                TextView tvBody = new TextView(MainActivity.this);
                tvBody.setText(p.text); tvBody.setTextColor(0xFF000000); tvBody.setTextSize(14); tvBody.setPadding(0, 8, 0, 8);
                card.addView(tvBody);
            }
            if (p.images != null) {
                for (String b64 : p.images) {
                    Bitmap bmp = PikApi.decodeBase64Image(b64);
                    if (bmp != null) {
                        ImageView iv = new ImageView(MainActivity.this);
                        iv.setImageBitmap(bmp);
                        iv.setAdjustViewBounds(true);
                        iv.setMaxHeight(600);
                        iv.setPadding(0, 4, 0, 4);
                        card.addView(iv);
                    }
                }
            }

            // опрос: варианты с живыми счётчиками и процентами
            boolean hasPoll = p.pollQuestion != null && !p.pollQuestion.isEmpty() && p.pollOptions.size() >= 2;
            if (hasPoll) {
                int total = 0;
                for (int c : p.pollCounts.values()) total += c;
                TextView tvQ = new TextView(MainActivity.this);
                tvQ.setText("📊 " + p.pollQuestion);
                tvQ.setTypeface(null, android.graphics.Typeface.BOLD);
                tvQ.setTextColor(0xFF000000); tvQ.setTextSize(15);
                tvQ.setPadding(0, 10, 0, 4);
                card.addView(tvQ);
                for (int i = 0; i < p.pollOptions.size(); i++) {
                    final int idx = i;
                    int cnt = p.pollCounts.containsKey(idx) ? p.pollCounts.get(idx) : 0;
                    Button b = new Button(MainActivity.this);
                    String label = p.pollOptions.get(i) + " — " + cnt;
                    if (total > 0) label += " (" + (cnt * 100 / total) + "%)";
                    if (p.myPollVote == idx) label = "✓ " + label;
                    b.setText(label);
                    b.setTextSize(14);
                    b.setTextColor(p.myPollVote == idx ? 0xFF5181B8 : 0xFF000000);
                    b.setOnClickListener(v -> voteInPoll(p, idx));
                    card.addView(b);
                }
                TextView tvTotal = new TextView(MainActivity.this);
                tvTotal.setText("Проголосовало: " + total);
                tvTotal.setTextColor(0xFF777777); tvTotal.setTextSize(12);
                tvTotal.setPadding(0, 0, 0, 6);
                card.addView(tvTotal);
            }

            // реакции — только у постов каналов
            if (p.isChannel) {
                LinearLayout rr = new LinearLayout(MainActivity.this);
                rr.setOrientation(LinearLayout.HORIZONTAL);
                rr.setPadding(0, 6, 0, 0);
                for (final String em : REACTIONS) {
                    int cnt = p.reactionCounts.containsKey(em) ? p.reactionCounts.get(em) : 0;
                    boolean mine = em.equals(p.myReaction);
                    if (cnt == 0 && !mine) continue;
                    Button chip = new Button(MainActivity.this);
                    chip.setText(em + (cnt > 0 ? " " + cnt : ""));
                    chip.setTextSize(14);
                    chip.setTextColor(mine ? 0xFF5181B8 : 0xFF000000);
                    chip.setOnClickListener(v -> toggleReaction(p, em));
                    rr.addView(chip);
                }
                Button addB = new Button(MainActivity.this);
                addB.setText("＋");
                addB.setTextSize(14);
                addB.setOnClickListener(v -> showReactionPicker(p));
                rr.addView(addB);
                card.addView(rr);
            }

            boolean canDelete;
            if (p.isChannel && p.channelId != null && !p.channelId.isEmpty()) {
                card.setOnClickListener(v -> openChannel(p.channelId, p.channelName == null ? "" : p.channelName));
                canDelete = channels != null;
            } else {
                canDelete = p.authorId != null && p.authorId.equals(PikApi.myUid);
            }
            final boolean deletable = canDelete;
            card.setOnLongClickListener(v -> {
                boolean mine = p.authorId != null && p.authorId.equals(PikApi.myUid);
                boolean channelOwner = p.isChannel && currentChannelId != null && p.channelId != null
                        && p.channelId.equals(currentChannelId);
                if (!(mine || (channelOwner && deletable))) return false;
                confirmDeletePost(p);
                return true;
            });
            return card;
        }
    }
}
