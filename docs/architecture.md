# Architecture

The app consists of one screen to start it and one foreground service that does the work. All classes are in `app/src/main/java/de/imdblense/direct`.

| Class | Task |
|---|---|
| `MainActivity` | Asks for screen capture, starts and stops the service |
| `ScanService` | Receives frames, schedules the reading stages, keeps the known covers |
| `Grid` | Finds the focused row and its covers, computes cover signatures |
| `Matcher` | Matches recognised text or a Gemini answer against the catalog |
| `Titles` | Title candidates from text lines, used when no catalog is available |
| `Catalog` | Titles on HBO Max Germany, indexed by normalised title |
| `Lookup` | All network access: TMDB, OMDb, Gemini, with quotas and stored results |
| `Vision` | Request and answer format for Gemini |
| `Rapid` | The single RapidOCR engine of the process |
| `Covers` | Known covers on disk |
| `Badges` | The overlay: badges, placeholders and their animation |
| `EvalActivity` | Measurement tool: runs detection and text recognition on screenshots |

## From frame to badge

1. **Capture.** `MediaProjection` mirrors the screen at 1920 × 1080. The service looks at most every 130 ms, and only while HBO Max is in the foreground. If it finds no row of covers for three seconds, for example during playback, it disconnects the mirror and checks again every 600 ms.
2. **Layout.** The frame is scaled to 1280 × 720. `Grid` looks for the white focus frame around the selected cover and derives the rest of the row from the cover's size and the fixed gap of 40 pixels. This works for every tile size without a list of layouts.
3. **Recognition of known covers.** Each cover is reduced to a signature of 12 × 16 colour points. If a stored signature matches, the rating is shown immediately, also while the row is still moving.
4. **Reading.** Once the row has been still for 210 ms, the unknown covers are cut out of the full-resolution frame and read in the stages below.
5. **Rating.** The catalog entry leads to the IMDb ID (TMDB) and the rating (OMDb).

## Reading stages

| Stage | Runs | When |
|---|---|---|
| ML Kit | on the stick | every unknown cover |
| RapidOCR (PP-OCRv4) | on the stick, about 1.6 s per cover | ML Kit found no catalog title |
| Gemini 3.1 Flash-Lite | in the cloud | still no title, or several films share it |

RapidOCR reads more stylised titles than ML Kit but is slower, so it only gets what ML Kit leaves over. Gemini returns the title, original title, year and type as structured JSON. The app sends a cover to Gemini only if it is still on the screen at that moment.

### Matching

`Matcher` compares the recognised text with all catalog titles and tolerates reading errors. A title has to reach a minimum similarity and a clear lead over the second best. A rare title does not win against a much better known one that is nearly as similar.

Covers with text that fits several titles, such as the films called *Batman*, follow these rules:

1. If one title has more than ten times the votes of every other, it wins.
2. Otherwise Gemini names the version, including its year. The highlighted icon in HBO's side menu tells whether the page lists films or series, and this goes into the request.
3. Without an answer from Gemini, the app shows the newest version of the page's type together with its year.

An answer from Gemini counts only if the title is in the catalog. If just the part before a colon matches, the year has to match as well, within one year. This keeps *Supergirl: Woman of Tomorrow* (2026) equal to the catalog entry *Supergirl*, while the documentary *Faking It: Andrew Tate* does not become the 2014 series *Faking It*.

## Preloading

The rows above and below the focused one are half visible. While the row is still, the app reads these covers with ML Kit at the lowest priority. It remembers the visible strip of each cover and recognises it when the row gets the focus. Preloading does not use RapidOCR or Gemini.

## Threads

| Thread | Work |
|---|---|
| Main | Overlay |
| `frames` | Frame analysis, about 38 ms per frame, and all shared state about covers |
| `worker` | Text recognition, one cover at a time, ordered by priority |
| `net` (3) | Network requests |

Text recognition is deliberately sequential. Running both recognisers at the same time slowed ML Kit to 2.9 s per cover on the stick. The priority queue works through the focused row first, then RapidOCR, then preloading.

## Stored data

| Data | Kept |
|---|---|
| Catalog (`hbo.json`) | Reloaded after 7 days |
| Cover signature and rating (`covers.bin`) | Permanently |
| IMDb ID and rating per title | Permanently |
| Cover that Gemini could not place in the catalog | Permanently, so it is not sent again |
| Cover without a readable title | 6 hours |
| Failed reading or missing rating | 10 minutes, then the cover is read again |

The quotas for OMDb (900) and Gemini (400) count the requests of the last 24 hours and survive a restart. If a service answers with status 401, 403 or 429, the app pauses its requests for an hour.
