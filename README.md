[Watch the SecureVault Demo on LinkedIn]
https://www.linkedin.com/feed/update/urn:li:ugcPost:7492627153961000960/


# SecureVault — Mobile Security Prototype

A native Android (Kotlin) prototype exploring device-level content protection
for offline environments: hardware-backed encrypted local storage, offline
tamper detection independent of connectivity, and a low-resource offline
event queue with simulated sync.

## Architecture

```
com.securevault
├── security/
│   ├── KeystoreKeyProvider.kt   — provisions AES + HMAC keys in Android Keystore
│   └── SecureStorageManager.kt  — encrypt/store, verify/decrypt, tamper simulation
├── data/
│   ├── SecurityEvent.kt         — Room entity for the offline log
│   ├── SecurityEventDao.kt      — Flow-based read, plain suspend writes
│   ├── AppDatabase.kt           — Room database (single table)
│   └── EventLogger.kt           — write-side convenience wrapper
├── sync/
│   ├── ConnectivityObserver.kt  — checks active network capability
│   ├── SyncWorker.kt            — CoroutineWorker: simulated batch upload
│   └── SyncManager.kt           — schedules connectivity-constrained WorkManager job
└── ui/
    └── MainActivity.kt          — single screen, wires the three pieces together
```

### 1. Encrypted local storage

`KeystoreKeyProvider` generates two Android Keystore keys the first time
they're needed:

- **AES-256/GCM** (`securevault_payload_aes`) — encrypts the payload at rest.
- **HMAC-SHA256** (`securevault_tamper_hmac`) — used only for integrity checks.

Both are generated with `setIsStrongBoxBacked(true)` where the device has a
dedicated secure element (StrongBox), and silently fall back to the TEE-backed
Keystore on devices without one. Critically, **raw key material never enters
app process memory** — all operations go through `Cipher`/`Mac` instances
bound to the Keystore alias. A rooted device or a `run-as` shell can read the
app's files, but cannot extract a usable key from them.

The payload itself (a stand-in for a licensed book file / access token) is
written to `filesDir/payload.enc` as `IV (12 bytes) || AES-GCM ciphertext`,
with `android:allowBackup="false"` set so it can't be exfiltrated via
`adb backup` or auto-backup to cloud.

### 2. Offline tamper detection

Deliberately implemented as a **separate, explicit gate** before decryption
is attempted, rather than leaning on AES-GCM's built-in authentication tag
alone:

1. On store: `HMAC-SHA256(IV || ciphertext)` is computed with the
   Keystore-resident HMAC key and written to `payload.hmac`.
2. On access: the HMAC is recomputed over the current on-disk bytes and
   compared (constant-time, via `MessageDigest.isEqual`) against the stored
   tag. Mismatch → `TamperDetected`, no decryption is attempted, a lock state
   is shown, and a `TAMPER_DETECTED` event is queued.
3. Only on a match does the app proceed to AES-GCM decrypt. GCM's own auth
   tag remains a defense-in-depth backstop (`DecryptionFailed` case) in the
   unreachable event the HMAC check is somehow bypassed.

This gives two independent reasons to fail closed: an explicit app-level
integrity check *and* the cipher's own tamper resistance — both work purely
offline, with no server round-trip needed to detect corruption.

`SecureStorageManager.simulateExternalTamper()` flips one byte in
`payload.enc` to stand in for an attacker/corruption event for the demo
video; the same effect can be produced live via
`adb shell run-as com.securevault` + editing the file directly.

### 3. Offline event queue & sync

`SecurityEvent` rows are inserted into a local Room/SQLite table the instant
an event happens — storing, verifying, tamper detection, decryption errors —
with **zero network dependency on the write path**. Each row carries a
`synced` boolean.

`SyncManager.requestSync()` enqueues a `SyncWorker` (a `CoroutineWorker`)
via `WorkManager` with a `NetworkType.CONNECTED` constraint. If the device is
offline, WorkManager simply holds the job and fires it automatically the
moment connectivity returns — no polling loop, no manual retry logic, and the
job survives process death or an app kill mid-queue. `SyncWorker` reads all
unsynced rows, simulates a batch upload (`delay(600)` standing in for the
network call), then marks them synced and logs a `SYNC_COMPLETED` summary
event.

