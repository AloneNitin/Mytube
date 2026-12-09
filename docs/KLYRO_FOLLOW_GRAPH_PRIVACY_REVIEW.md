# Klyro follow-graph privacy review

Date: 9 December 2026

## Finding

The current repository rules file `firestore.rules` grants `allow read: if true` on every document in `follows/{docId}`. A follow edge contains both the follower UID and the followed account UID. This means an unauthenticated visitor can read relationship edges, including edges involving private accounts, if these are the rules deployed to Firebase.

This is broader than the access model used elsewhere in the rules, where private Stories and Close Friends data are restricted by accepted-follow and membership checks.

## Client dependency

The bundled web client uses the `follows` collection to:
- Query the signed-in user's following list by `follower == currentUser.uid`.
- Query follower counts/lists by `following == profileUid`.

The UI therefore currently relies on broad edge reads to show public follower/following information. Simply changing the rule to participant-only reads can break follower counts and lists for visitors viewing public creator profiles.

## Candidate-rule comparison

The isolated `firestore.rules.candidate` file already uses a stricter rule: only the two participants can read a follow edge. Its tests verify that a third account cannot read the edge. This closes broad relationship disclosure but does not, by itself, preserve public follower/following lists for non-participants.

## Recommended production design

Do not blindly copy either rule into the live project.

For a production social app, separate private relationship edges from public profile statistics:
1. Keep `follows/{followerUid}_{followingUid}` readable only by the two participants and trusted admin.
2. Maintain aggregate follower/following counts in a public profile projection, updated by a trusted backend or another transaction-safe design.
3. If public follower lists are a product requirement, expose a carefully designed public projection for public accounts only. Do not expose private-account edges through it.
4. Ensure private account follower lists are visible only to the account owner and approved followers, according to the chosen product policy.
5. Add emulator tests for anonymous strangers, signed-in strangers, edge participants, public profiles, private profiles, counts, and list pagination before rollout.

## Rollout warning

- This is a repository source review, not proof of the live Firebase rules version.
- No live rules or user data were changed.
- Do not deploy the candidate file as-is: its participant-only edge reads may break public follower/following lists, and it does not implement the aggregate projection described above.
- Before rollout, export the currently deployed rules and compare them with the repository. Then test the exact UI query shapes against the proposed rules in the Firebase Emulator.
