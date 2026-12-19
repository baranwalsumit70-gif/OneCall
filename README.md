# OneCall

A private two-person voice line. One tap calls your partner; nobody else can find you, call you, or join.

- Kotlin · Jetpack Compose · Material 3 · WebRTC (audio only) · Firebase Auth / Firestore / Cloud Functions / FCM · Android Keystore
- Min Android 8.0 (API 26), target Android 15 (API 35)
- Black-and-white UI; launcher icon is a minimal analog clock (no phone symbol)

**Status:** the source is complete but has not been compiled yet. The build environment it was written in could not reach Google's Android servers. Build it with the included GitHub Actions workflow or in Android Studio. See [docs/TESTING.md](docs/TESTING.md) for what is verified and what still needs to be checked on two real phones.

## What's in the box

| Path | What |
|---|---|
| `app/` | Android app |
| `app/src/main/java/com/onecall/app/security` | PIN hashing + lockout, Keystore identity key, signed key exchange, app lock |
| `app/src/main/java/com/onecall/app/data` | Runtime Firebase config, pairing protocol, presence |
| `app/src/main/java/com/onecall/app/call` | WebRTC engine, call state machine, signalling, foreground service, call notifications |
| `app/src/main/java/com/onecall/app/ui` | 8 screens: PIN lock, pairing, dashboard, partner, incoming, outgoing, active call, settings (+ change PIN) |
| `app/src/test` | JVM unit tests (crypto protocol, PIN hashing, invite codec) |
| `app/src/androidTest` | Device tests (Keystore, PIN manager, PIN screen UI, two-peer WebRTC E2EE loopback) |
| `firebase/firestore.rules` | Two-member-only security rules |
| `firebase/functions` | Push-to-ring + cleanup Cloud Functions (TypeScript) |
| `firebase/rules-tests` | Security-rule tests for the Firestore emulator |
| `.github/workflows/build.yml` | CI: unit tests → debug APK (→ signed release APK if secrets set), emulator tests, backend checks |

## Start here

1. [docs/SETUP.md](docs/SETUP.md): Firebase, TURN, building the APK, installing on both phones, pairing.
2. [docs/SECURITY.md](docs/SECURITY.md): how the encryption works, what it does and doesn't protect, and which metadata is unavoidable.
3. [docs/TESTING.md](docs/TESTING.md): the test checklist and its current status.

No Firebase config, TURN credentials, private keys or signing keys are in this repository. Firebase config is imported on the phone at runtime and shared with the partner's phone through the pairing QR code.
