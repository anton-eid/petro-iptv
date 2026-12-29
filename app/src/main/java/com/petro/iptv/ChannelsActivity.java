package com.petro.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A section: every category in a rail on the left, the selected category's items
 * in a grid on the right. One request per category as he moves, cancelled if he
 * moves on, and the last few categories are kept so stepping back is instant.
 */
public class ChannelsActivity extends Activity {

    private static final int SEC_LIVE = 0;
    private static final int SEC_MOVIES = 1;
    private static final int SEC_SERIES = 2;
    private static final int CACHE_CATEGORIES = 3;

    private Prefs prefs;
    private PosterLoader posters;

    private TextView sectionLabel, catTitle, catCount, searchStatus, loadingText;
    private ListView catList, resultList;
    private int continueCount;
    private GridView grid;
    private EditText searchField;
    private View searchLayer, loadingBox;

    private final List<XtreamClient.Category> cats = new ArrayList<XtreamClient.Category>();
    private final Map<String, Integer> counts = new HashMap<String, Integer>();
    private final Map<String, List<Object>> cache =
            new LinkedHashMap<String, List<Object>>(4, 0.75f, true) {
                protected boolean removeEldestEntry(Map.Entry<String, List<Object>> eldest) {
                    return size() > CACHE_CATEGORIES;
                }
            };

    private final List<Object> shown = new ArrayList<Object>();
    private final List<Object> results = new ArrayList<Object>();
    private CatAdapter catAdapter;
    private TileAdapter tileAdapter;
    private ResultAdapter resultAdapter;

