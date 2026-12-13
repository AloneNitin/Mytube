import { initializeApp } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";
import { getFirestore, FieldValue } from "firebase-admin/firestore";
import { onDocumentCreated, onDocumentDeleted } from "firebase-functions/v2/firestore";
import { logger } from "firebase-functions";
import { onCall, HttpsError } from "firebase-functions/v2/https";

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


/**
 * Atomically reserves a normalized username and updates the UID-keyed public
 * profile. This callable is groundwork only until the Android profile editor
 * is switched to call it; do not deploy independently of that client rollout.
 */
export const claimKlyroUsername = onCall(async (request) => {
  const uid = request.auth?.uid;
  if (!uid) throw new HttpsError("unauthenticated", "Sign in to choose a username.");

  const supplied = request.data?.username;
  if (typeof supplied !== "string") {
    throw new HttpsError("invalid-argument", "A username is required.");
  }
  const username = supplied.trim().normalize("NFKC").toLowerCase();
  const valid = username.length >= 3 && username.length <= 30 &&
    !username.includes("..") &&
    /^[\\p{L}\\p{N}][\\p{L}\\p{N}._]*[\\p{L}\\p{N}]$/u.test(username);
  if (!valid) {
    throw new HttpsError(
      "invalid-argument",
      "Username must be 3–30 characters, start and end with a letter or number, and use letters, numbers, dots or underscores."
    );
  }

  const profileRef = db.doc(`public_profiles/${uid}`);
  const claimRef = db.doc(`username_claims/${encodeURIComponent(username)}`);
  await db.runTransaction(async (tx) => {
    const profile = await tx.get(profileRef);
    const claim = await tx.get(claimRef);
    if (!profile.exists || profile.get("uid") !== uid) {
      throw new HttpsError("failed-precondition", "Your public profile is not ready for username changes.");
    }
    if (claim.exists && claim.get("uid") !== uid) {
      throw new HttpsError("already-exists", "That username is already taken.");
    }

    const previous = typeof profile.get("username") === "string"
      ? profile.get("username").trim().normalize("NFKC").toLowerCase()
      : "";
    let previousClaim = null;
    let releasePreviousClaim = false;
    if (previous && previous !== username) {
      previousClaim = db.doc(`username_claims/${encodeURIComponent(previous)}`);
      const previousSnapshot = await tx.get(previousClaim);
      releasePreviousClaim = previousSnapshot.exists && previousSnapshot.get("uid") === uid;
    }

    // Complete every transaction read before scheduling any writes.
    if (releasePreviousClaim && previousClaim) tx.delete(previousClaim);
    tx.set(claimRef, {
      uid,
      username,
      updatedAt: FieldValue.serverTimestamp()
    });
    tx.update(profileRef, {
      username,
      updatedAt: FieldValue.serverTimestamp()
    });
  });

  return { username };
});


/**
 * Owner-only staff role management. The owner claim is provisioned out-of-band
 * with the one-time Admin SDK bootstrap script; no client can grant itself a role.
 */
export const setKlyroStaffRole = onCall(async (request) => {
  const caller = request.auth;
  if (!caller || caller.token.klyroRole !== "owner") {
    throw new HttpsError("permission-denied", "Only the verified platform owner can manage staff roles.");
  }
  const targetUid = request.data?.uid;
  const role = request.data?.role;
  if (typeof targetUid !== "string" || targetUid.length < 1 || targetUid.length > 128) {
    throw new HttpsError("invalid-argument", "A valid target UID is required.");
  }
  if (!["admin", "moderator", "support", "user"].includes(role)) {
    throw new HttpsError("invalid-argument", "Unsupported staff role.");
  }
  if (targetUid === caller.uid) {
    throw new HttpsError("failed-precondition", "The owner account cannot change its own role.");
  }

  const auth = getAuth();
  const target = await auth.getUser(targetUid);
  const existingClaims = { ...target.customClaims };
  if (existingClaims.klyroRole === "owner") {
    throw new HttpsError("failed-precondition", "The platform owner role cannot be changed here.");
  }
  if (role === "user") {
    delete existingClaims.klyroRole;
    delete existingClaims.admin;
  } else {
    existingClaims.klyroRole = role;
    existingClaims.admin = role === "admin";
  }

  await auth.setCustomUserClaims(targetUid, existingClaims);
  await db.collection("owner_audit_logs").add({
    actorUid: caller.uid,
    targetUid,
    action: role === "user" ? "staff_role_removed" : "staff_role_assigned",
    role,
    createdAt: FieldValue.serverTimestamp()
  });
  return { uid: targetUid, role };
});


// Owner console controls are exported separately to keep privileged workflows isolated.
export { setKlyroPlatformFlags, publishKlyroAnnouncement, getKlyroOwnerOverview } from "./ownerControls";

export { setKlyroUserModeration } from "./ownerControls";

export { getKlyroOwnerReportQueue, reviewKlyroReport } from "./ownerControls";

export { getKlyroOwnerAuditHistory } from "./ownerControls";

export { getKlyroSupportAccountSummary, recordKlyroSupportOutcome } from "./ownerControls";
