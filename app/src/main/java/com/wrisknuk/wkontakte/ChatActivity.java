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
import android.graphics.Matrix;
import android.graphics.Shader;
import android.graphics.drawable.PaintDrawable;
import android.media.AudioManager;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.provider.MediaStore;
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
import android.widget.GridView;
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
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

public class ChatActivity extends AppCompatActivity {
    private static final int REQ_CHAT_PHOTO = 201;
    private static final int REQ_MIC = 301;
    private static final int REQ_AUDIO = 401;
    private static final int REQ_VIDEO = 402;
    private static final int REQ_CIRCLE = 403;
    private static final int REQ_STICKER_PICK = 501;
    private static final int REQ_NOTIF = 601;
    private static final int REQ_GROUP_AVATAR = 602;
    private static final int MAX_PHOTOS = 6;
    // Firestore не принимает документ больше 1 МБ, поэтому файлы свыше ~600 КБ base64
    // уходят чанками в коллекцию files — лимит снова человеческий: 5 МБ
    private static final long MAX_AUDIO_BYTES = 5L * 1024 * 1024;
    private static final long MAX_VIDEO_BYTES = 5L * 1024 * 1024;
    // кружок: жёсткого маленького лимита больше нет — файл целиком уходит чанками,
    // так что ограничение только разумное «не тащить фильм»: 30 МБ
    private static final long MAX_CIRCLE_BYTES = 30L * 1024 * 1024;
    private static final int CHUNK_THRESHOLD = 600000; // символов base64

    private String chatId;
    private ListView lvMessages;
    private EditText etMessage;
    private TextView tvChatPhotoState;
    private Button btnAttach;
    private View llReplyBar;
    private TextView tvReplyText;
    private MsgAdapter adapter;
    private boolean firstLoadDone = false;
    private final List<String> pendingImages = new ArrayList<>();
    private String pendingAudio = null;
    private String pendingAudioName = "";
    private String pendingThumb = "";
    private String pendingVideo = null;
    private String pendingVideoName = "";
    private String pendingVideoThumb = "";
    private String pendingReplyId = "";
    private String pendingReplyText = "";
    private String pendingReplyName = "";
    private String pendingEditId = "";
    private String barMode = ""; // "", "reply", "edit"
    private final Handler handler = new Handler();
    private final Runnable poller = new Runnable() {
        @Override public void run() { refreshMessages(); handler.postDelayed(this, 4000); }
    };

    // локальный кеш сообщений и точка инкрементальной догрузки
    private final List<PikApi.MsgItem> messages = new ArrayList<>();
    private String lastKey = "";
    private long lastUpdatedAt = 0;
    private boolean fullLoaded = false;

    // ==== кеш битмапов: лимит в байтах, сам выкидывает старое ====
    private final LruCache<String, Bitmap> bmpCache = new LruCache<String, Bitmap>(cacheMaxBytes()) {
        @Override protected int sizeOf(String key, Bitmap b) { return b.getByteCount(); }
    };

    private static int cacheMaxBytes() {
        try {
            ActivityManager am = (ActivityManager) APP_CTX.getSystemService(ACTIVITY_SERVICE);
            if (am != null) return Math.max(4 * 1024 * 1024, am.getMemoryClass() * 1024 / 8);
        } catch (Exception ignored) {}
        return 8 * 1024 * 1024;
    }

    private static android.content.Context APP_CTX;

    // стикеры, чей resolveMedia уже запущен (чтобы не качать повторно)
    private final Set<String> pendingStickerResolves = new HashSet<>();

    // профиль собеседника из шапки (для групп пусто)
    private String otherUid = "";

    // ==== прочитано ====
    private long otherReadAt = 0;   // до какого времени все собеседники всё прочитали (для галочек)
    private long myMarkedReadAt = 0; // до какого времени мы уже отметились как прочитавшие

    // запись голоса
    private MediaRecorder recorder;
    private String voicePath;
    private boolean recording = false;
    // воспроизведение
    private MediaPlayer player;
    private String playingId = "";

    // ==== стикеры ====
    private LinearLayout llStickerPanel;
    private GridView gvStickers;
    private TextView tvStickerPackName;
    private List<PikApi.StickerPackItem> stickerPacks = new ArrayList<>();
    private List<PikApi.StickerPackItem> publicPacks = new ArrayList<>();
    private int currentPackIdx = -1;   // выбранный свой пак
    private int viewingPublicIdx = -1; // если >= 0 — просматриваем общий пак чужого автора
    private final List<String> packDisplay = new ArrayList<>();
    private ArrayAdapter<String> stickerAdapter;
    private boolean packsLoaded = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        APP_CTX = getApplicationContext();
        setContentView(R.layout.activity_chat);

