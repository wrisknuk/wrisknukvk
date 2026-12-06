package com.wrisknuk.wkontakte;

import android.content.Intent;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;

public class LoginActivity extends AppCompatActivity {

    // Firebase требует email-формат, а в Pik вход по юзернейму.
    // Поэтому служебный домен подставляется автоматически, пользователь его не видит.
    private static final String LOGIN_DOMAIN = "@pik.local";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);

        // Поле etEmail в макете — это теперь ЮЗЕРНЕЙМ (см. activity_login.xml)
        EditText etUser = findViewById(R.id.etEmail);
        EditText etPass = findViewById(R.id.etPass);
        EditText etName = findViewById(R.id.etName);
        EditText etRegUser = findViewById(R.id.etUsername);
        TextView tvErr = findViewById(R.id.tvLoginErr);

        findViewById(R.id.btnLogin).setOnClickListener(v -> {
            final String un = etUser.getText().toString().trim().replaceFirst("^@", "").toLowerCase();
            final String pass = etPass.getText().toString();
            if (un.isEmpty()) { tvErr.setText("Введите юзернейм"); return; }
            new Thread(() -> {
                try {
                    PikApi.login(un + LOGIN_DOMAIN, pass);
                    runOnUiThread(go);
                } catch (Exception e) {
                    runOnUiThread(() -> tvErr.setText(e.getMessage()));
                }
            }).start();
        });

        findViewById(R.id.btnRegister).setOnClickListener(v -> {
            final String name = etName.getText().toString().trim();
            final String un = etRegUser.getText().toString().trim().replaceFirst("^@", "").toLowerCase();
            final String pass = etPass.getText().toString();
            if (name.isEmpty()) { tvErr.setText("Введите имя"); return; }
            if (!un.matches("[a-zA-Z][a-zA-Z0-9_]{2,31}")) {
                tvErr.setText("Юзернейм: 3–32 символа, латиница, цифры и _, с буквы");
                return;
            }
            new Thread(() -> {
                try {
                    PikApi.register(un + LOGIN_DOMAIN, pass, name, un);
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
