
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
    private List<PikExtra.ChannelInfo> channels = new ArrayList<>();
    private ListView lvChannels;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_channels);

        lvChannels = findViewById(R.id.lvChannels);
        findViewById(R.id.btnChBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnChRefresh).setOnClickListener(v -> load());
        findViewById(R.id.btnChCreate).setOnClickListener(v -> create());

        lvChannels.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= channels.size()) return;
            openWall(channels.get(position).slug);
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
            String slug = null;
            Exception err = null;
            try {
                slug = PikExtra.createOrOpenChannel(raw);
            } catch (Exception e) {
                err = e;
            }
            final Exception e2 = err;
            final String s = slug;
            runOnUiThread(() -> {
                findViewById(R.id.btnChCreate).setEnabled(true);
                if (e2 != null) {
                    Toast.makeText(this, e2.getMessage(), Toast.LENGTH_SHORT).show();
                    return;
                }
                ((EditText) findViewById(R.id.etChannelName)).setText("");
                load();
                openWall(s);
            });
        }).start();
    }

    private void openWall(final String slug) {
        new Thread(() -> {
            Exception err = null;
            try {
                PikExtra.joinChannel(slug, slug);
            } catch (Exception e) {
                err = e;
            }
            final Exception e2 = err;
            runOnUiThread(() -> {
                if (e2 != null) {
                    Toast.makeText(this, e2.getMessage(), Toast.LENGTH_SHORT).show();
                    return;
                }
                Intent i = new Intent(this, WallActivity.class);
                i.putExtra("wallId", PikExtra.wallIdForChannel(slug));
                i.putExtra("title", slug);
                startActivity(i);
            });
        }).start();
    }

    private void load() {
        new Thread(() -> {
            Exception err = null;
            List<PikExtra.ChannelInfo> fresh = new ArrayList<>();
            try {
                fresh = PikExtra.loadChannels(50);
            } catch (Exception e) {
                err = e;
            }
            final Exception e2 = err;
            final List<PikExtra.ChannelInfo> toShow = fresh;
            runOnUiThread(() -> {
                if (e2 != null) {
                    Toast.makeText(this, "Не удалось загрузить каналы: " + e2.getMessage(), Toast.LENGTH_SHORT).show();
                    return;
                }
                channels = toShow;
                List<String> rows = new ArrayList<>();
                for (PikExtra.ChannelInfo c : channels) {
                    rows.add(c.title + "\nСтена канала");
                }
                if (rows.isEmpty()) rows.add("Каналов пока нет. Введите название сверху и создайте первый!");
                lvChannels.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows));
            });
        }).start();
    }
}
