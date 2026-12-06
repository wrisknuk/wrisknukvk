package com.wrisknuk.wkontakte;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;

public class ProfileActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profile);

        TextView tvUsername = findViewById(R.id.tvProfileUsername);
        final EditText etName = findViewById(R.id.etProfileName);
        final EditText etStatus = findViewById(R.id.etProfileStatus);

        tvUsername.setText("@" + PikApi.myUsername);
        etName.setText(PikApi.myName == null ? "" : PikApi.myName);
        etStatus.setText(PikApi.myStatus == null ? "" : PikApi.myStatus);

        findViewById(R.id.btnProfileBack).setOnClickListener(v -> finish());

        findViewById(R.id.btnSaveProfile).setOnClickListener(v -> {
            final String name = etName.getText().toString().trim();
            final String status = etStatus.getText().toString().trim();
            if (name.isEmpty()) {
                Toast.makeText(this, "Имя не может быть пустым", Toast.LENGTH_SHORT).show();
                return;
            }
            findViewById(R.id.btnSaveProfile).setEnabled(false);
            new Thread(() -> {
                Exception err = null;
                try {
                    PikApi.updateProfile(name, status);
                } catch (Exception e) {
                    err = e;
                }
                final Exception e2 = err;
                runOnUiThread(() -> {
                    findViewById(R.id.btnSaveProfile).setEnabled(true);
                    if (e2 != null) {
                        Toast.makeText(this, e2.getMessage(), Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show();
                    }
                });
            }).start();
        });

        findViewById(R.id.btnOpenMyWall).setOnClickListener(v -> {
            Intent i = new Intent(this, WallActivity.class);
            i.putExtra("wallId", PikApi.myUid);
            i.putExtra("title", "Моя стена");
            startActivity(i);
        });

        findViewById(R.id.btnLogout).setOnClickListener(v -> {
            PikApi.logout();
            SharedPreferences prefs = getSharedPreferences("wk_auth", MODE_PRIVATE);
            prefs.edit().clear().apply();
            startActivity(new Intent(this, LoginActivity.class));
            finish();
        });
    }
}