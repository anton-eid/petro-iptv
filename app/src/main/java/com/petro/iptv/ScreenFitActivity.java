package com.petro.iptv;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Screen fit. The television crops a few percent off each side, so this shrinks the
 * whole interface until its edges are inside the picture. Left and right move it,
 * and the white line shows where the picture ends.
 */
public class ScreenFitActivity extends Activity {

    private TextView value;
    private int fit;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(UiFit.wrap(base));
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        fit = new Prefs(this).fit();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundResource(R.drawable.app_bg);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        clp.topMargin = Tiles.dp(this, 34);
        col.setLayoutParams(clp);

        TextView title = new TextView(this);
        title.setText(R.string.screen_fit);
        title.setTextSize(22);
        title.setTextColor(0xFFECEFF3);
        col.addView(title);

        value = new TextView(this);
        value.setTextSize(38);
        value.setTextColor(0xFFFFFFFF);
        value.setPadding(0, Tiles.dp(this, 4), 0, Tiles.dp(this, 4));
        col.addView(value);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.addView(stepButton(R.string.smaller, -1));
        row.addView(stepButton(R.string.bigger, 1));
        col.addView(row);

        TextView hint = new TextView(this);
        hint.setText(R.string.screen_fit_hint);
        hint.setTextSize(13);
        hint.setTextColor(0xFFA8B0BB);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(Tiles.dp(this, 40), Tiles.dp(this, 14), Tiles.dp(this, 40), 0);
        col.addView(hint);

        root.addView(col);
        root.addView(new Guide(this));
        setContentView(root);
        update();
    }

    private TextView stepButton(int label, final int dir) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(15);
        b.setTextColor(0xFFECEFF3);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Tiles.dp(this, 22), Tiles.dp(this, 10), Tiles.dp(this, 22), Tiles.dp(this, 10));
        b.setBackgroundResource(R.drawable.btn_bg);
        b.setFocusable(true);
        b.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Tiles.dp(this, 8), 0, Tiles.dp(this, 8), 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { step(dir); }
        });
        return b;
    }

    private void step(int dir) {
        int next = fit + dir * UiFit.STEP;
        if (next < UiFit.MIN) next = UiFit.MIN;
        if (next > UiFit.MAX) next = UiFit.MAX;
        if (next == fit) return;
        fit = next;
        new Prefs(this).setFit(fit);
        update();
        recreate();
    }

    private void update() {
        value.setText(fit + "%");
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            step(-1);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            step(1);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /** The white line is where the picture ends on a television that crops the edges. */
    private static final class Guide extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Guide(Context c) {
            super(c);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2, Tiles.dp(getContext(), 2)));
            paint.setColor(0xFFFFFFFF);
            int w = getWidth();
            int h = getHeight();
            int dx = (int) (w * 0.05f);
            int dy = (int) (h * 0.05f);
            canvas.drawRect(dx, dy, w - dx, h - dy, paint);
        }
    }
}
