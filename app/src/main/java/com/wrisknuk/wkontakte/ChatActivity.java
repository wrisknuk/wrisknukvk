package com.wrisknuk.wkontakte;

import android.os.Bundle;
import android.os.Handler;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;

public class ChatActivity extends AppCompatActivity {
    private String chatId;
    private ListView lvMessages;
    private EditText etMessage;
    private final Handler handler = new Handler();
    private final Runnable poller = new Runnable() {
        @Override
        public void run() {
            refreshMessages();
            handler.postDelayed(this, 4000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        chatId = getIntent().getStringExtra("chatId");
        String title = getIntent().getStringExtra("chatTitle");
        ((TextView) findViewById(R.id.tvChatTitle)).setText(title);

        lvMessages = findViewById(R.id.lvMessages);
        etMessage = findViewById(R.id.etMessage);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnReloadChat).setOnClickListener(v -> refreshMessages());
        findViewById(R.id.btnSend).setOnClickListener(v -> send());
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(poller);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(poller);
    }

    private void refreshMessages() {
        new Thread(() -> {
            try {
                List<PikApi.MsgItem> list = PikApi.loadMessages(chatId);
                List<String> rows = new ArrayList<>();
                for (PikApi.MsgItem m : list) {
                    rows.add((m.mine ? "Вы: " : "Собеседник: ") + m.text);
                }
                runOnUiThread(() -> lvMessages.setAdapter(
                        new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows)
                ));
            } catch (Exception ignored) {
            }
        }).start();
    }

    private void send() {
        String text = etMessage.getText().toString().trim();
        if (text.isEmpty()) return;
        etMessage.setText("");
        new Thread(() -> {
            try {
                PikApi.sendMessage(chatId, text);
                refreshMessages();
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }
}