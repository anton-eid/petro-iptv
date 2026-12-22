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

    String user() { return sp.getString("user", ""); }

    String pass() { return sp.getString("pass", ""); }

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

    void signOut() {
        sp.edit().remove("server").remove("user").remove("pass").apply();
    }

    private Set<String> favSet() {
        return new HashSet<String>(sp.getStringSet("favs", Collections.<String>emptySet()));
    }

    boolean isFav(int id) {
        for (String s : favSet()) {
            if (s.startsWith(id + "\t")) return true;
        }
        return false;
    }

    void toggleFav(int id, String name) {
        Set<String> cur = favSet();
        String hit = null;
        for (String s : cur) {
            if (s.startsWith(id + "\t")) hit = s;
        }
        if (hit == null) cur.add(id + "\t" + name);
        else cur.remove(hit);
        sp.edit().putStringSet("favs", cur).apply();
    }

    /** Favourites as channel objects, so they can be listed without touching the network. */
    List<XtreamClient.Channel> favChannels() {
        List<XtreamClient.Channel> out = new ArrayList<XtreamClient.Channel>();
        for (String s : favSet()) {
            int t = s.indexOf('\t');
            if (t <= 0) continue;
            try {
                int id = Integer.parseInt(s.substring(0, t));
                out.add(new XtreamClient.Channel(id, s.substring(t + 1), 0, "fav"));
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
