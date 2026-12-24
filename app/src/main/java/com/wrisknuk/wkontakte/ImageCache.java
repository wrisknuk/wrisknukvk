package com.wrisknuk.wkontakte;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import android.util.LruCache;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Единый кэш битмапов на приложение + фоновое декодирование. */
public final class ImageCache {
    private static final String TAG = "WKO";
    private static final LruCache<String, Bitmap> CACHE;
    private static final ExecutorService DECODER = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static {
        int max = (int) Math.max(4L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 6);
        CACHE = new LruCache<String, Bitmap>(max) {
            @Override protected int sizeOf(String key, Bitmap b) { return b.getByteCount(); }
        };
    }

    private ImageCache() {}

    public static Bitmap get(String key) { return key == null ? null : CACHE.get(key); }
    public static void put(String key, Bitmap b) { if (key != null && b != null) CACHE.put(key, b); }
    public static void evictAll() { CACHE.evictAll(); }

    /** Декодирует base64 или chunk: в фоне, кладёт в кэш и вызывает onReady в главном потоке. */
    public static void loadAsync(String key, String b64, int maxDim, Runnable onReady) {
        if (key == null || b64 == null || b64.isEmpty()) {
            Log.w(TAG, "loadAsync skip: key=" + key + " b64Empty=" + (b64 == null || b64.isEmpty()));
            if (onReady != null) onReady.run();
            return;
        }
        if (CACHE.get(key) != null) {
            if (onReady != null) onReady.run();
            return;
        }
        DECODER.submit(() -> {
            String data = b64;
            if (data.startsWith("chunk:")) {
                Log.d(TAG, "loadAsync chunk: key=" + key + " ref=" + data);
                try {
                    data = PikApi.resolveMedia(data);
                    Log.d(TAG, "loadAsync resolved: key=" + key + " len=" + (data == null ? -1 : data.length()));
                } catch (Exception e) {
                    Log.e(TAG, "loadAsync resolveMedia failed: key=" + key, e);
                    data = null;
                }
            }
            Bitmap b = data == null ? null : decodeScaled(data, maxDim);
            if (b == null) {
                Log.e(TAG, "loadAsync decode failed: key=" + key + " dataLen=" + (data == null ? -1 : data.length()));
            } else {
                CACHE.put(key, b);
            }
            if (onReady != null) MAIN.post(onReady);
        });
    }

    public static Bitmap decodeScaled(String b64, int maxDim) {
        if (b64 == null || b64.isEmpty()) return null;
        try {
            byte[] d = Base64.decode(b64, Base64.DEFAULT);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(d, 0, d.length, o);
            int sample = 1;
            if (maxDim > 0) {
                while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= maxDim) sample *= 2;
            }
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(d, 0, d.length, o2);
        } catch (Exception e) {
            Log.e(TAG, "decodeScaled failed", e);
            return null;
        }
    }
}
