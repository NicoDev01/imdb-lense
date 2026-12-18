# Contributing

Bug reports and pull requests are welcome.

- **Wrong or missing rating:** open an issue with the title, a screenshot of the row and the output of `adb logcat -d -s LenseDirect`.
- **Code changes:** run `./gradlew testDebugUnitTest assembleDebug` before opening a pull request. GitHub Actions runs the same command.
- **Changes to the matching:** `MatcherTest` replays the recorded covers and fails on a wrong rating from ML Kit. Please add a test for the case you are fixing.
- **Another streaming app or country:** open an issue first. Layout and catalog are currently fixed to HBO Max in Germany, see [docs/architecture.md](docs/architecture.md).

Keep API keys in `.env`. Git ignores this file.
