package com.wrisknuk.wkontakte;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

public class AboutActivity extends AppCompatActivity {
    private Button btnBack;
    private TextView tvAboutText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_about);
        btnBack = findViewById(R.id.btnBack);
        tvAboutText = findViewById(R.id.tvAboutText);
        tvAboutText.setText("Проект WkoNtakte является клиентом PIK на Android 4.4.4 на основе открытого исходного кода Mikhail");
        btnBack.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
    }
}