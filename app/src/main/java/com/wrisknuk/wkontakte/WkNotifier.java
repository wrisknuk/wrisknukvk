package com.wrisknuk.wkontakte;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import androidx.core.app.NotificationCompat;

public final class WkNotifier {
    private static final String CH_ID = "messages";
    private static final String CH_NAME = "Сообщения";
    private static final String GROUP = "wk_messages";

    private WkNotifier() {}

    public static void ensureChannel(Context c) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CH_ID) == null) {
                NotificationChannel ch = new NotificationChannel(CH_ID, CH_NAME, NotificationManager.IMPORTANCE_DEFAULT);
                ch.setDescription("Новые сообщения в личных диалогах");
                nm.createNotificationChannel(ch);
            }
        }
    }

    public static void show(Context c, String chatId, String title, String text) {
        try {
            ensureChannel(c);
            Intent open = new Intent(c, ChatActivity.class);
            open.putExtra("chatId", chatId);
            open.putExtra("chatTitle", title);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getActivity(c, chatId.hashCode(), open, flags);

            int icon = c.getResources().getIdentifier("ic_stat_message", "drawable", c.getPackageName());
            if (icon == 0) icon = android.R.drawable.ic_dialog_email;

            NotificationCompat.Builder b = new NotificationCompat.Builder(c, CH_ID)
                    .setSmallIcon(icon)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setGroup(GROUP)
                    .setContentIntent(pi);
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(chatId.hashCode(), b.build());
        } catch (Exception ignored) {}
    }

    public static void cancel(Context c, String chatId) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(chatId.hashCode());
        } catch (Exception ignored) {}
    }
}
