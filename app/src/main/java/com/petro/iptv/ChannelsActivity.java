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
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Two panes: categories on the left, the channels of the selected category on
 * the right. Only one category's channels are ever held in memory, which is
 * what keeps this usable on a small television.
 */
public class ChannelsActivity extends Activity {

    private static final String FAV_ID = "__fav__";

    private Prefs prefs;
    private ListView catList, chList;
    private TextView catTitle, catCount, loadingText, warnLine;
    private View loadingBox;

    private final List<XtreamClient.Category> cats = new ArrayList<XtreamClient.Category>();
    private final List<XtreamClient.Channel> chans = new ArrayList<XtreamClient.Channel>();
    private CategoryAdapter catAdapter;
    private ChannelAdapter chAdapter;

    private String currentCat;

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

        catList = (ListView) findViewById(R.id.categoryList);
        chList = (ListView) findViewById(R.id.channelList);
        catTitle = (TextView) findViewById(R.id.catTitle);
        catCount = (TextView) findViewById(R.id.catCount);
        loadingBox = findViewById(R.id.loadingBox);
        warnLine = (TextView) findViewById(R.id.warnLine);
        if (prefs.server().toLowerCase().startsWith("http://")) {
            warnLine.setText(R.string.http_warn);
            warnLine.setVisibility(View.VISIBLE);
        }
        loadingText = (TextView) findViewById(R.id.loadingText);

        catAdapter = new CategoryAdapter();
        chAdapter = new ChannelAdapter();
        catList.setAdapter(catAdapter);
        chList.setAdapter(chAdapter);

        catList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                selectCategory(position);
            }
        });
        chList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < chans.size()) play(chans.get(position));
            }
        });
        chList.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < chans.size()) {
                    XtreamClient.Channel c = chans.get(position);
                    prefs.toggleFav(c.id, c.name);
                    chAdapter.notifyDataSetChanged();
                    if (FAV_ID.equals(currentCat)) {
                        showFavourites();
                    }
                    return true;
                }
                return false;
            }
        });

        catTitle.setText(R.string.app_name);
        catList.requestFocus();
        loadCategories();
    }

    private void showLoading(String message) {
        loadingText.setText(message);
        loadingBox.setVisibility(View.VISIBLE);
    }

    private void hideLoading() {
        loadingBox.setVisibility(View.GONE);
    }

    private void loadCategories() {
        showLoading(getString(R.string.loading));
        XtreamClient.categories(prefs.server(), prefs.user(), prefs.pass(),
                new XtreamClient.Cb<List<XtreamClient.Category>>() {
                    public void ok(List<XtreamClient.Category> value) {
                        if (isFinishing()) return;
                        cats.clear();
                        cats.addAll(value);
                        catAdapter.notifyDataSetChanged();
                        hideLoading();
                        if (cats.isEmpty()) {
                            selectCategory(0);
                        } else {
                            catList.setSelection(1);
                            selectCategory(1);
                        }
                    }

                    public void fail(String message) {
                        if (isFinishing()) return;
                        hideLoading();
                        showError(message, true);
                    }
                });
    }

    private void selectCategory(int position) {
        if (position == 0) {
            showFavourites();
            chList.requestFocus();
            return;
        }
        int index = position - 1;
        if (index < 0 || index >= cats.size()) return;
        final XtreamClient.Category cat = cats.get(index);
        currentCat = cat.id;
        catTitle.setText(cat.name);
        catCount.setText(R.string.loading);
        chans.clear();
        chAdapter.notifyDataSetChanged();
        showLoading(getString(R.string.loading));
        XtreamClient.channels(prefs.server(), prefs.user(), prefs.pass(), cat.id,
                new XtreamClient.Cb<List<XtreamClient.Channel>>() {
                    public void ok(List<XtreamClient.Channel> value) {
                        if (isFinishing()) return;
                        hideLoading();
                        if (!cat.id.equals(currentCat)) return;
                        chans.clear();
                        chans.addAll(value);
                        chAdapter.notifyDataSetChanged();
                        chList.setSelection(0);
                        catCount.setText(chans.isEmpty()
                                ? getString(R.string.empty_category)
                                : chans.size() + " " + getString(R.string.channels).toLowerCase());
                    }

                    public void fail(String message) {
                        if (isFinishing()) return;
                        hideLoading();
                        showError(message, false);
                    }
                });
        chList.requestFocus();
    }

    private void showFavourites() {
        currentCat = FAV_ID;
        catTitle.setText(R.string.favourites);
        chans.clear();
        chans.addAll(prefs.favChannels());
        chAdapter.notifyDataSetChanged();
        chList.setSelection(0);
        catCount.setText(chans.isEmpty()
                ? getString(R.string.empty_favs)
                : chans.size() + " " + getString(R.string.channels).toLowerCase());
    }

    private void play(XtreamClient.Channel c) {
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("id", c.id);
        i.putExtra("name", c.name);
        startActivity(i);
    }

    private void showError(String message, final boolean retryCats) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.app_name)
                .setMessage(message)
                .setPositiveButton("Try again", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (retryCats) loadCategories();
                        else if (currentCat != null) selectCategory(catList.getSelectedItemPosition());
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            showAccount();
            return true;
        }
        return super.onKeyDown(keyCode, event);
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

    private final class CategoryAdapter extends BaseAdapter {
        public int getCount() { return cats.size() + 1; }

        public Object getItem(int position) { return position == 0 ? null : cats.get(position - 1); }

        public long getItemId(int position) { return position; }

        public View getView(int position, View convertView, ViewGroup parent) {
            TextView v;
            if (convertView == null) {
                v = (TextView) LayoutInflater.from(ChannelsActivity.this)
                        .inflate(R.layout.item_category, parent, false);
            } else {
                v = (TextView) convertView;
            }
            v.setText(position == 0 ? getString(R.string.favourites) : cats.get(position - 1).name);
            return v;
        }
    }

    private final class ChannelAdapter extends BaseAdapter {
        public int getCount() { return chans.size(); }

        public Object getItem(int position) { return chans.get(position); }

        public long getItemId(int position) { return chans.get(position).id; }

        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView;
            if (v == null) {
                v = LayoutInflater.from(ChannelsActivity.this).inflate(R.layout.item_channel, parent, false);
            }
            XtreamClient.Channel c = chans.get(position);
            TextView name = (TextView) v.findViewById(R.id.chName);
            TextView star = (TextView) v.findViewById(R.id.chStar);
            TextView num = (TextView) v.findViewById(R.id.chNum);
            name.setText(c.name);
            star.setText(prefs.isFav(c.id) ? "\u2605" : "");
            num.setText(c.num > 0 ? String.valueOf(c.num) : "");
            return v;
        }
    }
}
