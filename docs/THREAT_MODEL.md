# Threat model

What is protected: medical records, who they belong to, and the fact that a certain illness or medicine appears in them.

| Threat | Protection | What remains |
|---|---|---|
| Phone lost or stolen while locked | Android's own encryption; database and files encrypted with a Keystore key | Weak screen lock |
| Someone uses the unlocked phone | App lock, own PIN per person, blocked screenshots, hidden names in notifications | The app lock is off until you switch it on. A 6-digit PIN protects against people, not laboratories |
| Storage copied to a computer | The key cannot be taken out of the Keystore | An attacker who controls the running phone |
| Another app reads the data | App sandbox; no exported provider; shared files open only to the chosen app | The app you share with |
| Hostile PDF or picture | Size and type checks; PDFs drawn in an isolated process without network or files | A flaw in Android's picture decoder or in ML Kit, which run in the app's process |
| Text in a document that tries to give the AI orders | The model has no tools and no network; document text is marked as data; every sentence of an answer is checked against the records | Odd wording, or a misleading sentence without numbers |
| The AI invents something | Numbers and range words must agree with the cited record; sentences that fail are removed; results it reads must be printed on the page and be confirmed | A wrong connection between two true facts. Answers show their sources for this reason |
| Backup file falls into wrong hands | AES-256-GCM, slow key derivation, weak passwords refused | A password that can be guessed |
| Damaged or altered backup | Every chunk is authenticated; checked before restoring; restored in one transaction | |
| Someone in the same Wi-Fi listens to a sync or changes it | Fresh keys for each connection, bound to the secret in the code; every message is authenticated | They see that two phones talk |
| A stranger connects during a sync | Without the secret nothing is sent to them. The phone that shows the code asks before it shares | Someone who photographs the code and answers first, if the user then agrees |
| A false code sends records elsewhere | Only addresses inside a home network are accepted | A hostile device in the same network whose code you scan |
| Speech is listened to elsewhere | Only offline recognition and voices; no recording is kept | The speech service of the phone itself, and people in the room |
| False update | HTTPS, checksum, same signing key, higher version | Theft of the signing key |
| A wrong value is trusted | Results must be confirmed beside the picture of their line; doubtful readings are marked | The user confirms without looking |
| A record is filed for the wrong person | The app suggests, the user confirms; the person can be changed later | The user confirms without looking |

## Not protected against

- A rooted phone, spyware with screen or accessibility access, or someone who watches you type.
- Someone who forces you to unlock the phone.
- Loss of the phone without a backup.

## Accepted on purpose

- **The PIN does not take part in encryption.** With root access and an unlocked phone, the database can be opened without it. Binding the key to the PIN would silence reminders after every restart until the app is opened.
- **Fingerprint and face open the door only.** They are not tied to a Keystore key, for the same reason.
