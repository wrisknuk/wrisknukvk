package com.wrisknuk.wkontakte;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;

public class LoginActivity extends AppCompatActivity {

    // Домен для входа и регистрации: username + @users.pik.app — как в веб-клиенте PIK
    private static final String LOGIN_DOMAIN = PikApi.LOGIN_DOMAIN;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);

        final EditText etUser = findViewById(R.id.etUser);
        final EditText etPass = findViewById(R.id.etPass);
        final EditText etName = findViewById(R.id.etName);
        final EditText etRegUser = findViewById(R.id.etRegUser);
        final TextView tvErr = findViewById(R.id.tvLoginErr);
        final Button btnLogin = findViewById(R.id.btnLogin);
        final Button btnReg = findViewById(R.id.btnReg);

        SharedPreferences prefs = getSharedPreferences("wk_auth", MODE_PRIVATE);
        etUser.setText(prefs.getString("user", ""));
        etPass.setText(prefs.getString("pass", ""));

        final Runnable go = new Runnable() {
            @Override
            public void run() {
                startActivity(new Intent(LoginActivity.this, DialogsActivity.class));
                finish();
            }
        };

        btnLogin.setOnClickListener(v -> {
            final String raw = etUser.getText().toString().trim();
            final String pass = etPass.getText().toString();
            if (raw.isEmpty()) { tvErr.setText("Введите юзернейм"); return; }
            if (pass.isEmpty()) { tvErr.setText("Введите пароль"); return; }
            tvErr.setText("Выполняется вход...");
            btnLogin.setEnabled(false);
            new Thread(() -> {
                Exception last = null;
                boolean ok = false;
                List<String> candidates = new ArrayList<>();
                if (raw.contains("@")) {
                    candidates.add(raw);
                } else {
                    String un = raw.replaceFirst("^@", "").toLowerCase();
                    String webEmail = PikApi.getUsernameEmail(un);
                    if (webEmail != null) candidates.add(webEmail);
                    candidates.add(un + LOGIN_DOMAIN);
                }
                for (String cand : candidates) {
                    try {
                        PikApi.login(cand, pass);
                        ok = true;
                        break;
                    } catch (Exception e) {
                        last = e;
                    }
                }
                final Exception e2 = last;
                final boolean ok2 = ok;
                runOnUiThread(() -> {
                    btnLogin.setEnabled(true);
                    if (ok2) {
                        prefs.edit().putString("user", raw).putString("pass", pass).apply();
                        go.run();
                    } else if (e2 != null) {
                        tvErr.setText("Ошибка: " + e2.getMessage());
                    }
                });
            }).start();
        });

        btnReg.setOnClickListener(v -> {
            final String un = etRegUser.getText().toString().trim();
            final String name = etName.getText().toString().trim();
            final String pass = etPass.getText().toString();
            if (un.isEmpty()) { tvErr.setText("Введите юзернейм для регистрации"); return; }
            if (pass.length() < 6) { tvErr.setText("Пароль — минимум 6 символов"); return; }
            tvErr.setText("Создание аккаунта...");
            btnReg.setEnabled(false);
            new Thread(() -> {
                Exception err = null;
                boolean ok = false;
                try {
                    PikApi.register(un, name, pass);
                    ok = true;
                } catch (Exception e) {
                    err = e;
                }
                final Exception e2 = err;
                final boolean ok2 = ok;
                runOnUiThread(() -> {
                    btnReg.setEnabled(true);
                    if (ok2) {
                        prefs.edit().putString("user", un).putString("pass", pass).apply();
                        go.run();
                    } else if (e2 != null) {
                        tvErr.setText("Ошибка: " + e2.getMessage());
                    }
                });
            }).start();
        });
    }
}