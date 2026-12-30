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
| `OtherTest` | 30 | Encryption, backup format, dates, money, search queries, dose plans across time zones and clock changes, page finder |
| `VaultTest` | 7 | Nothing readable on disk, database closed without key, altered files refused, PIN delays, a locked person stays hidden, complete deletion |
| `PipelineTest` | 7 | PDF and photo to confirmed result with real OCR, duplicates, damaged and foreign files, a 24-page PDF, exports, search in papers |
| `BackupTest` | 4 | Full restore, wrong password and damage, merging, one person alone |
| `RemindersTest` | 5 | Alarm set and removed, snooze, names hidden, stock, visits |
| `ScreensTest` | 10 | Every tab and place under More, names and sizes of touch targets, restart, rotation, 200 % print, no network, lock, undo |

`PrivateLayouts` is a local aid. It is skipped unless `HV_PRIVATE_LAYOUTS` points to a folder outside the repository.

**Test the shrunk build by hand before each release.** The tests run on the debug build, and code shrinking once removed parts that ML Kit creates by name: text recognition failed without any message in the release build alone.

```
./gradlew :app:assembleStaging     # the release build for an emulator
adb install -r app/build/outputs/apk/staging/app-staging.apk
adb shell am broadcast -a io.github.arnavdugad.healthvault.TOOLS -p io.github.arnavdugad.healthvault.staging --es do ocr
adb logcat -d -s System.out        # should say: read “Haemoglobin 12.4 g/dL”
```

`--es do sample` loads the invented family, `fill` adds 1,000 documents and 5,000 results, `search` times ten questions.

## Measurements

Shrunk build, x86_64 emulator with Android 17 and 4 GB of memory on a Windows PC, 30 December 2026. **These are not phone figures.** Use them to notice when something gets slower.

| What | Result |
|---|---|
| Cold start, sample family | median 797 ms (749 to 817, 5 runs) |
| Cold start, 1,000 more documents | median 755 ms (742 to 809, 5 runs) |
| Search among 1,011 documents and about 5,050 results | 4 to 68 ms, by question (median of 9 runs each) |
| Fast scrolling through that list | 368 frames, median 21 ms, 10 % janky |
| Importing, reading and filing 11 short PDFs | 20 s |
| Restoring 6,200 records from a backup | under 7 s |
