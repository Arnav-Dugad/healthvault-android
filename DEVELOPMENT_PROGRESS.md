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

## Decisions by the owner

- The interface is English only (30 December 2026).
- Android 14 or newer.
- Public repository, updates through GitHub releases.

## Open

- [ ] Trial on a physical phone: camera, fingerprint, reminders under power saving
- [ ] Android 14 to 16
- [ ] Optional language model on a phone with enough memory
- [x] Update from one published version to the next: 0.9.9 to 1.0.0 on the emulator, records kept

## Bugs worth remembering

- Text recognition failed silently in shrunk builds, because ML Kit creates its parts by name. See `proguard-rules.pro` and `docs/TESTING.md`.
- SQLCipher stretched the random key like a password. The raw form halved the start time.
- Temporary files need a prefix of at least three letters, or every PDF import fails.
