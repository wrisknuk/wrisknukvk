package com.wrisknuk.wkontakte;

import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.drawerlayout.widget.DrawerLayout;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity {
    private static final int REQ_WALL_PHOTO = 101;
    private static final int REQ_AVATAR_PHOTO = 102;
    private static final int REQ_CHANNEL_PHOTO = 103;
    private DrawerLayout drawer;
    private TextView tvTopTitle, tvDrawerName, tvDrawerUser, tvWallPhotoState, tvChannelPhotoState;
    private TextView tvOtherName, tvOtherUser, tvOtherStatus;
    private ImageView ivDrawerAvatar, ivProfileAvatar, ivOtherAvatar;
    private View viewProfile, viewMessages, viewRecs, viewChannels, viewUserProfile, viewAbout;
    private List<PikApi.ChatItem> chats = new ArrayList<>();
    private List<PikApi.ChannelItem> channels = new ArrayList<>();
    private ListView lvDialogs, lvWall, lvRecs, lvChannels, lvOtherWall;
    private EditText etSearchUser, etStatus, etWallPost;
    private String pendingWallImage = null;
    private String pendingChannelImage = null;
    private String currentChannelId = null;
    private String currentChannelName = null;
    private boolean inChannelView = false;
    private boolean currentSubscribed = false;
    private String currentSection = "messages";
    private String prevSection = "messages";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        drawer = findViewById(R.id.drawerLayout);
        tvTopTitle = findViewById(R.id.tvTopTitle);
        tvDrawerName = findViewById(R.id.tvDrawerName);
        tvDrawerUser = findViewById(R.id.tvDrawerUser);
        ivDrawerAvatar = findViewById(R.id.ivDrawerAvatar);
        ivProfileAvatar = findViewById(R.id.ivProfileAvatar);
        viewProfile = findViewById(R.id.viewProfile);
        viewMessages = findViewById(R.id.viewMessages);
        viewRecs = findViewById(R.id.viewRecs);
        viewChannels = findViewById(R.id.viewChannels);
        viewUserProfile = findViewById(R.id.viewUserProfile);
        viewAbout = findViewById(R.id.viewAbout);
        lvDialogs = findViewById(R.id.lvDialogs);
        lvWall = findViewById(R.id.lvWall);
        lvRecs = findViewById(R.id.lvRecs);
        lvChannels = findViewById(R.id.lvChannels);
        lvOtherWall = findViewById(R.id.lvOtherWall);
        etSearchUser = findViewById(R.id.etSearchUser);
        etStatus = findViewById(R.id.etStatus);
        etWallPost = findViewById(R.id.etWallPost);
        tvWallPhotoState = findViewById(R.id.tvWallPhotoState);
        tvChannelPhotoState = findViewById(R.id.tvChannelPhotoState);
        tvOtherName = findViewById(R.id.tvOtherName);
        tvOtherUser = findViewById(R.id.tvOtherUser);
        tvOtherStatus = findViewById(R.id.tvOtherStatus);
        ivOtherAvatar = findViewById(R.id.ivOtherAvatar);

        findViewById(R.id.btnMenu).setOnClickListener(v -> {
            if (drawer != null) drawer.openDrawer(Gravity.LEFT);
        });
        findViewById(R.id.navMessages).setOnClickListener(v -> { drawer.closeDrawers(); showSection("messages"); });
        findViewById(R.id.navProfile).setOnClickListener(v -> { drawer.closeDrawers(); showSection("profile"); });
        findViewById(R.id.navRecs).setOnClickListener(v -> { drawer.closeDrawers(); showSection("recs"); });
        findViewById(R.id.navChannels).setOnClickListener(v -> { drawer.closeDrawers(); showSection("channels"); });
        findViewById(R.id.navAbout).setOnClickListener(v -> { drawer.closeDrawers(); showSection("about"); });
        findViewById(R.id.navLogout).setOnClickListener(v -> {
            getSharedPreferences("wk_auth", MODE_PRIVATE).edit().clear().apply();
            startActivity(new Intent(this, LoginActivity.class));
            finish();
        });

        findViewById(R.id.btnRefreshChats).setOnClickListener(v -> loadChats());
        findViewById(R.id.btnStartChat).setOnClickListener(v -> startNewChat());
        findViewById(R.id.btnRefreshRecs).setOnClickListener(v -> loadRecs());
        findViewById(R.id.btnCreateChannel).setOnClickListener(v -> showCreateChannelDialog());
        findViewById(R.id.btnChannelBack).setOnClickListener(v -> showChannelList());
        findViewById(R.id.btnChannelPost).setOnClickListener(v -> showChannelPostDialog());
        findViewById(R.id.btnChannelAttach).setOnClickListener(v -> pickImage(REQ_CHANNEL_PHOTO));
        findViewById(R.id.btnSubscribe).setOnClickListener(v -> toggleSubscribe());
        findViewById(R.id.btnRefreshChannels).setOnClickListener(v -> { if (inChannelView) loadChannelPosts(); else loadChannels(); });
        findViewById(R.id.btnOtherBack).setOnClickListener(v -> showSection(prevSection));

        findViewById(R.id.btnSaveStatus).setOnClickListener(v -> {
            String st = etStatus.getText().toString().trim();
            new Thread(() -> {
                try {
                    PikApi.updateStatus(st);
                    runOnUiThread(() -> Toast.makeText(this, "Статус обновлён", Toast.LENGTH_SHORT).show());
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }).start();
        });
        findViewById(R.id.btnChangeAvatar).setOnClickListener(v -> pickImage(REQ_AVATAR_PHOTO));
        findViewById(R.id.btnWallAttach).setOnClickListener(v -> pickImage(REQ_WALL_PHOTO));
        findViewById(R.id.btnWallSend).setOnClickListener(v -> {
            String txt = etWallPost.getText().toString().trim(), img = pendingWallImage;
            if (txt.isEmpty() && img == null) return;
            etWallPost.setText(""); pendingWallImage = null; tvWallPhotoState.setVisibility(View.GONE);
            new Thread(() -> {
                try { PikApi.publishWallPost(txt, img); loadWall(); }
                catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show()); }
            }).start();
        });

        lvDialogs.setOnItemClickListener((parent, view, position, id) -> {
            PikApi.ChatItem item = chats.get(position);
            Intent i = new Intent(this, ChatActivity.class);
            i.putExtra("chatId", item.id);
            i.putExtra("chatTitle", item.title);
            startActivity(i);
        });

        lvChannels.setOnItemClickListener((parent, view, position, id) -> {
            PikApi.ChannelItem c = channels.get(position);
            openChannel(c.id, c.name);
        });

        updateHeaderInfo();
        showSection("messages");
    }

    private void updateHeaderInfo() {
        tvDrawerName.setText(PikApi.myName);
        tvDrawerUser.setText("@" + PikApi.myUsername);
        ((TextView) findViewById(R.id.tvProfileName)).setText(PikApi.myName);
        ((TextView) findViewById(R.id.tvProfileUser)).setText("@" + PikApi.myUsername);
        etStatus.setText(PikApi.myStatus);
        Bitmap bmp = PikApi.decodeBase64Image(PikApi.myAvatar);
        if (bmp != null) { ivDrawerAvatar.setImageBitmap(bmp); ivProfileAvatar.setImageBitmap(bmp); }
    }

    private void showOnly(String sec) {
        viewProfile.setVisibility("profile".equals(sec) ? View.VISIBLE : View.GONE);
        viewMessages.setVisibility("messages".equals(sec) ? View.VISIBLE : View.GONE);
        viewRecs.setVisibility("recs".equals(sec) ? View.VISIBLE : View.GONE);
        viewChannels.setVisibility("channels".equals(sec) ? View.VISIBLE : View.GONE);
        viewUserProfile.setVisibility("user".equals(sec) ? View.VISIBLE : View.GONE);
        viewAbout.setVisibility("about".equals(sec) ? View.VISIBLE : View.GONE);
    }

    private void showSection(String sec) {
        currentSection = sec;
        showOnly(sec);
        if ("profile".equals(sec)) { tvTopTitle.setText("Моя страница"); loadWall(); }
        else if ("messages".equals(sec)) { tvTopTitle.setText("Сообщения"); loadChats(); }
        else if ("recs".equals(sec)) { tvTopTitle.setText("Новости"); loadRecs(); }
        else if ("channels".equals(sec)) { tvTopTitle.setText("Каналы"); showChannelList(); }
        else if ("about".equals(sec)) { tvTopTitle.setText("О нас"); }
    }

    private void openOtherProfile(String uid) {
        if (uid == null || uid.isEmpty()) return;
        if (uid.equals(PikApi.myUid)) { showSection("profile"); return; }
        prevSection = currentSection;
        currentSection = "user";
        showOnly("user");
        tvTopTitle.setText("Профиль");
        new Thread(() -> {
            try {
                final PikApi.UserInfoItem u = PikApi.loadUserInfo(uid);
                final List<PikApi.PostItem> wall = PikApi.loadUserWall(uid);
                runOnUiThread(() -> {
                    if (!"user".equals(currentSection)) return;
                    String n = u.name.isEmpty() ? "Профиль" : u.name;
                    tvTopTitle.setText(n);
                    tvOtherName.setText(n);
                    tvOtherUser.setText("@" + u.username);
                    tvOtherStatus.setText(u.status == null ? "" : u.status);
                    Bitmap bmp = PikApi.decodeBase64Image(u.avatar);
                    if (bmp != null) ivOtherAvatar.setImageBitmap(bmp); else ivOtherAvatar.setImageDrawable(null);
                    lvOtherWall.setAdapter(new PostAdapter(wall));
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void showChannelList() {
        inChannelView = false;
        currentChannelId = null;
        currentSection = "channels";
        showOnly("channels");
        tvTopTitle.setText("Каналы");
        findViewById(R.id.btnCreateChannel).setVisibility(View.VISIBLE);
        findViewById(R.id.btnChannelBack).setVisibility(View.GONE);
        findViewById(R.id.btnChannelPost).setVisibility(View.GONE);
        findViewById(R.id.btnChannelAttach).setVisibility(View.GONE);
        findViewById(R.id.btnSubscribe).setVisibility(View.GONE);
        tvChannelPhotoState.setVisibility(View.GONE);
        ((TextView) findViewById(R.id.tvChannelsCaption)).setText("Каналы сети");
        loadChannels();
    }

    private void openChannel(final String channelId, final String fallbackName) {
        inChannelView = true;
        currentChannelId = channelId;
        currentSection = "channels";
        showOnly("channels");
        pendingChannelImage = null;
        tvChannelPhotoState.setVisibility(View.GONE);
        String n = (fallbackName == null || fallbackName.isEmpty()) ? "Канал" : fallbackName;
        tvTopTitle.setText(n);
        findViewById(R.id.btnCreateChannel).setVisibility(View.GONE);
        findViewById(R.id.btnChannelBack).setVisibility(View.VISIBLE);
        findViewById(R.id.btnChannelPost).setVisibility(View.GONE);
        findViewById(R.id.btnChannelAttach).setVisibility(View.GONE);
        findViewById(R.id.btnSubscribe).setVisibility(View.GONE);
        ((TextView) findViewById(R.id.tvChannelsCaption)).setText(n);
        new Thread(() -> {
            try {
                final PikApi.ChannelItem c = PikApi.loadChannel(channelId);
                runOnUiThread(() -> {
                    if (!channelId.equals(currentChannelId)) return;
                    currentChannelName = c.name;
                    currentSubscribed = c.subscribed;
                    String nm = c.name.isEmpty() ? n : c.name;
                    tvTopTitle.setText(nm);
                    ((TextView) findViewById(R.id.tvChannelsCaption)).setText(nm);
                    int postVisibility = c.mine ? View.VISIBLE : View.GONE;
                    findViewById(R.id.btnChannelPost).setVisibility(postVisibility);
                    findViewById(R.id.btnChannelAttach).setVisibility(postVisibility);
                    View sb = findViewById(R.id.btnSubscribe);
                    if (c.mine) {
                        sb.setVisibility(View.GONE);
                    } else {
                        sb.setVisibility(View.VISIBLE);
                        ((Button) sb).setText(c.subscribed ? "✓ Вы подписаны" : "Подписаться");
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
        loadChannelPosts();
    }

    private void toggleSubscribe() {
        if (currentChannelId == null) return;
        final String ch = currentChannelId;
        final boolean unsub = currentSubscribed;
        new Thread(() -> {
            try {
                if (unsub) PikApi.unsubscribeChannel(ch); else PikApi.subscribeChannel(ch);
                runOnUiThread(() -> {
                    currentSubscribed = !unsub;
                    ((Button) findViewById(R.id.btnSubscribe)).setText(currentSubscribed ? "✓ Вы подписаны" : "Подписаться");
                    Toast.makeText(this, currentSubscribed ? "Вы подписались" : "Вы отписались", Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void loadChannels() {
        new Thread(() -> {
            try {
                channels = PikApi.loadChannels();
                runOnUiThread(() -> {
                    List<String> rows = new ArrayList<>();
                    for (PikApi.ChannelItem c : channels) {
                        String sub = c.about.isEmpty() ? "" : c.about + " · ";
                        sub += "подписчиков: " + c.subscribers;
                        if (c.mine) sub += " · ваш канал";
                        rows.add(c.name + "\n" + sub);
                    }
                    lvChannels.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows));
                });
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        }).start();
    }

    private void loadChannelPosts() {
        if (currentChannelId == null) return;
        final String ch = currentChannelId;
        new Thread(() -> {
            try {
                List<PikApi.PostItem> posts = PikApi.loadChannelPosts(ch);
                runOnUiThread(() -> { if (ch.equals(currentChannelId)) lvChannels.setAdapter(new PostAdapter(posts)); });
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка канала: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        }).start();
    }

    private void showCreateChannelDialog() {
        final EditText etName = new EditText(this);
        etName.setHint("Название канала");
        final EditText etAbout = new EditText(this);
        etAbout.setHint("Описание (необязательно)");
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 0);
        box.addView(etName);
        box.addView(etAbout);
        new AlertDialog.Builder(this)
                .setTitle("Создать канал")
                .setView(box)
                .setPositiveButton("Создать", (d, w) -> {
                    final String name = etName.getText().toString().trim();
                    if (name.isEmpty()) { Toast.makeText(this, "Введите название", Toast.LENGTH_SHORT).show(); return; }
                    final String about = etAbout.getText().toString().trim();
                    new Thread(() -> {
                        try {
                            PikApi.createChannel(name, about);
                            runOnUiThread(() -> { Toast.makeText(this, "Канал создан", Toast.LENGTH_SHORT).show(); loadChannels(); });
                        } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
                    }).start();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void showChannelPostDialog() {
        if (currentChannelId == null) return;
        final String ch = currentChannelId;
        final EditText etText = new EditText(this);
        etText.setHint("Текст поста (можно только фото)");
        etText.setMinLines(3);
        etText.setGravity(Gravity.TOP);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 0);
        box.addView(etText);
        new AlertDialog.Builder(this)
                .setTitle("Запись в «" + currentChannelName + "»")
                .setView(box)
                .setPositiveButton("Опубликовать", (d, w) -> {
                    final String text = etText.getText().toString().trim();
                    final String img = pendingChannelImage;
                    if (text.isEmpty() && img == null) return;
                    pendingChannelImage = null;
                    tvChannelPhotoState.setVisibility(View.GONE);
                    new Thread(() -> {
                        try {
                            PikApi.publishChannelPost(ch, currentChannelName, text, img);
                            runOnUiThread(() -> { Toast.makeText(this, "Опубликовано", Toast.LENGTH_SHORT).show(); loadChannelPosts(); });
                        } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
                    }).start();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void pickImage(int code) {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        startActivityForResult(Intent.createChooser(intent, "Выберите фото"), code);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        new Thread(() -> {
            try {
                if (requestCode == REQ_WALL_PHOTO) {
                    pendingWallImage = PikApi.compressUriToBase64(this, uri, 900);
                    runOnUiThread(() -> { tvWallPhotoState.setText("Фото прикреплено"); tvWallPhotoState.setVisibility(View.VISIBLE); });
                } else if (requestCode == REQ_CHANNEL_PHOTO) {
                    pendingChannelImage = PikApi.compressUriToBase64(this, uri, 900);
                    runOnUiThread(() -> { tvChannelPhotoState.setText("Фото прикреплено к записи канала"); tvChannelPhotoState.setVisibility(View.VISIBLE); });
                } else if (requestCode == REQ_AVATAR_PHOTO) {
                    String b64 = PikApi.compressUriToBase64(this, uri, 320);
                    PikApi.updateAvatar(b64);
                    runOnUiThread(() -> { updateHeaderInfo(); Toast.makeText(this, "Аватар обновлён", Toast.LENGTH_SHORT).show(); });
                }
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка фото: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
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
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show()); }
        }).start();
    }

    private void loadChats() {
        new Thread(() -> {
            try {
                chats = PikApi.loadChats();
                List<String> rows = new ArrayList<>();
                for (PikApi.ChatItem c : chats) rows.add(c.title + "\n" + c.lastText);
                runOnUiThread(() -> lvDialogs.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows)));
            } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        }).start();
    }

    private void loadWall() {
        new Thread(() -> {
            try { List<PikApi.PostItem> posts = PikApi.loadMyWall(); runOnUiThread(() -> lvWall.setAdapter(new PostAdapter(posts))); }
            catch (Exception ignored) {}
        }).start();
    }

    private void loadRecs() {
        new Thread(() -> {
            try { List<PikApi.PostItem> posts = PikApi.loadRecommendations(); runOnUiThread(() -> lvRecs.setAdapter(new PostAdapter(posts))); }
            catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Ошибка ленты: " + e.getMessage(), Toast.LENGTH_SHORT).show()); }
        }).start();
    }

    private class PostAdapter extends ArrayAdapter<PikApi.PostItem> {
        PostAdapter(List<PikApi.PostItem> items) { super(MainActivity.this, 0, items); }
        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            final PikApi.PostItem p = getItem(position);
            LinearLayout card = new LinearLayout(MainActivity.this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundColor(0xFFFFFFFF);
            card.setPadding(24, 20, 24, 20);
            TextView tvAuthor = new TextView(MainActivity.this);
            tvAuthor.setText(p.authorTitle); tvAuthor.setTextColor(0xFF2A5885); tvAuthor.setTextSize(15);
            tvAuthor.setOnClickListener(v -> {
                if (p.isChannel && p.channelId != null && !p.channelId.isEmpty()) {
                    openChannel(p.channelId, p.channelName == null ? "" : p.channelName);
                } else if (p.authorId != null && !p.authorId.isEmpty()) {
                    openOtherProfile(p.authorId);
                }
            });
            card.addView(tvAuthor);
            if (p.text != null && !p.text.isEmpty()) {
                TextView tvBody = new TextView(MainActivity.this);
                tvBody.setText(p.text); tvBody.setTextColor(0xFF000000); tvBody.setTextSize(14); tvBody.setPadding(0, 8, 0, 8);
                card.addView(tvBody);
            }
            if (p.image != null && !p.image.isEmpty()) {
                Bitmap bmp = PikApi.decodeBase64Image(p.image);
                if (bmp != null) {
                    ImageView iv = new ImageView(MainActivity.this);
                    iv.setImageBitmap(bmp); iv.setAdjustViewBounds(true); iv.setMaxHeight(600);
                    card.addView(iv);
                }
            }
            if (p.isChannel && p.channelId != null && !p.channelId.isEmpty()) {
                card.setOnClickListener(v -> openChannel(p.channelId, p.channelName == null ? "" : p.channelName));
            }
            return card;
        }
    }
}
