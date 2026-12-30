# Threat model

What is protected: medical records, who they belong to, and the fact that a certain illness or medicine appears in them.

| Threat | Protection | What remains |
|---|---|---|
| Phone lost or stolen while locked | Android's own encryption; database and files encrypted with a Keystore key | Weak screen lock |
| Someone uses the unlocked phone | App lock, own PIN per person, blocked screenshots, hidden names in notifications | The app lock is off until you switch it on. A 6-digit PIN protects against people, not laboratories |
| Storage copied to a computer | The key cannot be taken out of the Keystore | An attacker who controls the running phone |
| Another app reads the data | App sandbox; no exported provider; shared files open only to the chosen app | The app you share with |
| Hostile PDF or picture | Size and type checks; PDFs drawn in an isolated process without network or files | A flaw in Android's picture decoder or in ML Kit, which run in the app's process |
| Text in a document that tries to give the assistant orders | Answers are made by rules; document text is treated as data; the model has no tools and its numbers are checked | Odd wording from the optional model |
| Backup file falls into wrong hands | AES-256-GCM, slow key derivation, weak passwords refused | A password that can be guessed |
| Damaged or altered backup | Every chunk is authenticated; checked before restoring; restored in one transaction | |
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
