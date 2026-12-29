package com.petro.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** One whole category as a grid of tiles, so nothing in a big category is out of reach. */
public class CategoryActivity extends Activity {

    public static final String EXTRA_SECTION = "section";
    public static final String EXTRA_CAT_ID = "catId";
    public static final String EXTRA_CAT_NAME = "catName";

    private Prefs prefs;
    private PosterLoader posters;
    private GridView grid;
    private TextView title;
    private View loadingBox;

    private final List<Object> items = new ArrayList<Object>();
    private TileAdapter adapter;
    private int section;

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
        setContentView(R.layout.activity_category);
        posters = new PosterLoader(this);
        grid = (GridView) findViewById(R.id.grid);
        title = (TextView) findViewById(R.id.catTitle);
        loadingBox = findViewById(R.id.loadingBox);

        section = getIntent().getIntExtra(EXTRA_SECTION, 0);
        String catId = getIntent().getStringExtra(EXTRA_CAT_ID);
        String catName = getIntent().getStringExtra(EXTRA_CAT_NAME);
        title.setText(catName == null ? "" : catName);

        adapter = new TileAdapter();
        grid.setAdapter(adapter);
        if (catId == null) {
            finish();
            return;
        }
        loadingBox.setVisibility(View.VISIBLE);
        load(catId);
    }

    private void load(String catId) {
        if (section == 0) {
            XtreamClient.liveChannels(prefs.server(), prefs.user(), prefs.pass(), catId,
                    new XtreamClient.Cb<List<XtreamClient.Channel>>() {
                        public void ok(List<XtreamClient.Channel> value) {
                            done(value);
                        }

                        public void fail(String message) {
                            failed(message);
                        }
                    });
        } else if (section == 1) {
            XtreamClient.vodStreams(prefs.server(), prefs.user(), prefs.pass(), catId,
                    new XtreamClient.Cb<List<XtreamClient.VodItem>>() {
                        public void ok(List<XtreamClient.VodItem> value) {
                            done(value);
                        }

                        public void fail(String message) {
                            failed(message);
                        }
                    });
        } else {
            XtreamClient.seriesList(prefs.server(), prefs.user(), prefs.pass(), catId,
                    new XtreamClient.Cb<List<XtreamClient.SeriesItem>>() {
                        public void ok(List<XtreamClient.SeriesItem> value) {
                            done(value);
                        }

                        public void fail(String message) {
                            failed(message);
                        }
                    });
        }
    }

    private void done(List<?> value) {
        if (isFinishing()) return;
        loadingBox.setVisibility(View.GONE);
        items.clear();
        items.addAll(value);
        adapter.notifyDataSetChanged();
        title.setText(getIntent().getStringExtra(EXTRA_CAT_NAME) + "  \u00b7  " + items.size());
        if (grid.getChildCount() > 0) grid.getChildAt(0).requestFocus();
    }

    private void failed(String message) {
        if (isFinishing()) return;
        loadingBox.setVisibility(View.GONE);
        new AlertDialog.Builder(this)
                .setTitle(R.string.app_name)
                .setMessage(message)
                .setPositiveButton(R.string.close, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) { finish(); }
                })
                .show();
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

    private final class TileAdapter extends BaseAdapter {
        public int getCount() { return items.size(); }

        public Object getItem(int position) { return items.get(position); }

        public long getItemId(int position) { return position; }

        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout box;
            ImageView poster;
            TextView label;
            if (convertView instanceof LinearLayout && convertView.getTag() instanceof Tiles.Holder) {
                box = (LinearLayout) convertView;
                Tiles.Holder holder = (Tiles.Holder) box.getTag();
                poster = holder.poster;
                label = holder.label;
            } else {
                box = new LinearLayout(CategoryActivity.this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setGravity(Gravity.CENTER_HORIZONTAL);
                box.setFocusable(true);
                box.setPadding(Tiles.dp(CategoryActivity.this, 4), Tiles.dp(CategoryActivity.this, 4),
                        Tiles.dp(CategoryActivity.this, 4), Tiles.dp(CategoryActivity.this, 4));
                box.setBackground(Tiles.rounded(CategoryActivity.this, 0, 0, 0, 8));

                FrameLayout posterBox = new FrameLayout(CategoryActivity.this);
                posterBox.setLayoutParams(new LinearLayout.LayoutParams(
                        Tiles.dp(CategoryActivity.this, Tiles.TILE_W), Tiles.dp(CategoryActivity.this, Tiles.TILE_H)));
                posterBox.setBackground(Tiles.rounded(CategoryActivity.this, 0xCC101A24, 0x40FFFFFF, 1, 8));
                poster = new ImageView(CategoryActivity.this);
                poster.setLayoutParams(new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
                posterBox.addView(poster);
                box.addView(posterBox);

                label = new TextView(CategoryActivity.this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, Tiles.dp(CategoryActivity.this, 22));
                lp.topMargin = Tiles.dp(CategoryActivity.this, 4);
                label.setLayoutParams(lp);
                label.setTextSize(12);
                label.setTextColor(0xFF101820);
                label.setSingleLine(true);
                label.setEllipsize(android.text.TextUtils.TruncateAt.END);
                label.setGravity(Gravity.CENTER_HORIZONTAL);
                box.addView(label);

                box.setTag(new Tiles.Holder(poster, label));
                box.setLayoutParams(new AbsListView.LayoutParams(
                        Tiles.dp(CategoryActivity.this, Tiles.TILE_W + 8),
                        Tiles.dp(CategoryActivity.this, Tiles.TILE_H + 30)));
            }

            Object o = items.get(position);
            String name = "";
            String image = "";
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

            final Object item = o;
            box.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { play(item); }
            });
            box.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                public void onFocusChange(View v, boolean hasFocus) {
                    Tiles.setFocused(v, hasFocus);
                }
            });
            return box;
        }
    }
}
