package com.petro.iptv;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Everything this app keeps on the device. Nothing leaves it. */
final class Prefs {

    private static final String FILE = "petro";
    private final SharedPreferences sp;

    Prefs(Context c) {
        sp = c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    String server() { return sp.getString("server", ""); }

    /** How much of the interface to draw: 90 to 100 percent, so a cropping television keeps every edge. */
    int fit() { return sp.getInt("fit", 100); }

    void setFit(int pct) { sp.edit().putInt("fit", pct).apply(); }

    String user() { return sp.getString("user", ""); }

    String pass() { return sp.getString("pass", ""); }

    String audioPref() { return sp.getString("audioPref", ""); }

    void setAudioPref(String v) { sp.edit().putString("audioPref", v == null ? "" : v).apply(); }

    String subPref() { return sp.getString("subPref", ""); }

    void setSubPref(String v) { sp.edit().putString("subPref", v == null ? "" : v).apply(); }

    void saveTracks(String key, String audio, String subs) {
        sp.edit().putString("trk-a-" + key, audio == null ? "" : audio)
                .putString("trk-s-" + key, subs == null ? "" : subs).apply();
    }

    String[] savedTracks(String key) {
        return new String[]{sp.getString("trk-a-" + key, ""), sp.getString("trk-s-" + key, "")};
    }

    boolean httpWarnSeen() { return sp.getBoolean("httpWarnSeen", false); }

    void markHttpWarnSeen() { sp.edit().putBoolean("httpWarnSeen", true).apply(); }

    boolean hasLogin() {
        return !server().isEmpty() && !user().isEmpty() && !pass().isEmpty();
    }

    void saveLogin(String server, String user, String pass) {
        sp.edit()
                .putString("server", server)
                .putString("user", user)
                .putString("pass", pass)
                .apply();
    }

    /** Saved accounts, one line each: server, user, password. */
    List<String[]> profiles() {
        List<String[]> out = new ArrayList<String[]>();
        String raw = sp.getString("profiles", "");
        if (raw.isEmpty()) {
            if (hasLogin()) out.add(new String[]{server(), user(), pass()});
            return out;
        }
        for (String line : raw.split("\n")) {
            if (line.isEmpty()) continue;
            String[] parts = line.split("\t", -1);
            if (parts.length == 3) out.add(parts);
        }
        return out;
    }

    /** Adds the account if it is new, updates it if it exists, and makes it active. */
    void saveProfile(String server, String user, String pass) {
        List<String[]> list = profiles();
        boolean replaced = false;
        for (int i = 0; i < list.size(); i++) {
            String[] p = list.get(i);
            if (p[0].equals(server) && p[1].equals(user)) {
                list.set(i, new String[]{server, user, pass});
                replaced = true;
            }
        }
        if (!replaced) list.add(new String[]{server, user, pass});
        StringBuilder sb = new StringBuilder();
        for (String[] p : list) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(p[0]).append('\t').append(p[1]).append('\t').append(p[2]);
        }
        sp.edit().putString("profiles", sb.toString()).apply();
        saveLogin(server, user, pass);
    }

    void signOut() {
        sp.edit().remove("server").remove("user").remove("pass").apply();
    }

    /** Favourites are per section, so a film and a channel with the same number never collide. */
    private Set<String> favSet(String section) {
        String key = "fav-" + section;
        Set<String> cur = sp.getStringSet(key, null);
        if (cur == null) {
            cur = new HashSet<String>();
            if ("live".equals(section)) {
                cur.addAll(sp.getStringSet("favs", Collections.<String>emptySet()));
                sp.edit().putStringSet(key, cur).apply();
            }
        }
        return new HashSet<String>(cur);
    }

    boolean isFav(String section, int id) {
        for (String s : favSet(section)) {
            if (s.startsWith(id + "\t")) return true;
        }
        return false;
    }

    void toggleFav(String section, int id, String name, String poster) {
        Set<String> cur = favSet(section);
        String hit = null;
        for (String s : cur) {
            if (s.startsWith(id + "\t")) hit = s;
        }
        if (hit == null) {
            cur.add(id + "\t" + (name == null ? "" : name) + "\t" + (poster == null ? "" : poster));
        } else {
            cur.remove(hit);
        }
        sp.edit().putStringSet("fav-" + section, cur).apply();
    }

    int favCount(String section) { return favSet(section).size(); }

    /** Everything marked in a section, straight from the device, in name order. */
    List<FavItem> favItems(String section) {
        List<FavItem> out = new ArrayList<FavItem>();
        for (String s : favSet(section)) {
            String[] p = s.split("\t", 3);
            if (p.length < 2) continue;
            try {
                out.add(new FavItem(Integer.parseInt(p[0]), p[1], p.length > 2 ? p[2] : "", section));
            } catch (NumberFormatException ignored) {
            }
        }
        Collections.sort(out, new Comparator<FavItem>() {
            public int compare(FavItem a, FavItem b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return out;
    }

    boolean isFav(int id) { return isFav("live", id); }

    void toggleFav(int id, String name) { toggleFav("live", id, name, ""); }

    /** Favourites as channel objects, so they can be listed without touching the network. */
    List<XtreamClient.Channel> favChannels() {
        List<XtreamClient.Channel> out = new ArrayList<XtreamClient.Channel>();
        for (String s : favSet("live")) {
            String[] p = s.split("\t", 3);
            if (p.length < 2) continue;
            try {
                out.add(new XtreamClient.Channel(Integer.parseInt(p[0]), p[1], 0, p.length > 2 ? p[2] : ""));
            } catch (NumberFormatException ignored) {
            }
        }
        Collections.sort(out, new Comparator<XtreamClient.Channel>() {
            public int compare(XtreamClient.Channel a, XtreamClient.Channel b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return out;
    }
}
