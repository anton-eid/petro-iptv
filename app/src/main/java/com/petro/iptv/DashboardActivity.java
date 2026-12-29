package com.petro.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * The first screen: a short text menu, Morph style. Live TV, Series and Movies
 * each carry their own Refresh underneath, then Settings and Switch profile.
 */
public class DashboardActivity extends Activity {

    private static final int SEC_LIVE = 0;
    private static final int SEC_MOVIES = 1;
    private static final int SEC_SERIES = 2;

    private Prefs prefs;
    private LinearLayout tileRow;
    private int tilePx;
    private TextView dashInfo;
    private View loadingBox;

    private final TextView[] counts = new TextView[3];
    private final TextView[] refreshers = new TextView[3];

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
        setContentView(R.layout.activity_dashboard);
        tileRow = (LinearLayout) findViewById(R.id.tileRow);
        // Six tiles, evenly spread: shrink them rather than let the row run off.
        int want = getResources().getDimensionPixelSize(R.dimen.tile_size);
        int avail = getResources().getDisplayMetrics().widthPixels - Tiles.dp(this, 40);
        int fit = (avail - Tiles.dp(this, 12 * 2 * 6)) / 6;
        tilePx = fit > 0 && fit < want ? fit : want;
        dashInfo = (TextView) findViewById(R.id.dashInfo);
        loadingBox = findViewById(R.id.loadingBox);
        dashInfo.setText(getString(R.string.profile) + ": " + prefs.user() + "  \u00b7  " + prefs.server());

        buildTiles();
        refreshAll();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            new AlertDialog.Builder(this)
                    .setItems(new CharSequence[]{getString(R.string.downloads), getString(R.string.account)},
                            new DialogInterface.OnClickListener() {
                                public void onClick(DialogInterface d, int which) {
                                    if (which == 0) startActivity(new Intent(DashboardActivity.this, DownloadsActivity.class));
                                    else showSettings();
                                }
                            })
                    .show();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void buildTiles() {
        tileRow.removeAllViews();
        addTile(R.string.tab_live, R.drawable.ic_live, SEC_LIVE, true);
        addTile(R.string.tab_series, R.drawable.ic_series, SEC_SERIES, true);
        addTile(R.string.tab_movies, R.drawable.ic_movies, SEC_MOVIES, true);
        addTile(R.string.downloads, R.drawable.ic_download, -3, false);
        addTile(R.string.settings, R.drawable.ic_settings, -1, false);
        addTile(R.string.switch_profile, R.drawable.ic_profile, -2, false);
    }

    /** One column: square tile with its mark, the name under it, and Refresh if it is a section. */
    private void addTile(int titleRes, int iconRes, final int section, boolean withRefresh) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        colLp.setMargins(Tiles.dp(this, 12), 0, Tiles.dp(this, 12), 0);
        column.setLayoutParams(colLp);

        FrameLayout tile = new FrameLayout(this);
        LinearLayout.LayoutParams tileLp = new LinearLayout.LayoutParams(
                tilePx, tilePx);
        tile.setLayoutParams(tileLp);
        tile.setBackground(Tiles.rounded(this, 0xFF232A34, 0, 0, 10));
        tile.setFocusable(true);
        tile.setClickable(true);

        ImageView icon = new ImageView(this);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(
                Tiles.dp(this, 54), Tiles.dp(this, 54), Gravity.CENTER);
        iconLp.bottomMargin = Tiles.dp(this, 22);
        icon.setLayoutParams(iconLp);
        icon.setImageResource(iconRes);
        tile.addView(icon);

