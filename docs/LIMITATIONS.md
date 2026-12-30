# Known limitations

**Reading documents**
- Accuracy depends on the photo. Handwriting is mostly not recognised. No accuracy figure is claimed.
- The parser knows common Indian laboratory layouts. Unusual tables may lose lines; the AI finds some of them, and missing values can be added by hand.
- Scans with Hindi print can be read when the option in Settings is on. The interface is English only.

**Not tested**
- **On a physical phone.** All tests ran on one x86_64 emulator with Android 17. That includes the camera, fingerprint, StrongBox and the behaviour of power saving.
- **Arnav AI on a phone.** The smaller model ran in the app on the emulator, on its processor: it answered questions and read documents, also in the shrunk build. Most checks ran the same model on a PC for speed. Speed, heat, battery use and the graphics chip of real phones are unknown.
- **The larger model** in everyday use. Most checks were made with the smaller one.
- **Android 14, 15 and 16.** The app is built to run there, but was only started on 17.
- TalkBack by a person who relies on it. Automatic checks cover names and sizes of touch targets on the main screens only.

**Arnav AI**
- It is a name for the Gemma 4 models with the checks of this app around them. No model was trained for it.
- It is a small model. It can misunderstand a question, overlook a record or connect two true facts wrongly. Numbers, sources and the words "above", "below" and "within" are checked; other wording is not.
- It sees the records that fit the question, not everything at once. Very broad questions get partial answers.
- It answers in English and says nothing about results you have not confirmed.
- Answers took 5 to 45 seconds on the PC and 42 to 67 seconds on the emulator. A phone may be slower or faster.

**By design**
- Without Arnav AI there are no answers and no summaries. Search, charts and records work as before.
- No sync between phones. Move records with a backup file; restoring can merge.
- The app lock is not part of the encryption (see the [threat model](THREAT_MODEL.md)).
- Android 14 or newer. Release files are for 64-bit ARM phones.
- Search matches words, their beginnings, common synonyms and near misspellings. It does not search by meaning.
- FHIR export follows R4 resource shapes but was not checked with an official validator.
- ABHA numbers are only stored. There is no connection to ABDM.
- Vaccination dates are entered by you. The app contains no schedule.
- Reminders help with organising. Phone makers may delay them.
