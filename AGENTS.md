# Working on HealthVault

Read `DEVELOPMENT_PROGRESS.md` first, and update it when you finish something.

## Never

- Commit real medical data, in any form: files, names, values, screenshots or test cases. Use invented data only.
- Commit keys, passwords or `keystore.properties`. The release key is outside the repository.
- Send anything from the records to a network, or log it. The one exception is a sync the user starts on two phones, which goes through `Link` and only to addresses inside a home network.
- Use a speech recogniser or a voice that needs a network, or fall back to one without saying so.
- Add analytics, ads, paid services, accounts or crash reporting.
- Show a value, range or chart point that the user has not confirmed. Never invent a range.
- Write text that diagnoses, prescribes or recommends treatment.
- Answer a question or write a summary with fixed rules. Only the model on the phone does that, by the owner's decision. Without a model, the app offers to set one up.
- Show the model's text as final before `AnswerCheck` or `InsightReader` has been over it, or give the model an unconfirmed value.
- Add Hindi, or any other language, to the interface. It is English only by the owner's decision. Reading Hindi print in documents may stay.
- Add a destructive database fallback.

## Conventions

- In the interface the AI is called "Arnav AI". The model behind it is named where the user chooses it and under licences.
- `minSdk` is 34. Do not add code for older versions.
- Logic without Android goes into `:core`, with a test.
- Write texts as `tr("Text %s", x)`, `ctx.tr("…")`, `trn("%d day", "%d days", n)`, then run `python tools/strings.py`. It fills `strings.xml` and rewrites the calls. A percent sign goes into the argument, never next to a placeholder.
- Screens use the components in `ui/components` (`Screen`, `Group`, `Item`, `Panel`, `Note`, `Sheet`). A row with a value on the right uses `Beside`, so it survives large print.
- Errors inside a sheet are shown in the sheet, because it covers the message line.
- A list that syncs needs `updatedAt` set on every save and a deletion mark in `HealthDb.TRIGGERS`. What two phones do with a record is decided in `SyncRules`, with a test.
- Animations that never end use the infinite-transition API. Others make the device tests wait for ever.
- Sums, counts and trends are worked out in `Librarian` and handed to the model as text. It is not asked to calculate.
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
