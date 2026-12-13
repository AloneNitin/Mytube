import { AggregateField, FieldValue, getFirestore } from "firebase-admin/firestore";
import { canHandleReports, canModerateAccounts, canUseSupportTools } from "./staffAccess.js";
import { onCall, HttpsError } from "firebase-functions/v2/https";


function requireOwner(request: { auth?: { uid: string; token: Record<string, unknown> } | null }): string {
  const caller = request.auth;
  if (!caller) throw new HttpsError("unauthenticated", "Sign in first.");
  if (caller.token.klyroRole !== "owner") {
    throw new HttpsError("permission-denied", "Only the verified platform owner can use this control.");
  }
  return caller.uid;
}


/** Report handling is the only operational capability granted to moderators. */
function requireReportStaff(request: { auth?: { uid: string; token: Record<string, unknown> } | null }): { uid: string; role: "owner" | "moderator" } {
  const caller = request.auth;
  if (!caller) throw new HttpsError("unauthenticated", "Sign in first.");
  const role = caller.token.klyroRole;
  if (!canHandleReports(role)) {
    throw new HttpsError("permission-denied", "Only the owner or an assigned moderator can handle reports.");
  }
  return { uid: caller.uid, role };
}

const FLAG_KEYS = new Set([
  "maintenanceMode",
  "registrationEnabled",
  "storiesEnabled",
  "reelsEnabled",
  "creatorSubscriptionsEnabled"
]);

/** Owner-only, allowlisted public platform switches. */
export const setKlyroPlatformFlags = onCall(async (request) => {
  const actorUid = requireOwner(request);
  const db = getFirestore();
  const supplied = request.data?.flags;
  if (!supplied || typeof supplied !== "object" || Array.isArray(supplied)) {
    throw new HttpsError("invalid-argument", "Provide a flags object.");
  }
  const entries = Object.entries(supplied as Record<string, unknown>);
  if (entries.length < 1 || entries.length > FLAG_KEYS.size ||
      entries.some(([key, value]) => !FLAG_KEYS.has(key) || typeof value !== "boolean")) {
    throw new HttpsError("invalid-argument", "Only supported boolean platform flags may be changed.");
  }

  const flags = Object.fromEntries(entries) as Record<string, boolean>;
  await db.doc("platform_config/public").set({
    ...flags,
    updatedAt: FieldValue.serverTimestamp(),
    updatedBy: actorUid
  }, { merge: true });

  await db.collection("owner_audit_logs").add({
    actorUid,
    action: "platform_flags_updated",
    changedFlags: flags,
    createdAt: FieldValue.serverTimestamp()
  });
  return { updated: Object.keys(flags) };
});

/** Creates a bounded announcement; publication is explicit and audited. */
export const publishKlyroAnnouncement = onCall(async (request) => {
  const actorUid = requireOwner(request);
  const db = getFirestore();
  const title = typeof request.data?.title === "string" ? request.data.title.trim() : "";
  const body = typeof request.data?.body === "string" ? request.data.body.trim() : "";
  const audience = request.data?.audience;

  if (title.length < 3 || title.length > 80) {
    throw new HttpsError("invalid-argument", "Announcement title must be 3–80 characters.");
  }
  if (body.length < 3 || body.length > 600) {
    throw new HttpsError("invalid-argument", "Announcement message must be 3–600 characters.");
  }
  if (audience !== "all" && audience !== "creators") {
    throw new HttpsError("invalid-argument", "Audience must be all or creators.");
  }

  const ref = db.collection("announcements").doc();
  await ref.create({
    title,
    body,
    audience,
    published: true,
    createdBy: actorUid,
    createdAt: FieldValue.serverTimestamp()
  });
  await db.collection("owner_audit_logs").add({
    actorUid,
    action: "announcement_published",
    announcementId: ref.id,
    audience,
    createdAt: FieldValue.serverTimestamp()
  });
  return { announcementId: ref.id };
});

