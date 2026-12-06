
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
    private List<PikExtra.PostInfo> posts = new ArrayList<>();
    private ListView lvWall;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wall);

        wallId = getIntent().getStringExtra("wallId");
        String title = getIntent().getStringExtra("title");
        ((TextView) findViewById(R.id.tvWallTitle)).setText(title == null ? "Стена" : title);

        lvWall = findViewById(R.id.lvWall);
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
                PikExtra.postToWall(wallId, text);
                runOnUiThread(() -> ((EditText) findViewById(R.id.etWallPost)).setText(""));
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
                load();
            });
        }).start();
    }

    private void load() {
        new Thread(() -> {
            Exception err = null;
            List<PikExtra.PostInfo> fresh = new ArrayList<>();
            try {
                fresh = PikExtra.loadWall(wallId, 50);
            } catch (Exception e) {
                err = e;
            }
            final Exception e2 = err;
            final List<PikExtra.PostInfo> toShow = fresh;
            runOnUiThread(() -> {
                if (e2 != null) {
                    Toast.makeText(this, "Не удалось загрузить стену: " + e2.getMessage(), Toast.LENGTH_SHORT).show();
                    return;
                }
                posts = toShow;
                List<String> rows = new ArrayList<>();
                for (PikExtra.PostInfo p : posts) {
                    rows.add(p.author + "\n" + p.text);
                }
                if (rows.isEmpty()) rows.add("Пока пусто. Напишите первую запись внизу!");
                lvWall.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows));
            });
        }).start();
    }
}
