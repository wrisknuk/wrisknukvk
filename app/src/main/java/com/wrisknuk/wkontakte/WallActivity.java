package com.wrisknuk.wkontakte;

import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;

public class WallActivity extends AppCompatActivity {
    private ListView lvWall;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wall);

        boolean myWall = "my".equals(getIntent().getStringExtra("mode"));
        lvWall = findViewById(R.id.lvWall);

        ((TextView) findViewById(R.id.tvWallTitle)).setText(myWall ? "Моя стена" : "Рекомендации");

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnReloadWall).setOnClickListener(v -> load());

        load();
    }

    private void load() {
        new Thread(() -> {
            try {
                boolean myWall = "my".equals(getIntent().getStringExtra("mode"));
                final List<WallApi.WallPost> posts = myWall ? WallApi.loadMyWall() : WallApi.loadRecommendations();
                runOnUiThread(() -> {
                    if (posts.isEmpty()) {
                        List<String> empty = new ArrayList<>();
                        empty.add("Пока пусто");
                        lvWall.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, empty));
                    } else {
                        lvWall.setAdapter(new WallAdapter(posts));
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }
}