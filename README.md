# Tuner

Live TV, films and tonight's match, in one calm app made for the remote. 📺

Tuner is an IPTV player for Android TV and Google TV. Give it the playlist from your own provider (Xtream Codes or M3U) and you get your channels, a guide, movies, series, and a football screen that knows which channel shows the match. It comes with no channels of its own.

<p align="center">
  <img src="docs/screenshots/home.jpg" width="49%" alt="Home: the channel watched last, your team's next match, and what to carry on watching">
  <img src="docs/screenshots/football.jpg" width="49%" alt="Football: the match to watch first, with its channel, then a row of matches for each day">
</p>
<p align="center">
  <img src="docs/screenshots/guide.jpg" width="49%" alt="The guide, folder by folder">
  <img src="docs/screenshots/movies.jpg" width="49%" alt="Movies: a wall of posters that takes its colours from the one in focus">
</p>

## What it does

**TV that stays out of your way**
- Your provider's folders, plus your own: hold OK on a channel, film or series to save it to one. Settings › Folders renames, reorders, takes off Home or deletes your folders, and hides the provider's folders of channels, films or series you never watch.
- A guide per folder, and the five channels you watched last one click away.
- *Tonight* takes the guide to this evening's programmes, and Search finds a programme by its title and says when it is on.
- When a stream drops, Tuner reconnects by itself and keeps trying.
- The screen takes the rhythm of the video (50 Hz for French TV, 24 Hz for films) when your TV offers it, so camera pans don't judder.
- Voices out of step with lips? The last button of the playback bar moves the sound, and shows what is playing and how.
- The same button reshapes a picture that comes too thin, too wide or with black bars, and has a night sound that lifts voices and holds loud passages down.
- Close to live (Settings › Playback): live TV catches up with what the provider is sending, to within a few seconds, so the neighbours don't cheer first.
- Catch-up, on the channels your provider keeps: ↺ on the playback bar starts the programme on now from its beginning, ◀◀ ▶▶ move a minute through it, a pause of more than a minute picks up where it stopped, and a match that has begun has *From kick-off* in its menu. Tuner works out by itself how your provider wants to be asked (Settings › Playlist says what it found), and when a channel's archive turns out empty it plays the same channel in another quality.
- Leave the picture for Football, films, series, search or settings and the channel goes on in a small window in a corner. OK on it at the end of the top bar (or ▶‖) brings it back full screen. Settings › Playback sizes it (large is an eighth of the screen) or turns it off.

**Movies and series**
- Browse by poster, pick up where you stopped.
- Sort a folder by date added, rating, year or title, keep one language version (VF, VOSTFR, MULTI…), and see a film once even when your provider lists it in 4K and in Full HD: its page lets you pick the version.
- Sound in your language, subtitles only when you need them.

**Football**
- Yesterday's, today's and tomorrow's matches of the five big leagues, their cups (Coupe de France, Copa del Rey, FA Cup, Carabao Cup, DFB-Pokal, Coppa Italia), the Champions League and the Europa League, each with the channel showing it.
- National teams too: the Nations League, the Euro, the World Cup, the Africa Cup of Nations, their qualifiers, and your teams' friendlies, with the qualifying groups' tables.
- Shown as cards (a featured match, then a row a day, with a filter for the matches being played) or as a list: your choice in Settings › Football.
- Follow your clubs, from a match or from a league table: their matches come first, the next one waits on Home, and a card reminds you five minutes before kick-off.
- While you watch, the score, the minute and the stats sit in the playback bar. One more click opens the timeline, the line-ups and the players' ratings. A match shown again the next day is recognised too, its score kept out of sight.
- The other matches' scores over the picture, one press away.
- League tables and top scorers, and a page for each team you follow, club or country: its place in the table or its group, its next matches, its last results.

**Easy on the eyes**
Frosted-glass panels, and a background that takes its colours from what you are looking at: a film's poster, the two clubs of a match. Settings › Appearance has other backgrounds and turns the effects off.

**On a phone too**
Same app, in landscape: tap, drag the lists, slide the guide through time.

**In English or in French**
Tuner follows your TV's language. Settings › Appearance › Language holds it to one.

**It updates itself**
When a new version is out, Tuner tells you and Settings › About installs it. No computer needed.

## Getting started

1. Install the APK from the [latest release](https://github.com/fvhde/tuner/releases/latest).
2. Open Tuner and enter your playlist: server, username and password for Xtream Codes, or an M3U link. It is stored encrypted on the device and only ever sent to your provider.
3. If your provider has no programmes for some channels, give Tuner the address of a public XMLTV guide in Settings › Playlist › Second guide. It fills those channels in by name.
4. For football, add two free keys in Settings › Football: one from [API-Football](https://www.api-football.com) for fixtures and match data, one from [football-data.org](https://www.football-data.org) for scores and tables. Tuner is careful with the free allowance of the first (100 calls a day).

## Using the remote

| Button | What it does |
|---|---|
| **Arrows, OK, Back** | Move, choose, go back |
| **Hold OK** | Save a channel, movie or series to one of your folders |
| **Digits** | Jump to a channel number |
| **Back**, or **▲** at the top of a list | Bring the menu down, in Channels, Movies, Series and the Guide. Back again leaves the screen |
| **◀** in the Guide | The folders, with *Tonight* above them: ◀ again, then OK. Back returns to now |
| **▲ ▼** while watching | Show or hide the playback bar |
| **CH+ CH−** | Next or previous channel |
| **◀** on live TV | The channels you watched last |
| **▶** on live TV | The match panel, when a match is on |
| **▼** on live TV | The other matches' scores, while some are being played |
| **◀ ▶** in a movie | Skip back or forward. Hold to go faster |
| **▶‖** on live TV | Pause. After more than a minute, on a channel your provider keeps, it plays on from where it stopped |

## Thanks

Match data comes from [API-Football](https://www.api-football.com) and [football-data.org](https://www.football-data.org); national teams' groups and pages from ESPN's public scores feed. The typeface is [Manrope](https://manropefont.com), and the extra sound and picture formats come from the [NextLib](https://github.com/anilbeesetti/nextlib) build of FFmpeg for Media3.
