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
  await db.runTransaction(async (tx) => {
    // Re-read the canonical edge so a delayed create event cannot resurrect
    // projections after a rapid unfollow.
    const canonical = await tx.get(snapshot.ref);
    if (!canonical.exists) return;
    const current = parseEdge(event.params.edgeId, canonical.data() as FollowEdge);
    if (!current) return;
    const projectedAt = FieldValue.serverTimestamp();
    // createTime distinguishes two separate follow generations even if their
    // client-provided "created" values happen to be identical.
    const generation = canonical.createTime?.toMillis() ?? current.created;
    tx.set(followersRef, {
      uid: current.follower,
      created: current.created,
      generation,
      projectedAt
    });
    tx.set(followingRef, {
      uid: current.following,
      created: current.created,
      generation,
      projectedAt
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
    const [canonical, followersProjection, followingProjection] = await Promise.all([
      tx.get(canonicalRef),
      tx.get(followersRef),
      tx.get(followingRef)
    ]);
    if (canonical.exists) return;

    // A fast re-follow may already have produced a newer projection before
    // this delayed delete trigger runs. Delete only projections belonging to
    // the deleted document generation. Legacy backfill rows without a
    // generation are matched by their canonical created value.
    const deletedGeneration = snapshot.createTime?.toMillis() ?? edge.created;
    const belongsToDeletedEdge = (data: { generation?: unknown; created?: unknown } | undefined) => {
      if (!data) return false;
      if (typeof data.generation === "number") {
        return data.generation === deletedGeneration;
      }
      return data.created === edge.created;
    };
    if (followersProjection.exists && belongsToDeletedEdge(followersProjection.data())) {
      tx.delete(followersRef);
    }
    if (followingProjection.exists && belongsToDeletedEdge(followingProjection.data())) {
      tx.delete(followingRef);
    }
  });
});
