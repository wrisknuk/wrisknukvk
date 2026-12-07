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
import java.util.List;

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
    private Button btnMic;
    private MsgAdapter adapter;
    private boolean firstLoadDone = false;
    private final List<String> pendingImages = new ArrayList<>();
    private String pendingAudio = null;
    private String pendingAudioName = "";
    private final Handler handler = new Handler();
    private final Runnable poller = new Runnable() {
        @Override public void run() { refreshMessages(); handler.postDelayed(this, 4000); }
    };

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
        btnMic = findViewById(R.id.btnMic);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnReloadChat).setOnClickListener(v -> refreshMessages());
        findViewById(R.id.btnSend).setOnClickListener(v -> send());
        findViewById(R.id.btnAttachChat).setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("image/*");
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            startActivityForResult(Intent.createChooser(intent, "Выберите фото (до 6)"), REQ_CHAT_PHOTO);
        });
        findViewById(R.id.btnAudio).setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("audio/*");
            startActivityForResult(Intent.createChooser(intent, "Выберите аудио (до 6 МБ)"), REQ_AUDIO);
        });
        btnMic.setOnClickListener(v -> {
            if (!recording) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED) {
                    startRecording();
                } else {
                    ActivityCompat.requestPermissions(this,
                            new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                }
            } else {
                stopRecording(true);
            }
        });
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
            btnMic.setText("■");
            tvChatPhotoState.setText("Идёт запись… тапни ещё раз, чтобы отправить");
            tvChatPhotoState.setVisibility(View.VISIBLE);
        } catch (Exception e) {
            recording = false;
            btnMic.setText("🎙");
            Toast.makeText(this, "Микрофон недоступен: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void stopRecording(boolean sendIt) {
        if (!recording || recorder == null) return;
        try { recorder.stop(); } catch (Exception e) { voicePath = null; }
        try { recorder.release(); } catch (Exception e) {}
        recorder = null;
        recording = false;
        btnMic.setText("🎙");
        tvChatPhotoState.setVisibility(View.GONE);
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
                String b64 = Base64.getEncoder().encodeToString(buf);
                PikApi.sendMessage(chatId, "", (List<String>) null, b64, null, null);
                refreshMessages();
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
                    String b64 = PikApi.compressUriToBase64(this, u, 900);
                    if (!b64.isEmpty()) pendingImages.add(b64);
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

    private void refreshMessages() {
        new Thread(() -> {
            try {
                List<PikApi.MsgItem> list = PikApi.loadMessages(chatId);
                runOnUiThread(() -> {
                    int first = lvMessages.getFirstVisiblePosition();
                    View firstChild = lvMessages.getChildAt(0);
                    int top = (firstChild == null) ? 0 : firstChild.getTop();
                    int oldCount = (adapter == null) ? 0 : adapter.getCount();
                    boolean wasAtBottom = adapter != null && (first + lvMessages.getChildCount()) >= oldCount;

                    adapter = new MsgAdapter(list);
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
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка загрузки: " + e.getMessage(), Toast.LENGTH_SHORT).show());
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
                            runOnUiThread(() -> refreshMessages());
                        } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
                    }).start();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void send() {
        String text = etMessage.getText().toString().trim();
        if (text.isEmpty() && pendingImages.isEmpty() && pendingAudio == null) return;
        final List<String> imgs = new ArrayList<>(pendingImages);
        final String au = pendingAudio, auName = pendingAudioName;
        etMessage.setText("");
        pendingImages.clear();
        pendingAudio = null;
        pendingAudioName = "";
        updateAttachmentHint();
        new Thread(() -> {
            try {
                PikApi.sendMessage(chatId, text, imgs, null, au, auName);
                refreshMessages();
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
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
            outer.setBackgroundColor(0xFFF5F5F5);

            LinearLayout row = new LinearLayout(ChatActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.TOP);

            LinearLayout bubble = new LinearLayout(ChatActivity.this);
            bubble.setOrientation(LinearLayout.VERTICAL);
            bubble.setPadding(20, 12, 20, 12);
            bubble.setBackgroundColor(m.mine ? 0xFFD9E7F7 : 0xFFFFFFFF);

            TextView tvSender = new TextView(ChatActivity.this);
            tvSender.setText(m.mine ? "Вы" : (m.senderName == null || m.senderName.isEmpty() ? "Собеседник" : m.senderName));
            tvSender.setTextColor(0xFF5181B8); tvSender.setTextSize(12);
            bubble.addView(tvSender);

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

            if (m.images != null) {
                for (String b64 : m.images) {
                    Bitmap bmp = PikApi.decodeBase64Image(b64);
                    if (bmp != null) {
                        ImageView iv = new ImageView(ChatActivity.this);
                        iv.setImageBitmap(bmp);
                        iv.setAdjustViewBounds(true);
                        iv.setMaxHeight(500);
                        iv.setPadding(0, 4, 0, 4);
                        bubble.addView(iv);
                    }
                }
            }
            if (m.text != null && !m.text.isEmpty()) {
                TextView tvText = new TextView(ChatActivity.this);
                tvText.setText(m.text); tvText.setTextColor(0xFF000000); tvText.setTextSize(15);
                bubble.addView(tvText);
            }

            if (m.mine) {
                row.setGravity(Gravity.RIGHT);
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                bp.setMargins(120, 0, 0, 0);
                row.addView(bubble, bp);
                bubble.setOnLongClickListener(v -> { confirmDelete(m); return true; });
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
            }

            outer.addView(row);
            return outer;
        }
    }
}
