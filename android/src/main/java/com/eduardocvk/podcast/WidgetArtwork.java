package com.eduardocvk.podcast;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.RemoteViews;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class WidgetArtwork {
    private static final LruCache<String, Bitmap> CACHE = new LruCache<>(32);
    private static final Set<String> PENDING = new HashSet<>();
    private static final Set<String> FAILED = new HashSet<>();
    private static final ExecutorService WORKERS = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean playlistRefreshPending;

    static void bind(Context context, RemoteViews view, int imageView, String address) {
        Bitmap image = get(context, address);
        // A reused host row must also receive an image action while its own cover is unavailable.
        view.setImageViewIcon(imageView, image == null ? Icon.createWithResource(context, R.drawable.podcast_icon)
                : Icon.createWithBitmap(image));
    }

    static synchronized Bitmap get(Context context, String address) {
        if (address == null || address.isEmpty()) return null;
        Bitmap cached = CACHE.get(address);
        if (cached != null) return cached;
        if (!address.startsWith("https://") || address.length() > 2048 || FAILED.contains(address) || !PENDING.add(address)) return null;
        Context app = context.getApplicationContext();
        WORKERS.execute(() -> {
            Bitmap image = load(address);
            synchronized (WidgetArtwork.class) {
                PENDING.remove(address);
                if (image == null) FAILED.add(address);
                else CACHE.put(address, image);
            }
            if (image != null) MAIN.post(() -> {
                PlaybackService.refreshArtwork(address);
                PlayerWidget.refresh(app);
                if (!playlistRefreshPending) {
                    playlistRefreshPending = true;
                    MAIN.postDelayed(() -> {
                        playlistRefreshPending = false;
                        PlaylistWidget.refreshRows(app);
                        PlaylistWidget.refreshHeader(app);
                    }, 250);
                }
            });
        });
        return null;
    }

    private static Bitmap load(String address) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(address);
            int status = 0;
            for (int redirects = 0; redirects <= 3; redirects++) {
                if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null) return null;
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(5000);
                connection.setReadTimeout(7000);
                connection.setInstanceFollowRedirects(false);
                status = connection.getResponseCode();
                if (status < 300 || status >= 400) break;
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                connection = null;
                if (location == null || redirects == 3) return null;
                url = new URL(url, location);
            }
            if (status != 200 || connection.getContentLengthLong() > 2000000) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream input = connection.getInputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (out.size() + count > 2000000) return null;
                    out.write(buffer, 0, count);
                }
            }
            byte[] data = out.toByteArray();
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if (options.outWidth <= 0 || options.outHeight <= 0) return null;
            options.inSampleSize = 1;
            while (options.outWidth / options.inSampleSize > 160 || options.outHeight / options.inSampleSize > 160) options.inSampleSize *= 2;
            options.inJustDecodeBounds = false;
            return BitmapFactory.decodeByteArray(data, 0, data.length, options);
        } catch (Exception exception) { return null; }
        finally { if (connection != null) connection.disconnect(); }
    }
}

