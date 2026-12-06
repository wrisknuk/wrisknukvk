package com.wrisknuk.wkontakte;

import android.content.Intent;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class RecommendActivity extends AppCompatActivity {
    private List<PikApi.UserInfo> users = new ArrayList<>();
    private final List<String> rows = new ArrayList<>();
    private ArrayAdapter<String> adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_recommend);

        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows);
        ((ListView) findViewById(R.id.lvUsers)).setAdapter(adapter);

        findViewById(R.id.btnBackRec).setOnClickListener(v -> finish());
        findViewById(R.id.btnRefreshRec).setOnClickListener(v -> load());

        ((ListView) findViewById(R.id.lvUsers)).setOnItemClickListener((parent, view, position, id) -> {
            if (position >= users.size()) return;
            final PikApi.UserInfo u = users.get(position);
            new Thread(() -> {
                Exception err = null;
                String chatId = null;
                try {
                    chatId = PikApi.startDirectChatByUsername(u.username);
                } catch (Exception e) {
                    err = e;
                }
                final Exception e2 = err;
                final String cid = chatId;
                runOnUiThread(() -> {
                    if (e2 != null) {
                        Toast.makeText(this, e2.getMessage(), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Intent i = new Intent(this, ChatActivity.class);
                    i.putExtra("chatId", cid);
                    i.putExtra("chatTitle", u.name.isEmpty() ? "@" + u.username : u.name);
                    startActivity(i);
                });
            }).start();
        });

        load();
    }

    private void load() {
        new Thread(() -> {
            Exception err = null;
            List<PikApi.UserInfo> fresh = new ArrayList<>();
            try {
                fresh = PikApi.loadUsers(50);
                Collections.shuffle(fresh);
            } catch (Exception e) {
                err = e;
            }
            final Exception e2 = err;
            final List<PikApi.UserInfo> toShow = fresh;
            runOnUiThread(() -> {
                if (e2 != null) {
                    Toast.makeText(this, "Не удалось загрузить людей: " + e2.getMessage(), Toast.LENGTH_SHORT).show();
                    return;
                }
                users = toShow;
                rows.clear();
                for (PikApi.UserInfo u : users) {
                    String title = u.name.isEmpty() ? "@" + u.username : u.name;
                    String status = u.status.isEmpty() ? "" : "\n" + u.status;
                    rows.add(title + status);
                }
                if (rows.isEmpty()) rows.add("Пока только ты. Позови друзей — они появятся здесь");
                adapter.notifyDataSetChanged();
            });
        }).start();
    }
}