package com.wrisknuk.wkontakte;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.drawerlayout.widget.DrawerLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class DialogsActivity extends AppCompatActivity {
    private DrawerLayout drawerLayout;
    private Button btnMenu, btnRefresh, btnAdd;
    private ListView lvDialogs;
    private TextView tvEmpty, tvDrawerName, tvDrawerUsername;
    private final List<PikApi.ChatItem> displayedChats = new ArrayList<>();
    private final List<String> displayTitles = new ArrayList<>();
    private ArrayAdapter<String> adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_dialogs);
        drawerLayout = findViewById(R.id.drawerLayout);
        btnMenu = findViewById(R.id.btnMenu);
        btnRefresh = findViewById(R.id.btnRefresh);
        btnAdd = findViewById(R.id.btnAdd);
        lvDialogs = findViewById(R.id.lvDialogs);
        tvEmpty = findViewById(R.id.tvEmpty);
        tvDrawerName = findViewById(R.id.tvDrawerName);
        tvDrawerUsername = findViewById(R.id.tvDrawerUsername);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, displayTitles);
        lvDialogs.setAdapter(adapter);
        btnMenu.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { drawerLayout.openDrawer(Gravity.LEFT); } });
        btnRefresh.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { loadDialogsList(); } });
        btnAdd.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showAddDialog(); } });
        lvDialogs.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < displayedChats.size()) {
                    PikApi.ChatItem item = displayedChats.get(position);
                    if ("channel".equals(item.type)) {
                        Intent i = new Intent(DialogsActivity.this, WallActivity.class);
                        i.putExtra("chatId", item.id);
                        i.putExtra("title", item.title);
                        startActivity(i);
                    } else {
                        Intent i = new Intent(DialogsActivity.this, ChatActivity.class);
                        i.putExtra("chatId", item.id);
                        i.putExtra("title", displayTitles.get(position));
                        startActivity(i);
                    }
                }
            }
        });
        setupDrawerNavigation();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateDrawerHeader();
        loadDialogsList();
    }

    private void updateDrawerHeader() {
        String dName = PikApi.getPrefs(this).getString("displayName", "");
        String uName = PikApi.getUsername(this);
        tvDrawerName.setText(dName.isEmpty() ? uName : dName);
        tvDrawerUsername.setText("@" + uName);
    }

    private void setupDrawerNavigation() {
        findViewById(R.id.navDialogs).setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { drawerLayout.closeDrawers(); } });
        findViewById(R.id.navProfile).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { drawerLayout.closeDrawers(); startActivity(new Intent(DialogsActivity.this, ProfileActivity.class)); }
        });
        findViewById(R.id.navMyWall).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                drawerLayout.closeDrawers();
                Intent i = new Intent(DialogsActivity.this, WallActivity.class);
                i.putExtra("chatId", "wall_" + PikApi.getUid(DialogsActivity.this));
                i.putExtra("title", "Моя стена");
                startActivity(i);
            }
        });
        findViewById(R.id.navPeople).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { drawerLayout.closeDrawers(); startActivity(new Intent(DialogsActivity.this, PeopleActivity.class)); }
        });
        findViewById(R.id.navFeed).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { drawerLayout.closeDrawers(); startActivity(new Intent(DialogsActivity.this, FeedActivity.class)); }
        });
        findViewById(R.id.navChannels).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { drawerLayout.closeDrawers(); startActivity(new Intent(DialogsActivity.this, ChannelsActivity.class)); }
        });
        findViewById(R.id.navAbout).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { drawerLayout.closeDrawers(); startActivity(new Intent(DialogsActivity.this, AboutActivity.class)); }
        });
    }

    private void loadDialogsList() {
        final String myUid = PikApi.getUid(this);
        new Thread(new Runnable() {
            @Override public void run() {
                List<PikApi.ChatItem> allChats = PikApi.loadChats(DialogsActivity.this);
                Map<String, PikApi.UserItem> usersMap = PikApi.loadUsersMap(DialogsActivity.this);
                final List<PikApi.ChatItem> dmList = new ArrayList<>();
                final List<String> dmTitles = new ArrayList<>();
                final List<PikApi.ChatItem> chList = new ArrayList<>();
                final List<String> chTitles = new ArrayList<>();
                for (PikApi.ChatItem c : allChats) {
                    if ("dm".equals(c.type) && c.participants.contains(myUid)) {
                        String otherUid = "";
                        for (String p : c.participants) {
                            if (!p.equals(myUid)) { otherUid = p; break; }
                        }
                        PikApi.UserItem other = usersMap.get(otherUid);
                        String title = (other != null && !other.name.isEmpty())
                                ? other.name + " (@" + other.username + ")"
                                : "Чат (" + otherUid + ")";
                        dmList.add(c);
                        dmTitles.add(title);
                    } else if ("channel".equals(c.type)) {
                        chList.add(c);
                        chTitles.add("[канал] " + (c.title.isEmpty() ? c.id : c.title));
                    }
                }
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        displayedChats.clear();
                        displayTitles.clear();
                        displayedChats.addAll(dmList);
                        displayTitles.addAll(dmTitles);
                        displayedChats.addAll(chList);
                        displayTitles.addAll(chTitles);
                        adapter.notifyDataSetChanged();
                        tvEmpty.setVisibility(displayedChats.isEmpty() ? View.VISIBLE : View.GONE);
                    }
                });
            }
        }).start();
    }

    private void showAddDialog() {
        String[] options = {"Начать чат по юзернейму", "Создать канал"};
        new AlertDialog.Builder(this)
                .setTitle("Новое действие")
                .setItems(options, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) promptStartChatByUsername(); else promptCreateChannel();
                    }
                }).show();
    }

    private void promptStartChatByUsername() {
        final EditText input = new EditText(this);
        input.setHint("Введите юзернейм");
        LinearLayout container = new LinearLayout(this);
        container.setPadding(32, 16, 32, 16);
        container.addView(input, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("Новый чат")
                .setView(container)
                .setPositiveButton("Найти", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        String target = input.getText().toString().trim().toLowerCase(Locale.US);
                        if (!target.isEmpty()) searchAndOpenChat(target);
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void searchAndOpenChat(final String targetUname) {
        final String myUid = PikApi.getUid(this);
        new Thread(new Runnable() {
            @Override public void run() {
                PikApi.UserItem found = null;
                for (PikApi.UserItem u : PikApi.loadUsers(DialogsActivity.this)) {
                    if (targetUname.equals(u.username.toLowerCase(Locale.US)) && !u.uid.equals(myUid)) { found = u; break; }
                }
                if (found == null) {
                    runOnUiThread(new Runnable() { @Override public void run() {
                        Toast.makeText(DialogsActivity.this, "Пользователь не найден", Toast.LENGTH_SHORT).show();
                    }});
                    return;
                }
                final PikApi.UserItem target = found;
                final String chatId = PikApi.getOrCreateDmChat(DialogsActivity.this, target.uid);
                runOnUiThread(new Runnable() { @Override public void run() {
                    if (chatId != null) {
                        Intent i = new Intent(DialogsActivity.this, ChatActivity.class);
                        i.putExtra("chatId", chatId);
                        i.putExtra("title", target.name.isEmpty() ? target.username : target.name);
                        startActivity(i);
                    } else {
                        Toast.makeText(DialogsActivity.this, "Ошибка создания чата", Toast.LENGTH_SHORT).show();
                    }
                }});
            }
        }).start();
    }

    private void promptCreateChannel() {
        final EditText input = new EditText(this);
        input.setHint("Название канала");
        LinearLayout container = new LinearLayout(this);
        container.setPadding(32, 16, 32, 16);
        container.addView(input, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("Создать канал")
                .setView(container)
                .setPositiveButton("Создать", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        final String title = input.getText().toString().trim();
                        if (title.isEmpty()) return;
                        new Thread(new Runnable() {
                            @Override public void run() {
                                final String chatId = PikApi.createChannel(DialogsActivity.this, title);
                                runOnUiThread(new Runnable() { @Override public void run() {
                                    if (chatId != null) {
                                        loadDialogsList();
                                        Intent i = new Intent(DialogsActivity.this, WallActivity.class);
                                        i.putExtra("chatId", chatId);
                                        i.putExtra("title", title);
                                        startActivity(i);
                                    } else {
                                        Toast.makeText(DialogsActivity.this, "Ошибка создания канала", Toast.LENGTH_SHORT).show();
                                    }
                                }});
                            }
                        }).start();
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }
}