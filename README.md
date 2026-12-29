# OnAir

A free Android app for live radio from anywhere, with a focus on Israeli
stations. No ads, no accounts.

## What it does

- **Built-in stations:** Galgalatz, Kan Bet, Kan Gimel, Galei Tzahal, 103FM,
  102FM, Eco 99FM, Radius 100FM, Kan 88, Kan Tarbut, Kan Moreshet and Kan REKA.
- **Any other station:** about 50,000 stations worldwide from
  [radio-browser.info](https://www.radio-browser.info), plus TuneIn's public
  directory, or your own stream link or playlist file.
- **Discover:** trending, picks for you, collections and time-of-day rows (hand-picked stations that
  are checked before each release), genres, languages and a world map of radio stations and TV channels
  that you can filter by category, language and quality. Every country has
  its own page: its most popular stations, then news, hits, music, sports and religion. Type a
  country's name in the search box to open it.
- **Song info:** title, artist, album, year, writers and composers, with photos
  and ages from Wikipedia and Wikidata, in Hebrew or English. Songs without
  station data are recognised from the audio (Shazam). "Wrong song? Check again" re-checks it.
- **Moving sound pictures:** nineteen of them, under the cover, with an arrow and a small preview on each side. Nine know
  the song: its style decides the place, its mood the weather, its melody the road and a ribbon of light; the instruments
  that are heard play, whoever sings is seen singing, and signs show where the artist is from. The others follow the sound:
  bars, a needle meter, a piano that shows the notes and more. Press the picture for the whole screen, also on a TV.
- **Music insights** (Settings → Now playing; on by default): while music plays, the app
  listens on the phone itself and shows the instruments it hears, the style, mood, tempo and
  key, plus a "Music wheel" visualizer. Details from Deezer and MusicBrainz (genres, BPM,
  who played what) are added when known. It switches itself off on phones with too little
  memory, and if it ever fails the rest of the app carries on as before. Tap any label or instrument for
  its own page: what it means and why it was shown (style definitions from Wikipedia), what kind of
  instrument and how much of the song it plays in (with a timeline), and the song's approximate chords.
  When a song database (iTunes, Shazam, the file's tags) names a different genre, it's shown next to the style.
- **Lyrics that move with the song:** for stations and for your own files, from LRCLIB or from the
  file itself (its lyrics tag, or an `.lrc` file beside it). On a station the place in the song comes
  from Shazam, only while the lyrics are open. Times are used only when they fit the recording's
  length; otherwise the words stand still.
- **Karaoke:** the singer is turned down and the words stand on the whole screen, for any station and your own files. A
  small network on the phone finds the voice in the finished sound ([Spleeter](https://github.com/deezer/spleeter) by Deezer,
  MIT license); a little of the voice can stay. When somebody talks, the voice comes back by itself.
- **My listening:** your top songs, artists, styles and moods by week or month, counted on the phone only.
- **Artists you follow:** Home shows when one is playing on a favorite station, while the app is open.
- **Albums:** tap an album name to see its songs.
- **My media tab:** your own files, your recordings, saved songs, listening history and the artists you follow.
- **My files:** play music and video files from folders on your phone (also in the car), with
  the full player: song details from the file's tags (or recognised from the audio when it has
  none), the file's sound quality (format, sample rate, bit depth, kbps), visualizers, music insights,
  seek bar, shuffle, repeat and what's up next in the folder. Files play one after another without a
  gap, loudness tags (ReplayGain) are respected, and "Similar" finds files that sound like the one
  playing (listened to on the phone while it charges). They can also be picked by mood, tempo and key.
- **Themes** (Settings → Theme): eight looks — Night colour (the default), My wallpaper (Android's
  own colours), Daylight, Studio, Retro radio, Neon, Sea and Blocks. The full player can have a
  living background that takes its colours from the cover and follows the music's mood (calm or
  dim during talk).
- **Live TV** from your own channel list (an .m3u file or link; the app comes with no channels): channels by
  country and by category, a filter by language, favorites, search, small pictures of what is on now (over
  Wi-Fi), a TV guide (XMLTV), a page for watching with everything beside the picture, full screen, mini
  window, sound only, subtitles, backup links that take over by themselves, and stream details with every
  word explained. Adding or updating a list shows first what would change, and the last change can be undone.
  "Check channels" tells which ones don't answer.
- **On a TV box:** the same app shows screens of its own, made for the remote control.
- **Guide:** what's on now and later on the stations that publish a schedule, and on your TV channels.
- **Recording** of radio stations.
- **Equalizer** with its own settings for the speaker, wired headphones, each Bluetooth device and the car.
- **Shortcuts:** a long press on the app's icon lists your first favorites, and a Quick Settings tile
  starts and stops the radio.
- **Android Auto:** favorites, recent stations, browse, search, song info, and the year and writers on the cover.
- **Older car radios** without Hebrew letters: names are sent in English letters over Bluetooth (Settings → Cars).
- **Updates:** Settings → App updates checks this repository's releases.
- **Closing after a pause:** after 30 minutes paused (changeable in Settings, or never) the
  player closes and its notification goes away; play starts it again. Not while in the car.
- **Backup:** Settings → Backup saves favorites, your stations, settings, saved songs, TV
  favorites and (if you tick it) your TV lists to a file you choose, and restores them (e.g. on a new phone).
- **Station list:** the built-in stations' links are refreshed from this repository once a
  day, so a dead link can be fixed without a new version.

## What leaves your phone

No account, no ads, no tracking. The app talks to these services, only for what you use:

- **The stations' streams and websites** (audio, program schedules, what's playing).
- **Station directories:** radio-browser.info and TuneIn (search, browsing; radio-browser also
  counts a "click" when you play one of its stations).
