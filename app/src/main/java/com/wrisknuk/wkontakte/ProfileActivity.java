
package com.wrisknuk.wkontakte;

import android.content.Intent;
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
        EditText etName = findViewById(R.id.etProfileName);
        EditText etStatus = findViewById(R.id.etProfileStatus);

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
                try {
                    PikExtra.updateProfile(name, status);
                    runOnUiThread(() -> {
                        findViewById(R.id.btnSaveProfile).setEnabled(true);
                        Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show();
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        findViewById(R.id.btnSaveProfile).setEnabled(true);
                        Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show();
                    });
                }
            }).start();
        });

        findViewById(R.id.btnLogout).setOnClickListener(v -> {
            PikApi.idToken = "";
            PikApi.refreshToken = "";
            PikApi.myUid = "";
            PikApi.myUsername = "";
            PikApi.myName = "";
            PikApi.myStatus = "";
            startActivity(new Intent(this, LoginActivity.class));
            finish();
        });
    }
}
