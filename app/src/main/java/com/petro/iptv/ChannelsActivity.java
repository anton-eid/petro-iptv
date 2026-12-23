package com.petro.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.inputmethod.InputMethodManager;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * The whole catalogue in one screen: tabs for Live, Movies, Series and Search,
 * the categories of the chosen tab on the left, its items on the right.
 *
 * Only one category is ever loaded, and switching tab drops the previous list,
 * so two catalogues never sit in memory at once on a weak television. Search
 * walks the categories one request at a time, showing what it has found so far
 * instead of freezing the screen.
 */
public class ChannelsActivity extends Activity {

    private static final String FAV_ID = "__fav__";
    private static final int SEC_LIVE = 0;
    private static final int SEC_MOVIES = 1;
    private static final int SEC_SERIES = 2;
    private static final int MAX_RESULTS = 120;

    /** One row in the search results. */
    private static final class Result {
        final int section;
        final int id;
        final String name;
        final String label;
        final String ext;
        final String poster;

        Result(int section, int id, String name, String label, String ext, String poster) {
            this.section = section;
            this.id = id;
            this.name = name;
            this.label = label;
            this.ext = ext;
            this.poster = poster;
        }
    }

    private Prefs prefs;
    private PosterLoader posters;
    private ListView catList, itemList;
    private TextView catTitle, catCount, warnLine, tabLive, tabMovies, tabSeries, searchStatus;
    private View loadingBox, railBox, searchBox;
    private TextView loadingText;
    private EditText searchField;

    private final List<XtreamClient.Category> cats = new ArrayList<XtreamClient.Category>();
    private final List<Object> items = new ArrayList<Object>();
    private final HashSet<String> seen = new HashSet<String>();
    private CategoryAdapter catAdapter;
    private RowAdapter rowAdapter;

    private int section = SEC_LIVE;
    private String currentCat;
    private int loadToken;

