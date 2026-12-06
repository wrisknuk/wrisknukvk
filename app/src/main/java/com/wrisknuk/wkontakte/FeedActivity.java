package com.wrisknuk.wkontakte;

import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;

public class FeedActivity extends AppCompatActivity {
    private final List<String> rows = new ArrayList<>();
    private ArrayAdapter<String> adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_feed);

        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows);
        ((ListView) findViewById(R.id.lvFeed)).setAdapter(adapter);

        findViewById(R.id.btnFeedBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnFeedRefresh).setOnClickListener(v -> load());
        load();
    }

    private void load() {
        new Thread(() -> {
            Exception err = null;
            List<String> nextRows = new ArrayList<>();
            try {
                List<PikApi.PostItem> posts = PikApi.loadFeed();
                for (PikApi.PostItem p : posts) {
                    String author = p.authorName.isEmpty() ? "Кто-то" : p.authorName;
                    String time = p.createdAt.isEmpty() ? "" : "  " + p.createdAt.substring(0, Math.min(10, p.createdAt.length()));
                    nextRows.add(author + time + ":\n" + p.text);
                }
            } catch (Exception e) {
                err = e;
            }
            final Exception e2 = err;
            final List<String> toShow = nextRows;
            runOnUiThread(() -> {
                if (e2 != null) {
                    Toast.makeText(this, "Не удалось загрузить ленту: " + e2.getMessage(), Toast.LENGTH_SHORT).show();
                    return;
                }
                rows.clear();
                rows.addAll(toShow);
                if (rows.isEmpty()) rows.add("Пока тихо. Напиши что-нибудь на стене или в канале");
                adapter.notifyDataSetChanged();
            });
        }).start();
    }
}
