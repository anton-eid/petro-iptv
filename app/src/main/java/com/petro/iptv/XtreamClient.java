package com.petro.iptv;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Talks to an Xtream Codes provider. Only the calls this app needs.
 * Everything is fetched one category at a time, and only the fields that are
 * drawn are kept, so a big provider never lands in a weak television's memory.
 */
final class XtreamClient {

    interface Cb<T> {
        void ok(T value);
        void fail(String message);
    }

    static final class Category {
        final String id;
        final String name;

        Category(String id, String name) {
            this.id = id;
            this.name = name;
        }

        public String toString() { return name; }
    }

    static final class Channel {
        final int id;
        final String name;
        final int num;
        final String icon;

        Channel(int id, String name, int num, String icon) {
            this.id = id;
            this.name = name;
            this.num = num;
            this.icon = icon == null ? "" : icon;
        }
    }

    static final class VodItem {
        final int id;
        final String name;
        final String ext;
        final int year;
        final String rating;
        final String poster;

        VodItem(int id, String name, String ext, int year, String rating, String poster) {
            this.id = id;
            this.name = name;
            this.ext = ext;
            this.year = year;
            this.rating = rating;
            this.poster = poster;
        }
    }

    static final class SeriesItem {
        final int id;
        final String name;
        final String cover;

        SeriesItem(int id, String name, String cover) {
            this.id = id;
            this.name = name;
            this.cover = cover;
        }
    }

    static final class Episode {
        final int id;
        final String title;
        final int num;
        final String ext;

        Episode(int id, String title, int num, String ext) {
            this.id = id;
            this.title = title;
            this.num = num;
            this.ext = ext;
        }
    }

    static final class Season {
        final int number;
        final String name;
        final List<Episode> episodes;

        Season(int number, String name, List<Episode> episodes) {
            this.number = number;
            this.name = name;
            this.episodes = episodes;
        }

        public String toString() { return name; }
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private XtreamClient() { }

    private static String api(String base, String user, String pass) {
        return base + "/player_api.php?username=" + Http.enc(user) + "&password=" + Http.enc(pass);
    }

    private interface Work<T> {
        T run() throws Exception;
    }

    private static <T> void async(String threadName, final Work<T> work, final Cb<T> cb) {
        new Thread(new Runnable() {
            public void run() {
                T value = null;
                String err = null;
                try {
                    value = work.run();
                } catch (Exception e) {
                    err = Http.describe(e);
                }
                final T v = value;
                final String e2 = err;
                MAIN.post(new Runnable() {
                    public void run() {
                        if (v != null) cb.ok(v);
                        else cb.fail(e2 == null ? "Could not load that list." : e2);
                    }
                });
            }
        }, threadName).start();
    }

    /** Checks the details against the provider. Returns the working base URL. */
    static void login(final String rawBase, final String user, final String pass, final Cb<String> cb) {
        final String base = Http.normalizeBase(rawBase);
        new Thread(new Runnable() {
            public void run() {
                String okBase = null;
                String err = null;
                try {
                    String body = Http.get(api(base, user, pass));
                    JSONObject o = new JSONObject(body);
                    JSONObject ui = o.optJSONObject("user_info");
                    if (ui == null) {
                        err = "That address answered, but not like an IPTV server. Check the URL.";
                    } else {
                        int auth = ui.optInt("auth", 0);
                        String status = ui.optString("status", "");
                        if (auth == 1 || "active".equalsIgnoreCase(status)) {
                            okBase = base;
                        } else {
                            err = status.isEmpty()
                                    ? "Login failed. Check the username and password."
                                    : "This account is not active (" + status + ").";
                        }
                    }
                } catch (Exception e) {
                    err = Http.describe(e);
                }
                final String okFinal = okBase;
                final String errFinal = err;
                MAIN.post(new Runnable() {
                    public void run() {
                        if (okFinal != null) cb.ok(okFinal);
                        else cb.fail(errFinal == null ? "Could not reach the server." : errFinal);
                    }
                });
            }
        }, "petro-login").start();
    }

    // ---- live ----

    static void liveCategories(final String base, final String user, final String pass, final Cb<List<Category>> cb) {
        async("petro-cats", new Work<List<Category>>() {
            public List<Category> run() throws Exception {
                return parseCategories(Http.get(api(base, user, pass) + "&action=get_live_categories"));
            }
        }, cb);
    }

    static void liveChannels(final String base, final String user, final String pass, final String catId,
                             final Cb<List<Channel>> cb) {
        async("petro-chans", new Work<List<Channel>>() {
            public List<Channel> run() throws Exception {
                JSONArray arr = new JSONArray(Http.get(api(base, user, pass)
                        + "&action=get_live_streams&category_id=" + Http.enc(catId)));
                List<Channel> out = new ArrayList<Channel>(arr.length());
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    int id = o.optInt("stream_id", 0);
                    String name = o.optString("name", "");
                    if (id <= 0 || name.isEmpty()) continue;
                    out.add(new Channel(id, name, o.optInt("num", 0), o.optString("stream_icon", "")));
                }
                return out;
            }
        }, cb);
    }

    // ---- films ----

    static void vodCategories(final String base, final String user, final String pass, final Cb<List<Category>> cb) {
        async("petro-vodcats", new Work<List<Category>>() {
            public List<Category> run() throws Exception {
                return parseCategories(Http.get(api(base, user, pass) + "&action=get_vod_categories"));
            }
        }, cb);
    }

