# Evaluation

All numbers were measured on 18 December 2026 with HBO Max 22.2.0.77 in German, on a Fire TV Stick 4K (first generation).

## Text recognition and matching

190 covers were cut from HBO Max screenshots and labelled by hand with their TMDB entry. Covers without a catalog title are not counted.

- **Tuning set:** 87 covers from the film page. The thresholds were chosen on these.
- **Control set:** 103 covers, mostly from the series page. No threshold was chosen on these, but later bug fixes were checked against them.

| Set | Stage | Right | Wrong | Guess right | Guess wrong | No rating |
|---|---|---|---|---|---|---|
| Tuning | ML Kit | 72 | 0 | 1 | 0 | 14 |
| Tuning | ML Kit, then RapidOCR | 79 | 0 | 1 | 1 | 6 |
| Control | ML Kit | 82 | 0 | 1 | 1 | 19 |
| Control | ML Kit, then RapidOCR | 92 | 0 | 2 | 1 | 8 |

A guess is a title shared by several films or series. The app marks it with its year. Both wrong guesses are covers where HBO Max offers two versions and shows the older one: *Charlie und die Schokoladenfabrik* (1971) and *Gossip Girl* (2007).

ML Kit ran on the stick. RapidOCR ran on a PC with the same PP-OCRv4 models.

The recorded recognition results and labels are in `app/src/test/resources`. `MatcherTest` replays them with every build and fails if ML Kit leads to a single wrong rating.

## Gemini

62 covers were sent to `gemini-3.1-flash-lite`: covers the two recognisers left open, covers with a shared title and 30 covers they had read correctly.

| Covers | Number | Right | Wrong | No match |
|---|---|---|---|---|
| Not readable for either recogniser | 19 | 18 | 0 | 1 |
| Title shared by several films or series | 7 | 7 | 0 | 0 |
| Not in the HBO Max catalog | 6 | 0 | 0 | 6 (correct) |
| Control, already read correctly | 30 | 27 | 1 | 2 |

The wrong answer is *4 Blocks Zero*, a new series that Gemini took for *4 Blocks* (2017). The text recognisers read this cover, so the app does not ask Gemini about it.

The rule that matches Gemini's answers to the catalog was developed on the same 62 covers. Results on new covers may be slightly worse.

The median answer time was 1.0 s from a PC, and 90 % of the answers took less than 2.2 s. The first live request on the stick took 3.4 s. One cover uses about 1,170 input and 50 output tokens.

To score the stored answers again:

```powershell
python eval/dump_catalog.py    # needs the TMDB key in .env
python eval/gemini_eval.py
```

The catalog changes over time, so the result can differ from the table.

## Speed on the stick

Time until the rating appears, counted from the moment a new row gets the focus:

| Cover | Time |
|---|---|
| Already known or preloaded | 0.1 s |
| First cover read with ML Kit | 0.9 s |
| Whole row read with ML Kit | 2.0 s |
| Cover that needs RapidOCR | about 3.5 s |

Covers that need Gemini take a few seconds longer.