        chatId = getIntent().getStringExtra("chatId");
        String shownTitle = getIntent().getStringExtra("chatTitle");
        if (shownTitle == null) shownTitle = "Чат";
        ((TextView) findViewById(R.id.tvChatTitle)).setText(shownTitle + " · " + shortId(chatId));
        lvMessages = findViewById(R.id.lvMessages);
        etMessage = findViewById(R.id.etMessage);
        tvChatPhotoState = findViewById(R.id.tvChatPhotoState);
        btnAttach = findViewById(R.id.btnAttach);
        llReplyBar = findViewById(R.id.llReplyBar);
        tvReplyText = findViewById(R.id.tvReplyText);
        llStickerPanel = findViewById(R.id.llStickerPanel);
        gvStickers = findViewById(R.id.gvStickers);
        tvStickerPackName = findViewById(R.id.tvStickerPackName);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnReloadChat).setOnClickListener(v -> fullReload());
        findViewById(R.id.btnSend).setOnClickListener(v -> send());
        findViewById(R.id.btnReplyCancel).setOnClickListener(v -> cancelBar());

        // разрешение на уведомления (Android 13+)
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }

        final ImageView ivChatAvatar = findViewById(R.id.ivChatAvatar);
        otherUid = otherUidFrom(chatId);
        View.OnClickListener openProfile = v -> openOtherProfile();
        findViewById(R.id.tvChatTitle).setOnClickListener(openProfile);
        ivChatAvatar.setOnClickListener(openProfile);
        if (!otherUid.isEmpty()) {
            final String uid = otherUid;
            new Thread(() -> {
                try {
                    final PikApi.UserInfoItem u = PikApi.loadUserInfo(uid);
                    runOnUiThread(() -> {
                        if (u.name != null && !u.name.isEmpty())
                            ((TextView) findViewById(R.id.tvChatTitle)).setText(u.name);
                        Bitmap bmp = decodeScaled(u.avatar, 128);
                        if (bmp != null) ivChatAvatar.setImageBitmap(bmp);
                    });
                } catch (Exception ignored) {}
            }).start();
        } else {
            // группа: название из документа чата, меню — длинный тап по заголовку
            final String cid = chatId;
            new Thread(() -> {
                try {
                    final PikApi.ChatMeta meta = PikApi.loadChatMeta(cid);
                    runOnUiThread(() -> {
                        if (meta.title != null && !meta.title.isEmpty())
                            ((TextView) findViewById(R.id.tvChatTitle)).setText(meta.title);
                    });
                } catch (Exception ignored) {}
            }).start();
            findViewById(R.id.tvChatTitle).setOnLongClickListener(v -> { showGroupMenu(); return true; });
        }

        btnAttach.setOnClickListener(v -> {
            if (recording) {
                // повторный тап по скрепке во время записи — отправить голосовое
                stopRecording(true);
                return;
            }
            showAttachMenu();
        });

        findViewById(R.id.btnStickerPacks).setOnClickListener(v -> showPackMenu());

        findViewById(R.id.btnStickerAdd).setOnClickListener(v -> {
            if (viewingPublicIdx >= 0) {
                Toast.makeText(this, "Это общий пак — установите копию через «Паки»", Toast.LENGTH_SHORT).show();
                return;
            }
            if (currentPackIdx < 0) {
                Toast.makeText(this, "Сначала выберите или создайте пак", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("image/*");
            startActivityForResult(Intent.createChooser(intent, "Выберите картинку стикера"), REQ_STICKER_PICK);
        });

        gvStickers.setOnItemClickListener((parent, view, position, id) -> {
            PikApi.StickerPackItem pack = displayedPack();
            if (pack == null || position >= pack.stickers.size()) return;
            sendSticker(pack.stickers.get(position));
        });
        gvStickers.setOnItemLongClickListener((parent, view, position, id) -> {
            if (viewingPublicIdx >= 0) return false; // в чужом паке стикеры не удаляем
            if (currentPackIdx < 0 || position >= stickerPacks.get(currentPackIdx).stickers.size()) return false;
            confirmRemoveSticker(position);
            return true;
        });

        applyChatTheme();
    }

    // ===================== ПАМЯТЬ =====================

    private static Bitmap decodeScaled(String b64, int maxDim) {
        if (b64 == null || b64.isEmpty()) return null;
        try {
            byte[] d = Base64.decode(b64, Base64.DEFAULT);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(d, 0, d.length, o);
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= maxDim) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(d, 0, d.length, o2);
        } catch (Exception e) {
            return null;
        }
    }

    // система просит освободить память — выкидываем весь кеш картинок
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) bmpCache.evictAll();
    }

    // ===================== ТЕМА =====================

    private void paint(View v, int bg, Integer fg) {
        if (v == null) return;
        try { v.setBackgroundColor(bg); } catch (Exception ignored) {}
        if (fg != null && v instanceof TextView) ((TextView) v).setTextColor(fg);
    }

    // красим чат под тему: фон/обои, шапка, поле ввода, панели
    private void applyChatTheme() {
        applyWallpaper();

        paint(findViewById(R.id.btnBack), WkTheme.accent(), 0xFFFFFFFF);
        paint(findViewById(R.id.btnReloadChat), WkTheme.accent(), 0xFFFFFFFF);
        paint(findViewById(R.id.tvChatTitle), WkTheme.accent(), 0xFFFFFFFF);
        paint(etMessage, WkTheme.card(), WkTheme.text());
        paint(findViewById(R.id.btnSend), WkTheme.accent(), 0xFFFFFFFF);
        paint(btnAttach, WkTheme.accent(), 0xFFFFFFFF);
        paint(tvChatPhotoState, WkTheme.bg(), WkTheme.text());
        paint(llReplyBar, WkTheme.card(), null);
        paint(tvReplyText, WkTheme.card(), WkTheme.text());
        paint(llStickerPanel, WkTheme.card(), null);
        paint(tvStickerPackName, WkTheme.card(), WkTheme.text());
    }

    // обои чата: одна картинка растягивается на весь экран (centerCrop)
    private void applyWallpaper() {
        try {
            android.view.ViewGroup content = (android.view.ViewGroup)
                    getWindow().getDecorView().findViewById(android.R.id.content);
            String wall = WkTheme.chatWall();
            Bitmap w = (wall == null || wall.isEmpty()) ? null : decodeScaled(wall, 1080);
            if (w == null) {
                content.setBackground(new android.graphics.drawable.ColorDrawable(WkTheme.bg()));
                return;
            }
            content.post(() -> {
                try {
                    if (content.getWidth() == 0 || content.getHeight() == 0) return;
                    float scale = Math.max(
                            (float) content.getWidth() / w.getWidth(),
                            (float) content.getHeight() / w.getHeight());
                    Matrix m = new Matrix();
                    m.setScale(scale, scale);
                    float dx = (content.getWidth() - w.getWidth() * scale) / 2f;
                    float dy = (content.getHeight() - w.getHeight() * scale) / 2f;
                    m.postTranslate(dx, dy);
                    BitmapShader sh = new BitmapShader(w,
                            Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                    sh.setLocalMatrix(m);
                    PaintDrawable d = new PaintDrawable();
                    d.getPaint().setShader(sh);
                    content.setBackground(d);
                } catch (Exception ignored) {}
            });
        } catch (Exception ignored) {}
    }

    // из chatId "dm_a_b" достаём uid собеседника
    private static String otherUidFrom(String chatId) {
        if (chatId == null || !chatId.startsWith("dm_")) return "";
        String rest = chatId.substring(3);
        int i = rest.indexOf('_');
        if (i <= 0) return "";
        String a = rest.substring(0, i), b = rest.substring(i + 1);
        return a.equals(PikApi.myUid) ? b : a;
    }

    private void openOtherProfile() {
        if (otherUid == null || otherUid.isEmpty()) return;
        Intent i = new Intent(this, MainActivity.class);
        i.putExtra("openUserId", otherUid);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(i);
    }

    // ===================== ГРУППЫ: МЕНЮ И НАСТРОЙКИ =====================

    private void showGroupMenu() {
        if (otherUid != null && !otherUid.isEmpty()) return;
        final String cid = chatId;
        new Thread(() -> {
            try {
                final PikApi.ChatMeta meta = PikApi.loadChatMeta(cid);
                runOnUiThread(() -> new AlertDialog.Builder(ChatActivity.this)
                        .setTitle(meta.title == null || meta.title.isEmpty() ? "Группа" : meta.title)
                        .setItems(new CharSequence[]{"Настройки группы", "Выйти из группы"}, (d, which) -> {
                            if (which == 0) showGroupSettingsDialog(meta.title);
                            else confirmLeaveGroup();
                        })
                        .setNeutralButton("Отмена", null)
                        .show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(ChatActivity.this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void showGroupSettingsDialog(final String currentTitle) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 0);
        final EditText etTitle = new EditText(this);
        etTitle.setHint("Название группы");
        etTitle.setText(currentTitle == null ? "" : currentTitle);
        box.addView(etTitle);
        Button btnPhoto = new Button(this);
        btnPhoto.setText("Фото группы");
        btnPhoto.setTextColor(0xFFFFFFFF);
        btnPhoto.setBackgroundColor(WkTheme.accent());
        btnPhoto.setOnClickListener(v -> startActivityForResult(
                new Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), REQ_GROUP_AVATAR));
        box.addView(btnPhoto);
        new AlertDialog.Builder(this)
                .setTitle("Настройки группы")
                .setView(box)
                .setPositiveButton("Сохранить", (d, w) -> {
                    final String title = etTitle.getText().toString().trim();
                    if (title.isEmpty()) {
                        Toast.makeText(this, "Название не может быть пустым", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    new Thread(() -> {
                        try {
                            PikApi.updateGroupInfo(chatId, title, null);
                            runOnUiThread(() -> {
                                Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show();
                                ((TextView) findViewById(R.id.tvChatTitle)).setText(title);
                            });
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                        }
                    }).start();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void confirmLeaveGroup() {
        if (otherUid != null && !otherUid.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle("Группа")
                .setMessage("Выйти из группы?")
                .setPositiveButton("Выйти", (d, w) -> {
                    new Thread(() -> {
                        try {
                            PikApi.leaveGroup(chatId);
                            runOnUiThread(this::finish);
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                        }
                    }).start();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private PikApi.StickerPackItem displayedPack() {
        if (viewingPublicIdx >= 0 && viewingPublicIdx < publicPacks.size()) return publicPacks.get(viewingPublicIdx);
        if (currentPackIdx >= 0 && currentPackIdx < stickerPacks.size()) return stickerPacks.get(currentPackIdx);
        return null;
    }

    private void toggleStickerPanel() {
        if (llStickerPanel.getVisibility() == View.VISIBLE) {
            llStickerPanel.setVisibility(View.GONE);
        } else {
            llStickerPanel.setVisibility(View.VISIBLE);
            loadPacksIfNeeded();
        }
    }

    private void loadPacksIfNeeded() {
        if (packsLoaded) { refreshPackUi(); return; }
        tvStickerPackName.setText("Загрузка паков…");
        new Thread(() -> {
            try {
                List<PikApi.StickerPackItem> packs = PikApi.loadStickerPacks();
                stickerPacks = packs;
                packsLoaded = true;
                if (currentPackIdx < 0 && !packs.isEmpty()) currentPackIdx = 0;
                runOnUiThread(() -> refreshPackUi());
            } catch (Exception e) {
                runOnUiThread(() -> {
                    tvStickerPackName.setText("Ошибка паков");
                    Toast.makeText(this, "Ошибка стикеров: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                });
            }
        }).start();
    }

    private void refreshPackUi() {
        PikApi.StickerPackItem pack = displayedPack();
        if (pack == null) {
            tvStickerPackName.setText("Паков нет — создайте через «Паки»");
            packDisplay.clear();
            stickerAdapter = null;
            gvStickers.setAdapter(null);
            return;
        }
        if (viewingPublicIdx >= 0) {
            tvStickerPackName.setText("🌐 " + pack.name + " · от " + (pack.ownerName.isEmpty() ? "?" : pack.ownerName) + " (" + pack.stickers.size() + ")");
        } else {
            tvStickerPackName.setText(pack.name + " (" + pack.stickers.size() + "/" + PikApi.MAX_STICKERS_PER_PACK + ")");
        }
        packDisplay.clear();
        for (String s : pack.stickers) packDisplay.add(s);
        stickerAdapter = new ArrayAdapter<String>(this, 0, packDisplay) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                ImageView iv = (convertView instanceof ImageView) ? (ImageView) convertView : new ImageView(ChatActivity.this);
                iv.setLayoutParams(new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 190));
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                iv.setPadding(4, 4, 4, 4);
                Bitmap b = decodeStickerForGrid(packDisplay.get(position), position);
                if (b != null) iv.setImageBitmap(b);
                else iv.setImageDrawable(null);
                return iv;
            }
        };
        gvStickers.setAdapter(stickerAdapter);
        resolvePackChunks();
    }

    private void resolvePackChunks() {
        final PikApi.StickerPackItem pack = displayedPack();
        if (pack == null) return;
        new Thread(() -> {
            boolean changed = false;
            try {
                for (int i = 0; i < pack.stickers.size(); i++) {
                    String s = pack.stickers.get(i);
                    if (!s.startsWith("chunk:")) continue;
                    Bitmap b = bmpCache.get("pk_" + pack.id + "_" + i);
                    if (b == null) {
                        try {
                            b = decodeScaled(PikApi.resolveMedia(s), 200);
                            if (b != null) bmpCache.put("pk_" + pack.id + "_" + i, b);
                        } catch (Exception ignored) {}
                    }
                    if (b != null) {
                        synchronized (packDisplay) {
                            while (packDisplay.size() <= i) packDisplay.add("");
                            if (!packDisplay.get(i).equals("pk:" + pack.id + "_" + i)) {
                                packDisplay.set(i, "pk:" + pack.id + "_" + i);
                                changed = true;
                            }
                        }
                    }
                }
            } catch (Exception ignored) {}
            if (changed) runOnUiThread(this::refreshPackGridOnly);
        }).start();
    }

    private Bitmap decodeStickerForGrid(String ref, int position) {
        if (ref == null || ref.isEmpty()) return null;
        if (ref.startsWith("pk:")) return bmpCache.get(ref.substring(3));
        String key = "gp_" + position;
        Bitmap b = bmpCache.get(key);
        if (b == null) {
            b = decodeScaled(ref, 200);
            if (b != null) bmpCache.put(key, b);
        }
        return b;
    }

    private void refreshPackGridOnly() {
        if (stickerAdapter != null) stickerAdapter.notifyDataSetChanged();
    }

    private void showPackMenu() {
        loadPacksIfNeeded();
        List<String> items = new ArrayList<>();
        final List<Integer> ownIdx = new ArrayList<>();
        for (int i = 0; i < stickerPacks.size(); i++) {
            PikApi.StickerPackItem p = stickerPacks.get(i);
            String mark = (viewingPublicIdx < 0 && currentPackIdx == i) ? "▸ " : "  ";
            items.add(mark + p.name + " (" + p.stickers.size() + ")" + (p.isPublic ? " 🌐" : ""));
            ownIdx.add(i);
        }
        final int createAt = items.size();
        items.add("＋ Создать новый пак");
        final int deleteAt;
        final int toggleAt;
        if (viewingPublicIdx < 0 && currentPackIdx >= 0) {
            deleteAt = items.size();
            items.add("🗑 Удалить выбранный пак");
            PikApi.StickerPackItem cur = stickerPacks.get(currentPackIdx);
            toggleAt = items.size();
            items.add(cur.isPublic ? "🔒 Убрать из общих" : "🌐 Сделать пак общим");
        } else {
            deleteAt = -1;
            toggleAt = -1;
        }
        final int publicAt = items.size();
        items.add("🌐 Смотреть общие паки");

        new AlertDialog.Builder(this)
                .setTitle("Паки стикеров")
                .setItems(items.toArray(new CharSequence[0]), (d, which) -> {
                    if (which == createAt) { createPackDialog(); return; }
                    if (which == deleteAt) { confirmDeletePack(); return; }
                    if (which == toggleAt) { togglePackPublic(); return; }
                    if (which == publicAt) { showPublicMenu(); return; }
                    if (which < ownIdx.size()) {
                        currentPackIdx = ownIdx.get(which);
                        viewingPublicIdx = -1;
                        refreshPackUi();
                    }
                })
                .show();
    }

    private void togglePackPublic() {
        if (viewingPublicIdx >= 0 || currentPackIdx < 0) return;
        final PikApi.StickerPackItem pack = stickerPacks.get(currentPackIdx);
        new Thread(() -> {
            try {
                PikApi.setStickerPackPublic(pack.id, !pack.isPublic);
                stickerPacks = PikApi.loadStickerPacks();
                currentPackIdx = Math.min(currentPackIdx, stickerPacks.size() - 1);
                runOnUiThread(() -> {
                    refreshPackUi();
                    Toast.makeText(this, pack.isPublic ? "Пак скрыт из общих" : "Пак теперь виден всем", Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void showPublicMenu() {
        Toast.makeText(this, "Загружаем общие паки…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            List<PikApi.StickerPackItem> loaded;
            try {
                loaded = PikApi.loadPublicStickerPacks();
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                return;
            }
            publicPacks = loaded;
            runOnUiThread(() -> {
                List<String> items = new ArrayList<>();
                final List<Integer> pubIdx = new ArrayList<>();
                for (int i = 0; i < publicPacks.size(); i++) {
                    PikApi.StickerPackItem p = publicPacks.get(i);
                    if (p.ownerUid.equals(PikApi.myUid)) continue; // свои и так в меню «Паки»
                    items.add(p.name + " · от " + (p.ownerName.isEmpty() ? "?" : p.ownerName) + " (" + p.stickers.size() + ")");
                    pubIdx.add(i);
                }
                if (items.isEmpty()) {
                    Toast.makeText(this, "Общих паков пока нет", Toast.LENGTH_SHORT).show();
                    return;
                }
                new AlertDialog.Builder(this)
                        .setTitle("Общие паки")
                        .setItems(items.toArray(new CharSequence[0]), (d, which) -> {
                            final PikApi.StickerPackItem p = publicPacks.get(pubIdx.get(which));
                            new AlertDialog.Builder(this)
                                    .setTitle(p.name)
                                    .setMessage("Автор: " + (p.ownerName.isEmpty() ? "?" : p.ownerName) + "\nСтикеров: " + p.stickers.size())
                                    .setPositiveButton("Посмотреть", (d2, w2) -> {
                                        viewingPublicIdx = pubIdx.get(which);
                                        refreshPackUi();
                                    })
                                    .setNegativeButton("Установить копию", (d2, w2) -> installPublicCopy(p))
                                    .setNeutralButton("Отмена", null)
                                    .show();
                        })
                        .setNegativeButton("Закрыть", null)
                        .show();
            });
        }).start();
    }

    private void installPublicCopy(final PikApi.StickerPackItem src) {
        Toast.makeText(this, "Устанавливаем копию…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                String newName = src.name + " (копия)";
                PikApi.installPublicPack(src, newName);
                stickerPacks = PikApi.loadStickerPacks();
                packsLoaded = true;
                for (int i = 0; i < stickerPacks.size(); i++)
                    if (stickerPacks.get(i).name.equals(newName)) { currentPackIdx = i; break; }
                viewingPublicIdx = -1;
                runOnUiThread(this::refreshPackUi);
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка установки: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void createPackDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 0);
        final EditText et = new EditText(this);
        et.setHint("Название пака");
        box.addView(et);
        new AlertDialog.Builder(this)
                .setTitle("Новый пак стикеров")
                .setView(box)
                .setPositiveButton("Создать", (d, w) -> {
                    String name = et.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(this, "Введите название", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    new Thread(() -> {
                        try {
                            PikApi.createStickerPack(name);
                            stickerPacks = PikApi.loadStickerPacks();
                            packsLoaded = true;
                            for (int i = 0; i < stickerPacks.size(); i++)
                                if (stickerPacks.get(i).name.equals(name)) { currentPackIdx = i; break; }
                            viewingPublicIdx = -1;
                            runOnUiThread(this::refreshPackUi);
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                        }
                    }).start();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void confirmDeletePack() {
        if (viewingPublicIdx >= 0 || currentPackIdx < 0) return;
        final PikApi.StickerPackItem pack = stickerPacks.get(currentPackIdx);
        new AlertDialog.Builder(this)
                .setTitle("Удалить пак?")
                .setMessage("Пак «" + pack.name + "» и все его стикеры будут удалены.")
                .setPositiveButton("Удалить", (d, w) -> {
                    new Thread(() -> {
                        try {
                            PikApi.deleteStickerPack(pack.id);
                            stickerPacks = PikApi.loadStickerPacks();
                            currentPackIdx = stickerPacks.isEmpty() ? -1 : Math.min(currentPackIdx, stickerPacks.size() - 1);
                            runOnUiThread(this::refreshPackUi);
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                        }
                    }).start();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void confirmRemoveSticker(final int position) {
        if (viewingPublicIdx >= 0 || currentPackIdx < 0) return;
        final PikApi.StickerPackItem pack = stickerPacks.get(currentPackIdx);
        new AlertDialog.Builder(this)
                .setTitle("Удалить стикер?")
                .setMessage("Стикер будет удалён из пака «" + pack.name + "».")
                .setPositiveButton("Удалить", (d, w) -> {
                    new Thread(() -> {
                        try {
                            PikApi.removeStickerFromPack(pack.id, pack.name, position);
                            stickerPacks = PikApi.loadStickerPacks();
                            currentPackIdx = Math.min(currentPackIdx, stickerPacks.size() - 1);
                            runOnUiThread(this::refreshPackUi);
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                        }
                    }).start();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void sendSticker(String stickerRef) {
        if (stickerRef == null || stickerRef.isEmpty()) return;
        llStickerPanel.setVisibility(View.GONE);
        final String rid = pendingReplyId, rtx = pendingReplyText, rnm = pendingReplyName;
        cancelBar();
        sendOut("", null, null, null, null, null, null, rid, rtx, rnm, "", null, null, "", stickerRef);
    }

    private void showAttachMenu() {
        new AlertDialog.Builder(this)
                .setTitle("Прикрепить")
                .setItems(new CharSequence[]{
                        "Кружок (до 30 сек)",
                        "Фото (до " + MAX_PHOTOS + ")",
                        "Аудио (до 5 МБ)",
                        "Видео (до 5 МБ)",
                        "Голосовое сообщение",
                        "Опрос",
                        "Стикеры"
                }, (d, which) -> {
                    if (which == 0) {
                        pickCircle();
                    } else if (which == 1) {
                        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                        intent.setType("image/*");
                        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                        startActivityForResult(Intent.createChooser(intent, "Выберите фото (до 6)"), REQ_CHAT_PHOTO);
                    } else if (which == 2) {
                        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                        intent.setType("audio/*");
                        startActivityForResult(Intent.createChooser(intent, "Выберите аудио (до 5 МБ)"), REQ_AUDIO);
                    } else if (which == 3) {
                        pickVideo();
                    } else if (which == 4) {
                        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                                == PackageManager.PERMISSION_GRANTED) {
                            startRecording();
                        } else {
                            ActivityCompat.requestPermissions(this,
                                    new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                        }
                    } else if (which == 5) {
                        showPollDialog();
                    } else {
                        toggleStickerPanel();
                    }
                })
                .show();
    }

    // кружок: системная камера, лимит 30 сек, просим фронтальную
    private void pickCircle() {
        Intent i = new Intent(MediaStore.ACTION_VIDEO_CAPTURE);
        i.putExtra(MediaStore.EXTRA_DURATION_LIMIT, 30);
        i.putExtra(MediaStore.EXTRA_VIDEO_QUALITY, 0); // низкое качество — меньше вес
        i.putExtra("android.intent.extras.CAMERA_FACING", 1);
        i.putExtra("android.intent.extra.USE_FRONT_CAMERA", true);
        startActivityForResult(i, REQ_CIRCLE);
    }

    private void pickVideo() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("video/*");
        startActivityForResult(Intent.createChooser(intent, "Выберите видео (до 5 МБ)"), REQ_VIDEO);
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
                .setTitle("Новый опрос")
                .setView(box)
                .setPositiveButton("Отправить", (d, w) -> {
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
                    sendOut("", null, null, null, null, q, opts, "", "", "", "", null, null, "", "");
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private static String shortId(String id) {
        if (id == null) return "?";
        return id.length() > 18 ? id.substring(0, 18) + "…" : id;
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

    private static String snippetOf(PikApi.MsgItem m) {
        if (m.text != null && !m.text.isEmpty()) return m.text;
        if (m.sticker != null && !m.sticker.isEmpty()) return "Стикер";
        if (m.circle != null && !m.circle.isEmpty()) return "Кружок";
        if (m.pollQuestion != null && !m.pollQuestion.isEmpty()) return "📊 " + m.pollQuestion;
        if (m.voice != null && !m.voice.isEmpty()) return "Голосовое сообщение";
        if (m.video != null && !m.video.isEmpty()) return "Видео";
        if (m.audio != null && !m.audio.isEmpty()) return "Аудио: " + (m.audioName == null || m.audioName.isEmpty() ? "файл" : m.audioName);
        if (m.images != null && m.images.size() > 1) return "Фото (" + m.images.size() + ")";
        if (m.images != null && m.images.size() == 1) return "Фото";
        return "Сообщение";
    }

    private void setReply(PikApi.MsgItem m) {
        pendingReplyId = m.id;
        pendingReplyText = snippetOf(m);
        pendingReplyName = m.mine ? "Вы" : (m.senderName == null || m.senderName.isEmpty() ? "Собеседник" : m.senderName);
        barMode = "reply";
        tvReplyText.setText("↩ " + pendingReplyName + ": " + pendingReplyText);
        llReplyBar.setVisibility(View.VISIBLE);
        etMessage.requestFocus();
    }

    private void startEdit(PikApi.MsgItem m) {
        pendingEditId = m.id;
        barMode = "edit";
        tvReplyText.setText("✏ Изменение: " + snippetOf(m));
        llReplyBar.setVisibility(View.VISIBLE);
        etMessage.setText(m.text == null ? "" : m.text);
        etMessage.requestFocus();
    }

    private void cancelBar() {
        pendingReplyId = "";
        pendingReplyText = "";
        pendingReplyName = "";
        pendingEditId = "";
        barMode = "";
        llReplyBar.setVisibility(View.GONE);
    }

    private void showMsgMenu(final PikApi.MsgItem m) {
        List<String> items = new ArrayList<>();
        items.add("Перевести…");
        items.add("Ответить");
        if (m.mine) items.add("Изменить");
        if (m.mine) items.add("Удалить");
        new AlertDialog.Builder(this)
                .setTitle("Сообщение")
                .setItems(items.toArray(new CharSequence[0]), (d, which) -> {
                    String what = items.get(which);
                    if ("Перевести…".equals(what)) showTranslateMenu(m);
                    else if ("Ответить".equals(what)) setReply(m);
                    else if ("Изменить".equals(what)) startEdit(m);
                    else confirmDelete(m);
                })
                .show();
    }

    // ===================== ПЕРЕВОД СООБЩЕНИЙ =====================

    private static final String[] LANG_NAMES = {"Русский", "Английский", "Немецкий", "Французский",
            "Испанский", "Итальянский", "Турецкий", "Китайский", "Японский", "Корейский", "Арабский"};
    private static final String[] LANG_CODES = {"ru", "en", "de", "fr", "es", "it", "tr", "zh-CN", "ja", "ko", "ar"};

    private void showTranslateMenu(final PikApi.MsgItem m) {
        if (m.text == null || m.text.trim().isEmpty()) {
            Toast.makeText(this, "Переводить нечего — в сообщении только вложения", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Перевести на")
                .setItems(LANG_NAMES, (d, which) -> translateMsg(m, LANG_CODES[which], LANG_NAMES[which]))
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void translateMsg(final PikApi.MsgItem m, final String code, final String langName) {
        Toast.makeText(this, "Переводим…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                final String res = PikApi.translateText(m.text, code);
                runOnUiThread(() -> {
                    AlertDialog d = new AlertDialog.Builder(ChatActivity.this)
                            .setTitle("Перевод (" + langName + ")")
                            .setMessage(res == null || res.isEmpty() ? "(пустой ответ)" : res)
                            .setPositiveButton("Закрыть", null)
                            .show();
                    d.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(WkTheme.card()));
                    int titleId = getResources().getIdentifier("alertTitle", "id", "android");
                    if (titleId != 0) {
                        TextView t = d.findViewById(titleId);
                        if (t != null) t.setTextColor(WkTheme.text());
                    }
                    d.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(WkTheme.link());
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(ChatActivity.this, "Ошибка перевода: " + e.getMessage(), Toast.LENGTH_SHORT).show());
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
        // REQ_NOTIF: отдельного действия не нужно — если разрешил, уведомления пойдут сами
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
            recorder.setMaxDuration(60000); // не дольше минуты
            recorder.setOutputFile(f.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            voicePath = f.getAbsolutePath();
            recording = true;
            btnAttach.setText("■");
            tvChatPhotoState.setText("Идёт запись… тапни по ■, чтобы отправить");
            tvChatPhotoState.setVisibility(View.VISIBLE);
        } catch (Exception e) {
            recording = false;
            btnAttach.setText("📎");
            Toast.makeText(this, "Микрофон недоступен: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void stopRecording(boolean sendIt) {
        if (!recording || recorder == null) return;
        try { recorder.stop(); } catch (Exception e) { voicePath = null; }
        try { recorder.release(); } catch (Exception e) {}
        recorder = null;
        recording = false;
        btnAttach.setText("📎");
        tvChatPhotoState.setVisibility(View.GONE);
        final String path = voicePath;
        voicePath = null;
        if (!sendIt || path == null) {
            if (path != null) new File(path).delete();
            return;
        }
        final String rid = pendingReplyId, rtx = pendingReplyText, rnm = pendingReplyName;
        cancelBar();
        new Thread(() -> {
            try {
                File f = new File(path);
                FileInputStream in = new FileInputStream(f);
                byte[] buf = new byte[(int) f.length()];
                int read = in.read(buf);
                in.close();
                f.delete();
                if (read <= 0) return;
                String b64 = Base64.encodeToString(buf, Base64.DEFAULT);
                sendOut("", null, b64, null, null, null, null, rid, rtx, rnm, "", null, null, "");
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка отправки: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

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
                    f.delete();
                });
                mp.prepareAsync();
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(ChatActivity.this, "Ошибка воспроизведения: " + e.getMessage(), Toast.LENGTH_SHORT).show());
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

    private void updateAttachmentHint() {
        StringBuilder sb = new StringBuilder();
        if (!pendingImages.isEmpty()) sb.append("Фото готово: ").append(pendingImages.size()).append(". ");
        if (pendingAudio != null) sb.append("Аудио: ").append(pendingAudioName.isEmpty() ? "файл" : pendingAudioName).append(". ");
        if (pendingVideo != null) sb.append("Видео приложено. ");
        if (sb.length() == 0) {
            tvChatPhotoState.setVisibility(View.GONE);
        } else {
            tvChatPhotoState.setText(sb.toString().trim());
            tvChatPhotoState.setVisibility(View.VISIBLE);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_CHAT_PHOTO && resultCode == RESULT_OK && data != null) {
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
                    String b64 = ft[0];
                    if (b64.isEmpty()) continue;
                    if (pendingImages.isEmpty()) pendingThumb = ft[1];
                    pendingImages.add(b64);
                }
                runOnUiThread(() -> updateAttachmentHint());
            }).start();
        } else if (requestCode == REQ_AUDIO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            handleAudioPick(data.getData());
        } else if (requestCode == REQ_VIDEO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            handleVideoPick(data.getData());
        } else if (requestCode == REQ_CIRCLE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            handleCirclePick(data.getData());
        } else if (requestCode == REQ_GROUP_AVATAR && resultCode == RESULT_OK && data != null && data.getData() != null) {
            final Uri uri = data.getData();
            new Thread(() -> {
                try {
                    String[] ft = PikApi.compressPost(this, uri);
                    if (ft[1].isEmpty()) {
                        runOnUiThread(() -> Toast.makeText(this, "Не удалось обработать картинку", Toast.LENGTH_SHORT).show());
                        return;
                    }
                    PikApi.updateGroupInfo(chatId, null, ft[1]);
                    runOnUiThread(() -> Toast.makeText(this, "Фото группы обновлено", Toast.LENGTH_SHORT).show());
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, "Ошибка фото группы: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }).start();
        } else if (requestCode == REQ_STICKER_PICK && resultCode == RESULT_OK && data != null && data.getData() != null) {
            handleStickerPick(data.getData());
        }
    }

    private void handleStickerPick(final Uri uri) {
        if (viewingPublicIdx >= 0 || currentPackIdx < 0) return;
        final PikApi.StickerPackItem pack = stickerPacks.get(currentPackIdx);
        new Thread(() -> {
            try {
                String b64 = PikApi.compressSticker(this, uri);
                if (b64.isEmpty()) {
                    runOnUiThread(() -> Toast.makeText(this, "Не удалось обработать картинку", Toast.LENGTH_SHORT).show());
                    return;
                }
                PikApi.addStickerToPack(pack.id, pack.name, b64);
                stickerPacks = PikApi.loadStickerPacks();
                currentPackIdx = Math.min(currentPackIdx, stickerPacks.size() - 1);
                runOnUiThread(this::refreshPackUi);
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка стикера: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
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
                    tvChatPhotoState.setText("Загружаем аудио…");
                    tvChatPhotoState.setVisibility(View.VISIBLE);
                });
                if (b64.length() > CHUNK_THRESHOLD) {
                    pendingAudio = "chunk:" + PikApi.uploadFile(b64);
                } else {
                    pendingAudio = b64;
                }
                pendingAudioName = displayName(uri);
                runOnUiThread(() -> updateAttachmentHint());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка аудио: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    // видео: читаем по частям с проверкой лимита, крупные файлы уходят чанками,
    // миниатюру берём первым кадром и пережимаем до 360px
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
                    tvChatPhotoState.setText("Загружаем видео…");
                    tvChatPhotoState.setVisibility(View.VISIBLE);
                });
                if (b64.length() > CHUNK_THRESHOLD) {
                    pendingVideo = "chunk:" + PikApi.uploadFile(b64);
                } else {
                    pendingVideo = b64;
                }
                pendingVideoName = displayName(uri);
                pendingVideoThumb = th;
                runOnUiThread(() -> updateAttachmentHint());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка видео: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    // кружок: читаем файл целиком (до 30 МБ), квадратный стоп-кадр 360px,
    // отправка всегда через чанковую загрузку —Firestore не принимает документ больше 1 МБ,
    // uploadFile сам режет base64 на куски ~700 КБ и складывает в коллекцию files,
    // у получателя resolveMedia собирает всё обратно в один файл
    private void handleCirclePick(final Uri uri) {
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
                    if (total > MAX_CIRCLE_BYTES) { tooBig = true; break; }
                    bos.write(buf, 0, n);
                }
                in.close();
                if (tooBig) {
                    runOnUiThread(() -> Toast.makeText(this, "Кружок больше 30 МБ — снимите короче", Toast.LENGTH_LONG).show());
                    return;
                }
                String thumb = "";
                try {
                    MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                    mmr.setDataSource(this, uri);
                    Bitmap frame = mmr.getFrameAtTime(0);
                    mmr.release();
                    if (frame != null) {
                        // квадратный кроп по центру — так кружок выглядит как кружок
                        if (frame.getWidth() > frame.getHeight()) {
                            frame = Bitmap.createBitmap(frame,
                                    (frame.getWidth() - frame.getHeight()) / 2, 0,
                                    frame.getHeight(), frame.getHeight());
                        }
                        if (frame.getWidth() > 360) frame = Bitmap.createScaledBitmap(frame, 360, 360, true);
                        ByteArrayOutputStream tb = new ByteArrayOutputStream();
                        frame.compress(Bitmap.CompressFormat.JPEG, 60, tb);
                        thumb = Base64.encodeToString(tb.toByteArray(), Base64.DEFAULT);
                    }
                } catch (Exception ignored) {}
                final String th = thumb;
                String b64 = Base64.encodeToString(bos.toByteArray(), Base64.DEFAULT);
                runOnUiThread(() -> {
                    tvChatPhotoState.setText("Загружаем кружок…");
                    tvChatPhotoState.setVisibility(View.VISIBLE);
                });
                final String c = (b64.length() > CHUNK_THRESHOLD)
                        ? "chunk:" + PikApi.uploadFile(b64)
                        : b64;
                runOnUiThread(() -> sendCircle(c, th));
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка кружка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void sendCircle(final String circle, final String circleThumb) {
        final String rid = pendingReplyId, rtx = pendingReplyText, rnm = pendingReplyName;
        cancelBar();
        new Thread(() -> {
            try {
                String key = PikApi.sendMessage(chatId, "", null, null, null, null, null, null,
                        rid, rtx, rnm, "", null, null, null, "", circle, circleThumb);
                PikApi.MsgItem local = new PikApi.MsgItem();
                local.id = key;
                local.senderId = PikApi.myUid;
                local.senderName = PikApi.myName;
                local.circle = circle;
                local.circleThumb = circleThumb;
                local.replyToId = rid;
                local.replyToText = rtx;
                local.replyToName = rnm;
                local.createdAt = System.currentTimeMillis();
                local.mine = true;
                synchronized (messages) {
                    boolean exists = false;
                    for (PikApi.MsgItem mm : messages) if (mm.id.equals(key)) { exists = true; break; }
                    if (!exists && key != null && !key.isEmpty()) {
                        messages.add(local);
                        Collections.sort(messages, (a, b) -> Long.compare(a.createdAt, b.createdAt));
                        if (lastKey == null || key.compareTo(lastKey) > 0) lastKey = key;
                    }
                }
                lastUpdatedAt = System.currentTimeMillis();
                postUpdate();
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    // проигрывание кружка тем же плеером, что и видео
    private void playCircle(final PikApi.MsgItem m) {
        PikApi.MsgItem fake = new PikApi.MsgItem();
        fake.id = m.id;
        fake.video = m.circle;
        fake.videoName = "Кружок";
        playVideoDialog(fake);
    }

    @Override
    protected void onResume() {
        super.onResume();
        WkNotifier.cancel(this, chatId);
        applyChatTheme();
        postUpdate();
        refreshMessages();
        handler.postDelayed(poller, 4000);
    }

    @Override protected void onPause() { stopPlayback(); stopRecording(false); super.onPause(); handler.removeCallbacks(poller); }
    @Override protected void onDestroy() { stopPlayback(); stopRecording(false); bmpCache.evictAll(); super.onDestroy(); }

    // Полный перезагруз — по кнопке ⟳
    private void fullReload() {
        fullLoaded = false;
        refreshMessages();
    }

    private void fillPollDataIfNeeded(List<PikApi.MsgItem> list) {
        for (PikApi.MsgItem m : list) {
            if (m.pollQuestion != null && !m.pollQuestion.isEmpty() && m.pollCounts.isEmpty()) {
                try {
                    m.pollCounts = PikApi.loadPollCounts(chatId, m.id);
                    m.myPollVote = PikApi.loadMyPollVote(chatId, m.id);
                } catch (Exception ignored) {}
            }
        }
    }

    private void resolveStickersIfNeeded(List<PikApi.MsgItem> list) {
        for (PikApi.MsgItem m : list) {
            if (m.sticker == null || m.sticker.isEmpty()) continue;
            if (!m.sticker.startsWith("chunk:")) continue;
            String key = "st_" + m.id;
            if (bmpCache.get(key) != null || pendingStickerResolves.contains(key)) continue;
            pendingStickerResolves.add(key);
            final String ref = m.sticker;
            new Thread(() -> {
                try {
                    Bitmap b = decodeScaled(PikApi.resolveMedia(ref), 200);
                    if (b != null) {
                        bmpCache.put(key, b);
                        postUpdate();
                    }
                } catch (Exception ignored) {}
            }).start();
        }
        // кружки из чанков тоже докачиваем в фоне
        for (PikApi.MsgItem m : list) {
            if (m.circle == null || m.circle.isEmpty()) continue;
            if (!m.circle.startsWith("chunk:")) continue;
            String key = "cr_" + m.id;
            if (bmpCache.get(key) != null || pendingStickerResolves.contains(key)) continue;
            pendingStickerResolves.add(key);
            final String ref = m.circle;
            new Thread(() -> {
                try {
                    MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                    // чанковый кружок нельзя дать retriever по uri — пишем во временный файл
                    String data = PikApi.resolveMedia(ref);
                    byte[] d = Base64.decode(data, Base64.DEFAULT);
                    File f = new File(getCacheDir(), "cir_" + m.id + ".mp4");
                    FileOutputStream fo = new FileOutputStream(f);
                    fo.write(d);
                    fo.close();
                    mmr.setDataSource(f.getAbsolutePath());
                    Bitmap frame = mmr.getFrameAtTime(0);
                    mmr.release();
                    f.delete();
                    if (frame != null) {
                        if (frame.getWidth() > frame.getHeight()) {
                            frame = Bitmap.createBitmap(frame,
                                    (frame.getWidth() - frame.getHeight()) / 2, 0,
                                    frame.getHeight(), frame.getHeight());
                        }
                        if (frame.getWidth() > 360) frame = Bitmap.createScaledBitmap(frame, 360, 360, true);
                        bmpCache.put(key, frame);
                        postUpdate();
                    }
                } catch (Exception ignored) {}
            }).start();
        }
    }

    private void postUpdate() {
        final List<PikApi.MsgItem> snapshot;
        synchronized (messages) { snapshot = new ArrayList<>(messages); }
        runOnUiThread(() -> {
            int first = lvMessages.getFirstVisiblePosition();
            View firstChild = lvMessages.getChildAt(0);
            int top = (firstChild == null) ? 0 : firstChild.getTop();
            int oldCount = (adapter == null) ? 0 : adapter.getCount();
            boolean wasAtBottom = adapter != null && (first + lvMessages.getChildCount()) >= oldCount;

            adapter = new MsgAdapter(snapshot);
            lvMessages.setAdapter(adapter);
            int newCount = adapter.getCount();
            if (newCount == 0) return;

            boolean atBottomNow = !firstLoadDone || wasAtBottom;
            if (atBottomNow) {
                lvMessages.setSelection(newCount - 1);
                firstLoadDone = true;
            } else {
                if (first < newCount) lvMessages.setSelectionFromTop(first, top);
                else lvMessages.setSelection(newCount - 1);
            }

            // отметка «прочитано»: первый показ тоже считается просмотром низа,
            // иначе открытие чата не отмечало ничего как прочитанное
            if (atBottomNow && !snapshot.isEmpty()) {
                final long lastAt = snapshot.get(snapshot.size() - 1).createdAt;
                if (lastAt > myMarkedReadAt) {
                    myMarkedReadAt = lastAt;
                    final String cid = chatId;
                    new Thread(() -> {
                        // markMyRead и метку прочтения ставит, и бейдж unread в userChats гасит
                        try { PikApi.markMyRead(cid); } catch (Exception ignored) {}
                    }).start();
                }
            }
        });
    }

    private void refreshMessages() {
        new Thread(() -> {
            try {
                if (!fullLoaded) {
                    List<PikApi.MsgItem> full = PikApi.loadMessages(chatId);
                    synchronized (messages) {
                        messages.clear();
                        messages.addAll(full);
                        lastKey = messages.isEmpty() ? "" : messages.get(messages.size() - 1).id;
                    }
                    long up = 0;
                    try { up = PikApi.chatUpdatedAt(chatId); } catch (Exception ignored) {}
                    lastUpdatedAt = up;
                    try { otherReadAt = PikApi.peerReadTs(chatId); } catch (Exception ignored) {}
                    fullLoaded = true;
                    fillPollDataIfNeeded(messages);
                    resolveStickersIfNeeded(messages);
                    postUpdate();
                    return;
                }
                // дёшево: метка времени чата + метка прочтения собеседников
                long up = PikApi.chatUpdatedAt(chatId);
                try {
                    long or = PikApi.peerReadTs(chatId);
                    if (or != otherReadAt) {
                        otherReadAt = or;
                        runOnUiThread(this::postUpdate); // галочки могли смениться без новых сообщений
                    }
                } catch (Exception ignored) {}
                if (up == lastUpdatedAt) return;
                // удалённые сообщения вычисляем по списку ключей
                try {
                    Set<String> remote = new HashSet<>(PikApi.loadMessageIds(chatId));
                    boolean removed = false;
                    synchronized (messages) {
                        Iterator<PikApi.MsgItem> it = messages.iterator();
                        while (it.hasNext()) {
                            if (!remote.contains(it.next().id)) { it.remove(); removed = true; }
                        }
                    }
                    if (removed) postUpdate();
                } catch (Exception ignored) {}
                // догружаем только новое
                List<PikApi.MsgItem> fresh = PikApi.loadNewMessages(chatId, lastKey);
                boolean added = false;
                synchronized (messages) {
                    for (PikApi.MsgItem m : fresh) {
                        PikApi.MsgItem match = null;
                        for (PikApi.MsgItem old : messages) if (old.id.equals(m.id)) { match = old; break; }
                        if (match != null) {
                            // локальная копия создана до ответа сервера — синхронизируем серверное время,
                            // иначе галочки врут: серверное createdAt чуть меньше локального
                            if (match.createdAt != m.createdAt) { match.createdAt = m.createdAt; added = true; }
                        } else {
                            messages.add(m);
                            added = true;
                        }
                    }
                    if (!fresh.isEmpty()) {
                        String newLast = fresh.get(fresh.size() - 1).id;
                        if (lastKey == null || newLast.compareTo(lastKey) > 0) lastKey = newLast;
                    }
                    if (added) Collections.sort(messages, (a, b) -> Long.compare(a.createdAt, b.createdAt));
                }
                lastUpdatedAt = up;
                if (added) {
                    fillPollDataIfNeeded(messages);
                    resolveStickersIfNeeded(messages);
                    postUpdate();
                }
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка загрузки: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void voteFor(PikApi.MsgItem m, int optIdx) {
        new Thread(() -> {
            try {
                PikApi.votePoll(chatId, m.id, optIdx);
                m.pollCounts = PikApi.loadPollCounts(chatId, m.id);
                m.myPollVote = PikApi.loadMyPollVote(chatId, m.id);
                postUpdate();
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка голосования: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void confirmDelete(PikApi.MsgItem m) {
        new AlertDialog.Builder(this)
                .setTitle("Удалить сообщение?")
                .setMessage("Это сообщение будет удалено для всех участников.")
                .setPositiveButton("Удалить", (d, w) -> {
                    new Thread(() -> {
                        try {
                            PikApi.deleteMessage(chatId, m.id);
                            PikApi.deleteFile(m.audio);
                            PikApi.deleteFile(m.video);
                            PikApi.deleteFile(m.circle);
                            PikApi.deleteFile(m.sticker);
                            synchronized (messages) {
                                Iterator<PikApi.MsgItem> it = messages.iterator();
                                while (it.hasNext()) if (it.next().id.equals(m.id)) it.remove();
                            }
                            postUpdate();
                        } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
                    }).start();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    // единая отправка (старые сигнатуры для совместимости)
    private void sendOut(String text, List<String> imgs, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions) {
        sendOut(text, imgs, voice, audio, audioName, pollQuestion, pollOptions, "", "", "", "", null, null, "", "");
    }

    private void sendOut(String text, List<String> imgs, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions, String replyId, String replyText, String replyName, String thumb) {
        sendOut(text, imgs, voice, audio, audioName, pollQuestion, pollOptions, replyId, replyText, replyName, thumb, null, null, "", "");
    }

    private void sendOut(String text, List<String> imgs, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions, String replyId, String replyText, String replyName, String thumb, String video, String videoName, String videoThumb) {
        sendOut(text, imgs, voice, audio, audioName, pollQuestion, pollOptions, replyId, replyText, replyName, thumb, video, videoName, videoThumb, "");
    }

    private void sendOut(String text, List<String> imgs, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions, String replyId, String replyText, String replyName, String thumb, String video, String videoName, String videoThumb, String sticker) {
        new Thread(() -> {
            try {
                String key = PikApi.sendMessage(chatId, text, imgs, voice, audio, audioName, pollQuestion, pollOptions, replyId, replyText, replyName, thumb, video, videoName, videoThumb, sticker);
                PikApi.MsgItem local = new PikApi.MsgItem();
                local.id = key;
                local.senderId = PikApi.myUid;
                local.senderName = PikApi.myName;
                local.text = text == null ? "" : text;
                if (imgs != null) local.images = new ArrayList<>(imgs);
                local.image = (local.images.isEmpty()) ? "" : local.images.get(0);
                local.thumb = thumb == null ? "" : thumb;
                local.voice = voice == null ? "" : voice;
                local.audio = audio == null ? "" : audio;
                local.audioName = audioName == null ? "" : audioName;
                local.video = video == null ? "" : video;
                local.videoName = videoName == null ? "" : videoName;
                local.videoThumb = videoThumb == null ? "" : videoThumb;
                local.sticker = sticker == null ? "" : sticker;
                local.pollQuestion = pollQuestion == null ? "" : pollQuestion;
                if (pollOptions != null) local.pollOptions = new ArrayList<>(pollOptions);
                local.replyToId = replyId == null ? "" : replyId;
                local.replyToText = replyText == null ? "" : replyText;
                local.replyToName = replyName == null ? "" : replyName;
                local.createdAt = System.currentTimeMillis();
                local.mine = true;
                synchronized (messages) {
                    boolean exists = false;
                    for (PikApi.MsgItem mm : messages) if (mm.id.equals(key)) { exists = true; break; }
                    if (!exists && key != null && !key.isEmpty()) {
                        messages.add(local);
                        Collections.sort(messages, (a, b) -> Long.compare(a.createdAt, b.createdAt));
                        if (lastKey == null || key.compareTo(lastKey) > 0) lastKey = key;
                    }
                }
                if (local.pollQuestion != null && !local.pollQuestion.isEmpty()) {
                    fillPollDataIfNeeded(messages);
                }
                lastUpdatedAt = System.currentTimeMillis();
                postUpdate();
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void send() {
        String text = etMessage.getText().toString().trim();
        // режим правки: ➤ сохраняет текст вместо отправки нового
        if ("edit".equals(barMode)) {
            if (pendingEditId.isEmpty()) { cancelBar(); return; }
            if (text.isEmpty()) {
                Toast.makeText(this, "Пусто — нечего сохранять", Toast.LENGTH_SHORT).show();
                return;
            }
            final String id = pendingEditId;
            cancelBar();
            etMessage.setText("");
            editOut(id, text);
            return;
        }
        if (text.isEmpty() && pendingImages.isEmpty() && pendingAudio == null && pendingVideo == null) return;
        final List<String> imgs = new ArrayList<>(pendingImages);
        final String au = pendingAudio, auName = pendingAudioName;
        final String vd = pendingVideo, vdName = pendingVideoName, vdThumb = pendingVideoThumb;
        final String rid = pendingReplyId, rtx = pendingReplyText, rnm = pendingReplyName;
        final String th = pendingThumb;
        etMessage.setText("");
        pendingImages.clear();
        pendingAudio = null;
        pendingAudioName = "";
        pendingThumb = "";
        pendingVideo = null;
        pendingVideoName = "";
        pendingVideoThumb = "";
        cancelBar();
        updateAttachmentHint();
        sendOut(text, imgs, null, au, auName, null, null, rid, rtx, rnm, th, vd, vdName, vdThumb, "");
    }

    // сохранение правки: локально и на сервере
    private void editOut(final String msgId, final String newText) {
        new Thread(() -> {
            try {
                PikApi.editMessage(chatId, msgId, newText);
                synchronized (messages) {
                    for (PikApi.MsgItem mm : messages) {
                        if (mm.id.equals(msgId)) { mm.text = newText; mm.edited = true; break; }
                    }
                }
                postUpdate();
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка правки: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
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

    private void playVideoDialog(final PikApi.MsgItem m) {
        if (m.video == null || m.video.isEmpty()) return;
        Toast.makeText(this, "Готовим видео…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                String data = PikApi.resolveMedia(m.video);
                byte[] d = Base64.decode(data, Base64.DEFAULT);
                final File f = new File(getCacheDir(), "vid_" + m.id + ".mp4");
                FileOutputStream fo = new FileOutputStream(f);
                fo.write(d);
                fo.close();
                runOnUiThread(() -> {
                    VideoView vv = new VideoView(ChatActivity.this);
                    vv.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 700));
                    vv.setVideoPath(f.getAbsolutePath());
                    vv.setMediaController(new android.widget.MediaController(ChatActivity.this));
                    new AlertDialog.Builder(ChatActivity.this)
                            .setTitle(m.videoName == null || m.videoName.isEmpty() ? "Видео" : m.videoName)
                            .setView(vv)
                            .setPositiveButton("Закрыть", (d2, w2) -> {
                                vv.stopPlayback();
                                f.delete();
                            })
                            .show();
                    vv.start();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(ChatActivity.this, "Ошибка видео: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private class MsgAdapter extends ArrayAdapter<PikApi.MsgItem> {
        MsgAdapter(List<PikApi.MsgItem> items) { super(ChatActivity.this, 0, items); }
        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            PikApi.MsgItem m = getItem(position);
            LinearLayout outer = new LinearLayout(ChatActivity.this);
            outer.setOrientation(LinearLayout.VERTICAL);
            outer.setPadding(16, 4, 16, 4);
            outer.setBackgroundColor(0x00000000);

            LinearLayout row = new LinearLayout(ChatActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.TOP);

            LinearLayout bubble = new LinearLayout(ChatActivity.this);
            bubble.setOrientation(LinearLayout.VERTICAL);
            bubble.setPadding(20, 12, 20, 12);
            bubble.setBackgroundColor(m.mine
                    ? (WkTheme.isDark() ? 0xFF3A506B : 0xFFD9E7F7)
                    : WkTheme.card());

            TextView tvSender = new TextView(ChatActivity.this);
            String who = m.mine ? "Вы" : (m.senderName == null || m.senderName.isEmpty() ? "Собеседник" : m.senderName);
            // галочки прочтения на своих сообщениях: ✓ — отправлено, ✓✓ — все собеседники прочитали.
            // Допуск 3 секунды: метка прочтения пишется по сообщению, которое человек видел на экране,
            // а серверное createdAt чуть меньше локального — без допуска галочка вечно одинарная
            String ticks = "";
            if (m.mine) ticks = (m.createdAt <= otherReadAt + 3000) ? "  ✓✓" : "  ✓";
            tvSender.setText(who + "  ·  " + PikApi.formatStamp(m.createdAt) + ticks);
            tvSender.setTextColor(WkTheme.link()); tvSender.setTextSize(12);
            bubble.addView(tvSender);

            // цитата ответа
            if (m.replyToId != null && !m.replyToId.isEmpty()) {
                TextView tvQuote = new TextView(ChatActivity.this);
                String nm = (m.replyToName == null || m.replyToName.isEmpty()) ? "" : m.replyToName + ": ";
                tvQuote.setText("↩ " + nm + (m.replyToText == null ? "" : m.replyToText));
                tvQuote.setTextColor(WkTheme.link());
                tvQuote.setTextSize(12);
                tvQuote.setMaxLines(2);
                tvQuote.setBackgroundColor(0x33D9E7F7);
                tvQuote.setPadding(10, 6, 10, 6);
                bubble.addView(tvQuote);
            }

            // стикер: квадрат 200px, чанковые докачиваются в фоне
            if (m.sticker != null && !m.sticker.isEmpty()) {
                Bitmap st = bmpCache.get("st_" + m.id);
                if (st == null && !m.sticker.startsWith("chunk:")) {
                    st = decodeScaled(m.sticker, 200);
                    if (st != null) bmpCache.put("st_" + m.id, st);
                }
                ImageView iv = new ImageView(ChatActivity.this);
                if (st != null) iv.setImageBitmap(st);
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(200, 200);
                iv.setLayoutParams(sp);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                bubble.addView(iv);
                if (st == null) {
                    TextView tvWait = new TextView(ChatActivity.this);
                    tvWait.setText("Стикер");
                    tvWait.setTextColor(0xFF888888);
                    tvWait.setTextSize(13);
                    bubble.addView(tvWait);
                }
            }

            // кружок: квадратная миниатюра, тап — воспроизведение
            if (m.circle != null && !m.circle.isEmpty()) {
                Bitmap ct = bmpCache.get(m.id + "_c");
                if (ct == null && m.circleThumb != null && !m.circleThumb.isEmpty()) {
                    ct = decodeScaled(m.circleThumb, 360);
                    if (ct != null) bmpCache.put(m.id + "_c", ct);
                }
                if (ct == null && !m.circle.startsWith("chunk:")) {
                    ct = bmpCache.get(m.id + "_cf");
                    if (ct == null) {
                        ct = decodeScaled(m.circle, 360);
                        if (ct != null) bmpCache.put(m.id + "_cf", ct);
                    }
                }
                if (ct == null && m.circle.startsWith("chunk:")) {
                    ct = bmpCache.get("cr_" + m.id);
                }
                ImageView iv = new ImageView(ChatActivity.this);
                if (ct != null) iv.setImageBitmap(ct);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(220, 220);
                cp.setMargins(0, 4, 0, 4);
                iv.setLayoutParams(cp);
                iv.setOnClickListener(v -> playCircle(m));
                bubble.addView(iv);
                if (ct == null) {
                    TextView tvWait = new TextView(ChatActivity.this);
                    tvWait.setText("Кружок");
                    tvWait.setTextColor(0xFF888888);
                    tvWait.setTextSize(13);
                    bubble.addView(tvWait);
                }
            }

            // видео: стоп-кадр с подписью, тап открывает плеер
            if (m.video != null && !m.video.isEmpty()) {
                Bitmap vt = null;
                if (m.videoThumb != null && !m.videoThumb.isEmpty()) {
                    vt = bmpCache.get(m.id + "_v");
                    if (vt == null) {
                        vt = decodeScaled(m.videoThumb, 360);
                        if (vt != null) bmpCache.put(m.id + "_v", vt);
                    }
                }
                if (vt != null) {
                    LinearLayout vidRow = new LinearLayout(ChatActivity.this);
                    vidRow.setOrientation(LinearLayout.VERTICAL);
                    ImageView iv = new ImageView(ChatActivity.this);
                    iv.setImageBitmap(vt);
                    iv.setAdjustViewBounds(true);
                    iv.setMaxHeight(400);
                    iv.setPadding(0, 4, 0, 4);
                    iv.setOnClickListener(v -> playVideoDialog(m));
                    vidRow.addView(iv);
                    TextView tvVid = new TextView(ChatActivity.this);
                    String vn = (m.videoName == null || m.videoName.isEmpty()) ? "Видео" : m.videoName;
                    tvVid.setText("▶ " + vn);
                    tvVid.setTextColor(WkTheme.link()); tvVid.setTextSize(13);
                    tvVid.setOnClickListener(v -> playVideoDialog(m));
                    vidRow.addView(tvVid);
                    bubble.addView(vidRow);
                } else {
                    Button btnVideo = new Button(ChatActivity.this);
                    String vn = (m.videoName == null || m.videoName.isEmpty()) ? "Видео" : m.videoName;
                    btnVideo.setText("▶ " + vn);
                    btnVideo.setTextSize(14);
                    btnVideo.setBackgroundColor(WkTheme.hover());
                    btnVideo.setTextColor(WkTheme.text());
                    btnVideo.setOnClickListener(v -> playVideoDialog(m));
                    bubble.addView(btnVideo);
                }
            }

            if (m.voice != null && !m.voice.isEmpty()) {
                Button btnVoice = new Button(ChatActivity.this);
                btnVoice.setText(m.id.equals(playingId) ? "■" : "▶");
                btnVoice.setTextSize(16);
                btnVoice.setBackgroundColor(WkTheme.hover());
                btnVoice.setTextColor(WkTheme.text());
                final String mid = m.id, vb64 = m.voice;
                btnVoice.setOnClickListener(v -> {
                    if (mid.equals(playingId)) {
                        stopPlayback();
                        btnVoice.setText("▶");
                    } else {
                        playMedia(mid, vb64, "voice.aac");
                        btnVoice.setText("■");
                    }
                });
                bubble.addView(btnVoice);
            }

            if (m.audio != null && !m.audio.isEmpty()) {
                Button btnAudioMsg = new Button(ChatActivity.this);
                String label = (m.audioName == null || m.audioName.isEmpty()) ? "Аудио" : m.audioName;
                btnAudioMsg.setText((m.id.equals(playingId) ? "■ " : "▶ ") + label);
                btnAudioMsg.setTextSize(14);
                btnAudioMsg.setBackgroundColor(WkTheme.hover());
                btnAudioMsg.setTextColor(WkTheme.text());
                final String mid = m.id, ab64 = m.audio, nm = label;
                btnAudioMsg.setOnClickListener(v -> {
                    if (mid.equals(playingId)) {
                        stopPlayback();
                        btnAudioMsg.setText("▶ " + nm);
                    } else {
                        playMedia(mid, ab64, nm);
                        btnAudioMsg.setText("■ " + nm);
                    }
                });
                bubble.addView(btnAudioMsg);
            }

            if (m.pollQuestion != null && !m.pollQuestion.isEmpty() && m.pollOptions != null) {
                TextView tvQ = new TextView(ChatActivity.this);
                tvQ.setText("📊 " + m.pollQuestion);
                tvQ.setTextColor(WkTheme.text()); tvQ.setTextSize(15);
                bubble.addView(tvQ);
                for (int i = 0; i < m.pollOptions.size(); i++) {
                    final int idx = i;
                    int cnt = 0;
                    if (m.pollCounts != null && m.pollCounts.containsKey(idx)) cnt = m.pollCounts.get(idx);
                    Button ob = new Button(ChatActivity.this);
                    ob.setText(m.pollOptions.get(i) + " · " + cnt + (m.myPollVote == idx ? " ✓" : ""));
                    ob.setTextSize(14);
                    ob.setBackgroundColor(WkTheme.isDark() ? WkTheme.hover() : 0xFFEDEDED);
                    ob.setTextColor(WkTheme.text());
                    ob.setOnClickListener(v -> voteFor(m, idx));
                    bubble.addView(ob);
                }
            }

            if (m.images != null && !m.images.isEmpty()) {
                // первое фото — миниатюра, тап открывает полное
                Bitmap t = null;
                if (m.thumb != null && !m.thumb.isEmpty()) {
                    t = bmpCache.get(m.id + "_t");
                    if (t == null) {
                        t = decodeScaled(m.thumb, 360);
                        if (t != null) bmpCache.put(m.id + "_t", t);
                    }
                }
                if (t == null) {
                    String ck = m.id + "_0";
                    t = bmpCache.get(ck);
                    if (t == null && !m.image.isEmpty()) {
                        t = decodeScaled(m.image, 720);
                        if (t != null) bmpCache.put(ck, t);
                    }
                }
                if (t != null) {
                    ImageView iv = new ImageView(ChatActivity.this);
                    iv.setImageBitmap(t);
                    iv.setAdjustViewBounds(true);
                    iv.setMaxHeight(400);
                    iv.setPadding(0, 4, 0, 4);
                    final String full = m.image;
                    iv.setOnClickListener(v -> showFullImage(full));
                    bubble.addView(iv);
                }
                for (int i = 1; i < m.images.size(); i++) {
                    String ck = m.id + "_" + i;
                    Bitmap bmp = bmpCache.get(ck);
                    if (bmp == null) {
                        bmp = decodeScaled(m.images.get(i), 720);
                        if (bmp != null) bmpCache.put(ck, bmp);
                    }
                    if (bmp != null) {
                        ImageView iv = new ImageView(ChatActivity.this);
                        iv.setImageBitmap(bmp);
                        iv.setAdjustViewBounds(true);
                        iv.setMaxHeight(500);
                        iv.setPadding(0, 4, 0, 4);
                        final String full = m.images.get(i);
                        iv.setOnClickListener(v -> showFullImage(full));
                        bubble.addView(iv);
                    }
                }
            }
            if (m.text != null && !m.text.isEmpty()) {
                TextView tvText = new TextView(ChatActivity.this);
                tvText.setText(m.text + (m.edited ? "  (изменено)" : ""));
                tvText.setTextColor(WkTheme.text()); tvText.setTextSize(WkTheme.msgFontSp());
                Linkify.addLinks(tvText, Linkify.WEB_URLS);
                tvText.setMovementMethod(LinkMovementMethod.getInstance());
                tvText.setLinkTextColor(WkTheme.link());
                bubble.addView(tvText);
            }

            if (m.mine) {
                row.setGravity(Gravity.RIGHT);
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                bp.setMargins(120, 0, 0, 0);
                row.addView(bubble, bp);
                bubble.setOnLongClickListener(v -> { showMsgMenu(m); return true; });
            } else {
                Bitmap av = bmpCache.get(m.id + "_av");
                if (av == null) {
                    av = decodeScaled(m.avatar, 128);
                    if (av != null) bmpCache.put(m.id + "_av", av);
                }
                if (av != null) {
                    ImageView iv = new ImageView(ChatActivity.this);
                    iv.setImageBitmap(av);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(64, 64);
                    ap.setMargins(0, 4, 12, 0);
                    iv.setLayoutParams(ap);
                    row.addView(iv);
                }
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                bp.setMargins(0, 0, 120, 0);
                row.addView(bubble, bp);
                bubble.setOnLongClickListener(v -> { showMsgMenu(m); return true; });
            }

            outer.addView(row);
            return outer;
        }
    }
}
