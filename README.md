# Tuner

An IPTV player for Android TV / Google TV, driven by the remote. It plays live channels, a TV guide,
movies and series from your own Xtream Codes or M3U playlist. It ships with no content.

Built from the design handoff in `design_handoff_tuner_tv` (the HTML prototype is the reference for
layout and for how focus moves).

## Build and install

    export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
    ./gradlew assembleRelease
    adb connect <tv-ip>:5555
    adb -s <tv-ip>:5555 install -r app/build/outputs/apk/release/app-release.apk
    adb -s <tv-ip>:5555 shell cmd package compile -m speed -f com.perso.tuner

Always put the **release** build on the TV. The debug build runs the interface several times slower
(frames of ~150 ms instead of ~17 on a mid-range TV) and takes 4 s to start instead of under one.
The last line compiles the app ahead of time straight away; without it Android only does so later,
on its own schedule, and the first sessions are slower. The release build is signed with the debug
key, so it installs over a debug build and needs no keystore.

`./gradlew testDebugUnitTest` runs the parser tests.

## Adding a playlist

On the TV: Settings › Playlist › Replace playlist (or the first-run screen). With the Google TV app on
a phone, its remote gives you the phone keyboard while a field is being edited.

Or hand it over from a computer, which skips the typing:

    adb shell "am start -n com.perso.tuner/.MainActivity --es server 'http://HOST:PORT' --es user 'NAME' --es pass 'SECRET'"
    adb shell "am start -n com.perso.tuner/.MainActivity --es m3u 'http://HOST/list.m3u' --es epg 'http://HOST/guide.xml'"

The login is kept in encrypted preferences on the TV and is only ever sent to the provider.

## Remote

| Key | What it does |
|---|---|
| Arrows / OK / Back | Move, select, go back (Back closes an overlay first) |
| Hold OK | Save the channel, movie or series to one of your folders |
| Digits | Jump to a channel number (after 1.5 s) |
| ▲ / ▼ while watching | Show / put away the playback bar |
| CH± while watching TV | Next / previous channel of the current folder (also the ⏮ ⏭ buttons of the bar; otherwise channels are changed from the *Channels* and *Recent* lists) |
| ◀ on live TV, bar hidden | The five channels watched last (*Recent*), most recent first: ◀ then OK goes back to the previous one. Also the *Recent* button of the bar, and the first page of the channel switcher |
| ▶ on live TV, bar hidden | The match panel, while a followed match is being played |
| ◀ ▶ while watching a movie | Skip back / forward (hold to go faster); ▲ on the OSD puts the focus on the progress bar |

## How it is put together

- `data/` — Room database, Xtream client, M3U and XMLTV parsers, the per-folder guide loader (`Epg`).
  The guide is kept in the database with the time each channel was fetched, so reopening a folder
  (or the app) shows it at once and the provider is only asked again when it is old or running out.
- `player/TunerPlayer` — Media3 ExoPlayer set up for MPEG-TS/HLS, with the "no video for 10 s" watchdog.
- `ui/AppState` and `ui/Vod` — all navigation and focus as a key-driven state machine, mirroring the
  prototype. The composables only draw that state; nothing relies on Compose focus, which keeps
  10k-row lists cheap (only the visible rows are composed) and focus memory trivial.
