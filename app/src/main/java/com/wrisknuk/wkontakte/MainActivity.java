package com.wrisknuk.wkontakte;

import android.Manifest;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.media.AudioManager;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;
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
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends AppCompatActivity {

    private static final int REQ_AVATAR_PHOTO = 102;
    private static final int REQ_CHANNEL_PHOTO = 103;
    private static final int REQ_CHANNEL_AVATAR = 104;
    private static final int REQ_CHANNEL_AUDIO = 401;
    private static final int REQ_VIDEO = 402;
    private static final int REQ_STORY_PHOTO = 403;
    private static final int REQ_STORY_VIDEO = 404;
    private static final int REQ_MIC = 301;
    private static final int MAX_PHOTOS = 6;
    private static final long MAX_AUDIO_BYTES = 5L * 1024 * 1024;
    private static final long MAX_VIDEO_BYTES = 5L * 1024 * 1024;
    private static final int CHUNK_THRESHOLD = 600000;
    private static final long MAX_STORY_VIDEO_MS = 7000 + 200;
    private static final String[] REACTIONS = {"👍", "❤️", "🔥", "😂", "😮"};

    private DrawerLayout drawer;
    private TextView tvTopTitle, tvDrawerName, tvDrawerUser, tvWallPhotoState, tvChannelPhotoState;
    private TextView tvOtherName, tvOtherUser, tvOtherStatus;
    private ImageView ivDrawerAvatar, ivProfileAvatar, ivOtherAvatar;
    private ViewGroup viewAbout;
    private View viewProfile, viewMessages, viewRecs, viewChannels, viewUserProfile;
    private List<PikApi.ChatItem> chats = new ArrayList<>();
    private List<PikApi.ChannelItem> channels = new ArrayList<>();
    private ListView lvDialogs, lvWall, lvRecs, lvChannels, lvOtherWall;
    private EditText etSearchUser, etStatus, etWallPost;
    private String lastViewedUid = null;

    // Вложения публикации
    private final List<String> pendingImages = new ArrayList<>();
    private String pendingVoice = null;
    private String pendingAudio = null;
    private String pendingAudioName = "";
    private String pendingThumb = null;
    private String pendingVideo = null;
    private String pendingVideoName = "";
    private String pendingVideoThumb = null;
    private String pendingPollQuestion = null;
    private List<String> pendingPollOptions = null;
    private TextView tvAttachState = null;
    private Button btnClipInDialog = null;

    private PostAdapter wallAdapter, recsAdapter, channelPostsAdapter, otherWallAdapter;
    private final Map<String, Bitmap> bmpCache = new HashMap<>();

    private String currentChannelId = null;
    private String currentChannelName = null;
    private String currentChannelHandle = null;
    private String currentChannelAvatar = null;
    private String pendingAvatarChannelId = null;
    private boolean inChannelView = false;
    private boolean currentSubscribed = false;
    private String currentSection = "messages";
    private String prevSection = "messages";

    // истории: строка кружков + просмотр
    private LinearLayout storiesRow = null;
    private TextView tvStoryCounter = null;
    private FrameLayout storyMediaBox = null;
    private AlertDialog storyDialog = null;
    private List<PikApi.StoryItem> viewStories = new ArrayList<>();
    private int viewStoryIdx = 0;

    // запись голоса
    private MediaRecorder recorder;
    private String voicePath;
    private boolean recording = false;
    // воспроизведение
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
        findViewById(R.id.btnRefreshRecs).setOnClickListener(v -> { loadRecs(); loadStories(); });
        findViewById(R.id.btnCreateChannel).setOnClickListener(v -> showCreateChannelDialog());
        findViewById(R.id.btnChannelBack).setOnClickListener(v -> showChannelList());
        findViewById(R.id.btnChannelPost).setOnClickListener(v -> showChannelPostDialog());
        findViewById(R.id.btnChannelAttach).setOnClickListener(v -> {
            if (recording) { stopRecording(true); return; }
            showAttachMenu();
        });
        findViewById(R.id.btnSubscribe).setOnClickListener(v -> toggleSubscribe());
        findViewById(R.id.btnRefreshChannels).setOnClickListener(v -> {
            if (inChannelView) loadChannelPosts();
            else loadChannels();
        });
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
        findViewById(R.id.btnWallAttach).setOnClickListener(v -> {
            if (recording) { stopRecording(true); return; }
            showAttachMenu();
        });
        findViewById(R.id.btnWallSend).setOnClickListener(v -> {
            final String txt = etWallPost.getText().toString().trim();
            if (txt.isEmpty() && pendingImages.isEmpty() && pendingVoice == null
                    && pendingAudio == null && pendingVideo == null && pendingPollQuestion == null) return;
            etWallPost.setText("");
            final List<String> imgs = new ArrayList<>(pendingImages);
            final String vc = pendingVoice, au = pendingAudio, auName = pendingAudioName;
            final String pq = pendingPollQuestion;
            final List<String> po = pendingPollOptions;
            final String th = pendingThumb;
            final String vd = pendingVideo, vdName = pendingVideoName, vdThumb = pendingVideoThumb;
            clearPending();
            new Thread(() -> {
                try {
                    PikApi.publishWallPost(txt, imgs, vc, au, auName, pq, po, th, vd, vdName, vdThumb);
                    loadWall();
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + rootMessage(e), Toast.LENGTH_SHORT).show());
                }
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
            if (!c.mine) return false; // только свои каналы
            showChannelSettingsDialog(c);
            return true;
        });

        buildStoriesHeader();
        buildAboutView();
        clearPending();
        updateHeaderInfo();
        showSection("messages");
    }

    @Override
    protected void onResume() {
        super.onResume();
        if ("messages".equals(currentSection)) loadChats();
    }

    // ===================== РАЗДЕЛ «О НАС» =====================
    private void buildAboutView() {
        if (viewAbout == null) return;
        viewAbout.removeAllViews();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(60, 100, 60, 60);
        box.setBackgroundColor(0xFFFFFFFF);
        viewAbout.addView(box, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView ivLogo = new ImageView(this);
        ivLogo.setImageResource(R.mipmap.ic_launcher);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(320, 320);
        lp.bottomMargin = 48;
        ivLogo.setLayoutParams(lp);
        box.addView(ivLogo);

        box.addView(aboutLine("WkoNtakt", 19, 0xFF222222, 4));
        box.addView(aboutLine("Wrisknuk Corporations", 18, 0xFF222222, 4));
        box.addView(aboutLine("2026 г", 18, 0xFF222222, 24));

        box.addView(aboutLine("Соцсеть была основана на", 16, 0xFF222222, 4));
        box.addView(aboutLine("исходном коде мессенджера «PIK»", 16, 0xFF222222, 32));

        box.addView(aboutLine("Разработчик мессенджера «PIK» и", 16, 0xFF222222, 4));
        box.addView(aboutLine("исходного кода: Mikhan", 16, 0xFF222222, 20));

        box.addView(aboutLine("Разработчик соцсети: Wrisknuk", 16, 0xFF222222, 20));
        box.addView(aboutLine("Тестеры: Wrisknuk, Гусеница Фёдор", 16, 0xFF222222, 48));
        box.addView(aboutLine("Бета Версия: 1", 18, 0xFF222222, 24));
    }

    private TextView aboutLine(String text, int sizeSp, int color, int topMarginDp) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER_HORIZONTAL);
        tv.setTextSize(sizeSp);
        tv.setTextColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (topMarginDp * getResources().getDisplayMetrics