/** Returns only operational metadata; never private messages or account secrets. */
export const getKlyroOwnerOverview = onCall(async (request) => {
  requireOwner(request);
  const db = getFirestore();
  const now = Date.now();
  const dayMs = 24 * 60 * 60 * 1000;
  const videos = db.collection("videos");
  const [config, announcements, reports, openReportsCount, usersCount, videosCount, commentsCount, recentVideoGrowth, previousVideoGrowth, monthVideoGrowth] = await Promise.all([
    db.doc("platform_config/public").get(),
    db.collection("announcements").orderBy("createdAt", "desc").limit(10).get(),
    db.collection("reports").where("status", "==", "open").limit(100).get(),
    db.collection("reports").where("status", "==", "open").count().get(),
    db.collection("users").count().get(),
    videos.count().get(),
    db.collection("comments").count().get(),
    videos.where("created", ">=", now - 7 * dayMs)
      .aggregate({ count: AggregateField.count(), views: AggregateField.sum("views"), likes: AggregateField.sum("likes") }).get(),
    videos.where("created", ">=", now - 14 * dayMs).where("created", "<", now - 7 * dayMs)
      .aggregate({ count: AggregateField.count() }).get(),
    videos.where("created", ">=", now - 30 * dayMs)
      .aggregate({ count: AggregateField.count() }).get()
  ]);
  return {
    flags: config.exists ? config.data() : {},
    recentAnnouncements: announcements.docs.map((doc) => ({
      id: doc.id,
      title: doc.get("title"),
      audience: doc.get("audience"),
      published: doc.get("published"),
      createdAt: doc.get("createdAt")?.toMillis?.() ?? null
    })),
    openReportCountTotal: openReportsCount.data().count,
    openReportCountSample: reports.size,
    contentCounts: {
      users: usersCount.data().count,
      videos: videosCount.data().count,
      comments: commentsCount.data().count
    },
    videoGrowth: {
      last7Days: recentVideoGrowth.data().count,
      previous7Days: previousVideoGrowth.data().count,
      last30Days: monthVideoGrowth.data().count,
      // These are lifetime counters on videos published in the last 7 days,
      // not views/likes generated only during that 7-day window.
      lifetimeViewsOnLast7DaysVideos: recentVideoGrowth.data().views ?? 0,
      lifetimeLikesOnLast7DaysVideos: recentVideoGrowth.data().likes ?? 0,
      changePercent: previousVideoGrowth.data().count > 0
        ? ((recentVideoGrowth.data().count - previousVideoGrowth.data().count) * 100) / previousVideoGrowth.data().count
        : null
    }
  };
});


/**
 * Owner-only account moderation. Targets the canonical UID-keyed user record;
 * fails closed if legacy data contains zero or multiple matching profiles.
 * This never reads or exposes passwords, private messages, or call content.
 */
export const setKlyroUserModeration = onCall(async (request) => {
  const caller = request.auth;
  if (!caller) throw new HttpsError("unauthenticated", "Sign in first.");
  const actorRole = caller.token.klyroRole;
  if (!canModerateAccounts(actorRole)) {
    throw new HttpsError("permission-denied", "Only the owner or an assigned admin can moderate accounts.");
  }
  const actorUid = caller.uid;
  const targetUid = request.data?.uid;
  const action = request.data?.action;
  if (typeof targetUid !== "string" || targetUid.trim().length < 1 || targetUid.length > 128) {
    throw new HttpsError("invalid-argument", "A valid user UID is required.");
  }
  if (!["suspend", "restore", "verify", "unverify"].includes(action)) {
    throw new HttpsError("invalid-argument", "Unsupported moderation action.");
  }
  // Admins may only suspend or restore accounts. Verification remains Owner-only.
  if (actorRole === "admin" && action !== "suspend" && action !== "restore") {
    throw new HttpsError("permission-denied", "Only the platform owner can change verification status.");
  }
  if (targetUid === actorUid) {
    throw new HttpsError("failed-precondition", "The owner account cannot moderate itself.");
  }

  const db = getFirestore();
  const auth = await import("firebase-admin/auth").then((module) => module.getAuth());
  try {
    await auth.getUser(targetUid);
  } catch {
    throw new HttpsError("not-found", "The target account does not exist.");
  }

  const matches = await db.collection("users").where("uid", "==", targetUid).limit(2).get();
  if (matches.size !== 1) {
    throw new HttpsError(
      "failed-precondition",
      "A unique legacy user profile is required; no profile was changed."
    );
  }

  const field = action === "suspend" || action === "restore" ? "isBlocked" : "verified";
  const value = action === "suspend" || action === "verify";
  const profile = matches.docs[0];
  await profile.ref.update({ [field]: value });
  await db.collection("owner_audit_logs").add({
    actorUid,
    targetUid,
    role: actorRole,
    action: "user_" + action,
    changedField: field,
    value,
    createdAt: FieldValue.serverTimestamp()
  });
  return { uid: targetUid, action, [field]: value };
});