- Sizes in the UI code are the mock's 1280×720 units: `MainActivity` scales the density to the screen.
- `ui/Glass` — the frosted panels. Android can't blur what is behind a view when that is a video
  surface, so a 160×90 copy of the picture (or of a movie page's still) is blurred on the CPU and
  each panel paints its slice of it, stretched, under a tint. Grabbing a video frame freezes drawing
  for ~200 ms on a mid-range TV, so it only happens every 3 s while the remote is still; to hide
  that the copy is old, the glass lets ~14 % of the live picture through and cross-fades slowly.
  Settings › Appearance › Panel style switches back to solid panels.
- The background painted where no picture plays is chosen in Settings › Appearance: six styles
  (Glow, Aurora, Gradient, Horizon, Plain, Black) and a colour, Automatic or one of seven for every
  screen. They are drawn once at thumbnail size and cached (`artBitmap` in `ui/Theme`).
- `ui/Palette` — colour from content. Automatic takes the background's colours from what is in
  focus: the two crests of a match, a poster's two main colours, the logo of the channel last
  watched (each screen's own colour when there is nothing to take). A picture is read once at 48
  pixels from the image cache and its dominant hues kept (`dominantHues`: vivid pixels weigh more,
  greys give nothing). The colours follow once the focus has rested 220 ms and fade in over half
  a second (`ArtLayer`: two stretched thumbnails during the fade, one otherwise).
- The accent (`LocalAccent`) is a vivid colour of the background's hue. The focused item keeps its
  white fill and gains a halo in the accent (`Modifier.glow`: six flat rounded rectangles, no
  blur, drawn only for the item in focus); list cursors carry a small accent mark; chosen tabs,
  progress bars and poster progress take it too. It is passed as a `State` and read while drawing,
  so that its fades repaint without recomposing. In a match panel the bars of the figures are
  drawn in the two clubs' colours.
- The top menu (`TopNav` in `ui/Components`): the places to watch something sit in the bar; Search
  and Settings are two round glass buttons on the right, beside the clock. ◀ ▶ run through all of
  them in order, bar first.
- Touch (Tuner on a phone or a tablet, where it runs letterboxed in landscape). The interface stays
  the remote's: a tap puts the focus on what is touched, and a tap on what already has the focus is
  OK, so a list works as with the remote (one tap shows what a line is about, a second opens it).
  Buttons, tabs, the top menu, the keys of Search, the lines of Settings and of a match's menu are
  pressed at once. A finger dragged over a list moves the focus one row for each row's height
  (`SlidingList`'s `onTap` / `onDrag`); a tap on the picture brings the playback bar up or puts it
  away; a tap beside a dialog or the match panel closes it; the system's Back gesture is Back.
  `Modifier.tap` is a bare pointer handler, not `clickable`, so nothing joins Compose's own focus
  system and a TV pays nothing for it. A finger on a movie's progress bar moves through the film
  (it jumps when the finger lifts), and one sliding sideways over the guide moves through time.
- The stage is the mock's 1280×720 on a TV. On a screen of another shape it is wider or taller,
  never smaller: the screens stretch into it (the guide's grid and the poster grid take the extra
  width, six posters across on a phone), the background and the picture run under a phone's camera
  notch and everything else keeps clear of it.
- Motion (Settings › Appearance › Motion, on by default): the background drifts slowly inside its
  own margin and the LIVE badges breathe. Both follow one clock that steps a dozen times a second
  (`LocalMotion`), read while drawing: slow motion doesn't need more, and it costs a fraction of
  animating every frame. Not yet measured on the TV; Off stops it.
- Glass panels (`Modifier.panel`) have a rim that is brighter at the top, the light they catch
  along their top edge and a thin shadow drawn as rings outside them. Solid panels have none of it.
- Home with nothing playing shows a picture where the live one would be: the followed clubs' match
  of the next day and a half (large crests, no score), else the poster of what was watched last,
  melting into the background.
- `ui/Motion` — focus fades, and `SlidingList`: the long lists glide under a fixed white cursor.

## Playback that doesn't give up

`player/TunerPlayer` treats every way a stream can fail the same way: reconnect, sooner at first and
then every few seconds, for as long as it takes.

- **What counts as a failure:** an error, the provider closing a live stream, buffering that lasts
  (12 s live, 25 s on demand), a picture that has stopped moving for 8 s while the player says it is
  playing, a connection accepted with nothing sent for 10 s, and a movie that "ends" with more than
  45 s left (it was cut, not finished: it carries on from where it was).
- **What the viewer sees:** "Reconnecting…" over the last picture while it is brief; the error card with
  the reason once it has lasted 20 s (or at once for a channel that never started). The attempts go on
  behind the card, which lifts by itself.
- **The other format:** for Xtream, the same channel as HLS is tried when MPEG-TS fails (and the other
  way round), immediately when the provider refuses the address.
- **Buffering:** playback starts with 1.5 s in hand, but after a stall it waits for 5 s, so the next
  hiccups are absorbed.
- **Formats:** the TV's own decoders first; an FFmpeg audio decoder (the Jellyfin project's build of
  the Media3 extension, GPL-3.0) covers the sound formats TVs lack, such as DTS and TrueHD. A sound
  track that can't be played makes the player switch to another one rather than stop.
- **Sound and subtitles:** the sound track in your language is chosen (Settings › Playback › Sound
  language). Subtitles come on by themselves only when the sound is in another language, plus the
  "forced" track that translates the odd foreign line; "Always" and "Off" are in Settings.

`tools/fake_provider.py` serves streams that fail on purpose (`/faulty/…`), and
`adb shell am start -n com.perso.tuner/.MainActivity --es test_url URL` plays one on the TV without
touching the playlist.

## Football

The Football screen lists yesterday's, today's and tomorrow's matches of the top five European leagues,
the Champions League and the Europa League, and says which of your channels shows each one. From a
match a panel gives the timeline, statistics including expected goals, and line-ups.

Getting to a match's figures while watching it:

- The playback bar itself carries a line with the score, the clock, possession, shots, shots on
  target, expected goals and corners, and opens with the focus on *Match*: OK, OK is the full panel.
- ▶ pressed on the bare picture (bar hidden) opens the panel directly.
- *Match* is offered whenever a followed match is being played, even on a channel Tuner didn't
  recognise as showing it. The panel then opens with the focus on the match itself: ◀ ▶ go through the
  other matches (▲ from the top of any tab gets there too), and the one chosen is followed from that
  channel until you leave it.
- In the Football screen, OK on a match goes to its first channel. ▶ steps into the match's own menu
  on the right: every channel showing it (▲ ▼ to pick the second, third… version, OK to watch), then
  *Line-ups, events and stats*, which opens the same panel (▶ again, or holding OK, opens it directly).

- **Fixtures and match data** come from API-Football with your own free key (Settings › Football, or
  `adb shell am start -n com.perso.tuner/.MainActivity --es football_key KEY`). The free plan allows
  100 calls a day; see *Spending the 100 calls* below for how few of them Tuner uses.
- **Which channel** comes from two places. First footao.tv's listing, which names the French
  broadcaster ("Ligue 1+", "beIN SPORTS 3"); the channel with that name in your playlist is offered
  first, even when your guide says nothing. Then the provider's own guide (one ~37 MB file, read every
  six hours): any channel with a programme spanning the match and naming both clubs.
- **Data delay** (Settings › Football, 60 s by default): next to a stream, match data is held back so
  it can't run ahead of the picture. A reading is shown at once when it gives nothing away (no goal,
  missed penalty or video review in the last minutes, and a score its events fully explain); otherwise
  the previous reading stays until the new one is that old. The Football screen shows scores as they are.
