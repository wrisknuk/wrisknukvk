package com.wrisknuk.wkontakte;

import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;

public class ChatActivity extends AppCompatActivity {
    private ListView lvChat;
    private EditText etMsg;
    private String chatId = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        chatId = getIntent().getStringExtra("chatId");
        String title = getIntent().getStringExtra("chatTitle");
        lvChat = findViewById(R.id.lvChat);
        etMsg = findViewById(R.id.etMsg);

        ((TextView) findViewById(R.id.tvChatTitle)).setText(title == null ? "Чат" : title);

        findViewById(R.id.btnChatBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnReloadChat).setOnClickListener(v -> load());
        findViewById(R.id.btnSend).setOnClickListener(v -> {
            final String text = etMsg.getText().toString();
            new Thread(() -> {
                try {
                    PikApi.sendMessage(chatId, text);
                    runOnUiThread(() -> {
                        etMsg.setText("");
                        load();
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }).start();
        });

        load();
    }

    private void load() {
        new Thread(() -> {
            try {
                final List<PikApi.Msg> msgs = PikApi.loadMessages(chatId);
                List<String> rows = new ArrayList<>();
                for (PikApi.Msg m : msgs) {
                    String who = m.sender.equals(PikApi.myUid) ? "Вы" : m.sender;
                    rows.add(who + ":\n" + m.text);
                }
                if (rows.isEmpty()) rows.add("Сообщений пока нет");
                final List<String> finalRows = rows;
                runOnUiThread(() -> {
                    lvChat.setAdapter(
                            new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, finalRows));
                    // прокрутка к последнему (свежему) сообщению
                    lvChat.post(() -> lvChat.setSelection(lvChat.getCount() - 1));
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }
}