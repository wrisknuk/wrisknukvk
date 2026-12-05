package com.wrisknuk.wkontakte;

import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;

public class CreateChannelActivity extends AppCompatActivity {
    private static final int PICK_IMAGE = 2001;

    private String pendingAvatar = null;
    private ImageView ivAvatar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_create_channel);

        EditText etName = findViewById(R.id.etChannelName);
        EditText etHandle = findViewById(R.id.etChannelHandle);
        EditText etAbout = findViewById(R.id.etChannelAbout);
        TextView tvErr = findViewById(R.id.tvChannelErr);
        Button btnCreate = findViewById(R.id.btnCreateChannel);
        ivAvatar = findViewById(R.id.ivChannelAvatar);

        findViewById(R.id.btnChannelBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnPickAvatar).setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(i, "Выбрать фото"), PICK_IMAGE);
        });

        btnCreate.setOnClickListener(v -> {
            final String name = etName.getText().toString();
            final String handle = etHandle.getText().toString();
            final String about = etAbout.getText().toString();
            final String avatar = pendingAvatar;
            new Thread(() -> {
                try {
                    String chatId = ChannelApi.createChannel(name, handle, about, avatar);
                    runOnUiThread(() -> {
                        Toast.makeText(this, "Канал создан", Toast.LENGTH_SHORT).show();
                        Intent i = new Intent(this, ChatActivity.class);
                        i.putExtra("chatId", chatId);
                        i.putExtra("chatTitle", name.trim());
                        startActivity(i);
                        finish();
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> tvErr.setText(e.getMessage()));
                }
            }).start();
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_IMAGE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            new Thread(() -> {
                try {
                    pendingAvatar = WallApi.makeImageDataUrlSquare(this, uri, 256);
                    final Bitmap bmp = WallApi.decodeDataUrl(pendingAvatar);
                    runOnUiThread(() -> {
                        if (bmp != null) ivAvatar.setImageBitmap(bmp);
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }).start();
        }
    }
}
