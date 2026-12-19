// Security-rule tests: run with `npm run emulate` (starts the Firestore emulator).
import { readFileSync } from "node:fs";
import { initializeTestEnvironment, assertFails, assertSucceeds } from "@firebase/rules-unit-testing";
import { doc, setDoc, getDoc, updateDoc, deleteDoc, collection, getDocs, serverTimestamp, Timestamp } from "firebase/firestore";

let env;
const PAIR = "pair_unguessable_123";
const offer = { type: "offer", sdp: "v=0", issuedAt: 1, sig: "x" };

before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-onecall",
    firestore: { rules: readFileSync("../firestore.rules", "utf8"), host: "127.0.0.1", port: 8080 },
  });
});
after(async () => env.cleanup());
beforeEach(async () => env.clearFirestore());

const db = (uid) => env.authenticatedContext(uid).firestore();
const anon = () => env.unauthenticatedContext().firestore();

async function createInvite() {
  await assertSucceeds(setDoc(doc(db("alice"), "pairs", PAIR), {
    a: "alice", aName: "Me", aKey: "KEY_A", b: null, bName: null, bKey: null, bProof: null,
    status: "pending", createdAt: serverTimestamp(),
  }));
}
async function join(uid = "barsha") {
  return updateDoc(doc(db(uid), "pairs", PAIR), { b: uid, bName: "Barsha", bKey: "KEY_B", bProof: "P", status: "joined" });
}
async function activePair() {
  await createInvite();
  await assertSucceeds(join());
  await assertSucceeds(updateDoc(doc(db("alice"), "pairs", PAIR), { status: "active" }));
}
const newCall = (from, to) => ({ from, to, state: "ringing", offer, createdAt: serverTimestamp(), expireAt: Timestamp.fromMillis(Date.now() + 600000) });

describe("pairing", () => {
  it("rejects unauthenticated access", async () => {
    await assertFails(getDoc(doc(anon(), "pairs", PAIR)));
  });
  it("lets an inviter create a pending pair only for itself", async () => {
    await createInvite();
    await assertFails(setDoc(doc(db("mallory"), "pairs", "p2"), {
      a: "alice", aName: "x", aKey: "k", b: null, bName: null, bKey: null, bProof: null, status: "pending", createdAt: serverTimestamp(),
    }));
  });
  it("never allows listing pairs (no discovery)", async () => {
    await createInvite();
    await assertFails(getDocs(collection(db("alice"), "pairs")));
    await assertFails(getDocs(collection(db("mallory"), "pairs")));
  });
  it("lets exactly one joiner claim the seat", async () => {
    await createInvite();
    await assertSucceeds(join("barsha"));
    await assertFails(join("mallory"));
  });
  it("forbids the inviter from joining its own pair", async () => {
    await createInvite();
    await assertFails(join("alice"));
  });
  it("only the inviter can activate", async () => {
    await createInvite(); await join();
    await assertFails(updateDoc(doc(db("barsha"), "pairs", PAIR), { status: "active" }));
    await assertSucceeds(updateDoc(doc(db("alice"), "pairs", PAIR), { status: "active" }));
  });
  it("hides the pair from outsiders", async () => {
    await activePair();
    await assertFails(getDoc(doc(db("mallory"), "pairs", PAIR)));
    await assertSucceeds(getDoc(doc(db("barsha"), "pairs", PAIR)));
  });
  it("members can revoke; outsiders cannot", async () => {
    await activePair();
    await assertFails(updateDoc(doc(db("mallory"), "pairs", PAIR), { status: "revoked" }));
    await assertSucceeds(updateDoc(doc(db("barsha"), "pairs", PAIR), { status: "revoked" }));
  });
  it("members cannot swap keys after pairing", async () => {
    await activePair();
    await assertFails(updateDoc(doc(db("alice"), "pairs", PAIR), { bKey: "EVIL" }));
  });
});

describe("calls", () => {
  it("only paired members can place calls, only to each other", async () => {
    await activePair();
    await assertSucceeds(setDoc(doc(db("alice"), "pairs", PAIR, "calls", "c1"), newCall("alice", "barsha")));
    await assertSucceeds(setDoc(doc(db("barsha"), "pairs", PAIR, "calls", "c2"), newCall("barsha", "alice")));
    await assertFails(setDoc(doc(db("mallory"), "pairs", PAIR, "calls", "c3"), newCall("mallory", "alice")));
    await assertFails(setDoc(doc(db("alice"), "pairs", PAIR, "calls", "c4"), newCall("alice", "mallory")));
    await assertFails(setDoc(doc(db("alice"), "pairs", PAIR, "calls", "c5"), newCall("barsha", "alice")));
  });
  it("no calls before the pair is active", async () => {
    await createInvite(); await join();
    await assertFails(setDoc(doc(db("alice"), "pairs", PAIR, "calls", "c1"), newCall("alice", "barsha")));
  });
  it("only the callee can attach an answer", async () => {
    await activePair();
    await setDoc(doc(db("alice"), "pairs", PAIR, "calls", "c1"), newCall("alice", "barsha"));
    const answer = { answer: { ...offer, type: "answer" }, state: "accepted" };
    await assertFails(updateDoc(doc(db("alice"), "pairs", PAIR, "calls", "c1"), answer));
    await assertSucceeds(updateDoc(doc(db("barsha"), "pairs", PAIR, "calls", "c1"), answer));
  });
  it("outsiders cannot read signalling or candidates", async () => {
    await activePair();
    await setDoc(doc(db("alice"), "pairs", PAIR, "calls", "c1"), newCall("alice", "barsha"));
    await assertFails(getDoc(doc(db("mallory"), "pairs", PAIR, "calls", "c1")));
    await assertFails(getDocs(collection(db("mallory"), "pairs", PAIR, "calls", "c1", "candidates")));
  });
  it("revoked pairs can no longer call", async () => {
    await activePair();
    await updateDoc(doc(db("alice"), "pairs", PAIR), { status: "revoked" });
    await assertFails(setDoc(doc(db("barsha"), "pairs", PAIR, "calls", "c9"), newCall("barsha", "alice")));
  });
  it("members can delete call data", async () => {
    await activePair();
    await setDoc(doc(db("alice"), "pairs", PAIR, "calls", "c1"), newCall("alice", "barsha"));
    await assertSucceeds(deleteDoc(doc(db("barsha"), "pairs", PAIR, "calls", "c1")));
  });
});

describe("members", () => {
  it("each member writes only its own token doc", async () => {
    await activePair();
    await assertSucceeds(setDoc(doc(db("alice"), "pairs", PAIR, "members", "alice"), { fcmToken: "t", lastSeen: serverTimestamp() }));
    await assertFails(setDoc(doc(db("alice"), "pairs", PAIR, "members", "barsha"), { fcmToken: "t" }));
    await assertFails(setDoc(doc(db("alice"), "pairs", PAIR, "members", "alice"), { fcmToken: "t", extra: 1 }));
    await assertFails(getDoc(doc(db("mallory"), "pairs", PAIR, "members", "alice")));
  });
});
