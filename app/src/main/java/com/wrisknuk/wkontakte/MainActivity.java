package com.wrisknuk.wkontakte;

import android.Manifest;
import android.app.ActivityManager;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
import android.os.Handler;
import android.provider.OpenableColumns;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.util.Base64;
import android.util.LruCache;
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
import android.widget.SeekBar;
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
import java.util.List;

public class MainActivity extends AppCompatActivity {
    private static final int REQ_AVATAR_PHOTO = 102;
    private static final int REQ_CHANNEL_PHOTO = 103;
    private static final int REQ_CHANNEL_AVATAR = 104;
    private static final int REQ_WALLPAPER = 105;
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

    // непрочитанные диалоги: chatId → есть/нет. Считаем дёшево — по метке read_<uid>,
    // без загрузки всех сообщений (те стоят мегабайты Base64 на каждый чат).
    private final java.util.Map<String, Boolean> unreadMap = new java.util.HashMap<>();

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
    private TextView tvAttachState = null; // живёт, пока открыт диалог публикации
    private Button btnClipInDialog = null; // скрепка внутри диалога

    private PostAdapter wallAdapter, recsAdapter, channelPostsAdapter, otherWallAdapter;

    // ==== кеш битмапов: лимит в байтах, сам выкидывает старое ====
    // 1/8 доступной хип-памяти: на устройстве с 1 ГБ ОЗУ это единицы МБ под картинки.
    // Выселенные битмапы не рециклим: view может ещё их держать, приберёт GC.
    private final LruCache<String, Bitmap> bmpCache = new LruCache<String, Bitmap>(cacheMaxBytes()) {
        @Override protected int sizeOf(String key, Bitmap b) { return b.getByteCount(); }
    };

    private static int cacheMaxBytes() {
        try {
            int half = (int) (Runtime.getRuntime().maxMemory() / 8);
            return Math.max(4 * 1024 * 1024, half);
        } catch (Exception e) {
            return 8 * 1024 * 1024;
        }
    }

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
    // воспроизведение (лента, каналы, стены)
    private MediaPlayer player;
    private String playingId = "";

