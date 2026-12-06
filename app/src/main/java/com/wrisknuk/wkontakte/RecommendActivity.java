package com.wrisknuk.wkontakte;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;

public class RecommendActivity extends AppCompatActivity {
    private Button btnBack;
    private ListView lvRecommend;
    private final List<PikApi.UserItem> usersList = new ArrayList<>();
    private final List<String> titles = new ArrayList<>();
    private ArrayAdapter<String> adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_people);
        btnBack = findViewById(R.id.btnBack);
        lvRecommend = findViewById(R.id.lvPeople);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, titles);
        lvRecommend.setAdapter(adapter);
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        lvRecommend.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < usersList.size()) openChat(usersList.get(position));
            }
        });
        load();
    }

    private void load() {
        final String myUid = PikApi.getUid(this);
        new Thread(new Runnable() {
            @Override public void run() {
                final List<PikApi.UserItem> list = new ArrayList<>();
                final List<String> lines = new ArrayList<>();
                for (PikApi.UserItem u : PikApi.loadUsers(RecommendActivity.this)) {
                    if (!u.uid.equals(myUid)) {
                        list.add(u);
                        String dn = u.name.isEmpty() ? u.username : u.name;
                        String sp = u.status.isEmpty() ? "" : "\n" + u.status;
                        lines.add(dn + " (@" + u.username + ")" + sp);
                    }
                }
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        usersList.clear();
                        titles.clear();
                        usersList.addAll(list);
                        titles.addAll(lines);
                        adapter.notifyDataSetChanged();
                    }
                });
            }
        }).start();
    }

    private void openChat(final PikApi.UserItem target) {
        new Thread(new Runnable() {
            @Override public void run() {
                final String chatId = PikApi.getOrCreateDmChat(RecommendActivity.this, target.uid);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (chatId != null) {
                            Intent i = new Intent(RecommendActivity.this, ChatActivity.class);
                            i.putExtra("chatId", chatId);
                            i.putExtra("title", target.name.isEmpty() ? target.username : target.name);
                            startActivity(i);
                        }
                    }
                });
            }
        }).start();
    }
}
