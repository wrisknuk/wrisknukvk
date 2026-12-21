package com.wrisknuk.wkontakte;

import android.content.Context;
import android.content.res.Configuration;
import android.content.SharedPreferences;

import java.io.File;

public class WkTheme {
    private static final String PREFS = "wk_settings";
    private static final String WALL_FILE = "chat_wall.b64";

    private static boolean dark = false;
    private static int msgFontSp = 15;
    private static int uiScalePct = 100;
    private static String chatWall = "";

    public static void init(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        dark = p.getBoolean("dark", false);
        msgFontSp = p.getInt("msgFontSp", 15);
        uiScalePct = p.getInt("uiScale", 100);
        chatWall = readWall(ctx);
        applyScale(ctx);
    }

    private static File wallFile(Context ctx) { return new File(ctx.getFilesDir(), WALL_FILE); }

    private static String readWall(Context ctx) {
        try {
            File f = wallFile(ctx);
            if (!f.exists()) return "";
            byte[] b = new byte[(int) f.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int r = in.read(b); in.close();
            return r > 0 ? new String(b, java.nio.charset.StandardCharsets.UTF_8) : "";
        } catch (Exception e) { return ""; }
    }

    private static void writeWall(Context ctx, String b64) {
        try {
            File f = wallFile(ctx);
            if (b64 == null || b64.isEmpty()) { if (f.exists()) f.delete(); return; }
            java.io.FileOutputStream out = new java.io.FileOutputStream(f);
            out.write(b64.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.close();
        } catch (Exception ignored) {}
    }

    private static void applyScale(Context ctx) {
        Configuration c = ctx.getResources().getConfiguration();
        if (Math.abs(c.fontScale - uiScalePct / 100f) < 0.001f) return;
        c.fontScale = uiScalePct / 100f;
        ctx.getResources().updateConfiguration(c, ctx.getResources().getDisplayMetrics());
    }

    public static void save(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        p.edit()
                .putBoolean("dark", dark)
                .putInt("msgFontSp", msgFontSp)
                .putInt("uiScale", uiScalePct)
                .apply();
    }

    public static boolean isDark() { return dark; }
    public static int msgFontSp() { return msgFontSp; }
    public static int uiScalePct() { return uiScalePct; }
    public static String chatWall() { return chatWall; }

    public static void setDark(Context ctx, boolean d) { dark = d; save(ctx); }
    public static void setMsgFontSp(Context ctx, int v) { msgFontSp = v; save(ctx); }

    /** Сохраняет масштаб. Activity сама делает recreate(); здесь updateConfiguration не нужен. */
    public static void setUiScale(Context ctx, int v) { uiScalePct = v; save(ctx); }

    public static void setChatWall(Context ctx, String b64) {
        chatWall = b64 == null ? "" : b64;
        writeWall(ctx, chatWall);
    }

    public static int bg()      { return dark ? 0xFF141414 : 0xFFEDEEF0; }
    public static int card()    { return dark ? 0xFF1F1F21 : 0xFFFFFFFF; }
    public static int cardAlt() { return dark ? 0xFF262628 : 0xFFF5F5F5; }
    public static int text()    { return dark ? 0xFFE8E8E8 : 0xFF222222; }
    public static int muted()   { return dark ? 0xFF9A9A9A : 0xFF777777; }
    public static int link()    { return dark ? 0xFF71AAEB : 0xFF2A5885; }
    public static int accent()  { return dark ? 0xFF4A76A8 : 0xFF5181B8; }
    public static int divider() { return dark ? 0xFF333333 : 0xFFE7E8EC; }
    public static int hover()   { return dark ? 0xFF2A2A2E : 0xFFEEF1F5; }
    public static int bubbleMine() { return dark ? 0xFF324A63 : 0xFFD9E7F7; }
}
