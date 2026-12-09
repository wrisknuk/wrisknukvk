package com.wrisknuk.wkontakte;

import android.content.Context;
import android.content.SharedPreferences;

public class WkTheme {

    private static final String PREFS = "wk_settings";

    public boolean dark = false;   // тёмная тема
    public int msgFont = 15;       // размер текста чата, px
    public int uiScale = 100;      // масштаб интерфейса, %
    public String chatWall = "";   // обои чата: base64 или "chunk:id", пусто = нет

    public static WkTheme load(Context ctx) {
        WkTheme t = new WkTheme();
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        t.dark = p.getBoolean("dark", false);
        t.msgFont = p.getInt("msgFont", 15);
        t.uiScale = p.getInt("uiScale", 100);
        t.chatWall = p.getString("chatWall", "");
        return t;
    }

    public void save(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        SharedPreferences.Editor e = p.edit();
        e.putBoolean("dark", dark);
        e.putInt("msgFont", msgFont);
        e.putInt("uiScale", uiScale);
        e.putString("chatWall", chatWall);
        e.apply();
    }
}
