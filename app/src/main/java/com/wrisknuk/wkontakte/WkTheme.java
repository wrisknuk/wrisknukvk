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

    // ===== НОВОГОДНЯЯ ПАЛИТРА =====
    // Светлая тема: снежно-белый фон, тёмно-зелёные/синие акценты, золото и красный.
    // Тёмная тема: ночное небо, тёмно-зелёные карточки, золотистые ссылки.

    public static int bg()      { return dark ? 0xFF0E1A2B : 0xFFF4F7FA; } // ночное небо / снег
    public static int card()    { return dark ? 0xFF14263A : 0xFFFFFFFF; } // тёмно-синие карточки / белые
    public static int cardAlt() { return dark ? 0xFF1B3147 : 0xFFEAF1F7; } // чуть светлее карточки
    public static int text()    { return dark ? 0xFFEDEFF2 : 0xFF1B2A3A; } // светлый текст / тёмно-синий
    public static int muted()   { return dark ? 0xFF9FB3C8 : 0xFF6B7C8F; } // приглушённый
    public static int link()    { return dark ? 0xFFF2C94C : 0xFF1F6F43; } // золото / тёмно-зелёный
    public static int accent()  { return dark ? 0xFF1F6F43 : 0xFF2E7D32; } // ёлочно-зелёный
    public static int divider() { return dark ? 0xFF233A50 : 0xFFD7E3EE; } // линии
    public static int hover()   { return dark ? 0xFF1E3349 : 0xFFE3EEF7; } // подсветка
    public static int bubbleMine() { return dark ? 0xFF1E4A34 : 0xFFDDF2E3; } // мои сообщения — зелёные
}
