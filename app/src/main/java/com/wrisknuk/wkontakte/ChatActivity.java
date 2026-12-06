package com.wrisknuk.wkontakte;

import android.os.Bundle;
import android.os.Handler;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;

public class ChatActivity extends AppCompatActivity {
    private String chatId;
    private ListView lvMessages;
    private EditText etMessage;
    private final List<String> rows = new ArrayList<>();
    private ArrayAdapter<String> adapter;
    private boolean isLoading = false;

    private final Handler handler = new Handler();
    private final Runnable poller = new Runnable() {
        @Override
        public void run() {
            refreshMessages(false);
            handler.postDelayed(this, 4000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        chatId = getIntent().getStringExtra("chatId");
        String title = getIntent().getStringExtra("chatTitle");
        ((TextView) findViewById(R.id.tvChatTitle)).setText(title);

        lvMessages = findViewById(R.id.lvMessages);
        etMessage = findViewById(R.id.etMessage);

        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows);
        lvMessages.setAdapter(adapter);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnReloadChat).setOnClickListener(v -> refreshMessages(true));
        findViewById(R.id.btnSend).setOnClickListener(v -> send());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshMessages(true);
        handler.postDelayed(poller, 4000);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(poller);
    }

    private void refreshMessages(final boolean scrollDown) {
        if (isLoading) return;
        isLoading = true;
        new Thread(() -> {
            Exception err = null;
            List<String> nextRows = new ArrayList<>();
            try {
                List<PikApi.MsgItem> list = PikApi.loadMessages(chatId);
                for (PikApi.MsgItem m : list) {
                    nextRows.add((m.mine ? "Вы: " : "Собеседник: ") + m.text);
                }
            } catch (Exception e) {
                err = e;
            }
            final Exception e2 = err;
            final List<String> toShow = nextRows;
            runOnUiThread(() -> {
                isLoading = false;
                if (e2 != null) return;
                boolean changed = toShow.size() != rows.size();
                rows.clear();
                rows.addAll(toShow);
                adapter.notifyDataSetChanged();
                if ((scrollDown || changed) && !rows.isEmpty()) {
                    lvMessages.setSelection(rows.size() - 1);
                }
            });
        }).start();
    }

    private void send() {
        String text = etMessage.getText().toString().trim();
        if (text.isEmpty()) return;
        etMessage.setText("");
        new Thread(() -> {
            Exception err = null;
            try {
                PikApi.sendMessage(chatId, text);
            } catch (Exception e) {
                err = e;
            }
            final Exception e2 = err;
            runOnUiThread(() -> {
                if (e2 != null) {
                    Toast.makeText(this, "Ошибка: " + e2.getMessage(), Toast.LENGTH_SHORT).show();
                    return;
                }
                refreshMessages(true);
            });
        }).start();
    }
}