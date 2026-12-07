package com.wrisknuk.wkontakte;

import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import java.util.List;

public class ChatActivity extends AppCompatActivity {
    private static final int REQ_CHAT_PHOTO = 201;
    private String chatId;
    private ListView lvMessages;
    private EditText etMessage;
    private TextView tvChatPhotoState;
    private MsgAdapter adapter;
    private boolean firstLoadDone = false;
    private String pendingChatImage = null;
    private final Handler handler = new Handler();
    private final Runnable poller = new Runnable() {
        @Override public void run() { refreshMessages(); handler.postDelayed(this, 4000); }
    };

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

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnReloadChat).setOnClickListener(v -> refreshMessages());
        findViewById(R.id.btnSend).setOnClickListener(v -> send());
        findViewById(R.id.btnAttachChat).setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("image/*");
            startActivityForResult(Intent.createChooser(intent, "Выберите фото"), REQ_CHAT_PHOTO);
        });
    }

    private static String shortId(String id) {
        if (id == null) return "?";
        return id.length() > 18 ? id.substring(0, 18) + "…" : id;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_CHAT_PHOTO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            new Thread(() -> {
                try {
                    pendingChatImage = PikApi.compressUriToBase64(this, uri, 900);
                    runOnUiThread(() -> { tvChatPhotoState.setText("Фото готово к отправке"); tvChatPhotoState.setVisibility(View.VISIBLE); });
                } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка фото: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
            }).start();
        }
    }

    @Override protected void onResume() { super.onResume(); refreshMessages(); handler.postDelayed(poller, 4000); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(poller); }

    private void refreshMessages() {
        new Thread(() -> {
            try {
                List<PikApi.MsgItem> list = PikApi.loadMessages(chatId);
                runOnUiThread(() -> {
                    // запоминаем, где пользователь, ДО подмены адаптера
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
                        // первое открытие или пользователь был на последнем сообщении — прыгаем вниз к свежему
                        lvMessages.setSelection(newCount - 1);
                        firstLoadDone = true;
                    } else {
                        // пользователь читает историю — держим его на месте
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
        String text = etMessage.getText().toString().trim(), img = pendingChatImage;
        if (text.isEmpty() && img == null) return;
        etMessage.setText(""); pendingChatImage = null; tvChatPhotoState.setVisibility(View.GONE);
        new Thread(() -> {
            try { PikApi.sendMessage(chatId, text, img); refreshMessages(); }
            catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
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

            if (m.image != null && !m.image.isEmpty()) {
                Bitmap bmp = PikApi.decodeBase64Image(m.image);
                if (bmp != null) {
                    ImageView iv = new ImageView(ChatActivity.this);
                    iv.setImageBitmap(bmp); iv.setAdjustViewBounds(true); iv.setMaxHeight(500);
                    bubble.addView(iv);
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
