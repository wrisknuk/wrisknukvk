package com.wrisknuk.wkontakte;

import android.Manifest;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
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
import android.os.Looper;
import android.provider.MediaStore;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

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
    private static final long MAX_AUDIO_BYTES = 5L * 1024 * 1024;
    private static final long MAX_VIDEO_BYTES = 5L * 1024 * 1024;
    private static final long MAX_CIRCLE_BYTES = 30L * 1024 * 1024;
    private static final int CHUNK_THRESHOLD = 600000;
    private static final long POLL_MS = 10000L;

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
    private String pendingAudio = null, pendingAudioName = "", pendingThumb = "";
    private String pendingVideo = null, pendingVideoName = "", pendingVideoThumb = "";
    private String pendingReplyId = "", pendingReplyText = "", pendingReplyName = "";
    private String pendingEditId = "", barMode = "";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poller = new Runnable() {
        @Override public void run() { refreshMessages(); handler.postDelayed(this, POLL_MS); }
    };
    private final ExecutorService io = Executors.newFixedThreadPool(4);

    private final List<PikApi.MsgItem> messages = new ArrayList<>();
    private String lastKey = "";
    private long lastUpdatedAt = 0;
    private boolean fullLoaded = false;
    private final Set<String> pendingStickerResolves = new HashSet<>();
    private final Set<String> pollLoaded = new HashSet<>();
    private String otherUid = "";
    private long otherReadAt = 0, myMarkedReadAt = 0;
    private MediaRecorder recorder; private String voicePath; private boolean recording = false;
    private MediaPlayer player; private String playingId = "";

    private LinearLayout llStickerPanel;
    private GridView gvStickers;
    private TextView tvStickerPackName;
    private List<PikApi.StickerPackItem> stickerPacks = new ArrayList<>();
    private List<PikApi.StickerPackItem> publicPacks = new ArrayList<>();
    private int currentPackIdx = -1, viewingPublicIdx = -1;
    private final List<String> packDisplay = new ArrayList<>();
    private ArrayAdapter<String> stickerAdapter;
    private boolean packsLoaded = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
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

        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }

        final ImageView ivChatAvatar = findViewById(R.id.ivChatAvatar);
        otherUid = otherUidFrom(chatId);
        View.OnClickListener openProfile = v -> openOtherProfile();
        findViewById(R.id.tvChatTitle).setOnClickListener(openProfile);
        ivChatAvatar.setOnClickListener(openProfile);
        if (!otherUid.isEmpty()) {
            final String uid = otherUid;
            io.submit(() -> {
                try {
                    final PikApi.UserInfoItem u = PikApi.loadUserInfo(uid);
                    runOnUiThread(() -> {
                        if (u.name != null && !u.name.isEmpty())
                            ((TextView) findViewById(R.id.tvChatTitle)).setText(u.name);
                        loadBitmapInto(ivChatAvatar, "av_" + uid, u.avatar, 128);
                    });
                } catch (Exception ignored) {}
            });
        } else {
            final String cid = chatId;
            io.submit(() -> {
                try {
                    final PikApi.ChatMeta meta = PikApi.loadChatMeta(cid);
                    runOnUiThread(() -> {
                        if (meta.title != null && !meta.title.isEmpty())
                            ((TextView) findViewById(R.id.tvChatTitle)).setText(meta.title);
                    });
                } catch (Exception ignored) {}
            });
            findViewById(R.id.tvChatTitle).setOnLongClickListener(v -> { showGroupMenu(); return true; });
        }

        btnAttach.setOnClickListener(v -> {
            if (recording) { stopRecording(true); return; }
            showAttachMenu();
        });
        findViewById(R.id.btnStickerPacks).setOnClickListener(v -> showPackMenu());
        findViewById(R.id.btnStickerAdd).setOnClickListener(v -> {
            if (viewingPublicIdx >= 0) { Toast.makeText(this, "Это общий пак — установите копию через «Паки»", Toast.LENGTH_SHORT).show(); return; }
            if (currentPackIdx < 0) { Toast.makeText(this, "Сначала выберите или создайте пак", Toast.LENGTH_SHORT).show(); return; }
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*");
            startActivityForResult(Intent.createChooser(intent, "Выберите картинку стикера"), REQ_STICKER_PICK);
        });
        gvStickers.setOnItemClickListener((parent, view, position, id) -> {
            PikApi.StickerPackItem pack = displayedPack();
            if (pack == null || position >= pack.stickers.size()) return;
            sendSticker(pack.stickers.get(position));
        });
        gvStickers.setOnItemLongClickListener((parent, view, position, id) -> {
            if (viewingPublicIdx >= 0) return false;
            if (currentPackIdx < 0 || position >= stickerPacks.get(currentPackIdx).stickers.size()) return false;
            confirmRemoveSticker(position);
            return true;
        });
        applyChatTheme();
    }

    private void loadBitmapInto(ImageView iv, String key, String b64, int maxDim) {
        if (b64 == null || b64.isEmpty()) { iv.setImageDrawable(null); return; }
        Bitmap cached = ImageCache.get(key);
        if (cached != null) { iv.setImageBitmap(cached); return; }
        iv.setImageDrawable(null);
        ImageCache.loadAsync(key, b64, maxDim, () -> {
            Bitmap b = ImageCache.get(key);
            if (b != null) runOnUiThread(() -> iv.setImageBitmap(b));
        });
    }

    @Override public void onTrimMemory(int level) { super.onTrimMemory(level); if (level >= TRIM_MEMORY_RUNNING_LOW) ImageCache.evictAll(); }

    private void paint(View v, int bg, Integer fg) {
        if (v == null) return;
        try { v.setBackgroundColor(bg); } catch (Exception ignored) {}
        if (fg != null && v instanceof TextView) ((TextView) v).setTextColor(fg);
    }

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

    private void applyWallpaper() {
        try {
            android.view.ViewGroup content = (android.view.ViewGroup) getWindow().getDecorView().findViewById(android.R.id.content);
            String wall = WkTheme.chatWall();
            if (wall == null || wall.isEmpty()) { content.setBackground(new android.graphics.drawable.ColorDrawable(WkTheme.bg())); return; }
            ImageCache.loadAsync("wall_chat", wall, 1080, () -> {
                Bitmap w = ImageCache.get("wall_chat");
                if (w == null) { content.setBackground(new android.graphics.drawable.ColorDrawable(WkTheme.bg())); return; }
                content.post(() -> {
                    try {
                        if (content.getWidth() == 0 || content.getHeight() == 0) return;
                        float scale = Math.max((float) content.getWidth() / w.getWidth(), (float) content.getHeight() / w.getHeight());
                        Matrix m = new Matrix(); m.setScale(scale, scale);
                        m.postTranslate((content.getWidth() - w.getWidth() * scale) / 2f, (content.getHeight() - w.getHeight() * scale) / 2f);
                        BitmapShader sh = new BitmapShader(w, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                        sh.setLocalMatrix(m);
                        PaintDrawable d = new PaintDrawable(); d.getPaint().setShader(sh);
                        content.setBackground(d);
                    } catch (Exception ignored) {}
                });
            });
        } catch (Exception ignored) {}
    }

    private static String otherUidFrom(String chatId) {
        if (chatId == null || !chatId.startsWith("dm_")) return "";
        String rest = chatId.substring(3);
        int i = rest.indexOf('_'); if (i <= 0) return "";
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

    private void showGroupMenu() {
        if (otherUid != null && !otherUid.isEmpty()) return;
        final String cid = chatId;
        io.submit(() -> {
            try {
                final PikApi.ChatMeta meta = PikApi.loadChatMeta(cid);
                runOnUiThread(() -> new AlertDialog.Builder(ChatActivity.this)
                        .setTitle(meta.title == null || meta.title.isEmpty() ? "Группа" : meta.title)
                        .setItems(new CharSequence[]{"Настройки группы", "Выйти из группы"}, (d, which) -> {
                            if (which == 0) showGroupSettingsDialog(meta.title); else confirmLeaveGroup();
                        }).setNeutralButton("Отмена", null).show());
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(ChatActivity.this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        });
    }

    private void showGroupSettingsDialog(final String currentTitle) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL); box.setPadding(40, 20, 40, 0);
        final EditText etTitle = new EditText(this); etTitle.setHint("Название группы"); etTitle.setText(currentTitle == null ? "" : currentTitle);
        box.addView(etTitle);
        Button btnPhoto = new Button(this); btnPhoto.setText("Фото группы"); btnPhoto.setTextColor(0xFFFFFFFF); btnPhoto.setBackgroundColor(WkTheme.accent());
        btnPhoto.setOnClickListener(v -> startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), REQ_GROUP_AVATAR));
        box.addView(btnPhoto);
        new AlertDialog.Builder(this).setTitle("Настройки группы").setView(box)
                .setPositiveButton("Сохранить", (d, w) -> {
                    final String title = etTitle.getText().toString().trim();
                    if (title.isEmpty()) { Toast.makeText(this, "Название не может быть пустым", Toast.LENGTH_SHORT).show(); return; }
                    io.submit(() -> { try { PikApi.updateGroupInfo(chatId, title, null); runOnUiThread(() -> { Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show(); ((TextView) findViewById(R.id.tvChatTitle)).setText(title); }); }
                        catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); } });
                }).setNegativeButton("Отмена", null).show();
    }

    private void confirmLeaveGroup() {
        if (otherUid != null && !otherUid.isEmpty()) return;
        new AlertDialog.Builder(this).setTitle("Группа").setMessage("Выйти из группы?")
                .setPositiveButton("Выйти", (d, w) -> io.submit(() -> {
                    try { PikApi.leaveGroup(chatId); runOnUiThread(this::finish); }
                    catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
                })).setNegativeButton("Отмена", null).show();
    }

    private PikApi.StickerPackItem displayedPack() {
        if (viewingPublicIdx >= 0 && viewingPublicIdx < publicPacks.size()) return publicPacks.get(viewingPublicIdx);
        if (currentPackIdx >= 0 && currentPackIdx < stickerPacks.size()) return stickerPacks.get(currentPackIdx);
        return null;
    }

    private void toggleStickerPanel() {
        if (llStickerPanel.getVisibility() == View.VISIBLE) llStickerPanel.setVisibility(View.GONE);
        else { llStickerPanel.setVisibility(View.VISIBLE); loadPacksIfNeeded(); }
    }

    private void loadPacksIfNeeded() {
        if (packsLoaded) { refreshPackUi(); return; }
        tvStickerPackName.setText("Загрузка паков…");
        io.submit(() -> {
            try {
                List<PikApi.StickerPackItem> packs = PikApi.loadStickerPacks();
                stickerPacks = packs; packsLoaded = true;
                if (currentPackIdx < 0 && !packs.isEmpty()) currentPackIdx = 0;
                runOnUiThread(this::refreshPackUi);
            } catch (Exception e) { runOnUiThread(() -> { tvStickerPackName.setText("Ошибка паков"); Toast.makeText(this, "Ошибка стикеров: " + e.getMessage(), Toast.LENGTH_SHORT).show(); }); }
        });
    }

    private void refreshPackUi() {
        PikApi.StickerPackItem pack = displayedPack();
        if (pack == null) { tvStickerPackName.setText("Паков нет — создайте через «Паки»"); packDisplay.clear(); stickerAdapter = null; gvStickers.setAdapter(null); return; }
        if (viewingPublicIdx >= 0) tvStickerPackName.setText("🌐 " + pack.name + " · от " + (pack.ownerName.isEmpty() ? "?" : pack.ownerName) + " (" + pack.stickers.size() + ")");
        else tvStickerPackName.setText(pack.name + " (" + pack.stickers.size() + "/" + PikApi.MAX_STICKERS_PER_PACK + ")");
        packDisplay.clear(); packDisplay.addAll(pack.stickers);
        stickerAdapter = new ArrayAdapter<String>(this, 0, packDisplay) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                ImageView iv = convertView instanceof ImageView ? (ImageView) convertView : new ImageView(ChatActivity.this);
                iv.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 190));
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER); iv.setPadding(4, 4, 4, 4);
                String ref = packDisplay.get(position);
                String key = "pk_" + pack.id + "_" + position;
                Bitmap b = ImageCache.get(key);
                if (b != null) { iv.setImageBitmap(b); return iv; }
                iv.setImageDrawable(null);
                if (ref.startsWith("chunk:")) {
                    resolvePackChunk(key, ref, position);
                } else if (!ref.startsWith("pk:")) {
                    ImageCache.loadAsync(key, ref, 200, () -> { if (position < packDisplay.size() && stickerAdapter != null) stickerAdapter.notifyDataSetChanged(); });
                }
                return iv;
            }
        };
        gvStickers.setAdapter(stickerAdapter);
    }

    private void resolvePackChunk(String key, String ref, int position) {
        if (pendingStickerResolves.contains(key)) return;
        pendingStickerResolves.add(key);
        io.submit(() -> {
            try { String data = PikApi.resolveMedia(ref); ImageCache.loadAsync(key, data, 200, () -> { if (stickerAdapter != null) stickerAdapter.notifyDataSetChanged(); }); }
            catch (Exception ignored) {}
        });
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
        final int createAt = items.size(); items.add("＋ Создать новый пак");
        final int deleteAt, toggleAt;
        if (viewingPublicIdx < 0 && currentPackIdx >= 0) {
            deleteAt = items.size(); items.add("🗑 Удалить выбранный пак");
            PikApi.StickerPackItem cur = stickerPacks.get(currentPackIdx);
            toggleAt = items.size(); items.add(cur.isPublic ? "🔒 Убрать из общих" : "🌐 Сделать пак общим");
        } else { deleteAt = -1; toggleAt = -1; }
        final int publicAt = items.size(); items.add("🌐 Смотреть общие паки");
        new AlertDialog.Builder(this).setTitle("Паки стикеров").setItems(items.toArray(new CharSequence[0]), (d, which) -> {
            if (which == createAt) { createPackDialog(); return; }
            if (which == deleteAt) { confirmDeletePack(); return; }
            if (which == toggleAt) { togglePackPublic(); return; }
            if (which == publicAt) { showPublicMenu(); return; }
            if (which < ownIdx.size()) { currentPackIdx = ownIdx.get(which); viewingPublicIdx = -1; refreshPackUi(); }
        }).show();
    }

    private void togglePackPublic() {
        if (viewingPublicIdx >= 0 || currentPackIdx < 0) return;
        final PikApi.StickerPackItem pack = stickerPacks.get(currentPackIdx);
        io.submit(() -> { try {
            PikApi.setStickerPackPublic(pack.id, !pack.isPublic);
            stickerPacks = PikApi.loadStickerPacks();
            currentPackIdx = Math.min(currentPackIdx, stickerPacks.size() - 1);
            runOnUiThread(() -> { refreshPackUi();
                Toast.makeText(this, pack.isPublic ? "Пак скрыт из общих" : "Пак теперь виден всем", Toast.LENGTH_SHORT).show(); });
        } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); } });
    }

    private void showPublicMenu() {
        Toast.makeText(this, "Загружаем общие паки…", Toast.LENGTH_SHORT).show();
        io.submit(() -> {
            List<PikApi.StickerPackItem> loaded;
            try { loaded = PikApi.loadPublicStickerPacks(); }
            catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); return; }
            publicPacks = loaded;
            runOnUiThread(() -> {
                List<String> items = new ArrayList<>();
                final List<Integer> pubIdx = new ArrayList<>();
                for (int i = 0; i < publicPacks.size(); i++) {
                    PikApi.StickerPackItem p = publicPacks.get(i);
                    if (p.ownerUid.equals(PikApi.myUid)) continue;
                    items.add(p.name + " · от " + (p.ownerName.isEmpty() ? "?" : p.ownerName) + " (" + p.stickers.size() + ")");
                    pubIdx.add(i);
                }
                if (items.isEmpty()) { Toast.makeText(this, "Общих паков пока нет", Toast.LENGTH_SHORT).show(); return; }
                new AlertDialog.Builder(this).setTitle("Общие паки").setItems(items.toArray(new CharSequence[0]), (d, which) -> {
                    final PikApi.StickerPackItem p = publicPacks.get(pubIdx.get(which));
                    new AlertDialog.Builder(this).setTitle(p.name)
                            .setMessage("Автор: " + (p.ownerName.isEmpty() ? "?" : p.ownerName) + "\nСтикеров: " + p.stickers.size())
                            .setPositiveButton("Посмотреть", (d2, w2) -> { viewingPublicIdx = pubIdx.get(which); refreshPackUi(); })
                            .setNegativeButton("Установить копию", (d2, w2) -> installPublicCopy(p))
                            .setNeutralButton("Отмена", null).show();
                }).setNegativeButton("Закрыть", null).show();
            });
        });
    }

    private void installPublicCopy(final PikApi.StickerPackItem src) {
        Toast.makeText(this, "Устанавливаем копию…", Toast.LENGTH_SHORT).show();
        io.submit(() -> {
            try {
                String newName = src.name + " (копия)";
                PikApi.installPublicPack(src, newName);
                stickerPacks = PikApi.loadStickerPacks(); packsLoaded = true;
                for (int i = 0; i < stickerPacks.size(); i++) if (stickerPacks.get(i).name.equals(newName)) { currentPackIdx = i; break; }
                viewingPublicIdx = -1;
                runOnUiThread(this::refreshPackUi);
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка установки: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        });
    }

    private void createPackDialog() {
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setPadding(40, 20, 40, 0);
        final EditText et = new EditText(this); et.setHint("Название пака"); box.addView(et);
        new AlertDialog.Builder(this).setTitle("Новый пак стикеров").setView(box).setPositiveButton("Создать", (d, w) -> {
            String name = et.getText().toString().trim(); if (name.isEmpty()) { Toast.makeText(this, "Введите название", Toast.LENGTH_SHORT).show(); return; }
            io.submit(() -> { try {
                PikApi.createStickerPack(name);
                stickerPacks = PikApi.loadStickerPacks(); packsLoaded = true;
                for (int i = 0; i < stickerPacks.size(); i++) if (stickerPacks.get(i).name.equals(name)) { currentPackIdx = i; break; }
                viewingPublicIdx = -1; runOnUiThread(this::refreshPackUi);
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); } });
        }).setNegativeButton("Отмена", null).show();
    }

    private void confirmDeletePack() {
        if (viewingPublicIdx >= 0 || currentPackIdx < 0) return;
        final PikApi.StickerPackItem pack = stickerPacks.get(currentPackIdx);
        new AlertDialog.Builder(this).setTitle("Удалить пак?").setMessage("Пак «" + pack.name + "» и все его стикеры будут удалены.")
                .setPositiveButton("Удалить", (d, w) -> io.submit(() -> { try {
                    PikApi.deleteStickerPack(pack.id);
                    stickerPacks = PikApi.loadStickerPacks();
                    currentPackIdx = stickerPacks.isEmpty() ? -1 : Math.min(currentPackIdx, stickerPacks.size() - 1);
                    runOnUiThread(this::refreshPackUi);
                } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); } }))
                .setNegativeButton("Отмена", null).show();
    }

    private void confirmRemoveSticker(final int position) {
        if (viewingPublicIdx >= 0 || currentPackIdx < 0) return;
        final PikApi.StickerPackItem pack = stickerPacks.get(currentPackIdx);
        new AlertDialog.Builder(this).setTitle("Удалить стикер?").setMessage("Стикер будет удалён из пака «" + pack.name + "».")
                .setPositiveButton("Удалить", (d, w) -> io.submit(() -> { try {
                    PikApi.removeStickerFromPack(pack.id, pack.name, position);
                    stickerPacks = PikApi.loadStickerPacks();
                    currentPackIdx = Math.min(currentPackIdx, stickerPacks.size() - 1);
                    runOnUiThread(this::refreshPackUi);
                } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); } }))
                .setNegativeButton("Отмена", null).show();
    }

    private void sendSticker(String stickerRef) {
        if (stickerRef == null || stickerRef.isEmpty()) return;
        llStickerPanel.setVisibility(View.GONE);
        final String rid = pendingReplyId, rtx = pendingReplyText, rnm = pendingReplyName;
        cancelBar();
        sendOut("", null, null, null, null, null, null, rid, rtx, rnm, "", null, null, "", stickerRef);
    }

    private void showAttachMenu() {
        new AlertDialog.Builder(this).setTitle("Прикрепить").setItems(new CharSequence[]{
                "Кружок (до 30 сек)", "Фото (до " + MAX_PHOTOS + ")", "Аудио (до 5 МБ)",
                "Видео (до 5 МБ)", "Голосовое сообщение", "Опрос", "Стикеры"
        }, (d, which) -> {
            if (which == 0) pickCircle();
            else if (which == 1) { Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*"); i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true); startActivityForResult(Intent.createChooser(i, "Выберите фото (до 6)"), REQ_CHAT_PHOTO); }
            else if (which == 2) startActivityForResult(Intent.createChooser(new Intent(Intent.ACTION_GET_CONTENT).setType("audio/*"), "Выберите аудио (до 5 МБ)"), REQ_AUDIO);
            else if (which == 3) startActivityForResult(Intent.createChooser(new Intent(Intent.ACTION_GET_CONTENT).setType("video/*"), "Выберите видео (до 5 МБ)"), REQ_VIDEO);
            else if (which == 4) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecording();
                else ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            } else if (which == 5) showPollDialog(); else toggleStickerPanel();
        }).show();
    }

    private void pickCircle() {
        Intent i = new Intent(MediaStore.ACTION_VIDEO_CAPTURE);
        i.putExtra(MediaStore.EXTRA_DURATION_LIMIT, 30);
        i.putExtra(MediaStore.EXTRA_VIDEO_QUALITY, 0);
        i.putExtra("android.intent.extras.CAMERA_FACING", 1);
        i.putExtra("android.intent.extra.USE_FRONT_CAMERA", true);
        startActivityForResult(i, REQ_CIRCLE);
    }

    private void showPollDialog() {
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setPadding(40, 20, 40, 0);
        final EditText etQ = new EditText(this); etQ.setHint("Вопрос"); box.addView(etQ);
        final EditText etOpts = new EditText(this); etOpts.setHint("Варианты, каждый с новой строки\n(от 2 до 6)"); etOpts.setMinLines(4); etOpts.setGravity(Gravity.TOP); box.addView(etOpts);
        new AlertDialog.Builder(this).setTitle("Новый опрос").setView(box).setPositiveButton("Отправить", (d, w) -> {
            String q = etQ.getText().toString().trim(); List<String> opts = new ArrayList<>();
            for (String s : etOpts.getText().toString().split("\n")) { String t = s.trim(); if (!t.isEmpty()) opts.add(t); if (opts.size() >= 6) break; }
            if (q.isEmpty() || opts.size() < 2) { Toast.makeText(this, "Нужен вопрос и хотя бы 2 варианта", Toast.LENGTH_SHORT).show(); return; }
            sendOut("", null, null, null, null, q, opts, "", "", "", "", null, null, "", "");
        }).setNegativeButton("Отмена", null).show();
    }

    private static String shortId(String id) { if (id == null) return "?"; return id.length() > 18 ? id.substring(0, 18) + "…" : id; }

    private String displayName(Uri uri) {
        try { Cursor c = getContentResolver().query(uri, null, null, null, null);
            if (c != null) { try { if (c.moveToFirst()) { int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (idx >= 0) { String n = c.getString(idx); if (n != null) return n; } } } finally { c.close(); } }
        } catch (Exception ignored) {}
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
        pendingReplyId = m.id; pendingReplyText = snippetOf(m);
        pendingReplyName = m.mine ? "Вы" : (m.senderName == null || m.senderName.isEmpty() ? "Собеседник" : m.senderName);
        barMode = "reply"; tvReplyText.setText("↩ " + pendingReplyName + ": " + pendingReplyText);
        llReplyBar.setVisibility(View.VISIBLE); etMessage.requestFocus();
    }

    private void startEdit(PikApi.MsgItem m) {
        pendingEditId = m.id; barMode = "edit";
        tvReplyText.setText("✏ Изменение: " + snippetOf(m)); llReplyBar.setVisibility(View.VISIBLE);
        etMessage.setText(m.text == null ? "" : m.text); etMessage.requestFocus();
    }

    private void cancelBar() { pendingReplyId = pendingReplyText = pendingReplyName = pendingEditId = barMode = ""; llReplyBar.setVisibility(View.GONE); }

    private void showMsgMenu(final PikApi.MsgItem m) {
        List<String> items = new ArrayList<>(); items.add("Перевести…"); items.add("Ответить");
        if (m.mine) { items.add("Изменить"); items.add("Удалить"); }
        new AlertDialog.Builder(this).setTitle("Сообщение").setItems(items.toArray(new CharSequence[0]), (d, which) -> {
            String what = items.get(which);
            if ("Перевести…".equals(what)) showTranslateMenu(m);
            else if ("Ответить".equals(what)) setReply(m);
            else if ("Изменить".equals(what)) startEdit(m);
            else confirmDelete(m);
        }).show();
    }

    private static final String[] LANG_NAMES = {"Русский", "Английский", "Немецкий", "Французский", "Испанский", "Итальянский", "Турецкий", "Китайский", "Японский", "Корейский", "Арабский"};
    private static final String[] LANG_CODES = {"ru", "en", "de", "fr", "es", "it", "tr", "zh-CN", "ja", "ko", "ar"};

    private void showTranslateMenu(final PikApi.MsgItem m) {
        if (m.text == null || m.text.trim().isEmpty()) { Toast.makeText(this, "Переводить нечего — в сообщении только вложения", Toast.LENGTH_SHORT).show(); return; }
        new AlertDialog.Builder(this).setTitle("Перевести на").setItems(LANG_NAMES, (d, which) -> translateMsg(m, LANG_CODES[which], LANG_NAMES[which])).setNegativeButton("Отмена", null).show();
    }

    private void translateMsg(final PikApi.MsgItem m, final String code, final String langName) {
        Toast.makeText(this, "Переводим…", Toast.LENGTH_SHORT).show();
        io.submit(() -> {
            try {
                final String res = PikApi.translateText(m.text, code);
                runOnUiThread(() -> {
                    AlertDialog d = new AlertDialog.Builder(ChatActivity.this).setTitle("Перевод (" + langName + ")")
                            .setMessage(res == null || res.isEmpty() ? "(пустой ответ)" : res).setPositiveButton("Закрыть", null).show();
                    d.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(WkTheme.card()));
                    int titleId = getResources().getIdentifier("alertTitle", "id", "android");
                    if (titleId != 0) { TextView t = d.findViewById(titleId); if (t != null) t.setTextColor(WkTheme.text()); }
                    d.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(WkTheme.link());
                });
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(ChatActivity.this, "Ошибка перевода: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        });
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_MIC && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) startRecording();
    }

    private void startRecording() {
        try {
            File f = new File(getCacheDir(), "voice_" + System.currentTimeMillis() + ".aac");
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(16000); recorder.setAudioEncodingBitRate(32000); recorder.setAudioChannels(1);
            recorder.setMaxDuration(60000); recorder.setOutputFile(f.getAbsolutePath());
            recorder.prepare(); recorder.start();
            voicePath = f.getAbsolutePath(); recording = true; btnAttach.setText("■");
            tvChatPhotoState.setText("Идёт запись… тапни по ■, чтобы отправить"); tvChatPhotoState.setVisibility(View.VISIBLE);
        } catch (Exception e) { recording = false; btnAttach.setText("📎"); Toast.makeText(this, "Микрофон недоступен: " + e.getMessage(), Toast.LENGTH_SHORT).show(); }
    }

    private void stopRecording(boolean sendIt) {
        if (!recording || recorder == null) return;
        try { recorder.stop(); } catch (Exception e) { voicePath = null; }
        try { recorder.release(); } catch (Exception ignored) {}
        recorder = null; recording = false; btnAttach.setText("📎"); tvChatPhotoState.setVisibility(View.GONE);
        final String path = voicePath; voicePath = null;
        if (!sendIt || path == null) { if (path != null) new File(path).delete(); return; }
        final String rid = pendingReplyId, rtx = pendingReplyText, rnm = pendingReplyName; cancelBar();
        io.submit(() -> {
            try {
                File f = new File(path); FileInputStream in = new FileInputStream(f);
                byte[] buf = new byte[(int) f.length()]; int read = in.read(buf); in.close(); f.delete();
                if (read <= 0) return;
                String b64 = Base64.encodeToString(buf, Base64.DEFAULT);
                sendOut("", null, b64, null, null, null, null, rid, rtx, rnm, "", null, null, "", "");
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка отправки: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        });
    }

    private void playMedia(String msgId, String b64, String name) {
        stopPlayback();
        io.submit(() -> {
            try {
                String data = PikApi.resolveMedia(b64);
                byte[] d = Base64.decode(data, Base64.DEFAULT);
                String ext = ".mp3";
                if (name != null && name.contains(".")) { ext = name.substring(name.lastIndexOf('.')); if (ext.length() > 8) ext = ".mp3"; }
                final File f = new File(getCacheDir(), "play_" + msgId + ext);
                FileOutputStream fo = new FileOutputStream(f); fo.write(d); fo.close();
                final MediaPlayer mp = new MediaPlayer(); mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
                runOnUiThread(() -> { player = mp; playingId = msgId; });
                mp.setDataSource(f.getAbsolutePath());
                mp.setOnPreparedListener(MediaPlayer::start);
                mp.setOnCompletionListener(p -> { playingId = ""; p.release(); if (player == p) player = null; f.delete(); });
                mp.prepareAsync();
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(ChatActivity.this, "Ошибка воспроизведения: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        });
    }

    private void stopPlayback() { if (player == null) return; try { player.stop(); } catch (Exception ignored) {} try { player.release(); } catch (Exception ignored) {} player = null; playingId = ""; }

    private void updateAttachmentHint() {
        StringBuilder sb = new StringBuilder();
        if (!pendingImages.isEmpty()) sb.append("Фото готово: ").append(pendingImages.size()).append(". ");
        if (pendingAudio != null) sb.append("Аудио: ").append(pendingAudioName.isEmpty() ? "файл" : pendingAudioName).append(". ");
        if (pendingVideo != null) sb.append("Видео приложено. ");
        if (sb.length() == 0) tvChatPhotoState.setVisibility(View.GONE);
        else { tvChatPhotoState.setText(sb.toString().trim()); tvChatPhotoState.setVisibility(View.VISIBLE); }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_CHAT_PHOTO && resultCode == RESULT_OK && data != null) {
            final List<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) { ClipData cd = data.getClipData(); for (int i = 0; i < cd.getItemCount(); i++) uris.add(cd.getItemAt(i).getUri()); }
            else if (data.getData() != null) uris.add(data.getData());
            if (uris.isEmpty()) return;
            io.submit(() -> {
                for (Uri u : uris) {
                    if (pendingImages.size() >= MAX_PHOTOS) break;
                    String[] ft = PikApi.compressPost(this, u); if (ft[0].isEmpty()) continue;
                    if (pendingImages.isEmpty()) pendingThumb = ft[1];
                    pendingImages.add(ft[0]);
                }
                runOnUiThread(this::updateAttachmentHint);
            });
        } else if (requestCode == REQ_AUDIO && resultCode == RESULT_OK && data != null && data.getData() != null) handleAudioPick(data.getData());
        else if (requestCode == REQ_VIDEO && resultCode == RESULT_OK && data != null && data.getData() != null) handleVideoPick(data.getData());
        else if (requestCode == REQ_CIRCLE && resultCode == RESULT_OK && data != null && data.getData() != null) handleCirclePick(data.getData());
        else if (requestCode == REQ_GROUP_AVATAR && resultCode == RESULT_OK && data != null && data.getData() != null) {
            final Uri uri = data.getData();
            io.submit(() -> {
                try { String[] ft = PikApi.compressPost(this, uri);
                    if (ft[1].isEmpty()) { runOnUiThread(() -> Toast.makeText(this, "Не удалось обработать картинку", Toast.LENGTH_SHORT).show()); return; }
                    PikApi.updateGroupInfo(chatId, null, ft[1]);
                    runOnUiThread(() -> Toast.makeText(this, "Фото группы обновлено", Toast.LENGTH_SHORT).show());
                } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка фото группы: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
            });
        } else if (requestCode == REQ_STICKER_PICK && resultCode == RESULT_OK && data != null && data.getData() != null) handleStickerPick(data.getData());
    }

    private void handleStickerPick(final Uri uri) {
        if (viewingPublicIdx >= 0 || currentPackIdx < 0) return;
        final PikApi.StickerPackItem pack = stickerPacks.get(currentPackIdx);
        io.submit(() -> {
            try {
                String b64 = PikApi.compressSticker(this, uri);
                if (b64.isEmpty()) { runOnUiThread(() -> Toast.makeText(this, "Не удалось обработать картинку", Toast.LENGTH_SHORT).show()); return; }
                PikApi.addStickerToPack(pack.id, pack.name, b64);
                stickerPacks = PikApi.loadStickerPacks(); currentPackIdx = Math.min(currentPackIdx, stickerPacks.size() - 1);
                runOnUiThread(this::refreshPackUi);
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка стикера: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        });
    }

    private void handleAudioPick(final Uri uri) {
        io.submit(() -> {
            try {
                InputStream in = getContentResolver().openInputStream(uri); if (in == null) return;
                ByteArrayOutputStream bos = new ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n; long total = 0; boolean tooBig = false;
                while ((n = in.read(buf)) > 0) { total += n; if (total > MAX_AUDIO_BYTES) { tooBig = true; break; } bos.write(buf, 0, n); }
                in.close();
                if (tooBig) { runOnUiThread(() -> Toast.makeText(this, "Аудио больше 5 МБ — выберите файл поменьше или обрежьте", Toast.LENGTH_LONG).show()); return; }
                String b64 = Base64.encodeToString(bos.toByteArray(), Base64.DEFAULT);
                runOnUiThread(() -> { tvChatPhotoState.setText("Загружаем аудио…"); tvChatPhotoState.setVisibility(View.VISIBLE); });
                pendingAudio = b64.length() > CHUNK_THRESHOLD ? "chunk:" + PikApi.uploadFile(b64) : b64;
                pendingAudioName = displayName(uri);
                runOnUiThread(this::updateAttachmentHint);
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка аудио: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        });
    }

    private void handleVideoPick(final Uri uri) {
        io.submit(() -> {
            try {
                InputStream in = getContentResolver().openInputStream(uri); if (in == null) return;
                ByteArrayOutputStream bos = new ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n; long total = 0; boolean tooBig = false;
                while ((n = in.read(buf)) > 0) { total += n; if (total > MAX_VIDEO_BYTES) { tooBig = true; break; } bos.write(buf, 0, n); }
                in.close();
                if (tooBig) { runOnUiThread(() -> Toast.makeText(this, "Видео больше 5 МБ — выберите короткий ролик или обрежьте", Toast.LENGTH_LONG).show()); return; }
                String thumb = "";
                try { MediaMetadataRetriever mmr = new MediaMetadataRetriever(); mmr.setDataSource(this, uri);
                    Bitmap frame = mmr.getFrameAtTime(0); mmr.release();
                    if (frame != null) { int w = frame.getWidth(), h = frame.getHeight();
                        if (Math.max(w, h) > 360) { float scale = 360f / Math.max(w, h); frame = Bitmap.createScaledBitmap(frame, Math.round(w * scale), Math.round(h * scale), true); }
                        ByteArrayOutputStream tb = new ByteArrayOutputStream(); frame.compress(Bitmap.CompressFormat.JPEG, 60, tb);
                        thumb = Base64.encodeToString(tb.toByteArray(), Base64.DEFAULT); }
                } catch (Exception ignored) {}
                final String th = thumb;
                String b64 = Base64.encodeToString(bos.toByteArray(), Base64.DEFAULT);
                runOnUiThread(() -> { tvChatPhotoState.setText("Загружаем видео…"); tvChatPhotoState.setVisibility(View.VISIBLE); });
                pendingVideo = b64.length() > CHUNK_THRESHOLD ? "chunk:" + PikApi.uploadFile(b64) : b64;
                pendingVideoName = displayName(uri); pendingVideoThumb = th;
                runOnUiThread(this::updateAttachmentHint);
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка видео: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        });
    }

    private void handleCirclePick(final Uri uri) {
        io.submit(() -> {
            try {
                InputStream in = getContentResolver().openInputStream(uri); if (in == null) return;
                ByteArrayOutputStream bos = new ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n; long total = 0; boolean tooBig = false;
                while ((n = in.read(buf)) > 0) { total += n; if (total > MAX_CIRCLE_BYTES) { tooBig = true; break; } bos.write(buf, 0, n); }
                in.close();
                if (tooBig) { runOnUiThread(() -> Toast.makeText(this, "Кружок больше 30 МБ — снимите короче", Toast.LENGTH_LONG).show()); return; }
                String thumb = "";
                try { MediaMetadataRetriever mmr = new MediaMetadataRetriever(); mmr.setDataSource(this, uri);
                    Bitmap frame = mmr.getFrameAtTime(0); mmr.release();
                    if (frame != null) { if (frame.getWidth() > frame.getHeight()) frame = Bitmap.createBitmap(frame, (frame.getWidth() - frame.getHeight()) / 2, 0, frame.getHeight(), frame.getHeight());
                        if (frame.getWidth() > 360) frame = Bitmap.createScaledBitmap(frame, 360, 360, true);
                        ByteArrayOutputStream tb = new ByteArrayOutputStream(); frame.compress(Bitmap.CompressFormat.JPEG, 60, tb);
                        thumb = Base64.encodeToString(tb.toByteArray(), Base64.DEFAULT); }
                } catch (Exception ignored) {}
                final String th = thumb;
                String b64 = Base64.encodeToString(bos.toByteArray(), Base64.DEFAULT);
                runOnUiThread(() -> { tvChatPhotoState.setText("Загружаем кружок…"); tvChatPhotoState.setVisibility(View.VISIBLE); });
                final String c = b64.length() > CHUNK_THRESHOLD ? "chunk:" + PikApi.uploadFile(b64) : b64;
                runOnUiThread(() -> sendCircle(c, th));
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка кружка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        });
    }

    private void sendCircle(final String circle, final String circleThumb) {
        final String rid = pendingReplyId, rtx = pendingReplyText, rnm = pendingReplyName; cancelBar();
        io.submit(() -> {
            try {
                String key = PikApi.sendMessage(chatId, "", null, null, null, null, null, null, rid, rtx, rnm, "", null, null, null, "", circle, circleThumb);
                PikApi.MsgItem local = new PikApi.MsgItem();
                local.id = key; local.senderId = PikApi.myUid; local.senderName = PikApi.myName;
                local.circle = circle; local.circleThumb = circleThumb;
                local.replyToId = rid; local.replyToText = rtx; local.replyToName = rnm;
                local.createdAt = System.currentTimeMillis(); local.mine = true;
                synchronized (messages) {
                    boolean exists = false; for (PikApi.MsgItem mm : messages) if (mm.id.equals(key)) { exists = true; break; }
                    if (!exists && key != null && !key.isEmpty()) { messages.add(local); Collections.sort(messages, (a, b) -> Long.compare(a.createdAt, b.createdAt)); if (lastKey == null || key.compareTo(lastKey) > 0) lastKey = key; }
                }
                lastUpdatedAt = System.currentTimeMillis(); postUpdate();
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        });
    }

    private void playCircle(final PikApi.MsgItem m) { PikApi.MsgItem fake = new PikApi.MsgItem(); fake.id = m.id; fake.video = m.circle; fake.videoName = "Кружок"; playVideoDialog(fake); }

    @Override protected void onResume() {
        super.onResume();
        WkNotifier.cancel(this, chatId);
        applyChatTheme();
        postUpdate();
        refreshMessages();
        handler.postDelayed(poller, POLL_MS);
    }

    @Override protected void onPause() { stopPlayback(); stopRecording(false); super.onPause(); handler.removeCallbacks(poller); }
    @Override protected void onDestroy() { stopPlayback(); stopRecording(false); handler.removeCallbacks(poller); io.shutdownNow(); super.onDestroy(); }

    private void fullReload() { fullLoaded = false; postUpdate(); refreshMessages(); }

    private void fillPollDataIfNeeded(List<PikApi.MsgItem> list) {
        for (PikApi.MsgItem m : list) {
            if (m.pollQuestion == null || m.pollQuestion.isEmpty()) continue;
            if (pollLoaded.contains(m.id)) continue;
            pollLoaded.add(m.id);
            io.submit(() -> {
                try {
                    m.pollCounts = PikApi.loadPollCounts(chatId, m.id);
                    m.myPollVote = PikApi.loadMyPollVote(chatId, m.id);
                    runOnUiThread(this::postUpdate);
                } catch (Exception ignored) {}
            });
        }
    }

    private void resolveStickersIfNeeded(List<PikApi.MsgItem> list) {
        for (PikApi.MsgItem m : list) {
            if (m.sticker != null && m.sticker.startsWith("chunk:")) {
                String key = "st_" + m.id;
                if (ImageCache.get(key) != null || pendingStickerResolves.contains(key)) continue;
                pendingStickerResolves.add(key);
                final String ref = m.sticker;
                io.submit(() -> { try { String data = PikApi.resolveMedia(ref); ImageCache.loadAsync(key, data, 200, this::postUpdate); } catch (Exception ignored) {} });
            }
            if (m.circle != null && m.circle.startsWith("chunk:")) {
                String key = "cr_" + m.id;
                if (ImageCache.get(key) != null || pendingStickerResolves.contains(key)) continue;
                pendingStickerResolves.add(key);
                final String ref = m.circle;
                io.submit(() -> {
                    try {
                        String data = PikApi.resolveMedia(ref); byte[] d = Base64.decode(data, Base64.DEFAULT);
                        File f = new File(getCacheDir(), "cir_" + m.id + ".mp4"); FileOutputStream fo = new FileOutputStream(f); fo.write(d); fo.close();
                        MediaMetadataRetriever mmr = new MediaMetadataRetriever(); mmr.setDataSource(f.getAbsolutePath());
                        Bitmap frame = mmr.getFrameAtTime(0); mmr.release(); f.delete();
                        if (frame != null) { if (frame.getWidth() > frame.getHeight()) frame = Bitmap.createBitmap(frame, (frame.getWidth() - frame.getHeight()) / 2, 0, frame.getHeight(), frame.getHeight());
                            if (frame.getWidth() > 360) frame = Bitmap.createScaledBitmap(frame, 360, 360, true);
                            ImageCache.put(key, frame); postUpdate(); }
                    } catch (Exception ignored) {}
                });
            }
        }
    }

    private void postUpdate() {
        final List<PikApi.MsgItem> snapshot;
        synchronized (messages) { snapshot = new ArrayList<>(messages); }
        runOnUiThread(() -> {
            int first = lvMessages.getFirstVisiblePosition();
            View firstChild = lvMessages.getChildAt(0);
            int top = firstChild == null ? 0 : firstChild.getTop();
            int oldCount = adapter == null ? 0 : adapter.getCount();
            boolean wasAtBottom = adapter != null && (first + lvMessages.getChildCount()) >= oldCount;
            adapter = new MsgAdapter(snapshot);
            lvMessages.setAdapter(adapter);
            int newCount = adapter.getCount();
            if (newCount == 0) return;
            boolean atBottomNow = !firstLoadDone || wasAtBottom;
            if (atBottomNow) { lvMessages.setSelection(newCount - 1); firstLoadDone = true; }
            else { if (first < newCount) lvMessages.setSelectionFromTop(first, top); else lvMessages.setSelection(newCount - 1); }
            if (atBottomNow && !snapshot.isEmpty()) {
                final long lastAt = snapshot.get(snapshot.size() - 1).createdAt;
                if (lastAt > myMarkedReadAt) {
                    myMarkedReadAt = lastAt; final String cid = chatId;
                    io.submit(() -> { try { PikApi.markMyRead(cid); } catch (Exception ignored) {} });
                }
            }
        });
    }

    private void refreshMessages() {
        io.submit(() -> {
            try {
                if (!fullLoaded) {
                    List<PikApi.MsgItem> full = PikApi.loadMessages(chatId);
                    synchronized (messages) { messages.clear(); messages.addAll(full); lastKey = messages.isEmpty() ? "" : messages.get(messages.size() - 1).id; }
                    PikApi.ChatMeta meta = PikApi.loadChatMeta(chatId);
                    lastUpdatedAt = meta.updatedAt;
                    long or = 0;
                    if (chatId.startsWith("dm_")) { String o = otherUidFrom(chatId); if (!o.isEmpty()) or = meta.readMap.getOrDefault(o, 0L); }
                    else { long min = Long.MAX_VALUE; for (String uid : meta.members) { if (uid.equals(PikApi.myUid)) continue; long r = meta.readMap.getOrDefault(uid, 0L); if (r <= 0) { min = 0; break; } if (r < min) min = r; } or = min == Long.MAX_VALUE ? 0 : min; }
                    otherReadAt = or;
                    fullLoaded = true; fillPollDataIfNeeded(messages); resolveStickersIfNeeded(messages); postUpdate(); return;
                }
                PikApi.ChatMeta meta = PikApi.loadChatMeta(chatId);
                long up = meta.updatedAt;
                long or = 0;
                if (chatId.startsWith("dm_")) { String o = otherUidFrom(chatId); if (!o.isEmpty()) or = meta.readMap.getOrDefault(o, 0L); }
                else { long min = Long.MAX_VALUE; for (String uid : meta.members) { if (uid.equals(PikApi.myUid)) continue; long r = meta.readMap.getOrDefault(uid, 0L); if (r <= 0) { min = 0; break; } if (r < min) min = r; } or = min == Long.MAX_VALUE ? 0 : min; }
                if (or != otherReadAt) { otherReadAt = or; runOnUiThread(this::postUpdate); }
                if (up == lastUpdatedAt) return;
                Set<String> remote = new HashSet<>(PikApi.loadMessageIds(chatId));
                boolean removed = false;
                synchronized (messages) { Iterator<PikApi.MsgItem> it = messages.iterator(); while (it.hasNext()) if (!remote.contains(it.next().id)) { it.remove(); removed = true; } }
                if (removed) postUpdate();
                List<PikApi.MsgItem> fresh = PikApi.loadNewMessages(chatId, lastKey);
                boolean added = false;
                synchronized (messages) {
                    for (PikApi.MsgItem m : fresh) {
                        PikApi.MsgItem match = null; for (PikApi.MsgItem old : messages) if (old.id.equals(m.id)) { match = old; break; }
                        if (match != null) { if (match.createdAt != m.createdAt) { match.createdAt = m.createdAt; added = true; } }
                        else { messages.add(m); added = true; }
                    }
                    if (!fresh.isEmpty()) { String newLast = fresh.get(fresh.size() - 1).id; if (lastKey == null || newLast.compareTo(lastKey) > 0) lastKey = newLast; }
                    if (added) Collections.sort(messages, (a, b) -> Long.compare(a.createdAt, b.createdAt));
                }
                lastUpdatedAt = up;
                if (added) { fillPollDataIfNeeded(messages); resolveStickersIfNeeded(messages); postUpdate(); }
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка загрузки: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        });
    }

    private void voteFor(PikApi.MsgItem m, int optIdx) {
        io.submit(() -> { try {
            PikApi.votePoll(chatId, m.id, optIdx);
            pollLoaded.remove(m.id);
            m.pollCounts = PikApi.loadPollCounts(chatId, m.id);
            m.myPollVote = PikApi.loadMyPollVote(chatId, m.id);
            postUpdate();
        } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка голосования: " + e.getMessage(), Toast.LENGTH_SHORT).show()); } });
    }

    private void confirmDelete(PikApi.MsgItem m) {
        new AlertDialog.Builder(this).setTitle("Удалить сообщение?").setMessage("Это сообщение будет удалено для всех участников.")
                .setPositiveButton("Удалить", (d, w) -> io.submit(() -> {
                    try {
                        PikApi.deleteMessage(chatId, m.id); PikApi.deleteFile(m.audio); PikApi.deleteFile(m.video); PikApi.deleteFile(m.circle); PikApi.deleteFile(m.sticker);
                        synchronized (messages) { Iterator<PikApi.MsgItem> it = messages.iterator(); while (it.hasNext()) if (it.next().id.equals(m.id)) it.remove(); }
                        postUpdate();
                    } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
                })).setNegativeButton("Отмена", null).show();
    }

    private void sendOut(String text, List<String> imgs, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions, String replyId, String replyText, String replyName, String thumb, String video, String videoName, String videoThumb, String sticker) {
        io.submit(() -> {
            try {
                String key = PikApi.sendMessage(chatId, text, imgs, voice, audio, audioName, pollQuestion, pollOptions, replyId, replyText, replyName, thumb, video, videoName, videoThumb, sticker, "", "");
                PikApi.MsgItem local = new PikApi.MsgItem();
                local.id = key; local.senderId = PikApi.myUid; local.senderName = PikApi.myName;
                local.text = text == null ? "" : text;
                if (imgs != null) local.images = new ArrayList<>(imgs);
                local.image = local.images.isEmpty() ? "" : local.images.get(0);
                local.thumb = thumb == null ? "" : thumb; local.voice = voice == null ? "" : voice;
                local.audio = audio == null ? "" : audio; local.audioName = audioName == null ? "" : audioName;
                local.video = video == null ? "" : video; local.videoName = videoName == null ? "" : videoName;
                local.videoThumb = videoThumb == null ? "" : videoThumb; local.sticker = sticker == null ? "" : sticker;
                local.pollQuestion = pollQuestion == null ? "" : pollQuestion;
                if (pollOptions != null) local.pollOptions = new ArrayList<>(pollOptions);
                local.replyToId = replyId == null ? "" : replyId; local.replyToText = replyText == null ? "" : replyText;
                local.replyToName = replyName == null ? "" : replyName; local.createdAt = System.currentTimeMillis(); local.mine = true;
                synchronized (messages) {
                    boolean exists = false; for (PikApi.MsgItem mm : messages) if (mm.id.equals(key)) { exists = true; break; }
                    if (!exists && key != null && !key.isEmpty()) { messages.add(local); Collections.sort(messages, (a, b) -> Long.compare(a.createdAt, b.createdAt)); if (lastKey == null || key.compareTo(lastKey) > 0) lastKey = key; }
                }
                if (local.pollQuestion != null && !local.pollQuestion.isEmpty()) fillPollDataIfNeeded(messages);
                lastUpdatedAt = System.currentTimeMillis(); postUpdate();
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        });
    }

    private void sendOut(String text, List<String> imgs, String voice, String audio,
                     String audioName, String pollQuestion, List<String> pollOptions,
                     String replyId, String replyText, String replyName,
                     String thumb, String video, String videoName, String videoThumb) {
    sendOut(text, imgs, voice, audio, audioName, pollQuestion, pollOptions,
            replyId, replyText, replyName, thumb, video, videoName, videoThumb, "");
   }

    private void send() {
        String text = etMessage.getText().toString().trim();
        if ("edit".equals(barMode)) {
            if (pendingEditId.isEmpty()) { cancelBar(); return; }
            if (text.isEmpty()) { Toast.makeText(this, "Пусто — нечего сохранять", Toast.LENGTH_SHORT).show(); return; }
            final String id = pendingEditId; cancelBar(); etMessage.setText(""); editOut(id, text); return;
        }
        if (text.isEmpty() && pendingImages.isEmpty() && pendingAudio == null && pendingVideo == null) return;
        final List<String> imgs = new ArrayList<>(pendingImages);
        final String au = pendingAudio, auName = pendingAudioName;
        final String vd = pendingVideo, vdName = pendingVideoName, vdThumb = pendingVideoThumb;
        final String rid = pendingReplyId, rtx = pendingReplyText, rnm = pendingReplyName, th = pendingThumb;
        etMessage.setText(""); pendingImages.clear(); pendingAudio = null; pendingAudioName = ""; pendingThumb = "";
        pendingVideo = null; pendingVideoName = ""; pendingVideoThumb = ""; cancelBar(); updateAttachmentHint();
        sendOut(text, imgs, null, au, auName, null, null, rid, rtx, rnm, th, vd, vdName, vdThumb, "");
    }

    private void editOut(final String msgId, final String newText) {
        io.submit(() -> {
            try {
                PikApi.editMessage(chatId, msgId, newText);
                synchronized (messages) { for (PikApi.MsgItem mm : messages) if (mm.id.equals(msgId)) { mm.text = newText; mm.edited = true; break; } }
                postUpdate();
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка правки: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        });
    }

    private void showFullImage(String b64) {
        if (b64 == null || b64.isEmpty()) return;
        String key = "full_" + b64.hashCode();
        Bitmap cached = ImageCache.get(key);
        if (cached != null) { showImageDialog(cached); return; }
        int maxDim = Math.max(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels);
        ImageCache.loadAsync(key, b64, maxDim, () -> { Bitmap b = ImageCache.get(key); if (b != null) showImageDialog(b); });
    }

    private void showImageDialog(Bitmap bmp) {
        ImageView iv = new ImageView(this); iv.setImageBitmap(bmp); iv.setAdjustViewBounds(true);
        new AlertDialog.Builder(this).setView(iv).setPositiveButton("Закрыть", null).show();
    }

    private void playVideoDialog(final PikApi.MsgItem m) {
        if (m.video == null || m.video.isEmpty()) return;
        Toast.makeText(this, "Готовим видео…", Toast.LENGTH_SHORT).show();
        io.submit(() -> {
            try {
                String data = PikApi.resolveMedia(m.video); byte[] d = Base64.decode(data, Base64.DEFAULT);
                final File f = new File(getCacheDir(), "vid_" + m.id + ".mp4");
                FileOutputStream fo = new FileOutputStream(f); fo.write(d); fo.close();
                runOnUiThread(() -> {
                    VideoView vv = new VideoView(ChatActivity.this);
                    vv.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 700));
                    vv.setVideoPath(f.getAbsolutePath()); vv.setMediaController(new android.widget.MediaController(ChatActivity.this));
                    new AlertDialog.Builder(ChatActivity.this).setTitle(m.videoName == null || m.videoName.isEmpty() ? "Видео" : m.videoName)
                            .setView(vv).setPositiveButton("Закрыть", (d2, w2) -> { vv.stopPlayback(); f.delete(); }).show();
                    vv.start();
                });
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(ChatActivity.this, "Ошибка видео: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        });
    }

    // ===================== АДАПТЕР С VIEWHOLDER =====================
    private class MsgAdapter extends ArrayAdapter<PikApi.MsgItem> {
        MsgAdapter(List<PikApi.MsgItem> items) { super(ChatActivity.this, 0, items); }

        private class VH {
            LinearLayout outer, row, bubble;
            TextView tvSender, tvQuote, tvText, tvWait, tvPollQ;
            ImageView ivMedia, ivAvatar;
            Button btnVoice, btnAudio;
        }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            VH h;
            if (convertView == null) {
                h = new VH();
                h.outer = new LinearLayout(ChatActivity.this); h.outer.setOrientation(LinearLayout.VERTICAL);
                h.outer.setPadding(16, 4, 16, 4); h.outer.setBackgroundColor(0x00000000);
                h.row = new LinearLayout(ChatActivity.this); h.row.setOrientation(LinearLayout.HORIZONTAL); h.row.setGravity(Gravity.TOP);
                h.bubble = new LinearLayout(ChatActivity.this); h.bubble.setOrientation(LinearLayout.VERTICAL); h.bubble.setPadding(20, 12, 20, 12);
                h.tvSender = new TextView(ChatActivity.this); h.tvSender.setTextSize(12); h.bubble.addView(h.tvSender);
                h.tvQuote = new TextView(ChatActivity.this); h.tvQuote.setTextSize(12); h.tvQuote.setMaxLines(2); h.tvQuote.setPadding(10, 6, 10, 6);
                h.tvQuote.setBackgroundColor(0x33D9E7F7); h.tvQuote.setVisibility(View.GONE); h.bubble.addView(h.tvQuote);
                h.ivMedia = new ImageView(ChatActivity.this); h.ivMedia.setVisibility(View.GONE); h.bubble.addView(h.ivMedia);
                h.tvWait = new TextView(ChatActivity.this); h.tvWait.setTextColor(0xFF888888); h.tvWait.setTextSize(13); h.tvWait.setVisibility(View.GONE); h.bubble.addView(h.tvWait);
                h.btnVoice = new Button(ChatActivity.this); h.btnVoice.setTextSize(16); h.btnVoice.setVisibility(View.GONE); h.bubble.addView(h.btnVoice);
                h.btnAudio = new Button(ChatActivity.this); h.btnAudio.setTextSize(14); h.btnAudio.setVisibility(View.GONE); h.bubble.addView(h.btnAudio);
                h.tvPollQ = new TextView(ChatActivity.this); h.tvPollQ.setTextColor(WkTheme.text()); h.tvPollQ.setTextSize(15); h.tvPollQ.setVisibility(View.GONE); h.bubble.addView(h.tvPollQ);
                h.tvText = new TextView(ChatActivity.this); h.tvText.setVisibility(View.GONE); h.bubble.addView(h.tvText);
                h.ivAvatar = new ImageView(ChatActivity.this); h.ivAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
                h.ivAvatar.setLayoutParams(new LinearLayout.LayoutParams(64, 64)); h.ivAvatar.setVisibility(View.GONE);
                h.row.addView(h.ivAvatar); h.row.addView(h.bubble);
                h.outer.addView(h.row);
                convertView = h.outer; convertView.setTag(h);
            } else h = (VH) convertView.getTag();

            final PikApi.MsgItem m = getItem(position);
            h.bubble.setBackgroundColor(m.mine ? (WkTheme.isDark() ? 0xFF3A506B : 0xFFD9E7F7) : WkTheme.card());
            String who = m.mine ? "Вы" : (m.senderName == null || m.senderName.isEmpty() ? "Собеседник" : m.senderName);
            String ticks = m.mine ? (m.createdAt <= otherReadAt + 3000 ? "  ✓✓" : "  ✓") : "";
            h.tvSender.setText(who + "  ·  " + PikApi.formatStamp(m.createdAt) + ticks);
            h.tvSender.setTextColor(WkTheme.link());

            boolean hasQuote = m.replyToId != null && !m.replyToId.isEmpty();
            if (hasQuote) { h.tvQuote.setVisibility(View.VISIBLE);
                String nm = (m.replyToName == null || m.replyToName.isEmpty()) ? "" : m.replyToName + ": ";
                h.tvQuote.setText("↩ " + nm + (m.replyToText == null ? "" : m.replyToText));
            } else h.tvQuote.setVisibility(View.GONE);

            String mediaKey = null, mediaB64 = null; int mediaSize = 0;
            if (m.sticker != null && !m.sticker.isEmpty()) { mediaKey = "st_" + m.id; mediaB64 = m.sticker; mediaSize = 200; }
            else if (m.circle != null && !m.circle.isEmpty()) { mediaKey = m.id + "_c"; mediaB64 = m.circleThumb != null && !m.circleThumb.isEmpty() ? m.circleThumb : m.circle; mediaSize = 360; }
            else if (m.video != null && !m.video.isEmpty()) { mediaKey = m.id + "_v"; mediaB64 = m.videoThumb != null && !m.videoThumb.isEmpty() ? m.videoThumb : m.video; mediaSize = 360; }
            else if (m.images != null && !m.images.isEmpty()) { mediaKey = m.id + "_0"; mediaB64 = m.thumb != null && !m.thumb.isEmpty() ? m.thumb : m.images.get(0); mediaSize = 720; }
            else if (m.image != null && !m.image.isEmpty()) { mediaKey = m.id + "_0"; mediaB64 = m.thumb != null && !m.thumb.isEmpty() ? m.thumb : m.image; mediaSize = 720; }

            if (mediaKey != null) {
                Bitmap cached = ImageCache.get(mediaKey);
                if (cached != null) { h.ivMedia.setVisibility(View.VISIBLE); h.ivMedia.setImageBitmap(cached); h.tvWait.setVisibility(View.GONE); }
                else {
                    h.ivMedia.setVisibility(View.GONE);
                    if (mediaB64 != null && !mediaB64.isEmpty()) {
                        h.tvWait.setVisibility(View.VISIBLE); h.tvWait.setText("Загрузка…");
                        final String key = mediaKey; final int sz = mediaSize;
                        ImageCache.loadAsync(key, mediaB64, sz, () -> notifyDataSetChanged());
                    } else { h.tvWait.setVisibility(View.VISIBLE); h.tvWait.setText("Загрузка…"); }
                }
            } else { h.ivMedia.setVisibility(View.GONE); h.tvWait.setVisibility(View.GONE); }

            boolean hasVoice = m.voice != null && !m.voice.isEmpty();
            if (hasVoice) {
                h.btnVoice.setVisibility(View.VISIBLE);
                h.btnVoice.setText(m.id.equals(playingId) ? "■" : "▶");
                h.btnVoice.setBackgroundColor(WkTheme.hover());
                h.btnVoice.setTextColor(WkTheme.text());
                final String pid = m.id, vb64 = m.voice;
                h.btnVoice.setOnClickListener(v -> {
                    if (pid.equals(playingId)) { stopPlayback(); notifyDataSetChanged(); }
                    else { playMedia(pid, vb64, "voice.aac"); notifyDataSetChanged(); }
                });
            } else h.btnVoice.setVisibility(View.GONE);

            boolean hasAudio = m.audio != null && !m.audio.isEmpty();
            if (hasAudio) {
                String label = (m.audioName == null || m.audioName.isEmpty()) ? "Аудио" : m.audioName;
                h.btnAudio.setVisibility(View.VISIBLE);
                h.btnAudio.setText((m.id.equals(playingId) ? "■ " : "▶ ") + label);
                h.btnAudio.setBackgroundColor(WkTheme.hover());
                h.btnAudio.setTextColor(WkTheme.text());
                final String pid = m.id, ab64 = m.audio, nm = label;
                h.btnAudio.setOnClickListener(v -> {
                    if (pid.equals(playingId)) { stopPlayback(); notifyDataSetChanged(); }
                    else { playMedia(pid, ab64, nm); notifyDataSetChanged(); }
                });
            } else h.btnAudio.setVisibility(View.GONE);

            for (int i = h.bubble.getChildCount() - 1; i >= 0; i--) {
                View ch = h.bubble.getChildAt(i);
                if ("poll".equals(ch.getTag())) h.bubble.removeView(ch);
            }
            boolean hasPoll = m.pollQuestion != null && !m.pollQuestion.isEmpty() && m.pollOptions != null && !m.pollOptions.isEmpty();
            h.tvPollQ.setVisibility(hasPoll ? View.VISIBLE : View.GONE);
            if (hasPoll) {
                h.tvPollQ.setText("📊 " + m.pollQuestion);
                int idxQ = h.bubble.indexOfChild(h.tvPollQ);
                for (int i = 0; i < m.pollOptions.size(); i++) {
                    final int idx = i;
                    int cnt = 0;
                    if (m.pollCounts != null && m.pollCounts.containsKey(idx)) cnt = m.pollCounts.get(idx);
                    Button ob = new Button(ChatActivity.this);
                    boolean mineVote = m.myPollVote == idx;
                    ob.setText(m.pollOptions.get(i) + " · " + cnt + (mineVote ? " ✓" : ""));
                    ob.setTextSize(14);
                    ob.setBackgroundColor(WkTheme.isDark() ? WkTheme.hover() : 0xFFEDEDED);
                    ob.setTextColor(WkTheme.text());
                    ob.setTag("poll");
                    ob.setOnClickListener(v -> voteFor(m, idx));
                    h.bubble.addView(ob, idxQ + 1 + i);
                }
            }

            boolean hasText = m.text != null && !m.text.isEmpty();
            if (hasText) { h.tvText.setVisibility(View.VISIBLE); h.tvText.setText(m.text + (m.edited ? "  (изменено)" : ""));
                h.tvText.setTextColor(WkTheme.text()); h.tvText.setTextSize(WkTheme.msgFontSp());
                Linkify.addLinks(h.tvText, Linkify.WEB_URLS); h.tvText.setMovementMethod(LinkMovementMethod.getInstance()); h.tvText.setLinkTextColor(WkTheme.link());
            } else h.tvText.setVisibility(View.GONE);

            if (m.mine) { h.row.setGravity(Gravity.RIGHT); h.ivAvatar.setVisibility(View.GONE); }
            else { h.row.setGravity(Gravity.LEFT);
                if (m.avatar != null && !m.avatar.isEmpty()) { h.ivAvatar.setVisibility(View.VISIBLE); Bitmap av = ImageCache.get(m.id + "_av"); if (av != null) h.ivAvatar.setImageBitmap(av); else { h.ivAvatar.setImageDrawable(null); ImageCache.loadAsync(m.id + "_av", m.avatar, 128, () -> notifyDataSetChanged()); } }
                else h.ivAvatar.setVisibility(View.GONE);
            }
            h.bubble.setOnLongClickListener(v -> { showMsgMenu(m); return true; });
            return convertView;
        }
    }
}
