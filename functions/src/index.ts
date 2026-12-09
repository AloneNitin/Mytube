import { initializeApp } from "firebase-admin/app";
import { getFirestore, FieldValue } from "firebase-admin/firestore";
import { onDocumentCreated, onDocumentDeleted } from "firebase-functions/v2/firestore";
import { logger } from "firebase-functions";

initializeApp();
const db = getFirestore();

type FollowEdge = {
  follower?: unknown;
  following?: unknown;
  created?: unknown;
};

function parseEdge(id: string, value: FollowEdge): { follower: string; following: string; created: number } | null {
  const follower = value.follower;
  const following = value.following;
  const created = value.created;
  if (typeof follower !== "string" || !follower || follower.length > 128) return null;
  if (typeof following !== "string" || !following || following.length > 128) return null;
  if (follower === following || id !== follower + "_" + following) return null;
  if (typeof created !== "number" || !Number.isFinite(created) || created < 0) return null;
  return { follower, following, created };
}

function projectionRefs(edge: { follower: string; following: string }) {
  return [
    db.doc(`public_relationships/${edge.following}/followers/${edge.follower}`),
    db.doc(`public_relationships/${edge.follower}/following/${edge.following}`)
  ];
}

export const projectFollowCreated = onDocumentCreated("follows/{edgeId}", async (event) => {
  const snapshot = event.data;
  if (!snapshot) return;
  const edge = parseEdge(event.params.edgeId, snapshot.data() as FollowEdge);
  if (!edge) {
    logger.error("Ignoring malformed follow edge; no projection written", { edgeId: event.params.edgeId });
    return;
  }
  const [followersRef, followingRef] = projectionRefs(edge);
  const payload = {
    uid: edge.follower,
    created: edge.created,
    projectedAt: FieldValue.serverTimestamp()
  };
  await db.runTransaction(async (tx) => {
    // Re-read the canonical edge so a delayed create event cannot resurrect
    // projections after a rapid unfollow.
    const canonical = await tx.get(snapshot.ref);
    if (!canonical.exists) return;
    const current = parseEdge(event.params.edgeId, canonical.data() as FollowEdge);
    if (!current) return;
    tx.set(followersRef, payload);
    tx.set(followingRef, {
      uid: edge.following,
      created: edge.created,
      projectedAt: FieldValue.serverTimestamp()
    });
  });
});

export const projectFollowDeleted = onDocumentDeleted("follows/{edgeId}", async (event) => {
  const snapshot = event.data;
  if (!snapshot) return;
  const edge = parseEdge(event.params.edgeId, snapshot.data() as FollowEdge);
  if (!edge) {
    logger.error("Ignoring malformed deleted follow edge", { edgeId: event.params.edgeId });
    return;
  }
  const [followersRef, followingRef] = projectionRefs(edge);
  await db.runTransaction(async (tx) => {
    // If the same pair was followed again before this delete event ran,
    // retain the projection; the newer create event will ensure it exists.
    const canonicalRef = db.doc(`follows/${event.params.edgeId}`);
    const canonical = await tx.get(canonicalRef);
    if (canonical.exists) return;
    tx.delete(followersRef);
    tx.delete(followingRef);
  });
});
