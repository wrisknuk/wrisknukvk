package com.wrisknuk.wkontakte;

import android.content.Intent;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;

public class ChannelsActivity extends AppCompatActivity {
    private List<PikApi.ChannelInfo> channels = new ArrayList<>();
    private final List<String> rows = new ArrayList<>();
    private ArrayAdapter<String> adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_channels);

        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows);
        ((ListView) findViewById(R.id.lvChannels)).setAdapter(adapter);

        findViewById(R.id.btnChBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnChRefresh).setOnClickListener(v -> load());
        findViewById(R.id.btnChCreate).setOnClickListener(v -> create());

        ((ListView) findViewById(R.id.lvChannels)).setOnItemClickListener((parent, view, position, id) -> {
            if (position >= channels.size()) return;
            PikApi.ChannelInfo ch = channels.get(position);
            Intent i = new Intent(this, WallActivity.class);
            i.putExtra("wallId", ch.id);
            i.putExtra("title", ch.title);
            startActivity(i);
        });

        load();
    }

    private void create() {
        final String raw = ((EditText) findViewById(R.id.etChannelName)).getText().toString().trim();
        if (raw.isEmpty()) {
            Toast.makeText(this, "Введите название канала", Toast.LENGTH_SHORT).show();
            return;
        }
        findViewById(R.id.btnChCreate).setEnabled(false);
        new Thread(() -> {
            String channelId = null;
            Exception err = null;
            try {
                channelId = PikApi.createOrOpenChannel(raw);
            } catch (Exception e) {
                err = e;
            }
            final Exception e2 = err;
            final String cid = channelId;
            runOnUiThread(() -> {
                findViewById(R.id.btnChCreate).setEnabled(true);
                if (e2 != null) {
                    Toast.makeText(this, e2.getMessage(), Toast.LENGTH_SHORT).show();
                    return;
                }
                ((EditText) findViewById(R.id.etChannelName)).setText("");
                load();
                Intent i = new Intent(this, WallActivity.class);
                i.putExtra("wallId", cid);
                i.putExtra("title", raw.trim());
                startActivity(i);
            });
        }).start();
    }

    private void load() {
        new Thread(() -> {
            Exception err = null;
            List<PikApi.ChannelInfo> fresh = new ArrayList<>();
            try {
                fresh = PikApi.loadChannels();
            } catch (Exception e) {
                err = e;
            }
            final Exception e2 = err;
            final List<PikApi.ChannelInfo> toShow = fresh;
            runOnUiThread(() -> {
                if (e2 != null) {
                    Toast.makeText(this, "Не удалось загрузить каналы: " + e2.getMessage(), Toast.LENGTH_SHORT).show();
                    return;
                }
                channels = toShow;
                rows.clear();
                for (PikApi.ChannelInfo c : channels) {
                    rows.add(c.title + "\n" + c.lastPost);
                }
                if (rows.isEmpty()) rows.add("Каналов пока нет. Введите название сверху и нажмите Создать");
                adapter.notifyDataSetChanged();
            });
        }).start();
    }
}