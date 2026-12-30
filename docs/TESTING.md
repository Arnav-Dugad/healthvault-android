# Testing and measurements

All test data is invented. Real medical documents never belong in this repository.

## Running

```
./gradlew :core:test                       # seconds, no device
./gradlew :app:lintDebug
./gradlew :app:connectedDebugAndroidTest   # needs an emulator; wipes the debug app's data
```

| Tests | Count | Cover |
|---|---|---|
| `LabTest` | 19 | Lab parser on invented layouts, ranges, units, misread characters, hostile input |
| `OtherTest` | 28 | Encryption, backup format, dates, money, search queries, dose plans across time zones and clock changes, page finder |
| `AiTest` | 60 | Checks on the model's text: numbers, sources, range words, sentences like "both are within the range", advice; reading of documents and results; dose patterns |
| `LinkTest` | 17 | Encrypted line between two phones: messages of every length, a phone without the code, changed bytes, an early end, only addresses at home; better and worse against the printed range; units and dates as words; goodbyes; which organ a test belongs to |
| `VaultTest` | 7 | Nothing readable on disk, database closed without key, altered files refused, PIN delays, a locked person stays hidden, complete deletion |
| `PipelineTest` | 7 | PDF and photo to confirmed result with real OCR, duplicates, damaged and foreign files, a 24-page PDF, exports, search in papers |
| `BackupTest` | 4 | Full restore, wrong password and damage, merging, one person alone |
| `RemindersTest` | 5 | Alarm set and removed, snooze, names hidden, stock, visits |
| `MindTest` | 7 | Migration, nothing without a model, second reading, correction, only confirmed and visible records, questions before reading, outdated summaries |
| `SyncTest` | 9 | Two databases over a real encrypted socket: equal afterwards, newer version wins, deletions stay, one person entered twice, namesakes, only chosen people, doses and stock, a refusal, a locked person neither named nor sent |
| `VoiceTest` | 6 | With a pretend voice: sentences marked while spoken, stopping, no voice, no permission; reading a sync code that is askew and small; what the family rings count |
| `ScreensTest` | 15 | Every tab and place under More, names and sizes of touch targets, restart, rotation, 200 % print, no network, lock, undo, a conversation, the body map, one person's day, a health story |

`PrivateLayouts` is a local aid. It is skipped unless `HV_PRIVATE_LAYOUTS` points to a folder outside the repository.

## Trying the AI without a phone

An emulator with 4 GB runs the smaller model only slowly, and the app does not offer the download below about 6 GB. In debug builds, `--es do noai` lifts that limit, or a program on the PC can run it and answer the app. Use it with the invented family only.

```
pip install litert-lm
python tools/model_bridge.py gemma-4-E2B-it.litertlm
adb reverse tcp:8765 tcp:8765
adb shell am broadcast -a io.github.arnavdugad.healthvault.TOOLS -p io.github.arnavdugad.healthvault.debug --es do bridge
adb shell "am broadcast -a io.github.arnavdugad.healthvault.TOOLS -p io.github.arnavdugad.healthvault.debug --es do ask --es q 'Is my thyroid ok?' --es records y"
```

The last line prints the records the model was given, sentences that were removed and why, and the answer. After a change to a prompt or to `Librarian`, ask about ten different questions, including some without an answer and some that ask for treatment.

## Trying a sync on one computer

The debug and the staging build install side by side, so one emulator can play both phones. Start it with `-camera-back virtualscene`.

1. Load the sample family in one copy and open **More › Sync with another phone › Show a code**.
2. Save a screenshot of the code as a picture and hang it in the virtual room: `adb emu virtualscene-image wall <file>`. Use a new file name for every new code; the emulator remembers the old picture.
3. In the other copy, scan it, with the virtual camera turned towards the wall. Android may freeze the copy in the background: `adb shell am unfreeze <package>`.

## Before a release

**Test the shrunk build by hand before each release.** The tests run on the debug build, and code shrinking once removed parts that ML Kit creates by name: text recognition failed without any message in the release build alone.

```
./gradlew :app:assembleStaging     # the release build for an emulator
adb install -r app/build/outputs/apk/staging/app-staging.apk
adb shell am broadcast -a io.github.arnavdugad.healthvault.TOOLS -p io.github.arnavdugad.healthvault.staging --es do ocr
adb logcat -d -s System.out        # should say: read “Haemoglobin 12.4 g/dL”
```

`--es do hear --es q 'first question|second question'` replaces the microphone by those sentences, so that a conversation can be tried without speaking.

`--es do sample` loads the invented family, `fill` adds 1,000 documents and 5,000 results, `search` times ten questions.

## Measurements

Shrunk build, x86_64 emulator with Android 17 and 4 GB of memory on a Windows PC, 30 December 2026. **The times are not phone figures.** Use them to notice when something gets slower.

Reading was measured with a private set of real reports that stays outside the repository. Text of 325 printed results, once as recognised from clean pages and once from simulated photos:

| | Found | Value, unit and range all right | Wrong value without a warning |
|---|---|---|---|
| Clean pages | 321 | 313 | 0 |
| Simulated photos | 313 | 306 | 0 |

Speed, version 1.0.1:

| What | Result |
|---|---|
| Cold start, sample family | median 797 ms (749 to 817, 5 runs) |
| Cold start, 1,000 more documents | median 755 ms (742 to 809, 5 runs) |
| Search among 1,011 documents and about 5,050 results | 4 to 68 ms, by question (median of 9 runs each) |
| Fast scrolling through that list | 368 frames, median 21 ms, 10 % janky |
| Importing, reading and filing 11 short PDFs | 20 s |
| Restoring 6,200 records from a backup | under 7 s |