    private int searchToken;
    private boolean searchActive;
    private final String[] lastCatId = new String[3];
    private final int[] lastItemPos = new int[3];
    private String query = "";
    private List<Object> stashed;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable runQuery = new Runnable() {
        public void run() { startSearch(); }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = new Prefs(this);
        if (!prefs.hasLogin()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        setContentView(R.layout.activity_channels);
        posters = new PosterLoader(this);

        catList = (ListView) findViewById(R.id.categoryList);
        itemList = (ListView) findViewById(R.id.channelList);
        catTitle = (TextView) findViewById(R.id.catTitle);
        catCount = (TextView) findViewById(R.id.catCount);
        warnLine = (TextView) findViewById(R.id.warnLine);
        loadingBox = findViewById(R.id.loadingBox);
        loadingText = (TextView) findViewById(R.id.loadingText);
        railBox = findViewById(R.id.railBox);
        searchBox = findViewById(R.id.searchBox);
        searchField = (EditText) findViewById(R.id.searchField);
        searchStatus = (TextView) findViewById(R.id.searchStatus);
        tabLive = (TextView) findViewById(R.id.tabLive);
        tabMovies = (TextView) findViewById(R.id.tabMovies);
        tabSeries = (TextView) findViewById(R.id.tabSeries);

        if (prefs.server().toLowerCase(Locale.US).startsWith("http://")) {
            warnLine.setText(R.string.http_warn);
            warnLine.setVisibility(View.VISIBLE);
        }

        catAdapter = new CategoryAdapter();
        rowAdapter = new RowAdapter();
        catList.setAdapter(catAdapter);
        itemList.setAdapter(rowAdapter);

        catList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                selectCategory(position);
            }
        });
        itemList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                open(position);
            }
        });
        itemList.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                Object o = position < items.size() ? items.get(position) : null;
                if (o instanceof XtreamClient.Channel) {
                    XtreamClient.Channel c = (XtreamClient.Channel) o;
                    prefs.toggleFav(c.id, c.name);
                    rowAdapter.notifyDataSetChanged();
                    if (FAV_ID.equals(currentCat)) showFavourites();
                    return true;
                }
                return false;
            }
        });

        tabLive.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { setSection(SEC_LIVE); }
        });
        tabMovies.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { setSection(SEC_MOVIES); }
        });
        tabSeries.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { setSection(SEC_SERIES); }
        });
        searchField.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }

            public void onTextChanged(CharSequence s, int a, int b, int c) { }

            public void afterTextChanged(Editable s) {
                if (!searchActive) return;
                ui.removeCallbacks(runQuery);
                query = s.toString().trim();
                if (query.length() < 2) {
                    cancelSearch();
                    items.clear();
                    rowAdapter.notifyDataSetChanged();
                    searchStatus.setText(R.string.search_min);
                    return;
                }
                searchStatus.setText(R.string.searching);
                ui.postDelayed(runQuery, 450);
            }
        });

        setSection(SEC_LIVE);
        catList.requestFocus();
    }

    // ---- sections ----

    private void setSection(int s) {
        if (section != s) rememberPosition();
        cancelSearch();
        ui.removeCallbacks(runQuery);
        section = s;
        tabLive.setSelected(s == SEC_LIVE);
        tabMovies.setSelected(s == SEC_MOVIES);
        tabSeries.setSelected(s == SEC_SERIES);
        cats.clear();
        items.clear();
        catAdapter.notifyDataSetChanged();
        rowAdapter.notifyDataSetChanged();
        posters.clear();
        currentCat = null;
        catCount.setText("");
        searchActive = false;
        searchBox.setVisibility(View.GONE);
        catTitle.setVisibility(View.VISIBLE);
        catCount.setVisibility(View.VISIBLE);
        searchField.setText("");
        catTitle.setText(s == SEC_LIVE ? R.string.tab_live
                : s == SEC_MOVIES ? R.string.tab_movies : R.string.tab_series);
        loadCategories();
    }

    private void rememberPosition() {
        if (searchActive || section < 0 || section > 2) return;
        lastCatId[section] = currentCat;
        lastItemPos[section] = itemList.getSelectedItemPosition();
    }

    private int restorePosition() {
        int base = section == SEC_LIVE ? 2 : 1;
        String want = lastCatId[section];
        if (want != null) {
            if (FAV_ID.equals(want) && section == SEC_LIVE) return 1;
            for (int i = 0; i < cats.size(); i++) {
                if (cats.get(i).id.equals(want)) return base + i;
            }
        }
        return cats.isEmpty() ? 0 : base;
    }

    private void restoreItemSelection() {
        int p = (section >= 0 && section <= 2 && currentCat != null && currentCat.equals(lastCatId[section]))
                ? lastItemPos[section] : 0;
        if (p > 0 && p < items.size()) itemList.setSelection(p);
        else itemList.setSelection(0);
    }

    private void loadCategories() {
        final int token = ++loadToken;
        showLoading(getString(R.string.loading));
        XtreamClient.Cb<List<XtreamClient.Category>> cb = new XtreamClient.Cb<List<XtreamClient.Category>>() {
            public void ok(List<XtreamClient.Category> value) {
                if (isFinishing() || token != loadToken) return;
                hideLoading();
                cats.clear();
                cats.addAll(value);
                catAdapter.notifyDataSetChanged();
                int pos = restorePosition();
                catList.setSelection(pos);
                selectCategory(pos);
            }

            public void fail(String message) {
                if (isFinishing() || token != loadToken) return;
                hideLoading();
                showError(message, true);
            }
        };
        if (section == SEC_LIVE) XtreamClient.liveCategories(prefs.server(), prefs.user(), prefs.pass(), cb);
        else if (section == SEC_MOVIES) XtreamClient.vodCategories(prefs.server(), prefs.user(), prefs.pass(), cb);
        else XtreamClient.seriesCategories(prefs.server(), prefs.user(), prefs.pass(), cb);
    }

    private void selectCategory(int position) {
        int base = section == SEC_LIVE ? 2 : 1;
        if (position == 0) {
            enterSearch();
            return;
        }
        if (section == SEC_LIVE && position == 1) {
            leaveSearch();
            showFavourites();
            itemList.requestFocus();
            return;
        }
        int index = position - base;
        if (index < 0 || index >= cats.size()) return;
        leaveSearch();
        XtreamClient.Category cat = cats.get(index);
        currentCat = cat.id;
        catTitle.setText(cat.name);
        catCount.setText(R.string.loading);
        items.clear();
        rowAdapter.notifyDataSetChanged();
        posters.clear();
        loadItems(cat);
        itemList.requestFocus();
    }

    private void enterSearch() {
        searchActive = true;
        cancelSearch();
        items.clear();
        rowAdapter.notifyDataSetChanged();
        posters.clear();
        catTitle.setVisibility(View.GONE);
        catCount.setVisibility(View.GONE);
        searchBox.setVisibility(View.VISIBLE);
        searchField.setText("");
        searchStatus.setText(R.string.press_ok_to_type);
        searchField.requestFocus();
        searchField.postDelayed(new Runnable() {
            public void run() {
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(searchField, InputMethodManager.SHOW_IMPLICIT);
            }
        }, 300);
    }

    private void leaveSearch() {
        if (!searchActive) return;
        searchActive = false;
        cancelSearch();
        ui.removeCallbacks(runQuery);
        searchBox.setVisibility(View.GONE);
        catTitle.setVisibility(View.VISIBLE);
        catCount.setVisibility(View.VISIBLE);
        searchField.setText("");
        items.clear();
        rowAdapter.notifyDataSetChanged();
    }

    private void loadItems(final XtreamClient.Category cat) {
        final int token = ++loadToken;
        showLoading(getString(R.string.loading));
        if (section == SEC_LIVE) {
            XtreamClient.liveChannels(prefs.server(), prefs.user(), prefs.pass(), cat.id,
                    new XtreamClient.Cb<List<XtreamClient.Channel>>() {
                        public void ok(List<XtreamClient.Channel> value) {
                            if (isFinishing() || token != loadToken) return;
                            hideLoading();
                            items.clear();
                            items.addAll(value);
                            rowAdapter.notifyDataSetChanged();
                            restoreItemSelection();
                            setCount(items.isEmpty() ? getString(R.string.empty_category)
                                    : items.size() + " " + getString(R.string.channels).toLowerCase(Locale.US));
                        }

                        public void fail(String message) {
                            if (isFinishing() || token != loadToken) return;
                            hideLoading();
                            showError(message, false);
                        }
                    });
        } else if (section == SEC_MOVIES) {
            XtreamClient.vodStreams(prefs.server(), prefs.user(), prefs.pass(), cat.id,
                    new XtreamClient.Cb<List<XtreamClient.VodItem>>() {
                        public void ok(List<XtreamClient.VodItem> value) {
                            if (isFinishing() || token != loadToken) return;
                            hideLoading();
                            items.clear();
                            items.addAll(value);
                            rowAdapter.notifyDataSetChanged();
                            restoreItemSelection();
                            setCount(items.isEmpty() ? getString(R.string.nothing_here)
                                    : items.size() + " " + getString(R.string.tab_movies).toLowerCase(Locale.US));
                        }

                        public void fail(String message) {
                            if (isFinishing() || token != loadToken) return;
                            hideLoading();
                            showError(message, false);
                        }
                    });
        } else {
            XtreamClient.seriesList(prefs.server(), prefs.user(), prefs.pass(), cat.id,
                    new XtreamClient.Cb<List<XtreamClient.SeriesItem>>() {
                        public void ok(List<XtreamClient.SeriesItem> value) {
                            if (isFinishing() || token != loadToken) return;
                            hideLoading();
                            items.clear();
                            items.addAll(value);
                            rowAdapter.notifyDataSetChanged();
                            restoreItemSelection();
                            setCount(items.isEmpty() ? getString(R.string.nothing_here)
                                    : items.size() + " " + getString(R.string.tab_series).toLowerCase(Locale.US));
                        }

                        public void fail(String message) {
                            if (isFinishing() || token != loadToken) return;
                            hideLoading();
                            showError(message, false);
                        }
                    });
        }
    }

    private void setCount(String text) {
        catCount.setText(text);
    }

    private void showFavourites() {
        currentCat = FAV_ID;
        catTitle.setText(R.string.favourites);
        items.clear();
        items.addAll(prefs.favChannels());
        rowAdapter.notifyDataSetChanged();
        itemList.setSelection(0);
        setCount(items.isEmpty() ? getString(R.string.empty_favs)
                : items.size() + " " + getString(R.string.channels).toLowerCase(Locale.US));
    }

    // ---- search ----

    private void cancelSearch() {
        searchToken++;
    }

    private void startSearch() {
        final int token = ++searchToken;
        items.clear();
        seen.clear();
        rowAdapter.notifyDataSetChanged();
        searchStatus.setText(R.string.searching);
        filterStashed();
        if (section == SEC_LIVE) searchLiveCats(token);
        else if (section == SEC_MOVIES) searchVodCats(token);
        else searchSeriesCats(token);
    }

    /** Whatever was already loaded is filtered first, so results appear immediately. */
    private void filterStashed() {
        if (stashed == null) return;
        for (Object o : stashed) {
            if (section == SEC_LIVE && o instanceof XtreamClient.Channel) {
                XtreamClient.Channel c = (XtreamClient.Channel) o;
                addResult(new Result(SEC_LIVE, c.id, c.name, getString(R.string.label_channel), null, null));
            } else if (section == SEC_MOVIES && o instanceof XtreamClient.VodItem) {
                XtreamClient.VodItem v = (XtreamClient.VodItem) o;
                addResult(new Result(SEC_MOVIES, v.id, v.name, getString(R.string.label_movie), v.ext, v.poster));
            } else if (section == SEC_SERIES && o instanceof XtreamClient.SeriesItem) {
                XtreamClient.SeriesItem s = (XtreamClient.SeriesItem) o;
                addResult(new Result(SEC_SERIES, s.id, s.name, getString(R.string.label_series), null, s.cover));
            }
        }
        stashed = null;
        rowAdapter.notifyDataSetChanged();
    }

    private boolean matches(String name) {
        return name != null && name.toLowerCase(Locale.US).contains(query.toLowerCase(Locale.US));
    }

    private void addResult(Result r) {
        if (items.size() >= MAX_RESULTS) return;
        if (!matches(r.name)) return;
        if (!seen.add(r.section + ":" + r.id)) return;
        items.add(r);
    }

    private void searchLiveCats(final int token) {
        XtreamClient.liveCategories(prefs.server(), prefs.user(), prefs.pass(),
                new XtreamClient.Cb<List<XtreamClient.Category>>() {
                    public void ok(List<XtreamClient.Category> value) {
                        searchLiveItems(token, value, 0);
                    }

                    public void fail(String message) {
                        finishSearch(token);
                    }
                });
    }

    private void searchLiveItems(final int token, final List<XtreamClient.Category> catsOf, final int index) {
        if (token != searchToken || isFinishing()) return;
        if (index >= catsOf.size()) {
            finishSearch(token);
            return;
        }
        searchStatus.setText(getString(R.string.searching) + "  "
                + getString(R.string.label_channel).toLowerCase(Locale.US) + "  " + (index + 1) + "/" + catsOf.size());
        XtreamClient.liveChannels(prefs.server(), prefs.user(), prefs.pass(), catsOf.get(index).id,
                new XtreamClient.Cb<List<XtreamClient.Channel>>() {
                    public void ok(List<XtreamClient.Channel> value) {
                        if (token != searchToken) return;
                        for (XtreamClient.Channel c : value) {
                            addResult(new Result(SEC_LIVE, c.id, c.name, getString(R.string.label_channel), null, null));
                        }
                        rowAdapter.notifyDataSetChanged();
                        searchLiveItems(token, catsOf, index + 1);
                    }

                    public void fail(String message) {
                        searchLiveItems(token, catsOf, index + 1);
                    }
                });
    }

    private void searchVodCats(final int token) {
        if (token != searchToken) return;
        XtreamClient.vodCategories(prefs.server(), prefs.user(), prefs.pass(),
                new XtreamClient.Cb<List<XtreamClient.Category>>() {
                    public void ok(List<XtreamClient.Category> value) {
                        searchVodItems(token, value, 0);
                    }

                    public void fail(String message) {
                        searchSeriesCats(token);
                    }
                });
    }

    private void searchVodItems(final int token, final List<XtreamClient.Category> catsOf, final int index) {
        if (token != searchToken || isFinishing()) return;
        if (index >= catsOf.size()) {
            finishSearch(token);
            return;
        }
        searchStatus.setText(getString(R.string.searching) + "  "
                + getString(R.string.label_movie).toLowerCase(Locale.US) + "  " + (index + 1) + "/" + catsOf.size());
        XtreamClient.vodStreams(prefs.server(), prefs.user(), prefs.pass(), catsOf.get(index).id,
                new XtreamClient.Cb<List<XtreamClient.VodItem>>() {
                    public void ok(List<XtreamClient.VodItem> value) {
                        if (token != searchToken) return;
                        for (XtreamClient.VodItem v : value) {
                            addResult(new Result(SEC_MOVIES, v.id, v.name, getString(R.string.label_movie), v.ext, v.poster));
                        }
                        rowAdapter.notifyDataSetChanged();
                        searchVodItems(token, catsOf, index + 1);
                    }

                    public void fail(String message) {
                        searchVodItems(token, catsOf, index + 1);
                    }
                });
    }

    private void searchSeriesCats(final int token) {
        if (token != searchToken) return;
        XtreamClient.seriesCategories(prefs.server(), prefs.user(), prefs.pass(),
                new XtreamClient.Cb<List<XtreamClient.Category>>() {
                    public void ok(List<XtreamClient.Category> value) {
                        searchSeriesItems(token, value, 0);
                    }

                    public void fail(String message) {
                        finishSearch(token);
                    }
                });
    }

    private void searchSeriesItems(final int token, final List<XtreamClient.Category> catsOf, final int index) {
        if (token != searchToken || isFinishing()) return;
        if (index >= catsOf.size()) {
            finishSearch(token);
            return;
        }
        searchStatus.setText(getString(R.string.searching) + "  "
                + getString(R.string.label_series).toLowerCase(Locale.US) + "  " + (index + 1) + "/" + catsOf.size());
        XtreamClient.seriesList(prefs.server(), prefs.user(), prefs.pass(), catsOf.get(index).id,
                new XtreamClient.Cb<List<XtreamClient.SeriesItem>>() {
                    public void ok(List<XtreamClient.SeriesItem> value) {
                        if (token != searchToken) return;
                        for (XtreamClient.SeriesItem s : value) {
                            addResult(new Result(SEC_SERIES, s.id, s.name, getString(R.string.label_series), null, s.cover));
                        }
                        rowAdapter.notifyDataSetChanged();
                        searchSeriesItems(token, catsOf, index + 1);
                    }

                    public void fail(String message) {
                        searchSeriesItems(token, catsOf, index + 1);
                    }
                });
    }

    private void finishSearch(int token) {
        if (token != searchToken) return;
        searchStatus.setText(items.isEmpty()
                ? getString(R.string.no_matches)
                : items.size() + " " + getString(R.string.results));
    }

    // ---- actions ----

    private void open(int position) {
        if (position < 0 || position >= items.size()) return;
        Object o = items.get(position);
        if (o instanceof XtreamClient.Channel) {
            XtreamClient.Channel c = (XtreamClient.Channel) o;
            playLive(c.id, c.name);
        } else if (o instanceof XtreamClient.VodItem) {
            XtreamClient.VodItem v = (XtreamClient.VodItem) o;
            playMovie(v.id, v.name, v.ext);
        } else if (o instanceof XtreamClient.SeriesItem) {
            XtreamClient.SeriesItem s = (XtreamClient.SeriesItem) o;
            openSeries(s.id, s.name);
        } else if (o instanceof Result) {
            Result r = (Result) o;
            if (r.section == SEC_LIVE) playLive(r.id, r.name);
            else if (r.section == SEC_MOVIES) playMovie(r.id, r.name, r.ext);
            else openSeries(r.id, r.name);
        }
    }

    private void playLive(int id, String name) {
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("id", id);
        i.putExtra("name", name);
        i.putExtra("kind", "live");
        startActivity(i);
    }

    private void playMovie(int id, String name, String ext) {
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("id", id);
        i.putExtra("name", name);
        i.putExtra("kind", "movie");
        i.putExtra("ext", ext);
        startActivity(i);
    }

    private void openSeries(int id, String name) {
        Intent i = new Intent(this, SeriesActivity.class);
        i.putExtra("id", id);
        i.putExtra("name", name);
        startActivity(i);
    }

    private void showLoading(String message) {
        loadingText.setText(message);
        loadingBox.setVisibility(View.VISIBLE);
    }

    private void hideLoading() {
        loadingBox.setVisibility(View.GONE);
    }

    private void showError(String message, final boolean categories) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.app_name)
                .setMessage(message)
                .setPositiveButton("Try again", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (categories) loadCategories();
                        else if (currentCat != null && !FAV_ID.equals(currentCat)) {
                            for (int i = 0; i < cats.size(); i++) {
                                if (cats.get(i).id.equals(currentCat)) {
                                    loadItems(cats.get(i));
                                    break;
                                }
                            }
                        }
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            showMenu();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK && searchActive) {
            leaveSearch();
            catList.requestFocus();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /** MENU: favourite the highlighted channel, or open the account. */
    private void showMenu() {
        final XtreamClient.Channel current = selectedChannel();
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(R.string.account_item);
        if (current != null) {
            boolean fav = prefs.isFav(current.id);
            b.setItems(new CharSequence[]{
                    getString(fav ? R.string.favourite_remove : R.string.favourite_add),
                    getString(R.string.account)
            }, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int which) {
                    if (which == 0) {
                        prefs.toggleFav(current.id, current.name);
                        rowAdapter.notifyDataSetChanged();
                        if (FAV_ID.equals(currentCat)) showFavourites();
                    } else {
                        showAccount();
                    }
                }
            });
            b.setNegativeButton(R.string.cancel, null);
        } else {
            b.setMessage(prefs.server() + "\n" + prefs.user())
                    .setPositiveButton(R.string.sign_out, new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int which) {
                            prefs.signOut();
                            startActivity(new Intent(ChannelsActivity.this, LoginActivity.class));
                            finish();
                        }
                    })
                    .setNegativeButton(R.string.cancel, null);
        }
        b.show();
    }

    private XtreamClient.Channel selectedChannel() {
        int pos = itemList.getSelectedItemPosition();
        if (pos == ListView.INVALID_POSITION) pos = 0;
        if (pos < 0 || pos >= items.size()) return null;
        Object o = items.get(pos);
        return o instanceof XtreamClient.Channel ? (XtreamClient.Channel) o : null;
    }

    private void showAccount() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.account)
                .setMessage(prefs.server() + "\n" + prefs.user())
                .setPositiveButton(R.string.sign_out, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        prefs.signOut();
                        startActivity(new Intent(ChannelsActivity.this, LoginActivity.class));
                        finish();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ---- adapters ----

    private final class CategoryAdapter extends BaseAdapter {
        public int getCount() { return cats.size() + (section == SEC_LIVE ? 2 : 1); }

        public Object getItem(int position) { return position; }

        public long getItemId(int position) { return position; }

        public View getView(int position, View convertView, ViewGroup parent) {
            TextView v = (TextView) (convertView == null
                    ? LayoutInflater.from(ChannelsActivity.this).inflate(R.layout.item_category, parent, false)
                    : convertView);
            int base = section == SEC_LIVE ? 2 : 1;
            if (position == 0) v.setText(R.string.search_row);
            else if (section == SEC_LIVE && position == 1) v.setText(R.string.favourites);
            else v.setText(cats.get(position - base).name);
            return v;
        }
    }

    private final class RowAdapter extends BaseAdapter {
        public int getCount() { return items.size(); }

        public Object getItem(int position) { return items.get(position); }

        public long getItemId(int position) { return position; }

        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView;
            if (v == null) {
                v = LayoutInflater.from(ChannelsActivity.this).inflate(R.layout.item_row, parent, false);
            }
            ImageView poster = (ImageView) v.findViewById(R.id.rowPoster);
            TextView title = (TextView) v.findViewById(R.id.rowTitle);
            TextView sub = (TextView) v.findViewById(R.id.rowSub);
            TextView star = (TextView) v.findViewById(R.id.rowStar);
            TextView num = (TextView) v.findViewById(R.id.rowNum);

            Object o = items.get(position);
            poster.setVisibility(View.GONE);
            poster.setTag(null);
            sub.setVisibility(View.GONE);
            star.setText("");
            num.setText("");

            if (o instanceof XtreamClient.Channel) {
                XtreamClient.Channel c = (XtreamClient.Channel) o;
                title.setText(c.name);
                star.setText(prefs.isFav(c.id) ? "\u2605" : "");
                num.setText(c.num > 0 ? String.valueOf(c.num) : "");
            } else if (o instanceof XtreamClient.VodItem) {
                XtreamClient.VodItem m = (XtreamClient.VodItem) o;
                title.setText(m.name);
                String meta = metaOf(m.year, m.rating);
                if (!meta.isEmpty()) {
                    sub.setText(meta);
                    sub.setVisibility(View.VISIBLE);
                }
                poster.setVisibility(View.VISIBLE);
                posters.load(m.poster, poster);
            } else if (o instanceof XtreamClient.SeriesItem) {
                XtreamClient.SeriesItem s = (XtreamClient.SeriesItem) o;
                title.setText(s.name);
                poster.setVisibility(View.VISIBLE);
                posters.load(s.cover, poster);
            } else if (o instanceof Result) {
                Result r = (Result) o;
                title.setText(r.name);
                sub.setText(r.label);
                sub.setVisibility(View.VISIBLE);
                if (r.section == SEC_LIVE) {
                    star.setText(prefs.isFav(r.id) ? "\u2605" : "");
                } else {
                    poster.setVisibility(View.VISIBLE);
                    posters.load(r.poster, poster);
                }
            }
            return v;
        }
    }

    private String metaOf(int year, String rating) {
        StringBuilder sb = new StringBuilder();
        if (year > 0) sb.append(year);
        if (rating != null && !rating.isEmpty()) {
            if (sb.length() > 0) sb.append("  \u00b7  ");
            sb.append(rating);
        }
        return sb.toString();
    }
}
