package com.wrisknuk.wkontakte;

import android.Manifest;
import android.content.ClipData;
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
import java.util.List;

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
    private static final long MAX_AUDIO_BYTES = 6L * 1024 * 1024; // 6 МБ
    // видео ограничено 7 МБ: base64 раздувает файл в 4/3 раза (~9,3 МБ),
    // а Firebase Realtime Database не принимает строку больше 10 МБ
    private static final long MAX_VIDEO_BYTES = 7L * 1024 * 1024;
    private static final long MAX_STORY_VIDEO_MS = 7000 + 200; // 7 секунд (+допуск на метаданные)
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
    private String lastViewedUid = null;

    // вложения публикации (общие для стены и каналов)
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
    private final java.util.Map<String, Bitmap> bmpCache = new java.util.HashMap<>();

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
    }

    @Override
    protected void onResume() {
        super.onResume();
        // вернулись из чата — обновляем список, чтобы новый и «подросшие» чаты встали на места
        if ("messages".equals(currentSection)) loadChats();
    }

    // ===================== РАЗДЕЛ «О НАС» =====================

    // собирается кодом один раз: логотип, титры, версия — как на макете.
    // Текст правится прямо здесь, в этих строках.
    private void buildAboutView() {
        if (viewAbout == null) return;
        viewAbout.removeAllViews(); // убираем старый «просто текст» из разметки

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

        box.addView(aboutLine("WkoNtakt.", 19, 0xFF222222, 4));
        box.addView(aboutLine("Wrisknuk Corporations", 18, 0xFF222222, 4));
        box.addView(aboutLine("2026 г.", 18, 0xFF222222, 24));

        box.addView(aboutLine("Соцсеть была основана на", 16, 0xFF222222, 4));
        box.addView(aboutLine("исходном коде мессенджера «PIK»", 16, 0xFF222222, 32));

        box.addView(aboutLine("Разработчик мессенджера «PIK» и", 16, 0xFF222222, 4));
        box.addView(aboutLine("исходного кода: Mikhan", 16, 0xFF222222, 20));

        box.addView(aboutLine("Разработчик соцсети: Wrisknuk", 16, 0xFF222222, 20));

        box.addView(aboutLine("Тестеры: Wrisknuk, Гусеница Фёдор", 16, 0xFF222222, 48));

        box.addView(aboutLine("Версия: 2.0", 18, 0xFF222222, 24));
    }

    // строка «О нас»: по центру, заданный размер, отступ сверху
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

    // строка кружков как header ListView новостей — XML не трогаем
    private void buildStoriesHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(0xFFFFFFFF);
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

        // первый кружок — «+ История»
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

    // круглая маска аватара + кольцо: синее — есть непросмотренные, серое — всё просмотрено
    private Bitmap storyCircle(String uid, boolean hasUnviewed) {
        String key = "st_" + uid + (hasUnviewed ? "_1" : "_0");
        Bitmap b = bmpCache.get(key);
        if (b != null) return b;
        int size = 96;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Bitmap av = PikApi.decodeBase64Image(PikApi.avatarOf(uid));
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (av != null) {
            Bitmap scaled = Bitmap.createScaledBitmap(av, size, size, true);
            fill.setShader(new BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        } else {
            fill.setColor(0xFF5181B8);
        }
        c.drawCircle(size / 2f, size / 2f, size / 2f - 6, fill);
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(6);
        ring.setColor(hasUnviewed ? 0xFF5181B8 : 0xFFB0B0B0);
        c.drawCircle(size / 2f, size / 2f, size / 2f - 3, ring);
        if (bmpCache.size() > 200) bmpCache.clear();
        bmpCache.put(key, out);
        return out;
    }

    private Bitmap plusCircle() {
        int size = 96;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(0xFFE5EBF1);
        c.drawCircle(size / 2f, size / 2f, size / 2f, fill);
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setColor(0xFF5181B8);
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

    // публикация фото-истории: пережимаем до 720px, без ограничений по количеству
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

    // публикация видео-истории: строго до 7 секунд и до 7 МБ, миниатюра — первый кадр
    private void handleStoryVideo(final Uri uri) {
        new Thread(() -> {
            try {
                // проверка длительности по метаданным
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

                // проверка размера по частям, без загрузки всего в память дважды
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
                    runOnUiThread(() -> Toast.makeText(this, "Видео больше 7 МБ — история не подойдёт", Toast.LENGTH_SHORT).show());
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
    private void openStoriesForAuthor(final String authorName, final List<PikApi.StoryItem> items) {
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
                        Bitmap bmp = PikApi.decodeBase64Image(mt[0]);
                        if (bmp == null && mt[1] != null && !mt[1].isEmpty()) bmp = PikApi.decodeBase64Image(mt[1]);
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
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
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
           
