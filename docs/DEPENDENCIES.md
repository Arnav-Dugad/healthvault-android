# Dependencies and licences

Everything is free to use. Versions are in `gradle/libs.versions.toml`.

| Library | Used for | Licence |
|---|---|---|
| Kotlin, coroutines, serialization | Language, background work, JSON | Apache 2.0 |
| AndroidX: Compose, Material 3, Navigation, Room, WorkManager, DataStore, CameraX, Glance, Biometric and others | Interface, database, camera, widgets | Apache 2.0 |
| Dagger Hilt | Wiring | Apache 2.0 |
| SQLCipher for Android | Encrypted database | BSD style |
| ML Kit Text Recognition (Latin, Devanagari), bundled models | OCR on the phone | [ML Kit terms](https://developers.google.com/ml-kit/terms); not open source |
| LiteRT-LM | Runs the optional model | Apache 2.0 |
| Gemma 4 E2B and E4B, not part of the app | The models behind Arnav AI, downloaded on request | Apache 2.0 |
| ZXing core | QR codes for the emergency card and for sync | Apache 2.0 |
| Tabler Icons | Icons | MIT, [text](../licenses/Tabler-Icons-MIT.txt) |
| Anek Latin | Typeface | OFL 1.1, [text](../licenses/Anek-OFL.txt) |
| JUnit, AndroidX Test | Tests only | EPL 1.0, Apache 2.0 |

The phone's own speech recogniser and voices are used for talking. They are not part of the app.

Charts, the body map, the page finder, PDF layout and the lab parser are written for this app.
