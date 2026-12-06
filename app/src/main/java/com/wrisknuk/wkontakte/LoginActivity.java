package com.wrisknuk.wkontakte;

import android.content.Intent;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;

public class LoginActivity extends AppCompatActivity {

    // Служебный домен для регистрации по юзернейму (Firebase требует email-формат).
    private static final String LOGIN_DOMAIN = "@pik.local";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);

        // etEmail — это поле входа: можно юзернейм, можно тот же адрес, что был в первой версии
        EditText etUser = findViewById(R.id.etEmail);
        EditText etPass = findViewById(R.id.etPass);
        EditText etName = findViewById(R.id.etName);
        EditText etRegUser = findViewById(R.id.etUsername);
        TextView tvErr = findViewById(R.id.tvLoginErr);

        findViewById(R.id.btnLogin).setOnClickListener(v -> {
            final String raw = etUser.getText().toString().trim();
            final String un = raw.replaceFirst("^@", "").toLowerCase();
            final String pass = etPass.getText().toString();
            if (un.isEmpty()) { tvErr.setText("Введите юзернейм"); return; }

            // Варианты идентификатора: как ввели, и юзернейм со служебным доменом
            List<String> candidates = new ArrayList<>();
            if (raw.contains("@")) {
                candidates.add(raw);                 // как в первой версии — шлём как есть
                candidates.add(un + LOGIN_DOMAIN);   // запасной вариант
            } else {
                candidates.add(un + LOGIN_DOMAIN);   // новая схема регистрации
                candidates.add(raw);                 // на случай старой учётки
            }

            new Thread(() -> {
                Exception last = null;
                for (String cand : candidates) {
                    try {
                        PikApi.login(cand, pass);
                        runOnUiThread(go);
                        return;
                    } catch (Exception e) {
                        last = e;
                        String m = e.getMessage() == null ? "" : e.getMessage();
                        // Не нашли аккаунт — пробуем следующий вариант
                        if (m.contains("EMAIL_NOT_FOUND") || m.contains("INVALID_LOGIN_CREDENTIALS")
                                || m.contains("INVALID_EMAIL") || m.contains("EMAIL_INVALID")) {
                            continue;
                        }
                        // 429, таймаут, сеть — дальше не дёргаем, чтобы не кормить лимит
                        break;
                    }
                }
                final Exception err = last;
                runOnUiThread(() -> tvErr.setText(err == null ? "Ошибка" : err.getMessage()));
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
