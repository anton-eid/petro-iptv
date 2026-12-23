# Petro IPTV

A small Android TV player for an Xtream Codes subscription. It asks for the
server address, the username and the password once, keeps them on the device,
and then opens straight onto the live channel list.

## What it does

- Login screen: server URL, username, password. Checked against the provider's
  `player_api.php` before anything is saved.
- Credentials are stored only in the app's private preferences on the device.
  They are never written into the source, the build or anywhere else.
- Live channels grouped by the provider's own categories, loaded one category
  at a time so a large provider never fills the device's memory.
- Remote control: arrows to move, OK to watch, hold OK to add or remove a
  favourite, MENU for the account (and sign out).
- Playback with Media3/ExoPlayer: tries the HLS address, then the raw TS one,
  both over exactly the scheme in the saved address. The connection is never
  downgraded: a stream address carries the account's username and password, so
  retrying it over plain http would put them in clear text. If the television
  does not trust the provider's certificate, the app says so in plain words and
  offers to change the address instead.
- Small buffers and a decoder fallback, built for a low-memory television.

## Requirements

- Android 5.0 (API 21) or newer, Android TV or a TV box.
- The APK is signed with the standard Android debug key and includes a v1 (JAR)
  signature, which Android 5 requires.

## Build

```
gradle assembleDebug
```

The APK lands in `app/build/outputs/apk/debug/app-debug.apk`. CI builds it with
the workflow in `.github/workflows/build.yml` and attaches it to a release.

## Not in this version

- EPG (programme guide), recording, catch-up.
- Channel logos and search.
- No ads, no accounts, no analytics.
