# Development progress

Last updated: 30 December 2026

## Done

- [x] Project, encrypted database and files, key handling
- [x] Scanner, import, text recognition, lab parser, confirmation
- [x] All 30 screens of the specification, connected
- [x] Reminders, widgets, exports, backup and restore
- [x] Invented family for trying out and testing
- [x] Unit tests, device tests, lint without errors
- [x] Look checked in light, dark, tablet size and 200 % print
- [x] Shrunk build walked through by hand
- [x] Measurements on the emulator
- [x] Documents
- [x] Version 1.1.0: AI on the phone (Gemma 4) for reading, answers and summaries; better reading of units; database version 2
- [x] Version 1.2.0: talking with the AI, health story, body map, charts inside answers, rings for the family, sync between two phones; database version 3

## Decisions by the owner

- The interface is English only (30 December 2026).
- Android 14 or newer.
- Public repository, updates through GitHub releases.
- The AI is called "Arnav AI".
- Only the AI answers questions and writes summaries. No rule-based answers.
- Where a model is set up, it does as much of the reading as possible. The user still confirms.

## Open

- [ ] Trial on a physical phone: camera, fingerprint, reminders under power saving
- [ ] Android 14 to 16
- [ ] Talking with real speech, and a sync between two real phones
- [ ] The AI on a real phone: speed, heat, graphics chip, the larger model
- [x] Update from one published version to the next: 1.0.0 to 1.0.1, 1.0.1 to 1.1.0 and 1.1.0 to 1.2.0 on the emulator, records kept

## Bugs worth remembering

- Raw page text found by search led unconfirmed values around the confirmation. `Librarian` leaves out pages of reports with open results.
- A background reading held the model while a question waited. Quiet work now gives way at once.
- WorkManager may take any job number. It has a range of its own, apart from the download of the model.
- Text recognition failed silently in shrunk builds, because ML Kit creates its parts by name. See `proguard-rules.pro` and `docs/TESTING.md`.
- SQLCipher stretched the random key like a password. The raw form halved the start time.
- Temporary files need a prefix of at least three letters, or every PDF import fails.
- "Both of these values are within their limits" named no record, so nothing checked it, and it was false. `AnswerCheck` now holds such sentences against the records spoken of just before.
