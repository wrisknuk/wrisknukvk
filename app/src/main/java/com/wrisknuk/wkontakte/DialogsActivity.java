package com.wrisknuk.wkontakte;

import android.content.Intent;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import com.google.android.material.navigation.NavigationView;
import java.util.ArrayList;
import java.util.List;

public class DialogsActivity extends AppCompatActivity {
    private List<PikApi.ChatItem> chats = new ArrayList<>();
    private ListView lvDialogs;
    private EditText etSearchUser;
    private DrawerLayout drawerLayout;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_dialogs);

        lvDialogs = findViewById(R.id.lvDialogs);
        etSearchUser = findViewById(R.id.etSearchUser);
        drawerLayout = findViewById(R.id.drawer_layout);
        NavigationView navView = findViewById(R.id.nav_view);

        findViewById(R.id.btnMenu).setOnClickListener(v -> drawerLayout.openDrawer(GravityCompat.START));
        findViewById(R.id.btnRefresh).setOnClickListener(v -> load());
        findViewById(R.id.btnStartChat).setOnClickListener(v -> startNewChat());

        navView.setNavigationItemSelectedListener(item -> {
            drawerLayout.closeDrawers();
            int id = item.getItemId();
            if (id == R.id.nav_profile) {
                startActivity(new Intent(this, ProfileActivity.class));
                return true;
            } else if (id == R.id.nav_recs) {
                Intent i = new Intent(this, WallActivity.class);
                i.putExtra("mode", "recs");
                startActivity(i);
                return true;
            } else if (id == R.id.nav_wall) {
                Intent i = new Intent(this, WallActivity.class);
                i.putExtra("mode", "my");
                startActivity(i);
                return true;
            } else if (id == R.id.nav_channel) {
                startActivity(new Intent(this, CreateChannelActivity.class));
                return true;
            } else if (id == R.id.nav_about) {
                startActivity(new Intent(this, AboutActivity.class));
                return true;
            }
            return false;
        });

        TextView tvNavName = findViewById(R.id.tvNavName);
        tvNavName.setText(PikApi.myName.isEmpty() ? "@" + PikApi.myUsername : PikApi.myName);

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
                if (rows.isEmpty()) rows.add("Диалогов пока нет");
                runOnUiThread(() -> lvDialogs.setAdapter(
                        new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows)));
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }
}
