import { applicationDefault, initializeApp } from "firebase-admin/app";
import { FieldPath, FieldValue, getFirestore } from "firebase-admin/firestore";

const EXPECTED_PROJECT = "mytube-64f4b";
const args = new Set(process.argv.slice(2));
const projectArg = process.argv.find((arg) => arg.startsWith("--project="))?.slice("--project=".length);
const confirmedProject = process.argv.find((arg) => arg.startsWith("--confirm-project="))?.slice("--confirm-project=".length);
const apply = args.has("--apply");

if (!projectArg) {
  throw new Error("Pass --project=<Firebase project ID>. This script is dry-run unless --apply is also supplied.");
}
if (projectArg !== EXPECTED_PROJECT) {
  throw new Error(`Refusing unexpected project '${projectArg}'. Expected '${EXPECTED_PROJECT}'.`);
}
if (apply && confirmedProject !== EXPECTED_PROJECT) {
  throw new Error(`Apply requires --confirm-project=${EXPECTED_PROJECT} as a second explicit confirmation.`);
}

initializeApp({ credential: applicationDefault(), projectId: projectArg });
const db = getFirestore();

type Edge = { follower?: unknown; following?: unknown; created?: unknown };

function validEdge(id: string, data: Edge): { follower: string; following: string; created: number } | null {
  const { follower, following, created } = data;
  if (typeof follower !== "string" || !follower || follower.length > 128) return null;
  if (typeof following !== "string" || !following || following.length > 128) return null;
  if (follower === following || id !== follower + "_" + following) return null;
  if (typeof created !== "number" || !Number.isFinite(created) || created < 0) return null;
  return { follower, following, created };
}

async function main() {
  let cursor: FirebaseFirestore.QueryDocumentSnapshot | undefined;
  let scanned = 0;
  let valid = 0;
  let invalid = 0;
  let written = 0;

  while (true) {
    let query = db.collection("follows").orderBy(FieldPath.documentId()).limit(400);
    if (cursor) query = query.startAfter(cursor);
    const page = await query.get();
    if (page.empty) break;

    for (const snapshot of page.docs) {
      scanned += 1;
      const edge = validEdge(snapshot.id, snapshot.data() as Edge);
      if (!edge) {
        invalid += 1;
        continue;
      }
      valid += 1;
      if (!apply) continue;

      const canonicalRef = db.doc(`follows/${snapshot.id}`);
      const followerProjection = db.doc(`public_relationships/${edge.following}/followers/${edge.follower}`);
      const followingProjection = db.doc(`public_relationships/${edge.follower}/following/${edge.following}`);
      const projected = await db.runTransaction(async (tx) => {
        // Re-check canonical state at commit time. A stale page snapshot must
        // never recreate a projection after the user has unfollowed.
        const currentSnapshot = await tx.get(canonicalRef);
        if (!currentSnapshot.exists) return false;
        const current = validEdge(snapshot.id, currentSnapshot.data() as Edge);
        if (!current || current.follower !== edge.follower || current.following !== edge.following) return false;
        // Match the live trigger's generation marker so a delayed delete
        // event can distinguish this edge from a rapid re-follow, even when
        // both generations reuse the same client-provided created timestamp.
        const generation = currentSnapshot.createTime?.toMillis() ?? current.created;
        const common = {
          created: current.created,
          generation,
          projectedAt: FieldValue.serverTimestamp()
        };
        tx.set(followerProjection, { uid: current.follower, ...common }, { merge: true });
        tx.set(followingProjection, { uid: current.following, ...common }, { merge: true });
        return true;
      });
      if (projected) written += 2;
    }
    cursor = page.docs[page.docs.length - 1];
    if (page.size < 400) break;
  }

  console.log(JSON.stringify({
    mode: apply ? "APPLY" : "DRY_RUN",
    projectId: projectArg,
    scannedCanonicalEdges: scanned,
    validEdges: valid,
    invalidEdgesSkipped: invalid,
    projectionDocumentsWritten: apply ? written : 0,
    projectionDocumentsThatWouldBeWritten: apply ? undefined : valid * 2
  }, null, 2));
}

main().catch((error: unknown) => {
  console.error("Follow projection backfill failed", error);
  process.exitCode = 1;
});
