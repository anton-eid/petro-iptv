package com.petro.iptv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.TrackGroup;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Plays one live channel.
 *
 * The connection is never downgraded: if the provider's address is https, the
 * stream is fetched over https only, and if it fails the reason is shown as it
 * is. The stream address carries the account's username and password, so
 * quietly retrying it over plain http would put them in clear text. A plain
 * http address is used only when the person typed one on purpose.
 */
public class PlayerActivity extends Activity {

    private PlayerView playerView;
    private TextView chTitle, chStatus, backHint, liveDelay;
    private View controlBar, episodeOverlay;
    private TextView episodeOverlayNow, seekHint;
    private SeekRow seekRow;
    private TextView seekNow, seekDur;
    private LinearLayout barButtons;
    private TextView pauseButton;
    private boolean scrubbing;
    private long scrubTarget;
    private LinearLayout autoBox;
    private TextView autoText;
    private int autoLeft;
    private ListView episodeOverlayList;
    private long lastSeekAt;
    private final java.util.List<EpisodeRef> episodeRefs = new java.util.ArrayList<EpisodeRef>();
    private View overlay;
    private ExoPlayer player;

    private final List<String> urls = new ArrayList<String>();
    private int attempt;
    private final Handler ui = new Handler(Looper.getMainLooper());

    // A live stream that goes quiet gets nudged back before it is called a failure.
    private long stalledSince;
    private int reconnects;
    private boolean choiceApplied;
    private long startMs = -1;
    private long lastSavedPos;

    private final Runnable stallWatch = new Runnable() {
        public void run() {
            if (player == null) return;
            if (player.getPlaybackState() == Player.STATE_BUFFERING) {
                if (stalledSince == 0) {
                    stalledSince = SystemClock.elapsedRealtime();
                } else if (SystemClock.elapsedRealtime() - stalledSince > 12000) {
                    stalledSince = 0;
                    if (reconnects < 2) {
                        reconnects++;
                        chStatus.setText(R.string.reconnecting);
                        overlay.setVisibility(View.VISIBLE);
                        try {
                            // Back to the live edge, not to where it stopped, so the
                            // picture does not drift further and further behind.
                            if (isLive()) player.seekToDefaultPosition();
                            player.prepare();
                        } catch (Exception ignored) {
                        }
                    } else {
                        nextAttempt(null);
                    }
                }
            } else {
                stalledSince = 0;
                if (player.getPlaybackState() == Player.STATE_READY) reconnects = 0;
            }
            ui.postDelayed(this, 3000);
        }
    };

    private final Runnable hideOverlay = new Runnable() {
        public void run() {
            overlay.setVisibility(View.GONE);
            backHint.setVisibility(View.GONE);
        }
    };

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(UiFit.wrap(base));
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setContentView(R.layout.activity_player);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        playerView = (PlayerView) findViewById(R.id.playerView);
        boolean touch = getPackageManager().hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
        playerView.setUseController(touch);
        playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        chTitle = (TextView) findViewById(R.id.chTitle);
        chStatus = (TextView) findViewById(R.id.chStatus);
        overlay = findViewById(R.id.overlay);
        backHint = (TextView) findViewById(R.id.backHint);
        liveDelay = (TextView) findViewById(R.id.liveDelay);
        controlBar = findViewById(R.id.controlBar);
        episodeOverlay = findViewById(R.id.episodeOverlay);
        episodeOverlayList = (ListView) findViewById(R.id.episodeOverlayList);
        episodeOverlayNow = (TextView) findViewById(R.id.episodeOverlayNow);
        seekHint = (TextView) findViewById(R.id.seekHint);
        seekRow = (SeekRow) findViewById(R.id.seekRow);
        seekNow = (TextView) findViewById(R.id.seekNow);
        seekDur = (TextView) findViewById(R.id.seekDur);
        barButtons = (LinearLayout) findViewById(R.id.barButtons);
        seekRow.setListener(new SeekRow.Listener() {
            public void onScrub(long target) {
                scrubbing = true;
                scrubTarget = target;
                seekNow.setText(clock(target));
                long dur = player == null ? 0 : player.getDuration();
                showSeekHint(clock(target) + (dur > 0 ? " / " + clock(dur) : ""));
                ui.removeCallbacks(commitScrub);
                ui.postDelayed(commitScrub, 600);
                ui.removeCallbacks(hideBarSoon);
                ui.postDelayed(hideBarSoon, 7000);
            }

            public void onSeek(long target) {
                onScrub(target);
                ui.removeCallbacks(commitScrub);
                commitScrub.run();
            }
        });
        if (isLive()) {
            seekRow.setVisibility(View.GONE);
            seekRow.setFocusable(false);
            seekNow.setVisibility(View.GONE);
            seekDur.setVisibility(View.GONE);
        }
        buildControlBar();
        loadEpisodeList();

