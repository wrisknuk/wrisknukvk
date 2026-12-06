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
    private List<PikApi.ChannelInfo> channels = new ArrayList<>();
    private final List<String> rows = new ArrayList<>();
    private ArrayAdapter<String> adapter;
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

        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows);
        lvDialogs.setAdapter(adapter);

        findViewById(R.id.btnMenu).setOnClickListener(v -> drawer.openDrawer(Gravity.START));
        findViewById(R.id.btnRefresh).setOnClickListener(v -> load());
        findViewById(R.id.btnStartChat).setOnClickListener(v -> startNewChat());

        fillMenuHeader();
        ListView menu = findViewById(R.id.menuList);
        final String[] items = {"Диалоги", "Профиль", "Моя стена", "Люди", "Каналы", "О нас"};
        menu.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, items));
        menu.setOnItemClickListener((parent, view, position, id) -> {
            drawer.closeDrawer(Gravity.START);
            if (position == 1) startActivity(new Intent(this, ProfileActivity.class));
            if (position == 2) openWall(PikApi.myUid, "Моя стена");
            if (position == 3) startActivity(new Intent(this, RecommendActivity.class));
            if (position == 4) startActivity(new Intent(this, ChannelsActivity.class));
            if (position == 5) startActivity(new Intent(this, AboutActivity.class));
        });

        lvDialogs.setOnItemClickListener((parent, view, position, id) -> {
            if (position < chats.size()) {
                PikApi.ChatItem item = chats.get(position);
                Intent i = new Intent(this, ChatActivity.class);
                i.putExtra("chatId", item.id);
                i.putExtra("chatTitle", item.title);
                startActivity(i);
            } else {
                int ci = position - chats.size();
                if (ci >= channels.size()) return;
                PikApi.ChannelInfo ch = channels.get(ci);
                openWall(ch.id, ch.title);
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        fillMenuHeader();
        load();
    }

    private void fillMenuHeader() {
        ((TextView) findViewById(R.id.menuName)).setText(PikApi.myName);
        ((TextView) findViewById(R.id.menuUsername)).setText("@" + PikApi.myUsername);
    }

    private void openWall(String wallId, String title) {
        Intent i = new Intent(this, WallActivity.class);
        i.putExtra("wallId", wallId);
        i.putExtra("title", title);
        startActivity(i);
    }

    private void startNewChat() {
        final String target = etSearchUser.getText().toString().trim();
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
                i.putExtra("chatTitle", "@" + target.replaceFirst("^@", ""));
                startActivity(i);
            });
        }).start();
    }

    private void load() {
        new Thread(() -> {
            Exception err = null;
            List<PikApi.ChatItem> fresh = new ArrayList<>();
            List<PikApi.ChannelInfo> freshChannels = new ArrayList<>();
            try {
                fresh = PikApi.loadChats();
            } catch (Exception e) {
                err = e;
            }
            try {
                freshChannels = PikApi.loadChannels();
            } catch (Exception ignored) {
            }
            final Exception e2 = err;
            final List<PikApi.ChatItem> toShow = fresh;
            final List<PikApi.ChannelInfo> toShowChannels = freshChannels;
            runOnUiThread(() -> {
                if (e2 != null) {
                    Toast.makeText(this, "Не удалось загрузить диалоги: " + e2.getMessage(), Toast.LENGTH_SHORT).show();
                    return;
                }
                chats = toShow;
                channels = toShowChannels;
                rows.clear();
                for (PikApi.ChatItem c : chats) {
                    rows.add(c.title + "\n" + c.lastText);
                }
                for (PikApi.ChannelInfo c : channels) {
                    rows.add("[канал] " + c.title + "\n" + c.lastPost);
                }
                if (rows.isEmpty()) rows.add("Диалогов пока нет. Введите юзернейм сверху и нажмите Начать");
                adapter.notifyDataSetChanged();
            });
        }).start();
    }
}