- **Match panel tabs:** Summary (timeline), Stats, Line-ups, Players (the service's ratings, which arrive
  with the match details at no extra call) and Form (season record, last results, comparison, last
  meetings: one call per match, kept on disk; this is the tab a match opens on before kick-off).
- **Goal alerts** (Settings › Football, off by default): when another followed match scores, a banner
  says so after the data delay. They ride on the shared call below, every ten minutes.

### Spending the 100 calls

The rule is that nothing is asked unless somebody is looking, and nothing is asked twice.

- **A day's fixtures** are one call, kept in memory and on disk. They are asked for again only when
  kick-off times may have moved (the list is over 12 hours old and has matches to come) or when a
  result is missing and the Football screen is open. Scores in play are never a reason.
- **Scores and results come first from football-data.org** when its key is set: it has no daily limit
  (ten requests a minute), and one request covers three days of the five leagues and the Champions
  League. The Football screen asks it at most once a minute while a match is in play or a result is
  missing. It gives the state of a match and its score, nothing else (no minute, events, line-ups or
  statistics, and no Europa League), and it may run behind, so it only ever moves a match forward:
  it starts it, adds goals, ends it, and says when a match to come has been moved. Results learnt
  this way are stored, so they are never asked of API-Football, and for the matches it follows a
  day's list is asked of API-Football once only (that is where the match numbers its statistics go
  by come from): about one call a day.
