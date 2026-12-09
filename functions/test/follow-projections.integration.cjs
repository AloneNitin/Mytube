const assert = require("node:assert/strict");
const { initializeApp, deleteApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");

const projectId = "demo-klyro-functions";
const app = initializeApp({ projectId }, "follow-projection-integration");
const db = getFirestore(app);

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

async function waitFor(check, description, timeoutMs = 20000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    const value = await check();
    if (value) return value;
    await sleep(250);
  }
  throw new Error("Timed out waiting for " + description);
}

async function readPair(follower, following) {
  const [asFollower, asFollowing] = await Promise.all([
    db.doc(`public_relationships/${following}/followers/${follower}`).get(),
    db.doc(`public_relationships/${follower}/following/${following}`).get()
  ]);
  return { asFollower, asFollowing };
}

async function main() {
  const follower = "integration_follower";
  const following = "integration_creator";
  const edgeRef = db.doc(`follows/${follower}_${following}`);
  const [followersRef, followingRef] = [
    db.doc(`public_relationships/${following}/followers/${follower}`),
    db.doc(`public_relationships/${follower}/following/${following}`)
  ];

  try {
    await edgeRef.delete();
    await followersRef.delete();
    await followingRef.delete();

    // Create: both directional projections must eventually appear.
    await edgeRef.set({ follower, following, created: 1001 });
    await waitFor(async () => {
      const pair = await readPair(follower, following);
      return pair.asFollower.exists && pair.asFollowing.exists &&
        pair.asFollower.get("created") === 1001 &&
        pair.asFollowing.get("created") === 1001;
    }, "both projections after follow create");
    const createdPair = await readPair(follower, following);
    assert.equal(createdPair.asFollower.get("uid"), follower);
    assert.equal(createdPair.asFollowing.get("uid"), following);
    assert.equal(typeof createdPair.asFollower.get("generation"), "number");
    assert.equal(createdPair.asFollower.get("generation"), createdPair.asFollowing.get("generation"));
    const expectedFields = ["created", "generation", "projectedAt", "uid"];
    assert.deepEqual(Object.keys(createdPair.asFollower.data()).sort(), expectedFields);
    assert.deepEqual(Object.keys(createdPair.asFollowing.data()).sort(), expectedFields);
    console.log("PASS: follow creates minimal, matching directional projections");

    // Delete: both projections must eventually disappear.
    await edgeRef.delete();
    await waitFor(async () => {
      const pair = await readPair(follower, following);
      return !pair.asFollower.exists && !pair.asFollowing.exists;
    }, "both projections after unfollow");
    console.log("PASS: unfollow removes both projections");

    // Rapid re-follow: a new generation must survive delayed delete delivery.
    await edgeRef.set({ follower, following, created: 2002 });
    await edgeRef.delete();
    await edgeRef.set({ follower, following, created: 3003 });
    await waitFor(async () => {
      const pair = await readPair(follower, following);
      return pair.asFollower.exists && pair.asFollowing.exists &&
        pair.asFollower.get("created") === 3003 &&
        pair.asFollowing.get("created") === 3003;
    }, "new projections after rapid re-follow");
    await sleep(1500);
    const finalPair = await readPair(follower, following);
    assert.equal(finalPair.asFollower.get("created"), 3003);
    assert.equal(finalPair.asFollowing.get("created"), 3003);
    console.log("PASS: rapid re-follow retains the newest projections");

    // Malformed canonical IDs must never produce a relationship projection.
    const malformedRef = db.doc("follows/malformed_edge");
    const malformedProjection = db.doc("public_relationships/integration_creator/followers/malformed_follower");
    await malformedRef.set({ follower: "malformed_follower", following, created: 4004 });
    await sleep(1200);
    assert.equal((await malformedProjection.get()).exists, false);
    await malformedRef.delete();
    console.log("PASS: malformed canonical edges are ignored");
  } finally {
    await edgeRef.delete();
    await followersRef.delete();
    await followingRef.delete();
    await deleteApp(app);
  }
}

main().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
