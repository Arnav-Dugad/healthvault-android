# Database

Room over SQLCipher, in write-ahead logging mode. The whole file is encrypted, including the search index. This page describes version 3; the exact schema is in `app/schemas`.

- Days are stored as days since 1970, so a date never moves with the time zone. Moments are stored in UTC milliseconds.
- Money is a whole number in the smallest unit, never a decimal fraction.
- Ids are random UUIDs, so records from two phones can be merged.
- Pictures and PDFs are not in the database. `file`, `original`, `image`, `thumb` and `photo` name files in the encrypted vault.

`?` marks a column that may be empty.

## profile

A family member.

`id`, `name`, `relation`, `photo?`, `birthDay?`, `sex?`, `heightCm?`, `bloodGroup?`, `abha?`, `primaryDoctorId?`, `notes`, `hue`, `pin?`, `consent`, `consentAt?`, `position`, `createdAt`, `updatedAt`, `brief?` (overview written by the model, with a key that tells when it is out of date)

## fact

Allergies, conditions, surgeries and the like. Deleted together with its parent: `profileId` → `profile`.

`id`, `profileId`, `kind`, `title`, `detail`, `day?`, `critical`, `byClinician`, `documentId?`, `updatedAt`

## contact

Emergency contacts. Deleted together with its parent: `profileId` → `profile`.

`id`, `profileId`, `name`, `relation`, `phone`, `updatedAt`

## document

A report, prescription, bill or other paper. Deleted together with its parent: `profileId` → `profile`.

`id`, `profileId?`, `category`, `title`, `hospital`, `doctorName`, `doctorId?`, `day`, `source`, `mime`, `file?`, `thumb?`, `pages`, `bytes`, `sha256`, `imageHash?`, `ocr`, `notes`, `starred`, `createdAt`, `updatedAt`, `insight?` (what the model understood)

## page

One page: pictures, recognised text and word positions. Deleted together with its parent: `documentId` → `document`.

`id`, `documentId`, `number`, `original?`, `image?`, `text`, `layout?`, `edited`, `seen?` (the model's own reading of the results)

## lab

One test result, with its place on the page. Deleted together with its parent: `profileId` → `profile`, `documentId` → `document`.

`id`, `profileId`, `documentId?`, `page?`, `box?`, `printedName`, `code?`, `specimen`, `valueText`, `value?`, `comparator?`, `unit?`, `rangeText?`, `low?`, `high?`, `lowOpen`, `highOpen`, `printedFlag?`, `method?`, `day`, `lab`, `confidence`, `warnings`, `status`, `sourceText`, `section?`, `updatedAt`

## alias

Test names the user has matched by hand.

`printed`, `code`

## measurement

Home readings: weight, blood pressure, sugar and others. Deleted together with its parent: `profileId` → `profile`.

`id`, `profileId`, `kind`, `value`, `second?`, `unit`, `name`, `context`, `note`, `at`, `updatedAt`

## medication

A medicine and its plan. Deleted together with its parent: `profileId` → `profile`.

`id`, `profileId`, `name`, `strength`, `form`, `instructions`, `food`, `plan`, `doctorId?`, `doctorName`, `documentId?`, `reason`, `longTerm`, `asNeeded`, `reminders`, `stock?`, `refillDays`, `pausedAt?`, `endedAt?`, `createdAt`, `updatedAt`

## dose

What was taken or skipped. Deleted together with its parent: `medicationId` → `medication`.

`id`, `medicationId`, `day`, `minute`, `amount`, `state`, `at`

## doctor

Doctors.

`id`, `name`, `specialty`, `hospital`, `phone`, `email`, `address`, `notes`, `updatedAt`

## appointment

Visits, with questions and checklist. Deleted together with its parent: `profileId` → `profile`.

`id`, `profileId`, `doctorId?`, `title`, `place`, `at`, `minutes`, `state`, `notes`, `questions`, `checklist`, `documentIds`, `remindBefore`, `followUpDay?`, `updatedAt`

## vaccination

Vaccinations given or due. Deleted together with its parent: `profileId` → `profile`.

`id`, `profileId`, `vaccine`, `dose`, `totalDoses?`, `day?`, `dueDay?`, `place`, `batch`, `travel`, `scheduledBy`, `documentId?`, `notes`, `updatedAt`

## expense

Expenses, in the smallest unit of the currency. Deleted together with its parent: `profileId` → `profile`.

`id`, `profileId`, `kind`, `amount`, `currency`, `reimbursed`, `vendor`, `day`, `note`, `documentId?`, `claimId?`, `updatedAt`

## policy

Insurance policies.

`id`, `insurer`, `number`, `plan`, `profileIds`, `insured`, `premium`, `currency`, `startDay?`, `endDay?`, `remindDays`, `phone`, `documentId?`, `notes`, `updatedAt`

## claim

Insurance claims. Deleted together with its parent: `policyId` → `policy`.

`id`, `policyId`, `profileId`, `number`, `reason`, `claimed`, `approved`, `state`, `day`, `checklist`, `notes`, `updatedAt`

## event

Symptoms and notes on the timeline. Deleted together with its parent: `profileId` → `profile`.

`id`, `profileId`, `kind`, `title`, `detail`, `severity`, `at`, `endDay?`, `doctorName`, `documentId?`, `updatedAt`

## emergency

What each person has chosen to show on their card. Deleted together with its parent: `profileId` → `profile`.

`profileId`, `showName`, `showBirth`, `showBlood`, `factIds`, `medicationIds`, `contactIds`, `instructions`, `instructionsBy`, `updatedAt`

## gone

What was deleted and when, written by triggers. It keeps a sync from bringing deleted records back. It holds no content.

`id`, `at`

## search

Full-text index (FTS4) over all of the above.

`type`, `refId`, `profileId?`, `day?`, `title`, `body`, `extra`

## Changing the schema

1. Raise the version in `HealthDb` and add a `Migration` to `HealthDb.MIGRATIONS`. There is no destructive fallback, on purpose: without a migration the app fails to open instead of deleting records.
2. Build, and commit the new file in `app/schemas`.
3. Extend the migration test in `MindTest`.
4. Check that backups from the older version still restore.

| Version | Since | Change |
|---|---|---|
| 1 | 1.0.0 | First |
| 2 | 1.1.0 | Columns `profile.brief`, `document.insight`, `page.seen` |
| 3 | 1.2.0 | Table `gone` with its triggers |