    private int section = SEC_LIVE;
    private int favCount;
    private int loadToken;
    private int currentCat = -1;
    private boolean catLoading;
    private int pendingPos = -1;
    private int tileWpx, tileHpx;
    private final Runnable pending = new Runnable() {
        public void run() { loadCategoryNow(pendingPos); }
    };
    private boolean searching;
    private int searchToken;
    private String query = "";
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable runQuery = new Runnable() {
        public void run() { startSearch(); }
    };

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(UiFit.wrap(base));
    }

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

        sectionLabel = (TextView) findViewById(R.id.sectionLabel);
        catList = (ListView) findViewById(R.id.categoryList);
        catTitle = (TextView) findViewById(R.id.catTitle);
        catCount = (TextView) findViewById(R.id.catCount);
        grid = (GridView) findViewById(R.id.grid);
        searchLayer = findViewById(R.id.searchLayer);
        searchField = (EditText) findViewById(R.id.searchField);
        searchStatus = (TextView) findViewById(R.id.searchStatus);
        resultList = (ListView) findViewById(R.id.channelList);

        loadingBox = findViewById(R.id.loadingBox);
        loadingText = (TextView) findViewById(R.id.loadingText);

        catAdapter = new CatAdapter();
        tileAdapter = new TileAdapter();
        resultAdapter = new ResultAdapter();
        catList.setAdapter(catAdapter);
        grid.setAdapter(tileAdapter);
        resultList.setAdapter(resultAdapter);

        catList.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                showCategory(position);
            }

            public void onNothingSelected(AdapterView<?> parent) { }
        });
        catList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                showCategory(position);
                grid.requestFocus();
            }
        });
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < shown.size()) {
                    Object o = shown.get(position);
                    if (o instanceof ContinueStore.Item) resume((ContinueStore.Item) o);
                    else open(o);
                }
            }
        });
        grid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= shown.size()) return false;
                Object o = shown.get(position);
                String key = favKey();
                if (o instanceof XtreamClient.Channel) {
                    XtreamClient.Channel c = (XtreamClient.Channel) o;
                    prefs.toggleFav(key, c.id, c.name, c.icon);
                } else if (o instanceof XtreamClient.VodItem) {
                    XtreamClient.VodItem m = (XtreamClient.VodItem) o;
                    prefs.toggleFav(key, m.id, m.name, m.poster);
                } else if (o instanceof XtreamClient.SeriesItem) {
                    XtreamClient.SeriesItem sr = (XtreamClient.SeriesItem) o;
                    prefs.toggleFav(key, sr.id, sr.name, sr.cover);
                } else if (o instanceof FavItem) {
                    FavItem f = (FavItem) o;
                    prefs.toggleFav(key, f.id, f.name, f.poster);
                } else {
                    return false;
                }
                refreshFavourites();
                tileAdapter.notifyDataSetChanged();
                return true;
            }
        });
        grid.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) { }
            public void onNothingSelected(AdapterView<?> parent) { }
        });
        resultList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < results.size()) play(results.get(position));
            }
        });

        searchField.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) {
                if (!searching) return;
                ui.removeCallbacks(runQuery);
                query = s.toString().trim();
                if (query.length() < 2) {
                    searchToken++;
                    results.clear();
                    resultAdapter.notifyDataSetChanged();
                    searchStatus.setText(R.string.search_min);
                    return;
                }
                searchStatus.setText(R.string.searching);
                ui.postDelayed(runQuery, 450);
            }
        });

        setSection(getIntent().getIntExtra("section", SEC_LIVE));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshFavourites();
        refreshContinue();
    }

    /** The section's own key for its favourites, so the three never mix. */
    private String favKey() {
        return section == SEC_MOVIES ? "movie" : section == SEC_SERIES ? "series" : "live";
    }

    /** Rows above the categories: Favourites first, then Continue Watching, each only when it has something. */
    private int leads() {
        return (favCount > 0 ? 1 : 0) + (continueCount > 0 ? 1 : 0);
    }

    private void refreshFavourites() {
        int before = favCount;
        favCount = prefs.favCount(favKey());
        catAdapter.notifyDataSetChanged();
        if (favCount == before) return;
        int at = catList.getSelectedItemPosition();
        if (favCount > 0 && at == 0) showFavourites();
        else if (favCount == 0 && at == 0 && !cats.isEmpty()) showCategory(0);
    }

    private void showFavourites() {
        String key = favKey();
        java.util.List<FavItem> list = prefs.favItems(key);
        catTitle.setText(R.string.favourites_title);
        catCount.setText(list.size() + " " + getString(R.string.titles));
        shown.clear();
        shown.addAll(list);
        tileAdapter.notifyDataSetChanged();
        grid.setSelection(0);
    }

    /** The first rail entry, there only when this section has something half watched. */
    private void refreshContinue() {
        String kind = section == SEC_LIVE ? "" : (section == SEC_MOVIES ? "movie" : "episode");
        continueCount = kind.isEmpty() ? 0
                : ContinueStore.get(this).forSection(kind).size();
        catAdapter.notifyDataSetChanged();
        if (continueCount > 0 && catList.getSelectedItemPosition() == 0) {
            showContinue();
        }
    }

    private void showContinue() {
        String kind = section == SEC_MOVIES ? "movie" : "episode";
        java.util.List<ContinueStore.Item> list = ContinueStore.get(this).forSection(kind);
        catTitle.setText(R.string.continue_watching);
        catCount.setText(list.size() + " " + getString(R.string.titles));
        shown.clear();
        shown.addAll(list);
        tileAdapter.notifyDataSetChanged();
        grid.setSelection(0);
    }

    private void resume(ContinueStore.Item it) {
        Intent i = new Intent(this, PlayerActivity.class);
        if ("local".equals(it.kind)) {
            i.putExtra("file", it.file);
            i.putExtra("kind", "local");
        } else {
            i.putExtra("id", it.id);
            i.putExtra("kind", it.kind);
            i.putExtra("ext", it.ext);
        }
        i.putExtra("name", it.name);
        i.putExtra("poster", it.poster);
        i.putExtra("startMs", it.pos);
        startActivity(i);
    }

    private void setSection(int s) {
        loadToken++;
        searchToken++;
        ui.removeCallbacks(pending);
        searching = false;
        currentCat = -1;
        catLoading = false;
        section = s;
        sectionLabel.setText(s == SEC_LIVE ? R.string.tab_live
                : s == SEC_MOVIES ? R.string.tab_movies : R.string.tab_series);
        searchLayer.setVisibility(View.GONE);
        cats.clear();
        counts.clear();
        cache.clear();
        shown.clear();
        results.clear();
        catAdapter.notifyDataSetChanged();
        tileAdapter.notifyDataSetChanged();
        resultAdapter.notifyDataSetChanged();
        posters.clear();
        catTitle.setText(s == SEC_LIVE ? R.string.tab_live
                : s == SEC_MOVIES ? R.string.tab_movies : R.string.tab_series);
        catCount.setText("");
        loadCategories();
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
                if (cats.isEmpty()) {
                    catTitle.setText(R.string.nothing_here);
                    return;
                }
                refreshContinue();
                catList.setSelection(0);
                catList.requestFocus();
                showCategory(0);
            }

            public void fail(String message) {
                if (isFinishing() || token != loadToken) return;
                hideLoading();
                showError(message);
            }
        };
        if (section == SEC_LIVE) XtreamClient.liveCategories(prefs.server(), prefs.user(), prefs.pass(), cb);
        else if (section == SEC_MOVIES) XtreamClient.vodCategories(prefs.server(), prefs.user(), prefs.pass(), cb);
        else XtreamClient.seriesCategories(prefs.server(), prefs.user(), prefs.pass(), cb);
    }

    /** One category: cached if it was seen in the last few moves, fetched otherwise. */
    private void showCategory(int position) {
        if (favCount > 0 && position == 0) {
            showFavourites();
            return;
        }
        if (continueCount > 0 && position == (favCount > 0 ? 1 : 0)) {
            showContinue();
            return;
        }
        int index = position - leads();
        if (index < 0 || index >= cats.size()) return;
        final XtreamClient.Category cat = cats.get(index);
        catTitle.setText(cat.name);
        List<Object> hit = cache.get(cat.id);
        if (hit != null) {
            ui.removeCallbacks(pending);
            currentCat = position;
            catLoading = false;
            apply(cat, hit);
            return;
        }
        if (position == currentCat && catLoading) return;
        currentCat = position;
        catLoading = true;
        shown.clear();
        tileAdapter.notifyDataSetChanged();
        catCount.setText(R.string.loading);
        pendingPos = position;
        ui.removeCallbacks(pending);
        ui.postDelayed(pending, 200);
    }

    /** The request itself, 200ms after the focus stopped moving. */
    private void loadCategoryNow(final int position) {
        int index = position - leads();
        if (index < 0 || index >= cats.size()) return;
        final XtreamClient.Category cat = cats.get(index);
        List<Object> hit = cache.get(cat.id);
        if (hit != null) {
            catLoading = false;
            apply(cat, hit);
            return;
        }
        final int token = ++loadToken;
        if (section == SEC_LIVE) {
            XtreamClient.liveChannels(prefs.server(), prefs.user(), prefs.pass(), cat.id,
                    new XtreamClient.Cb<List<XtreamClient.Channel>>() {
                        public void ok(List<XtreamClient.Channel> value) {
                            if (isFinishing() || token != loadToken) return;
                            catLoading = false;
                            List<Object> list = new ArrayList<Object>(value);
                            cache.put(cat.id, list);
                            apply(cat, list);
                        }

                        public void fail(String message) {
                            if (isFinishing() || token != loadToken) return;
                            catLoading = false;
                            catCount.setText(message);
                        }
                    });
        } else if (section == SEC_MOVIES) {
            XtreamClient.vodStreams(prefs.server(), prefs.user(), prefs.pass(), cat.id,
                    new XtreamClient.Cb<List<XtreamClient.VodItem>>() {
                        public void ok(List<XtreamClient.VodItem> value) {
                            if (isFinishing() || token != loadToken) return;
                            catLoading = false;
                            List<Object> list = new ArrayList<Object>(value);
                            cache.put(cat.id, list);
                            apply(cat, list);
                        }

                        public void fail(String message) {
                            if (isFinishing() || token != loadToken) return;
                            catLoading = false;
                            catCount.setText(message);
                        }
                    });
        } else {
            XtreamClient.seriesList(prefs.server(), prefs.user(), prefs.pass(), cat.id,
                    new XtreamClient.Cb<List<XtreamClient.SeriesItem>>() {
                        public void ok(List<XtreamClient.SeriesItem> value) {
                            if (isFinishing() || token != loadToken) return;
                            catLoading = false;
                            List<Object> list = new ArrayList<Object>(value);
                            cache.put(cat.id, list);
                            apply(cat, list);
                        }

                        public void fail(String message) {
                            if (isFinishing() || token != loadToken) return;
                            catLoading = false;
                            catCount.setText(message);
                        }
                    });
        }
    }

    private void apply(XtreamClient.Category cat, List<Object> items) {
        catLoading = false;
        shown.clear();
        shown.addAll(items);
        tileAdapter.notifyDataSetChanged();
        grid.setSelection(0);
        catTitle.setText(cat.name);
        catCount.setText(items.isEmpty() ? getString(R.string.nothing_here)
                : items.size() + " " + (section == SEC_LIVE ? getString(R.string.channels).toLowerCase(Locale.US)
                : section == SEC_MOVIES ? getString(R.string.tab_movies).toLowerCase(Locale.US)
                : getString(R.string.tab_series).toLowerCase(Locale.US)));
        counts.put(cat.id, items.size());
        catAdapter.notifyDataSetChanged();
    }

    /** A film opens its own screen, where Play and Download sit together. */
    private void open(Object o) {
        if (o instanceof FavItem) {
            FavItem f = (FavItem) o;
            if ("movie".equals(f.kind)) {
                Intent i = new Intent(this, FilmDetailActivity.class);
                i.putExtra("kind", "movie");
                i.putExtra("id", f.id);
                i.putExtra("name", f.name);
                i.putExtra("poster", f.poster);
                startActivity(i);
            } else if ("series".equals(f.kind)) {
                Intent i = new Intent(this, SeriesActivity.class);
                i.putExtra("id", f.id);
                i.putExtra("name", f.name);
                startActivity(i);
            } else {
                Intent i = new Intent(this, PlayerActivity.class);
                i.putExtra("id", f.id);
                i.putExtra("name", f.name);
                i.putExtra("kind", "live");
                startActivity(i);
            }
            return;
        }
        if (o instanceof XtreamClient.VodItem) {
            XtreamClient.VodItem m = (XtreamClient.VodItem) o;
            Intent i = new Intent(this, FilmDetailActivity.class);
            i.putExtra("kind", "movie");
            i.putExtra("id", m.id);
            i.putExtra("name", m.name);
            i.putExtra("ext", m.ext);
            i.putExtra("poster", m.poster);
            String sub = m.year > 0 ? String.valueOf(m.year) : "";
            if (m.rating != null && !m.rating.isEmpty()) sub = sub.isEmpty() ? m.rating : sub + "  \u00b7  " + m.rating;
            i.putExtra("sub", sub);
            startActivity(i);
        } else {
            play(o);
        }
    }

    private void play(Object o) {
        Intent i;
        if (o instanceof XtreamClient.Channel) {
            i = new Intent(this, PlayerActivity.class);
            i.putExtra("id", ((XtreamClient.Channel) o).id);
            i.putExtra("name", ((XtreamClient.Channel) o).name);
            i.putExtra("kind", "live");
        } else if (o instanceof XtreamClient.VodItem) {
            i = new Intent(this, PlayerActivity.class);
            i.putExtra("id", ((XtreamClient.VodItem) o).id);
            i.putExtra("name", ((XtreamClient.VodItem) o).name);
            i.putExtra("kind", "movie");
            i.putExtra("ext", ((XtreamClient.VodItem) o).ext);
            i.putExtra("poster", ((XtreamClient.VodItem) o).poster);
        } else if (o instanceof XtreamClient.SeriesItem) {
            i = new Intent(this, SeriesActivity.class);
            i.putExtra("id", ((XtreamClient.SeriesItem) o).id);
            i.putExtra("name", ((XtreamClient.SeriesItem) o).name);
        } else {
            return;
        }
        startActivity(i);
    }

    // ---------- search (per section, unchanged behaviour) ----------

    private void enterSearch() {
        searching = true;
        searchToken++;
        results.clear();
        resultAdapter.notifyDataSetChanged();
        searchLayer.setVisibility(View.VISIBLE);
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
        if (!searching) return;
        searching = false;
        searchToken++;
        ui.removeCallbacks(runQuery);
        searchLayer.setVisibility(View.GONE);
        searchField.setText("");
        results.clear();
        resultAdapter.notifyDataSetChanged();
        catList.requestFocus();
    }

    private void startSearch() {
        final int token = ++searchToken;
        results.clear();
        resultAdapter.notifyDataSetChanged();
        searchStatus.setText(R.string.searching);
        searchCats(token);
    }

    private void searchCats(final int token) {
        XtreamClient.Cb<List<XtreamClient.Category>> cb = new XtreamClient.Cb<List<XtreamClient.Category>>() {
            public void ok(List<XtreamClient.Category> value) {
                searchItems(token, value, 0);
            }

            public void fail(String message) {
                finishSearch(token);
            }
        };
        if (section == SEC_LIVE) XtreamClient.liveCategories(prefs.server(), prefs.user(), prefs.pass(), cb);
        else if (section == SEC_MOVIES) XtreamClient.vodCategories(prefs.server(), prefs.user(), prefs.pass(), cb);
        else XtreamClient.seriesCategories(prefs.server(), prefs.user(), prefs.pass(), cb);
    }

    private void searchItems(final int token, final List<XtreamClient.Category> list, final int index) {
        if (token != searchToken || isFinishing()) return;
        if (index >= list.size()) {
            finishSearch(token);
            return;
        }
        searchStatus.setText(getString(R.string.searching) + "  " + (index + 1) + "/" + list.size());
        final String catId = list.get(index).id;
        if (section == SEC_LIVE) {
            XtreamClient.liveChannels(prefs.server(), prefs.user(), prefs.pass(), catId,
                    new XtreamClient.Cb<List<XtreamClient.Channel>>() {
                        public void ok(List<XtreamClient.Channel> value) {
                            if (token != searchToken) return;
                            for (XtreamClient.Channel c : value) addResult(c, c.name);
                            searchItems(token, list, index + 1);
                        }

                        public void fail(String m) { searchItems(token, list, index + 1); }
                    });
        } else if (section == SEC_MOVIES) {
            XtreamClient.vodStreams(prefs.server(), prefs.user(), prefs.pass(), catId,
                    new XtreamClient.Cb<List<XtreamClient.VodItem>>() {
                        public void ok(List<XtreamClient.VodItem> value) {
                            if (token != searchToken) return;
                            for (XtreamClient.VodItem v : value) addResult(v, v.name);
                            searchItems(token, list, index + 1);
                        }

                        public void fail(String m) { searchItems(token, list, index + 1); }
                    });
        } else {
            XtreamClient.seriesList(prefs.server(), prefs.user(), prefs.pass(), catId,
                    new XtreamClient.Cb<List<XtreamClient.SeriesItem>>() {
                        public void ok(List<XtreamClient.SeriesItem> value) {
                            if (token != searchToken) return;
                            for (XtreamClient.SeriesItem s : value) addResult(s, s.name);
                            searchItems(token, list, index + 1);
                        }

                        public void fail(String m) { searchItems(token, list, index + 1); }
                    });
        }
    }

    private void addResult(Object o, String name) {
        if (name == null) return;
        if (!name.toLowerCase(Locale.US).contains(query.toLowerCase(Locale.US))) return;
        results.add(o);
        resultAdapter.notifyDataSetChanged();
    }

    private void finishSearch(int token) {
        if (token != searchToken) return;
        searchStatus.setText(results.isEmpty()
                ? getString(R.string.no_matches)
                : results.size() + " " + getString(R.string.results));
    }

    // ---------- keys, dialogs, adapters ----------

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && searching) {
            leaveSearch();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            showRemoteMenu();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /** The remote's MENU key: the only way to search or see the account from inside a section. */
    private void showRemoteMenu() {
        new AlertDialog.Builder(this)
                .setItems(new CharSequence[]{getString(R.string.search_section),
                                getString(R.string.downloads), getString(R.string.account)},
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int which) {
                                if (which == 0) enterSearch();
                                else if (which == 1) startActivity(new Intent(ChannelsActivity.this, DownloadsActivity.class));
                                else showSettings();
                            }
                        })
                .show();
    }

    private void showSettings() {
        String ver = "";
        try {
            ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.settings)
                .setMessage(getString(R.string.signed_in_as) + "\n" + prefs.server() + "\n" + prefs.user()
                        + "\n\n" + getString(R.string.version) + " " + ver)
                .setPositiveButton(R.string.close, null)
                .show();
    }

    private void showLoading(String message) {
        loadingText.setText(message);
        loadingBox.setVisibility(View.VISIBLE);
    }

    private void hideLoading() {
        loadingBox.setVisibility(View.GONE);
    }

    private void showError(String message) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.app_name)
                .setMessage(message)
                .setPositiveButton("Try again", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) { loadCategories(); }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** More, smaller posters per row: five or six across on a phone, six on a television. */
    private void sizeGrid() {
        int avail = grid.getWidth() - grid.getPaddingLeft() - grid.getPaddingRight();
        if (avail <= 0) return;
        int density = Math.max(1, Tiles.dp(this, 1));
        int paneDp = avail / density;
        int cols = paneDp < 480 ? 5 : 6;
        cols = Math.max(3, Math.min(cols, paneDp / 60));
        int cell = avail / cols;
        tileWpx = Math.max(Tiles.dp(this, 44), cell - Tiles.dp(this, 6));
        tileHpx = tileWpx * Tiles.TILE_H / Tiles.TILE_W;
        grid.setNumColumns(cols);
        tileAdapter.notifyDataSetChanged();
    }

    private int tileW() { return tileWpx > 0 ? tileWpx : Tiles.dp(this, Tiles.TILE_W); }

    private int tileH() { return tileHpx > 0 ? tileHpx : Tiles.dp(this, Tiles.TILE_H); }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(pending);
        ui.removeCallbacks(runQuery);
        if (posters != null) posters.clear();
        super.onDestroy();
    }

    private final class CatAdapter extends BaseAdapter {
        public int getCount() { return cats.size() + leads(); }

        public Object getItem(int position) {
            int index = position - leads();
            return index >= 0 && index < cats.size() ? cats.get(index) : null;
        }

        public long getItemId(int position) { return position; }

        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout box;
            TextView name;
            TextView count;
            if (convertView instanceof LinearLayout && convertView.getTag() instanceof TextView[]) {
                box = (LinearLayout) convertView;
                TextView[] holder = (TextView[]) box.getTag();
                name = holder[0];
                count = holder[1];
            } else {
                box = new LinearLayout(ChannelsActivity.this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setPadding(Tiles.dp(ChannelsActivity.this, 10), Tiles.dp(ChannelsActivity.this, 8),
                        Tiles.dp(ChannelsActivity.this, 10), Tiles.dp(ChannelsActivity.this, 8));
                name = new TextView(ChannelsActivity.this);
                name.setTextSize(13);
                name.setTextColor(0xFFECEFF3);
                name.setSingleLine(true);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                count = new TextView(ChannelsActivity.this);
                count.setTextSize(10);
                count.setTextColor(0xFFB7C0CB);
                box.addView(name);
                box.addView(count);
                box.setTag(new TextView[]{name, count});
            }
            if (favCount > 0 && position == 0) {
                name.setText(R.string.favourites_title);
                count.setText(favCount + " " + getString(R.string.titles));
                return box;
            }
            if (continueCount > 0 && position == (favCount > 0 ? 1 : 0)) {
                name.setText(R.string.continue_watching);
                count.setText(continueCount + " " + getString(R.string.titles));
                return box;
            }
            int index = position - leads();
            if (index < 0 || index >= cats.size()) return box;
            XtreamClient.Category c = cats.get(index);
            name.setText(c.name);
            Integer n = counts.get(c.id);
            count.setText(n == null ? "" : n + "");
            return box;
        }
    }

    private static final class TileHolder {
        final ImageView poster;
        final TextView label;
        final ProgressBar bar;
        final TextView star;

        TileHolder(ImageView poster, TextView label, ProgressBar bar, TextView star) {
            this.poster = poster;
            this.label = label;
            this.bar = bar;
            this.star = star;
        }
    }

    private final class TileAdapter extends BaseAdapter {
        public int getCount() { return shown.size(); }

        public Object getItem(int position) { return shown.get(position); }

        public long getItemId(int position) { return position; }

        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout box;
            ImageView poster;
            TextView label;
            TextView star;
            ProgressBar progressBar = null;
            if (convertView instanceof LinearLayout && convertView.getTag() instanceof TileHolder) {
                box = (LinearLayout) convertView;
                TileHolder holder = (TileHolder) box.getTag();
                poster = holder.poster;
                label = holder.label;
                star = holder.star;
                progressBar = holder.bar;
            } else {
                box = new LinearLayout(ChannelsActivity.this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setGravity(Gravity.CENTER_HORIZONTAL);
                box.setBackground(Tiles.rounded(ChannelsActivity.this, 0xFF232A34, 0, 0, 8));

                FrameLayout posterBox = new FrameLayout(ChannelsActivity.this);
                posterBox.setLayoutParams(new LinearLayout.LayoutParams(tileW(), tileH()));
                poster = new ImageView(ChannelsActivity.this);
                poster.setLayoutParams(new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
                posterBox.addView(poster);
                ProgressBar pb = new ProgressBar(ChannelsActivity.this, null,
                        android.R.attr.progressBarStyleHorizontal);
                FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, Tiles.dp(ChannelsActivity.this, 3), Gravity.BOTTOM);
                pb.setLayoutParams(plp);
                pb.setMax(1000);
                pb.setVisibility(View.GONE);
                posterBox.addView(pb);
                box.addView(posterBox);

                label = new TextView(ChannelsActivity.this);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, Tiles.dp(ChannelsActivity.this, 46));
                lp.gravity = Gravity.BOTTOM;
                label.setLayoutParams(lp);
                label.setTextSize(12);
                label.setTextColor(0xFFECEFF3);
                label.setSingleLine(true);
                label.setEllipsize(android.text.TextUtils.TruncateAt.END);
                label.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                label.setPadding(Tiles.dp(ChannelsActivity.this, 4), Tiles.dp(ChannelsActivity.this, 6),
                        Tiles.dp(ChannelsActivity.this, 4), Tiles.dp(ChannelsActivity.this, 6));
                // A fade that ends exactly where the artwork ends, never a black bar of its own.
                android.graphics.drawable.GradientDrawable scrim =
                        new android.graphics.drawable.GradientDrawable(
                                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                                new int[]{0x00000000, 0x00000000, 0xB3000000, 0xE6000000});
                scrim.setCornerRadius(Tiles.dp(ChannelsActivity.this, 8));
                label.setBackground(scrim);
                posterBox.addView(label);

                star = new TextView(ChannelsActivity.this);
                FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP | Gravity.RIGHT);
                slp.topMargin = Tiles.dp(ChannelsActivity.this, 4);
                slp.rightMargin = Tiles.dp(ChannelsActivity.this, 6);
                star.setLayoutParams(slp);
                star.setTextSize(14);
                star.setTextColor(0xFFFFFFFF);
                posterBox.addView(star);

                progressBar = pb;
                box.setTag(new TileHolder(poster, label, pb, star));
                box.setFocusable(true);
                box.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                    public void onFocusChange(View v, boolean hasFocus) {
                        v.setScaleX(hasFocus ? 1.06f : 1f);
                        v.setScaleY(hasFocus ? 1.06f : 1f);
                        v.setBackground(Tiles.rounded(ChannelsActivity.this,
                                hasFocus ? 0xFF2B333F : 0xFF232A34,
                                hasFocus ? 0xFFFFFFFF : 0,
                                hasFocus ? 3 : 0, 8));
                    }
                });
                box.setLayoutParams(new AbsListView.LayoutParams(
                        tileW(), tileH()));
            }
            Object o = shown.get(position);
            String name = "";
            String image = "";
            boolean marked = false;
            if (o instanceof ContinueStore.Item) {
                ContinueStore.Item ci0 = (ContinueStore.Item) o;
                marked = prefs.isFav(ci0.kind.equals("episode") ? "series" : "movie", ci0.id);
            } else if (o instanceof XtreamClient.Channel) {
                marked = prefs.isFav("live", ((XtreamClient.Channel) o).id);
            } else if (o instanceof XtreamClient.VodItem) {
                marked = prefs.isFav("movie", ((XtreamClient.VodItem) o).id);
            } else if (o instanceof XtreamClient.SeriesItem) {
                marked = prefs.isFav("series", ((XtreamClient.SeriesItem) o).id);
            } else if (o instanceof FavItem) {
                marked = true;
            }
            star.setText(marked ? "\u2605" : "");
            if (o instanceof FavItem) {
                FavItem f = (FavItem) o;
                label.setText(f.name);
                poster.setImageDrawable(null);
                posters.load(f.poster, poster);
                if (progressBar != null) progressBar.setVisibility(View.GONE);
                return box;
            }
            if (o instanceof ContinueStore.Item) {
                ContinueStore.Item ci = (ContinueStore.Item) o;
                label.setText(ci.name);
                poster.setImageDrawable(null);
                posters.load(ci.poster, poster);
                if (progressBar != null) {
                    progressBar.setVisibility(View.VISIBLE);
                    progressBar.setProgress(ci.dur > 0 ? (int) (ci.pos * 1000 / ci.dur) : 0);
                }
                return box;
            }
            if (progressBar != null) progressBar.setVisibility(View.GONE);
            if (o instanceof XtreamClient.Channel) {
                name = ((XtreamClient.Channel) o).name;
                image = ((XtreamClient.Channel) o).icon;
            } else if (o instanceof XtreamClient.VodItem) {
                name = ((XtreamClient.VodItem) o).name;
                image = ((XtreamClient.VodItem) o).poster;
            } else if (o instanceof XtreamClient.SeriesItem) {
                name = ((XtreamClient.SeriesItem) o).name;
                image = ((XtreamClient.SeriesItem) o).cover;
            }
            label.setText(name);
            poster.setImageDrawable(null);
            posters.load(image, poster);
            return box;
        }
    }

    private final class ResultAdapter extends BaseAdapter {
        public int getCount() { return results.size(); }

        public Object getItem(int position) { return results.get(position); }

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

            Object o = results.get(position);
            poster.setVisibility(View.GONE);
            sub.setVisibility(View.VISIBLE);
            star.setText("");
            num.setText("");
            if (o instanceof XtreamClient.Channel) {
                XtreamClient.Channel c = (XtreamClient.Channel) o;
                title.setText(c.name);
                sub.setText(R.string.label_channel);
                star.setText(prefs.isFav("live", c.id) ? "\u2605" : "");
            } else if (o instanceof XtreamClient.VodItem) {
                XtreamClient.VodItem m = (XtreamClient.VodItem) o;
                title.setText(m.name);
                sub.setText(R.string.label_movie);
                poster.setVisibility(View.VISIBLE);
                posters.load(m.poster, poster);
            } else {
                XtreamClient.SeriesItem s = (XtreamClient.SeriesItem) o;
                title.setText(s.name);
                sub.setText(R.string.label_series);
                poster.setVisibility(View.VISIBLE);
                posters.load(s.cover, poster);
            }
            return v;
        }
    }
}
