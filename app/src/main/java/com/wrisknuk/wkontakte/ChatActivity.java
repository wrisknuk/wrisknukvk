package com.wrisknuk.wkontakte;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;

public class ChatActivity extends AppCompatActivity {
    private TextView tvChatTitle;
    private Button btnBack, btnSend;
    private ListView lvMessages;
    private EditText etMessage;
    private String chatId;
    private final List<String> formattedMessages = new ArrayList<>();
    private ArrayAdapter<String> adapter;
    private final Handler handler = new Handler();
    private boolean isRunning = false;
    private final Runnable pollRunnable = new Runnable() {
        @Override public void run() {
            if (!isRunning) return;
            loadMessages(false);
            handler.postDelayed(this, 4000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);
        tvChatTitle = findViewById(R.id.tvChatTitle);
        btnBack = findViewById(R.id.btnBack);
        lvMessages = findViewById(R.id.lvMessages);
        etMessage = findViewById(R.id.etMessage);
        btnSend = findViewById(R.id.btnSend);
        chatId = getIntent().getStringExtra("chatId");
        String title = getIntent().getStringExtra("title");
        tvChatTitle.setText(title != null && !title.isEmpty() ? title : "Диалог");
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, formattedMessages);
        lvMessages.setAdapter(adapter);
        btnBack.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        btnSend.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { sendCurrentMessage(); } });
    }

    @Override
    protected void onResume() {
        super.onResume();
        isRunning = true;
        loadMessages(true);
        handler.postDelayed(pollRunnable, 4000);
    }

    @Override
    protected void onPause() {
        super.onPause();
        isRunning = false;
        handler.removeCallbacks(pollRunnable);
    }

    private void loadMessages(final boolean forceScroll) {
        if (chatId == null) return;
        new Thread(new Runnable() {
            @Override public void run() {
                List<PikApi.MessageItem> msgs = PikApi.loadMessages(ChatActivity.this, chatId);
                final List<String> lines = new ArrayList<>();
                for (PikApi.MessageItem m : msgs) {
                    lines.add(m.authorName + " [" + PikApi.formatDisplayTime(m.createdAt) + "]:\n" + m.text);
                }
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        boolean needScroll = forceScroll || (lines.size() > formattedMessages.size());
                        formattedMessages.clear();
                        formattedMessages.addAll(lines);
                        adapter.notifyDataSetChanged();
                        if (needScroll && !formattedMessages.isEmpty()) {
                            lvMessages.setSelection(formattedMessages.size() - 1);
                        }
                    }
                });
            }
        }).start();
    }

    private void sendCurrentMessage() {
        final String text = etMessage.getText().toString().trim();
        if (text.isEmpty() || chatId == null) return;
        btnSend.setEnabled(false);
        new Thread(new Runnable() {
            @Override public void run() {
                final boolean ok = PikApi.sendMessage(ChatActivity.this, chatId, text);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        btnSend.setEnabled(true);
                        if (ok) {
                            etMessage.setText("");
                            loadMessages(true);
                        } else {
                            Toast.makeText(ChatActivity.this, "Не удалось отправить", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }).start();
    }
}