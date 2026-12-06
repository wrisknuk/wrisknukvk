
package com.wrisknuk.wkontakte;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.drawerlayout.widget.DrawerLayout;
import java.util.ArrayList;
import java.util.List;

public class DialogsActivity extends AppCompatActivity {
    private List<PikApi.ChatItem> chats = new ArrayList<>();
    private ListView lvDialogs;
    private EditText etSearchUser;
    private DrawerLayout drawer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_dialogs);

        drawer = findViewById(R.id.drawer);
        lvDialogs = findViewById(R.id.lvDialogs);
        etSearchUser = findViewById(R.id.etSearchUser);

        findViewById(R.id.btnRefresh).setOnClickListener(v -> load());
        findViewById(R.id.btnStartChat).setOnClickListener(v -> startNewChat());
        findViewById(R.id.btnMenu).setOnClickListener(v -> drawer.openDrawer(Gravity.START));

        fillMenuHeader();
        ListView menu = findViewById(R.id.menuList);
        final String[] items = {"Диалоги", "Профиль", "Моя стена", "Люди", "Каналы", "О нас"};
        menu.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, items));
        menu.setOnItemClickListener((parent, view, position, id) -> {
            drawer.closeDrawer(Gravity.START);
            if (position == 1) startActivity(new Intent(this, ProfileActivity.class));
            if (position == 2) {
                Intent i = new Intent(this, WallActivity.class);
                i.putExtra("wallId", PikExtra.wallIdForUser(PikApi.myUid));
                i.putExtra("title", "Моя стена");
                startActivity(i);
            }
            if (position == 3) startActivity(new Intent(this, RecommendActivity.class));
            if (position == 4) startActivity(new Intent(this, ChannelsActivity.class));
            if (position == 5) startActivity(new Intent(this, AboutActivity.class));
        });

        lvDialogs.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= chats.size()) return;
            PikApi.ChatItem item = chats.get(position);
            Intent i = new Intent(this, ChatActivity.class);
            i.putExtra("chatId", item.id);
            i.putExtra("chatTitle", item.title);
            startActivity(i);
        });

        load();
    }

    @Override
    protected void onResume() {
        super.onResume();
        fillMenuHeader();
    }

    private void fillMenuHeader() {
        TextView tvMenuName = findViewById(R.id.menuName);
        TextView tvMenuUser = findViewById(R.id.menuUser);
        tvMenuName.setText(PikApi.myName == null || PikApi.myName.isEmpty() ? "Без имени" : PikApi.myName);
        tvMenuUser.setText("@" + PikApi.myUsername);
    }

    private void startNewChat() {
        final String target = etSearchUser.getText().toString().trim().replaceFirst("^@", "");
        if (target.isEmpty()) return;
        findViewById(R.id.btnStartChat).setEnabled(false);
        new Thread(() -> {
            String chatId = null;
            Exception err = null;
            try {
                chatId = PikApi.startDirectChatByUsername(target);
            } catch (Exception e) {
                err = e;
            }
            final Exception e2 = err;
            final String cid = chatId;
            runOnUiThread(() -> {
                findViewById(R.id.btnStartChat).setEnabled(true);
                if (e2 != null) {
                    Toast.makeText(this, e2.getMessage(), Toast.LENGTH_SHORT).show();
                    return;
                }
                etSearchUser.setText("");
                Intent i = new Intent(this, ChatActivity.class);
                i.putExtra("chatId", cid);
                i.putExtra("chatTitle", "@" + target);
                startActivity(i);
            });
        }).start();
    }

    private void load() {
        new Thread(() -> {
            Exception err = null;
            List<PikApi.ChatItem> fresh = new ArrayList<>();
            try {
                fresh = PikExtra.loadChatsStrict();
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
                if (rows.isEmpty()) rows.add("Диалогов пока нет. Введите юзернейм сверху и нажмите «Начать», или загляните в «Люди» и «Каналы»");
                lvDialogs.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows));
            });
        }).start();
    }
}
