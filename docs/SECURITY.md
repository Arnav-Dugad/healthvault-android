# Security and privacy

## What leaves the phone

| When | To | What the other side learns |
|---|---|---|
| Update check, once a day, can be switched off | GitHub | That a HealthVault app at your internet address asked for the newest version |
| Optional AI, only after you tap download | huggingface.co | That your internet address downloaded that model |
| When you share, print or save a file | Whoever you choose | The contents of that file, no longer encrypted. The app says so first |

| When you sync, started on both phones | The phone whose code was scanned, inside your own network | The records of the people you chose, encrypted on the way |

The phone's own speech service may fetch a language pack if you ask for it. That is a connection of that service, not of this app.

There is no account, server, advertising, analytics or crash reporting. ML Kit's components for sending usage statistics are removed from the app. Unencrypted connections are blocked.

## Encryption

- **One vault key.** 256 random bits, made on the first start. It is stored only in wrapped form; the wrapping key is held by the Android Keystore, in StrongBox where the phone has it.
- **Database.** SQLCipher, with a key derived from the vault key by HKDF. The search index is inside.
- **Files.** AES-256-GCM in 64 KB chunks. Each file has its own key. Chunks cannot be changed, reordered or cut off without being noticed. File names are random.
- **Settings.** Not encrypted by the app. They hold preferences, record ids and a salted hash of the PIN, but nothing medical.
- **Backups.** One AES-256-GCM file. Its key comes from your password through PBKDF2-HMAC-SHA256 with 600,000 rounds. A changed or incomplete file is refused before anything is restored.

## App lock

- A 6-digit PIN, and a fingerprint or face if you want. The PIN is stored as a slow hash combined with a key from the vault.
- After five wrong tries the wait starts at 30 seconds and doubles, up to an hour. Restarting the app does not reset it.
- One person's records can have a PIN of their own. They then stay out of lists, search, answers and widgets until it is entered.
- **The lock is a door in the app, not part of the encryption.** Reminders have to read the medicines while the app is locked.

## Arnav AI

- It runs on the phone. Records, questions and answers are never sent anywhere; the download is the only connection it needs.
- The address, size and SHA-256 of both models are fixed in the app. A file that differs is deleted.
- It sees only what you may see at that moment: confirmed results, and people who are not hidden behind their own PIN.
- It has no tools. It cannot change records, open links or send anything. What it suggests for a document is filed only when you confirm.
- What it wrote about documents and people is stored in the encrypted database. Conversations are not stored.

## Talking

- The app uses only the recogniser that works on the phone, and only voices that need no network. If there is none, it says so and does not turn to an online one.
- The microphone is open only while the screen says "Listening". The app keeps no recording.
- Recogniser and voice are parts of the phone's system and see what is said and spoken. They get general medical words as hints, never names or values from your records.

## Sync

- The QR code holds an address and a secret of 256 random bits, made for one meeting. The app connects only to addresses inside a home network.
- Both phones make a new X25519 key for the connection and mix it with that secret. Each proves that it knows the secret before the other sends anything. Everything after that is AES-256-GCM, in numbered messages.
- Someone on the same Wi-Fi sees that two phones talk and how much, but not what. Someone who photographs the code while it is shown could take the place of your other phone, so the phone that shows it names the other one and asks first.
- Once connected, the phones tell each other the names of the chosen people, their birthdays and how many records they have. The records themselves follow only after both sides have agreed.
- People behind their own PIN are left out until they are opened. PINs, colours and settings are not sent.

## Plain copies

- A file you share is written to a private folder that only the chosen app may read. The folder is emptied at every start and shortly after sharing.
- Android's PDF renderer needs a plain file. It is deleted before its content is written, so it has no name another app could open.
- Release builds contain no diagnostic log calls. Screenshots are blocked unless you allow them. Notifications and widgets hide names unless you switch them on.
- Android's own backup and phone transfer are switched off, because the key cannot move with them.

## Deleting

"Delete everything" destroys the key first, so the files cannot be decrypted even if remains stay on the storage chip. Backups and files you have shared are outside the app's reach.

## Permissions

| Permission | Why |
|---|---|
| Camera | Scanning. Asked for on first use |
| Microphone | Talking with the AI. Asked for on first use |
| Local network | Sync. Asked for on first use, on Android 17 and newer |
| Notifications, exact alarms, start after boot, vibration | Reminders |
| Internet, network state | Updates and the optional AI |
| Install packages, update without asking | Installing HealthVault's own updates |
| Biometrics | App lock |

## Updates

An update is offered only when its SHA-256 matches the one GitHub lists, and its package name and signing certificate match the installed app and its version is higher. Android checks the signature again.

## Law

The app asks whose records you keep and whether that person agreed. No legal review has been done, and compliance with India's DPDP Act or any other law is **not** claimed.

## Reporting a problem

Open an issue without personal or medical details. For something that should not be public yet, use "Report a vulnerability" on the repository's Security tab if it is offered.
