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
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Netflix-shaped browsing: a tab row, a featured item, then one horizontal row
 * of poster tiles per provider category.
 *
 * Built for a 1 GB Android 5 television: a row only fetches its category when
 * it is about to be seen, tiles are decoded small, and a row that leaves the
 * screen drops its images again. Search lives inside each section.
 */
public class ChannelsActivity extends Activity {

    private static final int SEC_LIVE = 0;
    private static final int SEC_MOVIES = 1;
    private static final int SEC_SERIES = 2;
    private static final int PAGE = 20;

    private static final int ROW_SEARCH = 0;
    private static final int ROW_FAVOURITES = 1;
    private static final int ROW_CATEGORY = 2;

    private static final class Row {
        final int kind;
        final XtreamClient.Category cat;
        View view;
        LinearLayout strip;
        final List<Object> all = new ArrayList<Object>();
        final List<Object> items = new ArrayList<Object>();
        final List<ImageView> posters = new ArrayList<ImageView>();
        int shown;
        View allTile;
        boolean loaded;
        boolean loading;

        Row(int kind, XtreamClient.Category cat) {
            this.kind = kind;
            this.cat = cat;
        }
    }

    private Prefs prefs;
    private PosterLoader posters;

    private TextView menuLive, menuMovies, menuSeries, menuSearch, menuSettings, menuHint, warnLine, searchStatus;
    private EditText searchField;
    private ScrollView contentScroll;
    private LinearLayout rowsBox;
    private View searchLayer, loadingBox;
    private TextView loadingText;
    private ListView itemList;

    private final List<XtreamClient.Category> cats = new ArrayList<XtreamClient.Category>();
    private final List<Row> rows = new ArrayList<Row>();
    private final List<Object> results = new ArrayList<Object>();
    private RowAdapter rowAdapter;

    private LinearLayout heroView;
    private TextView heroTitle, heroSub;
    private Object heroItem;
    private Object focusedItem;

    private int section = SEC_LIVE;
    private int loadToken;
    private boolean searching;
    private int searchToken;
    private String query = "";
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

