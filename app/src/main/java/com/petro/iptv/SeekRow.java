package com.petro.iptv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.View;

/**
 * The seek row above the player bar: one grey rectangle, one white rectangle and a dot.
 *
 * It draws three flat shapes and nothing else, so it costs the old processor almost
 * nothing, and it repaints only when the position changes or focus moves.
 */
class SeekRow extends View {

    interface Listener {
        /** The person is moving the position himself; the time shown follows him. */
        void onScrub(long targetMs);

        /** He pressed OK on the row: go there now. */
        void onSeek(long targetMs);
    }

    private static final long STEP_MS = 10000;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int pad, trackH, dotR, ringR, ringW;
    private long durMs;
    private long posMs;
    private Listener listener;

    SeekRow(Context c) {
        super(c);
        setFocusable(true);
        setFocusableInTouchMode(true);
        float d = c.getResources().getDisplayMetrics().density;
        pad = (int) (10 * d);
        trackH = Math.max(2, (int) (4 * d));
        dotR = (int) (7 * d);
        ringR = (int) (15 * d);
        ringW = Math.max(2, (int) (2.5f * d));
    }

    void setListener(Listener l) { listener = l; }

    void setDuration(long ms) { durMs = ms > 0 ? ms : 0; invalidate(); }

    void setPosition(long ms) { posMs = ms > 0 ? ms : 0; invalidate(); }

    long position() { return posMs; }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int left = pad;
        int right = w - pad;
        if (right <= left) return;
        int cy = getHeight() / 2;
        float frac = durMs > 0 ? Math.min(1f, Math.max(0f, posMs / (float) durMs)) : 0f;
        int mx = left + (int) ((right - left) * frac);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF4A505A);
        canvas.drawRect(left, cy - trackH / 2, right, cy + trackH / 2, paint);
        paint.setColor(0xFFFFFFFF);
        canvas.drawRect(left, cy - trackH / 2, mx, cy + trackH / 2, paint);
        canvas.drawCircle(mx, cy, dotR, paint);
        if (isFocused()) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(ringW);
            canvas.drawCircle(mx, cy, ringR, paint);
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (durMs <= 0) return super.onKeyDown(keyCode, event);
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            long target = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ? posMs + STEP_MS : posMs - STEP_MS;
            if (target < 0) target = 0;
            if (target > durMs) target = durMs;
            posMs = target;
            invalidate();
            if (listener != null) listener.onScrub(target);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            if (listener != null) listener.onSeek(posMs);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onFocusChanged(boolean gain, int direction, Rect previous) {
        super.onFocusChanged(gain, direction, previous);
        invalidate();
    }
}
