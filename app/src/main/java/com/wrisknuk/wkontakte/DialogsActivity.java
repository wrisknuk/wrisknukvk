package com.wrisknuk.wkontakte;

import android.content.Intent;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;

public class DialogsActivity extends AppCompatActivity {
    private List<PikApi.ChatItem> chats = new ArrayList<>();
    private ListView lvDialogs;
    private EditText etSearchUser;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_dialogs);

        lvDialogs = findViewById(R.id.lvDialogs);
        etSearchUser = findViewById(R.id.etSearchUser);

        findViewById(R.id.btnRefresh).setOnClickListener(v -> load());
        findViewById(R.id.btnStartChat).setOnClickListener(v -> startNewChat());

        lvDialogs.setOnItemClickListener((parent, view, position, id) -> {
            PikApi.ChatItem item = chats.get(position);
            Intent i = new Intent(this, ChatActivity.class);
            i.putExtra("chatId", item.id);
            i.putExtra("chatTitle", item.title);
            startActivity(i);
        });

        load();
    }

    private void startNewChat() {
        String target = etSearchUser.getText().toString().trim();
        if (target.isEmpty()) return;
        new Thread(() -> {
            try {
                String chatId = PikApi.startDirectChatByUsername(target);
                runOnUiThread(() -> {
                    etSearchUser.setText("");
                    Intent i = new Intent(this, ChatActivity.class);
                    i.putExtra("chatId", chatId);
                    i.putExtra("chatTitle", "@" + target.replaceFirst("^@", ""));
                    startActivity(i);
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void load() {
        new Thread(() -> {
            try {
                chats = PikApi.loadChats();
                List<String> rows = new ArrayList<>();
                for (PikApi.ChatItem c : chats) {
                    rows.add(c.title + "\n" + c.lastText);
                }
                runOnUiThread(() -> lvDialogs.setAdapter(
                        new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows)
                ));
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }
}