        menuLive = (TextView) findViewById(R.id.menuLive);
        TextView menuDashboard = (TextView) findViewById(R.id.menuDashboard);
        menuDashboard.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        });
        menuMovies = (TextView) findViewById(R.id.menuMovies);
        menuSeries = (TextView) findViewById(R.id.menuSeries);
        menuSearch = (TextView) findViewById(R.id.menuSearch);
        menuSettings = (TextView) findViewById(R.id.menuSettings);
        menuHint = (TextView) findViewById(R.id.menuHint);
        menuHint.setText(R.string.menu_hint);
        warnLine = (TextView) findViewById(R.id.warnLine);
        contentScroll = (ScrollView) findViewById(R.id.contentScroll);
        rowsBox = (LinearLayout) findViewById(R.id.rowsBox);
        searchLayer = findViewById(R.id.searchLayer);
        searchField = (EditText) findViewById(R.id.searchField);
        searchStatus = (TextView) findViewById(R.id.searchStatus);
        itemList = (ListView) findViewById(R.id.channelList);
        loadingBox = findViewById(R.id.loadingBox);
        loadingText = (TextView) findViewById(R.id.loadingText);

        if (prefs.server().toLowerCase(Locale.US).startsWith("http://")) {
            warnLine.setText(R.string.http_warn);
            warnLine.setVisibility(View.VISIBLE);
        }

        rowAdapter = new RowAdapter();
        itemList.setAdapter(rowAdapter);
        itemList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < results.size()) play(results.get(position));
            }
        });

        menuLive.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { setSection(SEC_LIVE); }
        });
        menuMovies.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { setSection(SEC_MOVIES); }
        });
        menuSeries.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { setSection(SEC_SERIES); }
        });
        menuSearch.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { enterSearch(); }
        });
        menuSettings.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showSettings(); }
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
                    rowAdapter.notifyDataSetChanged();
                    searchStatus.setText(R.string.search_min);
                    return;
                }
                searchStatus.setText(R.string.searching);
                ui.postDelayed(runQuery, 450);
            }
        });

        contentScroll.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            public void onScrollChange(View v, int x, int y, int oldX, int oldY) {
                updateWindow();
            }
        });

        setSection(getIntent().getIntExtra("section", SEC_LIVE));
    }

    // ---------- sections ----------

    private void setSection(int s) {
        loadToken++;
        searchToken++;
        searching = false;
        section = s;
        menuLive.setSelected(s == SEC_LIVE);
        menuMovies.setSelected(s == SEC_MOVIES);
        menuSeries.setSelected(s == SEC_SERIES);
        searchLayer.setVisibility(View.GONE);
        contentScroll.setVisibility(View.VISIBLE);
        rowsBox.removeAllViews();
        rows.clear();
        cats.clear();
        results.clear();
        posters.clear();
        heroView = null;
        heroItem = null;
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
                buildBrowse();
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

    private void buildBrowse() {
        rowsBox.removeAllViews();
        rows.clear();
        heroView = null;
        heroItem = null;

        if (section == SEC_LIVE) addRow(new Row(ROW_FAVOURITES, null), buildFavouritesRow());
        for (XtreamClient.Category c : cats) {
            Row r = new Row(ROW_CATEGORY, c);
            LinearLayout view = Tiles.row(this, c.name);
            HorizontalScrollView scroll = new HorizontalScrollView(this);
            scroll.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            scroll.setHorizontalScrollBarEnabled(false);
            scroll.setClipChildren(false);
            LinearLayout strip = new LinearLayout(this);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            strip.setPadding(Tiles.dp(this, 12), 0, Tiles.dp(this, 12), 0);
            scroll.addView(strip);
            view.addView(scroll);
            r.view = view;
            r.strip = strip;
            addRow(r, view);
        }

        TextView hint = new TextView(this);
        hint.setText(R.string.hint_browse);
        hint.setTextColor(0xFF3C4753);
        hint.setTextSize(12);
        hint.setPadding(Tiles.dp(this, 18), Tiles.dp(this, 10), Tiles.dp(this, 18), Tiles.dp(this, 12));
        rowsBox.addView(hint);

        rowsBox.post(new Runnable() {
            public void run() { updateWindow(); }
        });
    }

    private void addRow(Row r, View view) {
        r.view = view;
        rows.add(r);
        rowsBox.addView(view);
    }

    private void addHero() {
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        hero.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Tiles.dp(this, 112));
        lp.setMargins(Tiles.dp(this, 12), Tiles.dp(this, 10), Tiles.dp(this, 12), Tiles.dp(this, 6));
        hero.setLayoutParams(lp);
        hero.setBackground(Tiles.rounded(this, 0xFF16191F, 0x40FFFFFF, 1, 10));
        hero.setFocusable(true);
        hero.setPadding(Tiles.dp(this, 14), Tiles.dp(this, 10), Tiles.dp(this, 14), Tiles.dp(this, 10));

        ImageView art = new ImageView(this);
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(Tiles.dp(this, 64), Tiles.dp(this, 94));
        artLp.setMargins(0, 0, Tiles.dp(this, 16), 0);
        art.setLayoutParams(artLp);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setBackground(Tiles.rounded(this, 0xCC101A24, 0x40FFFFFF, 1, 8));
        hero.addView(art);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView kicker = new TextView(this);
        kicker.setText(R.string.featured);
        kicker.setTextColor(0xFFF2A33C);
        kicker.setTextSize(11);
        col.addView(kicker);
        heroTitle = new TextView(this);
        heroTitle.setTextSize(21);
        heroTitle.setTextColor(0xFF101820);
        heroTitle.setSingleLine(true);
        heroTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(heroTitle);
        heroSub = new TextView(this);
        heroSub.setTextColor(0xFF3C4753);
        heroSub.setTextSize(13);
        heroSub.setSingleLine(true);
        col.addView(heroSub);
        hero.addView(col);

        hero.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (heroItem != null) play(heroItem);
            }
        });
        hero.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean hasFocus) {
                Tiles.setFocused(v, hasFocus);
            }
        });

        heroView = hero;
        rowsBox.addView(hero);
    }

    private LinearLayout buildSearchRow() {
        LinearLayout row = Tiles.row(this, getString(R.string.search_this));
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setPadding(Tiles.dp(this, 12), 0, Tiles.dp(this, 12), 0);
        String label = getString(R.string.search_this) + " "
                + (section == SEC_LIVE ? getString(R.string.tab_live)
                : section == SEC_MOVIES ? getString(R.string.tab_movies) : getString(R.string.tab_series));
        LinearLayout tile = Tiles.wideTile(this, label);
        tile.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { enterSearch(); }
        });
        tile.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean hasFocus) {
                Tiles.setFocused(v, hasFocus);
            }
        });
        strip.addView(tile);
        scroll.addView(strip);
        row.addView(scroll);
        return row;
    }

    private LinearLayout buildFavouritesRow() {
        LinearLayout row = Tiles.row(this, getString(R.string.favourites));
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setPadding(Tiles.dp(this, 12), 0, Tiles.dp(this, 12), 0);
        for (XtreamClient.Channel c : prefs.favChannels()) {
            strip.addView(makeTile(c, c.name, "", null));
        }
        scroll.addView(strip);
        row.addView(scroll);
        return row;
    }

    private View makeTile(final Object item, String title, String imageUrl, final Row row) {
        String url = imageUrl == null ? "" : imageUrl;
        LinearLayout tile = Tiles.tile(this, title, url, posters);
        tile.setTag(item);
        tile.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { play(item); }
        });
        tile.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean hasFocus) {
                Tiles.setFocused(v, hasFocus);
                if (hasFocus) {
                    focusedItem = item;
                    maybeGrow(row, v);
                }
            }
        });
        tile.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                if (item instanceof XtreamClient.Channel) {
                    XtreamClient.Channel c = (XtreamClient.Channel) item;
                    prefs.toggleFav(c.id, c.name);
                    return true;
                }
                return false;
            }
        });
        return tile;
    }

    /** Loads the rows that are about to be seen, releases the ones left behind. */
    private void updateWindow() {
        if (searching || contentScroll.getHeight() == 0) return;
        int top = contentScroll.getScrollY();
        int height = contentScroll.getHeight();
        int from = top - height / 2;
        int to = top + height + height / 2;
        for (Row r : rows) {
            if (r.kind == ROW_SEARCH) continue;
            int rowTop = r.view.getTop();
            int rowBottom = rowTop + r.view.getHeight();
            boolean near = rowBottom >= from && rowTop <= to;
            if (near && !r.loaded && !r.loading) loadRow(r);
            else if (near && r.loaded) showRow(r);
            else if (!near && r.loaded) releaseRow(r);
        }
    }

    private void loadRow(final Row r) {
        if (r.kind == ROW_FAVOURITES) {
            r.loaded = true;
            return;
        }
        r.loading = true;
        final int token = loadToken;
        if (section == SEC_LIVE) {
            XtreamClient.liveChannels(prefs.server(), prefs.user(), prefs.pass(), r.cat.id,
                    new XtreamClient.Cb<List<XtreamClient.Channel>>() {
                        public void ok(List<XtreamClient.Channel> value) {
                            if (isFinishing() || token != loadToken) return;
                            r.loading = false;
                            fillRow(r, value);
                        }

                        public void fail(String message) {
                            r.loading = false;
                        }
                    });
        } else if (section == SEC_MOVIES) {
            XtreamClient.vodStreams(prefs.server(), prefs.user(), prefs.pass(), r.cat.id,
                    new XtreamClient.Cb<List<XtreamClient.VodItem>>() {
                        public void ok(List<XtreamClient.VodItem> value) {
                            if (isFinishing() || token != loadToken) return;
                            r.loading = false;
                            fillRow(r, value);
                        }

                        public void fail(String message) {
                            r.loading = false;
                        }
                    });
        } else {
            XtreamClient.seriesList(prefs.server(), prefs.user(), prefs.pass(), r.cat.id,
                    new XtreamClient.Cb<List<XtreamClient.SeriesItem>>() {
                        public void ok(List<XtreamClient.SeriesItem> value) {
                            if (isFinishing() || token != loadToken) return;
                            r.loading = false;
                            fillRow(r, value);
                        }

                        public void fail(String message) {
                            r.loading = false;
                        }
                    });
        }
    }

    private void fillRow(Row r, List<?> value) {
        r.strip.removeAllViews();
        r.items.clear();
        r.posters.clear();
        r.all.addAll(value);
        r.shown = 0;
        r.allTile = null;
        appendPage(r);
        if (r.cat != null && r.view instanceof LinearLayout) {
            TextView heading = (TextView) ((LinearLayout) r.view).getChildAt(0);
            heading.setText(r.cat.name + "  \u00b7  " + r.all.size());
        }
        r.loaded = true;
    }

    /** Adds the next page of a row's items, keeping the All tile last. */
    private void appendPage(Row r) {
        if (r.allTile != null) {
            r.strip.removeView(r.allTile);
            r.allTile = null;
        }
        int end = Math.min(r.all.size(), r.shown + PAGE);
        for (int i = r.shown; i < end; i++) {
            Object o = r.all.get(i);
            r.strip.addView(makeTile(o, titleOf(o), imageOf(o), r));
            r.items.add(o);
        }
        r.shown = end;
        if (r.cat != null && r.all.size() > r.shown) {
            r.allTile = makeMoreTile(r.cat, r.all.size());
            r.strip.addView(r.allTile);
        }
    }

    /** Focus near the end of a row pulls in the next page. */
    private void maybeGrow(Row r, View tile) {
        if (r == null || r.cat == null || r.allTile == null) return;
        if (r.shown >= r.all.size()) return;
        int index = r.strip.indexOfChild(tile);
        if (index >= 0 && index >= r.shown - 5) appendPage(r);
    }

    private String titleOf(Object o) {
        if (o instanceof XtreamClient.Channel) return ((XtreamClient.Channel) o).name;
        if (o instanceof XtreamClient.VodItem) return ((XtreamClient.VodItem) o).name;
        if (o instanceof XtreamClient.SeriesItem) return ((XtreamClient.SeriesItem) o).name;
        return "";
    }

    private String imageOf(Object o) {
        if (o instanceof XtreamClient.Channel) return ((XtreamClient.Channel) o).icon;
        if (o instanceof XtreamClient.VodItem) return ((XtreamClient.VodItem) o).poster;
        if (o instanceof XtreamClient.SeriesItem) return ((XtreamClient.SeriesItem) o).cover;
        return "";
    }

    /** The tile at the end of a long row that opens the whole category. */
    private View makeMoreTile(final XtreamClient.Category cat, final int total) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(android.view.Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Tiles.dp(this, Tiles.TILE_W + 8), Tiles.dp(this, Tiles.TILE_H + 26));
        lp.setMargins(Tiles.dp(this, 6), Tiles.dp(this, 4), Tiles.dp(this, 6), Tiles.dp(this, 4));
        box.setLayoutParams(lp);
        box.setBackground(Tiles.rounded(this, 0xCC101A24, 0x40FFFFFF, 1, 8));
        box.setFocusable(true);

        TextView big = new TextView(this);
        big.setText("+");
        big.setTextSize(30);
        big.setTextColor(0xFFF2A33C);
        big.setGravity(android.view.Gravity.CENTER);
        box.addView(big);

        TextView label = new TextView(this);
        label.setText(getString(R.string.all_items) + " " + total);
        label.setTextSize(12);
        label.setTextColor(0xFF101820);
        label.setGravity(android.view.Gravity.CENTER);
        box.addView(label);

        box.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Intent i = new Intent(ChannelsActivity.this, CategoryActivity.class);
                i.putExtra(CategoryActivity.EXTRA_SECTION, section);
                i.putExtra(CategoryActivity.EXTRA_CAT_ID, cat.id);
                i.putExtra(CategoryActivity.EXTRA_CAT_NAME, cat.name);
                startActivity(i);
            }
        });
        box.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean hasFocus) {
                Tiles.setFocused(v, hasFocus);
            }
        });
        return box;
    }

    private void setHero(Object o) {
        heroItem = o;
        String title = "";
        String sub = getString(R.string.tab_live);
        String image = "";
        if (o instanceof XtreamClient.Channel) {
            title = ((XtreamClient.Channel) o).name;
            sub = getString(R.string.label_channel);
            image = ((XtreamClient.Channel) o).icon;
        } else if (o instanceof XtreamClient.VodItem) {
            title = ((XtreamClient.VodItem) o).name;
            sub = getString(R.string.label_movie);
            image = ((XtreamClient.VodItem) o).poster;
        } else if (o instanceof XtreamClient.SeriesItem) {
            title = ((XtreamClient.SeriesItem) o).name;
            sub = getString(R.string.label_series);
            image = ((XtreamClient.SeriesItem) o).cover;
        }
        if (heroTitle != null) heroTitle.setText(title);
        if (heroSub != null) heroSub.setText(sub + "  \u00b7  " + getString(R.string.hint_browse));
        if (heroView != null) {
            View art = heroView.getChildAt(0);
            if (art instanceof ImageView) posters.load(image, (ImageView) art);
        }
    }

    private void releaseRow(Row r) {
        for (int i = 0; i < r.strip.getChildCount(); i++) {
            View tile = r.strip.getChildAt(i);
            Object tag = tile.getTag();
            if (tag instanceof Tiles.Holder) ((Tiles.Holder) tag).poster.setImageDrawable(null);
        }
        r.loaded = false;
    }

    private void showRow(Row r) {
        for (int i = 0; i < r.strip.getChildCount() && i < r.items.size(); i++) {
            View tile = r.strip.getChildAt(i);
            Object tag = tile.getTag();
            if (!(tag instanceof Tiles.Holder)) continue;
            Object item = r.items.get(i);
            String url = "";
            if (item instanceof XtreamClient.Channel) url = ((XtreamClient.Channel) item).icon;
            else if (item instanceof XtreamClient.VodItem) url = ((XtreamClient.VodItem) item).poster;
            else if (item instanceof XtreamClient.SeriesItem) url = ((XtreamClient.SeriesItem) item).cover;
            posters.load(url, ((Tiles.Holder) tag).poster);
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
        } else if (o instanceof XtreamClient.SeriesItem) {
            i = new Intent(this, SeriesActivity.class);
            i.putExtra("id", ((XtreamClient.SeriesItem) o).id);
            i.putExtra("name", ((XtreamClient.SeriesItem) o).name);
        } else {
            return;
        }
        startActivity(i);
    }

    // ---------- search ----------

    private void enterSearch() {
        searching = true;
        searchToken++;
        results.clear();
        rowAdapter.notifyDataSetChanged();
        contentScroll.setVisibility(View.GONE);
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
        contentScroll.setVisibility(View.VISIBLE);
        searchField.setText("");
        results.clear();
        rowAdapter.notifyDataSetChanged();
        if (rowsBox.getChildCount() > 1) rowsBox.getChildAt(1).requestFocus();
    }

    private void startSearch() {
        final int token = ++searchToken;
        results.clear();
        rowAdapter.notifyDataSetChanged();
        searchStatus.setText(R.string.searching);
        if (section == SEC_LIVE) searchCats(token, SEC_LIVE);
        else if (section == SEC_MOVIES) searchCats(token, SEC_MOVIES);
        else searchCats(token, SEC_SERIES);
    }

    private void searchCats(final int token, final int which) {
        XtreamClient.Cb<List<XtreamClient.Category>> cb = new XtreamClient.Cb<List<XtreamClient.Category>>() {
            public void ok(List<XtreamClient.Category> value) {
                searchItems(token, which, value, 0);
            }

            public void fail(String message) {
                finishSearch(token);
            }
        };
        if (which == SEC_LIVE) XtreamClient.liveCategories(prefs.server(), prefs.user(), prefs.pass(), cb);
        else if (which == SEC_MOVIES) XtreamClient.vodCategories(prefs.server(), prefs.user(), prefs.pass(), cb);
        else XtreamClient.seriesCategories(prefs.server(), prefs.user(), prefs.pass(), cb);
    }

    private void searchItems(final int token, final int which,
                             final List<XtreamClient.Category> list, final int index) {
        if (token != searchToken || isFinishing()) return;
        if (index >= list.size()) {
            finishSearch(token);
            return;
        }
        searchStatus.setText(getString(R.string.searching) + "  " + (index + 1) + "/" + list.size());
        if (which == SEC_LIVE) {
            XtreamClient.liveChannels(prefs.server(), prefs.user(), prefs.pass(), list.get(index).id,
                    new XtreamClient.Cb<List<XtreamClient.Channel>>() {
                        public void ok(List<XtreamClient.Channel> value) {
                            if (token != searchToken) return;
                            for (XtreamClient.Channel c : value) addResult(c, c.name);
                            searchItems(token, which, list, index + 1);
                        }

                        public void fail(String m) { searchItems(token, which, list, index + 1); }
                    });
        } else if (which == SEC_MOVIES) {
            XtreamClient.vodStreams(prefs.server(), prefs.user(), prefs.pass(), list.get(index).id,
                    new XtreamClient.Cb<List<XtreamClient.VodItem>>() {
                        public void ok(List<XtreamClient.VodItem> value) {
                            if (token != searchToken) return;
                            for (XtreamClient.VodItem v : value) addResult(v, v.name);
                            searchItems(token, which, list, index + 1);
                        }

                        public void fail(String m) { searchItems(token, which, list, index + 1); }
                    });
        } else {
            XtreamClient.seriesList(prefs.server(), prefs.user(), prefs.pass(), list.get(index).id,
                    new XtreamClient.Cb<List<XtreamClient.SeriesItem>>() {
                        public void ok(List<XtreamClient.SeriesItem> value) {
                            if (token != searchToken) return;
                            for (XtreamClient.SeriesItem s : value) addResult(s, s.name);
                            searchItems(token, which, list, index + 1);
                        }

                        public void fail(String m) { searchItems(token, which, list, index + 1); }
                    });
        }
    }

    private void addResult(Object o, String name) {
        if (name == null) return;
        if (!name.toLowerCase(Locale.US).contains(query.toLowerCase(Locale.US))) return;
        results.add(o);
        rowAdapter.notifyDataSetChanged();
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
            showMenu();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void showMenu() {
        final XtreamClient.Channel current = focusedItem instanceof XtreamClient.Channel
                ? (XtreamClient.Channel) focusedItem : null;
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
                        buildBrowse();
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

    private void showSettings() {
        String ver = "";
        try {
            ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        String body = getString(R.string.signed_in_as) + "\n" + prefs.server() + "\n" + prefs.user()
                + "\n\n" + getString(R.string.version) + " " + ver;
        new AlertDialog.Builder(this)
                .setTitle(R.string.settings)
                .setMessage(body)
                .setPositiveButton(R.string.sign_out, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        prefs.signOut();
                        startActivity(new Intent(ChannelsActivity.this, LoginActivity.class));
                        finish();
                    }
                })
                .setNegativeButton(R.string.close, null)
                .show();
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
                    public void onClick(DialogInterface d, int which) {
                        loadCategories();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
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

    private final class RowAdapter extends BaseAdapter {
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
            poster.setTag(null);
            sub.setVisibility(View.GONE);
            star.setText("");
            num.setText("");

            if (o instanceof XtreamClient.Channel) {
                XtreamClient.Channel c = (XtreamClient.Channel) o;
                title.setText(c.name);
                sub.setText(R.string.label_channel);
                sub.setVisibility(View.VISIBLE);
                star.setText(prefs.isFav(c.id) ? "\u2605" : "");
            } else if (o instanceof XtreamClient.VodItem) {
                XtreamClient.VodItem m = (XtreamClient.VodItem) o;
                title.setText(m.name);
                String meta = metaOf(m.year, m.rating);
                sub.setText(meta.isEmpty() ? getString(R.string.label_movie)
                        : getString(R.string.label_movie) + "  \u00b7  " + meta);
                sub.setVisibility(View.VISIBLE);
                poster.setVisibility(View.VISIBLE);
                posters.load(m.poster, poster);
            } else if (o instanceof XtreamClient.SeriesItem) {
                XtreamClient.SeriesItem s = (XtreamClient.SeriesItem) o;
                title.setText(s.name);
                sub.setText(R.string.label_series);
                sub.setVisibility(View.VISIBLE);
                poster.setVisibility(View.VISIBLE);
                posters.load(s.cover, poster);
            }
            return v;
        }
    }
}
