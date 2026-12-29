package com.petro.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** What is saved on this device, what is still coming, and how much room is left. */
public class DownloadsActivity extends Activity {

    private ListView list;
    private TextView space;
    private final List<DownloadItem> items = new ArrayList<DownloadItem>();
    private Adapter adapter;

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
        setContentView(R.layout.activity_downloads);
        list = (ListView) findViewById(R.id.downloadList);
        space = (TextView) findViewById(R.id.spaceLine);
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                act(items.get(position));
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                remove(items.get(position));
                return true;
            }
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

    private void refresh() {
        items.clear();
        items.addAll(DownloadStore.get(this).all());
        adapter.notifyDataSetChanged();
        long used = 0;
        for (DownloadItem d : items) if (d.state == DownloadItem.DONE) used += d.done;
        space.setText(getString(R.string.free_space) + " " + DownloadItem.size(freeBytes())
                + "  \u00b7  " + getString(R.string.downloads_take, DownloadItem.size(used)));
    }

    private long freeBytes() {
        try {
            File dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES);
            if (dir == null) dir = getFilesDir();
            StatFs stat = new StatFs(dir.getAbsolutePath());
            return stat.getAvailableBlocksLong() * stat.getBlockSizeLong();
        } catch (Exception e) {
            return -1;
        }
    }

    /** OK does the obvious thing for the state the download is in. */
    private void act(DownloadItem d) {
        if (d.state == DownloadItem.DONE) {
            Intent i = new Intent(this, PlayerActivity.class);
            i.putExtra("file", d.path);
            i.putExtra("name", d.name);
            i.putExtra("kind", "local");
            startActivity(i);
        } else if (d.state == DownloadItem.RUNNING || d.state == DownloadItem.QUEUED) {
            DownloadService.cancel(this, d.key());
            refresh();
        } else {
            DownloadItem again = DownloadStore.get(this).find(d.key());
            if (again != null) {
                again.state = DownloadItem.QUEUED;
                again.reason = "";
                DownloadStore.get(this).update(again);
                DownloadService.start(this, again.key());
                refresh();
            }
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, android.view.KeyEvent event) {
        if (keyCode == android.view.KeyEvent.KEYCODE_MENU && !items.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.downloads)
                    .setMessage(R.string.delete_all)
                    .setPositiveButton(R.string.delete, new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface dialog, int which) {
                            DownloadStore.get(DownloadsActivity.this).removeAll();
                            refresh();
                        }
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void remove(final DownloadItem d) {
        new AlertDialog.Builder(this)
                .setTitle(d.name)
                .setMessage(R.string.delete_download)
                .setPositiveButton(R.string.delete, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        DownloadStore.get(DownloadsActivity.this).remove(d.key());
                        refresh();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private final class Adapter extends BaseAdapter {
        public int getCount() { return items.size(); }

        public Object getItem(int position) { return items.get(position); }

        public long getItemId(int position) { return position; }

        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView;
            if (v == null) {
                v = LayoutInflater.from(DownloadsActivity.this).inflate(R.layout.item_download, parent, false);
            }
            DownloadItem d = items.get(position);
            ((TextView) v.findViewById(R.id.dlName)).setText(d.name);
            ((TextView) v.findViewById(R.id.dlStatus)).setText(d.statusText(DownloadsActivity.this));
            ProgressBar bar = (ProgressBar) v.findViewById(R.id.dlBar);
            bar.setMax(1000);
            bar.setProgress(d.percent());
            return v;
        }
    }
}
