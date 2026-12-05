package com.wrisknuk.wkontakte;

import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;

public class ProfileActivity extends AppCompatActivity {
    private static final int PICK_IMAGE = 1001;

    private EditText etName, etUsername, etStatus;
    private TextView tvErr;
    private ImageView ivAvatar;
    private ListView lvMyWall;
    private String pendingAvatar;
    private String pickedUsername;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profile);

        etName = findViewById(R.id.etProfileName);
        etUsername = findViewById(R.id.etProfileUsername);
        etStatus = findViewById(R.id.etProfileStatus);
        tvErr = findViewById(R.id.tvProfileErr);
        ivAvatar = findViewById(R.id.ivProfileAvatar);
        lvMyWall = findViewById(R.id.lvMyWall);

        etName.setText(PikApi.myName);
        etUsername.setText("@" + PikApi.myUsername);
        etStatus.setText(PikApi.myStatus == null ? "" : PikApi.myStatus);
        pendingAvatar = PikApi.myAvatar;
        pickedUsername = PikApi.myUsername;
        drawAvatar();

        findViewById(R.id.btnProfileBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnPickAvatar).setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(i, "Выбрать фото"), PICK_IMAGE);
        });
        findViewById(R.id.btnReloadMyWall).setOnClickListener(v -> load());
        findViewById(R.id.btnPost).setOnClickListener(v -> {
            String text = ((android.widget.EditText) findViewById(R.id.etProfilePost)).getText().toString();
            new Thread(() -> {
                try {
                    WallApi.createPost(text, null);
                    runOnUiThread(() -> {
                        ((android.widget.EditText) findViewById(R.id.etProfilePost)).setText("");
                        load();
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }).start();
        });
        findViewById(R.id.btnProfileSave).setOnClickListener(v -> {
            final String name = etName.getText().toString();
            final String un = etUsername.getText().toString();
            final String st = etStatus.getText().toString();
            final String av = pendingAvatar;
            new Thread(() -> {
                try {
                    String target = un.trim().replaceFirst("^@", "").toLowerCase();
                    if (!target.equals(pickedUsername)) {
                        ProfileApi.changeUsername(target);
                        pickedUsername = target;
                    }
                    ProfileApi.saveProfile(name, av, st);
                    PikApi.myStatus = st.trim();
                    runOnUiThread(() -> {
                        Toast.makeText(this, "Профиль обновлён", Toast.LENGTH_SHORT).show();
                        load();
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> tvErr.setText(e.getMessage()));
                }
            }).start();
        });

        load();
    }

    private void drawAvatar() {
        Bitmap bmp = WallApi.decodeDataUrl(pendingAvatar);
        if (bmp != null) ivAvatar.setImageBitmap(bmp);
        else ivAvatar.setImageResource(android.R.drawable.ic_menu_myplaces);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_IMAGE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            new Thread(() -> {
                try {
                    pendingAvatar = WallApi.makeImageDataUrlSquare(this, uri, 256);
                    runOnUiThread(this::drawAvatar);
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }).start();
        }
    }

    private void load() {
        new Thread(() -> {
            try {
                final List<WallApi.WallPost> posts = WallApi.loadMyWall();
                runOnUiThread(() -> {
                    if (posts.isEmpty()) {
                        List<String> empty = new ArrayList<>();
                        empty.add("На вашей стене пока пусто. Напишите первую запись!");
                        lvMyWall.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, empty));
                    } else {
                        lvMyWall.setAdapter(new WallAdapter(posts));
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }
}