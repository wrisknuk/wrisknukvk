package com.wrisknuk.wkontakte;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import org.json.JSONObject;

public class LoginActivity extends AppCompatActivity {
    private EditText etUsername, etPassword;
    private Button btnLogin, btnRegister;
    private TextView tvError;
    private ProgressBar progressBar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);
        etUsername = findViewById(R.id.etUsername);
        etPassword = findViewById(R.id.etPassword);
        btnLogin = findViewById(R.id.btnLogin);
        btnRegister = findViewById(R.id.btnRegister);
        tvError = findViewById(R.id.tvError);
        progressBar = findViewById(R.id.progressBar);
        btnLogin.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { doAuth(false); } });
        btnRegister.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { doAuth(true); } });
        SharedPreferences prefs = PikApi.getPrefs(this);
        String u = prefs.getString("username", "");
        String p = prefs.getString("password", "");
        if (!u.isEmpty() && !p.isEmpty()) doAuthTask(u, p, false);
    }

    private void setLoading(boolean loading) {
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        btnLogin.setEnabled(!loading);
        btnRegister.setEnabled(!loading);
        etUsername.setEnabled(!loading);
        etPassword.setEnabled(!loading);
    }

    private void doAuth(final boolean isRegister) {
        final String user = etUsername.getText().toString().trim();
        final String pass = etPassword.getText().toString().trim();
        if (user.isEmpty() || pass.isEmpty()) {
            tvError.setText("Введите юзернейм и пароль");
            tvError.setVisibility(View.VISIBLE);
            return;
        }
        doAuthTask(user, pass, isRegister);
    }

    private void doAuthTask(final String user, final String pass, final boolean isRegister) {
        setLoading(true);
        tvError.setVisibility(View.GONE);
        new Thread(new Runnable() {
            @Override public void run() {
                final PikApi.AuthResult res = isRegister
                        ? PikApi.register(LoginActivity.this, user, pass)
                        : PikApi.login(LoginActivity.this, user, pass);
                if (res.success) syncDisplayName(res.uid);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        setLoading(false);
                        if (res.success) {
                            startActivity(new Intent(LoginActivity.this, DialogsActivity.class));
                            finish();
                        } else {
                            tvError.setText(res.errorMessage);
                            tvError.setVisibility(View.VISIBLE);
                        }
                    }
                });
            }
        }).start();
    }

    private void syncDisplayName(String uid) {
        JSONObject fields = PikApi.getDocumentFields(this, "users/" + uid);
        if (fields != null) {
            String name = PikApi.extractString(fields, "name");
            if (!name.isEmpty()) PikApi.getPrefs(this).edit().putString("displayName", name).apply();
        }
    }
}