package com.petro.iptv;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Talks to an Xtream Codes provider. Only the calls this app needs: check the
 * login, list live categories, list the channels in one category.
 * Everything is fetched one category at a time so a huge provider never lands
 * in memory all at once.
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
        final String catId;

        Channel(int id, String name, int num, String catId) {
            this.id = id;
            this.name = name;
            this.num = num;
            this.catId = catId;
        }
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private XtreamClient() { }

    private static String api(String base, String user, String pass) {
        return base + "/player_api.php?username=" + Http.enc(user) + "&password=" + Http.enc(pass);
    }

    /** Bases to try: the address as given, plus the plain-http twin when https is used. */
    private static List<String> bases(String base) {
        List<String> out = new ArrayList<String>(2);
        out.add(base);
        if (base.toLowerCase().startsWith("https://")) {
            out.add("http://" + base.substring(8));
        }
        return out;
    }

    /** Checks the details against the provider. Returns the working base URL. */
    static void login(final String rawBase, final String user, final String pass, final Cb<String> cb) {
        final String base = Http.normalizeBase(rawBase);
        new Thread(new Runnable() {
            public void run() {
                String okBase = null;
                String err = null;
                for (String b : bases(base)) {
                    try {
                        String body = Http.get(api(b, user, pass));
                        JSONObject o = new JSONObject(body);
                        JSONObject ui = o.optJSONObject("user_info");
                        if (ui == null) {
                            err = "That address answered, but not like an IPTV server. Check the URL.";
                            continue;
                        }
                        int auth = ui.optInt("auth", 0);
                        String status = ui.optString("status", "");
                        if (auth == 1 || "active".equalsIgnoreCase(status)) {
                            okBase = b;
                            break;
                        }
                        final String bad = status.isEmpty()
                                ? "Login failed. Check the username and password."
                                : "This account is not active (" + status + ").";
                        MAIN.post(new Runnable() {
                            public void run() { cb.fail(bad); }
                        });
                        return;
                    } catch (Exception e) {
                        err = Http.describe(e);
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

    static void categories(final String base, final String user, final String pass, final Cb<List<Category>> cb) {
        new Thread(new Runnable() {
            public void run() {
                List<Category> list = null;
                String err = null;
                try {
                    String body = Http.get(api(base, user, pass) + "&action=get_live_categories");
                    JSONArray arr = new JSONArray(body);
                    list = new ArrayList<Category>(arr.length());
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o == null) continue;
                        String id = o.optString("category_id", "");
                        String name = o.optString("category_name", "");
                        if (id.isEmpty() || name.isEmpty()) continue;
                        list.add(new Category(id, name));
                    }
                } catch (Exception e) {
                    err = Http.describe(e);
                }
                final List<Category> okList = list;
                final String errFinal = err;
                MAIN.post(new Runnable() {
                    public void run() {
                        if (okList != null) cb.ok(okList);
                        else cb.fail(errFinal == null ? "Could not load the categories." : errFinal);
                    }
                });
            }
        }, "petro-cats").start();
    }

    static void channels(final String base, final String user, final String pass, final String catId,
                         final Cb<List<Channel>> cb) {
        new Thread(new Runnable() {
            public void run() {
                List<Channel> list = null;
                String err = null;
                try {
                    String body = Http.get(api(base, user, pass) + "&action=get_live_streams&category_id=" + Http.enc(catId));
                    JSONArray arr = new JSONArray(body);
                    list = new ArrayList<Channel>(arr.length());
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o == null) continue;
                        int id = o.optInt("stream_id", 0);
                        String name = o.optString("name", "");
                        if (id <= 0 || name.isEmpty()) continue;
                        list.add(new Channel(id, name, o.optInt("num", 0), catId));
                    }
                } catch (Exception e) {
                    err = Http.describe(e);
                }
                final List<Channel> okList = list;
                final String errFinal = err;
                MAIN.post(new Runnable() {
                    public void run() {
                        if (okList != null) cb.ok(okList);
                        else cb.fail(errFinal == null ? "Could not load the channels." : errFinal);
                    }
                });
            }
        }, "petro-chans").start();
    }
}