    // ==== уведомления: фоновый поллинг новых сообщений ====
    private final Handler notifHandler = new Handler();
    private final Runnable notifPoller = new Runnable() {
        @Override public void run() { checkNewMessages(); notifHandler.postDelayed(this, 15000); }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WkTheme.init(this);
        getWindow().setStatusBarColor(WkTheme.accent());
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

        applyTheme();

        findViewById(R.id.btnMenu).setOnClickListener(v -> {
            if (drawer != null) drawer.openDrawer(Gravity.LEFT);
        });
        findViewById(R.id.navMessages).setOnClickListener(v -> { drawer.closeDrawers(); showSection("messages"); });
        findViewById(R.id.navProfile).setOnClickListener(v -> { drawer.closeDrawers(); showSection("profile"); });
        findViewById(R.id.navRecs).setOnClickListener(v -> { drawer.closeDrawers(); showSection("recs"); });
        findViewById(R.id.navChannels).setOnClickListener(v -> { drawer.closeDrawers(); showSection("channels"); });
        findViewById(R.id.navAbout).setOnClickListener(v -> { drawer.closeDrawers(); showSection("about"); });
        findViewById(R.id.navSettings).setOnClickListener(v -> { drawer.closeDrawers(); showSettingsDialog(); });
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
        findViewById(R.id.btnChannelAttach).setOnClickListener(v -> { if (recording) { stopRecording(true); return; } showAttachMenu(); });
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
            WkNotifier.cancel(this, item.id); // открыли чат — висящее уведомление гасим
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

        // кружки историй: header ListView «Новостей» — до первого setAdapter
        buildStoriesHeader();

        buildAboutView();
        clearPending();
        updateHeaderInfo();
        showSection("messages");

        // чат просит открыть профиль собеседника
        String openUid = getIntent().getStringExtra("openUserId");
        if (openUid != null && !openUid.isEmpty()) openOtherProfile(openUid);

        // уведомления: первый прогон через 5 секунд, дальше каждые 15
        notifHandler.postDelayed(notifPoller, 5000);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null) return;
        String uid = intent.getStringExtra("openUserId");
        if (uid != null && !uid.isEmpty()) openOtherProfile(uid);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // вернулись из чата — обновляем список: новый чат встанет наверх, бейдж погаснет
        if ("messages".equals(currentSection)) loadChats();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) bmpCache.evictAll();
    }

    // ===================== УВЕДОМЛЕНИЯ =====================

    // дёшево: loadChats (список мелких записей), сравнение updatedAt с запомненным.
    // Никаких loadMessages — счётчик сообщений здесь не нужен, достаточно факта нового.
    private void checkNewMessages() {
        if (PikApi.idToken == null || PikApi.idToken.isEmpty() || PikApi.myUid == null || PikApi.myUid.isEmpty()) return;
        new Thread(() -> {
            try {
                List<PikApi.ChatItem> list = PikApi.loadChats();
                android.content.SharedPreferences sp = getSharedPreferences("wk_notif", MODE_PRIVATE);
                for (PikApi.ChatItem c : list) {
                    if (c.updatedAt <= 0) continue;
                    long seen = sp.getLong(c.id, 0);
                    boolean fromOther = c.lastSender != null && !c.lastSender.isEmpty()
                            && !c.lastSender.equals(PikApi.myUid);
                    if (seen == 0) {
                        // базовая точка: то, что уже есть при первом запуске, не уведомляем
                        sp.edit().putLong(c.id, c.updatedAt).apply();
                        continue;
                    }
                    if (c.updatedAt > seen) {
                        if (fromOther) {
                            String title = (c.title == null || c.title.isEmpty()) ? "Новое сообщение" : c.title;
                            WkNotifier.show(MainActivity.this, c.id, title, c.lastText == null ? "" : c.lastText);
                        }
                        sp.edit().putLong(c.id, c.updatedAt).apply();
                    }
                }
            } catch (Exception ignored) {}
        }).start();
    }

    // ===================== ПАМЯТЬ =====================

    // декод base64 сразу с уменьшением до maxDim по большей стороне: вместо битмапа
    // 2160px (~25 МБ) получаем нужный размер — в 4–9 раз меньше памяти
    private static Bitmap decodeScaled(String b64, int maxDim) {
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

    // ===================== РАЗДЕЛ «О НАС» =====================

    // собирается кодом один раз: логотип, титры, версия. Текст правится здесь.
    private void buildAboutView() {
        if (viewAbout == null) return;
        viewAbout.removeAllViews();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(60, 100, 60, 60);
        box.setBackgroundColor(WkTheme.card());
        viewAbout.addView(box, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView ivLogo = new ImageView(this);
        ivLogo.setImageResource(R.mipmap.ic_launcher);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(320, 320);
        lp.bottomMargin = 48;
        ivLogo.setLayoutParams(lp);
        box.addView(ivLogo);

        box.addView(aboutLine("WkoNtakt", 19, WkTheme.text(), 4));
        box.addView(aboutLine("Wrisknuk Corporations", 18, WkTheme.text(), 4));
        box.addView(aboutLine("2026 г.", 18, WkTheme.text(), 24));

        box.addView(aboutLine("Соцсеть была основана на", 16, WkTheme.text(), 4));
        box.addView(aboutLine("исходном коде мессенджера «PIK»", 16, WkTheme.text(), 32));

        box.addView(aboutLine("Разработчик мессенджера «PIK» и", 16, WkTheme.text(), 4));
        box.addView(aboutLine("исходного кода: Mikhan", 16, WkTheme.text(), 20));

        box.addView(aboutLine("Разработчик соцсети: Wrisknuk", 16, WkTheme.text(), 20));

        box.addView(aboutLine("Тестеры: Wrisknuk, Гусеница Фёдор", 16, WkTheme.text(), 48));

        box.addView(aboutLine("Версия: 3.0", 18, WkTheme.text(), 24));
    }

    private TextView aboutLine(String text, int sizeSp, int color, int topMarginDp) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER_HORIZONTAL);
        tv.setTextSize(sizeSp);
        tv.setTextColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (topMarginDp * getResources().getDisplayMetrics().density);
        tv.setLayoutParams(lp);
        return tv;
    }

    // ===================== ИСТОРИИ =====================

    private void buildStoriesHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(WkTheme.card());
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        storiesRow = new LinearLayout(this);
        storiesRow.setOrientation(LinearLayout.HORIZONTAL);
        storiesRow.setGravity(Gravity.CENTER_VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        storiesRow.setPadding(pad, pad, pad, pad);
        hs.addView(storiesRow);
        header.addView(hs);
        lvRecs.addHeaderView(header, null, false);
    }

    private boolean isStoryViewed(String id) {
        return getSharedPreferences("wk_stories", MODE_PRIVATE).getBoolean(id, false);
    }

    private void markStoryViewed(String id) {
        getSharedPreferences("wk_stories", MODE_PRIVATE).edit().putBoolean(id, true).apply();
    }

    private void loadStories() {
        new Thread(() -> {
            try {
                List<PikApi.StoryItem> all = PikApi.loadStoryIndex();
                Collections.sort(all, (a, b) -> Long.compare(b.createdAt, a.createdAt));
                // группируем по автору: первый в группе — самая свежая история
                final java.util.Map<String, List<PikApi.StoryItem>> byAuthor = new java.util.LinkedHashMap<>();
                for (PikApi.StoryItem s : all) {
                    List<PikApi.StoryItem> lst = byAuthor.get(s.authorId);
                    if (lst == null) { lst = new ArrayList<>(); byAuthor.put(s.authorId, lst); }
                    lst.add(s);
                }
                runOnUiThread(() -> renderStoriesRow(byAuthor));
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Истории: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void renderStoriesRow(java.util.Map<String, List<PikApi.StoryItem>> byAuthor) {
        if (storiesRow == null) return;
        float den = getResources().getDisplayMetrics().density;
        int sz = (int) (64 * den);
        storiesRow.removeAllViews();

        ImageView ivPlus = new ImageView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
        lp.setMargins(0, 0, (int) (20 * den), 0);
        ivPlus.setLayoutParams(lp);
        ivPlus.setImageBitmap(plusCircle());
        ivPlus.setOnClickListener(v -> showStorySourceDialog());
        storiesRow.addView(ivPlus);

        for (final java.util.Map.Entry<String, List<PikApi.StoryItem>> e : byAuthor.entrySet()) {
            boolean unviewed = false;
            for (PikApi.StoryItem s : e.getValue()) {
                if (!isStoryViewed(s.id)) { unviewed = true; break; }
            }
            final Bitmap circle = storyCircle(e.getKey(), unviewed);
            String nm = e.getValue().get(0).authorName;
            if (nm == null || nm.isEmpty()) nm = PikApi.nameOf(e.getKey());
            final String authorName = (nm == null || nm.isEmpty()) ? "История" : nm;
            ImageView iv = new ImageView(this);
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(sz, sz);
            lp2.setMargins(0, 0, (int) (20 * den), 0);
            iv.setLayoutParams(lp2);
            iv.setImageBitmap(circle);
            iv.setOnClickListener(v -> openStoriesForAuthor(e.getKey(), authorName, e.getValue()));
            storiesRow.addView(iv);
        }
    }

    // круглая маска аватара + кольцо: цветное — есть непросмотренные, серое — всё просмотрено
    private Bitmap storyCircle(String uid, boolean hasUnviewed) {
        String key = "st_" + uid + (hasUnviewed ? "_1" : "_0");
        Bitmap b = bmpCache.get(key);
        if (b != null) return b;
        int size = 96;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Bitmap av = decodeScaled(PikApi.avatarOf(uid), 96);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (av != null) {
            Bitmap scaled = Bitmap.createScaledBitmap(av, size, size, true);
            fill.setShader(new BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        } else {
            fill.setColor(WkTheme.accent());
        }
        c.drawCircle(size / 2f, size / 2f, size / 2f - 6, fill);
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(6);
        ring.setColor(hasUnviewed ? WkTheme.accent() : 0xFFB0B0B0);
        c.drawCircle(size / 2f, size / 2f, size / 2f - 3, ring);
        bmpCache.put(key, out);
        return out;
    }

    private Bitmap plusCircle() {
        int size = 96;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(WkTheme.hover());
        c.drawCircle(size / 2f, size / 2f, size / 2f, fill);
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setColor(WkTheme.accent());
        text.setTextSize(52);
        text.setTextAlign(Paint.Align.CENTER);
        int yPos = (int) ((size / 2f) - ((text.descent() + text.ascent()) / 2));
        c.drawText("＋", size / 2f, yPos, text);
        return out;
    }

    private void showStorySourceDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Новая история")
                .setItems(new CharSequence[]{"Фото", "Видео (до 7 сек)"}, (d, which) -> {
                    if (which == 0) {
                        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                        i.setType("image/*");
                        startActivityForResult(Intent.createChooser(i, "Выберите фото"), REQ_STORY_PHOTO);
                    } else {
                        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                        i.setType("video/*");
                        startActivityForResult(Intent.createChooser(i, "Выберите видео (до 7 секунд)"), REQ_STORY_VIDEO);
                    }
                })
                .show();
    }

    private void handleStoryPhoto(final Uri uri) {
        new Thread(() -> {
            try {
                String b64 = PikApi.compressUriToBase64(this, uri, 720);
                if (b64.isEmpty()) {
                    runOnUiThread(() -> Toast.makeText(this, "Не удалось обработать фото", Toast.LENGTH_SHORT).show());
                    return;
                }
                PikApi.publishStory("photo", b64, "");
                runOnUiThread(() -> { Toast.makeText(this, "История опубликована", Toast.LENGTH_SHORT).show(); loadStories(); });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + rootMessage(e), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    // публикация видео-истории: строго до 7 секунд и до 700 КБ (один документ Firestore)
    private void handleStoryVideo(final Uri uri) {
        new Thread(() -> {
            try {
                MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                mmr.setDataSource(this, uri);
                String durS = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                Bitmap frame = null;
                long ms = 0;
                try { ms = durS == null ? 0 : Long.parseLong(durS); } catch (NumberFormatException ignored) {}
                if (ms > MAX_STORY_VIDEO_MS) {
                    mmr.release();
                    runOnUiThread(() -> Toast.makeText(this, "Видео дольше 7 секунд — история не подойдёт", Toast.LENGTH_SHORT).show());
                    return;
                }
                try { frame = mmr.getFrameAtTime(0); } catch (Exception ignored) {}
                mmr.release();

                InputStream in = getContentResolver().openInputStream(uri);
                if (in == null) return;
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                long total = 0;
                boolean tooBig = false;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > 700L * 1024) { tooBig = true; break; }
                    bos.write(buf, 0, n);
                }
                in.close();
                if (tooBig) {
                    runOnUiThread(() -> Toast.makeText(this, "Видео больше 700 КБ — история не подойдёт", Toast.LENGTH_SHORT).show());
                    return;
                }
                String thumb = "";
                if (frame != null) {
                    int w = frame.getWidth(), h = frame.getHeight();
                    if (Math.max(w, h) > 360) {
                        float scale = 360f / Math.max(w, h);
                        frame = Bitmap.createScaledBitmap(frame, Math.round(w * scale), Math.round(h * scale), true);
                    }
                    ByteArrayOutputStream tb = new ByteArrayOutputStream();
                    frame.compress(Bitmap.CompressFormat.JPEG, 60, tb);
                    thumb = Base64.encodeToString(tb.toByteArray(), Base64.DEFAULT);
                }
                PikApi.publishStory("video", Base64.encodeToString(bos.toByteArray(), Base64.DEFAULT), thumb);
                runOnUiThread(() -> { Toast.makeText(this, "История опубликована", Toast.LENGTH_SHORT).show(); loadStories(); });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка истории: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    // просмотр историй автора: тап по экрану — следующая, в конце — закрытие
    private void openStoriesForAuthor(final String authorUid, final String authorName, final List<PikApi.StoryItem> items) {
        viewStories = new ArrayList<>(items);
        viewStoryIdx = 0;
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(authorName)
                .setPositiveButton("Закрыть", null)
                .setOnDismissListener(d -> {
                    storyDialog = null;
                    storyMediaBox = null;
                    tvStoryCounter = null;
                })
                .create();
        storyDialog = dlg;
        float den = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (12 * den), (int) (12 * den), (int) (12 * den), (int) (12 * den));
        box.setBackgroundColor(0xFF101418);
        tvStoryCounter = new TextView(this);
        tvStoryCounter.setTextColor(0xFFFFFFFF);
        tvStoryCounter.setTextSize(13);
        box.addView(tvStoryCounter);
        storyMediaBox = new FrameLayout(this);
        storyMediaBox.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (420 * den)));
        box.addView(storyMediaBox);
        TextView hint = new TextView(this);
        hint.setText("Тап по экрану — следующая история");
        hint.setTextColor(0xFF999999);
        hint.setTextSize(12);
        hint.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(hint);
        dlg.setView(box);
        dlg.show();
        renderCurrentStory();
    }

    private void renderCurrentStory() {
        if (storyDialog == null || storyMediaBox == null) return;
        if (viewStoryIdx >= viewStories.size()) { storyDialog.dismiss(); return; }
        final PikApi.StoryItem s = viewStories.get(viewStoryIdx);
        markStoryViewed(s.id);
        if (tvStoryCounter != null) tvStoryCounter.setText((viewStoryIdx + 1) + " / " + viewStories.size());
        new Thread(() -> {
            try {
                final String[] mt = PikApi.loadStoryMedia(s.id);
                runOnUiThread(() -> {
                    if (storyMediaBox == null) return;
                    storyMediaBox.removeAllViews();
                    if ("video".equals(s.type)) {
                        try {
                            File f = new File(getCacheDir(), "story_" + s.id + ".mp4");
                            FileOutputStream fo = new FileOutputStream(f);
                            fo.write(Base64.decode(mt[0], Base64.DEFAULT));
                            fo.close();
                            VideoView vv = new VideoView(MainActivity.this);
                            vv.setLayoutParams(new FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                            vv.setVideoPath(f.getAbsolutePath());
                            vv.setOnCompletionListener(mp -> advanceStory());
                            vv.setOnClickListener(v -> advanceStory());
                            storyMediaBox.addView(vv);
                            vv.start();
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this, "Ошибка видео: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                            advanceStory();
                        }
                    } else {
                        int maxDim = Math.max(getResources().getDisplayMetrics().widthPixels,
                                getResources().getDisplayMetrics().heightPixels);
                        Bitmap bmp = decodeScaled(mt[0], maxDim);
                        if (bmp == null && mt[1] != null && !mt[1].isEmpty()) bmp = decodeScaled(mt[1], maxDim);
                        if (bmp == null) { advanceStory(); return; }
                        ImageView iv = new ImageView(MainActivity.this);
                        iv.setImageBitmap(bmp);
                        iv.setAdjustViewBounds(true);
                        iv.setOnClickListener(v -> advanceStory());
                        storyMediaBox.addView(iv);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    Toast.makeText(MainActivity.this, "История: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                    advanceStory();
                });
            }
        }).start();
    }

    private void advanceStory() {
        runOnUiThread(() -> {
            if (storyDialog == null) return;
            viewStoryIdx++;
            if (viewStoryIdx >= viewStories.size()) { storyDialog.dismiss(); return; }
            renderCurrentStory();
        });
    }

    private void showSettingsDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 0);

        final Button btnTheme = new Button(this);
        btnTheme.setText(WkTheme.isDark() ? "☀ Светлая тема" : "🌙 Тёмная тема");
        btnTheme.setTextColor(0xFFFFFFFF);
        btnTheme.setBackgroundColor(WkTheme.accent());
        btnTheme.setOnClickListener(v -> {
            WkTheme.setDark(this, !WkTheme.isDark());
            recreate();
        });
        box.addView(btnTheme);

        final TextView lblFont = new TextView(this);
        lblFont.setText("Размер текста в чатах: " + WkTheme.msgFontSp());
        lblFont.setTextColor(WkTheme.text());
        lblFont.setPadding(0, 30, 0, 10);
        box.addView(lblFont);
        SeekBar sbFont = new SeekBar(this);
        sbFont.setMax(11);
        sbFont.setProgress(WkTheme.msgFontSp() - 12);
        sbFont.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean u) {
                lblFont.setText("Размер текста в чатах: " + (v + 12));
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {
                WkTheme.setMsgFontSp(MainActivity.this, s.getProgress() + 12);
            }
        });
        box.addView(sbFont);

        final TextView lblScale = new TextView(this);
        lblScale.setText("Масштаб интерфейса: " + WkTheme.uiScalePct() + "%");
        lblScale.setTextColor(WkTheme.text());
        lblScale.setPadding(0, 30, 0, 10);
        box.addView(lblScale);
        SeekBar sbScale = new SeekBar(this);
        sbScale.setMax(12);
        sbScale.setProgress((WkTheme.uiScalePct() - 80) / 5);
        sbScale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean u) {
                lblScale.setText("Масштаб интерфейса: " + (80 + v * 5) + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {
                WkTheme.setUiScale(MainActivity.this, 80 + s.getProgress() * 5);
                recreate();
            }
        });
        box.addView(sbScale);

        LinearLayout wallRow = new LinearLayout(this);
        wallRow.setOrientation(LinearLayout.HORIZONTAL);
        Button btnWall = new Button(this);
        btnWall.setText(WkTheme.chatWall().isEmpty() ? "Выбрать обои чата" : "Заменить обои чата");
        btnWall.setTextColor(0xFFFFFFFF);
        btnWall.setBackgroundColor(WkTheme.accent());
        btnWall.setOnClickListener(v -> pickImage(REQ_WALLPAPER));
        wallRow.addView(btnWall);
        Button btnWallClear = new Button(this);
        btnWallClear.setText("Сбросить");
        btnWallClear.setTextColor(WkTheme.text());
        btnWallClear.setBackgroundColor(WkTheme.hover());
        btnWallClear.setOnClickListener(v -> {
            WkTheme.setChatWall(MainActivity.this, null);
            Toast.makeText(MainActivity.this, "Обои сброшены", Toast.LENGTH_SHORT).show();
        });
        wallRow.addView(btnWallClear);
        box.addView(wallRow);

        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("Настройки")
                .setView(box)
                .setPositiveButton("Готово", null)
                .show();

        // красим сам диалог под тему
        d.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(WkTheme.card()));
        int titleId = getResources().getIdentifier("alertTitle", "id", "android");
        if (titleId != 0) {
            TextView t = d.findViewById(titleId);
            if (t != null) t.setTextColor(WkTheme.text());
        }
        d.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(WkTheme.link());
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

    private void showErrorBox(String where, Throwable e) {
        Throwable t = e;
        while (t.getCause() != null) t = t.getCause();
        String msg = (t.getMessage() == null || t.getMessage().isEmpty()) ? "(текста нет)" : t.getMessage();
        new AlertDialog.Builder(this)
                .setTitle("Ошибка: " + where)
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show();
    }

    private void updateHeaderInfo() {
        tvDrawerName.setText(PikApi.myName);
        tvDrawerUser.setText("@" + PikApi.myUsername);
        ((TextView) findViewById(R.id.tvProfileName)).setText(PikApi.myName);
        ((TextView) findViewById(R.id.tvProfileUser)).setText("@" + PikApi.myUsername);
        etStatus.setText(PikApi.myStatus);
        Bitmap bmp = decodeScaled(PikApi.myAvatar, 256);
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
        else if ("recs".equals(sec)) { tvTopTitle.setText("Новости"); loadRecs(); loadStories(); }
        else if ("channels".equals(sec)) { tvTopTitle.setText("Каналы"); showChannelList(); }
        else if ("about".equals(sec)) { tvTopTitle.setText("О нас"); }
    }

    private void openOtherProfile(String uid) {
        if (uid == null || uid.isEmpty()) return;
        if (uid.equals(PikApi.myUid)) { showSection("profile"); return; }
        prevSection = currentSection;
        lastViewedUid = uid;
        currentSection = "user";
        showOnly("user");
        tvTopTitle.setText("Профиль");
        new Thread(() -> {
            try {
                final PikApi.UserInfoItem u = PikApi.loadUserInfo(uid);
                final List<PikApi.PostItem> wall = PikApi.loadUserWall(uid);
                enrichPosts(wall);
                runOnUiThread(() -> {
                    if (!"user".equals(currentSection)) return;
                    String n = u.name.isEmpty() ? "Профиль" : u.name;
                    tvTopTitle.setText(n);
                    tvOtherName.setText(n);
                    tvOtherUser.setText("@" + u.username);
                    tvOtherStatus.setText(u.status == null ? "" : u.status);
                    Bitmap bmp = decodeScaled(u.avatar, 256);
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
        clearPending();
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
                runOnUiThread(() -> showErrorBox("открытие канала", e));
            }
        }).start();
        loadChannelPosts();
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
            row.setBackgroundColor(WkTheme.card());

            ImageView iv = new ImageView(MainActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(100, 100);
            lp.setMargins(0, 0, 16, 0);
            iv.setLayoutParams(lp);
            Bitmap bmp = decodeScaled(c.avatar, 128);
            if (bmp != null) {
                iv.setImageBitmap(bmp);
                iv.setBackgroundColor(WkTheme.cardAlt());
            } else {
                iv.setBackgroundColor(WkTheme.accent());
            }
            row.addView(iv);

            LinearLayout texts = new LinearLayout(MainActivity.this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView tvName = new TextView(MainActivity.this);
            tvName.setText(c.title == null || c.title.isEmpty() ? "Чат" : c.title);
            tvName.setTextColor(WkTheme.link()); tvName.setTextSize(15);
            texts.addView(tvName);
            TextView tvLast = new TextView(MainActivity.this);
            String last = c.lastText == null ? "" : c.lastText;
            if (c.lastSender != null && c.lastSender.equals(PikApi.myUid) && !last.isEmpty()) last = "Вы: " + last;
            tvLast.setText(last);
            tvLast.setTextColor(WkTheme.muted()); tvLast.setTextSize(12);
            texts.addView(tvLast);
            row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            // бейдж непрочитанного: точка, если есть сообщения после метки прочтения
            Boolean unread = unreadMap.get(c.id);
            if (unread != null && unread) {
                TextView tvBadge = new TextView(MainActivity.this);
                tvBadge.setText("●");
                tvBadge.setTextSize(16);
                tvBadge.setTextColor(0xFFE64646);
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                bp.leftMargin = 12;
                tvBadge.setLayoutParams(bp);
                row.addView(tvBadge);
            }

            TextView tvTime = new TextView(MainActivity.this);
            tvTime.setText(PikApi.formatStamp(c.updatedAt));
            tvTime.setTextColor(WkTheme.muted()); tvTime.setTextSize(11);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tp.leftMargin = unread != null && unread ? 4 : 12;
            tvTime.setLayoutParams(tp);
            row.addView(tvTime);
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
            row.setBackgroundColor(WkTheme.card());

            ImageView iv = new ImageView(MainActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(100, 100);
            lp.setMargins(0, 0, 16, 0);
            iv.setLayoutParams(lp);
            Bitmap bmp = decodeScaled(c.avatar, 128);
            if (bmp != null) {
                iv.setImageBitmap(bmp);
                iv.setBackgroundColor(WkTheme.cardAlt());
            } else {
                iv.setBackgroundColor(WkTheme.accent());
            }
            row.addView(iv);

            LinearLayout texts = new LinearLayout(MainActivity.this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView tvName = new TextView(MainActivity.this);
            String nm = c.name.isEmpty() ? "Канал" : c.name;
            if (c.handle != null && !c.handle.isEmpty()) nm += " · @" + c.handle;
            tvName.setText(nm);
            tvName.setTextColor(WkTheme.link()); tvName.setTextSize(15);
            texts.addView(tvName);
            TextView tvSub = new TextView(MainActivity.this);
            String sub = c.about.isEmpty() ? "" : c.about + " · ";
            sub += "подписчиков: " + c.subscribers;
            if (c.mine) sub += " · ваш канал";
            tvSub.setText(sub); tvSub.setTextColor(WkTheme.muted()); tvSub.setTextSize(12);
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
            } catch (Exception e) { runOnUiThread(() -> showErrorBox("посты канала", e)); }
        }).start();
    }

    // scope реакций и опросов: канальные посты — channelId, посты стены — uid автора
    private String scopeOf(PikApi.PostItem p) {
        if (p.isChannel && p.channelId != null && !p.channelId.isEmpty()) return p.channelId;
        if (p.authorId != null && !p.authorId.isEmpty()) return p.authorId;
        return "";
    }

    // один GET на scope (канал или автора) для реакций + один для голосов
    private void enrichPosts(List<PikApi.PostItem> posts) {
        java.util.Map<String, java.util.Map<String, PikApi.ReactionInfo>> reactsByScope = new java.util.HashMap<>();
        java.util.Map<String, java.util.Map<String, java.util.Map<Integer, Integer>>> votesByScope = new java.util.HashMap<>();
        java.util.Map<String, java.util.Map<String, Integer>> myVotesByScope = new java.util.HashMap<>();
        for (PikApi.PostItem p : posts) {
            String scope = scopeOf(p);
            if (scope.isEmpty()) continue;
            try {
                if (!reactsByScope.containsKey(scope)) {
                    reactsByScope.put(scope, PikApi.loadAllReactions(scope));
                }
            } catch (Exception ignored) { reactsByScope.put(scope, new java.util.HashMap<>()); }
            try {
                if (!votesByScope.containsKey(scope)) {
                    votesByScope.put(scope, PikApi.loadAllPollVotes(scope));
                    myVotesByScope.put(scope, PikApi.loadMyPollVotes(scope));
                }
            } catch (Exception ignored) {
                votesByScope.put(scope, new java.util.HashMap<>());
                myVotesByScope.put(scope, new java.util.HashMap<>());
            }
        }
        for (PikApi.PostItem p : posts) {
            String scope = scopeOf(p);
            if (scope.isEmpty()) continue;
            java.util.Map<String, PikApi.ReactionInfo> rr = reactsByScope.get(scope);
            if (rr != null) {
                PikApi.ReactionInfo ri = rr.get(p.id);
                if (ri != null) { p.reactionCounts = ri.counts; p.myReaction = ri.mine; }
            }
            java.util.Map<String, java.util.Map<Integer, Integer>> vv = votesByScope.get(scope);
            if (vv != null) {
                java.util.Map<Integer, Integer> c = vv.get(p.id);
                if (c != null) p.pollCounts = c;
            }
            java.util.Map<String, Integer> mv = myVotesByScope.get(scope);
            if (mv != null && mv.containsKey(p.id)) p.myPollVote = mv.get(p.id);
        }
    }

    private void reloadCurrentList() {
        if ("channels".equals(currentSection) && inChannelView) loadChannelPosts();
        else if ("recs".equals(currentSection)) { loadRecs(); loadStories(); }
        else if ("profile".equals(currentSection)) loadWall();
        else if ("user".equals(currentSection)) {
            openOtherProfile(lastViewedUid != null ? lastViewedUid : PikApi.myUid);
        }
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
        Bitmap cur = decodeScaled(c.avatar, 400);
        if (cur != null) ivPreview.setImageBitmap(cur); else ivPreview.setBackgroundColor(WkTheme.accent());
        box.addView(ivPreview);
        Button btnPhoto = new Button(this);
        btnPhoto.setText("Фото канала");
        btnPhoto.setTextColor(0xFFFFFFFF);
        btnPhoto.setBackgroundColor(WkTheme.accent());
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

    // ===================== ЗАГРУЗКИ =====================

    private void loadChats() {
    new Thread(() -> {
        try {
            List<PikApi.ChatItem> loaded = PikApi.loadChats();
            android.content.SharedPreferences base = getSharedPreferences("wk_chatbase", MODE_PRIVATE);
            for (PikApi.ChatItem c : loaded) {
                boolean unread = false;
                if (c.updatedAt > 0) {
                    long baseline = base.getLong(c.id, 0);
                    if (baseline == 0) {
                        // первый раз видим чат — существующее считаем прочитанным,
                        // чтобы после установки не вылезала стена бейджей
                        base.edit().putLong(c.id, c.updatedAt).apply();
                    } else {
                        long myRead = 0;
                        try { myRead = PikApi.chatReadAt(c.id, PikApi.myUid); } catch (Exception ignored) {}
                        unread = c.updatedAt > Math.max(myRead, baseline) + 3000;
                    }
                }
                unreadMap.put(c.id, unread);
            }
            chats = loaded;
            runOnUiThread(() -> lvDialogs.setAdapter(new DialogAdapter(chats)));
        } catch (Exception e) {
            runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
        }
    }).start();
}

    private void loadWall() {
        new Thread(() -> {
            try {
                final List<PikApi.PostItem> posts = PikApi.loadMyWall();
                enrichPosts(posts);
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
                final List<PikApi.PostItem> posts = PikApi.loadRecommendations();
                enrichPosts(posts);
                runOnUiThread(() -> {
                    recsAdapter = new PostAdapter(posts);
                    lvRecs.setAdapter(recsAdapter);
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void startNewChat() {
        String un = etSearchUser.getText().toString().trim().toLowerCase().replaceFirst("^@", "");
        if (un.isEmpty()) return;
        new Thread(() -> {
            try {
                final String chatId = PikApi.startDirectChatByUsername(un);
                runOnUiThread(() -> {
                    etSearchUser.setText("");
                    Intent i = new Intent(this, ChatActivity.class);
                    i.putExtra("chatId", chatId);
                    i.putExtra("chatTitle", un);
                    startActivity(i);
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    // ===================== ПУБЛИКАЦИЯ: ОБЩИЕ ВЛОЖЕНИЯ =====================

    private void pickPhotos() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(Intent.createChooser(intent, "Выберите фото (до 6)"), REQ_CHANNEL_PHOTO);
    }

    private void pickVideo() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("video/*");
        startActivityForResult(Intent.createChooser(intent, "Выберите видео (до 5 МБ)"), REQ_VIDEO);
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
        if (!pendingImages.isEmpty()) sb.append("Фото: ").append(pendingImages.size()).append(". ");
        if (pendingVoice != null) sb.append("Голос приложен. ");
        if (pendingAudio != null) sb.append("Аудио: ").append(pendingAudioName.isEmpty() ? "файл" : pendingAudioName).append(". ");
        if (pendingVideo != null) sb.append("Видео приложено. ");
        if (pendingPollQuestion != null) sb.append("Опрос: ").append(pendingPollQuestion).append(". ");
        return sb.toString().trim();
    }

    private void updateAttachHint() {
        String s = buildAttachSummary();
        if (s.isEmpty()) {
            tvWallPhotoState.setVisibility(View.GONE);
            tvChannelPhotoState.setVisibility(View.GONE);
        } else {
            tvWallPhotoState.setText(s);
            tvWallPhotoState.setVisibility(View.VISIBLE);
            tvChannelPhotoState.setText(s);
            tvChannelPhotoState.setVisibility(View.VISIBLE);
        }
        if (tvAttachState != null) tvAttachState.setText(s.isEmpty() ? "Вложений нет" : s);
    }

    private void showAttachMenu() {
        new AlertDialog.Builder(this)
                .setTitle("Прикрепить")
                .setItems(new CharSequence[]{
                        "Фото (до " + MAX_PHOTOS + ")",
                        "Аудио (до 5 МБ)",
                        "Видео (до 5 МБ)",
                        "Голосовое сообщение",
                        "Опрос"
                }, (d, which) -> {
                    if (which == 0) {
                        pickPhotos();
                    } else if (which == 1) {
                        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                        intent.setType("audio/*");
                        startActivityForResult(Intent.createChooser(intent, "Выберите аудио (до 5 МБ)"), REQ_CHANNEL_AUDIO);
                    } else if (which == 2) {
                        pickVideo();
                    } else if (which == 3) {
                        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                                == PackageManager.PERMISSION_GRANTED) {
                            startRecording();
                        } else {
                            ActivityCompat.requestPermissions(this,
                                    new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                        }
                    } else {
                        showPollDialog();
                    }
                })
                .show();
    }

    private void showPollDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 0);
        final EditText etQ = new EditText(this);
        etQ.setHint("Вопрос");
        box.addView(etQ);
        final EditText etOpts = new EditText(this);
        etOpts.setHint("Варианты, каждый с новой строки\n(от 2 до 6)");
        etOpts.setMinLines(4);
        etOpts.setGravity(Gravity.TOP);
        box.addView(etOpts);
        new AlertDialog.Builder(this)
                .setTitle("Опрос к посту")
                .setView(box)
                .setPositiveButton("Прикрепить", (d, w) -> {
                    String q = etQ.getText().toString().trim();
                    List<String> opts = new ArrayList<>();
                    for (String s : etOpts.getText().toString().split("\n")) {
                        String t = s.trim();
                        if (!t.isEmpty()) opts.add(t);
                        if (opts.size() >= 6) break;
                    }
                    if (q.isEmpty() || opts.size() < 2) {
                        Toast.makeText(this, "Нужен вопрос и хотя бы 2 варианта", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    pendingPollQuestion = q;
                    pendingPollOptions = opts;
                    updateAttachHint();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void showChannelPostDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 0);

        tvAttachState = new TextView(this);
        tvAttachState.setTextSize(12);
        tvAttachState.setTextColor(WkTheme.accent());
        tvAttachState.setText(buildAttachSummary().isEmpty() ? "Вложений нет" : buildAttachSummary());
        box.addView(tvAttachState);

        final EditText etText = new EditText(this);
        etText.setHint("Текст поста");
        etText.setMinLines(2);
        etText.setGravity(Gravity.TOP);
        box.addView(etText);

        LinearLayout rowBtns = new LinearLayout(this);
        rowBtns.setOrientation(LinearLayout.HORIZONTAL);
        btnClipInDialog = new Button(this);
        btnClipInDialog.setText("📎");
        btnClipInDialog.setTextColor(0xFFFFFFFF);
        btnClipInDialog.setBackgroundColor(WkTheme.accent());
        btnClipInDialog.setOnClickListener(v -> {
            if (recording) { stopRecording(true); return; }
            showAttachMenu();
        });
        rowBtns.addView(btnClipInDialog);
        Button btnPoll = new Button(this);
        btnPoll.setText("📊");
        btnPoll.setTextColor(0xFFFFFFFF);
        btnPoll.setBackgroundColor(WkTheme.accent());
        btnPoll.setOnClickListener(v -> showPollDialog());
        rowBtns.addView(btnPoll);
        box.addView(rowBtns);

        new AlertDialog.Builder(this)
                .setTitle("Публикация в канале")
                .setView(box)
                .setPositiveButton("Опубликовать", (d, w) -> {
                    String text = etText.getText().toString().trim();
                    if (text.isEmpty() && pendingImages.isEmpty() && pendingVoice == null
                            && pendingAudio == null && pendingVideo == null && pendingPollQuestion == null) {
                        Toast.makeText(this, "Пусто — нечего публиковать", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    final List<String> imgs = new ArrayList<>(pendingImages);
                    final String vc = pendingVoice, au = pendingAudio, auName = pendingAudioName;
                    final String pq = pendingPollQuestion;
                    final List<String> po = pendingPollOptions;
                    final String th = pendingThumb;
                    final String vd = pendingVideo, vdName = pendingVideoName, vdThumb = pendingVideoThumb;
                    clearPending();
                    tvAttachState = null;
                    btnClipInDialog = null;
                    new Thread(() -> {
                        try {
                            PikApi.publishChannelPost(currentChannelId, currentChannelName, text, imgs, vc, au, auName, pq, po, th, vd, vdName, vdThumb);
                            runOnUiThread(() -> { Toast.makeText(this, "Опубликовано", Toast.LENGTH_SHORT).show(); loadChannelPosts(); });
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + rootMessage(e), Toast.LENGTH_SHORT).show());
                        }
                    }).start();
                })
                .setNegativeButton("Отмена", (d, w) -> {
                    clearPending();
                    tvAttachState = null;
                    btnClipInDialog = null;
                })
                .show();
    }

    private void clearPending() {
        pendingImages.clear();
        pendingVoice = null;
        pendingAudio = null;
        pendingAudioName = "";
        pendingThumb = null;
        pendingVideo = null;
        pendingVideoName = "";
        pendingVideoThumb = null;
        pendingPollQuestion = null;
        pendingPollOptions = null;
        tvWallPhotoState.setVisibility(View.GONE);
        tvChannelPhotoState.setVisibility(View.GONE);
        updateAttachHint();
    }

    // ===================== ЗАПИСЬ И ПЛЕЕР =====================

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
            updateAttachHint();
        } catch (Exception e) {
            recording = false;
            if (btnClipInDialog != null) btnClipInDialog.setText("📎");
            Toast.makeText(this, "Микрофон недоступен: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void stopRecording(boolean sendIt) {
        if (!recording || recorder == null) return;
        try { recorder.stop(); } catch (Exception e) { voicePath = null; }
        try { recorder.release(); } catch (Exception e) {}
        recorder = null;
        recording = false;
        if (btnClipInDialog != null) btnClipInDialog.setText("📎");
        final String path = voicePath;
        voicePath = null;
        if (!sendIt || path == null) {
            if (path != null) new File(path).delete();
            return;
        }
        new Thread(() -> {
            try {
                File f = new File(path);
                FileInputStream in = new FileInputStream(f);
                byte[] buf = new byte[(int) f.length()];
                int read = in.read(buf);
                in.close();
                f.delete();
                if (read <= 0) return;
                pendingVoice = Base64.encodeToString(buf, Base64.DEFAULT);
                runOnUiThread(() -> updateAttachHint());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка записи: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    // воспроизведение: скачивание чанков — сетевая работа, обязана идти в фоне
    private void playMedia(String msgId, String b64, String name) {
        stopPlayback();
        new Thread(() -> {
            try {
                final String data = PikApi.resolveMedia(b64);
                byte[] d = Base64.decode(data, Base64.DEFAULT);
                String ext = ".mp3";
                if (name != null && name.contains(".")) {
                    ext = name.substring(name.lastIndexOf('.'));
                    if (ext.length() > 8) ext = ".mp3";
                }
                final File f = new File(getCacheDir(), "play_" + msgId + ext);
                FileOutputStream fo = new FileOutputStream(f);
                fo.write(d);
                fo.close();
                final MediaPlayer mp = new MediaPlayer();
                mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
                runOnUiThread(() -> { player = mp; playingId = msgId; });
                mp.setDataSource(f.getAbsolutePath());
                mp.setOnPreparedListener(p -> p.start());
                mp.setOnCompletionListener(p -> {
                    playingId = "";
                    p.release();
                    if (player == p) player = null;
                });
                mp.prepareAsync();
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "Ошибка воспроизведения: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void stopPlayback() {
        if (player == null) return;
        try { player.stop(); } catch (Exception e) {}
        try { player.release(); } catch (Exception e) {}
        player = null;
        playingId = "";
    }

    @Override
    protected void onPause() { stopPlayback(); stopRecording(false); super.onPause(); }
    @Override
    protected void onDestroy() {
        stopPlayback();
        stopRecording(false);
        notifHandler.removeCallbacks(notifPoller);
        bmpCache.evictAll();
        super.onDestroy();
    }

    // ===================== ВЫБОР ФАЙЛОВ =====================

    private void pickImage(int requestCode) {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        startActivityForResult(Intent.createChooser(intent, "Выберите фото"), requestCode);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode == REQ_AVATAR_PHOTO) {
            final Uri uri = data.getData();
            if (uri == null) return;
            new Thread(() -> {
                try {
                    PikApi.updateAvatar(PikApi.compressUriToBase64(this, uri, 400));
                    runOnUiThread(() -> { updateHeaderInfo(); Toast.makeText(this, "Аватар обновлён", Toast.LENGTH_SHORT).show(); });
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }).start();
        } else if (requestCode == REQ_CHANNEL_AVATAR) {
            final String chId = pendingAvatarChannelId;
            final Uri uri = data.getData();
            if (uri == null || chId == null) return;
            new Thread(() -> {
                try {
                    PikApi.updateChannelAvatar(chId, PikApi.compressUriToBase64(this, uri, 400));
                    runOnUiThread(() -> { Toast.makeText(this, "Фото канала обновлено", Toast.LENGTH_SHORT).show(); loadChannels(); });
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }).start();
        } else if (requestCode == REQ_CHANNEL_PHOTO) {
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
                    if (pendingImages.size() >= MAX_PHOTOS) break;
                    String[] ft = PikApi.compressPost(this, u);
                    if (ft[0].isEmpty()) continue;
                    if (pendingImages.isEmpty()) pendingThumb = ft[1];
                    pendingImages.add(ft[0]);
                }
                runOnUiThread(() -> updateAttachHint());
            }).start();
        } else if (requestCode == REQ_CHANNEL_AUDIO) {
            handleAudioPick(data.getData());
        } else if (requestCode == REQ_VIDEO) {
            handleVideoPick(data.getData());
        } else if (requestCode == REQ_STORY_PHOTO) {
            handleStoryPhoto(data.getData());
        } else if (requestCode == REQ_STORY_VIDEO) {
            handleStoryVideo(data.getData());
        } else if (requestCode == REQ_WALLPAPER) {
            final Uri uri = data.getData();
            if (uri == null) return;
            new Thread(() -> {
                String b64 = PikApi.compressUriToBase64(this, uri, 720);
                if (!b64.isEmpty()) WkTheme.setChatWall(this, b64);
                runOnUiThread(() -> Toast.makeText(this,
                        b64.isEmpty() ? "Не удалось обработать обои" : "Обои установлены",
                        Toast.LENGTH_SHORT).show());
            }).start();
        }
    }

    private void handleAudioPick(final Uri uri) {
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
                    runOnUiThread(() -> Toast.makeText(this, "Аудио больше 5 МБ — выберите файл поменьше или обрежьте", Toast.LENGTH_LONG).show());
                    return;
                }
                String b64 = Base64.encodeToString(bos.toByteArray(), Base64.DEFAULT);
                runOnUiThread(() -> {
                    tvWallPhotoState.setText("Загружаем аудио…");
                    tvWallPhotoState.setVisibility(View.VISIBLE);
                    tvChannelPhotoState.setText("Загружаем аудио…");
                    tvChannelPhotoState.setVisibility(View.VISIBLE);
                });
                if (b64.length() > CHUNK_THRESHOLD) {
                    pendingAudio = "chunk:" + PikApi.uploadFile(b64);
                } else {
                    pendingAudio = b64;
                }
                pendingAudioName = displayName(uri);
                runOnUiThread(() -> updateAttachHint());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка аудио: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    // видео: читаем по частям, большие файлы уходят чанками, миниатюра — первый кадр
    private void handleVideoPick(final Uri uri) {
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
                    if (total > MAX_VIDEO_BYTES) { tooBig = true; break; }
                    bos.write(buf, 0, n);
                }
                in.close();
                if (tooBig) {
                    runOnUiThread(() -> Toast.makeText(this, "Видео больше 5 МБ — выберите короткий ролик или обрежьте", Toast.LENGTH_LONG).show());
                    return;
                }
                String thumb = "";
                try {
                    MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                    mmr.setDataSource(this, uri);
                    Bitmap frame = mmr.getFrameAtTime(0);
                    mmr.release();
                    if (frame != null) {
                        int w = frame.getWidth(), h = frame.getHeight();
                        if (Math.max(w, h) > 360) {
                            float scale = 360f / Math.max(w, h);
                            frame = Bitmap.createScaledBitmap(frame, Math.round(w * scale), Math.round(h * scale), true);
                        }
                        ByteArrayOutputStream tb = new ByteArrayOutputStream();
                        frame.compress(Bitmap.CompressFormat.JPEG, 60, tb);
                        thumb = Base64.encodeToString(tb.toByteArray(), Base64.DEFAULT);
                    }
                } catch (Exception ignored) {}
                final String th = thumb;
                String b64 = Base64.encodeToString(bos.toByteArray(), Base64.DEFAULT);
                runOnUiThread(() -> {
                    tvWallPhotoState.setText("Загружаем видео…");
                    tvWallPhotoState.setVisibility(View.VISIBLE);
                    tvChannelPhotoState.setText("Загружаем видео…");
                    tvChannelPhotoState.setVisibility(View.VISIBLE);
                });
                if (b64.length() > CHUNK_THRESHOLD) {
                    pendingVideo = "chunk:" + PikApi.uploadFile(b64);
                } else {
                    pendingVideo = b64;
                }
                pendingVideoName = displayName(uri);
                pendingVideoThumb = th;
                runOnUiThread(() -> updateAttachHint());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка видео: " + e.getMessage(), Toast.LENGTH_SHORT).show());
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

    // ===================== ВЗАИМОДЕЙСТВИЯ С ПОСТАМИ =====================

    private void toggleReactionFor(final PikApi.PostItem p, final String emoji) {
        final String scope = scopeOf(p);
        if (scope.isEmpty()) return;
        new Thread(() -> {
            try {
                PikApi.toggleReaction(scope, p.id, emoji);
                runOnUiThread(() -> reloadCurrentList());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void votePost(final PikApi.PostItem p, final int optIdx) {
        final String scope = scopeOf(p);
        if (scope.isEmpty()) return;
        new Thread(() -> {
            try {
                PikApi.votePoll(scope, p.id, optIdx);
                runOnUiThread(() -> reloadCurrentList());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка голосования: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void showPostMenu(final PikApi.PostItem p) {
        List<String> items = new ArrayList<>();
        boolean mine = p.authorId != null && p.authorId.equals(PikApi.myUid);
        if (!p.isChannel && p.authorId != null && !p.authorId.isEmpty() && !p.authorId.equals(PikApi.myUid)) {
            items.add("Открыть профиль автора");
        }
        if (mine || (p.isChannel && currentChannelId != null && currentChannelId.equals(p.channelId))) {
            items.add("Удалить");
        }
        if (items.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle("Пост")
                .setItems(items.toArray(new CharSequence[0]), (d, which) -> {
                    String what = items.get(which);
                    if ("Открыть профиль автора".equals(what)) openOtherProfile(p.authorId);
                    else if ("Удалить".equals(what)) confirmDeletePost(p);
                })
                .show();
    }

    private void confirmDeletePost(final PikApi.PostItem p) {
        new AlertDialog.Builder(this)
                .setTitle("Удалить пост?")
                .setMessage("Пост будет удалён безвозвратно.")
                .setPositiveButton("Удалить", (d, w) -> {
                    new Thread(() -> {
                        try {
                            if (p.isChannel) PikApi.deleteChannelPost(p.channelId, p.id);
                            else PikApi.deleteWallPost(p.id);
                            PikApi.deleteFile(p.video);
                            PikApi.deleteFile(p.audio);
                            runOnUiThread(() -> reloadCurrentList());
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                        }
                    }).start();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    // ===================== КАРТИНКИ: КЕШ И ПРОСМОТР =====================

    // декод с уменьшением: в ленте достаточно 720px, полная картинка декодируется только при просмотре
    private Bitmap cachedFull(String postId, int idx, String b64) {
        if (b64 == null || b64.isEmpty()) return null;
        String key = postId + "_" + idx;
        Bitmap b = bmpCache.get(key);
        if (b == null) {
            b = decodeScaled(b64, 720);
            if (b != null) bmpCache.put(key, b);
        }
        return b;
    }

    private Bitmap cachedThumb(String postId, String thumb, String fallbackFull) {
        Bitmap t = null;
        if (thumb != null && !thumb.isEmpty()) {
            t = bmpCache.get(postId + "_t");
            if (t == null) {
                t = decodeScaled(thumb, 360);
                if (t != null) bmpCache.put(postId + "_t", t);
            }
        }
        if (t == null) t = cachedFull(postId, 0, fallbackFull);
        return t;
    }

    private void showFullImage(String b64) {
        if (b64 == null || b64.isEmpty()) return;
        int maxDim = Math.max(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels);
        Bitmap bmp = decodeScaled(b64, maxDim);
        if (bmp == null) return;
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(bmp);
        iv.setAdjustViewBounds(true);
        new AlertDialog.Builder(this).setView(iv).setPositiveButton("Закрыть", null).show();
    }

    // ===================== ПРОСМОТР ВИДЕО =====================

    // чанки скачиваются в фоне через resolveMedia, файл кеша система чистит сама
    private void playVideoDialog(final PikApi.PostItem p) {
        if (p.video == null || p.video.isEmpty()) return;
        Toast.makeText(this, "Готовим видео…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                String data = PikApi.resolveMedia(p.video);
                byte[] d = Base64.decode(data, Base64.DEFAULT);
                final File f = new File(getCacheDir(), "vid_" + p.id + ".mp4");
                FileOutputStream fo = new FileOutputStream(f);
                fo.write(d);
                fo.close();
                runOnUiThread(() -> {
                    VideoView vv = new VideoView(MainActivity.this);
                    vv.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 700));
                    vv.setVideoPath(f.getAbsolutePath());
                    vv.setMediaController(new android.widget.MediaController(MainActivity.this));
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle(p.videoName == null || p.videoName.isEmpty() ? "Видео" : p.videoName)
                            .setView(vv)
                            .setPositiveButton("Закрыть", (d2, w2) -> {
                                vv.stopPlayback();
                                f.delete();
                            })
                            .show();
                    vv.start();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "Ошибка видео: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    package com.wrisknuk.wkontakte;

import android.Manifest;
import android.app.ActivityManager;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
import android.os.Handler;
import android.provider.OpenableColumns;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.util.Base64;
import android.util.LruCache;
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
import android.widget.SeekBar;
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
import java.util.List;

public class MainActivity extends AppCompatActivity {
    private static final int REQ_AVATAR_PHOTO = 102;
    private static final int REQ_CHANNEL_PHOTO = 103;
    private static final int REQ_CHANNEL_AVATAR = 104;
    private static final int REQ_WALLPAPER = 105;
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
    private TextView tvAttachState = null; // живёт, пока открыт диалог публикации
    private Button btnClipInDialog = null; // скрепка внутри диалога

    private PostAdapter wallAdapter, recsAdapter, channelPostsAdapter, otherWallAdapter;

    // ==== кеш битмапов: лимит в байтах, сам выкидывает старое ====
    // 1/8 доступной хип-памяти: на устройстве с 1 ГБ ОЗУ это единицы МБ под картинки.
    // Выселенные битмапы не рециклим: view может ещё их держать, приберёт GC.
    private final LruCache<String, Bitmap> bmpCache = new LruCache<String, Bitmap>(cacheMaxBytes()) {
        @Override protected int sizeOf(String key, Bitmap b) { return b.getByteCount(); }
    };

    private static int cacheMaxBytes() {
        try {
            int half = (int) (Runtime.getRuntime().maxMemory() / 8);
            return Math.max(4 * 1024 * 1024, half);
        } catch (Exception e) {
            return 8 * 1024 * 1024;
        }
    }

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
    // воспроизведение (лента, каналы, стены)
    private MediaPlayer player;
    private String playingId = "";

    // ==== уведомления: фоновый поллинг новых сообщений ====
    private final Handler notifHandler = new Handler();
    private final Runnable notifPoller = new Runnable() {
        @Override public void run() { checkNewMessages(); notifHandler.postDelayed(this, 15000); }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WkTheme.init(this);
        getWindow().setStatusBarColor(WkTheme.accent());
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

        applyTheme();

        findViewById(R.id.btnMenu).setOnClickListener(v -> {
            if (drawer != null) drawer.openDrawer(Gravity.LEFT);
        });
        findViewById(R.id.navMessages).setOnClickListener(v -> { drawer.closeDrawers(); showSection("messages"); });
        findViewById(R.id.navProfile).setOnClickListener(v -> { drawer.closeDrawers(); showSection("profile"); });
        findViewById(R.id.navRecs).setOnClickListener(v -> { drawer.closeDrawers(); showSection("recs"); });
        findViewById(R.id.navChannels).setOnClickListener(v -> { drawer.closeDrawers(); showSection("channels"); });
        findViewById(R.id.navAbout).setOnClickListener(v -> { drawer.closeDrawers(); showSection("about"); });
        findViewById(R.id.navSettings).setOnClickListener(v -> { drawer.closeDrawers(); showSettingsDialog(); });
        findViewById(R.id.navLogout).setOnClickListener(v -> {
            getSharedPreferences("wk_auth", MODE_PRIVATE).edit().clear().apply();
            startActivity(new Intent(this, LoginActivity.class));
            finish();
        });

        findViewById(R.id.btnRefreshChats).setOnClickListener(v -> loadChats());
        findViewById(R.id.btnStartChat).setOnClickListener(v -> startNewChat());
        // долгий тап по «Начать чат» — создание группы (короткий тап — личный чат)
        findViewById(R.id.btnStartChat).setOnLongClickListener(v -> { showCreateGroupDialog(); return true; });
        findViewById(R.id.btnRefreshRecs).setOnClickListener(v -> { loadRecs(); loadStories(); });
        findViewById(R.id.btnCreateChannel).setOnClickListener(v -> showCreateChannelDialog());
        findViewById(R.id.btnChannelBack).setOnClickListener(v -> showChannelList());
        findViewById(R.id.btnChannelPost).setOnClickListener(v -> showChannelPostDialog());
        findViewById(R.id.btnChannelAttach).setOnClickListener(v -> { if (recording) { stopRecording(true); return; } showAttachMenu(); });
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
            WkNotifier.cancel(this, item.id); // открыли чат — висящее уведомление гасим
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

        // кружки историй: header ListView «Новостей» — до первого setAdapter
        buildStoriesHeader();

        buildAboutView();
        clearPending();
        updateHeaderInfo();
        showSection("messages");

        // чат просит открыть профиль собеседника
        String openUid = getIntent().getStringExtra("openUserId");
        if (openUid != null && !openUid.isEmpty()) openOtherProfile(openUid);

        // уведомления: первый прогон через 5 секунд, дальше каждые 15
        notifHandler.postDelayed(notifPoller, 5000);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null) return;
        String uid = intent.getStringExtra("openUserId");
        if (uid != null && !uid.isEmpty()) openOtherProfile(uid);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // вернулись из чата — обновляем список: новый чат встанет наверх, бейдж погаснет
        if ("messages".equals(currentSection)) loadChats();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) bmpCache.evictAll();
    }

    // ===================== УВЕДОМЛЕНИЯ =====================

    // дёшево: loadChats (список мелких записей), сравнение updatedAt с запомненным.
    // Никаких loadMessages — счётчик сообщений здесь не нужен, достаточно факта нового.
    private void checkNewMessages() {
        if (PikApi.idToken == null || PikApi.idToken.isEmpty() || PikApi.myUid == null || PikApi.myUid.isEmpty()) return;
        new Thread(() -> {
            try {
                List<PikApi.ChatItem> list = PikApi.loadChats();
                android.content.SharedPreferences sp = getSharedPreferences("wk_notif", MODE_PRIVATE);
                for (PikApi.ChatItem c : list) {
                    if (c.updatedAt <= 0) continue;
                    long seen = sp.getLong(c.id, 0);
                    boolean fromOther = c.lastSender != null && !c.lastSender.isEmpty()
                            && !c.lastSender.equals(PikApi.myUid);
                    if (seen == 0) {
                        // базовая точка: то, что уже есть при первом запуске, не уведомляем
                        sp.edit().putLong(c.id, c.updatedAt).apply();
                        continue;
                    }
                    if (c.updatedAt > seen) {
                        if (fromOther) {
                            String title = (c.title == null || c.title.isEmpty()) ? "Новое сообщение" : c.title;
                            WkNotifier.show(MainActivity.this, c.id, title, c.lastText == null ? "" : c.lastText);
                        }
                        sp.edit().putLong(c.id, c.updatedAt).apply();
                    }
                }
            } catch (Exception ignored) {}
        }).start();
    }

    // ===================== ПАМЯТЬ =====================

    // декод base64 сразу с уменьшением до maxDim по большей стороне: вместо битмапа
    // 2160px (~25 МБ) получаем нужный размер — в 4–9 раз меньше памяти
    private static Bitmap decodeScaled(String b64, int maxDim) {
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

    // ===================== РАЗДЕЛ «О НАС» =====================

    // собирается кодом один раз: логотип, титры, версия. Текст правится здесь.
    private void buildAboutView() {
        if (viewAbout == null) return;
        viewAbout.removeAllViews();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(60, 100, 60, 60);
        box.setBackgroundColor(WkTheme.card());
        viewAbout.addView(box, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView ivLogo = new ImageView(this);
        ivLogo.setImageResource(R.mipmap.ic_launcher);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(320, 320);
        lp.bottomMargin = 48;
        ivLogo.setLayoutParams(lp);
        box.addView(ivLogo);

        box.addView(aboutLine("WkoNtakt", 19, WkTheme.text(), 4));
        box.addView(aboutLine("Wrisknuk Corporations", 18, WkTheme.text(), 4));
        box.addView(aboutLine("2026 г.", 18, WkTheme.text(), 24));

        box.addView(aboutLine("Соцсеть была основана на", 16, WkTheme.text(), 4));
        box.addView(aboutLine("исходном коде мессенджера «PIK»", 16, WkTheme.text(), 32));

        box.addView(aboutLine("Разработчик мессенджера «PIK» и", 16, WkTheme.text(), 4));
        box.addView(aboutLine("исходного кода: Mikhan", 16, WkTheme.text(), 20));

        box.addView(aboutLine("Разработчик соцсети: Wrisknuk", 16, WkTheme.text(), 20));

        box.addView(aboutLine("Тестеры: Wrisknuk, Гусеница Фёдор", 16, WkTheme.text(), 48));

        box.addView(aboutLine("Версия: 3.0", 18, WkTheme.text(), 24));
    }

    private TextView aboutLine(String text, int sizeSp, int color, int topMarginDp) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER_HORIZONTAL);
        tv.setTextSize(sizeSp);
        tv.setTextColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (topMarginDp * getResources().getDisplayMetrics().density);
        tv.setLayoutParams(lp);
        return tv;
    }

    // ===================== ИСТОРИИ =====================

    private void buildStoriesHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(WkTheme.card());
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        storiesRow = new LinearLayout(this);
        storiesRow.setOrientation(LinearLayout.HORIZONTAL);
        storiesRow.setGravity(Gravity.CENTER_VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        storiesRow.setPadding(pad, pad, pad, pad);
        hs.addView(storiesRow);
        header.addView(hs);
        lvRecs.addHeaderView(header, null, false);
    }

    private boolean isStoryViewed(String id) {
        return getSharedPreferences("wk_stories", MODE_PRIVATE).getBoolean(id, false);
    }

    private void markStoryViewed(String id) {
        getSharedPreferences("wk_stories", MODE_PRIVATE).edit().putBoolean(id, true).apply();
    }

    private void loadStories() {
        new Thread(() -> {
            try {
                List<PikApi.StoryItem> all = PikApi.loadStoryIndex();
                Collections.sort(all, (a, b) -> Long.compare(b.createdAt, a.createdAt));
                // группируем по автору: первый в группе — самая свежая история
                final java.util.Map<String, List<PikApi.StoryItem>> byAuthor = new java.util.LinkedHashMap<>();
                for (PikApi.StoryItem s : all) {
                    List<PikApi.StoryItem> lst = byAuthor.get(s.authorId);
                    if (lst == null) { lst = new ArrayList<>(); byAuthor.put(s.authorId, lst); }
                    lst.add(s);
                }
                runOnUiThread(() -> renderStoriesRow(byAuthor));
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Истории: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void renderStoriesRow(java.util.Map<String, List<PikApi.StoryItem>> byAuthor) {
        if (storiesRow == null) return;
        float den = getResources().getDisplayMetrics().density;
        int sz = (int) (64 * den);
        storiesRow.removeAllViews();

        ImageView ivPlus = new ImageView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
        lp.setMargins(0, 0, (int) (20 * den), 0);
        ivPlus.setLayoutParams(lp);
        ivPlus.setImageBitmap(plusCircle());
        ivPlus.setOnClickListener(v -> showStorySourceDialog());
        storiesRow.addView(ivPlus);

        for (final java.util.Map.Entry<String, List<PikApi.StoryItem>> e : byAuthor.entrySet()) {
            boolean unviewed = false;
            for (PikApi.StoryItem s : e.getValue()) {
                if (!isStoryViewed(s.id)) { unviewed = true; break; }
            }
            final Bitmap circle = storyCircle(e.getKey(), unviewed);
            String nm = e.getValue().get(0).authorName;
            if (nm == null || nm.isEmpty()) nm = PikApi.nameOf(e.getKey());
            final String authorName = (nm == null || nm.isEmpty()) ? "История" : nm;
            ImageView iv = new ImageView(this);
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(sz, sz);
            lp2.setMargins(0, 0, (int) (20 * den), 0);
            iv.setLayoutParams(lp2);
            iv.setImageBitmap(circle);
            iv.setOnClickListener(v -> openStoriesForAuthor(e.getKey(), authorName, e.getValue()));
            storiesRow.addView(iv);
        }
    }

    // круглая маска аватара + кольцо: цветное — есть непросмотренные, серое — всё просмотрено
    private Bitmap storyCircle(String uid, boolean hasUnviewed) {
        String key = "st_" + uid + (hasUnviewed ? "_1" : "_0");
        Bitmap b = bmpCache.get(key);
        if (b != null) return b;
        int size = 96;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Bitmap av = decodeScaled(PikApi.avatarOf(uid), 96);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (av != null) {
            Bitmap scaled = Bitmap.createScaledBitmap(av, size, size, true);
            fill.setShader(new BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        } else {
            fill.setColor(WkTheme.accent());
        }
        c.drawCircle(size / 2f, size / 2f, size / 2f - 6, fill);
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(6);
        ring.setColor(hasUnviewed ? WkTheme.accent() : 0xFFB0B0B0);
        c.drawCircle(size / 2f, size / 2f, size / 2f - 3, ring);
        bmpCache.put(key, out);
        return out;
    }

    private Bitmap plusCircle() {
        int size = 96;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(WkTheme.hover());
        c.drawCircle(size / 2f, size / 2f, size / 2f, fill);
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setColor(WkTheme.accent());
        text.setTextSize(52);
        text.setTextAlign(Paint.Align.CENTER);
        int yPos = (int) ((size / 2f) - ((text.descent() + text.ascent()) / 2));
        c.drawText("＋", size / 2f, yPos, text);
        return out;
    }

    private void showStorySourceDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Новая история")
                .setItems(new CharSequence[]{"Фото", "Видео (до 7 сек)"}, (d, which) -> {
                    if (which == 0) {
                        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                        i.setType("image/*");
                        startActivityForResult(Intent.createChooser(i, "Выберите фото"), REQ_STORY_PHOTO);
                    } else {
                        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                        i.setType("video/*");
                        startActivityForResult(Intent.createChooser(i, "Выберите видео (до 7 секунд)"), REQ_STORY_VIDEO);
                    }
                })
                .show();
    }

    private void handleStoryPhoto(final Uri uri) {
        new Thread(() -> {
            try {
                String b64 = PikApi.compressUriToBase64(this, uri, 720);
                if (b64.isEmpty()) {
                    runOnUiThread(() -> Toast.makeText(this, "Не удалось обработать фото", Toast.LENGTH_SHORT).show());
                    return;
                }
                PikApi.publishStory("photo", b64, "");
                runOnUiThread(() -> { Toast.makeText(this, "История опубликована", Toast.LENGTH_SHORT).show(); loadStories(); });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + rootMessage(e), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    // публикация видео-истории: строго до 7 секунд и до 700 КБ (один документ Firestore)
    private void handleStoryVideo(final Uri uri) {
        new Thread(() -> {
            try {
                MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                mmr.setDataSource(this, uri);
                String durS = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                Bitmap frame = null;
                long ms = 0;
                try { ms = durS == null ? 0 : Long.parseLong(durS); } catch (NumberFormatException ignored) {}
                if (ms > MAX_STORY_VIDEO_MS) {
                    mmr.release();
                    runOnUiThread(() -> Toast.makeText(this, "Видео дольше 7 секунд — история не подойдёт", Toast.LENGTH_SHORT).show());
                    return;
                }
                try { frame = mmr.getFrameAtTime(0); } catch (Exception ignored) {}
                mmr.release();

                InputStream in = getContentResolver().openInputStream(uri);
                if (in == null) return;
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                long total = 0;
                boolean tooBig = false;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > 700L * 1024) { tooBig = true; break; }
                    bos.write(buf, 0, n);
                }
                in.close();
                if (tooBig) {
                    runOnUiThread(() -> Toast.makeText(this, "Видео больше 700 КБ — история не подойдёт", Toast.LENGTH_SHORT).show());
                    return;
                }
                String thumb = "";
                if (frame != null) {
                    int w = frame.getWidth(), h = frame.getHeight();
                    if (Math.max(w, h) > 360) {
                        float scale = 360f / Math.max(w, h);
                        frame = Bitmap.createScaledBitmap(frame, Math.round(w * scale), Math.round(h * scale), true);
                    }
                    ByteArrayOutputStream tb = new ByteArrayOutputStream();
                    frame.compress(Bitmap.CompressFormat.JPEG, 60, tb);
                    thumb = Base64.encodeToString(tb.toByteArray(), Base64.DEFAULT);
                }
                PikApi.publishStory("video", Base64.encodeToString(bos.toByteArray(), Base64.DEFAULT), thumb);
                runOnUiThread(() -> { Toast.makeText(this, "История опубликована", Toast.LENGTH_SHORT).show(); loadStories(); });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка истории: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    // просмотр историй автора: тап по экрану — следующая, в конце — закрытие
    private void openStoriesForAuthor(final String authorUid, final String authorName, final List<PikApi.StoryItem> items) {
        viewStories = new ArrayList<>(items);
        viewStoryIdx = 0;
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(authorName)
                .setPositiveButton("Закрыть", null)
                .setOnDismissListener(d -> {
                    storyDialog = null;
                    storyMediaBox = null;
                    tvStoryCounter = null;
                })
                .create();
        storyDialog = dlg;
        float den = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (12 * den), (int) (12 * den), (int) (12 * den), (int) (12 * den));
        box.setBackgroundColor(0xFF101418);
        tvStoryCounter = new TextView(this);
        tvStoryCounter.setTextColor(0xFFFFFFFF);
        tvStoryCounter.setTextSize(13);
        box.addView(tvStoryCounter);
        storyMediaBox = new FrameLayout(this);
        storyMediaBox.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (420 * den)));
        box.addView(storyMediaBox);
        TextView hint = new TextView(this);
        hint.setText("Тап по экрану — следующая история");
        hint.setTextColor(0xFF999999);
        hint.setTextSize(12);
        hint.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(hint);
        dlg.setView(box);
        dlg.show();
        renderCurrentStory();
    }

    private void renderCurrentStory() {
        if (storyDialog == null || storyMediaBox == null) return;
        if (viewStoryIdx >= viewStories.size()) { storyDialog.dismiss(); return; }
        final PikApi.StoryItem s = viewStories.get(viewStoryIdx);
        markStoryViewed(s.id);
        if (tvStoryCounter != null) tvStoryCounter.setText((viewStoryIdx + 1) + " / " + viewStories.size());
        new Thread(() -> {
            try {
                final String[] mt = PikApi.loadStoryMedia(s.id);
                runOnUiThread(() -> {
                    if (storyMediaBox == null) return;
                    storyMediaBox.removeAllViews();
                    if ("video".equals(s.type)) {
                        try {
                            File f = new File(getCacheDir(), "story_" + s.id + ".mp4");
                            FileOutputStream fo = new FileOutputStream(f);
                            fo.write(Base64.decode(mt[0], Base64.DEFAULT));
                            fo.close();
                            VideoView vv = new VideoView(MainActivity.this);
                            vv.setLayoutParams(new FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                            vv.setVideoPath(f.getAbsolutePath());
                            vv.setOnCompletionListener(mp -> advanceStory());
                            vv.setOnClickListener(v -> advanceStory());
                            storyMediaBox.addView(vv);
                            vv.start();
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this, "Ошибка видео: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                            advanceStory();
                        }
                    } else {
                        int maxDim = Math.max(getResources().getDisplayMetrics().widthPixels,
                                getResources().getDisplayMetrics().heightPixels);
                        Bitmap bmp = decodeScaled(mt[0], maxDim);
                        if (bmp == null && mt[1] != null && !mt[1].isEmpty()) bmp = decodeScaled(mt[1], maxDim);
                        if (bmp == null) { advanceStory(); return; }
                        ImageView iv = new ImageView(MainActivity.this);
                        iv.setImageBitmap(bmp);
                        iv.setAdjustViewBounds(true);
                        iv.setOnClickListener(v -> advanceStory());
                        storyMediaBox.addView(iv);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    Toast.makeText(MainActivity.this, "История: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                    advanceStory();
                });
            }
        }).start();
    }

    private void advanceStory() {
        runOnUiThread(() -> {
            if (storyDialog == null) return;
            viewStoryIdx++;
            if (viewStoryIdx >= viewStories.size()) { storyDialog.dismiss(); return; }
            renderCurrentStory();
        });
    }

    private void showSettingsDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 0);

        final Button btnTheme = new Button(this);
        btnTheme.setText(WkTheme.isDark() ? "☀ Светлая тема" : "🌙 Тёмная тема");
        btnTheme.setTextColor(0xFFFFFFFF);
        btnTheme.setBackgroundColor(WkTheme.accent());
        btnTheme.setOnClickListener(v -> {
            WkTheme.setDark(this, !WkTheme.isDark());
            recreate();
        });
        box.addView(btnTheme);

        final TextView lblFont = new TextView(this);
        lblFont.setText("Размер текста в чатах: " + WkTheme.msgFontSp());
        lblFont.setTextColor(WkTheme.text());
        lblFont.setPadding(0, 30, 0, 10);
        box.addView(lblFont);
        SeekBar sbFont = new SeekBar(this);
        sbFont.setMax(11);
        sbFont.setProgress(WkTheme.msgFontSp() - 12);
        sbFont.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean u) {
                lblFont.setText("Размер текста в чатах: " + (v + 12));
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {
                WkTheme.setMsgFontSp(MainActivity.this, s.getProgress() + 12);
            }
        });
        box.addView(sbFont);

        final TextView lblScale = new TextView(this);
        lblScale.setText("Масштаб интерфейса: " + WkTheme.uiScalePct() + "%");
        lblScale.setTextColor(WkTheme.text());
        lblScale.setPadding(0, 30, 0, 10);
        box.addView(lblScale);
        SeekBar sbScale = new SeekBar(this);
        sbScale.setMax(12);
        sbScale.setProgress((WkTheme.uiScalePct() - 80) / 5);
        sbScale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean u) {
                lblScale.setText("Масштаб интерфейса: " + (80 + v * 5) + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {
                WkTheme.setUiScale(MainActivity.this, 80 + s.getProgress() * 5);
                recreate();
            }
        });
        box.addView(sbScale);

        LinearLayout wallRow = new LinearLayout(this);
        wallRow.setOrientation(LinearLayout.HORIZONTAL);
        Button btnWall = new Button(this);
        btnWall.setText(WkTheme.chatWall().isEmpty() ? "Выбрать обои чата" : "Заменить обои чата");
        btnWall.setTextColor(0xFFFFFFFF);
        btnWall.setBackgroundColor(WkTheme.accent());
        btnWall.setOnClickListener(v -> pickImage(REQ_WALLPAPER));
        wallRow.addView(btnWall);
        Button btnWallClear = new Button(this);
        btnWallClear.setText("Сбросить");
        btnWallClear.setTextColor(WkTheme.text());
        btnWallClear.setBackgroundColor(WkTheme.hover());
        btnWallClear.setOnClickListener(v -> {
            WkTheme.setChatWall(MainActivity.this, null);
            Toast.makeText(MainActivity.this, "Обои сброшены", Toast.LENGTH_SHORT).show();
        });
        wallRow.addView(btnWallClear);
        box.addView(wallRow);

        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("Настройки")
                .setView(box)
                .setPositiveButton("Готово", null)
                .show();

        // красим сам диалог под тему
        d.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(WkTheme.card()));
        int titleId = getResources().getIdentifier("alertTitle", "id", "android");
        if (titleId != 0) {
            TextView t = d.findViewById(titleId);
            if (t != null) t.setTextColor(WkTheme.text());
        }
        d.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(WkTheme.link());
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

    private void showErrorBox(String where, Throwable e) {
        Throwable t = e;
        while (t.getCause() != null) t = t.getCause();
        String msg = (t.getMessage() == null || t.getMessage().isEmpty()) ? "(текста нет)" : t.getMessage();
        new AlertDialog.Builder(this)
                .setTitle("Ошибка: " + where)
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show();
    }

    private void updateHeaderInfo() {
        tvDrawerName.setText(PikApi.myName);
        tvDrawerUser.setText("@" + PikApi.myUsername);
        ((TextView) findViewById(R.id.tvProfileName)).setText(PikApi.myName);
        ((TextView) findViewById(R.id.tvProfileUser)).setText("@" + PikApi.myUsername);
        etStatus.setText(PikApi.myStatus);
        Bitmap bmp = decodeScaled(PikApi.myAvatar, 256);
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
        else if ("recs".equals(sec)) { tvTopTitle.setText("Новости"); loadRecs(); loadStories(); }
        else if ("channels".equals(sec)) { tvTopTitle.setText("Каналы"); showChannelList(); }
        else if ("about".equals(sec)) { tvTopTitle.setText("О нас"); }
    }

    private void openOtherProfile(String uid) {
        if (uid == null || uid.isEmpty()) return;
        if (uid.equals(PikApi.myUid)) { showSection("profile"); return; }
        prevSection = currentSection;
        lastViewedUid = uid;
        currentSection = "user";
        showOnly("user");
        tvTopTitle.setText("Профиль");
        new Thread(() -> {
            try {
                final PikApi.UserInfoItem u = PikApi.loadUserInfo(uid);
                final List<PikApi.PostItem> wall = PikApi.loadUserWall(uid);
                enrichPosts(wall);
                runOnUiThread(() -> {
                    if (!"user".equals(currentSection)) return;
                    String n = u.name.isEmpty() ? "Профиль" : u.name;
                    tvTopTitle.setText(n);
                    tvOtherName.setText(n);
                    tvOtherUser.setText("@" + u.username);
                    tvOtherStatus.setText(u.status == null ? "" : u.status);
                    Bitmap bmp = decodeScaled(u.avatar, 256);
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
        clearPending();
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
                runOnUiThread(() -> showErrorBox("открытие канала", e));
            }
        }).start();
        loadChannelPosts();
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
            row.setBackgroundColor(WkTheme.card());

            ImageView iv = new ImageView(MainActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(100, 100);
            lp.setMargins(0, 0, 16, 0);
            iv.setLayoutParams(lp);
            Bitmap bmp = decodeScaled(c.avatar, 128);
            if (bmp != null) {
                iv.setImageBitmap(bmp);
                iv.setBackgroundColor(WkTheme.cardAlt());
            } else {
                iv.setBackgroundColor(WkTheme.accent());
            }
            row.addView(iv);

            LinearLayout texts = new LinearLayout(MainActivity.this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView tvName = new TextView(MainActivity.this);
            tvName.setText(c.title == null || c.title.isEmpty() ? "Чат" : c.title);
            tvName.setTextColor(WkTheme.link()); tvName.setTextSize(15);
            texts.addView(tvName);
            TextView tvLast = new TextView(MainActivity.this);
            String last = c.lastText == null ? "" : c.lastText;
            if (c.lastSender != null && c.lastSender.equals(PikApi.myUid) && !last.isEmpty()) last = "Вы: " + last;
            tvLast.setText(last);
            tvLast.setTextColor(WkTheme.muted()); tvLast.setTextSize(12);
            texts.addView(tvLast);
            row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            // бейдж непрочитанного: счётчик сообщений с сервера (unread в userChats)
            if (c.unread > 0) {
                TextView tvBadge = new TextView(MainActivity.this);
                tvBadge.setText(String.valueOf(Math.min(c.unread, 99)));
                tvBadge.setTextSize(12);
                tvBadge.setTextColor(0xFFFFFFFF);
                tvBadge.setPadding(12, 2, 12, 2);
                tvBadge.setBackgroundColor(0xFFE64646);
                tvBadge.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                bp.leftMargin = 12;
                tvBadge.setLayoutParams(bp);
                row.addView(tvBadge);
            }

            TextView tvTime = new TextView(MainActivity.this);
            tvTime.setText(PikApi.formatStamp(c.updatedAt));
            tvTime.setTextColor(WkTheme.muted()); tvTime.setTextSize(11);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tp.leftMargin = c.unread > 0 ? 4 : 12;
            tvTime.setLayoutParams(tp);
            row.addView(tvTime);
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
            row.setBackgroundColor(WkTheme.card());

            ImageView iv = new ImageView(MainActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(100, 100);
            lp.setMargins(0, 0, 16, 0);
            iv.setLayoutParams(lp);
            Bitmap bmp = decodeScaled(c.avatar, 128);
            if (bmp != null) {
                iv.setImageBitmap(bmp);
                iv.setBackgroundColor(WkTheme.cardAlt());
            } else {
                iv.setBackgroundColor(WkTheme.accent());
            }
            row.addView(iv);

            LinearLayout texts = new LinearLayout(MainActivity.this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView tvName = new TextView(MainActivity.this);
            String nm = c.name.isEmpty() ? "Канал" : c.name;
            if (c.handle != null && !c.handle.isEmpty()) nm += " · @" + c.handle;
            tvName.setText(nm);
            tvName.setTextColor(WkTheme.link()); tvName.setTextSize(15);
            texts.addView(tvName);
            TextView tvSub = new TextView(MainActivity.this);
            String sub = c.about.isEmpty() ? "" : c.about + " · ";
            sub += "подписчиков: " + c.subscribers;
            if (c.mine) sub += " · ваш канал";
            tvSub.setText(sub); tvSub.setTextColor(WkTheme.muted()); tvSub.setTextSize(12);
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
            } catch (Exception e) { runOnUiThread(() -> showErrorBox("посты канала", e)); }
        }).start();
    }

    // scope реакций и опросов: канальные посты — channelId, посты стены — uid автора
    private String scopeOf(PikApi.PostItem p) {
        if (p.isChannel && p.channelId != null && !p.channelId.isEmpty()) return p.channelId;
        if (p.authorId != null && !p.authorId.isEmpty()) return p.authorId;
        return "";
    }

    // один GET на scope (канал или автора) для реакций + один для голосов
    private void enrichPosts(List<PikApi.PostItem> posts) {
        java.util.Map<String, java.util.Map<String, PikApi.ReactionInfo>> reactsByScope = new java.util.HashMap<>();
        java.util.Map<String, java.util.Map<String, java.util.Map<Integer, Integer>>> votesByScope = new java.util.HashMap<>();
        java.util.Map<String, java.util.Map<String, Integer>> myVotesByScope = new java.util.HashMap<>();
        for (PikApi.PostItem p : posts) {
            String scope = scopeOf(p);
            if (scope.isEmpty()) continue;
            try {
                if (!reactsByScope.containsKey(scope)) {
                    reactsByScope.put(scope, PikApi.loadAllReactions(scope));
                }
            } catch (Exception ignored) { reactsByScope.put(scope, new java.util.HashMap<>()); }
            try {
                if (!votesByScope.containsKey(scope)) {
                    votesByScope.put(scope, PikApi.loadAllPollVotes(scope));
                    myVotesByScope.put(scope, PikApi.loadMyPollVotes(scope));
                }
            } catch (Exception ignored) {
                votesByScope.put(scope, new java.util.HashMap<>());
                myVotesByScope.put(scope, new java.util.HashMap<>());
            }
        }
        for (PikApi.PostItem p : posts) {
            String scope = scopeOf(p);
            if (scope.isEmpty()) continue;
            java.util.Map<String, PikApi.ReactionInfo> rr = reactsByScope.get(scope);
            if (rr != null) {
                PikApi.ReactionInfo ri = rr.get(p.id);
                if (ri != null) { p.reactionCounts = ri.counts; p.myReaction = ri.mine; }
            }
            java.util.Map<String, java.util.Map<Integer, Integer>> vv = votesByScope.get(scope);
            if (vv != null) {
                java.util.Map<Integer, Integer> c = vv.get(p.id);
                if (c != null) p.pollCounts = c;
            }
            java.util.Map<String, Integer> mv = myVotesByScope.get(scope);
            if (mv != null && mv.containsKey(p.id)) p.myPollVote = mv.get(p.id);
        }
    }

    private void reloadCurrentList() {
        if ("channels".equals(currentSection) && inChannelView) loadChannelPosts();
        else if ("recs".equals(currentSection)) { loadRecs(); loadStories(); }
        else if ("profile".equals(currentSection)) loadWall();
        else if ("user".equals(currentSection)) {
            openOtherProfile(lastViewedUid != null ? lastViewedUid : PikApi.myUid);
        }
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

    // долгий тап по «Начать чат»: название группы + ники участников через запятую
    private void showCreateGroupDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 0);
        final EditText etTitle = new EditText(this);
        etTitle.setHint("Название группы");
        box.addView(etTitle);
        final EditText etMembers = new EditText(this);
        etMembers.setHint("Участники через запятую: nick1, nick2\n(себя добавлять не нужно — войдёте автоматически)");
        etMembers.setMinLines(2);
        box.addView(etMembers);
        new AlertDialog.Builder(this)
                .setTitle("Новая группа")
                .setView(box)
                .setPositiveButton("Создать", (d, w) -> {
                    final String title = etTitle.getText().toString().trim();
                    List<String> members = new ArrayList<>();
                    for (String s : etMembers.getText().toString().split(",")) {
                        String t = s.trim().toLowerCase().replaceFirst("^@", "");
                        if (!t.isEmpty()) members.add(t);
                    }
                    if (title.isEmpty()) {
                        Toast.makeText(this, "Введите название", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    new Thread(() -> {
                        try {
                            final String gid = PikApi.createGroup(title, members);
                            runOnUiThread(() -> {
                                Toast.makeText(this, "Группа создана", Toast.LENGTH_SHORT).show();
                                loadChats();
                                Intent i = new Intent(this, ChatActivity.class);
                                i.putExtra("chatId", gid);
                                i.putExtra("chatTitle", title);
                                startActivity(i);
                            });
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + rootMessage(e), Toast.LENGTH_SHORT).show());
                        }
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
        Bitmap cur = decodeScaled(c.avatar, 400);
        if (cur != null) ivPreview.setImageBitmap(cur); else ivPreview.setBackgroundColor(WkTheme.accent());
        box.addView(ivPreview);
        Button btnPhoto = new Button(this);
        btnPhoto.setText("Фото канала");
        btnPhoto.setTextColor(0xFFFFFFFF);
        btnPhoto.setBackgroundColor(WkTheme.accent());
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

    // ===================== ЗАГРУЗКИ =====================

    private void loadChats() {
        new Thread(() -> {
            try {
                List<PikApi.ChatItem> loaded = PikApi.loadChats();
                chats = loaded;
                runOnUiThread(() -> lvDialogs.setAdapter(new DialogAdapter(chats)));
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void loadWall() {
        new Thread(() -> {
            try {
                final List<PikApi.PostItem> posts = PikApi.loadMyWall();
                enrichPosts(posts);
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
                final List<PikApi.PostItem> posts = PikApi.loadRecommendations();
                enrichPosts(posts);
                runOnUiThread(() -> {
                    recsAdapter = new PostAdapter(posts);
                    lvRecs.setAdapter(recsAdapter);
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void startNewChat() {
        String un = etSearchUser.getText().toString().trim().toLowerCase().replaceFirst("^@", "");
        if (un.isEmpty()) return;
        new Thread(() -> {
            try {
                final String chatId = PikApi.startDirectChatByUsername(un);
                runOnUiThread(() -> {
                    etSearchUser.setText("");
                    Intent i = new Intent(this, ChatActivity.class);
                    i.putExtra("chatId", chatId);
                    i.putExtra("chatTitle", un);
                    startActivity(i);
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    // ===================== ПУБЛИКАЦИЯ: ОБЩИЕ ВЛОЖЕНИЯ =====================

    private void pickPhotos() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(Intent.createChooser(intent, "Выберите фото (до 6)"), REQ_CHANNEL_PHOTO);
    }

    private void pickVideo() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("video/*");
        startActivityForResult(Intent.createChooser(intent, "Выберите видео (до 5 МБ)"), REQ_VIDEO);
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
        if (!pendingImages.isEmpty()) sb.append("Фото: ").append(pendingImages.size()).append(". ");
        if (pendingVoice != null) sb.append("Голос приложен. ");
        if (pendingAudio != null) sb.append("Аудио: ").append(pendingAudioName.isEmpty() ? "файл" : pendingAudioName).append(". ");
        if (pendingVideo != null) sb.append("Видео приложено. ");
        if (pendingPollQuestion != null) sb.append("Опрос: ").append(pendingPollQuestion).append(". ");
        return sb.toString().trim();
    }

    private void updateAttachHint() {
        String s = buildAttachSummary();
        if (s.isEmpty()) {
            tvWallPhotoState.setVisibility(View.GONE);
            tvChannelPhotoState.setVisibility(View.GONE);
        } else {
            tvWallPhotoState.setText(s);
            tvWallPhotoState.setVisibility(View.VISIBLE);
            tvChannelPhotoState.setText(s);
            tvChannelPhotoState.setVisibility(View.VISIBLE);
        }
        if (tvAttachState != null) tvAttachState.setText(s.isEmpty() ? "Вложений нет" : s);
    }

    private void showAttachMenu() {
        new AlertDialog.Builder(this)
                .setTitle("Прикрепить")
                .setItems(new CharSequence[]{
                        "Фото (до " + MAX_PHOTOS + ")",
                        "Аудио (до 5 МБ)",
                        "Видео (до 5 МБ)",
                        "Голосовое сообщение",
                        "Опрос"
                }, (d, which) -> {
                    if (which == 0) {
                        pickPhotos();
                    } else if (which == 1) {
                        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                        intent.setType("audio/*");
                        startActivityForResult(Intent.createChooser(intent, "Выберите аудио (до 5 МБ)"), REQ_CHANNEL_AUDIO);
                    } else if (which == 2) {
                        pickVideo();
                    } else if (which == 3) {
                        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                                == PackageManager.PERMISSION_GRANTED) {
                            startRecording();
                        } else {
                            ActivityCompat.requestPermissions(this,
                                    new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                        }
                    } else {
                        showPollDialog();
                    }
                })
                .show();
    }

    private void showPollDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 0);
        final EditText etQ = new EditText(this);
        etQ.setHint("Вопрос");
        box.addView(etQ);
        final EditText etOpts = new EditText(this);
        etOpts.setHint("Варианты, каждый с новой строки\n(от 2 до 6)");
        etOpts.setMinLines(4);
        etOpts.setGravity(Gravity.TOP);
        box.addView(etOpts);
        new AlertDialog.Builder(this)
                .setTitle("Опрос к посту")
                .setView(box)
                .setPositiveButton("Прикрепить", (d, w) -> {
                    String q = etQ.getText().toString().trim();
                    List<String> opts = new ArrayList<>();
                    for (String s : etOpts.getText().toString().split("\n")) {
                        String t = s.trim();
                        if (!t.isEmpty()) opts.add(t);
                        if (opts.size() >= 6) break;
                    }
                    if (q.isEmpty() || opts.size() < 2) {
                        Toast.makeText(this, "Нужен вопрос и хотя бы 2 варианта", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    pendingPollQuestion = q;
                    pendingPollOptions = opts;
                    updateAttachHint();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void showChannelPostDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 0);

        tvAttachState = new TextView(this);
        tvAttachState.setTextSize(12);
        tvAttachState.setTextColor(WkTheme.accent());
        tvAttachState.setText(buildAttachSummary().isEmpty() ? "Вложений нет" : buildAttachSummary());
        box.addView(tvAttachState);

        final EditText etText = new EditText(this);
        etText.setHint("Текст поста");
        etText.setMinLines(2);
        etText.setGravity(Gravity.TOP);
        box.addView(etText);

        LinearLayout rowBtns = new LinearLayout(this);
        rowBtns.setOrientation(LinearLayout.HORIZONTAL);
        btnClipInDialog = new Button(this);
        btnClipInDialog.setText("📎");
        btnClipInDialog.setTextColor(0xFFFFFFFF);
        btnClipInDialog.setBackgroundColor(WkTheme.accent());
        btnClipInDialog.setOnClickListener(v -> {
            if (recording) { stopRecording(true); return; }
            showAttachMenu();
        });
        rowBtns.addView(btnClipInDialog);
        Button btnPoll = new Button(this);
        btnPoll.setText("📊");
        btnPoll.setTextColor(0xFFFFFFFF);
        btnPoll.setBackgroundColor(WkTheme.accent());
        btnPoll.setOnClickListener(v -> showPollDialog());
        rowBtns.addView(btnPoll);
        box.addView(rowBtns);

        new AlertDialog.Builder(this)
                .setTitle("Публикация в канале")
                .setView(box)
                .setPositiveButton("Опубликовать", (d, w) -> {
                    String text = etText.getText().toString().trim();
                    if (text.isEmpty() && pendingImages.isEmpty() && pendingVoice == null
                            && pendingAudio == null && pendingVideo == null && pendingPollQuestion == null) {
                        Toast.makeText(this, "Пусто — нечего публиковать", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    final List<String> imgs = new ArrayList<>(pendingImages);
                    final String vc = pendingVoice, au = pendingAudio, auName = pendingAudioName;
                    final String pq = pendingPollQuestion;
                    final List<String> po = pendingPollOptions;
                    final String th = pendingThumb;
                    final String vd = pendingVideo, vdName = pendingVideoName, vdThumb = pendingVideoThumb;
                    clearPending();
                    tvAttachState = null;
                    btnClipInDialog = null;
                    new Thread(() -> {
                        try {
                            PikApi.publishChannelPost(currentChannelId, currentChannelName, text, imgs, vc, au, auName, pq, po, th, vd, vdName, vdThumb);
                            runOnUiThread(() -> { Toast.makeText(this, "Опубликовано", Toast.LENGTH_SHORT).show(); loadChannelPosts(); });
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + rootMessage(e), Toast.LENGTH_SHORT).show());
                        }
                    }).start();
                })
                .setNegativeButton("Отмена", (d, w) -> {
                    clearPending();
                    tvAttachState = null;
                    btnClipInDialog = null;
                })
                .show();
    }

    private void clearPending() {
        pendingImages.clear();
        pendingVoice = null;
        pendingAudio = null;
        pendingAudioName = "";
        pendingThumb = null;
        pendingVideo = null;
        pendingVideoName = "";
        pendingVideoThumb = null;
        pendingPollQuestion = null;
        pendingPollOptions = null;
        tvWallPhotoState.setVisibility(View.GONE);
        tvChannelPhotoState.setVisibility(View.GONE);
        updateAttachHint();
    }

    // ===================== ЗАПИСЬ И ПЛЕЕР =====================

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
            updateAttachHint();
        } catch (Exception e) {
            recording = false;
            if (btnClipInDialog != null) btnClipInDialog.setText("📎");
            Toast.makeText(this, "Микрофон недоступен: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void stopRecording(boolean sendIt) {
        if (!recording || recorder == null) return;
        try { recorder.stop(); } catch (Exception e) { voicePath = null; }
        try { recorder.release(); } catch (Exception e) {}
        recorder = null;
        recording = false;
        if (btnClipInDialog != null) btnClipInDialog.setText("📎");
        final String path = voicePath;
        voicePath = null;
        if (!sendIt || path == null) {
            if (path != null) new File(path).delete();
            return;
        }
        new Thread(() -> {
            try {
                File f = new File(path);
                FileInputStream in = new FileInputStream(f);
                byte[] buf = new byte[(int) f.length()];
                int read = in.read(buf);
                in.close();
                f.delete();
                if (read <= 0) return;
                pendingVoice = Base64.encodeToString(buf, Base64.DEFAULT);
                runOnUiThread(() -> updateAttachHint());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка записи: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    // воспроизведение: скачивание чанков — сетевая работа, обязана идти в фоне
    private void playMedia(String msgId, String b64, String name) {
        stopPlayback();
        new Thread(() -> {
            try {
                final String data = PikApi.resolveMedia(b64);
                byte[] d = Base64.decode(data, Base64.DEFAULT);
                String ext = ".mp3";
                if (name != null && name.contains(".")) {
                    ext = name.substring(name.lastIndexOf('.'));
                    if (ext.length() > 8) ext = ".mp3";
                }
                final File f = new File(getCacheDir(), "play_" + msgId + ext);
                FileOutputStream fo = new FileOutputStream(f);
                fo.write(d);
                fo.close();
                final MediaPlayer mp = new MediaPlayer();
                mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
                runOnUiThread(() -> { player = mp; playingId = msgId; });
                mp.setDataSource(f.getAbsolutePath());
                mp.setOnPreparedListener(p -> p.start());
                mp.setOnCompletionListener(p -> {
                    playingId = "";
                    p.release();
                    if (player == p) player = null;
                });
                mp.prepareAsync();
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "Ошибка воспроизведения: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void stopPlayback() {
        if (player == null) return;
        try { player.stop(); } catch (Exception e) {}
        try { player.release(); } catch (Exception e) {}
        player = null;
        playingId = "";
    }

    @Override
    protected void onPause() { stopPlayback(); stopRecording(false); super.onPause(); }
    @Override
    protected void onDestroy() {
        stopPlayback();
        stopRecording(false);
        notifHandler.removeCallbacks(notifPoller);
        bmpCache.evictAll();
        super.onDestroy();
    }

    // ===================== ВЫБОР ФАЙЛОВ =====================

    private void pickImage(int requestCode) {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        startActivityForResult(Intent.createChooser(intent, "Выберите фото"), requestCode);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode == REQ_AVATAR_PHOTO) {
            final Uri uri = data.getData();
            if (uri == null) return;
            new Thread(() -> {
                try {
                    PikApi.updateAvatar(PikApi.compressUriToBase64(this, uri, 400));
                    runOnUiThread(() -> { updateHeaderInfo(); Toast.makeText(this, "Аватар обновлён", Toast.LENGTH_SHORT).show(); });
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }).start();
        } else if (requestCode == REQ_CHANNEL_AVATAR) {
            final String chId = pendingAvatarChannelId;
            final Uri uri = data.getData();
            if (uri == null || chId == null) return;
            new Thread(() -> {
                try {
                    PikApi.updateChannelAvatar(chId, PikApi.compressUriToBase64(this, uri, 400));
                    runOnUiThread(() -> { Toast.makeText(this, "Фото канала обновлено", Toast.LENGTH_SHORT).show(); loadChannels(); });
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }).start();
        } else if (requestCode == REQ_CHANNEL_PHOTO) {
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
                    if (pendingImages.size() >= MAX_PHOTOS) break;
                    String[] ft = PikApi.compressPost(this, u);
                    if (ft[0].isEmpty()) continue;
                    if (pendingImages.isEmpty()) pendingThumb = ft[1];
                    pendingImages.add(ft[0]);
                }
                runOnUiThread(() -> updateAttachHint());
            }).start();
        } else if (requestCode == REQ_CHANNEL_AUDIO) {
            handleAudioPick(data.getData());
        } else if (requestCode == REQ_VIDEO) {
            handleVideoPick(data.getData());
        } else if (requestCode == REQ_STORY_PHOTO) {
            handleStoryPhoto(data.getData());
        } else if (requestCode == REQ_STORY_VIDEO) {
            handleStoryVideo(data.getData());
        } else if (requestCode == REQ_WALLPAPER) {
            final Uri uri = data.getData();
            if (uri == null) return;
            new Thread(() -> {
                String b64 = PikApi.compressUriToBase64(this, uri, 720);
                if (!b64.isEmpty()) WkTheme.setChatWall(this, b64);
                runOnUiThread(() -> Toast.makeText(this,
                        b64.isEmpty() ? "Не удалось обработать обои" : "Обои установлены",
                        Toast.LENGTH_SHORT).show());
            }).start();
        }
    }

    private void handleAudioPick(final Uri uri) {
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
                    runOnUiThread(() -> Toast.makeText(this, "Аудио больше 5 МБ — выберите файл поменьше или обрежьте", Toast.LENGTH_LONG).show());
                    return;
                }
                String b64 = Base64.encodeToString(bos.toByteArray(), Base64.DEFAULT);
                runOnUiThread(() -> {
                    tvWallPhotoState.setText("Загружаем аудио…");
                    tvWallPhotoState.setVisibility(View.VISIBLE);
                    tvChannelPhotoState.setText("Загружаем аудио…");
                    tvChannelPhotoState.setVisibility(View.VISIBLE);
                });
                if (b64.length() > CHUNK_THRESHOLD) {
                    pendingAudio = "chunk:" + PikApi.uploadFile(b64);
                } else {
                    pendingAudio = b64;
                }
                pendingAudioName = displayName(uri);
                runOnUiThread(() -> updateAttachHint());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка аудио: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    // видео: читаем по частям, большие файлы уходят чанками, миниатюра — первый кадр
    private void handleVideoPick(final Uri uri) {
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
                    if (total > MAX_VIDEO_BYTES) { tooBig = true; break; }
                    bos.write(buf, 0, n);
                }
                in.close();
                if (tooBig) {
                    runOnUiThread(() -> Toast.makeText(this, "Видео больше 5 МБ — выберите короткий ролик или обрежьте", Toast.LENGTH_LONG).show());
                    return;
                }
                String thumb = "";
                try {
                    MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                    mmr.setDataSource(this, uri);
                    Bitmap frame = mmr.getFrameAtTime(0);
                    mmr.release();
                    if (frame != null) {
                        int w = frame.getWidth(), h = frame.getHeight();
                        if (Math.max(w, h) > 360) {
                            float scale = 360f / Math.max(w, h);
                            frame = Bitmap.createScaledBitmap(frame, Math.round(w * scale), Math.round(h * scale), true);
                        }
                        ByteArrayOutputStream tb = new ByteArrayOutputStream();
                        frame.compress(Bitmap.CompressFormat.JPEG, 60, tb);
                        thumb = Base64.encodeToString(tb.toByteArray(), Base64.DEFAULT);
                    }
                } catch (Exception ignored) {}
                final String th = thumb;
                String b64 = Base64.encodeToString(bos.toByteArray(), Base64.DEFAULT);
                runOnUiThread(() -> {
                    tvWallPhotoState.setText("Загружаем видео…");
                    tvWallPhotoState.setVisibility(View.VISIBLE);
                    tvChannelPhotoState.setText("Загружаем видео…");
                    tvChannelPhotoState.setVisibility(View.VISIBLE);
                });
                if (b64.length() > CHUNK_THRESHOLD) {
                    pendingVideo = "chunk:" + PikApi.uploadFile(b64);
                } else {
                    pendingVideo = b64;
                }
                pendingVideoName = displayName(uri);
                pendingVideoThumb = th;
                runOnUiThread(() -> updateAttachHint());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка видео: " + e.getMessage(), Toast.LENGTH_SHORT).show());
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

    // ===================== ВЗАИМОДЕЙСТВИЯ С ПОСТАМИ =====================

    private void toggleReactionFor(final PikApi.PostItem p, final String emoji) {
        final String scope = scopeOf(p);
        if (scope.isEmpty()) return;
        new Thread(() -> {
            try {
                PikApi.toggleReaction(scope, p.id, emoji);
                runOnUiThread(() -> reloadCurrentList());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void votePost(final PikApi.PostItem p, final int optIdx) {
        final String scope = scopeOf(p);
        if (scope.isEmpty()) return;
        new Thread(() -> {
            try {
                PikApi.votePoll(scope, p.id, optIdx);
                runOnUiThread(() -> reloadCurrentList());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка голосования: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void showPostMenu(final PikApi.PostItem p) {
        List<String> items = new ArrayList<>();
        boolean mine = p.authorId != null && p.authorId.equals(PikApi.myUid);
        if (!p.isChannel && p.authorId != null && !p.authorId.isEmpty() && !p.authorId.equals(PikApi.myUid)) {
            items.add("Открыть профиль автора");
        }
        if (mine || (p.isChannel && currentChannelId != null && currentChannelId.equals(p.channelId))) {
            items.add("Удалить");
        }
        if (items.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle("Пост")
                .setItems(items.toArray(new CharSequence[0]), (d, which) -> {
                    String what = items.get(which);
                    if ("Открыть профиль автора".equals(what)) openOtherProfile(p.authorId);
                    else if ("Удалить".equals(what)) confirmDeletePost(p);
                })
                .show();
    }

    private void confirmDeletePost(final PikApi.PostItem p) {
        new AlertDialog.Builder(this)
                .setTitle("Удалить пост?")
                .setMessage("Пост будет удалён безвозвратно.")
                .setPositiveButton("Удалить", (d, w) -> {
                    new Thread(() -> {
                        try {
                            if (p.isChannel) PikApi.deleteChannelPost(p.channelId, p.id);
                            else PikApi.deleteWallPost(p.id);
                            PikApi.deleteFile(p.video);
                            PikApi.deleteFile(p.audio);
                            runOnUiThread(() -> reloadCurrentList());
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                        }
                    }).start();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    // ===================== КАРТИНКИ: КЕШ И ПРОСМОТР =====================

    // декод с уменьшением: в ленте достаточно 720px, полная картинка декодируется только при просмотре
    private Bitmap cachedFull(String postId, int idx, String b64) {
        if (b64 == null || b64.isEmpty()) return null;
        String key = postId + "_" + idx;
        Bitmap b = bmpCache.get(key);
        if (b == null) {
            b = decodeScaled(b64, 720);
            if (b != null) bmpCache.put(key, b);
        }
        return b;
    }

    private Bitmap cachedThumb(String postId, String thumb, String fallbackFull) {
        Bitmap t = null;
        if (thumb != null && !thumb.isEmpty()) {
            t = bmpCache.get(postId + "_t");
            if (t == null) {
                t = decodeScaled(thumb, 360);
                if (t != null) bmpCache.put(postId + "_t", t);
            }
        }
        if (t == null) t = cachedFull(postId, 0, fallbackFull);
        return t;
    }

    private void showFullImage(String b64) {
        if (b64 == null || b64.isEmpty()) return;
        int maxDim = Math.max(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels);
        Bitmap bmp = decodeScaled(b64, maxDim);
        if (bmp == null) return;
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(bmp);
        iv.setAdjustViewBounds(true);
        new AlertDialog.Builder(this).setView(iv).setPositiveButton("Закрыть", null).show();
    }

    // ===================== ПРОСМОТР ВИДЕО =====================

    // чанки скачиваются в фоне через resolveMedia, файл кеша система чистит сама
    private void playVideoDialog(final PikApi.PostItem p) {
        if (p.video == null || p.video.isEmpty()) return;
        Toast.makeText(this, "Готовим видео…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                String data = PikApi.resolveMedia(p.video);
                byte[] d = Base64.decode(data, Base64.DEFAULT);
                final File f = new File(getCacheDir(), "vid_" + p.id + ".mp4");
                FileOutputStream fo = new FileOutputStream(f);
                fo.write(d);
                fo.close();
                runOnUiThread(() -> {
                    VideoView vv = new VideoView(MainActivity.this);
                    vv.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 700));
                    vv.setVideoPath(f.getAbsolutePath());
                    vv.setMediaController(new android.widget.MediaController(MainActivity.this));
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle(p.videoName == null || p.videoName.isEmpty() ? "Видео" : p.videoName)
                            .setView(vv)
                            .setPositiveButton("Закрыть", (d2, w2) -> {
                                vv.stopPlayback();
                                f.delete();
                            })
                            .show();
                    vv.start();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "Ошибка видео: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    // ===================== АДАПТЕР ПОСТОВ =====================

    private class PostAdapter extends ArrayAdapter<PikApi.PostItem> {
        PostAdapter(List<PikApi.PostItem> items) { super(MainActivity.this, 0, items); }
        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            final PikApi.PostItem p = getItem(position);
            LinearLayout outer = new LinearLayout(MainActivity.this);
            outer.setOrientation(LinearLayout.VERTICAL);
            outer.setPadding(12, 8, 12, 8);
            outer.setBackgroundColor(WkTheme.bg());

            LinearLayout card = new LinearLayout(MainActivity.this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(16, 12, 16, 12);
            card.setBackgroundColor(WkTheme.card());
            card.setOnLongClickListener(v -> { showPostMenu(p); return true; });
            outer.addView(card);

            // автор: тап по имени/аватару — в канал (для канальных постов) или в профиль автора
            LinearLayout authorRow = new LinearLayout(MainActivity.this);
            authorRow.setOrientation(LinearLayout.HORIZONTAL);
            authorRow.setGravity(Gravity.CENTER_VERTICAL);
            Bitmap av = decodeScaled(p.authorAvatar, 128);
            if (av != null) {
                ImageView iv = new ImageView(MainActivity.this);
                iv.setImageBitmap(av);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(72, 72);
                ap.setMargins(0, 0, 12, 0);
                iv.setLayoutParams(ap);
                iv.setOnClickListener(v -> openAuthorOrChannel(p));
                authorRow.addView(iv);
            }
            TextView tvAuthor = new TextView(MainActivity.this);
            tvAuthor.setText(p.authorTitle == null || p.authorTitle.isEmpty() ? "Автор" : p.authorTitle);
            tvAuthor.setTextColor(WkTheme.link()); tvAuthor.setTextSize(14);
            tvAuthor.setOnClickListener(v -> openAuthorOrChannel(p));
            authorRow.addView(tvAuthor);
            card.addView(authorRow);

            TextView tvTime = new TextView(MainActivity.this);
            tvTime.setText(PikApi.formatStamp(p.createdAt));
            tvTime.setTextColor(WkTheme.muted()); tvTime.setTextSize(11);
            card.addView(tvTime);

            // видео: миниатюра-кадр с подписью, тап открывает плеер
            if (p.video != null && !p.video.isEmpty()) {
                Bitmap vt = (p.videoThumb != null && !p.videoThumb.isEmpty())
                        ? cachedFull(p.id, 99, p.videoThumb) : null;
                if (vt != null) {
                    LinearLayout vidRow = new LinearLayout(MainActivity.this);
                    vidRow.setOrientation(LinearLayout.VERTICAL);
                    ImageView iv = new ImageView(MainActivity.this);
                    iv.setImageBitmap(vt);
                    iv.setAdjustViewBounds(true);
                    iv.setMaxHeight(400);
                    iv.setPadding(0, 4, 0, 4);
                    iv.setOnClickListener(v -> playVideoDialog(p));
                    vidRow.addView(iv);
                    TextView tvVid = new TextView(MainActivity.this);
                    String vn = (p.videoName == null || p.videoName.isEmpty()) ? "Видео" : p.videoName;
                    tvVid.setText("▶ " + vn);
                    tvVid.setTextColor(WkTheme.link()); tvVid.setTextSize(13);
                    tvVid.setOnClickListener(v -> playVideoDialog(p));
                    vidRow.addView(tvVid);
                    card.addView(vidRow);
                } else {
                    Button btnVideo = new Button(MainActivity.this);
                    String vn = (p.videoName == null || p.videoName.isEmpty()) ? "Видео" : p.videoName;
                    btnVideo.setText("▶ " + vn);
                    btnVideo.setTextSize(14);
                    btnVideo.setBackgroundColor(WkTheme.hover());
                    btnVideo.setTextColor(WkTheme.text());
                    btnVideo.setOnClickListener(v -> playVideoDialog(p));
                    card.addView(btnVideo);
                }
            }

            if (p.voice != null && !p.voice.isEmpty()) {
                Button btnVoice = new Button(MainActivity.this);
                btnVoice.setText(p.id.equals(playingId) ? "■" : "▶");
                btnVoice.setTextSize(16);
                btnVoice.setBackgroundColor(WkTheme.hover());
                btnVoice.setTextColor(WkTheme.text());
                final String pid = p.id, vb64 = p.voice;
                btnVoice.setOnClickListener(v -> {
                    if (pid.equals(playingId)) { stopPlayback(); btnVoice.setText("▶"); }
                    else { playMedia(pid, vb64, "voice.aac"); btnVoice.setText("■"); }
                });
                card.addView(btnVoice);
            }
            if (p.audio != null && !p.audio.isEmpty()) {
                Button btnAudio = new Button(MainActivity.this);
                String label = (p.audioName == null || p.audioName.isEmpty()) ? "Аудио" : p.audioName;
                btnAudio.setText((p.id.equals(playingId) ? "■ " : "▶ ") + label);
                btnAudio.setTextSize(14);
                btnAudio.setBackgroundColor(WkTheme.hover());
                btnAudio.setTextColor(WkTheme.text());
                final String pid = p.id, ab64 = p.audio, nm = label;
                btnAudio.setOnClickListener(v -> {
                    if (pid.equals(playingId)) { stopPlayback(); btnAudio.setText("▶ " + nm); }
                    else { playMedia(pid, ab64, nm); btnAudio.setText("■ " + nm); }
                });
                card.addView(btnAudio);
            }

            if (p.pollQuestion != null && !p.pollQuestion.isEmpty() && p.pollOptions != null) {
                TextView tvQ = new TextView(MainActivity.this);
                tvQ.setText("📊 " + p.pollQuestion);
                tvQ.setTextColor(WkTheme.text()); tvQ.setTextSize(15);
                card.addView(tvQ);
                for (int i = 0; i < p.pollOptions.size(); i++) {
                    final int idx = i;
                    int cnt = 0;
                    if (p.pollCounts != null && p.pollCounts.containsKey(idx)) cnt = p.pollCounts.get(idx);
                    Button ob = new Button(MainActivity.this);
                    boolean mineVote = p.myPollVote == idx;
                    ob.setText(p.pollOptions.get(i) + " · " + cnt + (mineVote ? " ✓" : ""));
                    ob.setTextSize(14);
                    ob.setBackgroundColor(WkTheme.isDark() ? WkTheme.hover() : 0xFFEDEDED);
                    ob.setTextColor(WkTheme.text());
                    ob.setOnClickListener(v -> votePost(p, idx));
                    card.addView(ob);
                }
            }

            // изображения: первое — миниатюра, тап открывает полное
            if (p.images != null && !p.images.isEmpty()) {
                Bitmap t = cachedThumb(p.id, p.thumb, p.image);
                if (t != null) {
                    ImageView iv = new ImageView(MainActivity.this);
                    iv.setImageBitmap(t);
                    iv.setAdjustViewBounds(true);
                    iv.setMaxHeight(400);
                    iv.setPadding(0, 4, 0, 4);
                    final String full = p.image;
                    iv.setOnClickListener(v -> showFullImage(full));
                    card.addView(iv);
                }
                for (int i = 1; i < p.images.size(); i++) {
                    Bitmap bmp = cachedFull(p.id, i, p.images.get(i));
                    if (bmp != null) {
                        ImageView iv = new ImageView(MainActivity.this);
                        iv.setImageBitmap(bmp);
                        iv.setAdjustViewBounds(true);
                        iv.setMaxHeight(600);
                        iv.setPadding(0, 4, 0, 4);
                        final String full = p.images.get(i);
                        iv.setOnClickListener(v -> showFullImage(full));
                        card.addView(iv);
                    }
                }
            }

            if (p.text != null && !p.text.isEmpty()) {
                TextView tvText = new TextView(MainActivity.this);
                tvText.setText(p.text);
                tvText.setTextColor(WkTheme.text()); tvText.setTextSize(15);
                Linkify.addLinks(tvText, Linkify.WEB_URLS);
                tvText.setMovementMethod(LinkMovementMethod.getInstance());
                tvText.setLinkTextColor(WkTheme.link());
                card.addView(tvText);
            }

            LinearLayout reactRow = new LinearLayout(MainActivity.this);
            reactRow.setOrientation(LinearLayout.HORIZONTAL);
            for (final String em : REACTIONS) {
                int cnt = 0;
                if (p.reactionCounts != null && p.reactionCounts.containsKey(em)) cnt = p.reactionCounts.get(em);
                Button rb = new Button(MainActivity.this);
                rb.setText(cnt > 0 ? em + " " + cnt : em);
                rb.setTextSize(13);
                rb.setPadding(8, 0, 8, 0);
                rb.setTextColor(WkTheme.text());
                rb.setBackgroundColor(em.equals(p.myReaction)
                        ? (WkTheme.isDark() ? 0x334A76A8 : 0x33D9E7F7) : 0x00000000);
                if (!scopeOf(p).isEmpty()) rb.setOnClickListener(v -> toggleReactionFor(p, em));
                else rb.setEnabled(false);
                reactRow.addView(rb);
            }
            card.addView(reactRow);

            return outer;
        }
    }

    private void openAuthorOrChannel(final PikApi.PostItem p) {
        if (p.isChannel && p.channelId != null && !p.channelId.isEmpty()) {
            openChannel(p.channelId, p.channelName);
        } else if (p.authorId != null && !p.authorId.isEmpty()) {
            openOtherProfile(p.authorId);
        }
    }

    private void applyTheme() {
        findViewById(R.id.contentRoot).setBackgroundColor(WkTheme.bg());
        findViewById(R.id.topBar).setBackgroundColor(WkTheme.accent());
        findViewById(R.id.drawerHeader).setBackgroundColor(WkTheme.accent());

        int[] cards = {R.id.cardSearch, R.id.cardProfileTop, R.id.cardProfileComposer, R.id.cardRecsBar, R.id.cardChannelsBar, R.id.cardUserProfile, R.id.drawerPanel};
        for (int id : cards) findViewById(id).setBackgroundColor(WkTheme.card());

        ListView[] lists = {lvDialogs, lvWall, lvRecs, lvChannels, lvOtherWall};
        for (ListView lv : lists) {
            if (lv == null) continue;
            lv.setBackgroundColor(WkTheme.card());
            lv.setDivider(new android.graphics.drawable.ColorDrawable(WkTheme.divider()));
            lv.setDividerHeight(1);
        }

        int[] navs = {R.id.navMessages, R.id.navProfile, R.id.navRecs, R.id.navChannels, R.id.navAbout, R.id.navSettings, R.id.navLogout};
        for (int id : navs) {
            Button b = findViewById(id);
            if (b == null) continue;
            b.setBackgroundColor(WkTheme.card());
            b.setTextColor(R.id.navLogout == id ? 0xFFE64646 : WkTheme.text());
        }

        // докрашиваем кнопки шапок и экранов, чьи стили жили в XML:
        // обновления, поиск чата, скрепки, отправки, подписка и прочие
        int[] accentButtons = {R.id.btnMenu, R.id.btnRefreshChats, R.id.btnStartChat,
                R.id.btnRefreshRecs, R.id.btnCreateChannel, R.id.btnChannelBack,
                R.id.btnChannelPost, R.id.btnChannelAttach, R.id.btnSubscribe,
                R.id.btnRefreshChannels, R.id.btnWallSend, R.id.btnWallAttach,
                R.id.btnSaveStatus, R.id.btnChangeAvatar, R.id.btnOtherBack};
        for (int id : accentButtons) {
            View v = findViewById(id);
            if (v == null) continue;
            v.setBackgroundColor(WkTheme.accent());
            if (v instanceof TextView) ((TextView) v).setTextColor(0xFFFFFFFF);
        }

        etStatus.setTextColor(WkTheme.text());
        etWallPost.setTextColor(WkTheme.text());
        etSearchUser.setTextColor(WkTheme.text());
        etStatus.setBackgroundColor(WkTheme.hover());
        etWallPost.setBackgroundColor(WkTheme.hover());
        etSearchUser.setBackgroundColor(WkTheme.hover());
        tvWallPhotoState.setTextColor(WkTheme.muted());
        tvChannelPhotoState.setTextColor(WkTheme.muted());
        tvOtherName.setTextColor(WkTheme.text());
        tvOtherUser.setTextColor(WkTheme.link());
        tvOtherStatus.setTextColor(WkTheme.muted());
        ((TextView) findViewById(R.id.tvProfileName)).setTextColor(WkTheme.text());
        ((TextView) findViewById(R.id.tvProfileUser)).setTextColor(WkTheme.link());
        ((TextView) findViewById(R.id.tvTopTitle)).setTextColor(0xFFFFFFFF);
        getWindow().setStatusBarColor(WkTheme.accent());
    }
}
