package com.wrisknuk.wkontakte;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class WallActivity extends AppCompatActivity {
    private TextView tvWallTitle;
    private Button btnBack, btnPublish;
    private EditText etPostText;
    private ListView lvPosts;
    private String chatId;
    private final List<String> postLines = new ArrayList<>();
    private ArrayAdapter<String> adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wall);
        tvWallTitle = findViewById(R.id.tvWallTitle);
        btnBack = findViewById(R.id.btnBack);
        etPostText = findViewById(R.id.etPostText);
        btnPublish = findViewById(R.id.btnPublish);
        lvPosts = findViewById(R.id.lvPosts);
        chatId = getIntent().getStringExtra("chatId");
        if (chatId == null || chatId.isEmpty()) chatId = "wall_" + PikApi.getUid(this);
        String title = getIntent().getStringExtra("title");
        tvWallTitle.setText(title != null && !title.isEmpty() ? title : "Стена");
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, postLines);
        lvPosts.setAdapter(adapter);
        btnBack.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        btnPublish.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { publishPost(); } });
        ensureWallExistsAndLoad();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadPosts();
    }

    private void ensureWallExistsAndLoad() {
        final String myUid = PikApi.getUid(this);
        new Thread(new Runnable() {
            @Override public void run() {
                if (chatId.equals("wall_" + myUid)) {
                    JSONObject existing = PikApi.getDocumentFields(WallActivity.this, "chats/" + chatId);
                    if (existing == null) {
                        List<String> parts = new ArrayList<>();
                        parts.add(myUid);
                        JSONObject fields = new JSONObject();
                        try {
                            fields.put("type", PikApi.wrapString("wall"));
                            fields.put("title", PikApi.wrapString("Стена " + PikApi.getUsername(WallActivity.this)));
                            fields.put("participants", PikApi.wrapStringArray(parts));
                        } catch (Exception ignored) {}
                        PikApi.setDocument(WallActivity.this, "chats/" + chatId, fields);
                    }
                }
                loadPosts();
            }
        }).start();
    }

    private void loadPosts() {
        new Thread(new Runnable() {
            @Override public void run() {
                List<PikApi.MessageItem> msgs = PikApi.loadMessages(WallActivity.this, chatId);
                Collections.reverse(msgs);
                final List<String> lines = new ArrayList<>();
                for (PikApi.MessageItem m : msgs) {
                    lines.add(m.authorName + " • " + PikApi.formatDisplayTime(m.createdAt) + "\n" + m.text);
                }
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        postLines.clear();
                        postLines.addAll(lines);
                        adapter.notifyDataSetChanged();
                    }
                });
            }
        }).start();
    }

    private void publishPost() {
        final String text = etPostText.getText().toString().trim();
        if (text.isEmpty()) return;
        btnPublish.setEnabled(false);
        new Thread(new Runnable() {
            @Override public void run() {
                final boolean ok = PikApi.sendMessage(WallActivity.this, chatId, text);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        btnPublish.setEnabled(true);
                        if (ok) {
                            etPostText.setText("");
                            loadPosts();
                        } else {
                            Toast.makeText(WallActivity.this, "Ошибка публикации", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }).start();
    }
}