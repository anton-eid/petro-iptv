package com.petro.iptv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.os.StatFs;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Saves films and episodes to the device while the app is closed.
 * One download at a time, resumable, cancellable, and every failure is a sentence.
 */
public class DownloadService extends Service {

    static final String ACTION_START = "com.petro.iptv.DL_START";
    static final String ACTION_CANCEL = "com.petro.iptv.DL_CANCEL";
    static final String ACTION_PROGRESS = "com.petro.iptv.DL_PROGRESS";
    static final String EXTRA_KEY = "key";

    private static final String CHANNEL = "downloads";
    private static final int NOTIFICATION_ID = 4242;
    private static final long MARGIN = 60L * 1024 * 1024;   // keep 60MB free

    private volatile String cancelKey;
    private Thread worker;

    static void start(Context c, String key) {
        Intent i = new Intent(c, DownloadService.class);
        i.setAction(ACTION_START);
        i.putExtra(EXTRA_KEY, key);
        c.startService(i);
    }

    static void cancel(Context c, String key) {
        DownloadStore.get(c).cancel(key);
        Intent i = new Intent(c, DownloadService.class);
        i.setAction(ACTION_CANCEL);
        i.putExtra(EXTRA_KEY, key);
        c.startService(i);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_CANCEL.equals(intent.getAction())) {
            cancelKey = intent.getStringExtra(EXTRA_KEY);
        }
        startForeground(NOTIFICATION_ID, build("Preparing"));
        if (worker == null || !worker.isAlive()) {
            worker = new Thread(new Runnable() {
                public void run() { pump(); }
            });
            worker.start();
        }
        return START_NOT_STICKY;
    }

    private void pump() {
        try {
            DownloadItem item;
            while ((item = DownloadStore.get(this).nextQueued()) != null) {
                download(item);
            }
        } finally {
            stopForeground(true);
            stopSelf();
            worker = null;
            sendBroadcast(new Intent(ACTION_PROGRESS).setPackage(getPackageName()));
        }
    }

    private File dir() {
        File base = getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if (base == null) base = getFilesDir();
        File d = new File(base, "saved");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private long freeBytes() {
        try {
            StatFs stat = new StatFs(dir().getAbsolutePath());
            return stat.getAvailableBlocksLong() * stat.getBlockSizeLong();
        } catch (Exception e) {
            return -1;
        }
    }

    private void download(DownloadItem item) {
        DownloadStore store = DownloadStore.get(this);
        File out = new File(dir(), item.kind + "-" + item.streamId + "." + (item.ext == null || item.ext.isEmpty() ? "mp4" : item.ext));
        long already = out.exists() ? out.length() : 0;

        item.state = DownloadItem.RUNNING;
        item.path = out.getAbsolutePath();
        item.done = already;
        store.update(item);
        broadcast();

        HttpURLConnection conn = null;
        try {
            String url = urlFor(item);
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(25000);
            conn.setRequestProperty("User-Agent", "Petronius/1.0");
            if (already > 0) conn.setRequestProperty("Range", "bytes=" + already + "-");
            int code = conn.getResponseCode();

            if (code == 401 || code == 403) {
                fail(store, item, "The provider refused to let the app save this title.");
                return;
            }
            if (code == 404 || code == 410) {
                fail(store, item, "The provider has no file at that address.");
                return;
            }
            if (code >= 500) {
                fail(store, item, "The provider's server had a problem (code " + code + ").");
                return;
            }
            if (code >= 400) {
                fail(store, item, "The provider answered with code " + code + ".");
                return;
            }

            long length = conn.getContentLength();
            boolean resumed = (code == 206);
            if (!resumed && already > 0) {
                // The server sent the whole file, so start again from the beginning.
                already = 0;
                item.done = 0;
            }
            long total = length > 0 ? already + length : 0;
            item.total = total;
            if (total > 0) {
                long free = freeBytes();
                if (free >= 0 && free < total + MARGIN) {
                    fail(store, item, "Not enough space: this title needs " + DownloadItem.size(total)
                            + " and the device has " + DownloadItem.size(free) + " free.");
                    return;
                }
            }
            store.update(item);

            InputStream in = conn.getInputStream();
            FileOutputStream fos = new FileOutputStream(out, resumed && already > 0);
            byte[] buf = new byte[64 * 1024];
            long lastSave = 0;
            int read;
            while ((read = in.read(buf)) > 0) {
                if (item.key().equals(cancelKey)) {
                    fos.close();
                    in.close();
                    store.cancel(item.key());
                    broadcast();
                    return;
                }
                fos.write(buf, 0, read);
                item.done += read;
                long now = System.currentTimeMillis();
                if (now - lastSave > 900) {
                    lastSave = now;
                    store.update(item);
                    broadcast();
                    notifyProgress(item);
                }
            }
            fos.flush();
            fos.close();
            in.close();

            if (item.total > 0 && item.done < item.total) {
                fail(store, item, "The provider stopped sending before the file was complete.");
                return;
            }
            item.state = DownloadItem.DONE;
            item.reason = "";
            if (item.total <= 0) item.total = item.done;
            store.update(item);
            broadcast();
        } catch (java.net.SocketTimeoutException e) {
            fail(store, item, "The provider stopped sending. It may allow only one connection at a time.");
        } catch (IOException e) {
            String m = e.getMessage() == null ? "" : e.getMessage();
            fail(store, item, "The connection dropped" + (m.isEmpty() ? "." : ": " + m));
        } catch (Exception e) {
            fail(store, item, "Could not save this title: " + e.getClass().getSimpleName());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void fail(DownloadStore store, DownloadItem item, String why) {
        item.state = DownloadItem.FAILED;
        item.reason = why;
        store.update(item);
        broadcast();
    }

    private String urlFor(DownloadItem item) {
        Prefs prefs = new Prefs(this);
        String base = prefs.server();
        String u = Http.enc(prefs.user());
        String p = Http.enc(prefs.pass());
        String ext = item.ext == null || item.ext.isEmpty() ? "mp4" : item.ext;
        if ("episode".equals(item.kind)) {
            return base + "/series/" + u + "/" + p + "/" + item.streamId + "." + ext;
        }
        return base + "/movie/" + u + "/" + p + "/" + item.streamId + "." + ext;
    }

    private void broadcast() {
        sendBroadcast(new Intent(ACTION_PROGRESS).setPackage(getPackageName()));
    }

    private void notifyProgress(DownloadItem item) {
        startForeground(NOTIFICATION_ID, build("Saving " + item.name + "  \u00b7  " + item.statusText(this)));
    }

    private Notification build(String text) {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW));
            }
            b = new Notification.Builder(this, CHANNEL);
        } else {
            b = new Notification.Builder(this);
        }
        return b.setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(text)
                .setOngoing(true)
                .build();
    }
}
