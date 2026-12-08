# Tuner

Live TV, films and tonight's match, in one calm app made for the remote. 📺

Tuner is an IPTV player for Android TV and Google TV. Give it the playlist from your own provider (Xtream Codes or M3U) and you get your channels, a guide, movies, series, and a football screen that knows which channel shows the match. It comes with no channels of its own.

<p align="center">
  <img src="docs/screenshots/home.jpg" width="49%" alt="Home: the channel watched last, and the film to carry on with">
  <img src="docs/screenshots/football.jpg" width="49%" alt="Football: tonight's matches, and the channels showing the one in focus">
</p>
<p align="center">
  <img src="docs/screenshots/guide.jpg" width="49%" alt="The guide, folder by folder">
  <img src="docs/screenshots/movies.jpg" width="49%" alt="Movies: a wall of posters that takes its colours from the one in focus">
</p>

## What it does

**TV that stays out of your way**
- Your provider's folders, plus your own: hold OK on a channel to save it to one.
- A guide per folder, and the five channels you watched last one click away.
- When a stream drops, Tuner reconnects by itself and keeps trying.

**Movies and series**
- Browse by poster, pick up where you stopped.
- Sound in your language, subtitles only when you need them.

**Football**
- Yesterday's, today's and tomorrow's matches of the five big leagues, the Champions League and the Europa League, each with the channel showing it.
- Follow your clubs: their matches come first, and a card reminds you five minutes before kick-off.
- While you watch, the score, the minute and the stats sit in the playback bar. One more click opens the timeline, the line-ups and the players' ratings.
- League tables and top scorers.

**Easy on the eyes**
Frosted-glass panels, and a background that takes its colours from what you are looking at: a film's poster, the two clubs of a match. Settings › Appearance has other backgrounds and turns the effects off.

**On a phone too**
Same app, in landscape: tap, drag the lists, slide the guide through time.

**It updates itself**
When a new version is out, Tuner tells you and Settings › About installs it. No computer needed.

## Getting started

1. Install the APK from the [latest release](https://github.com/fvhde/tuner/releases/latest).
2. Open Tuner and enter your playlist: server, username and password for Xtream Codes, or an M3U link. It is stored encrypted on the device and only ever sent to your provider.
3. For football, add two free keys in Settings › Football: one from [API-Football](https://www.api-football.com) for fixtures and match data, one from [football-data.org](https://www.football-data.org) for scores and tables. Tuner is careful with the free allowance of the first (100 calls a day).

Typing with a remote is no fun. From a computer, adb can hand everything over:

```sh
adb shell "am start -n com.perso.tuner/.MainActivity --es server 'http://HOST:PORT' --es user 'NAME' --es pass 'SECRET'"
adb shell "am start -n com.perso.tuner/.MainActivity --es football_key 'KEY' --es football_data_key 'KEY'"
```

## Using the remote

| Button | What it does |
|---|---|
| **Arrows, OK, Back** | Move, choose, go back |
| **Hold OK** | Save a channel, movie or series to one of your folders |
| **Digits** | Jump to a channel number |
| **▲ ▼** while watching | Show or hide the playback bar |
| **CH+ CH−** | Next or previous channel |
| **◀** on live TV | The channels you watched last |
| **▶** on live TV | The match panel, when a match is on |
| **◀ ▶** in a movie | Skip back or forward. Hold to go faster |

## Building it

```sh
./gradlew assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

It needs Java 17 and the Android SDK. Put the release build on a TV, never the debug one: it is several times faster.

How the app is built inside is in [docs/NOTES.md](docs/NOTES.md), and publishing a version in [RELEASING.md](RELEASING.md).

## Thanks

Match data comes from [API-Football](https://www.api-football.com) and [football-data.org](https://www.football-data.org). The typeface is [Manrope](https://manropefont.com), and the extra sound formats come from the [Jellyfin](https://jellyfin.org) build of FFmpeg for Media3.
