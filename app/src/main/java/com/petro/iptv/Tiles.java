package com.petro.iptv;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small view builders for the poster rows. Built in code: faster than inflating a layout per tile. */
final class Tiles {

    static final int TILE_W = 96;
    static final int TILE_H = 136;

    private Tiles() { }

    static int dp(Context c, float value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, c.getResources().getDisplayMetrics());
    }

    static GradientDrawable rounded(Context c, int color, int strokeColor, int strokeDp, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        if (strokeDp > 0) d.setStroke(dp(c, strokeDp), strokeColor);
        return d;
    }

    /** One poster tile with its title underneath. */
    static LinearLayout tile(Context c, String title, String imageUrl, PosterLoader loader) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(dp(c, TILE_W + 8), dp(c, TILE_H + 26));
        boxLp.setMargins(dp(c, 6), dp(c, 4), dp(c, 6), dp(c, 4));
        box.setLayoutParams(boxLp);
        box.setFocusable(true);
        box.setFocusableInTouchMode(true);
        box.setBackground(rounded(c, Color.TRANSPARENT, Color.TRANSPARENT, 0, 8));
        box.setPadding(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4));

        FrameLayout posterBox = new FrameLayout(c);
        posterBox.setLayoutParams(new LinearLayout.LayoutParams(dp(c, TILE_W), dp(c, TILE_H)));
        posterBox.setBackground(rounded(c, 0xCC101A24, 0x40FFFFFF, 1, 8));
        ImageView poster = new ImageView(c);
        poster.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        posterBox.addView(poster);
        box.addView(posterBox);

        TextView label = new TextView(c);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(c, 22));
        lp.topMargin = dp(c, 4);
        label.setLayoutParams(lp);
        label.setText(title);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        label.setTextColor(0xFF101820);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(label);

        box.setTag(new Holder(poster, label));
        if (loader != null) loader.load(imageUrl, poster);
        return box;
    }

    static final class Holder {
        final ImageView poster;
        final TextView label;

        Holder(ImageView poster, TextView label) {
            this.poster = poster;
            this.label = label;
        }
    }

    /** The row container: a title above a horizontally scrolling strip. */
    static LinearLayout row(Context c, String title) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        row.setPadding(0, 0, 0, dp(c, 14));
        TextView heading = new TextView(c);
        heading.setText(title);
        heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        heading.setTextColor(0xFF101820);
        heading.setPadding(dp(c, 18), dp(c, 20), dp(c, 18), dp(c, 6));
        row.addView(heading);
        return row;
    }

    /** A single wide tile, used for the search entry. */
    static LinearLayout wideTile(Context c, String text) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, 260), dp(c, 46));
        lp.setMargins(dp(c, 6), dp(c, 4), dp(c, 6), dp(c, 4));
        box.setLayoutParams(lp);
        box.setFocusable(true);
        box.setBackground(rounded(c, 0xCC101A24, 0x40FFFFFF, 1, 8));
        TextView label = new TextView(c);
        label.setText(text);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        label.setTextColor(0xFF101820);
        label.setPadding(dp(c, 16), 0, dp(c, 16), 0);
        box.addView(label);
        return box;
    }

    static void setFocused(View v, boolean focused) {
        if (v == null) return;
        v.animate().scaleX(focused ? 1.08f : 1f).scaleY(focused ? 1.08f : 1f).setDuration(120).start();
        v.setBackground(rounded(v.getContext(),
                focused ? 0x40FFFFFF : Color.TRANSPARENT,
                focused ? 0xFFF2A33C : Color.TRANSPARENT,
                focused ? 2 : 0, 8));
    }
}
