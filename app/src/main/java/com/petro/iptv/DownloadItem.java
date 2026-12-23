package com.petro.iptv;

import android.content.Context;

import org.json.JSONObject;

/** One saved film or episode: where it is, how far it got, and why it stopped. */
class DownloadItem {
    static final int QUEUED = 0;
    static final int RUNNING = 1;
    static final int DONE = 2;
    static final int FAILED = 3;
    static final int CANCELLED = 4;

    String kind;        // "movie" or "episode"
    int streamId;
    String name;
    String ext;
    String poster;
    long total;
    long done;
    int state = QUEUED;
    String reason;
    String path;
    long created;

    String key() {
        return kind + "-" + streamId;
    }

    JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("kind", kind);
            o.put("id", streamId);
            o.put("name", name);
            o.put("ext", ext);
            o.put("poster", poster == null ? "" : poster);
            o.put("total", total);
            o.put("done", done);
            o.put("state", state);
            o.put("reason", reason == null ? "" : reason);
            o.put("path", path == null ? "" : path);
            o.put("created", created);
        } catch (Exception ignored) {
        }
        return o;
    }

    static DownloadItem from(JSONObject o) {
        DownloadItem d = new DownloadItem();
        d.kind = o.optString("kind", "movie");
        d.streamId = o.optInt("id", 0);
        d.name = o.optString("name", "");
        d.ext = o.optString("ext", "mp4");
        d.poster = o.optString("poster", "");
        d.total = o.optLong("total", 0);
        d.done = o.optLong("done", 0);
        d.state = o.optInt("state", QUEUED);
        d.reason = o.optString("reason", "");
        d.path = o.optString("path", "");
        d.created = o.optLong("created", 0);
        return d;
    }

    static String size(long bytes) {
        if (bytes <= 0) return "unknown size";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(java.util.Locale.US, "%.0f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(java.util.Locale.US, "%.0f MB", mb);
        return String.format(java.util.Locale.US, "%.1f GB", mb / 1024.0);
    }

    String statusText(Context c) {
        switch (state) {
            case RUNNING:
                if (total > 0) {
                    int pct = (int) (done * 100 / total);
                    return pct + "%  \u00b7  " + size(done) + " of " + size(total);
                }
                return size(done) + " saved so far";
            case DONE:
                return "Saved  \u00b7  " + size(done);
            case FAILED:
                return reason == null || reason.isEmpty() ? "Failed" : reason;
            case CANCELLED:
                return "Cancelled";
            default:
                return "Waiting to start";
        }
    }

    int percent() {
        if (total <= 0) return state == DONE ? 1000 : 0;
        return (int) Math.min(1000, done * 1000 / total);
    }
}
