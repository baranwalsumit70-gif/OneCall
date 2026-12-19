# OneCall setup

About 45 minutes, once. You need: a Google account, a GitHub account (or Android Studio), both phones, and a laptop for the Firebase step.

---

## 1. Create the Firebase project (laptop)

1. Go to <https://console.firebase.google.com> → **Add project** → name it e.g. `onecall-private`. **Turn Google Analytics off.**
2. **Upgrade to the Blaze plan** (bottom-left ⚙ → Usage and billing). Cloud Functions require it. Two people's calls should stay within the free usage, but add a **budget alert** (e.g. ₹100) in Google Cloud Billing to be safe.
3. **Build → Authentication → Get started → Sign-in method → Anonymous → Enable.** (OneCall accounts are anonymous accounts tied to each phone's Keystore key. No email or phone number is used.)
4. **Build → Firestore Database → Create database → Production mode → location `asia-south1 (Mumbai)`.**
   If you choose another location, set `ONECALL_REGION` to the same region before deploying functions.
5. **Project settings (⚙) → Your apps → Add app → Android**
   - Package name: `com.onecall.app`
   - Click **Register app** → **Download google-services.json**. Skip the remaining SDK steps; the project already handles them.
   - Keep this file private. Don't commit it (it's in `.gitignore`).

### Deploy the security rules and Cloud Functions

On the laptop, with Node.js 20 installed:

```bash
npm install -g firebase-tools
firebase login
cd OneCall/firebase
firebase use --add            # pick your project, alias "default"
(cd functions && npm ci)
firebase deploy --only firestore,functions
```

This uploads `firestore.rules`, the indexes, a **TTL policy** that auto-deletes call signalling (`calls.expireAt`), and five functions: `ringPartner`, `stopRinging`, `stopRingingOnDelete`, `purgePair`, `cleanup`.

Optional, recommended for privacy: in Google Cloud Console → **Logging → Log Router**, add an exclusion filter for `resource.type="cloud_run_revision"` or `"cloud_function"` for this project, so platform request logs (which record *when* functions ran) are not kept. See SECURITY.md.

---

## 2. TURN relay (recommended)

Many Indian mobile networks use carrier-grade NAT. A direct connection between two phones on mobile data then often fails, and a TURN relay is needed. The relay only ever sees encrypted audio.

Options:
- A hosted TURN service (Metered, Twilio Network Traversal, Cloudflare Calls TURN, Xirsys…). Copy the `turn:`/`turns:` URLs, username and credential.
- Your own `coturn` server on a small VPS.

Voice uses only around 30–50 kbit/s, so data use is small. You type these values on the first phone during pairing, and they travel to the second phone inside the QR code. You can change them later in Settings → Edit TURN server.

---

## 3. Get the APK

### Option A: GitHub Actions (no Android Studio needed)

1. Create a **private** repository on GitHub and push this folder to it.
2. Open the repo → **Actions** tab → the **Build OneCall** workflow runs automatically on push (or run it with **Run workflow**).
3. When it's green, open the run → **Artifacts** → download **OneCall-debug-apk** (a zip containing `app-debug.apk`).

Each CI run signs the debug APK with a throw-away key. Install the **same** APK file on both phones. To update later, uninstall first (that clears the pairing) or set up release signing (section 6).

### Option B: Android Studio

Open the `OneCall` folder → let Gradle sync → **Build → Build App Bundle(s) / APK(s) → Build APK(s)** → `app/build/outputs/apk/debug/app-debug.apk`.

---

## 4. Install on both phones

For each phone (yours and Barsha's):

1. Copy `app-debug.apk` to the phone (USB, Google Drive, Nearby Share).
2. Tap it. Android asks to allow **Install unknown apps** for the app you opened it from → allow → **Install**.
3. If Play Protect warns about an unknown developer → **More details → Install anyway**.

Then, on each phone:
- Open OneCall → PIN **401** → Settings → **Change PIN** (6+ digits).
- Allow **Microphone** and **Notifications** when asked.
- Android 14+: Settings → Incoming calls → **Notification settings** → allow **full-screen notifications**.
- **Battery:** Settings → Apps → OneCall → Battery → **Unrestricted**. On Xiaomi/Redmi/POCO also enable **Autostart**. On Oppo/Realme/Vivo allow **background activity** / **Auto launch**. Without this, calls may not ring while the app is closed.

---

## 5. Pair the two phones (together, in person)

**Phone A (you):**
1. **Create pairing** → your name.
2. **Import google-services.json** (copy the file to the phone first; you can delete it from Downloads afterwards).
3. Enter the TURN server (or leave empty to try without).
4. **Show pairing QR**.

**Phone B (Barsha):**
1. **Join with partner's code** → her name → **Scan QR code** → point at Phone A → **Join**.

Phone A checks Phone B's cryptographic proof automatically. Both phones then show a **30-digit safety number**. Check the digits match and tap **Numbers match** on both.

Done. Each of you sees the other's name and one CALL button.

The invitation code (the "Copy invitation code" button) works exactly like the QR code. Anyone who gets that code before Barsha uses it could pair in her place, so prefer the QR code in person. If you do send the code, compare the safety number over a voice call afterwards.

**Revoking:** Settings → **Revoke pairing** removes the pairing on both phones, deletes the identity key on that phone and makes the backend delete all pair data.

---

## 6. Release APK (when you're ready)

Create a signing key once, on your laptop, and keep it safe (losing it means you can't update the app without reinstalling):

```bash
keytool -genkeypair -v -keystore onecall-release.jks -alias onecall -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 onecall-release.jks > onecall-release.jks.b64
```

GitHub repo → Settings → Secrets and variables → Actions → add:
`ONECALL_KEYSTORE_B64` (contents of the .b64 file), `ONECALL_STORE_PASSWORD`, `ONECALL_KEY_ALIAS` (`onecall`), `ONECALL_KEY_PASSWORD`.

The next workflow run also uploads **OneCall-release-apk** (minified and signed). Locally, put the same four values (with `ONECALL_STORE_FILE=/path/to/onecall-release.jks`) in `local.properties` and run `./gradlew assembleRelease`.

---

## Troubleshooting

| Symptom | Fix |
|---|---|
| Call stays on "Connecting…" then fails | Add/repair the TURN server on **both** phones; try relay-only once to test it. |
| Partner's phone doesn't ring when the app is closed | Battery = Unrestricted + Autostart (section 4); check the functions deployed; open the app once so it publishes its push token. |
| Ringing but no full-screen call screen | Android 14+: allow full-screen notifications for OneCall. |
| "Couldn't create the pairing" | Anonymous auth not enabled, or rules not deployed. |
| Locked out after wrong PINs | Wait out the timer (30 s, doubling up to 15 min). |