/** Returns a bounded metadata-only moderation queue for the verified owner. */
export const getKlyroOwnerReportQueue = onCall(async (request) => {
  requireReportStaff(request);
  const db = getFirestore();
  const snapshot = await db.collection("reports")
    .where("status", "==", "open")
    .limit(50)
    .get();
  const reports = snapshot.docs.map((doc) => ({
      id: doc.id,
      targetType: doc.get("targetType"),
      targetId: doc.get("targetId"),
      targetOwnerUid: doc.get("targetOwnerUid") ?? null,
      postId: doc.get("postId") ?? null,
      reason: doc.get("reason"),
      reporterUid: doc.get("reporterUid"),
      createdAt: typeof doc.get("createdAt") === "number" ? doc.get("createdAt") : null
    })).sort((a, b) => (a.createdAt ?? 0) - (b.createdAt ?? 0));
  return { reports };
});

/** Owner-only report decision. Client writes remain denied; every decision is audited. */
export const reviewKlyroReport = onCall(async (request) => {
  const { uid: actorUid, role: actorRole } = requireReportStaff(request);
  const reportId = request.data?.reportId;
  const decision = request.data?.decision;
  if (typeof reportId !== "string" || reportId.trim().length < 1 || reportId.length > 160) {
    throw new HttpsError("invalid-argument", "A valid report ID is required.");
  }
  if (!["reviewed", "resolved", "dismissed"].includes(decision)) {
    throw new HttpsError("invalid-argument", "Decision must be reviewed, resolved, or dismissed.");
  }

  const db = getFirestore();
  const ref = db.doc(`reports/${reportId}`);
  const auditRef = db.collection("owner_audit_logs").doc();
  await db.runTransaction(async (tx) => {
    const report = await tx.get(ref);
    if (!report.exists) throw new HttpsError("not-found", "Report not found.");
    if (report.get("status") !== "open") {
      throw new HttpsError("failed-precondition", "This report has already been reviewed.");
    }
    tx.update(ref, {
      status: decision,
      reviewedAt: Date.now(),
      reviewedBy: actorUid
    });
    // Keep the moderation decision and its audit record atomic.
    tx.create(auditRef, {
      actorUid,
      role: actorRole,
      reportId,
      action: "report_" + decision,
      createdAt: FieldValue.serverTimestamp()
    });
  });
  return { reportId, status: decision };
});


