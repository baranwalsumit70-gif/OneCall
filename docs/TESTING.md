# Testing checklist

Legend: ✅ verified · 🧪 automated test written, runs in CI (not yet run) · 📱 manual check on two phones · ⏳ not yet done

**Current state:** the Android source has **not been compiled**. The environment it was written in had no access to Google's Maven/SDK servers. Library versions are pinned in `gradle/libs.versions.toml`; if the first CI build reports a version problem, bump that entry. Nothing below is ✅ for the Android app until CI passes and you've done the phone checks.

| # | Requirement | How it's checked | Status |
|---|---|---|---|
| 0 | Cloud Functions compile | `tsc` build of `firebase/functions` | ✅ (compiled; module exports load) |
| 1 | Both accounts can register | Rules tests (`pairing` suite) + 📱 pair two phones | 🧪 📱 ⏳ |
| 2 | Only the two paired accounts can communicate | Rules tests: outsiders can't read/list pairs, call, read signalling; key swap blocked. Unit: pair-proof + signature tests | 🧪 ⏳ |
| 3 | Both can initiate calls | 📱 call A→B and B→A | 📱 ⏳ |
| 4 | Incoming notifications work | 📱 app in background, app swiped away, screen locked | 📱 ⏳ |
| 5 | Voice works on different networks | 📱 Wi-Fi↔Wi-Fi, Wi-Fi↔mobile data, mobile↔mobile (different carriers), with and without TURN, relay-only on | 📱 ⏳ |
| 6 | Encryption is verified | Unit: `CryptoUtilsTest` (tamper / key substitution / replay / binding). Device: `E2eeLoopbackTest` (signed exchange connects; forged fingerprint refused by our check **and** by WebRTC). 📱 same call code on both screens | 🧪 📱 ⏳ |
| 7 | Microphone permission works | 📱 deny → CALL disabled + answer asks again; allow → works. Mic only starts after CALL/Answer (foreground service type `microphone`) | 📱 ⏳ |
| 8 | No call recordings created | Code review: no `MediaRecorder`/file writes; 📱 check app storage size before/after calls (Settings → Apps → OneCall → Storage) | ✅ code review · 📱 ⏳ |
| 9 | No call history stored | Code review: CallState in memory only; only last 30 random call IDs kept for replay protection. Firestore: `calls` empty after hang-up (check console) | ✅ code review · 📱 ⏳ |
| 10 | Calls disconnect correctly | 📱 hang up from each side, from the notification, by swiping the app away, by turning on airplane mode (should end within ~15 s) | 📱 ⏳ |
| 11 | Works after being backgrounded | 📱 start call, lock screen 2 min, switch apps; receive a call after the app has been closed overnight | 📱 ⏳ |
| 12 | PIN stored hashed, never logged | Device: `PinManagerTest`; code review: no `Log` of PIN; release build strips `Log.d/i/v` | 🧪 ✅ code review |
| 13 | Inactivity lock | 📱 idle past the timeout → PIN screen; background > 15 s → PIN screen | 📱 ⏳ |
| 14 | PIN UI | Device: `PinScreenUiTest` | 🧪 ⏳ |
| 15 | Keystore key is non-exportable | Device: `IdentityKeysTest` | 🧪 ⏳ |

## Running the tests

- **Everything in CI:** push to GitHub. For emulator tests: Actions → Build OneCall → Run workflow → tick *instrumented tests*.
- Locally: `./gradlew testDebugUnitTest` · `./gradlew connectedDebugAndroidTest` (device/emulator attached) · `cd firebase/rules-tests && npm ci && npm run emulate`.
