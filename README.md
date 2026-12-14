# OnAir

A free Android app for live radio from anywhere, with a focus on Israeli
stations. No ads, no accounts.

## What it does

- **Built-in stations:** Galgalatz, Kan Bet, Kan Gimel, Galei Tzahal, 103FM,
  102FM, Eco 99FM, Radius 100FM, Kan 88, Kan Tarbut, Kan Moreshet and Kan REKA.
- **Any other station:** about 50,000 stations worldwide from
  [radio-browser.info](https://www.radio-browser.info), plus TuneIn's public
  directory, or your own stream link or playlist file.
- **Discover:** trending, picks for you, collections, genres, countries and
  languages, and a world map of stations.
- **Song info:** title, artist, album, year, writers and composers, with photos
  and ages from Wikipedia and Wikidata, in Hebrew or English. Songs without
  station data are recognised from the audio (Shazam). Tap the song to re-check.
- **Podcasts, recording, equalizer, sleep timer, schedules** for Kan and
  Galgalatz/Galei Tzahal.
- **Android Auto:** favorites, recent stations, browse, search, song info.
- **Updates:** Settings → App updates checks this repository's releases.

## Install

Open the [latest release](../../releases/latest) on your phone, tap
`OnAir.apk`, then open the downloaded file. Android asks once to allow
installing apps from your browser.

To see the app in Android Auto, turn on Android Auto's developer settings and
allow "Unknown sources" there (Android Auto shows only Play Store apps
otherwise).

## Building

Every push to `main` builds a signed APK with GitHub Actions and publishes it
as a release. Signing uses four repository secrets: `KEYSTORE_BASE64`,
`KEYSTORE_PASSWORD`, `KEY_PASSWORD` and `KEY_ALIAS`.

## Credits

Station lists: radio-browser.info and TuneIn. Song details: iTunes Search,
Deezer, MusicBrainz, Wikipedia and Wikidata. Song recognition:
[songprint](https://github.com/hitenpatel/songprint) (MIT) and Shazam. Map:
[MapLibre GL JS](https://maplibre.org) (BSD-3) with
[OpenFreeMap](https://openfreemap.org) tiles, © OpenMapTiles, data ©
OpenStreetMap contributors; country outlines from Natural Earth via
datasets/geo-countries.
