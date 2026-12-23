package com.petro.iptv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** What he has started and not finished, so he can pick it up where he left it. */
class ContinueStore {

    private static final int MAX = 20;
    private static final long FORGET_AFTER_MS = 60L * 24 * 60 * 60 * 1000;   // two months
    private static final long NEAR_END_MS = 120000;                          // two minutes left

    static final class Item {
        String key, kind, name, poster, ext, file;
        int id;
        long pos, dur, updated;
    }

    private static ContinueStore instance;

    static synchronized ContinueStore get(Context c) {
        if (instance == null) instance = new ContinueStore(c.getApplicationContext());
        return instance;
    }

    private final SharedPreferences sp;
    private final List<Item> items = new ArrayList<Item>();

    private ContinueStore(Context c) {
        sp = c.getSharedPreferences("continue", Context.MODE_PRIVATE);
        load();
    }

    private synchronized void load() {
        items.clear();
        String raw = sp.getString("list", "");
        if (raw == null || raw.isEmpty()) return;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Item it = new Item();
                it.key = o.optString("key");
                it.kind = o.optString("kind");
                it.name = o.optString("name");
                it.poster = o.optString("poster");
                it.ext = o.optString("ext");
                it.file = o.optString("file");
                it.id = o.optInt("id");
                it.pos = o.optLong("pos");
                it.dur = o.optLong("dur");
                it.updated = o.optLong("updated");
                items.add(it);
            }
        } catch (Exception ignored) {
        }
    }

    private synchronized void save() {
        JSONArray arr = new JSONArray();
        for (Item it : items) {
            JSONObject o = new JSONObject();
            try {
                o.put("key", it.key);
                o.put("kind", it.kind);
                o.put("name", it.name);
                o.put("poster", it.poster == null ? "" : it.poster);
                o.put("ext", it.ext == null ? "" : it.ext);
                o.put("file", it.file == null ? "" : it.file);
                o.put("id", it.id);
                o.put("pos", it.pos);
                o.put("dur", it.dur);
                o.put("updated", it.updated);
            } catch (Exception ignored) {
            }
            arr.put(o);
        }
        sp.edit().putString("list", arr.toString()).apply();
    }

    /** Records where he got to, or drops the title when it is finished. */
    synchronized void record(String key, String kind, int id, String name, String poster,
                             String ext, String file, long pos, long dur) {
        items.remove(find(key));
        boolean finished = dur > 0 && (pos >= dur - NEAR_END_MS || pos * 100 / dur >= 92);
        if (!finished && pos > 15000) {
            Item it = new Item();
            it.key = key;
            it.kind = kind;
            it.id = id;
            it.name = name;
            it.poster = poster;
            it.ext = ext;
            it.file = file;
            it.pos = pos;
            it.dur = dur;
            it.updated = System.currentTimeMillis();
            items.add(it);
        }
        trim();
        save();
    }

    synchronized void forget(String key) {
        items.remove(find(key));
        save();
    }

    private Item find(String key) {
        for (Item it : items) if (it.key.equals(key)) return it;
        return null;
    }

    private void trim() {
        long now = System.currentTimeMillis();
        List<Item> keep = new ArrayList<Item>();
        for (Item it : items) {
            if (now - it.updated < FORGET_AFTER_MS) keep.add(it);
        }
        Collections.sort(keep, new Comparator<Item>() {
            public int compare(Item a, Item b) { return a.updated < b.updated ? 1 : a.updated > b.updated ? -1 : 0; }
        });
        while (keep.size() > MAX) keep.remove(keep.size() - 1);
        items.clear();
        items.addAll(keep);
    }

    /** Recent, unfinished titles for a section: "movie" or "episode". */
    synchronized List<Item> forSection(String kind) {
        trim();
        List<Item> out = new ArrayList<Item>();
        for (Item it : items) {
            if (kind.equals(it.kind) || ("movie".equals(kind) && "local".equals(it.kind))) out.add(it);
        }
        return out;
    }
}
