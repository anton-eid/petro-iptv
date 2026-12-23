package com.petro.iptv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** The download queue and library, kept on disk so it survives the app being closed. */
class DownloadStore {

    private static DownloadStore instance;

    static synchronized DownloadStore get(Context context) {
        if (instance == null) instance = new DownloadStore(context.getApplicationContext());
        return instance;
    }

    private final SharedPreferences prefs;
    private final List<DownloadItem> items = new ArrayList<DownloadItem>();

    private DownloadStore(Context c) {
        prefs = c.getSharedPreferences("downloads", Context.MODE_PRIVATE);
        load();
    }

    private synchronized void load() {
        items.clear();
        String raw = prefs.getString("list", "");
        if (raw == null || raw.isEmpty()) return;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                DownloadItem d = DownloadItem.from(arr.optJSONObject(i));
                // A download that was running when the app died goes back in the queue.
                if (d.state == DownloadItem.RUNNING) d.state = DownloadItem.QUEUED;
                items.add(d);
            }
        } catch (Exception ignored) {
        }
    }

    private synchronized void save() {
        JSONArray arr = new JSONArray();
        for (DownloadItem d : items) arr.put(d.toJson());
        prefs.edit().putString("list", arr.toString()).apply();
    }

    synchronized List<DownloadItem> all() {
        return new ArrayList<DownloadItem>(items);
    }

    synchronized DownloadItem find(String key) {
        for (DownloadItem d : items) if (d.key().equals(key)) return d;
        return null;
    }

    /** Adds a title to the queue; false when it is already there. */
    synchronized boolean enqueue(DownloadItem item) {
        if (find(item.key()) != null) return false;
        items.add(item);
        save();
        return true;
    }

    synchronized DownloadItem nextQueued() {
        for (DownloadItem d : items) if (d.state == DownloadItem.QUEUED) return d;
        return null;
    }

    synchronized void update(DownloadItem item) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).key().equals(item.key())) {
                items.set(i, item);
                break;
            }
        }
        save();
    }

    synchronized void remove(String key) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).key().equals(key)) {
                DownloadItem d = items.remove(i);
                if (d.path != null && !d.path.isEmpty()) {
                    try {
                        new File(d.path).delete();
                    } catch (Exception ignored) {
                    }
                }
                break;
            }
        }
        save();
    }

    synchronized void removeAll() {
        for (DownloadItem d : new ArrayList<DownloadItem>(items)) {
            if (d.path != null && !d.path.isEmpty()) {
                try {
                    new File(d.path).delete();
                } catch (Exception ignored) {
                }
            }
        }
        items.clear();
        save();
    }

    synchronized void cancel(String key) {
        DownloadItem d = find(key);
        if (d == null) return;
        d.state = DownloadItem.CANCELLED;
        d.reason = "Cancelled";
        update(d);
    }

    synchronized boolean anyPending() {
        for (DownloadItem d : items) {
            if (d.state == DownloadItem.QUEUED || d.state == DownloadItem.RUNNING) return true;
        }
        return false;
    }
}
