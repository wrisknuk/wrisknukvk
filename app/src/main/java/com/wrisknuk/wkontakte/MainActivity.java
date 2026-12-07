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
import java.util.HashMap;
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
                iv.setBackgroundColor(
