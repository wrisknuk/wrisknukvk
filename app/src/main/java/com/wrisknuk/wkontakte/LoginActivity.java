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

    // Служебный домен для регистрации и входа по юзернейму.
    // Тот же, что был в первой версии (и как в веб-клиенте): username + @users.pik.app
    private static final String LOGIN_DOMAIN = "@users.pik.app";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);

        // Поле входа принимает и юзернейм, и адрес с @ (как в первой версии)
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
            if (pass.isEmpty()) { tvErr.setText("Введите пароль"); return; }
            tvErr.setText("");

            new Thread(() -> {
                // Кандидаты идентификатора. Вариант без @ никогда не отправляем —
                // Firebase отбивает его как INVALID_EMAIL
                List<String> candidates = new ArrayList<>();
                if (raw.contains("@")) {
                    candidates.add(raw);                  // шлём как есть
                } else {
                    String webEmail = PikApi.getUsernameEmail(un); // как в веб-клиенте
                    if (webEmail != null) candidates.add(webEmail);
                    candidates.add(un + LOGIN_DOMAIN);    // схема первой версии
                }

                Exception last = null;
                for (String cand : candidates) {
                    try {
                        PikApi.login(cand, pass);
                        runOnUiThread(go);
                        return;
                    } catch (Exception e) {
                        last = e;
                        String m = e.getMessage() == null ? "" : e.getMessage();
                        if (m.startsWith("Аккаунт не найден")) continue; // пробуем следующий вариант
                        break; // неверный пароль, лимит, сеть — дальше не дёргаем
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
            if (pass.length() < 6) { tvErr.setText("Пароль — минимум 6 символов"); return; }
            tvErr.setText("");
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
