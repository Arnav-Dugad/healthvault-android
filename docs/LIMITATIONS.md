# Known limitations

**Reading documents**
- Accuracy depends on the photo. Handwriting is mostly not recognised. No accuracy figure is claimed.
- The parser knows common Indian laboratory layouts. Unusual tables may lose lines; missing values can be added by hand.
- Scans with Hindi print can be read when the option in Settings is on. The interface is English only.

**Not tested**
- **On a physical phone.** All tests ran on one x86_64 emulator with Android 17. That includes the camera, fingerprint, StrongBox and the behaviour of power saving.
- **The optional language model.** It needs about 6 GB of memory, more than the test device had. Its address, size and checksum were verified; its answers and speed were not. It is marked experimental.
- **Android 14, 15 and 16.** The app is built to run there, but was only started on 17.
- Schema migrations. Version 1 is the first.
- TalkBack by a person who relies on it. Automatic checks cover names and sizes of touch targets on the main screens only.

**By design**
- No sync between phones. Move records with a backup file; restoring can merge.
- The app lock is not part of the encryption (see the [threat model](THREAT_MODEL.md)).
- Android 14 or newer. Release files are for 64-bit ARM phones.
- Search matches words, their beginnings, common synonyms and near misspellings. It does not search by meaning.
- FHIR export follows R4 resource shapes but was not checked with an official validator.
- ABHA numbers are only stored. There is no connection to ABDM.
- Vaccination dates are entered by you. The app contains no schedule.
- Reminders help with organising. Phone makers may delay them.
