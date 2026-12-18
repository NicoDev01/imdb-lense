# Third-party components

The MIT license of this repository does not cover the following components.

## Included in this repository

| Component | Files | License |
|---|---|---|
| [PP-OCRv4 models](https://github.com/PaddlePaddle/PaddleOCR) by PaddlePaddle, converted to ONNX by [RapidOCR](https://github.com/RapidAI/RapidOCR) | `app/src/main/assets/*.onnx` | [Apache 2.0](licenses/Apache-2.0.txt) |
| [Gradle Wrapper](https://github.com/gradle/gradle) | `gradlew`, `gradlew.bat`, `gradle/wrapper` | [Apache 2.0](licenses/Apache-2.0.txt) |

The models were taken unchanged from the Python package `rapidocr-onnxruntime` 1.4.4. The files carry PP-OCRv3 names because the Android library looks them up under these names.

`app/src/test/resources/hbo_list.json` contains title data from [TMDB](https://www.themoviedb.org/), and the availability data comes from JustWatch.

The screenshots in `docs/images` show HBO Max. The film artwork in them belongs to its respective owners.

## Downloaded during the build

| Component | License |
|---|---|
| [RapidOcrAndroidOnnx](https://github.com/RapidAI/RapidOcrAndroidOnnx) 1.3.0, including ONNX Runtime and OpenCV | Apache 2.0 (ONNX Runtime: MIT) |
| [ML Kit Text Recognition](https://developers.google.com/ml-kit/terms) 16.0.1 | ML Kit Terms of Service |
| [Kotlin standard library](https://github.com/JetBrains/kotlin) 1.9.24 | Apache 2.0 |
| [JUnit](https://junit.org/junit4/) 4.13.2, tests only | EPL 1.0 |
| [JSON-java](https://github.com/stleary/JSON-java), tests only | Public domain |