- **Song details:** iTunes, Deezer, MusicBrainz (and its Cover Art Archive), Wikipedia and
  Wikidata receive the song's title and artist names; for older Hebrew songs with no writers
  found elsewhere, also Zemereshet.
- **Song recognition** (Settings → Identify songs; on "Auto" by default): when a station doesn't
  say what's playing, a short audio *fingerprint* (not the audio itself) is sent to Shazam. On
  Israeli stations it is also sent once for an Israeli artist's song that the station named in
  English letters, to find its Hebrew title.
- **Lyrics:** LRCLIB receives each song's artist, title and length while the player is open (Settings can turn this off; then only when you open the lyrics).
- **Live TV:** your channels' own servers, and the guide links named in your list. Your list stays on the
  device; its links go into a backup file only if you tick that, and never into diagnostic reports. The small
  pictures are made on the device from a second or so of each channel (Settings → Watching turns them off).
  Logos your list doesn't name are loaded from the web addresses in the public iptv-org channel database.
- **Map:** map tiles from OpenFreeMap.
- **Music insights** send nothing: the sound is analysed on the phone. Album song lists and
  music facts come from iTunes, Deezer and MusicBrainz (the song's names only).
- **This repository on GitHub:** a daily check for a new version and for updated station links.

"My listening" and the descriptions of your files never leave the phone.
Diagnostic reports stay on the phone unless you share one yourself.

## Install

Open the [latest release](../../releases/latest) on your phone, tap
`OnAir.apk` (`OnAir-32bit.apk` only if Android says that the first one doesn't fit;
`OnAir-emulator.apk` for an Android emulator on a Windows computer), then open the downloaded file. Android asks once to allow
installing apps from your browser.

**Windows 10 and 11:** download `OnAir-Setup.exe` from the same page and open it. It installs for you alone, without an
administrator. The file isn't signed with a paid certificate, so Windows shows "Windows protected your PC": press
*More info*, then *Run anyway*. The app itself accepts only updates that carry its own signature.

To see the app in Android Auto, turn on Android Auto's developer settings and
allow "Unknown sources" there (Android Auto shows only Play Store apps
otherwise).

## Building

The Windows version is in [`windows/`](windows): its own Gradle build (Compose Multiplatform) that uses the phone app's
sources, a layer that stands in for the small part of Android they need, and what a computer does differently.

Every push to `main` builds a signed APK with GitHub Actions and publishes it
as a release. Signing uses four repository secrets: `KEYSTORE_BASE64`,
`KEYSTORE_PASSWORD`, `KEY_PASSWORD` and `KEY_ALIAS`.

## Credits

Station lists: radio-browser.info and TuneIn. Song details: iTunes Search,
Deezer, MusicBrainz, Cover Art Archive, Wikipedia, Wikidata and Zemereshet (older Hebrew songs,
for private use). Lyrics: [LRCLIB](https://lrclib.net). Song recognition:
[songprint](https://github.com/hitenpatel/songprint) (MIT) and Shazam. Map:
[MapLibre GL JS](https://maplibre.org) (BSD-3) with
[OpenFreeMap](https://openfreemap.org) tiles, © OpenMapTiles, data ©
OpenStreetMap contributors; country outlines from Natural Earth via
datasets/geo-countries.
Music insights: [Essentia](https://essentia.upf.edu) models by the Music Technology Group,
Universitat Pompeu Fabra (Discogs-EffNet and its classifier heads, CC BY-NC-SA 4.0), and
Google's [YAMNet](https://github.com/tensorflow/models/tree/master/research/audioset/yamnet)
(Apache 2.0), run with [LiteRT](https://ai.google.dev/edge/litert). Channel countries,
categories, languages and logo addresses: the [iptv-org database](https://github.com/iptv-org/database)
(public domain). Icons: Material Symbols
(Apache 2.0). Fonts (SIL Open Font License 1.1, from [Google Fonts](https://github.com/google/fonts)):
Rubik, Assistant, Secular One, Varela Round, IBM Plex Sans Hebrew and IBM Plex Mono.
