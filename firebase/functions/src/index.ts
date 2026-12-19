/**
 * OneCall backend. Its only jobs: wake the partner's phone with a data-only push that carries opaque IDs,
 * and delete signalling data. It never sees audio and cannot forge calls: offers/answers are signed with keys
 * that live in each phone's Android Keystore.
 *
 * Nothing here logs names, tokens, SDP or IDs.
 */
import { initializeApp } from "firebase-admin/app";
import { getFirestore, Timestamp } from "firebase-admin/firestore";
import { getMessaging } from "firebase-admin/messaging";
import { setGlobalOptions } from "firebase-functions/v2";
import { onDocumentCreated, onDocumentDeleted, onDocumentUpdated } from "firebase-functions/v2/firestore";
import { onSchedule } from "firebase-functions/v2/scheduler";

initializeApp();
const db = getFirestore();

// Must match your Firestore location (SETUP.md uses asia-south1 / Mumbai).
const REGION = process.env.ONECALL_REGION ?? "asia-south1";
setGlobalOptions({ region: REGION, maxInstances: 3, memory: "256MiB" });

const CALL_MAX_AGE_MS = 10 * 60 * 1000;
const INVITE_MAX_AGE_MS = 60 * 60 * 1000;

async function tokenOf(pairId: string, uid: string): Promise<string | null> {
  const snap = await db.doc(`pairs/${pairId}/members/${uid}`).get();
  const t = snap.get("fcmToken");
  return typeof t === "string" && t.length > 0 ? t : null;
}

async function push(pairId: string, uid: string, type: "call" | "end", callId: string): Promise<void> {
  const token = await tokenOf(pairId, uid);
  if (!token) return;
  try {
    await getMessaging().send({
      token,
      data: { t: type, p: pairId, c: callId },
      android: { priority: "high", ttl: type === "call" ? 45_000 : 60_000 },
    });
  } catch {
    // Stale token etc. Intentionally not logged.
  }
}

/** New call document → ring the callee. */
export const ringPartner = onDocumentCreated("pairs/{pairId}/calls/{callId}", async (event) => {
  const call = event.data?.data();
  if (!call) return;
  const { pairId, callId } = event.params;
  const pair = (await db.doc(`pairs/${pairId}`).get()).data();
  if (!pair || pair.status !== "active") return;
  const expectedTo = call.from === pair.a ? pair.b : call.from === pair.b ? pair.a : null;
  if (!expectedTo || call.to !== expectedTo || call.state !== "ringing") return;
  await push(pairId, expectedTo, "call", callId);
});

/** Caller hung up / timed out while ringing → stop the callee's ringing. */
export const stopRinging = onDocumentUpdated("pairs/{pairId}/calls/{callId}", async (event) => {
  const before = event.data?.before.data();
  const after = event.data?.after.data();
  if (!before || !after) return;
  if (before.state === "ringing" && ["ended", "missed"].includes(after.state)) {
    await push(event.params.pairId, after.to, "end", event.params.callId);
  }
});

export const stopRingingOnDelete = onDocumentDeleted("pairs/{pairId}/calls/{callId}", async (event) => {
  const before = event.data?.data();
  if (before?.state === "ringing") await push(event.params.pairId, before.to, "end", event.params.callId);
});

/** Revoked or rejected pair → delete the pair and everything under it. */
export const purgePair = onDocumentUpdated("pairs/{pairId}", async (event) => {
  const after = event.data?.after.data();
  if (after && ["revoked", "rejected"].includes(after.status)) {
    await db.recursiveDelete(db.doc(`pairs/${event.params.pairId}`));
  }
});

/** Backstop: remove leftover call signalling and unused invitations. */
export const cleanup = onSchedule({ schedule: "every 15 minutes", region: REGION }, async () => {
  const callCutoff = Timestamp.fromMillis(Date.now() - CALL_MAX_AGE_MS);
  const stale = await db.collectionGroup("calls").where("createdAt", "<", callCutoff).get();
  await Promise.all(stale.docs.map((d) => db.recursiveDelete(d.ref)));

  const inviteCutoff = Timestamp.fromMillis(Date.now() - INVITE_MAX_AGE_MS);
  const invites = await db.collection("pairs").where("status", "==", "pending").where("createdAt", "<", inviteCutoff).get();
  await Promise.all(invites.docs.map((d) => db.recursiveDelete(d.ref)));
});
