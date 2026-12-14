import { applicationDefault, initializeApp } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";
import { FieldValue, getFirestore } from "firebase-admin/firestore";

/**
 * One-time owner bootstrap. Run only in a trusted environment with Admin SDK
 * credentials and the explicitly verified founder Firebase Auth UID.
 * A Firestore registry prevents accidentally provisioning multiple owners.
 */
async function main() {
  const uid = process.env.KLYRO_OWNER_UID?.trim();
  if (!uid || uid.length > 128) {
    throw new Error("Set KLYRO_OWNER_UID to the verified founder Firebase Auth UID.");
  }
  if (process.env.KLYRO_OWNER_BOOTSTRAP_CONFIRM !== "I_UNDERSTAND") {
    throw new Error("Set KLYRO_OWNER_BOOTSTRAP_CONFIRM=I_UNDERSTAND to confirm the one-time owner assignment.");
  }

  initializeApp({ credential: applicationDefault() });
  const db = getFirestore();
  const registryRef = db.doc("platform_config/owner");
  await db.runTransaction(async (tx) => {
    const registry = await tx.get(registryRef);
    if (registry.exists && registry.get("ownerUid") !== uid) {
      throw new Error("A different platform owner is already registered. Use a separately reviewed ownership-transfer process.");
    }
    if (!registry.exists) {
      tx.create(registryRef, {
        ownerUid: uid,
        createdAt: FieldValue.serverTimestamp(),
        bootstrapVersion: 1
      });
    }
  });

  const auth = getAuth();
  const user = await auth.getUser(uid);
  const claims = { ...user.customClaims, klyroRole: "owner", admin: true };
  await auth.setCustomUserClaims(uid, claims);
  console.log("Owner role assigned to verified UID:", uid);
  console.log("Ask the owner to sign out and sign in again to refresh custom claims.");
}

main().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
