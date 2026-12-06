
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
    private List<PikExtra.UserInfo> users = new ArrayList<>();
    private ListView lvUsers;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_recommend);

        lvUsers = findViewById(R.id.lvUsers);
        findViewById(R.id.btnBackRec).setOnClickListener(v -> finish());
        findViewById(R.id.btnRefreshRec).setOnClickListener(v -> load());

        lvUsers.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= users.size()) return;
            final PikExtra.UserInfo u = users.get(position);
            new Thread(() -> {
                try {
                    final String chatId = PikApi.startDirectChatByUsername(u.username);
                    runOnUiThread(() -> {
                        Intent i = new Intent(this, ChatActivity.class);
                        i.putExtra("chatId", chatId);
                        i.putExtra("chatTitle", u.name.isEmpty() ? "@" + u.username : u.name);
                        startActivity(i);
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }).start();
        });

        load();
    }

    private void load() {
        new Thread(() -> {
            Exception err = null;
            List<PikExtra.UserInfo> fresh = new ArrayList<>();
            try {
                fresh = PikExtra.loadUsers(50);
                Collections.shuffle(fresh);
            } catch (Exception e) {
                err = e;
            }
            final Exception e2 = err;
            final List<PikExtra.UserInfo> toShow = fresh;
            runOnUiThread(() -> {
                if (e2 != null) {
                    Toast.makeText(this, "Не удалось загрузить людей: " + e2.getMessage(), Toast.LENGTH_SHORT).show();
                    return;
                }
                users = toShow;
                List<String> rows = new ArrayList<>();
                for (PikExtra.UserInfo u : users) {
                    String title = u.name.isEmpty() ? "@" + u.username : u.name + "  (@" + u.username + ")";
                    rows.add(title + (u.status.isEmpty() ? "" : "\n" + u.status));
                }
                if (rows.isEmpty()) rows.add("Пока никого не нашлось — позови друзей!");
                lvUsers.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows));
            });
        }).start();
    }
}
