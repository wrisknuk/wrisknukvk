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
        final String target = etSearchUser.getText().toString().trim();
        if (target.isEmpty()) return;
        findViewById(R.id.btnStartChat).setEnabled(false);
        new Thread(() -> {
            Exception err = null;
            final String chatId;
            try {
                chatId = PikApi.startDirectChatByUsername(target);
            } catch (Exception e) {
                err = e;
                chatId = null;
            }
            final Exception e2 = err;
            runOnUiThread(() -> {
                findViewById(R.id.btnStartChat).setEnabled(true);
                if (e2 != null) {
                    Toast.makeText(this, e2.getMessage(), Toast.LENGTH_SHORT).show();
                    return;
                }
                etSearchUser.setText("");
                Intent i = new Intent(this, ChatActivity.class);
                i.putExtra("chatId", chatId);
                i.putExtra("chatTitle", "@" + target.replaceFirst("^@", ""));
                startActivity(i);
            });
        }).start();
    }

    private void load() {
        new Thread(() -> {
            Exception err = null;
            List<PikApi.ChatItem> fresh = new ArrayList<>();
            try {
                fresh = PikApi.loadChats();
            } catch (Exception e) {
                err = e;
            }
            final Exception e2 = err;
            final List<PikApi.ChatItem> toShow = fresh;
            runOnUiThread(() -> {
                if (e2 != null) {
                    Toast.makeText(this, "Не удалось загрузить диалоги: " + e2.getMessage(), Toast.LENGTH_SHORT).show();
                    return;
                }
                chats = toShow;
                List<String> rows = new ArrayList<>();
                for (PikApi.ChatItem c : chats) {
                    rows.add(c.title + (c.lastText.isEmpty() ? "" : "\n" + c.lastText));
                }
                if (rows.isEmpty()) rows.add("Диалогов пока нет. Введите юзернейм сверху и нажмите \u00abНачать\u00bb");
                lvDialogs.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows));
            });
        }).start();
    }
}
