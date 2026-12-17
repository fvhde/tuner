# How Tuner works inside

Notes for whoever changes the code: why things are built the way they are, and what they cost.
The [README](../README.md) says what the app does.

## Putting a build on the TV

    ./gradlew assembleRelease
    adb connect <tv-ip>:5555
    adb -s <tv-ip>:5555 install -r app/build/outputs/apk/release/app-release.apk
    adb -s <tv-ip>:5555 shell cmd package compile -m speed -f com.perso.tuner

Always the **release** build: the debug one runs the interface several times slower (frames of
~150 ms instead of ~17 on a mid-range TV) and takes 4 s to start instead of under one. The last line
compiles the app ahead of time straight away; without it Android only does so later, on its own
schedule, and the first sessions are slower. `./gradlew testDebugUnitTest` runs the tests.

## How it is put together

- `data/` — Room database, Xtream client, M3U and XMLTV parsers, the per-folder guide loader (`Epg`).
  The guide is kept in the database with the time each channel was fetched, so reopening a folder
  (or the app) shows it at once and the provider is only asked again when it is old or running out.
  A channel the provider has no programmes for is then looked up in the second guide, when the user
  gave one (Settings › Playlist, `Prefs.extraGuide`, or `--es guide URL` at launch): a public XMLTV
  file, downloaded once a day, whose channels are matched by name (`guideName` strips the country
  prefix, the quality and the accents: "FR: TF1 4K HDR" is the guide's "TF1"). The file's channel list
  is read first, so a channel it doesn't know never costs a read of the whole file (70 MB for the
  largest French one). What it gives is stored like the provider's own, and an empty answer from the
  provider no longer wipes it. Tuner ships no address: the user picks the guide.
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
  Kept light for weak TV sticks without changing the look: the slow cross-fade, which never stops,
  moves in small steps on the ticks of the background's own clock (a dozen a second; ten of its own
  with Motion off) instead of at every frame. Idle on Home over live TV a phone went from 120 frames
  a second to 13. A panel just opened gets its first frame after 0.4 s; the next ones wait until the
  remote has been still 1.5 s (3 s where a grab takes over 80 ms), so none lands between two presses.
