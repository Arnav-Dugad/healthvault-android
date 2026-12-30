# HealthVault

A family's medical records on one Android phone: scanned, read, filed and searchable. Encrypted, and without an account, a server, ads or analytics.

![Home, a result over time, two reports compared, and checking what was read](docs/images/light.png)

*Every person and report in these pictures is invented.*

## Install

1. On a phone with **Android 14 or newer**, open the [latest release](https://github.com/Arnav-Dugad/healthvault-android/releases/latest) and download the `.apk`.
2. Open it and allow your browser to install apps when Android asks.
3. On the first screen, choose **Get started**, or **Look around first** to see the app with an invented family.

HealthVault then looks for new versions itself, once a day. It installs only files signed with the same key as the app you have. You can switch this off in Settings › Updates.

## What it does

- **Scans paper.** Finds the page, straightens it and evens out shadows. Also takes PDFs and photos, and notices when a file is already there.
- **Reads on the phone.** Text recognition runs offline. You confirm whose document it is before it is filed.
- **Turns lab reports into charts.** Each value is shown beside its line on the report, and only values you confirm are used. The shaded band is the range *that laboratory* printed.
- **Compares two reports** and shows what moved into or out of the range.
- **Keeps the rest in order:** medicines with reminders, appointments, vaccinations, doctors, expenses, insurance and claims, and a timeline.
- **Answers questions** such as "What was the last HbA1c?" from your own records, naming the page.
- **Makes PDFs:** a summary for a visit, and an emergency card with only what you select.

![Records, family and timeline in the dark theme](docs/images/dark.png)

## Before you rely on it

- **It is not a medical device.** It keeps and shows records. It does not diagnose or suggest treatment.
- **Make backups.** Records exist only on your phone. If it is lost, a backup file is the only way back, and nobody can reset that file's password.
- **Check what was read.** Text recognition makes mistakes, above all on poor photos and handwriting.
- **Reminders can be late.** Some phones hold back alarms to save power. Do not depend on them for critical medicines.

More in [known limitations](docs/LIMITATIONS.md).

## Privacy

The app goes online for two things: looking for updates on GitHub, and downloading an optional language model if you ask for it. Neither sends anything from your records. Details are in [security and privacy](docs/SECURITY.md) and the [threat model](docs/THREAT_MODEL.md).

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