        int id = getIntent().getIntExtra("id", 0);
        String name = getIntent().getStringExtra("name");
        chTitle.setText(name == null ? "" : name);

        Prefs prefs = new Prefs(this);
        if (id <= 0 || !prefs.hasLogin()) {
            chStatus.setText(R.string.play_error);
            return;
        }
        String local = getIntent().getStringExtra("file");
        if (local != null && !local.isEmpty()) {
            urls.add(local);
        } else {
        String base = prefs.server();
        String u = Http.enc(prefs.user());
        String p = Http.enc(prefs.pass());
        String kind = getIntent().getStringExtra("kind");
        String ext = getIntent().getStringExtra("ext");
        if (ext == null || ext.isEmpty()) ext = "mp4";
        // Same scheme as the saved address, never switched.
        if ("movie".equals(kind)) {
            urls.add(base + "/movie/" + u + "/" + p + "/" + id + "." + ext);
        } else if ("episode".equals(kind)) {
            urls.add(base + "/series/" + u + "/" + p + "/" + id + "." + ext);
        } else {
            urls.add(base + "/live/" + u + "/" + p + "/" + id + ".m3u8");
            urls.add(base + "/live/" + u + "/" + p + "/" + id + ".ts");
        }
        }

        startMs = getIntent().getLongExtra("startMs", -1);
        start();
        ui.postDelayed(hideOverlay, 6000);
        ui.postDelayed(savePos, 5000);
    }

    private void start() {
        releasePlayer();
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(this);
        // If the hardware decoder cannot handle the stream, fall back to another
        // decoder instead of failing on the spot.
        renderers.setEnableDecoderFallback(true);
        renderers.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF);

        // A live stream gets a deep buffer so a wobble in the provider's feed is
        // absorbed instead of shown. Films and saved files keep a smaller one, so
        // starting stays quick and a weak television is not filled with memory.
        boolean live = !"movie".equals(getIntent().getStringExtra("kind"))
                && !"episode".equals(getIntent().getStringExtra("kind"))
                && !"local".equals(getIntent().getStringExtra("kind"));
        DefaultLoadControl.Builder lb = new DefaultLoadControl.Builder();
        if (live) {
            // Live stays live: a small buffer, so what he sees is what is happening.
            lb.setBufferDurationsMs(4000, 10000, 1500, 3000);
        } else {
            lb.setBufferDurationsMs(8000, 30000, 1200, 2500);
        }

        // A live feed that hiccups is retried more times before it is called a failure.
        DefaultMediaSourceFactory sources = new DefaultMediaSourceFactory(this)
                .setLoadErrorHandlingPolicy(new DefaultLoadErrorHandlingPolicy(live ? 8 : 3));

        player = new ExoPlayer.Builder(this, renderers)
                .setLoadControl(lb.build())
                .setMediaSourceFactory(sources)
                .build();
        player.setHandleAudioBecomingNoisy(true);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(PlaybackException error) {
                nextAttempt(error);
            }

            @Override
            public void onTracksChanged(Tracks tracks) {
                rememberTracks(tracks);
                applyRememberedChoice(tracks);
            }

            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_READY) {
                    chStatus.setText("");
                } else if (state == Player.STATE_BUFFERING) {
                    chStatus.setText("Buffering\u2026");
                    overlay.setVisibility(View.VISIBLE);
                } else if (state == Player.STATE_ENDED) {
                    startCountdown();
                }
            }
        });
        playerView.setPlayer(player);
        String src = urls.get(attempt);
        Uri uri = src.startsWith("/") ? Uri.fromFile(new java.io.File(src)) : Uri.parse(src);
        MediaItem item = MediaItem.fromUri(uri);
        if (live) {
            // Aim three seconds behind the live edge, not as far back as the buffer allows.
            item = item.buildUpon()
                    .setLiveConfiguration(new MediaItem.LiveConfiguration.Builder()
                            .setTargetOffsetMs(3000)
                            .build())
                    .build();
        }
        player.setMediaItem(item);
        player.prepare();
        player.setPlayWhenReady(true);
        if (startMs > 0) {
            player.seekTo(startMs);
            chStatus.setText("");
        }
        reconnects = 0;
        stalledSince = 0;
        ui.removeCallbacks(stallWatch);
        ui.postDelayed(stallWatch, 3000);
        ui.removeCallbacks(delayTick);
        ui.postDelayed(delayTick, 1200);
    }

    /** Where he got to, kept every few seconds and when he leaves. */
    private final Runnable savePos = new Runnable() {
        public void run() {
            savePosition();
            ui.postDelayed(this, 5000);
        }
    };

    private void savePosition() {
        if (player == null) return;
        long pos = player.getCurrentPosition();
        long dur = player.getDuration();
        if (pos <= 0 || pos == lastSavedPos) return;
        lastSavedPos = pos;
        String kind = getIntent().getStringExtra("kind");
        if (kind == null) kind = "live";
        if ("live".equals(kind)) return;
        String key = kind + "-" + ("local".equals(kind) ? safePath() : String.valueOf(getIntent().getIntExtra("id", 0)));
        ContinueStore.get(this).record(key, kind, getIntent().getIntExtra("id", 0),
                getIntent().getStringExtra("name"), getIntent().getStringExtra("poster"),
                getIntent().getStringExtra("ext"), safePath(), pos, dur);
    }

    private String safePath() {
        String f = getIntent().getStringExtra("file");
        return f == null ? "" : f;
    }

    private String streamKey() {
        return getIntent().getStringExtra("kind") + "-" + getIntent().getIntExtra("id", 0);
    }

    /** The languages the stream really carries, kept so the film screen can show them too. */
    private void rememberTracks(Tracks tracks) {
        StringBuilder audio = new StringBuilder();
        StringBuilder subs = new StringBuilder();
        for (Tracks.Group g : tracks.getGroups()) {
            for (int i = 0; i < g.length; i++) {
                androidx.media3.common.Format f = g.getTrackFormat(i);
                if (g.getType() == C.TRACK_TYPE_AUDIO) {
                    if (audio.length() > 0) audio.append(", ");
                    audio.append(languageOf(f));
                } else if (g.getType() == C.TRACK_TYPE_TEXT) {
                    if (subs.length() > 0) subs.append(", ");
                    subs.append(languageOf(f));
                }
            }
        }
        new Prefs(this).saveTracks(streamKey(), audio.toString(), subs.toString());
    }

    private String languageOf(androidx.media3.common.Format f) {
        String lang = f.language;
        if (lang != null && !lang.isEmpty() && !"und".equals(lang)) {
            java.util.Locale l = new java.util.Locale(lang);
            String name = l.getDisplayLanguage(java.util.Locale.ENGLISH);
            if (name != null && !name.isEmpty() && !name.equals(lang)) return name;
            return lang;
        }
        if (f.label != null && !f.label.isEmpty()) return f.label;
        return "Track";
    }

    private void applyRememberedChoice(Tracks tracks) {
        if (choiceApplied) return;
        Prefs p = new Prefs(this);
        String wantAudio = p.audioPref();
        String wantSub = p.subPref();
        if (wantAudio.isEmpty() && wantSub.isEmpty()) return;
        choiceApplied = true;
        androidx.media3.common.TrackSelectionParameters.Builder b = player.getTrackSelectionParameters().buildUpon();
        if (!wantAudio.isEmpty()) {
            TrackSelectionOverride o = findOverride(tracks, C.TRACK_TYPE_AUDIO, wantAudio);
            if (o != null) b.setOverrideForType(o);
        }
        if ("off".equals(wantSub)) {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true);
        } else if (!wantSub.isEmpty()) {
            TrackSelectionOverride o = findOverride(tracks, C.TRACK_TYPE_TEXT, wantSub);
            if (o != null) {
                b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false);
                b.setOverrideForType(o);
            }
        }
        player.setTrackSelectionParameters(b.build());
    }

    private TrackSelectionOverride findOverride(Tracks tracks, int type, String want) {
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != type) continue;
            for (int i = 0; i < g.length; i++) {
                if (languageOf(g.getTrackFormat(i)).equalsIgnoreCase(want)) {
                    return new TrackSelectionOverride(g.getMediaTrackGroup(), i);
                }
            }
        }
        return null;
    }

    /** Lets him pick the audio or the subtitle track, and remembers it for next time. */
    private void chooseTrack(final int type) {
        if (player == null) return;
        final java.util.List<String> names = new java.util.ArrayList<String>();
        final java.util.List<Tracks.Group> groups = new java.util.ArrayList<Tracks.Group>();
        final java.util.List<Integer> indexes = new java.util.ArrayList<Integer>();
        if (type == C.TRACK_TYPE_TEXT) {
            names.add(getString(R.string.subtitles_off));
            groups.add(null);
            indexes.add(-1);
        }
        for (Tracks.Group g : player.getCurrentTracks().getGroups()) {
            if (g.getType() != type) continue;
            for (int i = 0; i < g.length; i++) {
                names.add(languageOf(g.getTrackFormat(i)));
                groups.add(g);
                indexes.add(i);
            }
        }
        if (names.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle(type == C.TRACK_TYPE_AUDIO ? R.string.audio : R.string.subtitles)
                    .setMessage(R.string.one_track_only)
                    .setPositiveButton(R.string.close, null)
                    .show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(type == C.TRACK_TYPE_AUDIO ? R.string.audio : R.string.subtitles)
                .setItems(names.toArray(new CharSequence[0]), new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        Prefs p = new Prefs(PlayerActivity.this);
                        androidx.media3.common.TrackSelectionParameters.Builder b =
                                player.getTrackSelectionParameters().buildUpon();
                        Tracks.Group g = groups.get(which);
                        int idx = indexes.get(which);
                        if (g == null) {
                            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true);
                            p.setSubPref("off");
                        } else {
                            b.setTrackTypeDisabled(type, false);
                            b.setOverrideForType(new TrackSelectionOverride(g.getMediaTrackGroup(), idx));
                            String name = languageOf(g.getTrackFormat(idx));
                            if (type == C.TRACK_TYPE_AUDIO) p.setAudioPref(name);
                            else p.setSubPref(name);
                        }
                        player.setTrackSelectionParameters(b.build());
                    }
                })
                .show();
    }

    private boolean isLive() {
        String k = getIntent().getStringExtra("kind");
        return !"movie".equals(k) && !"episode".equals(k) && !"local".equals(k);
    }

    /** How far behind the live edge the picture is, once a second, so he can see it is live. */
    private final Runnable delayTick = new Runnable() {
        public void run() {
            if (player == null) return;
            if (isLive()) {
                long offset = player.getCurrentLiveOffset();
                if (offset != C.TIME_UNSET && offset >= 0) {
                    liveDelay.setText("LIVE  \u2212" + (offset / 1000) + "s");
                    liveDelay.setVisibility(View.VISIBLE);
                } else {
                    liveDelay.setText("LIVE");
                    liveDelay.setVisibility(View.VISIBLE);
                }
            } else {
                liveDelay.setVisibility(View.GONE);
                if (controlBar.getVisibility() == View.VISIBLE) refreshSeek();
            }
            ui.postDelayed(this, 1000);
        }
    };

    /** The next episode starts on its own, with a countdown he can stop. */
    private void startCountdown() {
        if (!"episode".equals(getIntent().getStringExtra("kind")) || episodeRefs.isEmpty()) return;
        EpisodeRef now = currentEpisode();
        int at = now == null ? -1 : episodeRefs.indexOf(now);
        if (at < 0 || at + 1 >= episodeRefs.size()) return;
        if (autoBox == null) buildAutoBox();
        autoLeft = 8;
        autoText.setText(getString(R.string.next_in, autoLeft));
        autoBox.setVisibility(View.VISIBLE);
        autoBox.requestFocus();
        ui.removeCallbacks(autoTick);
        ui.postDelayed(autoTick, 1000);
    }

    private void buildAutoBox() {
        autoBox = new LinearLayout(this);
        autoBox.setOrientation(LinearLayout.HORIZONTAL);
        autoBox.setGravity(android.view.Gravity.CENTER_VERTICAL);
        autoBox.setBackgroundResource(R.drawable.bar_bg);
        autoBox.setPadding(Tiles.dp(this, 18), Tiles.dp(this, 12), Tiles.dp(this, 12), Tiles.dp(this, 12));
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = Tiles.dp(this, 26);
        autoBox.setLayoutParams(lp);

        autoText = new TextView(this);
        autoText.setTextSize(15);
        autoText.setTextColor(0xFFECEFF3);
        autoBox.addView(autoText);

        TextView cancel = new TextView(this);
        cancel.setText(R.string.cancel_countdown);
        cancel.setTextSize(15);
        cancel.setTextColor(0xFFECEFF3);
        cancel.setFocusable(true);
        cancel.setClickable(true);
        cancel.setPadding(Tiles.dp(this, 16), Tiles.dp(this, 8), Tiles.dp(this, 16), Tiles.dp(this, 8));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = Tiles.dp(this, 18);
        cancel.setLayoutParams(clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { stopCountdown(); }
        });
        cancel.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean hasFocus) {
                v.setBackground(Tiles.rounded(v.getContext(),
                        hasFocus ? 0x1AFFFFFF : 0,
                        hasFocus ? 0xFFFFFFFF : 0,
                        hasFocus ? 3 : 0, 6));
            }
        });
        autoBox.addView(cancel);
        ((ViewGroup) findViewById(android.R.id.content)).addView(autoBox);
    }

    private void stopCountdown() {
        ui.removeCallbacks(autoTick);
        if (autoBox != null) autoBox.setVisibility(View.GONE);
    }

    private final Runnable autoTick = new Runnable() {
        public void run() {
            if (autoLeft > 0) {
                autoLeft--;
                autoText.setText(getString(R.string.next_in, autoLeft));
                ui.postDelayed(this, 1000);
                return;
            }
            stopCountdown();
            playNextEpisode();
        }
    };

    private void nextAttempt(PlaybackException error) {
        attempt++;
        if (attempt < urls.size()) {
            chStatus.setText("Trying the other stream address\u2026");
            overlay.setVisibility(View.VISIBLE);
            start();
            return;
        }
        fail(reason(error));
    }

    /** The real reason, in words a person can act on. */
    private String reason(PlaybackException e) {
        if (e == null) return "The player stopped for an unknown reason.";
        Throwable cause = e.getCause();
        String causeClass = cause == null ? "" : cause.getClass().getName().toLowerCase(Locale.US);
        String causeMsg = cause == null || cause.getMessage() == null ? "" : cause.getMessage().toLowerCase(Locale.US);

        if (causeClass.contains("ssl") || causeClass.contains("certificat") || causeMsg.contains("trust anchor")
                || causeMsg.contains("certificate")) {
            return "The television does not trust this server's certificate. Android 5 has an old list of trusted certificates, "
                    + "and the provider's certificate is newer than that list. Ask the provider whether they have an https "
                    + "address that works on older televisions, or an http address they support.";
        }
        if (cause instanceof HttpDataSource.InvalidResponseCodeException) {
            int code = ((HttpDataSource.InvalidResponseCodeException) cause).responseCode;
            if (code == 403 || code == 401) {
                return "The provider refused this stream (HTTP " + code + "). That usually means the account is not allowed "
                        + "this channel, or it is already being watched on another device.";
            }
            if (code == 404) return "The provider says this channel address does not exist (HTTP 404).";
            return "The provider answered this channel with an error (HTTP " + code + ").";
        }
        switch (e.errorCode) {
            case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED:
                return "Could not connect to the server.";
            case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT:
                return "The server did not answer in time.";
            case PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND:
                return "The provider says this channel address does not exist.";
            case PlaybackException.ERROR_CODE_DECODER_INIT_FAILED:
            case PlaybackException.ERROR_CODE_DECODING_FAILED:
            case PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED:
            case PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED:
                return "This channel's video format is not supported by this television.";
            default:
                return "The player stopped: " + e.getErrorCodeName() + ".";
        }
    }

    private void fail(String reason) {
        overlay.setVisibility(View.VISIBLE);
        backHint.setVisibility(View.GONE);
        chStatus.setText(reason);
        if (isFinishing()) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.play_error)
                .setMessage(reason)
                .setPositiveButton(R.string.change_address, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        Intent i = new Intent(PlayerActivity.this, LoginActivity.class);
                        i.putExtra("edit", true);
                        startActivity(i);
                        finish();
                    }
                })
                .setNegativeButton(R.string.close, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        finish();
                    }
                })
                .show();
    }

    /** One entry of the series, so the player can list them and move to the next. */
    private static final class EpisodeRef {
        int id, num, season;
        String title, ext, seasonName;
    }

    private void loadEpisodeList() {
        episodeRefs.clear();
        String raw = getIntent().getStringExtra("episodeList");
        if (raw == null || raw.isEmpty()) return;
        try {
            org.json.JSONArray arr = new org.json.JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                EpisodeRef r = new EpisodeRef();
                r.id = o.optInt("id");
                r.title = o.optString("title");
                r.ext = o.optString("ext", "mp4");
                r.num = o.optInt("num");
                r.season = o.optInt("season");
                r.seasonName = o.optString("seasonName");
                episodeRefs.add(r);
            }
        } catch (Exception ignored) {
        }
        if ("episode".equals(getIntent().getStringExtra("kind"))) {
            EpisodeRef now = currentEpisode();
            if (now != null) {
                chTitle.setText("S" + now.season + " E" + now.num + "  \u00b7  " + now.title);
            }
        }
    }

    private EpisodeRef currentEpisode() {
        int id = getIntent().getIntExtra("id", 0);
        for (EpisodeRef r : episodeRefs) if (r.id == id) return r;
        return null;
    }

    private void playEpisode(EpisodeRef r) {
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("id", r.id);
        i.putExtra("name", r.title);
        i.putExtra("kind", "episode");
        i.putExtra("ext", r.ext);
        i.putExtra("seriesName", getIntent().getStringExtra("seriesName"));
        i.putExtra("episodeList", getIntent().getStringExtra("episodeList"));
        startActivity(i);
        finish();
    }

    private void playNextEpisode() {
        EpisodeRef now = currentEpisode();
        if (now == null) return;
        int at = episodeRefs.indexOf(now);
        if (at >= 0 && at + 1 < episodeRefs.size()) playEpisode(episodeRefs.get(at + 1));
    }

    /** The bar he opens with MENU: only what fits the thing he is watching. */
    private void buildControlBar() {
        LinearLayout bar = barButtons;
        bar.removeAllViews();
        pauseButton = addBarButton(bar, getString(R.string.pause), new Runnable() {
            public void run() {
                if (player == null) return;
                player.setPlayWhenReady(!player.getPlayWhenReady());
                pauseButton.setText(player.getPlayWhenReady() ? R.string.pause : R.string.play);
            }
        }, false);
        addBarButton(bar, getString(R.string.stop), new Runnable() {
            public void run() { stopPlayback(); }
        }, false);
        // Audio track and Subtitles have no button any more. The track choice itself
        // stays in the player: it still picks the remembered language for a title.
        String kind = getIntent().getStringExtra("kind");
        boolean film = "movie".equals(kind) || "episode".equals(kind) || "local".equals(kind);
        if (film) {
            addBarButton(bar, getString(R.string.download), new Runnable() {
                public void run() { downloadCurrent(); }
            });
        }
        if ("episode".equals(kind) && !episodeRefs.isEmpty()) {
            addBarButton(bar, getString(R.string.episodes), new Runnable() {
                public void run() { showEpisodes(); }
            });
            EpisodeRef now = currentEpisode();
            int at = now == null ? -1 : episodeRefs.indexOf(now);
            if (at >= 0 && at + 1 < episodeRefs.size()) {
                addBarButton(bar, getString(R.string.next_episode), new Runnable() {
                    public void run() { playNextEpisode(); }
                });
            }
        }
    }

    /** Stops where he is, keeps the position, and goes back to the details screen. */
    private void stopPlayback() {
        savePosition();
        if (player != null) player.stop();
        finish();
    }

    private TextView addBarButton(LinearLayout bar, String label, final Runnable action) {
        return addBarButton(bar, label, action, true);
    }

    private TextView addBarButton(LinearLayout bar, String label, final Runnable action, final boolean hide) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(13);
        b.setTextColor(0xFFECEFF3);
        b.setPadding(Tiles.dp(this, 20), Tiles.dp(this, 9), Tiles.dp(this, 20), Tiles.dp(this, 9));
        b.setFocusable(true);
        b.setClickable(true);
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (hide) hideBar();
                action.run();
            }
        });
        b.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean hasFocus) {
                v.setBackground(Tiles.rounded(v.getContext(),
                        hasFocus ? 0x1AFFFFFF : 0,
                        hasFocus ? 0xFFFFFFFF : 0,
                        hasFocus ? 3 : 0, 6));
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Tiles.dp(this, 8), 0, Tiles.dp(this, 8), 0);
        b.setLayoutParams(lp);
        bar.addView(b);
        return b;
    }

    private void toggleBar() {
        if (controlBar.getVisibility() == View.VISIBLE) {
            hideBar();
            return;
        }
        if (pauseButton != null && player != null) {
            pauseButton.setText(player.getPlayWhenReady() ? R.string.pause : R.string.play);
        }
        controlBar.setVisibility(View.VISIBLE);
        refreshSeek();
        if (!isLive()) seekRow.requestFocus();
        else if (barButtons.getChildCount() > 0) barButtons.getChildAt(0).requestFocus();
        ui.removeCallbacks(hideBarSoon);
        ui.postDelayed(hideBarSoon, 7000);
    }

    private final Runnable hideBarSoon = new Runnable() {
        public void run() {
            if (scrubbing) {
                ui.postDelayed(this, 3000);
                return;
            }
            hideBar();
        }
    };

    private void hideBar() {
        if (scrubbing) {
            scrubbing = false;
            ui.removeCallbacks(commitScrub);
            if (player != null && !isLive()) player.seekTo(scrubTarget);
        }
        controlBar.setVisibility(View.GONE);
        ui.removeCallbacks(hideBarSoon);
    }

    /** The seek row follows the picture on its own, once a second, only while it is on screen. */
    private void refreshSeek() {
        if (player == null) return;
        long dur = player.getDuration();
        if (dur == C.TIME_UNSET || dur < 0) dur = 0;
        if (!scrubbing) {
            long pos = player.getCurrentPosition();
            seekRow.setDuration(dur);
            seekRow.setPosition(pos);
            seekNow.setText(clock(pos));
        }
        seekDur.setText(dur > 0 ? clock(dur) : "");
    }

    private final Runnable commitScrub = new Runnable() {
        public void run() {
            scrubbing = false;
            if (player != null && !isLive()) player.seekTo(scrubTarget);
        }
    };

    private void downloadCurrent() {
        final String kind = getIntent().getStringExtra("kind");
        final String title = getIntent().getStringExtra("name");
        DownloadItem item = new DownloadItem();
        item.kind = kind;
        item.streamId = getIntent().getIntExtra("id", 0);
        item.name = title;
        item.ext = getIntent().getStringExtra("ext");
        item.created = System.currentTimeMillis();
        if (DownloadStore.get(this).enqueue(item)) {
            DownloadService.start(this, item.key());
            chStatus.setText(R.string.download_queued);
            overlay.setVisibility(View.VISIBLE);
        }
    }

    /** Every episode of the series, with the one playing marked. */
    private void showEpisodes() {
        episodeOverlay.setVisibility(View.VISIBLE);
        EpisodeRef now = currentEpisode();
        episodeOverlayNow.setText(now == null ? "" : getString(R.string.now_playing) + "  S" + now.season
                + " E" + now.num + "  \u00b7  " + now.title);
        episodeOverlayList.setAdapter(new BaseAdapter() {
            public int getCount() { return episodeRefs.size(); }

            public Object getItem(int position) { return episodeRefs.get(position); }

            public long getItemId(int position) { return position; }

            public View getView(int position, View convertView, ViewGroup parent) {
                LinearLayout row;
                TextView text;
                if (convertView instanceof LinearLayout) {
                    row = (LinearLayout) convertView;
                    text = (TextView) row.getChildAt(0);
                } else {
                    row = new LinearLayout(PlayerActivity.this);
                    row.setOrientation(LinearLayout.VERTICAL);
                    row.setPadding(Tiles.dp(PlayerActivity.this, 12), Tiles.dp(PlayerActivity.this, 9),
                            Tiles.dp(PlayerActivity.this, 12), Tiles.dp(PlayerActivity.this, 9));
                    text = new TextView(PlayerActivity.this);
                    text.setTextSize(14);
                    row.addView(text);
                }
                EpisodeRef r = episodeRefs.get(position);
                EpisodeRef current = currentEpisode();
                boolean here = current != null && current.id == r.id;
                String label = "S" + r.season + " E" + r.num + "   " + r.title;
                text.setText(here ? "\u00bb  " + label : label);
                text.setTextColor(here ? 0xFFF2A33C : 0xFFECEFF3);
                row.setBackgroundColor(here ? 0x33F2A33C : 0x00000000);
                return row;
            }
        });
        episodeOverlayList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                episodeOverlay.setVisibility(View.GONE);
                playEpisode(episodeRefs.get(position));
            }
        });
        episodeOverlayList.requestFocus();
        episodeOverlayList.setSelection(currentIndex());
    }

    private int currentIndex() {
        EpisodeRef now = currentEpisode();
        int at = now == null ? 0 : episodeRefs.indexOf(now);
        return at < 0 ? 0 : at;
    }

    /** Right seeks forward, left back; a tap moves five seconds, holding adds up. */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (episodeOverlay != null && episodeOverlay.getVisibility() == View.VISIBLE) {
            if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_MENU) {
                episodeOverlay.setVisibility(View.GONE);
                return true;
            }
            return super.onKeyDown(keyCode, event);
        }
        if (player != null && !isLive()
                && (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_DPAD_LEFT)) {
            long now = SystemClock.elapsedRealtime();
            if (event.getRepeatCount() == 0 || now - lastSeekAt > 250) {
                lastSeekAt = now;
                boolean forward = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT;
                long pos = player.getCurrentPosition();
                long dur = player.getDuration();
                long target = forward ? pos + 5000 : pos - 5000;
                if (target < 0) target = 0;
                if (dur > 0 && target > dur) target = dur;
                player.seekTo(target);
                showSeekHint((forward ? "+5s   " : "-5s   ") + clock(target)
                        + (dur > 0 ? " / " + clock(dur) : ""));
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            toggleBar();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private String clock(long ms) {
        long total = Math.max(0, ms) / 1000;
        long h = total / 3600, m = (total % 3600) / 60, sec = total % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
                : String.format(Locale.US, "%d:%02d", m, sec);
    }

    private void showSeekHint(String text) {
        seekHint.setText(text);
        seekHint.setVisibility(View.VISIBLE);
        overlay.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideSeekHint);
        ui.postDelayed(hideSeekHint, 1400);
    }

    private final Runnable hideSeekHint = new Runnable() {
        public void run() {
            seekHint.setVisibility(View.GONE);
            if (player != null && player.getPlaybackState() == Player.STATE_READY) overlay.setVisibility(View.GONE);
        }
    };

    private void releasePlayer() {
        ui.removeCallbacks(stallWatch);
        ui.removeCallbacks(delayTick);
        ui.removeCallbacks(savePos);
        savePosition();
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