- What a key costs on a TV (traced on the TCL with `atrace`, the same 16 keys on Home, Films and
  Football). The graphics chip is what keeps frames waiting: Android paints the whole frame again at
  each one, so what counts is how much is painted, hidden or not. Every poster painted its two-gradient
  stand-in under the picture that covers it (nearly two screens' worth a frame in Films): `Cover` now
  stops painting it once the picture has loaded, for posters, backdrops, episode stills and Home's
  cards. Home's two washes are painted only where they aren't clear, and a glass panel lays its tint
  and its wash as one colour (`Glass.draw`). On the main thread: a lambda that holds a whole screen
  state is new at every key, so nothing built with it is skipped (the posters' taps read the state
  when the tap lands); `Modifier.tap` is a modifier node, equal from one build to the next (a
  `composed` one never is, which kept every card from being skipped); `AppState.now`, which every
  time and "live" badge reads, moves at most every 5 s for a key (`freshNow`; it ticks every 15 s,
  and nothing shows less than a minute); the football hub's day lists are kept between redraws
  (`hubLines`, `hubCardRows`). And while keys come in, what moves by itself holds still for a second
  (`AppState.keysBusy`: the background's drift, the LIVE badges and the glass's slow fade, which now
  ends by the clock's time so that a pause can't end it with a jump). With the small window on, the
  slowest frames after a key (99th percentile) went from 150 ms to 101 in Films and Football and
  from 150 to 129 on Home, and the main thread's work in Football halved.
  On that TV's graphics chip each thing drawn costs about the same, some 50 µs, however small it
  is: what counts is how many there are. Home's thirteen glass panes came to some 240 a frame (each
  pane its tint, its light, two rings, a rim, a shadow, and what it holds). Drawing the rings once
  into a nine-patch didn't help (as many patches as rings). What did: everything on a pane but the
  glass itself (its light, rim and contents) is an offscreen layer (`surface` in `ui/Theme.kt`), drawn
  again only when something on it changes; the glass, which drifts after the picture, stays outside
  it. While the focus moves, two panes are drawn again and the others cost one picture each. The
  drawing thread's frame went from 29 to 21 ms on Home and from 13 to 9 in Films, Football (whose
  big pane holds the moving cards) the same as before; screenshots of the panes match to within
  3 levels in 255.
  A held arrow: the repeats come every 50 ms or so, and the focus keeps up with them (Compose takes
  all the steps made between two frames at once), but a list gliding after them ran nearly two steps
  behind and went on sliding after the key was let go, and a highlight taking 130 ms never came fully
  on. From a hold's first repeat to its release (`KeyHold`, set in `MainActivity.dispatchKeyEvent`),
  what follows the focus jumps to it (`following`): lists, cursors, highlights, the football rows; a
  single press still glides. And the posters of the rows the list is about to reach are asked for
  ahead (`PrefetchPosters`: three rows past the ones the list builds, two before), at the size and
  crop `Cover` asks for so that it finds them; not during a hold, whose rows go by too fast.
  `adb shell am start -n com.perso.tuner/.MainActivity --es test_hold "DOWN 1500"` holds an arrow
  (`input keyevent` can't), its repeats paced like a remote's, its release marked in a system trace.
  Measured on the phone against the same build without either change: after a one-second hold in
  Films the screen was still 36 ms after the release instead of 832 (same poster reached), and
  after three quick presses down a folder never opened, no poster was missing instead of three to
  six of the six in the row that had just come into view.
- The background painted where no picture plays is chosen in Settings › Appearance: six styles
  (Glow, Aurora, Gradient, Horizon, Plain, Black) and a colour, Automatic or one of seven for every
  screen. They are drawn once at thumbnail size and cached (`artBitmap` in `ui/Theme`).
  Why the look is built the way it is (it was reworked after it read as faded on an OLED TV, where
  screenshots measured almost no true black and little colour): the base is pure black, the glows
  are as saturated as sRGB allows at their lightness (`rich`, which lowers the chroma instead of
  clipping, so hues don't bend) and fall away to black; the glass tint over them is near-black and
  neutral, since a tint with a colour of its own greys out what is behind it; a lone colour's second
  glow is its neighbour on the wheel, because the opposite colour mixes to grey in the middle of
  the screen; and fills on panels are tinted with the accent, not with white.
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
  Channels, Movies, Series and the Guide give their whole height to their lists and keep the menu
  folded away as a small handle (`Dock`, `AppState.dock`): ▲ at the top of a list slides it down over
  the screen, and so does Back from anywhere in them (`AppState.backOrDock`). ▼ folds it again; Back
  with the menu down leaves the screen, as Back did before the menu could fold.
- The Guide: a small window and the programme in focus across the top, then the grid over the full
  width, seven channels of two lines each (name and hours). The window is the live picture of the
  channel being watched: on this screen `VideoSurface` shrinks the one video surface into it (a
  surface has square corners, so the guide paints over them), the background is the ordinary one
  and no frame is grabbed for the glass. With nothing playing it shows the logo of the channel in
  focus. "Now" is one accent line down the grid
  with its mark in the hours; a channel's "HD", "FHD"… is taken out of its name and shown as a tag.
- Tonight, and a search that finds programmes (`ui/Programmes.kt`, `data/GuideFile.kt`). In the Guide,
  ◀ opens the folder panel as before, and *Tonight* is the line at its top: ◀ again (or ▲ from the
  first folder) puts the focus on it, OK sends the grid of the folder in view to 20:30, tomorrow's
  once it is past 23:30, with the focus on what is on at a quarter past nine. ◀ only moves the focus
  there because arrows repeat while held: a held ◀ scrolls back to now, opens the panel, and must
  stop on the line instead of jumping again. Back undoes the jump (Back again brings the menu down,
  as ever), and a pill beside the folder's name says so; a finger taps the pill, in either direction.
  From 20:30 to 23:30 there is no such line: tonight is what the grid shows.
  A grid sent ahead (by *Tonight*, or by a search result) may find a channel's guide stopping short:
  per-channel answers reach 36 hours when fetched but are kept half a day, a guide file is only read
  again with under three hours left, and some providers give less per channel than their whole
  guide holds. `Epg.cover` then lets the per-channel requests answer, and fills the rows on screen
  that are still short from the provider's whole guide. That file is the one the football screen
  keeps (`football-guide.xml`, six hours): `ProviderGuide` returns it, downloading it by the same
  rule, so the two share one download (`Football.scanGuide` still fetches it itself and should call
  `ProviderGuide.get()` instead). Its address carries the login and is never logged or shown.
  Search looks for what is typed in the titles of the next 48 hours, on the channels of visible
  folders: from three letters, 700 ms after the last one, off the main thread, and a new letter
  drops the reading under way (not a download, which carries on for the next search). Up to eight
  lines follow the channels, movies and series, those on air first: "TF1 · tonight 21:10". OK plays
  the channel when the programme is on, and otherwise opens the Guide on it at that time.
  The file is not parsed as XML for this: `scanProgrammes` looks for `<programme` in the bytes,
  reads `start`, `stop` and `channel` where they lie and turns a programme away by its time, then
  by its channel, before building any text; titles are compared folded (`foldTitle`: no accents, no
  capitals, punctuation as spaces, so "equipe" finds "L'Équipe du soir"). On the development machine
  a 54 MB guide is searched in 40 ms where the pull parser takes 480; not yet timed on the TV.
  A showing repeated later, or found under two qualities of a channel, is one answer. The second
  guide is not searched, nor are channels the provider gives no guide id.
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
- **Focus is bright glass, not a white slab** (`FOCUS_GLASS`, `fill`, `Tint`, and the rim drawn by
  `glow` and by the list cursor): the item in focus is lit from inside (white at 24 %), has a thin
  line of light round it, brighter along the top, and keeps its white text. Only a button that is
  the thing to press (`PillButton`, the playback bar's round buttons) turns solid white with ink
  text (`solidFill`, `Tint(focused, solid = true)`). The owner asked for a look closer to Apple's
  current interfaces; white rows read as blocks laid on the glass rather than part of it.
- **The playback bar floats**: no card. A shade rises from the bottom edge, and on it sit the title,
  a thin progress line and a row of round glass buttons that are icons alone; what the one in focus
  is, or stands at (subtitles, sound track), is written at the right end of the row.
- **Clear glass** is the default panel style (Settings › Appearance › Panel style: clear, frosted,
  solid). The owner showed a phone's lock-screen player as the look to aim for: a pane that is hardly
  tinted, with what is behind it showing through, and an edge that is thick and catches the light.
  So the clear pane lets half of the live picture through a light veil (`Glass.draw`), and
  `Modifier.panel` draws its edge: a soft band of light inside the rim and two glints, at the
  top-left corner and, fainter, at the bottom-right. Frosted is the earlier, darker pane, kept for
  whoever finds text hard to read over a busy picture.
- **The glass is lighter where it can be** (`Glass.blur`): its tint grows with the brightness of the
  picture, so dark and middling scenes keep over half their light and the pane reads as glass, while
  a bright pitch is still held down far enough for white text. A faint frost over every pane keeps
  it a pane over a black scene.
- Glass panels (`Modifier.panel`) have a rim that is brighter at the top, the light they catch
  along their top edge and a thin shadow drawn as rings outside them. Solid panels have none of it.
- Home with nothing playing shows a picture where the live one would be: the followed clubs' match
  of the next day and a half (large crests, no score), else the poster of what was watched last,
  melting into the background.
- `ui/Motion` — focus fades, and `SlidingList`: the long lists glide under a fixed white cursor.

## Films and series: order, language version, copies

A provider folder of Movies or Series has two controls above its posters, between the folder's name
and its size: **Sort** (the provider's order, recently added, best rated, year, A–Z) and **Version**
(the language versions the folder's titles name: VF, VOSTFR, MULTI…, shown only when there are some).
▲ from the first row of posters reaches them, ◀ ▶ goes from one to the other, OK moves the one in
focus to its next value and the folder is read again; ▼ returns to the posters, and the top menu is
one more ▲ away (or Back, as everywhere). Both are remembered, Movies and Series each their own
(`Prefs.movieSort`…). A folder none of whose titles is in the remembered version shows everything.
"Recently added", "Continue watching" and the viewer's own folders keep their own order.

A film the provider lists several times (a 4K copy and a Full HD one, a VF and a VOSTFR, sometimes
in different folders) is one poster in a listing, and its page has a row of versions above the
buttons ("FHD · MULTI", "4K · MULTI": ▲ from the buttons, ◀ ▶ to put another copy on the page, ▼ or
OK back to Play). The page opens on the copy being watched if there is one, else on the very copy a
search result named, else on the preferred one: Full HD, then 4K, HD, a copy that doesn't say, SD
(`versionRank`), within the language the listing is held to. Where the viewer stopped is kept per
copy, as before (`progress` is keyed by the copy played), so Resume and "Continue watching" follow
whichever copy was watched. Saving a film to a folder offers the copy that is already in one
(`Vod.saveMovie`), so that two copies of it don't end up side by side. The versions of a *series*
stay separate entries: grouping them would mean one page for several lists of episodes.

How, and why that way:

- Nothing is worked out while browsing: a folder can hold thousands of titles and the TV is slow.
  When a title is stored, `catalogueKeys` (`data/Catalogue.kt`) works out from its name what the
  listings need and it is kept beside it: `sortTitle` (the title without tags, case or accents),
  `lang` (the language version, "FR", "FRENCH", "TRUEFRENCH"… all read as "VF") and, for films,
  `groupKey` (title and year: what copies share). The listings are then one SQL query each
  (`listingSql`, run through the DAO's `@RawQuery`), ordered, filtered and grouped by SQLite.
- Two entries are copies of one film only when they have the same title *and* a year: without a
  year the key is null and the film stands alone, rather than a remake being folded into its original.
- A film's line is drawn from one of its copies. SQLite takes the other columns from the row that
  holds the `MIN()` or `MAX()` when a query has exactly one of them: each order has exactly one, and
  it names the copy wanted (the first in the provider's order, the latest added, the best rated).
- The database went from version 3 to 4 for this. The migration (`MIGRATION_3_4_SQL` in `data/Db.kt`)
  only adds columns and an index: no row is rewritten, nothing of the viewer's is touched. The titles
  already stored get their keys from `Repo.keyCatalogue`, in the background a couple of seconds after
  the first launch that follows the update, in batches of 400 so that the guide can write in between.
  Until it has finished, a title is listed as one without a language that stands alone; when it has,
  the folder on screen is read again (`Vod.watchCatalogue`, which also does so when a download ends).
- Room writes the layout of each version of the database to `app/schemas`. `MigrationTest` builds
  version 3 from its file in a real SQLite (the `sqlite-jdbc` test library), fills every table, runs
  the migration and compares what is left with a database version 4 creates: the rows must all be
  there and the layout exactly the new one, because Room refuses to open a database that differs from
  its entities. A later change to the entities needs its own migration and its lines in that test;
  the destructive fallback in `TunerDb.open` is only still there for databases older than version 2.
  `CatalogueTest` runs the listings' SQL the same way.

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
- **Formats:** the TV's own decoders first; FFmpeg decoders (the NextLib project's build for Media3,
  GPL-3.0) cover the sound formats TVs lack, such as DTS and TrueHD, and decode in software a picture
  the TV has no decoder for (HEVC on an old set). Software decoding is as fast as the TV's processor:
  on a phone it holds 1080p at 50 frames a second; on a slow TV it may stutter. A sound track that
  can't be played makes the player switch to another one rather than stop.
  The software decoder draws on the video surface as an ordinary program does, and Android then
  refuses that surface to its own decoders ("already connected"): the next stream after a
  software-decoded one gets a new surface first (`TunerPlayer.freshSurface`, hiding and showing the
  view). Replacing the view from Compose did not work: the new one never received a surface.
  The library's version starts with the Media3 version it is built for; the two change together.
- **Sound and subtitles:** the sound track in your language is chosen (Settings › Playback › Sound
  language). Subtitles come on by themselves only when the sound is in another language, plus the
  "forced" track that translates the odd foreign line; "Always" and "Off" are in Settings. The sound
  and subtitle buttons open a list of the tracks with the one in use ticked (`PickPanel` in
  `ui/Play.kt`); two tracks that read the same ("Français" in Dolby and in DTS) get their own title or
  their format added. "qad" is named "Audio description" and left for another track unless chosen;
  "qaa" is named "Original version".

- **The screen's rhythm:** French TV is 25 or 50 pictures a second and a TV's menus run at 60, which
  makes every camera pan judder. While something plays, `MainActivity` asks for the display mode whose
  refresh rate shows it evenly (`player/RefreshRate.kt`: 25 and 50 on 50 Hz, 24 on 24 or 120), through
  the window's `preferredDisplayModeId`, and hands the choice back to the system once nothing has
  played for 2.5 s (not sooner: a channel change must not make the screen blink twice). A screen
  already in step is left alone, and so is one with a single rate. How many pictures a second a
  stream has comes from the stream when it says (films do) and is otherwise measured from the time
  between pictures (`TunerPlayer.FrameClock`): TV streams rarely say. Settings › Playback › Match the
  screen to the video turns it off, and lists what the screen offers.
- **Sound delay:** the picture follows the sound's clock, so the sound is moved by reading that clock
  ahead or behind (`TunerPlayer.Shifted`, a wrapper round the audio sink that every sound renderer
  uses). Up to 400 ms either way: past half a second the player would take it for a jump in the stream.
- **Close to live** (Settings › Playback, off unless asked for): a provider opens a channel with a
  burst of what it has in store, often fifteen seconds, and the player would stay that far behind for
  the whole match. With this on, live TV is played 5 % faster (the sound keeps its pitch) until about
  4 s is left in hand, then at its own pace (`TunerPlayer.followLive`). What is in hand is judged at
  its lowest over twelve seconds, not at the moment: providers send in lumps, the reading swings by
  several seconds, and judged on the moment every lump looked like being behind again, so the speed
  never settled (the owner noticed within minutes). Once caught up it stays at normal speed unless a
  new stock of six seconds or more arrives. Each time the stream runs dry the cushion doubles.
- **Night sound** (`player/NightSound.kt`): an audio processor that raises the centre channel of 5.1
  sound against the others, then compresses (3:1 above -24 dB, +9 dB back) under a soft ceiling. It is
  always in the chain and passes sound through untouched while off, so it can be switched live.
- **Sound that has to be decoded here:** a TV takes Dolby and DTS sound still encoded and decodes it
  itself, and encoded sound can be neither reworked nor played faster. While night sound or close to
  live is on, the audio sink reports that it takes plain sound only (`TunerPlayer.Shifted`), which
  makes the renderers decode the track (the TV's decoder, else the bundled one); a sound bar then gets
  plain sound, not Dolby. Since that is settled when a stream opens, switching night sound on a
  Dolby stream opens it again. The info panel says which of the two is happening.
- **Picture shape** (the last button of the bar, remembered per channel, one choice for all films):
  as sent, fill the screen, zoom by a third (a wide film broadcast with its bars inside a 16:9
  picture), or held to 16:9 or 4:3 for a stream that declares the wrong shape. It only changes the
  size given to the video view (`VideoSurface`); the guide's small window always shows it whole.
- **The small window** (`MiniPicture` in `ui/Components.kt`, `AppState.miniWindow`): the screens that
  used to stop live TV (`MINI_SCREENS`: Football, films, series and their pages, search, settings) keep
  it in a window in a corner that screen leaves free (`miniSpot`): at the end of the top bar, where its
  buttons move over for it; under the posters of the film and series lists (into the bar when it comes
  down); bottom-left on a series' page, whose episodes fill the right. It is the bar's last entry (OK:
  full screen, Back comes back; hold OK: it stops), ▶‖ brings it back from anywhere, a tap on a phone.
  The picture is a surface laid over the interface (`setZOrderMediaOverlay`), since a panel may reach
  under its corner: nothing can be drawn on it, so its frame is what lights up, and it steps aside for
  what slides in over that corner (the match panel, a match's menu: `miniAside`). It has the sound once
  the channel has been watched full screen (Back from it goes by Home, which is silent); a channel that
  only started by itself at launch stays silent there. A film or an episode ends it: one connection.
  Settings › Playback turns it off and sizes it (`miniWidth`): small and medium fit the corners above,
  a little smaller in the bottom ones, where there is less room. Large is an eighth of the screen
  (452 × 254), asked for once 256 wide proved too small to follow a match on the TV: too wide for the
  bar, it lies over the bottom-right corner of the screens that have one (posters, the match cards,
  the last settings rows' values go under it), and keeps the free corners of a film's and a series' page.
  What it costs (`player/SmallPicture.kt`, switched by `TunerPlayer.small`): on the TCL TV, going
  through the films with a 50-pictures-a-second channel in the window, decoding, sound and showing each
  picture took about two of the four cores (none with the window off), and the player's threads, which
  ask for a higher rank than the menus, won every contest for a core: the slowest frames took 150 to
  200 ms instead of about 100. While the window is up, those threads drop to an ordinary rank (put back
  as they were when the picture fills the screen again) and the window leaves out every other picture
  of a 50 or 60 a second stream, which halves what the TV spends showing them; the slowest frames went
  back to the window-off figures. What is left (the TV's decoder, picture processing and compositor,
  all above any app's rank) only goes away with the window. Measured with the gaps between frames
  (`dumpsys gfxinfo … framestats`) on one looping path of keys, and an `atrace` of who held the core
  while the drawing threads waited.
- **Playback info** (the last button of the bar, then Playback info): format, decoder and whether it
  is the TV's chip or software, megabits arriving, buffer, dropped frames, the screen's rate. It stays
  up from channel to channel, so it is a plain pane rather than glass, which would keep reading the
  picture back. The megabits come from a `TransferListener` on the data source.

`tools/fake_provider.py` serves streams that fail on purpose (`/faulty/…`), and
`adb shell am start -n com.perso.tuner/.MainActivity --es test_url URL` plays one on the TV without
touching the playlist.

## Catch-up

A channel's past programmes, from the provider's archive. Nothing in it is written for one provider: what
it needs is found out from the provider itself, and checked before anything plays (`data/Catchup.kt`,
the catch-up part of `ui/AppState.kt`).

- **What a channel keeps** comes from the playlist: Xtream's `tv_archive` and `tv_archive_duration`, an
  M3U's `catchup`, `catchup-source`, `catchup-days` (or `timeshift`, `tvg-rec`), on the channel or as
  defaults on the `#EXTM3U` line. The M3U conventions are those of Kodi's IPTV Simple and TiviMate:
  `default` (the source is the whole address), `append`, `shift` (`utc` and `lutc` after the live
  address), `flussonic`/`fs` and `xc`, with `{utc}`, `${start}`, `{duration:60}`, `{utc:Y-m-d}`…
- **The server's time zone**: an Xtream server is asked for a start in its own local time. Its account
  answer names a zone (`server_info.timezone`), but a name Java doesn't know silently becomes GMT, and a
  server can name one zone and keep its clock in another. So the zone is checked against `time_now` (its
  local clock) and `timestamp_now` (the same moment in UTC); when they disagree, or there is no name, the
  offset the clock shows is used (`Catchup.serverZone`). A playlist loaded before Tuner kept the zone
  asks for it the first time a past programme is played.
- **How the server wants to be asked**: Xtream servers take `/timeshift/user/pass/minutes/start/id.ts`
  or `/streaming/timeshift.php?…`. Both are tried; the one that answers is remembered (`Prefs.catchupForm`)
  and comes first after that. It goes when the playlist changes provider.
- **Checked before playing**: a provider's word about a channel isn't always good. On one provider the
  FHD version of a channel, said to keep three days, answered every request with an empty `200 text/html`,
  while the HD version of the same channel kept fifteen days. So the first bytes of each candidate address
  are read (`Repo.sniff`: MPEG-TS sync bytes, `#EXTM3U`, or anything that isn't text), the channel's own
  first, then the same channel in its other qualities: the same `guideName` in the same provider folder,
  the one kept longest first. Six checks at most, about 50 ms each. An empty archive is the channel's:
  it isn't offered again until Tuner restarts, and the quality that stood in is asked first next time.
  Catch-up is taken not to work with a provider only when it has never worked and two programmes have
  come to nothing; Settings › Playlist › Catch-up says so, and OK on it tries again.
- **One connection**: the live stream is stopped before the archive is looked at, or the server sees two
  connections. ◀◀ ▶▶ pressed several times make one request, after the keys rest.
- **Playing it**: ExoPlayer can't seek in such a stream (progressive, no length: a seek starts it over),
  so a minute back or on asks the server again from that minute, and a cut asks again from the minute
  reached (`TunerPlayer.playArchive` and its `reopen`). The stream is asked to the end of its programme
  and a quarter of an hour more; its end, or reaching the present, brings the live channel back.
- **Entry points**: ↺ on the live bar (the programme on now, once it has run two minutes), ▶‖ on live TV
  (a pause of more than a minute plays on from the archive), *From kick-off* in a match's menu (two
  minutes before kick-off, from the first of its channels that keeps it), and on the archive's own bar
  ◀◀ ▶▶ and *Live*.

Test hooks: `--ei test_shift 20` plays the channel being watched from 20 minutes ago;
`--es test_windows "90:30 20:45"` logs (tag `TunerCatchup`) what the archive sends for it, minutes ago
and length, each way; `--ez test_archive true` logs what the provider says it keeps. None of them logs
an address: they hold the login. The TV's log buffer turns over in about a minute, so stream it
(`adb logcat -v time | grep TunerCatchup`) rather than read it afterwards.

## Football

The Football screen lists yesterday's, today's and tomorrow's matches of the top five European leagues,
the Champions League and the Europa League, and of the national teams (below), and says which of your
channels shows each one. From a
match a panel gives the timeline, statistics including expected goals, and line-ups.

Getting to a match's figures while watching it:

- The playback bar itself carries a line with the score, the clock, possession, shots, shots on
  target, expected goals and corners, and opens with the focus on *Match*: OK, OK is the full panel.
- ▶ pressed on the bare picture (bar hidden) opens the panel directly.
- *Match*, ▶ and ▼ are there only while the channel is showing football (`AppState.matchOnOffer`):
  on any other programme the player has nothing of football's. That is a match Tuner knows to be on
  the channel; or a programme the guide calls football by its own words ("Football : Serie A",
  `looksLikeFootball`) on a channel Tuner couldn't match, while a followed match is being played. The
  panel then opens with the focus on the match itself: ◀ ▶ go through the other matches (▲ from the
  top of any tab gets there too), and the one chosen is followed from that channel until you leave it or its time on air is over
  (`Football.onAir`).
- A channel showing a past match again (Canal+ or beIN the day after) is known by its guide
  (`showsAgain`, `Football.shownAgain`): a programme of an hour or more, begun once the match is over,
  naming both clubs; only the hub's own matches (last night's, today's) can be recognised. It counts as
  the match on the channel (*Match*, ▶, ▼), but the bar's line shows the two sides and "Rerun" without
  the score or the figures (`RerunStrip`): whoever watches a rerun may not know how it ended. The bar
  asks for nothing; opening *Match* reads a finished match once, and it is kept on disk. Opening it doesn't tie the match
  to the channel: when the programme ends, so does the match.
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
  Names are compared without what providers add around them: a label in front ("FR: ", "VIP: ",
  "PRIME: "), quality marks, and the small raised letters some use ("ᴿᴬᵂ", "ᴴᴰ" are read as "raw", "hd").
  An event channel named after the match itself ("… Rayo Vallecano vs. Athletic Club … PPV 4") is
  offered too, and a folder's title line ("##### LIGUE 1+ #####") never is. The French folders'
  channels always come first, whatever language the device is set to: the listing is the French one.
- **What it costs, on a weak TV.** Measured on the TCL with 5,800 channels and 27 matches, the first
  refresh after launch took 31 s: 12 s matching the channels, 14 s reading the guide, 4.5 s matching
  again, all while the picture played and the Football screen opened. The matching worked out, for
  every match, what only depends on the channel list (each channel's station name, four regex passes;
  its folder's country; its plain name; each club's search terms again for every channel); that is now
  done once per channel list (`Football.Pool`) and each club's terms once per match (`TeamTerms`). The
  guide went through a pull parser that builds every tag and text of the file; it now goes through the
  byte scanner the Guide and Search use, a programme's text built only when it is on during a match.
  What the guide said is saved (`football-guide-scan.json`) with the copy of the guide and the matches
  it was for, so a launch with the same guide and matches doesn't read it again. Both run at background
  priority. Result: 8.6 s for a launch that reads the guide, 1.4 s for one that doesn't, the channels
  there before the screen is opened. The cards are built only for the rows about the one in focus (the
  others are spaces of their height): the opening frame went from 940 ms to 350 ms, compiled. A refresh
  over a second writes its stages to the log (`TunerFootball`).
- **A picture nothing can decode** (neither the TV nor the bundled software decoder): the player
  library would play the sound over a black screen and report that all is well. `TunerPlayer` checks
  the tracks instead and shows "This TV can't show…" with the format, without retrying.
  `--es test_no_decoder video/hevc` beside `--es test_url …` hides the device's own decoders for
  that kind of video, to see on any device what a TV without them does (`none` undoes it). The log
  (tag `TunerPlayer`) names the decoder that took the picture and reports dropped frames.
- **Trying another provider** without touching the one in use: `./gradlew assembleSide` builds the
  same app as `com.perso.tuner.side`, which installs beside the real one with a playlist and settings
  of its own. Uninstalling it forgets everything it was given.
- **Data delay** (Settings › Football, 60 s by default): next to a stream, match data is held back so
  it can't run ahead of the picture. A reading is shown at once when it gives nothing away (no goal,
  missed penalty or video review in the last minutes, and a score its events fully explain); otherwise
  the previous reading stays until the new one is that old. The Football screen shows scores as they are.
- **Match panel tabs:** Summary (timeline), Stats, Line-ups, Players (the service's ratings, which arrive
  with the match details at no extra call) and Form (season record, last results, comparison, last
  meetings: one call per match, kept on disk; this is the tab a match opens on before kick-off).
- **Goal alerts** (Settings › Football, off by default): when another followed match scores, a banner
  says so after the data delay. They ride on the shared call below, every ten minutes.

A club is followed from a match's menu or from a league table (OK on its line). The tables come
from the scores service, which numbers clubs its own way, so a club picked there is kept under its
short and full names (`FavouriteTeam.name` and `alias`) and recognised by name until a match listed
by both services ties it to API-Football's number (`Football.learn`). Home's "next match" looks at
the days in hand first, then at the scores service's next ten days (`Football.lookAhead`: one
request every six hours at most, kept on disk, only while a club is followed). Home asks for it
several times on every redraw, and finding it compares names: `nextOurs` keeps its answer until the
lists, the clubs or the minute change, drops what isn't to come before comparing any name, and each
name's words are worked out once (`clubWords`). Comparing names first, in 0.8.0, made every move of
the focus on Home cost a tenth of a second on a TV stick.

The big leagues' cups are followed too (`CUPS` in `data/Espn.kt`, asked for by the owner): Coupe de
France, Copa del Rey, FA Cup, the League Cup under its sponsor's name (Carabao Cup), DFB-Pokal and Coppa
Italia. France's League Cup ended in 2020. Their matches come in API-Football's daily list like the
leagues' (no extra call), under the names broadcasters use; their rounds, numbered by the size of the
draw ("Round of 64", "1/16-finals") or in order ("5th Round"), are all named (`roundName`). football-
data.org's free tier has none of them, nor the Europa League, so their scores in play come from ESPN's
scoreboard (`ESPN_SCORES`, `espnScores`): one free request per competition and day with a match on,
kept 45 s, instead of API-Football's calls. ESPN's lines are kept apart from football-data.org's: its
clubs' numbers are another service's. The days' lists are kept on disk under a new name since
(`dayFile`), so that the first list after the update brings the cups in rather than a day kept
without them: two calls, once. A followed club's cup match further off than tomorrow is not on Home:
the look ahead (`lookAhead`) reads football-data.org, which has no cups.

The Matches tab comes in two layouts (Settings › Football › Matches shown as). **Cards**, an
experiment the owner asked for after a sports hub he liked: a line for the followed clubs' next
match with the time left; a featured match shown large with four more beside it (those being played,
the followed clubs' first, one the viewer has a channel for before one they don't, then the soonest);
and a row of cards for each day (`AppState.hubCardRows`, `MatchCards` in `ui/FootballUi.kt`). OK
watches, holding OK opens the match's menu over the cards. The focus there is a place, not a match:
the featured row is put in order again each time a channel is found, and a focus that followed its
match was carried off to another row. **List** is the earlier layout, one line per match with its
menu always beside it.

"My teams" in the Football screen gives each followed club a page: its place in its league's
table, what it plays next, how its last matches went. One request to the scores service
(`/teams/{id}/matches`, six weeks either side, kept half an hour), by that service's own number for
the club: kept with the club when it was followed from a table, learnt from the first match both
services list, else found by name among the tables and matches in hand (`Football.scoresId`).

**National teams** (`data/Espn.kt`, `data/Countries.kt`). Their competitions are in `NATIONAL`: the
Nations League, the Euro and its qualifiers, the World Cup and its European and African qualifiers, the
Africa Cup of Nations and its qualifiers, and friendlies. Their matches come in API-Football's daily list
like the clubs' (the list holds every match in the world, so this costs no call); friendlies, dozens in
each international break, are kept only when a followed team plays (`Football.keeps`). Everything else
the free plans refuse: API-Football the current season, football-data.org all but the World Cup and Euro
finals (those two are in `SCORE_LEAGUES`, so their scores are free too). It comes from ESPN's public
feed instead, with no key and no daily limit, read only for what nothing else gives and kept on disk:

- the group tables of the Nations League, the Euro qualifiers and the AFCON qualifiers, as pills after
  the leagues in Tables (`NATIONAL_TABLES`; a group column, a line between groups, and the table opens
  on the followed team's group);
- a followed national team's page in My teams (its season's results and its coming matches: two
  requests, kept half an hour), and its place in its group;
- its coming matches for Home's "next match", weeks ahead (`Football.nationalAhead`, with `lookAhead`).

A national team is followed from one of its matches or from a group table, and is marked as one
(`FavouriteTeam.national`): Monaco is a country and a club, so a name can't tell. ESPN's number for it
comes from one list of all national teams (`fifa.friendly/teams`, kept a month). Countries are compared
by ISO code whichever way they are spelt (`countryOf`): "Turkey" at API-Football, "Türkiye" at ESPN,
"Turquie" in a French listing; and a match is found in a French guide or listing under its French names
("Allemagne - Espagne"). A country's name must be whole: "Niger" is not the start of "Nigeria".
In French the screens show a national team under its French name ("Côte d'Ivoire", "Maroc"; `teamName`
and `Team.label`, with the press's own names in `FRENCH_SHOWN`: "RD Congo", "Centrafrique"); the
services' names are kept for everything else. A group table puts the group's letter on each group's
first line and on the top line in view, so a group whose start has scrolled off still says which it is.
ESPN's feed is not a documented service: if it changes, the national tables and pages go blank and
everything else carries on.

The other matches' scores can be called over the picture: ▼ on a match while others are being
played, or *Other scores* in the menu of the playback bar's last button, on any channel (`AppState.otherScores`, `ScoresStrip` in `ui/Play.kt`).
It is the hub's list seen from the player and is kept current the same way, at no extra cost.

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

## Two languages

The code is written in English and so are its texts. Whatever the viewer reads goes through
`tr("…")` (`text/Lang.kt`), which looks the English text up in a French dictionary when French is the
language (`text/French*.kt`, one file per part of the app) and falls back to the English. Arguments
use `%s` and `%d`, counts go through `plural(n, one, many)`, and `trc(context, …)` tells apart an
English word that needs two French ones. Names the code also tells things apart by (a Settings
category, a tab, a statistic) stay English in the data and are translated where they are drawn.

Nothing but a test keeps the code and the dictionary together: `FrenchTest` reads the sources and
fails for any text given to `tr`, `trc` or `plural` that has no French entry, for a text with a
`${template}` in it (it could not be looked up), and for a translation whose placeholders differ.
It takes every string literal before the first comma of a `tr(…)` as a text, so a comparison with
a literal must stay outside the call. The language follows the device unless Settings › Appearance ›
Language says otherwise; dates use `Lang.locale`.

## Tools

- `tools/gen_icons.py` regenerates `ui/Icons.kt` from Material Symbols Rounded.
- `tools/fake_provider.py` is a stand-in Xtream/M3U provider (10k synthetic channels and a guide) for
  testing imports and long lists without a real account.

## Not built yet

The guide's past programmes (catch-up from the guide), trailers, Stalker portals,
phone/QR setup, parental PIN, movies and series from M3U playlists.

## Updates

`data/Updater` asks GitHub for the project's latest release at launch and a few times a day, compares
its version with the installed one and, when it is newer, says so once and offers it in
Settings › About. Installing downloads the APK to the cache and hands it to Android's installer
(the first time, Android asks to allow Tuner to install apps). Publishing a version is in
[RELEASING.md](../RELEASING.md).

An update arrives compiled (`installWithProfile`). Handed to the system installer alone, the APK
was installed uncompiled ("verify") and stayed so: two days after 0.8.5 the TV still hadn't
compiled it in its nightly upkeep, and a series' seasons took twice as long to go through (the
slowest frame 176 ms, 98 compiled). The APK carries a compile profile (`assets/dexopt/baseline.prof`:
the libraries' own and, from `src/main/baseline-prof.txt`, every method of Tuner's), in a form every
Android reads; Android takes one at install only in its own version's form (a `.dm` beside the APK,
"015" on Android 14, refused as "010"). So the profile library already in the app
(`DeviceProfileWriter`, as it does at a first launch) writes the new APK's profile in this device's
form, zipped as `primary.prof` into `base.dm`, and the pair goes through an install session of
Tuner's own. Android asks the viewer to confirm as before; `dumpsys package com.perso.tuner` then
says `speed-profile`, `install-dm`. Where it can't be done (before Android 9, a version the library
doesn't know, a session refused) the system installer takes the APK as before. `adb shell am start
-n com.perso.tuner/.MainActivity --ez test_reinstall true` installs the running version again this
way, to see it without publishing one.
