# Features

**Checked** means it was run on the emulator, by a test or by hand. **Untested** means it is written but was never run in real conditions.

| Area | What is there | State |
|---|---|---|
| Start | Welcome, privacy choices, first person, restore, family from another phone, invented family | Checked |
| Home | Day line with doses and visits, things that need attention, latest results | Checked |
| Family | Rings for doses, checks and open results; profiles, facts, emergency contacts, own PIN, consent, ABHA number | Checked |
| Scanner | Live page finding, automatic capture, crop, rotate, clean-up, several pages | Checked with a virtual camera; untested with a real one |
| Import | PDF, photos, sharing from other apps, duplicates | Checked |
| Reading | Offline OCR, or the text of the PDF itself; damaged units such as "10^3/uL", "%" and "µg/dL" are repaired; suggested person, date and type | Checked; reading Hindi print is untested |
| Lab results | Extraction, confirmation, charts with range bands, comparison, unit conversion | Checked |
| Health story | A new report in a few pages: improved, slipped, biggest change, plain words, questions | Checked |
| Body map | Eleven parts with their tests, closer view, playing back through time | Checked |
| Home readings | Weight and BMI, blood pressure, sugar, heart rate, oxygen, own kinds | Checked |
| Medicines | Plans, reminders, snooze, skipped doses, adherence, stock | Checked; timing on real phones untested |
| Visits, doctors, vaccines, timeline | Add, edit, remind, questions and checklist | Checked |
| Expenses, insurance | Bills, categories, policies, claims with checklist | Checked |
| Emergency card | Chosen facts only, PDF and QR code | Checked |
| Search | People, dates, amounts, test names, words in papers, misspellings | Checked |
| Arnav AI: setup | Choice of two models, download that can be stopped and goes on, checksum, on and off, removal | Checked, on the emulator |
| Arnav AI: documents | Type, title, person, date, medicines, bill total, advice; results read a second time | Checked with the smaller model on the emulator and, for most cases, on a PC; **untested on a phone** |
| Arnav AI: answers | Questions with sources, charts inside the answer, follow-up questions, thinking longer | As above |
| Talking with Arnav AI | Spoken questions and answers, reading aloud with the sentence marked | The conversation is checked with played speech. **Real speech recognition is untested**; the emulator only got as far as offering the language pack |
| Arnav AI: summaries | A report in plain words, an overview of a person, questions for a visit | As above |
| Records for a doctor, export | PDF, CSV, JSON, FHIR R4 | Checked; FHIR not validated officially |
| Backup | Encrypted file, whole family or chosen people, preview, merge or replace | Checked |
| Sync | Two phones over Wi-Fi, encrypted, chosen people | Checked between two installed copies on one emulator, one of them the shrunk build, with the code read by a virtual camera; **untested between two real phones** |
| Security | App lock, delays, screenshot blocking, delete everything | Checked; fingerprint and StrongBox untested |
| Widgets | Today; scan and search | Checked |
| Updates | Daily check, checksum and signature check, install | Tested on the emulator: the published 1.0.1 updated itself to 1.1.0 and kept its records |
| Looks | Light, dark, wallpaper colours, larger controls, tablets, 200 % print | Checked |
| Language | English | |
