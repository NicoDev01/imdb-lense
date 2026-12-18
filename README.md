<h1 align="center">IMDb Lense</h1>

<p align="center">IMDb ratings on the covers in HBO Max, right on the Fire TV Stick</p>

<p align="center">
  <img src="docs/images/film-row.jpg" alt="HBO Max on a TV. The covers in the focused row carry their IMDb ratings: 7.1, 8.0, 7.3, 7.5 and 5.9." width="900">
</p>

<p align="center">
  <a href="https://github.com/NicoDev01/imdb-lense/actions/workflows/build.yml"><img src="https://github.com/NicoDev01/imdb-lense/actions/workflows/build.yml/badge.svg" alt="Build"></a>
  <img src="https://img.shields.io/badge/Fire%20OS-6-ff9900" alt="Fire OS 6">
  <img src="https://img.shields.io/badge/Java-Android%20API%2025-3ddc84" alt="Java, Android API 25">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-blue" alt="MIT license"></a>
</p>

IMDb Lense shows IMDb ratings on the covers in the HBO Max app while you browse with the remote. It runs entirely on an Amazon Fire TV Stick, with no computer or phone involved.

HBO Max shows no IMDb ratings and gives other apps no access to its interface: the whole screen is one drawing surface without readable elements. The app therefore looks at the picture. It finds the covers on the screen, reads the titles, looks up the ratings and draws them on top.

## What you see

<img src="docs/images/green-and-grey.jpg" alt="Row with the ratings 8.3, 7.9, 7.6 and 8.4 in green and 6.3 in grey." width="900">

| On the cover | Meaning |
|---|---|
| Green number | IMDb rating of 7.0 or higher |
| Grey number | Rating below 7.0 |
| Number with a year | Several films share this title and the app picked the newest one |
| Shimmering placeholder | The cover is still being read |
| Nothing | No reliable match. The app prefers no rating to a wrong one |

Covers the app already knows get their rating as soon as they appear, even after a restart. During playback and in other apps the overlay disappears and screen reading pauses.

## How it works

```mermaid
flowchart LR
    A[Screen capture] --> B[Find the covers<br>in the focused row]
    B --> C{Cover<br>known?}
    C -- yes --> H[Draw badge]
    C -- no --> D[ML Kit OCR]
    D -- no title --> E[RapidOCR]
    E -- no title --> F[Gemini]
    D -- several films --> F
    E -- several films --> F
    D -- title --> G[IMDb rating]
    E -- title --> G
    F -- title --> G
    G --> H
```

Each stage only gets the covers the previous one could not settle. Two text recognisers run on the stick and read most titles. Gemini is asked only about covers with a drawn logo instead of readable text, and about films that share a title. Every title has to be in the current HBO Max catalog for Germany, otherwise it is discarded.

<p>
  <img src="docs/images/logo-cover.jpg" alt="The Dune cover, first with a placeholder, then with the rating 8.0." width="420">
</p>

Neither text recogniser can read the drawn *Dune* logo. The placeholder stays until Gemini has named the film.

[docs/architecture.md](docs/architecture.md) describes the stages, the caches and the threads.

## Accuracy

Measured on 190 covers from real HBO Max screenshots, with the text recognisers alone:

| Covers | Right | Wrong | Guess with year | No rating |
|---|---|---|---|---|
| Films, used for tuning (87) | 79 | 0 | 2 (1 right) | 6 |
| Mostly series, control set (103) | 92 | 0 | 3 (2 right) | 8 |

Gemini then named 18 of 19 covers that neither recogniser could read, and all 7 films with a shared title. [docs/evaluation.md](docs/evaluation.md) has the method, the timings and the limits of these numbers.

## Requirements

- Fire TV Stick with **Fire OS 6** and 1080p output. Developed and tested on the Fire TV Stick 4K, first generation (AFTMM). Newer Fire OS versions block the type of overlay window the app uses.
- HBO Max for Germany. The layout was measured on version 22.2.0.77.
- JDK 17 or newer and the Android SDK with platform 35 and platform tools
- API keys:

| Service | Used for | Required |
|---|---|---|
| [TMDB](https://www.themoviedb.org/settings/api) | HBO Max catalog and IMDb IDs | yes |
| [OMDb](https://www.omdbapi.com/apikey.aspx) | IMDb ratings | yes |
| [Gemini](https://aistudio.google.com/apikey) | Covers the text recognisers cannot settle | no |

## Installation

1. On the Fire TV, turn on **ADB debugging** in the developer options and note the IP address of the stick.
2. Clone the repository and create the key file.

   ```powershell
   git clone https://github.com/NicoDev01/imdb-lense.git
   cd imdb-lense
   Copy-Item .env.example .env
   ```

3. Enter your keys in `.env`.
4. Build, install and set up the app. Confirm the debugging prompt on the TV the first time.

   ```powershell
   ./scripts/install.ps1 -Device 192.168.1.50
   ```

5. Open **Lense direkt** on the Fire TV and select **Erkennung starten**. The app opens HBO Max and starts reading.

To stop the app, open it again and select **Einblendung beenden**. It has to be started again after the stick restarts.

The script works in Windows PowerShell and in PowerShell 7 on macOS and Linux. It grants the app the overlay and usage access permissions through ADB and copies the keys into the app's private storage. The keys never become part of the APK.

## API usage

The app is built to stay within the free quotas.

| Service | Requests | Cap in the app |
|---|---|---|
| TMDB | About 80 once a week for the catalog, plus one per new title | none |
| OMDb | One per title, then stored | 900 in 24 hours |
| Gemini | One per cover that needs it, then stored | 400 in 24 hours |

Screenshots stay on the stick. TMDB and OMDb receive titles and IDs, Gemini receives the image of the single cover in question. Without a Gemini key no image leaves the device.

## Development

```powershell
./gradlew testDebugUnitTest    # unit tests, no device needed
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
```

The matching tests replay recorded text recognition results against a recorded catalog. The layout tests need a set of HBO Max screenshots in `eval/screens`. The set is not in the repository, and without it these tests are skipped.

To follow the app on the device:

```powershell
adb logcat -s LenseDirect
```

```
app/        Android app (Java, no UI framework)
docs/       Architecture and evaluation
eval/       Scripts and data behind the Gemini measurement
scripts/    Installation on the Fire TV
```

[CONTRIBUTING.md](CONTRIBUTING.md) explains how to report bugs and send changes.

## Limits

- The catalog is fixed to Germany and the layout to the German HBO Max app. A redesign of HBO Max means measuring the layout again.
- Ratings are stored once and not refreshed.
- If HBO Max offers two versions of the same title, the app can pick the wrong one when Gemini is not available.
- Other streaming apps are not supported yet.

## License and credits

The code is released under the [MIT license](LICENSE). [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) lists the bundled models and libraries.

This product uses the TMDB API but is not endorsed or certified by TMDB. Streaming availability comes from JustWatch through TMDB. Ratings are retrieved through OMDb. This is an independent hobby project and not affiliated with IMDb, Amazon, HBO Max or Warner Bros. Discovery.
