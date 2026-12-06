package com.wrisknuk.wkontakte;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class FeedActivity extends AppCompatActivity {
    private Button btnBack, btnRefresh;
    private ListView lvFeed;
    private final List<String> feedItems = new ArrayList<>();
    private ArrayAdapter<String> adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_feed);
        btnBack = findViewById(R.id.btnBack);
        btnRefresh = findViewById(R.id.btnRefresh);
        lvFeed = findViewById(R.id.lvFeed);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, feedItems);
        lvFeed.setAdapter(adapter);
        btnBack.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        btnRefresh.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { loadFeed(); } });
        loadFeed();
    }

    private void loadFeed() {
        new Thread(new Runnable() {
            @Override public void run() {
                Map<String, PikApi.ChatItem> publicChats = new HashMap<>();
                for (PikApi.ChatItem c : PikApi.loadChats(FeedActivity.this)) {
                    if ("wall".equals(c.type) || "channel".equals(c.type)) publicChats.put(c.id, c);
                }
                List<PikApi.MessageItem> filtered = new ArrayList<>();
                for (PikApi.MessageItem m : PikApi.loadMessages(FeedActivity.this, null)) {
                    if (publicChats.containsKey(m.chatId)) filtered.add(m);
                }
                Collections.sort(filtered, new Comparator<PikApi.MessageItem>() {
                    @Override public int compare(PikApi.MessageItem o1, PikApi.MessageItem o2) {
                        return o2.createdAt.compareTo(o1.createdAt);
                    }
                });
                if (filtered.size() > 50) filtered = filtered.subList(0, 50);
                final List<String> lines = new ArrayList<>();
                for (PikApi.MessageItem m : filtered) {
                    PikApi.ChatItem src = publicChats.get(m.chatId);
                    String label = "";
                    if (src != null) {
                        label = "channel".equals(src.type) ? " [Канал: " + src.title + "]" : " [Стена]";
                    }
                    lines.add(m.authorName + label + " • " + PikApi.formatDisplayTime(m.createdAt) + "\n" + m.text);
                }
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        feedItems.clear();
                        feedItems.addAll(lines);
                        adapter.notifyDataSetChanged();
                    }
                });
            }
        }).start();
    }
}