/** Support staff can inspect only a minimal account-status summary by exact UID. */
export const getKlyroSupportAccountSummary = onCall(async (request) => {
  const caller = request.auth;
  if (!caller) throw new HttpsError("unauthenticated", "Sign in first.");
  const role = caller.token.klyroRole;
  if (!canUseSupportTools(role)) {
    throw new HttpsError("permission-denied", "Only the owner or assigned support staff can use account support tools.");
  }
  const targetUid = request.data?.uid;
  if (typeof targetUid !== "string" || targetUid.trim().length < 1 || targetUid.length > 128) {
    throw new HttpsError("invalid-argument", "A valid account UID is required.");
  }

  const auth = await import("firebase-admin/auth").then((module) => module.getAuth());
  try {
    const account = await auth.getUser(targetUid);
    const db = getFirestore();
    const profiles = await db.collection("users").where("uid", "==", targetUid).limit(2).get();
    if (profiles.size > 1) {
      throw new HttpsError("failed-precondition", "Account profile records are ambiguous; no profile details were returned.");
    }
    const profile = profiles.size === 1 ? profiles.docs[0] : null;
    const batch = db.batch();
    const auditRef = db.collection("owner_audit_logs").doc();
    batch.create(auditRef, {
      actorUid: caller.uid,
      targetUid,
      role,
      action: "support_account_lookup",
      createdAt: FieldValue.serverTimestamp()
    });
    await batch.commit();
    return {
      uid: targetUid,
      authDisabled: account.disabled,
      accountStatus: account.disabled || profile?.get("isBlocked") === true
        ? "suspended"
        : profile !== null ? "active" : "profile_unavailable",
      profileAvailable: profile !== null,
      verified: profile?.get("verified") === true
    };
  } catch (error) {
    if (error instanceof HttpsError) throw error;
    throw new HttpsError("not-found", "The requested account was not found.");
  }
});

/** Records a structured support outcome; deliberately accepts no free-text notes. */
export const recordKlyroSupportOutcome = onCall(async (request) => {
  const caller = request.auth;
  if (!caller) throw new HttpsError("unauthenticated", "Sign in first.");
  const role = caller.token.klyroRole;
  if (!canUseSupportTools(role)) {
    throw new HttpsError("permission-denied", "Only the owner or assigned support staff can record support outcomes.");
  }
  const targetUid = request.data?.uid;
  const category = request.data?.category;
  const outcome = request.data?.outcome;
  const allowedCategories = ["login_access", "profile_help", "content_report", "billing_question", "other"];
  const allowedOutcomes = ["guidance_provided", "resolved", "escalated"];
  if (typeof targetUid !== "string" || targetUid.trim().length < 1 || targetUid.length > 128) {
    throw new HttpsError("invalid-argument", "A valid account UID is required.");
  }
  if (!allowedCategories.includes(category) || !allowedOutcomes.includes(outcome)) {
    throw new HttpsError("invalid-argument", "Choose a supported category and outcome.");
  }

  const auth = await import("firebase-admin/auth").then((module) => module.getAuth());
  try {
    await auth.getUser(targetUid);
  } catch {
    throw new HttpsError("not-found", "The requested account was not found.");
  }

  const db = getFirestore();
  const caseRef = db.collection("support_cases").doc();
  const auditRef = db.collection("owner_audit_logs").doc();
  await db.runTransaction(async (tx) => {
    tx.create(caseRef, {
      targetUid,
      actorUid: caller.uid,
      role,
      category,
      outcome,
      createdAt: FieldValue.serverTimestamp()
    });
    tx.create(auditRef, {
      actorUid: caller.uid,
      targetUid,
      role,
      action: "support_case_" + outcome,
      supportCaseId: caseRef.id,
      createdAt: FieldValue.serverTimestamp()
    });
  });
  return { caseId: caseRef.id, outcome };
});


/** Owner-only, bounded audit history. Returns action metadata, never private content. */
export const getKlyroOwnerAuditHistory = onCall(async (request) => {
  requireOwner(request);
  const db = getFirestore();
  const snapshot = await db.collection("owner_audit_logs")
    .orderBy("createdAt", "desc")
    .limit(40)
    .get();
  const entries = snapshot.docs.map((doc) => {
    const data = doc.data();
    const createdAt = data.createdAt;
    return {
      id: doc.id,
      actorUid: typeof data.actorUid === "string" ? data.actorUid : null,
      targetUid: typeof data.targetUid === "string" ? data.targetUid : null,
      action: typeof data.action === "string" ? data.action : "unknown",
      role: typeof data.role === "string" ? data.role : null,
      reportId: typeof data.reportId === "string" ? data.reportId : null,
      announcementId: typeof data.announcementId === "string" ? data.announcementId : null,
      supportCaseId: typeof data.supportCaseId === "string" ? data.supportCaseId : null,
      createdAt: createdAt && typeof createdAt.toMillis === "function" ? createdAt.toMillis() : null
    };
  });
  return { entries };
});
