package com.petro.iptv;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.OptIn;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import java.util.ArrayList;
import java.util.List;

/**
 * Plays one live channel. Tries the HLS address first, then the raw TS one, then
 * the same pair over plain http, because old televisions often fail the https
 * handshake against providers that use a modern certificate.
 */
public class PlayerActivity extends Activity {

    private PlayerView playerView;
    private TextView chTitle, chStatus, backHint;
    private View overlay;
    private ExoPlayer player;

    private final List<String> urls = new ArrayList<String>();
    private int attempt;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final Runnable hideOverlay = new Runnable() {
        public void run() {
            overlay.setVisibility(View.GONE);
            backHint.setVisibility(View.GONE);
        }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setContentView(R.layout.activity_player);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        playerView = (PlayerView) findViewById(R.id.playerView);
        playerView.setUseController(false);
        playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        chTitle = (TextView) findViewById(R.id.chTitle);
        chStatus = (TextView) findViewById(R.id.chStatus);
        overlay = findViewById(R.id.overlay);
        backHint = (TextView) findViewById(R.id.backHint);

        int id = getIntent().getIntExtra("id", 0);
        String name = getIntent().getStringExtra("name");
        chTitle.setText(name == null ? "" : name);

        Prefs prefs = new Prefs(this);
        String base = prefs.server();
        String u = Http.enc(prefs.user());
        String p = Http.enc(prefs.pass());
        String path = "/live/" + u + "/" + p + "/" + id;
        urls.add(base + path + ".m3u8");
        urls.add(base + path + ".ts");
        if (base.toLowerCase().startsWith("https://")) {
            String plain = "http://" + base.substring(8);
            urls.add(plain + path + ".m3u8");
            urls.add(plain + path + ".ts");
        }
        if (id <= 0 || !prefs.hasLogin()) {
            chStatus.setText(R.string.play_error);
            return;
        }
        start();
        ui.postDelayed(hideOverlay, 6000);
    }

    private void start() {
        releasePlayer();
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(this);
        // If the hardware decoder cannot handle the stream, fall back to another decoder
        // instead of failing on the spot.
        renderers.setEnableDecoderFallback(true);
        renderers.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF);

        // Small buffers: a weak television with little memory, on a live stream.
        DefaultLoadControl load = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(6000, 16000, 800, 1600)
                .build();

        player = new ExoPlayer.Builder(this, renderers)
                .setLoadControl(load)
                .build();
        player.setHandleAudioBecomingNoisy(true);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(PlaybackException error) {
                nextAttempt(error);
            }

            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_READY) {
                    chStatus.setText("");
                } else if (state == Player.STATE_BUFFERING) {
                    chStatus.setText("Buffering\u2026");
                    overlay.setVisibility(View.VISIBLE);
                }
            }
        });
        playerView.setPlayer(player);
        player.setMediaItem(MediaItem.fromUri(Uri.parse(urls.get(attempt))));
        player.prepare();
        player.setPlayWhenReady(true);
    }

    private void nextAttempt(PlaybackException error) {
        attempt++;
        if (attempt < urls.size()) {
            chStatus.setText("Trying another stream address\u2026");
            overlay.setVisibility(View.VISIBLE);
            start();
            return;
        }
        overlay.setVisibility(View.VISIBLE);
        backHint.setVisibility(View.VISIBLE);
        String detail = error == null ? "" : error.getErrorCodeName();
        chStatus.setText(getString(R.string.play_error) + (detail.isEmpty() ? "" : " (" + detail + ")"));
    }

    private void releasePlayer() {
        if (player != null) {
            player.release();
            player = null;
        }
        if (playerView != null) playerView.setPlayer(null);
    }

    @Override
    protected void onStop() {
        super.onStop();
        ui.removeCallbacks(hideOverlay);
        releasePlayer();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        releasePlayer();
    }
}
