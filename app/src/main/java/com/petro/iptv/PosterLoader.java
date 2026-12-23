package com.petro.iptv;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Loads film and series artwork with a hard budget: one background thread, small
 * decoded bitmaps, a few megabytes of memory cache and a small disk cache. On a
 * television that reports a very small memory class it switches itself off and
 * the lists stay text-only.
 */
final class PosterLoader {

    private static final int TARGET_W = 160;
    private static final int TARGET_H = 240;
    private static final int MEM_CACHE_KB = 3 * 1024;

    private final LruCache<String, Bitmap> cache;
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final File dir;
    private final boolean enabled;

    PosterLoader(Context context) {
        Context c = context.getApplicationContext();
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        int memoryClass = am == null ? 64 : am.getMemoryClass();
        enabled = memoryClass >= 96;
        cache = new LruCache<String, Bitmap>(MEM_CACHE_KB) {
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
        dir = new File(c.getCacheDir(), "posters");
        if (enabled) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
    }

    void clear() {
        cache.evictAll();
    }

    void load(String url, ImageView view) {
        if (view == null) return;
        if (!enabled || url == null || url.isEmpty()) {
            view.setTag(null);
            view.setImageDrawable(null);
            return;
        }
        view.setTag(url);
        Bitmap hit = cache.get(url);
        if (hit != null) {
            view.setImageBitmap(hit);
            return;
        }
        view.setImageDrawable(null);
        final String key = url;
        final ImageView target = view;
        pool.execute(new Runnable() {
            public void run() {
                final Bitmap bmp = fetch(key);
                if (bmp == null) return;
                ui.post(new Runnable() {
                    public void run() {
                        cache.put(key, bmp);
                        if (key.equals(target.getTag())) target.setImageBitmap(bmp);
                    }
                });
            }
        });
    }

    private Bitmap fetch(String url) {
        try {
            File file = new File(dir, Integer.toHexString(url.hashCode()) + ".img");
            byte[] bytes = null;
            if (file.exists() && file.length() > 0) bytes = readAll(file);
            if (bytes == null || bytes.length == 0) {
                bytes = Http.getBytes(url);
                if (bytes != null && bytes.length > 0) writeAll(file, bytes);
            }
            if (bytes == null || bytes.length == 0) return null;

            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= TARGET_W && bounds.outHeight / (sample * 2) >= TARGET_H) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
        } catch (Throwable t) {
            // A missing poster is never worth a crash on a weak box.
            return null;
        }
    }

    private static byte[] readAll(File f) throws Exception {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(32768);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static void writeAll(File f, byte[] bytes) {
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(f);
            out.write(bytes);
        } catch (Throwable ignored) {
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
