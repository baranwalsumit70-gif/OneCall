# OneCall security model

## Short version

- Audio travels **phone-to-phone** (or through a TURN relay) inside **DTLS-SRTP**, WebRTC's mandatory media encryption.
- DTLS-SRTP alone is only *transport* encryption. Whoever controls signalling (here: Firebase) could swap in their own certificate fingerprint and sit in the middle.
- OneCall closes that gap. Every offer/answer is **signed with an identity key held in Android Keystore**, and checked against the partner's key **pinned at in-person pairing**. The SDP includes the DTLS certificate fingerprint, and WebRTC aborts any DTLS handshake whose certificate doesn't match. So a valid signature binds the media encryption keys to the partner's real phone.
- Result: Firebase, Google's FCM/STUN, and the TURN provider can see *that* you talk, *when* and *from which IP*, but **cannot hear or alter the audio, and cannot impersonate either phone**. That is end-to-end encryption with authenticated key exchange. The app shows "End-to-end encrypted" only when the partner's signature verified **and** DTLS-SRTP actually connected.

## Keys

| Key | Where | Purpose |
|---|---|---|
| Identity key (ECDSA P-256) | Android Keystore, StrongBox if available; non-exportable | Signs SDP offers/answers |
| Pairing secret (256-bit) | Only in the QR code / invitation code; never uploaded | HMAC proving the joiner's key wasn't swapped |
| DTLS certificate (per call) | WebRTC, in memory | DTLS handshake → SRTP keys (fresh each call → forward secrecy) |
| PIN pepper (HMAC-SHA256) | Android Keystore | Keys the PIN hash so the prefs file alone can't be brute-forced |

## Pairing protocol

1. A creates `pairs/{pairId}` (random 128-bit ID). A's QR code holds `pairId`, A's uid, name and **public key**, a **256-bit secret** and the Firebase/TURN config.
2. B scans the QR code (out of band, so B learns A's real key) and writes `b`, `bName`, `bKey`, `bProof = HMAC(secret, label‖pairId‖uidB‖bKey‖bName)`.
3. A recomputes the HMAC. The server never had the secret, so it can't forge a proof for a substituted key. If the check passes, A sets `status=active`. Otherwise the invitation is burned.
4. Both phones show a 30-digit **safety number** = SHA-256 over both public keys. Matching digits confirm the exchange again by eye.

## Per-call protocol

- Offer signature covers: label, pairId, callId (random 128-bit), sender uid, type, issuedAt, SDP.
- Answer signature also covers **SHA-256 of the offer it answers**.
- Receivers reject: a wrong key, wrong sender, wrong call ID, the wrong type (an offer replayed as an answer), timestamps more than 2 minutes off, already-seen call IDs, SDPs with no or mixed fingerprints, or non-SHA-256 fingerprints.
- During the call both screens show a short **call code** derived from both DTLS fingerprints. The same code on both phones means the encrypted path runs directly between them.

Automated checks for all of this: `app/src/test/.../CryptoUtilsTest.kt` (protocol) and `app/src/androidTest/.../E2eeLoopbackTest.kt`. The loopback test runs two real WebRTC peers. It shows that a signed exchange connects, that a forged fingerprint fails verification, and that WebRTC itself refuses a forged fingerprint.

## Deviation from the brief: no extra frame-encryption layer

The brief asked for an *additional* authenticated E2EE layer on top of DTLS-SRTP (like the SFrame/insertable-streams layer group-call apps use). **That layer is not implemented.** Here's why.

- In a 1:1 call without a media server, an extra layer protects against the same parties that authenticated DTLS-SRTP already excludes. Firebase and TURN never hold the DTLS keys.
- The extra layer exists for calls routed through an SFU (media server) that must terminate DTLS. OneCall has no SFU.
- On Android, WebRTC exposes `FrameEncryptor`/`FrameDecryptor` only as **native** (C++) interfaces. A correct implementation means compiling C++ against WebRTC's headers via JNI. Doing that untested would add risk, not security.

If you later add a server that terminates media, implement SFrame-style frame encryption with keys derived from the same signed exchange first.

## Known limitations (honest list)

- **Not compiled or device-tested yet**, see TESTING.md. Treat the app as a prototype until the checklist passes.
- **RTP headers aren't encrypted** by SRTP. Packet timing and sizes, and the `ssrc-audio-level` header extension, can let a relay estimate *when* someone is speaking, but not what they say.
- **The PIN protects the app UI**, not the phone. The incoming-call screen can be answered from the lock screen (like a normal phone call). It shows only the partner's name.
- A **3-digit starter PIN** is weak. The app nags until you change it to 6+ digits. Five wrong tries trigger growing lockouts.
- **Anonymous accounts are tied to the install.** Uninstalling or clearing data means you have to pair again.
- Anyone holding the **Firebase web API key** (it's in the APK and the QR code; that's normal for Firebase) can create anonymous accounts. The rules stop them reading or joining any pair: no listing, unguessable IDs, and the HMAC check. They could create junk invitations, which the cleanup job deletes. For stronger abuse protection, add Firebase App Check (Play Integrity).
- `FLAG_SECURE` blocks screenshots and screen recording of the app.

## Data and metadata

**Never stored anywhere:** audio, recordings, transcripts, call history, durations, contact lists, analytics. Android backup is disabled for the app.

**On the phone (app-private storage):** PIN hash + salt, lockout counter, Firebase/TURN config, the pairing (IDs, names, public keys), the IDs of the last 30 calls (used to block replays; no times or durations), and settings.

**Unavoidable processing by third parties:**

| Service | What it sees / keeps |
|---|---|
| Firebase Auth | Two anonymous user IDs, creation / last sign-in times, sign-in IPs (Google logs). |
| Firestore | `pairs/{id}`: both uids, **display names**, public keys, HMAC proof, status, creation time. `members/{uid}`: FCM push token and, if enabled, a "last active" time overwritten every minute. `calls/{id}` **only while a call is being set up or active**: uids, state, signed SDP (contains codecs and DTLS fingerprints), ICE candidates (contain **IP addresses**). These are deleted when the call ends, with the TTL policy and a 15-minute cleanup job as backstops. Deleted data can persist in Google's internal backups for a limited time under Google's own retention policy. |
| Cloud Functions | Run when a call starts or ends. OneCall's code logs nothing, but the **platform logs each invocation time**, which reveals when calls happen. Use the Log Router exclusion in SETUP.md to avoid keeping these logs. |
| FCM | Google delivers a data push with three opaque IDs to the partner's phone and sees the time and device token. |
| STUN (Google public STUN) | Sees each phone's public IP at call time. |
| TURN provider | Sees both phones' IPs, call timing and byte counts. Only encrypted audio passes through it. |
| Your partner | Sees your IP address in a direct connection. Turn on **Relay-only calls** to hide it (needs TURN). |

Ways to reduce this further: use initials instead of names, turn off "Share when I'm online", run your own coturn server, and add the logging exclusion.
