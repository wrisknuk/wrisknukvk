package com.wrisknuk.wkontakte;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import org.json.JSONObject;

public class ProfileActivity extends AppCompatActivity {
    private Button btnBack, btnSave, btnLogout;
    private TextView tvUsernameInfo;
    private EditText etName, etStatus;
    private String currentUsername = "";
    private String currentEmail = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profile);
        btnBack = findViewById(R.id.btnBack);
        tvUsernameInfo = findViewById(R.id.tvUsernameInfo);
        etName = findViewById(R.id.etName);
        etStatus = findViewById(R.id.etStatus);
        btnSave = findViewById(R.id.btnSave);
        btnLogout = findViewById(R.id.btnLogout);
        currentUsername = PikApi.getUsername(this);
        currentEmail = currentUsername + PikApi.LOGIN_DOMAIN;
        tvUsernameInfo.setText("@" + currentUsername + " (" + currentEmail + ")");
        btnBack.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        btnSave.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { saveProfile(); } });
        btnLogout.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                PikApi.clearSession(ProfileActivity.this);
                Intent i = new Intent(ProfileActivity.this, LoginActivity.class);
                i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(i);
                finish();
            }
        });
        loadProfile();
    }

    private void loadProfile() {
        final String uid = PikApi.getUid(this);
        new Thread(new Runnable() {
            @Override public void run() {
                final JSONObject fields = PikApi.getDocumentFields(ProfileActivity.this, "users/" + uid);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (fields != null) {
                            String uname = PikApi.extractString(fields, "username");
                            String email = PikApi.extractString(fields, "email");
                            String name = PikApi.extractString(fields, "name");
                            String status = PikApi.extractString(fields, "status");
                            if (!uname.isEmpty()) currentUsername = uname;
                            if (!email.isEmpty()) currentEmail = email;
                            tvUsernameInfo.setText("@" + currentUsername + " (" + currentEmail + ")");
                            etName.setText(name);
                            etStatus.setText(status);
                        }
                    }
                });
            }
        }).start();
    }

    private void saveProfile() {
        final String name = etName.getText().toString().trim();
        final String status = etStatus.getText().toString().trim();
        final String uid = PikApi.getUid(this);
        btnSave.setEnabled(false);
        new Thread(new Runnable() {
            @Override public void run() {
                JSONObject fields = new JSONObject();
                try {
                    fields.put("username", PikApi.wrapString(currentUsername));
                    fields.put("email", PikApi.wrapString(currentEmail));
                    fields.put("name", PikApi.wrapString(name.isEmpty() ? currentUsername : name));
                    fields.put("status", PikApi.wrapString(status));
                } catch (Exception ignored) {}
                final boolean ok = PikApi.setDocument(ProfileActivity.this, "users/" + uid, fields);
                if (ok) {
                    PikApi.getPrefs(ProfileActivity.this).edit()
                            .putString("displayName", name.isEmpty() ? currentUsername : name).apply();
                }
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        btnSave.setEnabled(true);
                        Toast.makeText(ProfileActivity.this,
                                ok ? "Профиль сохранён" : "Ошибка сохранения",
                                Toast.LENGTH_SHORT).show();
                    }
                });
            }
        }).start();
    }
}