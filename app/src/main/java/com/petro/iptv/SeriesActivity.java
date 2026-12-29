package com.petro.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * One series: seasons on the left, the episodes of the chosen season on the
 * right. Same two panes, same remote keys as the channel screen.
 */
public class SeriesActivity extends Activity {

    private Prefs prefs;
    private ListView seasonList, episodeList;
    private TextView seriesTitle, episodeCount, seriesMeta, seriesPlot;
    private XtreamClient.Details details = new XtreamClient.Details();
    private View loadingBox;

    private final List<XtreamClient.Season> seasons = new ArrayList<XtreamClient.Season>();
    private final List<XtreamClient.Episode> episodes = new ArrayList<XtreamClient.Episode>();
    private SeasonAdapter seasonAdapter;
    private EpisodeAdapter episodeAdapter;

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
        setContentView(R.layout.activity_series);

        int seriesId = getIntent().getIntExtra("id", 0);
        String name = getIntent().getStringExtra("name");
        seriesTitle = (TextView) findViewById(R.id.seriesTitle);
        episodeCount = (TextView) findViewById(R.id.episodeCount);
        final Button favBtn = (Button) findViewById(R.id.favButton);
        final int favId = getIntent().getIntExtra("id", 0);
        setFavLabel(favBtn, prefs.isFav("series", favId));
        favBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                prefs.toggleFav("series", favId, getIntent().getStringExtra("name"), "");
                setFavLabel(favBtn, prefs.isFav("series", favId));
            }
        });
        seriesMeta = (TextView) findViewById(R.id.seriesMeta);
        seriesPlot = (TextView) findViewById(R.id.seriesPlot);
        seasonList = (ListView) findViewById(R.id.seasonList);
        episodeList = (ListView) findViewById(R.id.episodeList);
        loadingBox = findViewById(R.id.loadingBox);
        seriesTitle.setText(name == null ? "" : name);

        seasonAdapter = new SeasonAdapter();
        episodeAdapter = new EpisodeAdapter();
        seasonList.setAdapter(seasonAdapter);
        episodeList.setAdapter(episodeAdapter);

        seasonList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                showSeason(position);
                episodeList.requestFocus();
            }
        });
        episodeList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < episodes.size()) open(episodes.get(position));
            }
        });

        if (seriesId <= 0) {
            episodeCount.setText(R.string.nothing_here);
            return;
        }
        loadingBox.setVisibility(View.VISIBLE);
        XtreamClient.seriesData(prefs.server(), prefs.user(), prefs.pass(), seriesId,
                new XtreamClient.Cb<XtreamClient.SeriesData>() {
                    public void ok(XtreamClient.SeriesData data) {
                        if (isFinishing() || data == null) return;
                        loadingBox.setVisibility(View.GONE);
                        details = data.details;
                        showDetails();
                        seasons.clear();
                        seasons.addAll(data.seasons);
                        seasonAdapter.notifyDataSetChanged();
                        if (seasons.isEmpty()) {
                            episodeCount.setText(R.string.no_episodes);
                            return;
                        }
                        seasonList.setSelection(0);
                        showSeason(0);
                        seasonList.requestFocus();
                    }

                    public void fail(String message) {
                        if (isFinishing()) return;
                        loadingBox.setVisibility(View.GONE);
                        new AlertDialog.Builder(SeriesActivity.this)
                                .setTitle(R.string.tab_series)
                                .setMessage(message)
                                .setPositiveButton(R.string.close, new DialogInterface.OnClickListener() {
                                    public void onClick(DialogInterface d, int which) { finish(); }
                                })
                                .show();
                    }
                });
    }

    /** Genre, year and the plot, but only the parts the panel filled in. */
    private void showDetails() {
        StringBuilder meta = new StringBuilder();
        append(meta, details.genre);
        append(meta, details.released);
        append(meta, details.country);
        append(meta, details.duration);
        append(meta, details.rating);
        seriesMeta.setText(meta.toString());
        if (details.plot == null || details.plot.trim().isEmpty()) {
            seriesPlot.setVisibility(View.GONE);
        } else {
            seriesPlot.setText(details.plot.trim());
            seriesPlot.setVisibility(View.VISIBLE);
        }
    }

    private void append(StringBuilder b, String value) {
        if (value == null) return;
        String v = value.trim();
        if (v.isEmpty() || "null".equalsIgnoreCase(v) || "0".equals(v)) return;
        if (b.length() > 0) b.append("  \u00b7  ");
        b.append(v);
    }

    private void showSeason(int index) {
        if (index < 0 || index >= seasons.size()) return;
        XtreamClient.Season s = seasons.get(index);
        episodes.clear();
        episodes.addAll(s.episodes);
        episodeAdapter.notifyDataSetChanged();
        episodeList.setSelection(0);
        episodeCount.setText(s.name + "  \u00b7  " + episodes.size() + " " + getString(R.string.episodes));
    }

    /** An episode opens its own screen, where Play and Download sit together. */
    private void open(XtreamClient.Episode e) {
        Intent i = new Intent(this, FilmDetailActivity.class);
        i.putExtra("kind", "episode");
        i.putExtra("id", e.id);
        i.putExtra("name", e.title);
        i.putExtra("ext", e.ext);
        i.putExtra("sub", getIntent().getStringExtra("name"));
        i.putExtra("plot", details.plot);
        i.putExtra("cast", details.cast);
        i.putExtra("director", details.director);
        i.putExtra("genre", details.genre);
        i.putExtra("country", details.country);
        i.putExtra("duration", details.duration);
        i.putExtra("rating", details.rating);
        i.putExtra("released", details.released);
        startActivity(i);
    }

    private void play(XtreamClient.Episode e) {
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("id", e.id);
        i.putExtra("name", e.title);
        i.putExtra("kind", "episode");
        i.putExtra("ext", e.ext);
        i.putExtra("seriesName", getIntent().getStringExtra("name"));
        i.putExtra("episodeList", episodeListJson());
        startActivity(i);
    }

    /** Every episode of the series, so the player can list them and move to the next one. */
    private String episodeListJson() {
        org.json.JSONArray arr = new org.json.JSONArray();
        for (XtreamClient.Season season : seasons) {
            for (XtreamClient.Episode e : season.episodes) {
                org.json.JSONObject o = new org.json.JSONObject();
                try {
                    o.put("id", e.id);
                    o.put("title", e.title);
                    o.put("ext", e.ext);
                    o.put("num", e.num);
                    o.put("season", season.number);
                    o.put("seasonName", season.name);
                } catch (Exception ignored) {
                }
                arr.put(o);
            }
        }
        return arr.toString();
    }

    private final class SeasonAdapter extends BaseAdapter {
        public int getCount() { return seasons.size(); }

        public Object getItem(int position) { return seasons.get(position); }

        public long getItemId(int position) { return position; }

        public View getView(int position, View convertView, ViewGroup parent) {
            TextView v = (TextView) (convertView == null
                    ? LayoutInflater.from(SeriesActivity.this).inflate(R.layout.item_category, parent, false)
                    : convertView);
            v.setText(seasons.get(position).name);
            return v;
        }
    }

    private final class EpisodeAdapter extends BaseAdapter {
        public int getCount() { return episodes.size(); }

        public Object getItem(int position) { return episodes.get(position); }

        public long getItemId(int position) { return episodes.get(position).id; }

        public View getView(int position, View convertView, ViewGroup parent) {
            TextView v = (TextView) (convertView == null
                    ? LayoutInflater.from(SeriesActivity.this).inflate(R.layout.item_category, parent, false)
                    : convertView);
            XtreamClient.Episode e = episodes.get(position);
            v.setText(e.num + ".  " + e.title);
            return v;
        }
    }

    private void setFavLabel(Button b, boolean marked) {
        b.setText(marked ? "\u2605  " + getString(R.string.favourite_remove)
                : getString(R.string.favourite_add));
    }
}
