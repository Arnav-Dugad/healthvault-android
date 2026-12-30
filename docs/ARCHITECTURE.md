# Architecture

## Two modules

| Module | Holds | Depends on Android |
|---|---|---|
| `:core` | Lab report parser, units and ranges, dates, search queries, dose plans, page finder, prompts for the model and the checks on its answers, words for reading aloud, encryption, backup and sync formats | No, so its tests run in seconds |
| `:app` | Database, files, OCR, camera, reminders, updates and all screens | Yes |

## How a screen works

Each screen has a view model that extends `Vm`. State comes down as one `StateFlow`, built from Room queries. Actions go up as function calls, wrapped in `act { }`, which turns an exception into a sentence the user can act on. Repositories in `data/repo` are the only code that touches the database and the encrypted files. Hilt wires them.

| Package in `:app` | Job |
|---|---|
| `data/db`, `data/repo`, `data/vault`, `data/backup` | Tables, repositories, encrypted files, backup and restore |
| `data/sync` | Two phones comparing notes: `SyncRules` decides, `Sync` carries it out |
| `voice` | Listening and speaking with what the phone has offline |
| `security` | Keys, app lock, biometrics, erasing |
| `scan`, `ocr`, `pdf` | Camera and page making, text recognition, PDF drawing |
| `reminders`, `widget`, `update` | Alarms and notifications, home screen widgets, app updates |
| `ai` | Arnav AI, the optional language model: `LocalAi` runs it, `Librarian` chooses the records it sees, `Mind` puts it to work |
| `export` | PDF summary, emergency card, CSV, JSON, FHIR |
| `ui` | Theme, shared components and one package for each area |

## From paper to chart

1. **Import.** The file is checked, hashed and encrypted into the vault. It has no owner yet. The original is never changed; a straightened page is stored beside it.
2. **Read.** `ReadWorker` recognises the text page by page and saves after each, so an interruption costs one page at most.
3. **File.** `DocReader` suggests a person, date, type and title. The user confirms.
4. **Extract.** `LabParser` rebuilds the table from word positions and yields a value, unit and range for each line. Doubtful readings carry a warning.
5. **Read again.** If a model is set up, it says what the document is, whose and from when, and reads each page with results a second time without knowing the first reading. `ResultReader` merges the two: a value counts only if it is printed on the page, and where they differ both are shown.
6. **Confirm.** Results stay `PENDING` until the user has compared them with the picture of the line. Only `VERIFIED` and `MANUAL` results reach charts, summaries and answers.

## Decisions worth knowing

- **PDFs are drawn in an isolated process** (`PdfService`). A hostile file can reach neither the network nor the records from there.
- **The database key is passed to SQLCipher in raw form.** It is 256 random bits already. Letting SQLCipher stretch it like a password doubled the start time and added no protection.
- **The app lock is a door, not the key.** Reminders must work while the app is locked, so the database key cannot depend on the PIN. See the threat model.
- **Search uses FTS4 inside the encrypted database.** The query parser turns "blood reports of dad from last year" into a person, type and period, and leaves the remaining words for full-text search.
- **Only the model answers and summarises.** Without one, Ask offers to set it up. Rules around it decide what it sees and what may be shown:
  1. `Librarian` picks the records that matter for the question, as numbered lines. Each result carries its status, and sums and trends are already worked out.
  2. The model writes and cites the lines, like `[4]`.
  3. `AnswerCheck` holds every sentence against the lines it cites: numbers, "above", "below" and "within" must agree, and nothing may advise on medicines or name a disease.
  4. If a sentence fails, the model writes once more. What still fails is taken out, and the screen says so.
- **A lab report is not summarised before its results are confirmed.** A small model once called a normal value low in an unchecked report.
- **Questions go before reading.** Documents are read in the background; a question interrupts that at once.
- **The model may crash the graphics driver.** The attempt is written down before it starts. If the app did not come back from it, the processor is used from then on.
- **A curve inside an answer is not drawn by the model.** The model cites a record. If that record has a series, the screen puts its confirmed values under the sentence.
- **Talking changes the way in and out, not the answer.** The question goes the same way as a typed one, with a request for a short answer. Only the checked text is spoken, one sentence at a time, so the screen can mark it.
- **The body map rates nothing.** `Place` sorts tests by the part of the body they belong to, and a part takes the colour of what the laboratories printed. Going back in time leaves out later results.
- **Sync is a merge, not a copy.**
  1. One phone shows a QR code with its address and a secret for this meeting. The other connects, and both prove that they know the secret (`Link`).
  2. They exchange who they have. The user says who is the same person and what may be shared; the other phone agrees.
  3. Each sends its version. The newer change wins, a confirmed result beats an open one, and what was deleted here stays deleted unless it was changed over there later. Nothing is deleted on the other phone.
  4. Files follow, each under a new key of the receiving phone. The database changes in one transaction at the end, so a broken connection leaves everything as it was.
- **Texts live in `strings.xml`,** written by `tools/strings.py` from calls such as `tr("Text")`. The interface is English only.