- **Scores in play, from API-Football,** are only asked for when a match in play isn't followed by
  football-data.org (the Europa League) or when that service doesn't answer. They come from one shared call (`fixtures?live=all`) that returns the score, clock and
  events of every match in the world at once: the Football screen asks for it at most every five
  minutes, and only while the remote has been used in the last ten. A match that drops out of it has
  ended; the day's list confirms the result ten minutes later, once for all that ended together.
- **Favourite teams.** In the Football screen, ▶ on a match steps into its menu and ▲ from the first
  line reaches its two clubs: OK follows one, or stops following it (Settings › Football lists them
  and can remove them too). A followed club's matches open each day's list with a star, and its
  match being played, or else its next one, is a third button on Home: OK goes to the channel when
  the match is on or within 15 minutes, to its line in Football otherwise. A club is known by
  API-Football's number, and by its name at football-data.org once both have listed one of its
  matches, so it is recognised on the days only the second service can be asked.
- **Reminders.** The last line of a match's menu, until kick-off, is "Remind me at kick-off" (the
  menu goes round, so ▶ ▲ ▲ lands on it without passing every channel); a
  followed club's matches are reminded of without asking (Settings › Football › Match reminders
  turns that off). Five minutes before kick-off a card slides in over whatever is on screen: OK goes
  to the channel showing the match (a movie is left the usual way, its place kept), Back dismisses
  it, any other key carries on underneath, and it leaves by itself after 25 seconds. Opening Tuner
  while the match is being played shows it too. It only works while Tuner is open: there is no
  background service. Kick-off times are already stored, so a reminder costs no call; following a
  club means the day's lists are also fetched when the Football screen isn't opened (the same two
  to four calls a day it would have cost).
  `adb shell am start -n com.perso.tuner/.MainActivity --ez test_reminder true` shows the card at once.
- **The minute of a match in play** is read once per half and then runs on the TV's own clock (a
  half is played without the clock stopping): "63'", then "90+'" in added time. Any reading
  API-Football gives (the shared call, a match's own call) serves as that one reading; when the
  Football screen shows a half with none, it makes the shared call once to get it. So the minute
  costs about two calls a match, whoever provides the score.
- **A match's statistics, line-ups and ratings** are one call per match (the free plan refuses asking
  for several at once). With its panel open: every two minutes in play (every five at half-time, ten
  on the Line-ups and Form tabs, which don't move); before kick-off only in the last hour and only
  until the line-ups are out; after the final whistle once, then kept on disk. A match merely being
  watched is read every ten minutes so that the bar and the panel have figures at once. Passing over
  matches with ◀ ▶ costs nothing: data is asked for once you stop on one.
- **Form** (the pre-match tab) is one call per match, ever.
- As the allowance runs down the intervals double (50 calls left), then the looks nobody asked for
  stop (30 left), then only the first look at a match you open remains (15 left). Every call goes
  through one counter, kept across restarts, reset with the service's day (midnight UTC), stopped at
  95 and corrected by the service's own figure whenever that shows more use.

- **When the day's calls are used up** nothing breaks and nothing complains: the matches, their state
  and their score keep coming from football-data.org (a day API-Football gave no list for is shown
  from it alone, without the Europa League), and a match's panel says once that line-ups, events and
  statistics are back at the hour the allowance resets. How many calls are left is shown in
  Settings › Football only, with what the day's calls were spent on.

A match watched from start to finish costs about a dozen calls, plus one for every two minutes its
panel stays open; it used to cost about thirty before the first look at the panel.
- **League tables and top scorers** (the *Tables* and *Top scorers* tabs of the Football screen) come
  from football-data.org with a second free key (Settings › Football, or `--es football_data_key KEY`):
  API-Football's free plan refuses the current season. It covers the five leagues and the Champions
  League, not the Europa League. It has no daily limit: a table is kept 15 minutes, the scorers an hour.

`data/Football.kt` holds all of it; `FootballTest` runs against answers recorded from the real services.

## Tools

- `tools/gen_icons.py` regenerates `ui/Icons.kt` from Material Symbols Rounded.
- `tools/fake_provider.py` is a stand-in Xtream/M3U provider (10k synthetic channels and a guide) for
  testing imports and long lists without a real account.

## Not built yet

Catch-up ("From start"), trailers, Stalker portals,
phone/QR setup, parental PIN, hiding movie and series folders, movies and series from M3U playlists.