        tile.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (section >= 0) {
                    Intent i = new Intent(DashboardActivity.this, ChannelsActivity.class);
                    i.putExtra("section", section);
                    startActivity(i);
                } else if (section == -1) {
                    showSettings();
                } else if (section == -3) {
                    startActivity(new Intent(DashboardActivity.this, DownloadsActivity.class));
                } else {
                    showProfiles();
                }
            }
        });
        tile.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean hasFocus) {
                v.setScaleX(hasFocus ? 1.07f : 1f);
                v.setScaleY(hasFocus ? 1.07f : 1f);
                v.setBackground(Tiles.rounded(v.getContext(),
                        hasFocus ? 0xFF2B333F : 0xFF232A34,
                        hasFocus ? 0xFFFFFFFF : 0,
                        hasFocus ? 3 : 0, 10));
            }
        });
        column.addView(tile);

        TextView name = new TextView(this);
        name.setText(titleRes);
        name.setTextSize(14);
        name.setTextColor(0xFFECEFF3);
        name.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout.LayoutParams nameLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        nameLp.bottomMargin = Tiles.dp(this, 12);
        name.setLayoutParams(nameLp);
        tile.addView(name);

        if (withRefresh) {
            final TextView refresh = new TextView(this);
            refresh.setText(R.string.refresh);
            refresh.setTextSize(12);
            refresh.setTextColor(0xFFA8B0BB);
            refresh.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    tilePx, LinearLayout.LayoutParams.WRAP_CONTENT);
            rLp.topMargin = Tiles.dp(this, 4);
            refresh.setLayoutParams(rLp);
            refresh.setFocusable(true);
            refresh.setClickable(true);
            refresh.setBackground(Tiles.rounded(this, 0, 0, 0, 6));
            refresh.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { refreshSection(section); }
            });
            refresh.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                public void onFocusChange(View v, boolean hasFocus) {
                    v.setBackground(Tiles.rounded(v.getContext(),
                            hasFocus ? 0x1AFFFFFF : 0,
                            hasFocus ? 0xFFFFFFFF : 0,
                            hasFocus ? 2 : 0, 6));
                }
            });
            column.addView(refresh);
            refreshers[section] = refresh;

            TextView count = new TextView(this);
            count.setTextColor(0xFFA8B0BB);
            count.setTextSize(10);
            count.setGravity(Gravity.CENTER_HORIZONTAL);
            count.setText("");
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    tilePx, LinearLayout.LayoutParams.WRAP_CONTENT);
            cLp.topMargin = Tiles.dp(this, 3);
            count.setLayoutParams(cLp);
            column.addView(count);
            counts[section] = count;
        }

        tileRow.addView(column);
    }

    private void refreshAll() {
        refreshSection(SEC_LIVE);
        refreshSection(SEC_SERIES);
        refreshSection(SEC_MOVIES);
    }

    private void refreshSection(final int section) {
        final TextView label = refreshers[section];
        final TextView count = counts[section];
        if (label == null || count == null) return;
        label.setText(R.string.refreshing);
        XtreamClient.Cb<List<XtreamClient.Category>> cb = new XtreamClient.Cb<List<XtreamClient.Category>>() {
            public void ok(List<XtreamClient.Category> value) {
                if (isFinishing()) return;
                label.setText(R.string.refreshed);
                label.postDelayed(new Runnable() {
                    public void run() {
                        label.setText(R.string.refresh);
                    }
                }, 1500);
                count.setText(value.size() + " " + getString(R.string.categories_count));
            }

            public void fail(String message) {
                if (isFinishing()) return;
                label.setText(R.string.refresh);
                count.setText(message);
            }
        };
        if (section == SEC_LIVE) XtreamClient.liveCategories(prefs.server(), prefs.user(), prefs.pass(), cb);
        else if (section == SEC_MOVIES) XtreamClient.vodCategories(prefs.server(), prefs.user(), prefs.pass(), cb);
        else XtreamClient.seriesCategories(prefs.server(), prefs.user(), prefs.pass(), cb);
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
                .setNeutralButton(R.string.screen_fit, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        startActivity(new Intent(DashboardActivity.this, ScreenFitActivity.class));
                    }
                })
                .show();
    }

    private void showProfiles() {
        final List<String[]> list = prefs.profiles();
        final String[] labels = new String[list.size() + 1];
        for (int i = 0; i < list.size(); i++) {
            String[] p = list.get(i);
            boolean active = p[0].equals(prefs.server()) && p[1].equals(prefs.user());
            labels[i] = p[1] + "  \u00b7  " + p[0] + (active ? "  \u2713" : "");
        }
        labels[list.size()] = getString(R.string.add_profile);
        new AlertDialog.Builder(this)
                .setTitle(R.string.switch_profile)
                .setItems(labels, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (which < list.size()) {
                            String[] p = list.get(which);
                            prefs.saveLogin(p[0], p[1], p[2]);
                            recreate();
                        } else {
                            Intent i = new Intent(DashboardActivity.this, LoginActivity.class);
                            i.putExtra("addProfile", true);
                            startActivity(i);
                            finish();
                        }
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }
}
