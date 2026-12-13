import { initializeApp, applicationDefault } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";

/**
 * One-time owner bootstrap. Run only in a trusted environment with
 * GOOGLE_APPLICATION_CREDENTIALS set to a Firebase service-account file and
 * KLYRO_OWNER_UID set to the verified Firebase Auth UID of the founder.
 */
async function main() {
  const uid = process.env.KLYRO_OWNER_UID?.trim();
  if (!uid || uid.length > 128) {
    throw new Error("Set KLYRO_OWNER_UID to the verified founder Firebase Auth UID.");
  }
  initializeApp({ credential: applicationDefault() });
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
