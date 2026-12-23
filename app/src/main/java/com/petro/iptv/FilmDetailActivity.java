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
import android.widget.ProgressBar;
import android.widget.TextView;

/** One film or one episode: watch it now, or keep it on the device for later. */
public class FilmDetailActivity extends Activity {

    private String kind, name, ext, poster;
    private int id;
    private TextView title, meta, status;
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
        meta = (TextView) findViewById(R.id.detailMeta);
        status = (TextView) findViewById(R.id.detailStatus);
        bar = (ProgressBar) findViewById(R.id.detailBar);
        playBtn = (Button) findViewById(R.id.playButton);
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
}
