package com.petro.iptv;

/** One favourited thing, kept on the device: enough to draw it and open it with no request. */
final class FavItem {

    final int id;
    final String name;
    final String poster;
    final String kind;

    FavItem(int id, String name, String poster, String kind) {
        this.id = id;
        this.name = name == null ? "" : name;
        this.poster = poster == null ? "" : poster;
        this.kind = kind;
    }
}
