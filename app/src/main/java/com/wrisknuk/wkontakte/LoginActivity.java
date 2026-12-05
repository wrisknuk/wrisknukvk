package com.wrisknuk.wkontakte;

import android.content.Intent;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;

public class LoginActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);

        EditText etEmail = findViewById(R.id.etEmail);
        EditText etPass = findViewById(R.id.etPass);
        EditText etName = findViewById(R.id.etName);
        EditText etUser = findViewById(R.id.etUsername);
        TextView tvErr = findViewById(R.id.tvLoginErr);

        findViewById(R.id.btnLogin).setOnClickListener(v -> {
            final String email = etEmail.getText().toString().trim();
            final String pass = etPass.getText().toString();
            new Thread(() -> {
                try {
                    PikApi.login(email, pass);
                    runOnUiThread(go);
                } catch (Exception e) {
                    runOnUiThread(() -> tvErr.setText(e.getMessage()));
                }
            }).start();
        });

        findViewById(R.id.btnRegister).setOnClickListener(v -> {
            final String email = etEmail.getText().toString().trim();
            final String pass = etPass.getText().toString();
            final String name = etName.getText().toString().trim();
            final String un = etUser.getText().toString().trim().replaceFirst("^@", "").toLowerCase();
            if (name.isEmpty()) { tvErr.setText("Введите имя"); return; }
            if (!un.matches("[a-zA-Z][a-zA-Z0-9_]{2,31}")) {
                tvErr.setText("Юзернейм: 3–32 символа, латиница, цифры и _, с буквы");
                return;
            }
            new Thread(() -> {
                try {
                    PikApi.register(email, pass, name, un);
                    runOnUiThread(go);
                } catch (Exception e) {
                    runOnUiThread(() -> tvErr.setText(e.getMessage()));
                }
            }).start();
        });
    }

    private final Runnable go = () -> {
        Toast.makeText(this, "Добро пожаловать!", Toast.LENGTH_SHORT).show();
        startActivity(new Intent(this, DialogsActivity.class));
        finish();
    };
}