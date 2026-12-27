# Third-party components

The following files are included in the Android app; their licence texts are
also bundled in the APK under `assets/`.

* **Avro Phonetic grammar**: `android/app/src/main/assets/avro/AvroPhonetic.json`
  is from [OpenBangla/rupantor-rs](https://github.com/OpenBangla/rupantor-rs)
  commit `92902e31fe43a385df25d66e05437b74069dbd06`, MPL-2.0. The generated
  `AvroPhonetic.tsv` is a mechanical conversion of that same grammar; regenerate
  it with `scripts/build_avro_rules.py`. The original JSON, MPL licence and
  upstream notice are retained in `assets/avro/`. The test corpus in
  `test/keyboard/data/` is also derived from rupantor's MPL-2.0 tests; see its
  notice and the bundled MPL licence.
* **Phonetic rule interpreter**: `PhoneticEngine.kt` is adapted (package name,
  attribution and documentation) from [Jolpai Keyboard](https://github.com/Yeamin-Talukder/jolpai-keyboard)
  commit `77661ce32dd5c22b9ee2cca35fbd9f568b985857`, Apache-2.0. Its licence
  is `assets/licenses/Jolpai-APACHE-2.0.txt`.
* **Offline word lists**: `assets/dictionaries/words_en.txt` and `words_bn.txt`
  are from [OpenRidmik](https://github.com/devfahim00/OpenRidmik) commit
  `a992eb1fbfed329e52f6cbb0c9b6e77f45bc1c63`, MIT, copyright (c) 2026
  devfahim00. The unmodified MIT licence is `assets/licenses/OpenRidmik-MIT.txt`.
  Upstream describes its dictionaries as independent; their underlying sources
  have not been independently verified here and need review before distribution.
  Suggestions follow the supplied list order, not a verified frequency ranking.

No keyboard input or learned personal data is included in these word lists.

* **Unicode Emoji 17.0 data**: `assets/emoji/catalog.tsv` contains the 3,944
  fully-qualified sequences and names from Unicode's `emoji-test.txt`, in CLDR
  order. `assets/emoji/SOURCE.txt` records the versioned source URL and SHA-256;
  regenerate with `scripts/build_emoji_catalog.py`. Copyright © 2025 Unicode,
  Inc.; the Unicode-3.0 license is bundled in `assets/licenses/Unicode-3.0.txt`.
* **Emoji rendering**: AndroidX Emoji2 1.7.0 (Apache-2.0) and its bundled Noto
  Color Emoji compatibility font (SIL Open Font License 1.1) provide offline
  rendering. The font license is bundled at `assets/licenses/NotoEmoji-OFL.txt`;
  dependency license notices are retained in the packaged artifacts.
* **Starter conversations**: `assets/dictionaries/conversations.txt` is original
  project-authored data. It is a small conversational
  backoff model, not a measured population-frequency corpus or user history.
* **Tatoeba**: `assets/dictionaries/context_{bn,en}.tsv` contains aggregate
  word and continuation counts from a filtered [Tatoeba](https://tatoeba.org/)
  snapshot under [CC BY 2.0 France](https://creativecommons.org/licenses/by/2.0/fr/).
  Source exports, contributor attribution and checksums are recorded in
  `assets/licenses/Tatoeba-CC-BY-2.0-FR.txt`. Rebuild with
  `scripts/build_prediction_model.py <exports-directory>`.

* **Hind Siliguri**: the Regular/Medium/SemiBold/Bold fonts in
  `android/app/src/main/res/font/` are distributed under the SIL Open Font
  License 1.1. The bundled notice is `assets/licenses/HindSiliguri-OFL.txt`.
* **Gradle wrapper**: `gradlew`, `gradlew.bat` and
  `gradle/wrapper/gradle-wrapper.jar` come from Gradle v8.13.0, Apache-2.0.
  The distribution checksum is pinned in `gradle-wrapper.properties`.
