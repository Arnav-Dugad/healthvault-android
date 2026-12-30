# Architecture

## Two modules

| Module | Holds | Depends on Android |
|---|---|---|
| `:core` | Lab report parser, units and ranges, dates, search queries, dose plans, page finder, encryption and backup formats | No, so its tests run in seconds |
| `:app` | Database, files, OCR, camera, reminders, updates and all screens | Yes |

## How a screen works

Each screen has a view model that extends `Vm`. State comes down as one `StateFlow`, built from Room queries. Actions go up as function calls, wrapped in `act { }`, which turns an exception into a sentence the user can act on. Repositories in `data/repo` are the only code that touches the database and the encrypted files. Hilt wires them.

| Package in `:app` | Job |
|---|---|
| `data/db`, `data/repo`, `data/vault`, `data/backup` | Tables, repositories, encrypted files, backup and restore |
| `security` | Keys, app lock, biometrics, erasing |
| `scan`, `ocr`, `pdf` | Camera and page making, text recognition, PDF drawing |
| `reminders`, `widget`, `update` | Alarms and notifications, home screen widgets, app updates |
| `ai` | Answers from the records, and the optional language model |
| `export` | PDF summary, emergency card, CSV, JSON, FHIR |
| `ui` | Theme, shared components and one package for each area |

## From paper to chart

1. **Import.** The file is checked, hashed and encrypted into the vault. It has no owner yet. The original is never changed; a straightened page is stored beside it.
2. **Read.** `ReadWorker` recognises the text page by page and saves after each, so an interruption costs one page at most.
3. **File.** `DocReader` suggests a person, date, type and title. The user confirms.
4. **Extract.** `LabParser` rebuilds the table from word positions and yields a value, unit and range for each line. Doubtful readings carry a warning.
5. **Confirm.** Results stay `PENDING` until the user has compared them with the picture of the line. Only `VERIFIED` and `MANUAL` results reach charts, summaries and answers.

## Decisions worth knowing

- **PDFs are drawn in an isolated process** (`PdfService`). A hostile file can reach neither the network nor the records from there.
- **The database key is passed to SQLCipher in raw form.** It is 256 random bits already. Letting SQLCipher stretch it like a password doubled the start time and added no protection.
- **The app lock is a door, not the key.** Reminders must work while the app is locked, so the database key cannot depend on the PIN. See the threat model.
- **Search uses FTS4 inside the encrypted database.** The query parser turns "blood reports of dad from last year" into a person, type and period, and leaves the remaining words for full-text search.
- **The assistant is made of rules.** It finds records and quotes them. The optional model may only reword the result; if it writes a number that is not in the sources, its text is thrown away.
- **Texts live in `strings.xml`,** written by `tools/strings.py` from calls such as `tr("Text")`. The interface is English only.
