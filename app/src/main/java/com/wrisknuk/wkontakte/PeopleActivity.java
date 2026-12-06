package com.wrisknuk.wkontakte;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;

public class PeopleActivity extends AppCompatActivity {
    private Button btnBack;
    private ListView lvPeople;
    private final List<PikApi.UserItem> usersList = new ArrayList<>();
    private final List<String> userTitles = new ArrayList<>();
    private ArrayAdapter<String> adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_people);
        btnBack = findViewById(R.id.btnBack);
        lvPeople = findViewById(R.id.lvPeople);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, userTitles);
        lvPeople.setAdapter(adapter);
        btnBack.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        lvPeople.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < usersList.size()) openChatWithUser(usersList.get(position));
            }
        });
        loadPeople();
    }

    private void loadPeople() {
        final String myUid = PikApi.getUid(this);
        new Thread(new Runnable() {
            @Override public void run() {
                final List<PikApi.UserItem> filtered = new ArrayList<>();
                final List<String> titles = new ArrayList<>();
                for (PikApi.UserItem u : PikApi.loadUsers(PeopleActivity.this)) {
                    if (!u.uid.equals(myUid)) {
                        filtered.add(u);
                        String dn = u.name.isEmpty() ? u.username : u.name;
                        String sp = u.status.isEmpty() ? "" : "\n" + u.status;
                        titles.add(dn + " (@" + u.username + ")" + sp);
                    }
                }
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        usersList.clear();
                        userTitles.clear();
                        usersList.addAll(filtered);
                        userTitles.addAll(titles);
                        adapter.notifyDataSetChanged();
                    }
                });
            }
        }).start();
    }

    private void openChatWithUser(final PikApi.UserItem target) {
        new Thread(new Runnable() {
            @Override public void run() {
                final String chatId = PikApi.getOrCreateDmChat(PeopleActivity.this, target.uid);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (chatId != null) {
                            Intent i = new Intent(PeopleActivity.this, ChatActivity.class);
                            i.putExtra("chatId", chatId);
                            i.putExtra("title", target.name.isEmpty() ? target.username : target.name);
                            startActivity(i);
                        } else {
                            Toast.makeText(PeopleActivity.this, "Ошибка открытия чата", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }).start();
    }
}