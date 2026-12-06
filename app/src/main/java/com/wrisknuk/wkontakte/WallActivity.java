package com.wrisknuk.wkontakte;

import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;

public class WallActivity extends AppCompatActivity {
    private String wallId;
    private final List<String> rows = new ArrayList<>();
    private ArrayAdapter<String> adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wall);

        wallId = getIntent().getStringExtra("wallId");
        String title = getIntent().getStringExtra("title");
        ((TextView) findViewById(R.id.tvWallTitle)).setText(title == null ? "Стена" : title);

        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows);
        ((ListView) findViewById(R.id.lvWall)).setAdapter(adapter);

        findViewById(R.id.btnWallBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnWallRefresh).setOnClickListener(v -> load());
        findViewById(R.id.btnWallPost).setOnClickListener(v -> send());
        load();
    }

    private void send() {
        final String text = ((EditText) findViewById(R.id.etWallPost)).getText().toString().trim();
        if (text.isEmpty()) return;
        findViewById(R.id.btnWallPost).setEnabled(false);
        new Thread(() -> {
            Exception err = null;
            try {
                PikApi.publishWallPost(wallId, text);
            } catch (Exception e) {
                err = e;
            }
            final Exception e2 = err;
            runOnUiThread(() -> {
                findViewById(R.id.btnWallPost).setEnabled(true);
                if (e2 != null) {
                    Toast.makeText(this, e2.getMessage(), Toast.LENGTH_SHORT).show();
                    return;
                }
                ((EditText) findViewById(R.id.etWallPost)).setText("");
                load();
            });
        }).start();
    }

    private void load() {
        new Thread(() -> {
            Exception err = null;
            List<String> nextRows = new ArrayList<>();
            try {
                List<PikApi.PostItem> posts = PikApi.loadWallPosts(wallId);
                for (PikApi.PostItem p : posts) {
                    nextRows.add(p.authorName + ":\n" + p.text);
                }
            } catch (Exception e) {
                err = e;
            }
            final Exception e2 = err;
            final List<String> toShow = nextRows;
            runOnUiThread(() -> {
                if (e2 != null) {
                    Toast.makeText(this, "Не удалось загрузить стену: " + e2.getMessage(), Toast.LENGTH_SHORT).show();
                    return;
                }
                rows.clear();
                rows.addAll(toShow);
                if (rows.isEmpty()) rows.add("Записей пока нет");
                adapter.notifyDataSetChanged();
            });
        }).start();
    }
}