## Low-memory trade-offs

- **No dependency injection framework** (Hilt/Koin) — a handful of
  hand-constructed singletons (`AppDatabase.get()`, plain constructors) avoids
  the reflection/codegen overhead and APK size cost of a DI graph for what is
  a 3-screen-worth of classes.
- **No RecyclerView for the event log** — the log is rendered as one
  concatenated `TextView` inside a `ScrollView`. For a queue in the tens/low
  hundreds of events (realistic for a security log between syncs) this is
  cheaper than adapter/ViewHolder machinery and avoids a layout-inflation hot
  path; would switch to `RecyclerView` + `Paging3` if queue depth grew
  unbounded.
- **Coroutines over RxJava** — `kotlinx-coroutines` has a materially smaller
  method count and runtime footprint than RxJava/RxAndroid for the same
  async/Flow needs.
- **WorkManager over a custom foreground service** — reuses the OS job
  scheduler instead of holding a persistent process/service alive to wait for
  connectivity, which is significantly better for battery and memory on
  low-spec devices.
- **Room with a single narrow table** — five primitive columns, no foreign
  keys/joins, `fallbackToDestructiveMigration()` since queued telemetry isn't
  data worth a migration path — keeps query planning and row size minimal.
- **No image/PDF book content in the demo payload** — the "book file" is
  represented by a small JSON-like token (`bookId`, `userId`, `license`,
  `exp`) rather than an actual multi-MB file, since the focus here is
  the security/queueing pipeline, not asset storage; the same
  `SecureStorageManager` API works unchanged for a real multi-MB payload,
  it would just chunk the file rather than holding it as one `ByteArray`.

## Security considerations

- **Fail closed by default.** Any verification outcome other than an exact
  HMAC match results in a locked state and a logged event — there is no
  partial-trust or "decrypt anyway with a warning" path.
- **Keys never leave secure hardware.** Both AES and HMAC keys are
  Keystore-resident and non-exportable; compromising the app's private
  storage yields only ciphertext and a tag, not key material.
- **Separation of confidentiality and integrity keys.** Using distinct keys
  for encryption vs. the tamper tag means a bug or leak affecting one
  primitive's usage doesn't automatically compromise the other.
- **`allowBackup="false"`.** Prevents the encrypted payload from being pulled
  off-device via ADB backup or restored onto another device where the
  Keystore keys (tied to the original device/user) wouldn't unwrap it anyway.
- **No biometric/user-auth gate on the demo keys**
  (`setUserAuthenticationRequired(false)`) — intentionally simplified for a
  focused prototype; a production build would gate the AES key behind
  `setUserAuthenticationRequired(true)` + a biometric prompt so the payload
  can't be decrypted just because the app process is running.
- **Constant-time tag comparison** (`MessageDigest.isEqual`) instead of `==`
  or `contentEquals`, to avoid a timing side-channel on the integrity check.

## Building

Standard Gradle/Android Studio project — open the root folder in Android
Studio (Giraffe+), let it sync, run on a device/emulator with API 24+.

```
./gradlew assembleDebug
```

> Note: this was authored outside of Android Studio, so it has not been
> compiled/run in this environment. The code follows standard AndroidX/Room/
> WorkManager APIs throughout; if you hit a Gradle/AGP version mismatch on
> your machine, bumping the AGP/Kotlin versions in the root `build.gradle.kts`
> to whatever your installed Android Studio ships with should be sufficient.

## Demo script (for the 2-minute video)

1. **Valid flow**: tap *Store Payload* → *Verify & Decrypt* → show decrypted
   token content and an `ACCESS_GRANTED` row appear in the log.
2. **Tamper detection**: tap *Simulate Tamper* (or edit `payload.enc` live via
   `adb shell run-as com.securevault cat/edit`) → tap *Verify & Decrypt* again →
   show the locked state and `TAMPER_DETECTED` log entry.
3. **Offline queue & sync**: turn on Airplane Mode, repeat a couple of
   actions to queue events (`Unsynced events: N` counter updates), turn
   Airplane Mode off, tap *Sync Now* → show the counter drop to 0 and a
   `SYNC_COMPLETED` row appear.
