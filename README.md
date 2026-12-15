<div align="center">

<img src="docs/logo.png" width="112" alt="MadMovil icon">

# MadMovil for Android

**Madrid's public transport in real time, in a free and private Android app.**<br>
EMT buses, interurban and urban buses, Metro, Metro Ligero and Cercanías.<br>
No ads. No tracking. No accounts.

[![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)](#requirements)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)](#tech-stack)
[![No ads](https://img.shields.io/badge/ads-none-8A4A2B)](#what-it-does-not-do)
[![No accounts](https://img.shields.io/badge/user%20accounts-none-8A4A2B)](#privacy)
[![Languages](https://img.shields.io/badge/languages-2-8A4A2B)](#languages)
[![License: MIT](https://img.shields.io/badge/license-MIT-8A4A2B)](LICENSE)
[![100% AI-written code](https://img.shields.io/badge/code-100%25%20AI--written-8A5CF6)](#development)

**English** · [Español](README.es.md)

</div>

---

## Why MadMovil

Madrid has five transport networks and as many apps and websites to follow
them. MadMovil puts them together in one place, and it is the Android
companion of [madmovil.es](https://www.madmovil.es):

- 🚌 **Every network** — EMT city buses, the CRTM's interurban and urban buses, Metro, Metro Ligero and Renfe Cercanías.
- ⏱️ **Real time** — arrivals refreshed every 30 seconds, with theoretical times clearly marked.
- 🔔 **Made for the phone** — an arrival alert that rings with the screen off, a home screen widget and shortcuts to your stops.
- 🔒 **Private** — no ads, no analytics, no accounts, no Google Play Services.
- 🌍 **Open source** — MIT licensed, like the [API](https://github.com/ZiraCode/madmovil_server) and the [website](https://github.com/ZiraCode/madmovil_web).

## What it does

- **Stop screen**: real-time arrivals, the day's timetable (CRTM), every line
  of the stop with its next departure, nearby transfers, filter by line,
  accessibility grade and the single fare. Share sends the link to the website.
- **Favourites** on the home screen with their next arrivals, grouped by line
  and destination; rename them, pick their lines and drag them into order.
- **Near you**: the closest stops of every network, asking for your location
  only when you tap the button.
- **Search** for lines and stops across all networks.
- **Line screen**: directions, stop diagram, timetable, frequencies (Metro)
  and service alerts.
- **Map** (MapLibre, with MadMovil's own tiles): a line's route, the stops of
  an area, and the vehicles heading to a stop.
- **Arrival alert**: tap an arrival, choose how many minutes before, and the
  phone rings and vibrates when your bus or train is close, even with the
  screen off. On Android 16 the countdown asks to be shown as a Live Update.
- **Widget** "Favourite stop" with its next three arrivals, and **shortcuts**
  to your most opened stops (or pin any stop to the home screen).
- **Fares**: tickets and prices of the Consorcio, Metro and Cercanías.
- **Sync your favourites** with the website and your other phones, end-to-end
  encrypted, or move them with the same backup file as the website.
- **Offline**: the last board stays on screen when the network drops.
- **Tablets**: on a landscape tablet the stop and line screens show the map
  beside them.
- Light and dark themes, TalkBack, font scale up to 200 % and touch targets of
  48 dp.

## What it does NOT do

- ❌ No ads, in-app purchases or "rate this app" prompts
- ❌ No analytics, telemetry or crash reporting
- ❌ No user accounts, no Google Play Services, no Firebase
- ❌ No location in the background: only when you ask for the stops near you
  or open a map
- ❌ No cloud backup of your data (Android's device-to-device transfer can
  still move your favourites to a new phone)

## Privacy

Your favourites and settings stay on your phone. The app only talks to
MadMovil's own servers (`api.madmovil.es` and its map tiles) over HTTPS and,
only when you create a sync code, to Cloudflare Turnstile, the anti-bot check.

- **Location**: sent as coordinates only when you look for nearby stops; never
  stored.
- **Sync** (optional): your favourites are encrypted on the phone with a key
  derived from your 24-character code; the server only stores a blob it cannot
  read.
- **Identifier**: requests carry an anonymous identifier that changes every
  day, used only to share the API quota fairly.

Read the full [privacy policy](https://ziracode.github.io/madmovil/privacy.html).

## Requirements

Android **7.0 (API 24)** or later. The map needs OpenGL ES 3.0; on devices
without it the map buttons are hidden and everything else works.

## Languages

The app follows your phone's language: **English** (default) and **Español**.
On Android 13 or later you can pick the language just for this app in the
system settings. Stop names, alerts and fare names come from the operators,
in Spanish.

## Download

Coming soon to Google Play. In the meantime you can build it from source.

## Build

You need **JDK 17** and the **Android SDK (platform 36)** — Android Studio
includes both.

```bash
git clone https://github.com/ZiraCode/madmovil_android.git
cd madmovil_android

./gradlew assembleDebug        # macOS / Linux
gradlew.bat assembleDebug      # Windows
```

The debug APK ends up in `app/build/outputs/apk/debug/app-debug.apk`.
Install it on a connected phone with:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Tests

```bash
./gradlew testDebugUnitTest          # JVM unit tests
./gradlew lintDebug                  # Android lint
./gradlew connectedDebugAndroidTest  # smoke tests (Espresso) on an emulator
```

The unit tests cover the domain rules (arrival alert, favourites merge,
encryption with a vector generated by the website, fares, line colours and
their contrast) and the API contract, with fixtures captured from the real
API (`tools/capture-fixtures.ps1`). The smoke tests talk to the real API and
only check that each screen opens; run them with the emulator's animations
off.

<details>
<summary>Signed release build</summary>

`./gradlew bundleRelease` builds the Play bundle with R8 and resource
shrinking. The signing data is read from environment variables
(`MADMOVIL_STORE_FILE`, `MADMOVIL_STORE_PASSWORD`, `MADMOVIL_KEY_ALIAS`,
`MADMOVIL_KEY_PASSWORD`) or, if missing, from a `keystore.properties` file in
the project root (ignored by git). Without them the release is built
unsigned.

</details>

## Tech stack

| | |
|---|---|
| Language | Kotlin 2.2, coroutines |
| UI | Android Views + ViewBinding, Material 3 (DayNight), own palette from `#8A4A2B` |
| Network | [OkHttp](https://square.github.io/okhttp/) 5 + kotlinx.serialization |
| Maps | [MapLibre Native](https://maplibre.org/) 13 (OpenGL ES), PMTiles from `tiles.madmovil.es` |
| Location | Android's `LocationManager` (no Play Services) |
| Target | minSdk 24 · targetSdk 36 · Java 17 |

No Jetpack Compose, no Retrofit, no Room and no DI framework: the classic
View toolkit and a short, closed list of libraries keep the app light on older
phones.

## Related projects

| | |
|---|---|
| [madmovil_server](https://github.com/ZiraCode/madmovil_server) | The open API behind MadMovil (Cloudflare Workers) |
| [madmovil_web](https://github.com/ZiraCode/madmovil_web) | The website, [madmovil.es](https://www.madmovil.es) |

## Development

MadMovil for Android was built by a small human–AI team:

| Role | Who |
|---|---|
| Project lead | [ZiraCode](https://ziracode.github.io) |
| Developer | **Claude** (Anthropic) |

ZiraCode set the goals and the design decisions and tested the app on real
phones, and **100% of the code was written by Claude**. The API and the
website it uses were built separately (see their repositories).

## License

Released under the [MIT License](LICENSE). The transport data (EMT, CRTM,
Renfe) belongs to its owners and reaches the app through the
[MadMovil API](https://github.com/ZiraCode/madmovil_server). Map data ©
OpenStreetMap contributors, basemap by Protomaps. Main dependencies: OkHttp, MapLibre Native and
AndroidX (Apache-2.0 or BSD-2-Clause); icons from Material Symbols (Apache-2.0).

---

<div align="center">
<sub>Made by <a href="https://ziracode.github.io">ZiraCode</a></sub>
</div>
