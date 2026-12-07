package com.wrisknuk.wkontakte;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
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
((TextView) findViewById(R.id.tvChatTitle)).setText(getIntent().getStringExtra("chatTitle"));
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
try { List<PikApi.MsgItem> list = PikApi.loadMessages(chatId); runOnUiThread(() -> lvMessages.setAdapter(new MsgAdapter(list))); }
catch (Exception ignored) {}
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
LinearLayout row = new LinearLayout(ChatActivity.this);
row.setOrientation(LinearLayout.VERTICAL);
row.setPadding(16, 10, 16, 10);
row.setBackgroundColor(m.mine ? 0xFFD9E7F7 : 0xFFFFFFFF);
if (m.mine) row.setOnLongClickListener(v -> { confirmDelete(m); return true; });
TextView tvSender = new TextView(ChatActivity.this);
tvSender.setText(m.mine ? "Вы" : "Собеседник"); tvSender.setTextColor(0xFF5181B8); tvSender.setTextSize(12);
row.addView(tvSender);
if (m.image != null && !m.image.isEmpty()) {
Bitmap bmp = PikApi.decodeBase64Image(m.image);
if (bmp != null) {
ImageView iv = new ImageView(ChatActivity.this);
iv.setImageBitmap(bmp); iv.setAdjustViewBounds(true); iv.setMaxHeight(500);
row.addView(iv);
}
}
if (m.text != null && !m.text.isEmpty()) {
TextView tvText = new TextView(ChatActivity.this);
tvText.setText(m.text); tvText.setTextColor(0xFF000000); tvText.setTextSize(15);
row.addView(tvText);
}
return row;
}
}
}