    static void vodStreams(final String base, final String user, final String pass, final String catId,
                           final Cb<List<VodItem>> cb) {
        async("petro-vod", new Work<List<VodItem>>() {
            public List<VodItem> run() throws Exception {
                JSONArray arr = new JSONArray(Http.get(api(base, user, pass)
                        + "&action=get_vod_streams&category_id=" + Http.enc(catId)));
                List<VodItem> out = new ArrayList<VodItem>(arr.length());
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    int id = o.optInt("stream_id", 0);
                    String name = o.optString("name", "");
                    if (id <= 0 || name.isEmpty()) continue;
                    String ext = o.optString("container_extension", "");
                    if (ext.isEmpty()) ext = "mp4";
                    int year = o.optInt("year", 0);
                    if (year == 0) year = yearFrom(o.optString("releaseDate", o.optString("added", "")));
                    String rating = o.optString("rating", "");
                    if ("0".equals(rating) || "0.0".equals(rating)) rating = "";
                    out.add(new VodItem(id, name, ext, year, rating, o.optString("stream_icon", "")));
                }
                return out;
            }
        }, cb);
    }

    // ---- series ----

    static void seriesCategories(final String base, final String user, final String pass, final Cb<List<Category>> cb) {
        async("petro-sercats", new Work<List<Category>>() {
            public List<Category> run() throws Exception {
                return parseCategories(Http.get(api(base, user, pass) + "&action=get_series_categories"));
            }
        }, cb);
    }

    static void seriesList(final String base, final String user, final String pass, final String catId,
                           final Cb<List<SeriesItem>> cb) {
        async("petro-series", new Work<List<SeriesItem>>() {
            public List<SeriesItem> run() throws Exception {
                JSONArray arr = new JSONArray(Http.get(api(base, user, pass)
                        + "&action=get_series&category_id=" + Http.enc(catId)));
                List<SeriesItem> out = new ArrayList<SeriesItem>(arr.length());
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    int id = o.optInt("series_id", 0);
                    String name = o.optString("name", "");
                    if (id <= 0 || name.isEmpty()) continue;
                    out.add(new SeriesItem(id, name, o.optString("cover", "")));
                }
                return out;
            }
        }, cb);
    }

    static void seriesInfo(final String base, final String user, final String pass, final int seriesId,
                           final Cb<List<Season>> cb) {
        async("petro-serinfo", new Work<List<Season>>() {
            public List<Season> run() throws Exception {
                return parseSeriesInfo(Http.get(api(base, user, pass)
                        + "&action=get_series_info&series_id=" + seriesId));
            }
        }, cb);
    }

    // ---- parsing ----

    private static List<Category> parseCategories(String body) throws Exception {
        JSONArray arr = new JSONArray(body);
        List<Category> out = new ArrayList<Category>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("category_id", "");
            String name = o.optString("category_name", "");
            if (id.isEmpty() || name.isEmpty()) continue;
            out.add(new Category(id, name));
        }
        return out;
    }

    private static List<Season> parseSeriesInfo(String body) throws Exception {
        JSONObject o = new JSONObject(body);
        JSONObject eps = o.optJSONObject("episodes");
        Map<Integer, List<Episode>> bySeason = new TreeMap<Integer, List<Episode>>();
        if (eps != null) {
            Iterator<String> keys = eps.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                int season;
                try {
                    season = Integer.parseInt(k.trim());
                } catch (NumberFormatException e) {
                    continue;
                }
                JSONArray arr = eps.optJSONArray(k);
                if (arr == null) continue;
                List<Episode> list = bySeason.get(season);
                if (list == null) {
                    list = new ArrayList<Episode>();
                    bySeason.put(season, list);
                }
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject e = arr.optJSONObject(i);
                    if (e == null) continue;
                    int id = e.optInt("id", 0);
                    if (id <= 0) continue;
                    int num = e.optInt("episode_num", i + 1);
                    String title = e.optString("title", "");
                    if (title.isEmpty()) title = "Episode " + num;
                    String ext = e.optString("container_extension", "");
                    if (ext.isEmpty()) ext = "mp4";
                    list.add(new Episode(id, title, num, ext));
                }
            }
        }
        for (List<Episode> list : bySeason.values()) {
            Collections.sort(list, new Comparator<Episode>() {
                public int compare(Episode a, Episode b) { return a.num - b.num; }
            });
        }
        List<Season> seasons = new ArrayList<Season>();
        JSONArray names = o.optJSONArray("seasons");
        if (names != null) {
            for (int i = 0; i < names.length(); i++) {
                JSONObject s = names.optJSONObject(i);
                if (s == null) continue;
                int num = s.optInt("season_number", i + 1);
                List<Episode> list = bySeason.get(num);
                if (list == null || list.isEmpty()) continue;
                String name = s.optString("name", "");
                seasons.add(new Season(num, name.isEmpty() ? "Season " + num : name, list));
                bySeason.remove(num);
            }
        }
        for (Map.Entry<Integer, List<Episode>> e : bySeason.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            seasons.add(new Season(e.getKey(), "Season " + e.getKey(), e.getValue()));
        }
        Collections.sort(seasons, new Comparator<Season>() {
            public int compare(Season a, Season b) { return a.number - b.number; }
        });
        return seasons;
    }

    private static int yearFrom(String s) {
        if (s == null) return 0;
        for (int i = 0; i + 4 <= s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '1' && c <= '2') {
                String part = s.substring(i, i + 4);
                try {
                    int y = Integer.parseInt(part);
                    if (y >= 1900 && y <= 2100) return y;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return 0;
    }
}
