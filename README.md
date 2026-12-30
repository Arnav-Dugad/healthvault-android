# HealthVault

A family's medical records on one Android phone: scanned, read, filed and searchable. Encrypted, and without an account, a server, ads or analytics.

![Home, a result over time, two reports compared, and checking what was read](docs/images/light.png)

*Every person and report in these pictures is invented.*

## Install

1. On a phone with **Android 14 or newer**, open the [latest release](https://github.com/Arnav-Dugad/healthvault-android/releases/latest) and download the `.apk`.
2. Open it and allow your browser to install apps when Android asks.
3. On the first screen, choose **Get started**, **My family is on another phone** to bring the records over directly, or **Look around first** to see the app with an invented family.

HealthVault then looks for new versions itself, once a day. It installs only files signed with the same key as the app you have. You can switch this off in Settings › Updates.

## What it does

- **Scans paper.** Finds the page, straightens it and evens out shadows. Also takes PDFs and photos, and notices when a file is already there.
- **Reads on the phone.** Text recognition runs offline. You confirm whose document it is before it is filed.
- **Turns lab reports into charts.** Each value is shown beside its line on the report, and only values you confirm are used. The shaded band is the range *that laboratory* printed.
- **Tells the story of a report:** a few pages to swipe through, with what improved, what slipped and what to ask.
- **Shows it on a body map.** Touch an organ to see its tests, or play the changes over time.
- **Compares two reports** and shows what moved into or out of the range.
- **Keeps the rest in order:** medicines with reminders, appointments, vaccinations, doctors, expenses, insurance and claims, and a timeline.
- **Has Arnav AI, which runs on the phone,** if you want it. It reads documents, checks the results a second time, explains reports in plain words and answers questions such as "How has the HbA1c changed?". Every number is checked against your records and shows its source. You can also talk with it and hear the answer; both work without a network.
- **Keeps an eye on the family:** three rings for each person show doses, checks that are due and results to confirm.
- **Syncs two phones directly** over your own Wi-Fi, encrypted, after one scans a code on the other.
- **Makes PDFs:** the records for a visit, and an emergency card with only what you select.

![A health story, the body map, the rings of a family, and the sync between two phones](docs/images/new.png)

![Arnav AI: a chart inside an answer, a spoken answer, a report in plain words, and an overview of a person](docs/images/ai.png)

![Records, family and timeline in the dark theme](docs/images/dark.png)

## Before you rely on it

- **It is not a medical device.** It keeps and shows records. It does not diagnose or suggest treatment.
- **Make backups.** Records exist only on your phone. If it is lost, a backup file is the only way back, and nobody can reset that file's password.
- **Check what was read.** Text recognition makes mistakes, above all on poor photos and handwriting.
- **Arnav AI can be wrong.** Its numbers are checked, its wording is not medical advice. It needs a download of 2.5 or 3.5 GB and a phone with at least 6 GB of memory (12 GB for the larger model). Without it, the app gives no answers and writes no summaries.
- **Voice needs a language pack.** If your phone lacks it, its own speech service offers the download. Phones without offline speech recognition can still read answers aloud.
- **Reminders can be late.** Some phones hold back alarms to save power. Do not depend on them for critical medicines.

More in [known limitations](docs/LIMITATIONS.md).

## Privacy

The app goes online for two things: looking for updates on GitHub, and downloading Arnav AI if you ask for it. Neither sends anything from your records. A sync goes straight from phone to phone inside your own network, and only when you start it on both. Details are in [security and privacy](docs/SECURITY.md) and the [threat model](docs/THREAT_MODEL.md).

## Build it

You need Android Studio with SDK 37.1, and JDK 17 or newer.

```
./gradlew :app:assembleDebug        # the app, installs beside a release
./gradlew :core:test                # parser, search, encryption, backup format
./gradlew :app:connectedDebugAndroidTest   # on an emulator; wipes the debug app's data
```

Without the signing key, `assembleRelease` produces an unsigned file. See [testing](docs/TESTING.md) and [architecture](docs/ARCHITECTURE.md).

## Documents

[Architecture](docs/ARCHITECTURE.md) · [Database](docs/DATABASE.md) · [Security and privacy](docs/SECURITY.md) · [Threat model](docs/THREAT_MODEL.md) · [Testing and measurements](docs/TESTING.md) · [Features](docs/FEATURES.md) · [Limitations](docs/LIMITATIONS.md) · [Dependencies and licences](docs/DEPENDENCIES.md) · [Roadmap](docs/ROADMAP.md) · [Progress](DEVELOPMENT_PROGRESS.md)
