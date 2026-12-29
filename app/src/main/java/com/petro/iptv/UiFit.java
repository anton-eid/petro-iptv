package com.petro.iptv;

import android.content.Context;
import android.content.res.Configuration;

/**
 * The whole interface scaled so its edges sit inside the picture on a television
 * that crops the sides. It works by scaling the screen density, so every screen
 * gets it, not only the one where it was set, and nothing has to be redrawn twice.
 */
final class UiFit {

    static final int MIN = 90;
    static final int MAX = 100;
    static final int STEP = 2;

    private UiFit() { }

    static Context wrap(Context base) {
        int pct = new Prefs(base).fit();
        if (pct == 100) return base;
        Configuration c = new Configuration(base.getResources().getConfiguration());
        int dpi = base.getResources().getDisplayMetrics().densityDpi;
        c.densityDpi = Math.max(72, (int) (dpi * pct / 100f));
        return base.createConfigurationContext(c);
    }
}
