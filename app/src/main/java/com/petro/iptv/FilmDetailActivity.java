package com.petro.iptv;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** One film or one episode: watch it now, or keep it on the device for later. */
public class FilmDetailActivity extends Activity {

    private String kind, name, ext, poster;
    private int id;
    private TextView title, meta, status, plot;
    private LinearLayout rows;
    private ProgressBar bar;
    private Button playBtn, dlBtn;
    private PosterLoader posters;

    private final BroadcastReceiver tick = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refresh();
        }
    };

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(UiFit.wrap(base));
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setContentView(R.layout.activity_detail);
        kind = getIntent().getStringExtra("kind");
        if (kind == null) kind = "movie";
        name = getIntent().getStringExtra("name");
        ext = getIntent().getStringExtra("ext");
        poster = getIntent().getStringExtra("poster");
        id = getIntent().getIntExtra("id", 0);
        String sub = getIntent().getStringExtra("sub");

        title = (TextView) findViewById(R.id.detailTitle);
        plot = (TextView) findViewById(R.id.detailPlot);
        rows = (LinearLayout) findViewById(R.id.detailRows);
        meta = (TextView) findViewById(R.id.detailMeta);
        status = (TextView) findViewById(R.id.detailStatus);
        bar = (ProgressBar) findViewById(R.id.detailBar);
        playBtn = (Button) findViewById(R.id.playButton);
        final Button favBtn = (Button) findViewById(R.id.favButton);
        final int filmId = getIntent().getIntExtra("id", 0);
        final Prefs favPrefs = new Prefs(this);
        setFavLabel(favBtn, favPrefs.isFav("movie", filmId));
        favBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                favPrefs.toggleFav("movie", filmId, getIntent().getStringExtra("name"),
                        getIntent().getStringExtra("poster"));
                setFavLabel(favBtn, favPrefs.isFav("movie", filmId));
            }
        });
        dlBtn = (Button) findViewById(R.id.downloadButton);
        ImageView art = (ImageView) findViewById(R.id.detailPoster);

        posters = new PosterLoader(this);
        title.setText(name == null ? "" : name);
        String kindWord = "episode".equals(kind) ? getString(R.string.label_episode) : getString(R.string.label_movie);
        meta.setText(sub == null || sub.isEmpty() ? kindWord : sub + "  \u00b7  " + kindWord);
        if (poster != null && !poster.isEmpty()) posters.load(poster, art);

        playBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { play(); }
        });
        dlBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { download(); }
        });
        refresh();
        showDetails(collectFromIntent());
        if ("movie".equals(kind)) loadDetails();
    }

    /** The fields the caller already knows, for an episode whose details come from its series. */
    private XtreamClient.Details collectFromIntent() {
        XtreamClient.Details d = new XtreamClient.Details();
        d.plot = safe("plot");
        d.cast = safe("cast");
        d.director = safe("director");
        d.genre = safe("genre");
        d.country = safe("country");
        d.duration = safe("duration");
        d.rating = safe("rating");
        d.released = safe("released");
        return d;
    }

    private String safe(String key) {
        String v = getIntent().getStringExtra(key);
        return v == null ? "" : v;
    }

    private void loadDetails() {
        Prefs p = new Prefs(this);
        XtreamClient.vodDetails(p.server(), p.user(), p.pass(), id, new XtreamClient.Cb<XtreamClient.Details>() {
            public void ok(XtreamClient.Details value) {
                if (isFinishing() || value == null) return;
                showDetails(value);
            }

            public void fail(String message) {
                // Details are a bonus: the screen still plays and downloads without them.
            }
        });
    }

    /** Only the fields the panel actually filled in; nothing empty is printed. */
    private void showDetails(XtreamClient.Details d) {
        rows.removeAllViews();
        // Language first: what the panel says, else what the stream itself showed last time.
        Prefs p = new Prefs(this);
        String[] seen = p.savedTracks(kind + "-" + id);
        String audio = !d.audio.isEmpty() ? d.audio : seen[0];
        String subs = !d.subs.isEmpty() ? d.subs : seen[1];
        if (audio.isEmpty()) audio = getString(R.string.languages_in_player);
        addRow(R.string.field_audio, audio);
        if (!subs.isEmpty()) addRow(R.string.field_subs, subs);
        addRow(R.string.field_genre, d.genre);
        addRow(R.string.field_year, d.released);
        addRow(R.string.field_country, d.country);
        addRow(R.string.field_duration, prettyDuration(d.duration));
        addRow(R.string.field_rating, d.rating);
        addRow(R.string.field_director, d.director);
        addRow(R.string.field_cast, d.cast);
        if (d.plot == null || d.plot.trim().isEmpty()) {
            plot.setVisibility(View.GONE);
        } else {
            plot.setText(d.plot.trim());
            plot.setVisibility(View.VISIBLE);
        }
    }

    private void addRow(int labelRes, String value) {
        if (value == null) return;
        String v = value.trim();
        if (v.isEmpty() || "null".equalsIgnoreCase(v) || "0".equals(v)) return;
        TextView t = new TextView(this);
        t.setTextSize(12);
        t.setTextColor(0xFF3C4753);
        t.setPadding(0, Tiles.dp(this, 2), 0, Tiles.dp(this, 2));
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        String label = getString(labelRes);
        sb.append(label).append("  ");
        sb.setSpan(new android.text.style.ForegroundColorSpan(0xFF8A5A1E), 0, label.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append(v);
        t.setText(sb);
        rows.addView(t);
    }

    /** Some panels send seconds, some send 01:45:00; show both as h:mm. */
    private String prettyDuration(String raw) {
        if (raw == null) return "";
        String v = raw.trim();
        if (v.isEmpty()) return "";
        if (v.matches("\\d+")) {
            try {
                long secs = Long.parseLong(v);
                if (secs <= 0) return "";
                return (secs / 3600) + "h " + ((secs % 3600) / 60) + "m";
            } catch (NumberFormatException e) {
                return v;
            }
        }
        return v;
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerReceiver(tick, new IntentFilter(DownloadService.ACTION_PROGRESS));
        refresh();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            unregisterReceiver(tick);
        } catch (Exception ignored) {
        }
    }

    private void play() {
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("id", id);
        i.putExtra("name", name);
        i.putExtra("kind", kind);
        i.putExtra("ext", ext);
        i.putExtra("poster", poster);
        startActivity(i);
    }

    private void download() {
        DownloadStore store = DownloadStore.get(this);
        DownloadItem d = store.find(kind + "-" + id);
        if (d == null) {
            DownloadItem item = new DownloadItem();
            item.kind = kind;
            item.streamId = id;
            item.name = name;
            item.ext = ext;
            item.poster = poster;
            item.created = System.currentTimeMillis();
            if (store.enqueue(item)) DownloadService.start(this, item.key());
        } else if (d.state == DownloadItem.DONE) {
            store.remove(d.key());
        } else {
            DownloadService.cancel(this, d.key());
        }
        refresh();
    }

    private void refresh() {
        DownloadItem d = DownloadStore.get(this).find(kind + "-" + id);
        if (d == null) {
            status.setText(R.string.detail_not_saved);
            bar.setVisibility(View.GONE);
            dlBtn.setText(R.string.download);
            return;
        }
        status.setText(d.statusText(this));
        bar.setVisibility(d.state == DownloadItem.RUNNING ? View.VISIBLE : View.GONE);
        bar.setMax(1000);
        bar.setProgress(d.percent());
        if (d.state == DownloadItem.DONE) dlBtn.setText(R.string.delete_download_short);
        else if (d.state == DownloadItem.RUNNING || d.state == DownloadItem.QUEUED) dlBtn.setText(R.string.cancel_download);
        else dlBtn.setText(R.string.download);
    }

    private void setFavLabel(Button b, boolean marked) {
        b.setText(marked ? "\u2605  " + getString(R.string.favourite_remove)
                : getString(R.string.favourite_add));
    }
}
