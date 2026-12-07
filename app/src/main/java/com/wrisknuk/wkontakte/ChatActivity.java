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
import android.os.Handler;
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
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ChatActivity extends AppCompatActivity {
    private static final int REQ_CHAT_PHOTO = 201;
    private static final int REQ_MIC = 301;
    private static final int REQ_AUDIO = 401;
    private static final int MAX_PHOTOS = 6;
    private static final long MAX_AUDIO_BYTES = 6L * 1024 * 1024; // 6 МБ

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
    private final Map<String, Bitmap> bmpCache = new HashMap<>();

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

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnReloadChat).setOnClickListener(v -> fullReload());
        findViewById(R.id.btnSend).setOnClickListener(v -> send());
        findViewById(R.id.btnReplyCancel).setOnClickListener(v -> cancelBar());

        btnAttach.setOnClickListener(v -> {
            if (recording) {
                // повторный тап по скрепке во время записи — отправить голосовое
                stopRecording(true);
                return;
            }
            showAttachMenu();
        });
    }

    private void showAttachMenu() {
        new AlertDialog.Builder(this)
                .setTitle("Прикрепить")
                .setItems(new CharSequence[]{
                        "Фото (до " + MAX_PHOTOS + ")",
                        "Аудио (до 6 МБ)",
                        "Голосовое сообщение",
                        "Опрос"
                }, (d, which) -> {
                    if (which == 0) {
                        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                        intent.setType("image/*");
                        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                        startActivityForResult(Intent.createChooser(intent, "Выберите фото (до 6)"), REQ_CHAT_PHOTO);
                    } else if (which == 1) {
                        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                        intent.setType("audio/*");
                        startActivityForResult(Intent.createChooser(intent, "Выберите аудио (до 6 МБ)"), REQ_AUDIO);
                    } else if (which == 2) {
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
                    sendOut("", null, null, null, null, q, opts, "", "", "", "");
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
        if (m.pollQuestion != null && !m.pollQuestion.isEmpty()) return "📊 " + m.pollQuestion;
        if (m.voice != null && !m.voice.isEmpty()) return "Голосовое сообщение";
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
        items.add("Ответить");
        if (m.mine) items.add("Изменить");
        if (m.mine) items.add("Удалить");
        new AlertDialog.Builder(this)
                .setTitle("Сообщение")
                .setItems(items.toArray(new CharSequence[0]), (d, which) -> {
                    String what = items.get(which);
                    if ("Ответить".equals(what)) setReply(m);
                    else if ("Изменить".equals(what)) startEdit(m);
                    else confirmDelete(m);
                })
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_MIC && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startRecording();
        }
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
                String b64 = Base64.getEncoder().encodeToString(buf);
                sendOut("", null, b64, null, null, null, null, rid, rtx, rnm, "");
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка отправки: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void playMedia(String msgId, String b64, String name) {
        try {
            stopPlayback();
            byte[] d = Base64.getDecoder().decode(b64);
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
            player = mp;
            playingId = msgId;
            // prepareAsync вместо prepare — UI не замирает на больших файлах
            mp.setDataSource(f.getAbsolutePath());
            mp.setOnPreparedListener(p -> p.start());
            mp.setOnCompletionListener(p -> {
                playingId = "";
                p.release();
                if (player == p) player = null;
            });
            mp.prepareAsync();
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

    private void updateAttachmentHint() {
        StringBuilder sb = new StringBuilder();
        if (!pendingImages.isEmpty()) sb.append("Фото готово: ").append(pendingImages.size()).append(". ");
        if (pendingAudio != null) sb.append("Аудио: ").append(pendingAudioName.isEmpty() ? "файл" : pendingAudioName).append(". ");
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
        }
    }

    private void handleAudioPick(Uri uri) {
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
                pendingAudio = Base64.getEncoder().encodeToString(bos.toByteArray());
                pendingAudioName = displayName(uri);
                runOnUiThread(() -> updateAttachmentHint());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка аудио: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    @Override protected void onResume() { super.onResume(); refreshMessages(); handler.postDelayed(poller, 4000); }
    @Override protected void onPause() { stopPlayback(); stopRecording(false); super.onPause(); handler.removeCallbacks(poller); }
    @Override protected void onDestroy() { stopPlayback(); stopRecording(false); super.onDestroy(); }

    // Полный перезагруз — по кнопке ⟳
    private void fullReload() {
        fullLoaded = false;
        refreshMessages();
    }

    // подгрузка голосов опроса (фоновый поток, дёшево — килобайты)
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

            if (!firstLoadDone || wasAtBottom) {
                lvMessages.setSelection(newCount - 1);
                firstLoadDone = true;
            } else {
                if (first < newCount) lvMessages.setSelectionFromTop(first, top);
                else lvMessages.setSelection(newCount - 1);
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
                    fullLoaded = true;
                    fillPollDataIfNeeded(messages);
                    postUpdate();
                    return;
                }
                // дёшево: только метка времени чата
                long up = PikApi.chatUpdatedAt(chatId);
                if (up == lastUpdatedAt) return; // ничего не изменилось — ни одного тяжёлого запроса
                // удалённые сообщения вычисляем по списку ключей (это килобайты, не мегабайты)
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
                        boolean exists = false;
                        for (PikApi.MsgItem old : messages) if (old.id.equals(m.id)) { exists = true; break; }
                        if (!exists) { messages.add(m); added = true; }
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

    // единая отправка: текст/фото/голос/аудио/опрос/ответ — с мгновенным локальным появлением
    private void sendOut(String text, List<String> imgs, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions) {
        sendOut(text, imgs, voice, audio, audioName, pollQuestion, pollOptions, "", "", "", "");
    }

    private void sendOut(String text, List<String> imgs, String voice, String audio, String audioName, String pollQuestion, List<String> pollOptions, String replyId, String replyText, String replyName, String thumb) {
        new Thread(() -> {
            try {
                String key = PikApi.sendMessage(chatId, text, imgs, voice, audio, audioName, pollQuestion, pollOptions, replyId, replyText, replyName, thumb);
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
        if (text.isEmpty() && pendingImages.isEmpty() && pendingAudio == null) return;
        final List<String> imgs = new ArrayList<>(pendingImages);
        final String au = pendingAudio, auName = pendingAudioName;
        final String rid = pendingReplyId, rtx = pendingReplyText, rnm = pendingReplyName;
        final String th = pendingThumb;
        etMessage.setText("");
        pendingImages.clear();
        pendingAudio = null;
        pendingAudioName = "";
        pendingThumb = "";
        cancelBar();
        updateAttachmentHint();
        sendOut(text, imgs, null, au, auName, null, null, rid, rtx, rnm, th);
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
        Bitmap bmp = PikApi.decodeBase64Image(b64);
        if (bmp == null) return;
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(bmp);
        iv.setAdjustViewBounds(true);
        new AlertDialog.Builder(this).setView(iv).setPositiveButton("Закрыть", null).show();
    }

    private class MsgAdapter extends ArrayAdapter<PikApi.MsgItem> {
        MsgAdapter(List<PikApi.MsgItem> items) { super(ChatActivity.this, 0, items); }
        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            PikApi.MsgItem m = getItem(position);
            LinearLayout outer = new LinearLayout(ChatActivity.this);
            outer.setOrientation(LinearLayout.VERTICAL);
            outer.setPadding(16, 4, 16, 4);
            outer.setBackgroundColor(0xFFF5F5F5);

            LinearLayout row = new LinearLayout(ChatActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.TOP);

            LinearLayout bubble = new LinearLayout(ChatActivity.this);
            bubble.setOrientation(LinearLayout.VERTICAL);
            bubble.setPadding(20, 12, 20, 12);
            bubble.setBackgroundColor(m.mine ? 0xFFD9E7F7 : 0xFFFFFFFF);

            TextView tvSender = new TextView(ChatActivity.this);
            String who = m.mine ? "Вы" : (m.senderName == null || m.senderName.isEmpty() ? "Собеседник" : m.senderName);
            tvSender.setText(who + "  ·  " + PikApi.formatStamp(m.createdAt));
            tvSender.setTextColor(0xFF5181B8); tvSender.setTextSize(12);
            bubble.addView(tvSender);

            // цитата ответа
            if (m.replyToId != null && !m.replyToId.isEmpty()) {
                TextView tvQuote = new TextView(ChatActivity.this);
                String nm = (m.replyToName == null || m.replyToName.isEmpty()) ? "" : m.replyToName + ": ";
                tvQuote.setText("↩ " + nm + (m.replyToText == null ? "" : m.replyToText));
                tvQuote.setTextColor(0xFF6B8CB8);
                tvQuote.setTextSize(12);
                tvQuote.setMaxLines(2);
                tvQuote.setBackgroundColor(0x33D9E7F7);
                tvQuote.setPadding(10, 6, 10, 6);
                bubble.addView(tvQuote);
            }

            if (m.voice != null && !m.voice.isEmpty()) {
                Button btnVoice = new Button(ChatActivity.this);
                btnVoice.setText(m.id.equals(playingId) ? "■" : "▶");
                btnVoice.setTextSize(16);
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
                tvQ.setTextColor(0xFF000000); tvQ.setTextSize(15);
                bubble.addView(tvQ);
                for (int i = 0; i < m.pollOptions.size(); i++) {
                    final int idx = i;
                    int cnt = 0;
                    if (m.pollCounts != null && m.pollCounts.containsKey(idx)) cnt = m.pollCounts.get(idx);
                    Button ob = new Button(ChatActivity.this);
                    ob.setText(m.pollOptions.get(i) + " · " + cnt + (m.myPollVote == idx ? " ✓" : ""));
                    ob.setTextSize(14);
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
                        t = PikApi.decodeBase64Image(m.thumb);
                        if (t != null) { if (bmpCache.size() > 300) bmpCache.clear(); bmpCache.put(m.id + "_t", t); }
                    }
                }
                if (t == null) {
                    String ck = m.id + "_0";
                    t = bmpCache.get(ck);
                    if (t == null && !m.image.isEmpty()) {
                        t = PikApi.decodeBase64Image(m.image);
                        if (t != null) { if (bmpCache.size() > 300) bmpCache.clear(); bmpCache.put(ck, t); }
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
                        bmp = PikApi.decodeBase64Image(m.images.get(i));
                        if (bmp != null) { if (bmpCache.size() > 300) bmpCache.clear(); bmpCache.put(ck, bmp); }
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
                tvText.setTextColor(0xFF000000); tvText.setTextSize(15);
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
                Bitmap av = PikApi.decodeBase64Image(m.avatar);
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
