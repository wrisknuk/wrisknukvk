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

public class LoginActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // тема должна знать своё состояние уже на экране входа — она показывается до MainActivity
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
        etPass.setText(prefs.getString("pass", ""));

        btnLogin.setOnClickListener(v -> {
            String u = etUser.getText().toString(), p = etPass.getText().toString();
            tvErr.setText("Выполняется вход...");
            btnLogin.setEnabled(false);
            new Thread(() -> {
                try {
                    Log.d("WKO", "login: отправляю запрос");
                    PikApi.login(u, p);
                    Log.d("WKO", "login: успех");
                    prefs.edit().putString("user", u).putString("pass", p).apply();
                    runOnUiThread(() -> {
                        startActivity(new Intent(LoginActivity.this, MainActivity.class));
                        finish();
                    });
                } catch (Throwable t) {
                    Log.e("WKO", "login: ошибка", t);
                    runOnUiThread(() -> {
                        String msg = t.getMessage() == null ? "без описания" : t.getMessage();
                        tvErr.setText("Ошибка: " + t.getClass().getSimpleName() + ": " + msg);
                        btnLogin.setEnabled(true);
                    });
                }
            }).start();
        });

        btnReg.setOnClickListener(v -> {
            String u = etUser.getText().toString();
            String n = etName.getText().toString();
            String p = etPass.getText().toString();
            tvErr.setText("Создание аккаунта...");
            btnReg.setEnabled(false);
            new Thread(() -> {
                try {
                    Log.d("WKO", "register: отправляю запрос");
                    PikApi.register(u, n, p);
                    Log.d("WKO", "register: успех");
                    prefs.edit().putString("user", u).putString("pass", p).apply();
                    runOnUiThread(() -> {
                        startActivity(new Intent(LoginActivity.this, MainActivity.class));
                        finish();
                    });
                } catch (Throwable t) {
                    Log.e("WKO", "register: ошибка", t);
                    runOnUiThread(() -> {
                        String msg = t.getMessage() == null ? "без описания" : t.getMessage();
                        tvErr.setText("Ошибка: " + t.getClass().getSimpleName() + ": " + msg);
                        btnReg.setEnabled(true);
                    });
                }
            }).start();
        });
    }

    // красим экран входа под тему: фон, поля, кнопки и строку ошибки
    private void applyTheme() {
        // если у корня разметки есть фон — перекроем цветом темы; id может отличаться, пробуем мягко
        View root = findViewById(android.R.id.content);
        root.setBackground(new android.graphics.drawable.ColorDrawable(WkTheme.bg()));

        int[] accentBtns = {R.id.btnLogin, R.id.btnReg};
        for (int id : accentBtns) {
            View v = findViewById(id);
            if (v == null) continue;
            v.setBackgroundColor(WkTheme.accent());
            if (v instanceof TextView) ((TextView) v).setTextColor(0xFFFFFFFF);
        }

        int[] fields = {R.id.etUser, R.id.etName, R.id.etPass};
        for (int id : fields) {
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
