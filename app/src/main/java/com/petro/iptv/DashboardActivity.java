package com.petro.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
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
    private LinearLayout menuContainer;
    private TextView dashTitle, dashInfo, dashHint;
    private View loadingBox;

    private final TextView[] counts = new TextView[3];
    private final TextView[] refreshers = new TextView[3];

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
        menuContainer = (LinearLayout) findViewById(R.id.menuContainer);
        dashTitle = (TextView) findViewById(R.id.dashTitle);
        dashInfo = (TextView) findViewById(R.id.dashInfo);
        dashHint = (TextView) findViewById(R.id.dashHint);
        loadingBox = findViewById(R.id.loadingBox);
        dashHint.setText(R.string.menu_hint);

        dashTitle.setText(R.string.dashboard);
        dashInfo.setText(getString(R.string.profile) + ": " + prefs.user() + "\n" + prefs.server()
                + "\n\n" + getString(R.string.choose_section));

        buildMenu();
        refreshAll();
    }

    private void buildMenu() {
        menuContainer.removeAllViews();
        addSection(R.string.tab_live, SEC_LIVE);
        addSection(R.string.tab_series, SEC_SERIES);
        addSection(R.string.tab_movies, SEC_MOVIES);
        addEntry(getString(R.string.settings), new View.OnClickListener() {
            public void onClick(View v) { showSettings(); }
        });
        addEntry(getString(R.string.switch_profile), new View.OnClickListener() {
            public void onClick(View v) { showProfiles(); }
        });
    }

    private void addSection(int titleRes, final int section) {
        addEntry(getString(titleRes), new View.OnClickListener() {
            public void onClick(View v) {
                Intent i = new Intent(DashboardActivity.this, ChannelsActivity.class);
                i.putExtra("section", section);
                startActivity(i);
            }
        });

        TextView count = new TextView(this);
        count.setTextColor(0xFF98A1AC);
        count.setTextSize(11);
        count.setPadding(Tiles.dp(this, 12), 0, Tiles.dp(this, 12), Tiles.dp(this, 2));
        count.setText("\u2014");
        menuContainer.addView(count);
        counts[section] = count;

        final TextView refresh = new TextView(this);
        refresh.setText(R.string.refresh);
        refresh.setTextSize(14);
        refresh.setTextColor(0xFFF2A33C);
        refresh.setPadding(Tiles.dp(this, 24), Tiles.dp(this, 6), Tiles.dp(this, 12), Tiles.dp(this, 8));
        refresh.setFocusable(true);
        refresh.setClickable(true);
        refresh.setBackgroundResource(R.drawable.menu_bg);
        refresh.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { refreshSection(section); }
        });
        refresh.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean hasFocus) {
                v.setBackgroundResource(R.drawable.menu_bg);
                v.setSelected(hasFocus);
            }
        });
        menuContainer.addView(refresh);
        refreshers[section] = refresh;
    }

    private void addEntry(String text, View.OnClickListener click) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(19);
        t.setTextColor(getResources().getColorStateList(R.color.menu_text));
        t.setPadding(Tiles.dp(this, 12), Tiles.dp(this, 9), Tiles.dp(this, 12), Tiles.dp(this, 9));
        t.setBackgroundResource(R.drawable.menu_bg);
        t.setFocusable(true);
        t.setClickable(true);
        t.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Tiles.dp(this, 2);
        t.setLayoutParams(lp);
        menuContainer.addView(t);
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
