package com.wrisknuk.wkontakte;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;

public class ChannelsActivity extends AppCompatActivity {
    private Button btnBack, btnCreateChannel;
    private EditText etChannelTitle;
    private ListView lvChannels;
    private final List<PikApi.ChatItem> channelsList = new ArrayList<>();
    private final List<String> channelTitles = new ArrayList<>();
    private ArrayAdapter<String> adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_channels);
        btnBack = findViewById(R.id.btnBack);
        etChannelTitle = findViewById(R.id.etChannelTitle);
        btnCreateChannel = findViewById(R.id.btnCreateChannel);
        lvChannels = findViewById(R.id.lvChannels);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, channelTitles);
        lvChannels.setAdapter(adapter);
        btnBack.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        btnCreateChannel.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { createChannel(); } });
        lvChannels.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < channelsList.size()) {
                    PikApi.ChatItem ch = channelsList.get(position);
                    Intent i = new Intent(ChannelsActivity.this, WallActivity.class);
                    i.putExtra("chatId", ch.id);
                    i.putExtra("title", ch.title);
                    startActivity(i);
                }
            }
        });
        loadChannels();
    }

    private void loadChannels() {
        new Thread(new Runnable() {
            @Override public void run() {
                final List<PikApi.ChatItem> list = PikApi.loadChannels(ChannelsActivity.this);
                final List<String> titles = new ArrayList<>();
                for (PikApi.ChatItem c : list) titles.add(c.title.isEmpty() ? c.id : c.title);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        channelsList.clear();
                        channelTitles.clear();
                        channelsList.addAll(list);
                        channelTitles.addAll(titles);
                        adapter.notifyDataSetChanged();
                    }
                });
            }
        }).start();
    }

    private void createChannel() {
        final String title = etChannelTitle.getText().toString().trim();
        if (title.isEmpty()) return;
        btnCreateChannel.setEnabled(false);
        new Thread(new Runnable() {
            @Override public void run() {
                final String chatId = PikApi.createChannel(ChannelsActivity.this, title);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        btnCreateChannel.setEnabled(true);
                        if (chatId != null) {
                            etChannelTitle.setText("");
                            loadChannels();
                            Toast.makeText(ChannelsActivity.this, "Канал создан", Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(ChannelsActivity.this, "Ошибка создания", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }).start();
    }
}