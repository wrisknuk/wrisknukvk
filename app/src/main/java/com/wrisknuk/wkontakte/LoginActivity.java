package com.wrisknuk.wkontakte;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

public class LoginActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);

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
            String u = etUser.getText().toString();
            String p = etPass.getText().toString();
            tvErr.setText("Выполняется вход...");
            btnLogin.setEnabled(false);
            new Thread(() -> {
                try {
                    PikApi.login(u, p);
                    prefs.edit().putString("user", u).putString("pass", p).apply();
                    runOnUiThread(() -> {
                        startActivity(new Intent(this, DialogsActivity.class));
                        finish();
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        tvErr.setText("Ошибка: " + e.getMessage());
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
                    PikApi.register(u, n, p);
                    prefs.edit().putString("user", u).putString("pass", p).apply();
                    runOnUiThread(() -> {
                        startActivity(new Intent(this, DialogsActivity.class));
                        finish();
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        tvErr.setText("Ошибка: " + e.getMessage());
                        btnReg.setEnabled(true);
                    });
                }
            }).start();
        });
    }
}