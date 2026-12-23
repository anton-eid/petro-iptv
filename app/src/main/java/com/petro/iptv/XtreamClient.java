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

    /** Told which address is being tried, so the screen can say so. */
    interface Step {
        void on(String address);
    }

    /**
     * Checks the details against the provider and returns the working base URL.
     * A bare host is tried over the usual Xtream ports and schemes, stopping at the
     * first that answers the player API. Anything he typed with a scheme is used
     * exactly as typed: it is never quietly moved to plain http.
     */
    static void login(final String rawBase, final String user, final String pass,
                      final Cb<String> cb, final Step step) {
        new Thread(new Runnable() {
            public void run() {
                java.util.List<String> tries = Http.candidates(rawBase);
                String okBase = null;
                String err = null;
                boolean answered = false;
                Exception last = null;
                for (String base : tries) {
                    if (step != null) step.on(base);
                    try {
                        String body = Http.get(api(base, user, pass), 5000, 8000);
                        JSONObject o = new JSONObject(body);
                        JSONObject ui = o.optJSONObject("user_info");
                        if (ui == null) {
                            last = new org.json.JSONException("no user_info");
                            continue;
                        }
                        answered = true;
                        int auth = ui.optInt("auth", 0);
                        String status = ui.optString("status", "");
                        if (auth == 1 || "active".equalsIgnoreCase(status)) {
                            okBase = base;
                        } else {
                            err = status.isEmpty()
                                    ? "Login failed. Check the username and password."
                                    : "This account is not active (" + status + ").";
                        }
                        break;
                    } catch (Exception e) {
                        last = e;
                    }
                }
                if (okBase == null && err == null) {
                    if (tries.size() <= 1) {
                        err = tries.isEmpty() ? "Type the address your provider gave you."
                                : Http.describe(last);
                    } else if (answered) {
                        err = "Something answered, but not like an IPTV server. Ask your provider for the exact address.";
                    } else {
                        StringBuilder b = new StringBuilder("Nothing answered. I tried ");
                        for (int i = 0; i < tries.size(); i++) {
                            if (i > 0) b.append(i == tries.size() - 1 ? " and " : ", ");
                            b.append(tries.get(i));
                        }
                        b.append(". Ask your provider for the exact address and port.");
                        err = b.toString();
                    }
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


    // ---- full details from the panel's own info call ----

    static final class Details {
        String plot = "", cast = "", director = "", genre = "", country = "",
                duration = "", rating = "", released = "", poster = "",
                audio = "", subs = "";

        boolean isEmpty() {
            return plot.isEmpty() && cast.isEmpty() && director.isEmpty() && genre.isEmpty()
                    && country.isEmpty() && duration.isEmpty() && rating.isEmpty() && released.isEmpty();
        }
    }

    static final class SeriesData {
        final List<Season> seasons;
        final Details details;

        SeriesData(List<Season> seasons, Details details) {
            this.seasons = seasons;
            this.details = details;
        }
    }

    private static String firstOf(JSONObject o, String... keys) {
        for (String k : keys) {
            String v = o.optString(k, "").trim();
            if (v.isEmpty() || "null".equalsIgnoreCase(v) || "0".equals(v) || "0.0".equals(v)) continue;
            return v;
        }
        return "";
    }

    private static Details parseDetails(JSONObject info) {
        Details d = new Details();
        if (info == null) return d;
        d.plot = firstOf(info, "plot", "description", "overview");
        d.cast = firstOf(info, "cast", "actors");
        d.director = firstOf(info, "director");
        d.genre = firstOf(info, "genre");
        d.country = firstOf(info, "country");
        d.duration = firstOf(info, "duration", "episode_run_time");
        d.rating = firstOf(info, "rating", "rating_5based");
        d.released = firstOf(info, "releasedate", "releaseDate", "release_date", "year");
        d.poster = firstOf(info, "movie_image", "cover_big", "cover");
        d.audio = firstOf(info, "audio", "audio_language", "languages");
        d.subs = firstOf(info, "subtitles", "subtitle", "subtitle_language");
        return d;
    }

    /** Everything the panel knows about one film. */
    static void vodDetails(final String base, final String user, final String pass, final int id,
                           final Cb<Details> cb) {
        async("petro-vodinfo", new Work<Details>() {
            public Details run() throws Exception {
                JSONObject o = new JSONObject(Http.get(api(base, user, pass)
                        + "&action=get_vod_info&vod_id=" + id));
                return parseDetails(o.optJSONObject("info"));
            }
        }, cb);
    }

    /** One series: its seasons and episodes, plus everything the panel knows about it. */
    static void seriesData(final String base, final String user, final String pass, final int seriesId,
                           final Cb<SeriesData> cb) {
        async("petro-serdata", new Work<SeriesData>() {
            public SeriesData run() throws Exception {
                String body = Http.get(api(base, user, pass)
                        + "&action=get_series_info&series_id=" + seriesId);
                JSONObject o = new JSONObject(body);
                return new SeriesData(parseSeriesInfo(body), parseDetails(o.optJSONObject("info")));
            }
        }, cb);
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
