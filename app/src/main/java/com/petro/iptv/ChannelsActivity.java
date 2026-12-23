package com.petro.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The whole catalogue in one screen: three tabs (Live, Movies, Series), the
 * categories of the chosen tab on the left, and its items on the right.
 *
 * Only one category is ever loaded, and switching tab drops the previous list,
 * so two catalogues never sit in memory at once on a weak television.
 */
public class ChannelsActivity extends Activity {

    private static final String FAV_ID = "__fav__";
    private static final int SEC_LIVE = 0;
    private static final int SEC_MOVIES = 1;
    private static final int SEC_SERIES = 2;

    private Prefs prefs;
    private PosterLoader posters;
    private ListView catList, itemList;
    private TextView catTitle, catCount, warnLine, tabLive, tabMovies, tabSeries, railLabel;
    private View loadingBox;
    private TextView loadingText;

    private final List<XtreamClient.Category> cats = new ArrayList<XtreamClient.Category>();
    private final List<Object> items = new ArrayList<Object>();
    private CategoryAdapter catAdapter;
    private RowAdapter rowAdapter;

    private int section = SEC_LIVE;
    private String currentCat;
    private int loadToken;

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
        railLabel = (TextView) findViewById(R.id.railLabel);
        loadingBox = findViewById(R.id.loadingBox);
        loadingText = (TextView) findViewById(R.id.loadingText);
        tabLive = (TextView) findViewById(R.id.tabLive);
        tabMovies = (TextView) findViewById(R.id.tabMovies);
        tabSeries = (TextView) findViewById(R.id.tabSeries);

        if (prefs.server().toLowerCase().startsWith("http://")) {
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

        setSection(SEC_LIVE);
        catList.requestFocus();
    }

    // ---- sections ----

    private void setSection(int s) {
        section = s;
        tabLive.setSelected(s == SEC_LIVE);
        tabMovies.setSelected(s == SEC_MOVIES);
        tabSeries.setSelected(s == SEC_SERIES);
        railLabel.setText(s == SEC_LIVE ? R.string.categories
                : s == SEC_MOVIES ? R.string.tab_movies : R.string.tab_series);
        cats.clear();
        items.clear();
        catAdapter.notifyDataSetChanged();
        rowAdapter.notifyDataSetChanged();
        posters.clear();
        currentCat = null;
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
                    selectCategory(0);
                } else {
                    catList.setSelection(1);
                    selectCategory(1);
                }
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
        if (section == SEC_LIVE && position == 0) {
            showFavourites();
            itemList.requestFocus();
            return;
        }
        int index = section == SEC_LIVE ? position - 1 : position;
        if (index < 0 || index >= cats.size()) return;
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
                            itemList.setSelection(0);
                            setCount(items.isEmpty() ? getString(R.string.empty_category)
                                    : items.size() + " " + getString(R.string.channels).toLowerCase());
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
                            itemList.setSelection(0);
                            setCount(items.isEmpty() ? getString(R.string.nothing_here) : items.size() + " " + getString(R.string.tab_movies).toLowerCase());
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
                            itemList.setSelection(0);
                            setCount(items.isEmpty() ? getString(R.string.nothing_here) : items.size() + " " + getString(R.string.tab_series).toLowerCase());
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
                : items.size() + " " + getString(R.string.channels).toLowerCase());
    }

    // ---- actions ----

    private void open(int position) {
        if (position < 0 || position >= items.size()) return;
        Object o = items.get(position);
        if (o instanceof XtreamClient.Channel) {
            XtreamClient.Channel c = (XtreamClient.Channel) o;
            Intent i = new Intent(this, PlayerActivity.class);
            i.putExtra("id", c.id);
            i.putExtra("name", c.name);
            i.putExtra("kind", "live");
            startActivity(i);
        } else if (o instanceof XtreamClient.VodItem) {
            XtreamClient.VodItem v = (XtreamClient.VodItem) o;
            Intent i = new Intent(this, PlayerActivity.class);
            i.putExtra("id", v.id);
            i.putExtra("name", v.name);
            i.putExtra("kind", "movie");
            i.putExtra("ext", v.ext);
            startActivity(i);
        } else if (o instanceof XtreamClient.SeriesItem) {
            XtreamClient.SeriesItem s = (XtreamClient.SeriesItem) o;
            Intent i = new Intent(this, SeriesActivity.class);
            i.putExtra("id", s.id);
            i.putExtra("name", s.name);
            startActivity(i);
        }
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
        public int getCount() { return cats.size() + (section == SEC_LIVE ? 1 : 0); }

        public Object getItem(int position) { return position; }

        public long getItemId(int position) { return position; }

        public View getView(int position, View convertView, ViewGroup parent) {
            TextView v = (TextView) (convertView == null
                    ? LayoutInflater.from(ChannelsActivity.this).inflate(R.layout.item_category, parent, false)
                    : convertView);
            if (section == SEC_LIVE && position == 0) v.setText(R.string.favourites);
            else v.setText(cats.get(section == SEC_LIVE ? position - 1 : position).name);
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
