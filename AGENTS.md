# Working on HealthVault

Read `DEVELOPMENT_PROGRESS.md` first, and update it when you finish something.

## Never

- Commit real medical data, in any form: files, names, values, screenshots or test cases. Use invented data only.
- Commit keys, passwords or `keystore.properties`. The release key is outside the repository.
- Send anything from the records to a network, or log it.
- Add analytics, ads, paid services, accounts or crash reporting.
- Show a value, range or chart point that the user has not confirmed. Never invent a range.
- Write text that diagnoses, prescribes or recommends treatment.
- Add Hindi, or any other language, to the interface. It is English only by the owner's decision. Reading Hindi print in documents may stay.
- Add a destructive database fallback.

## Conventions

- `minSdk` is 34. Do not add code for older versions.
- Logic without Android goes into `:core`, with a test.
- Write texts as `tr("Text %s", x)`, `ctx.tr("…")`, `trn("%d day", "%d days", n)`, then run `python tools/strings.py`. It fills `strings.xml` and rewrites the calls.
- Screens use the components in `ui/components` (`Screen`, `Group`, `Item`, `Panel`, `Note`, `Sheet`). A row with a value on the right uses `Beside`, so it survives large print.
- Errors inside a sheet are shown in the sheet, because it covers the message line.
- Colour never carries meaning alone. Touch targets are at least 48 dp and have a name.

## Before saying it is done

1. `./gradlew :core:test :app:lintDebug :app:assembleDebug`
2. The device tests, on an emulator you started yourself.
3. Look at the changed screens in light, dark and 200 % print.
4. Before a release, run the shrunk build as described in `docs/TESTING.md`.

Report only results you have seen.

## Releasing

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`.
2. `./gradlew :app:assembleRelease`, and check the signature with `apksigner verify --print-certs`.
3. Create a GitHub release with the tag `vX.Y.Z` and one `.apk`. The app reads its notes and the SHA-256 that GitHub computes.
