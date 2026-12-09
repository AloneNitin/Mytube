const assert = require("node:assert/strict");
const { initializeApp, deleteApp } = require("../functions/node_modules/firebase-admin/app");
const { getFirestore } = require("../functions/node_modules/firebase-admin/firestore");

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
    console.log("PASS: follow creates both projections");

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
