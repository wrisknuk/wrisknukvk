package com.wrisknuk.wkontakte;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class LoginActivity extends AppCompatActivity {
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Если сессия уже сохранена — сразу в главный экран, без повторного входа
        if (PikApi.restoreSession(this)) {
            startActivity(new Intent(this, MainActivity.class));
            finish();
            return;
        }

        WkTheme.init(this);
        setContentView(R.layout.activity_login);
        applyTheme();

        EditText etUser = findViewById(R.id.etUser);
        EditText etName = findViewById(R.id.etName);
        EditText etPass = findViewById(R.id.etPass);
        Button btnLogin = findViewById(R.id.btnLogin);
        Button btnReg = findViewById(R.id.btnReg);
        TextView tvErr = findViewById(R.id.tvErr);

        SharedPreferences prefs = getSharedPreferences("wk_auth", MODE_PRIVATE);
        etUser.setText(prefs.getString("user", ""));

        btnLogin.setOnClickListener(v -> {
            String u = etUser.getText().toString().trim().toLowerCase().replaceFirst("^@", "");
            String p = etPass.getText().toString();
            if (u.isEmpty()) { tvErr.setText("Введите ник"); return; }
            if (p.isEmpty()) { tvErr.setText("Введите пароль"); return; }

            tvErr.setText("Выполняется вход...");
            btnLogin.setEnabled(false);
            io.submit(() -> {
                try {
                    PikApi.login(u, p);
                    PikApi.saveSession(this);
                    prefs.edit().putString("user", u).apply();
                    if (isFinishing() || isDestroyed()) return;
                    runOnUiThread(() -> {
                        startActivity(new Intent(this, MainActivity.class));
                        finish();
                    });
                } catch (Throwable t) {
                    Log.e("WKO", "login: ошибка", t);
                    if (isFinishing() || isDestroyed()) return;
                    runOnUiThread(() -> {
                        String msg = t.getMessage() == null ? "без описания" : t.getMessage();
                        tvErr.setText("Ошибка: " + msg);
                        btnLogin.setEnabled(true);
                    });
                }
            });
        });

        btnReg.setOnClickListener(v -> {
            String u = etUser.getText().toString().trim().toLowerCase().replaceFirst("^@", "");
            String n = etName.getText().toString().trim();
            String p = etPass.getText().toString();
            if (u.isEmpty()) { tvErr.setText("Введите ник"); return; }
            if (n.isEmpty()) { tvErr.setText("Введите имя"); return; }
            if (p.length() < 6) { tvErr.setText("Пароль должен быть не короче 6 символов"); return; }

            tvErr.setText("Создание аккаунта...");
            btnReg.setEnabled(false);
            io.submit(() -> {
                try {
                    PikApi.register(u, n, p);
                    PikApi.saveSession(this);
                    prefs.edit().putString("user", u).apply();
                    if (isFinishing() || isDestroyed()) return;
                    runOnUiThread(() -> {
                        startActivity(new Intent(this, MainActivity.class));
                        finish();
                    });
                } catch (Throwable t) {
                    Log.e("WKO", "register: ошибка", t);
                    if (isFinishing() || isDestroyed()) return;
                    runOnUiThread(() -> {
                        String msg = t.getMessage() == null ? "без описания" : t.getMessage();
                        tvErr.setText("Ошибка: " + msg);
                        btnReg.setEnabled(true);
                    });
                }
            });
        });
    }

    @Override
    protected void onDestroy() { io.shutdownNow(); super.onDestroy(); }

    private void applyTheme() {
        View root = findViewById(android.R.id.content);
        root.setBackground(new android.graphics.drawable.ColorDrawable(WkTheme.bg()));

        for (int id : new int[]{R.id.btnLogin, R.id.btnReg}) {
            View v = findViewById(id);
            if (v == null) continue;
            v.setBackgroundColor(WkTheme.accent());
            if (v instanceof TextView) ((TextView) v).setTextColor(0xFFFFFFFF);
        }
        for (int id : new int[]{R.id.etUser, R.id.etName, R.id.etPass}) {
            View v = findViewById(id);
            if (v == null) continue;
            v.setBackgroundColor(WkTheme.hover());
            if (v instanceof TextView) {
                ((TextView) v).setTextColor(WkTheme.text());
                ((TextView) v).setHintTextColor(WkTheme.muted());
            }
        }
        TextView err = findViewById(R.id.tvErr);
        if (err != null) err.setTextColor(0xFFE64646);
    }
}
