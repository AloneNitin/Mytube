const fs = require("node:fs");
const assert = require("node:assert/strict");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails
} = require("@firebase/rules-unit-testing");
const { doc, setDoc, addDoc, collection, updateDoc, getDoc, getDocs, deleteDoc, query, where, writeBatch } = require("firebase/firestore");

let env;
before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-klyro-candidate",
    firestore: { rules: fs.readFileSync("firestore.rules.candidate", "utf8") }
  });
});
beforeEach(async () => env.clearFirestore());
after(async () => { if (env) await env.cleanup(); });

describe("Isolated candidate rules: public/private profile split", () => {
  it("allows one user-owned deterministic like edge and prevents spoofing", async () => {
    const alice = env.authenticatedContext("alice").firestore();
    const bob = env.authenticatedContext("bob").firestore();
    await assertSucceeds(setDoc(doc(alice, "videos/v1/likes/alice"), { uid: "alice", created: 10 }));
    await assertFails(setDoc(doc(bob, "videos/v1/likes/alice"), { uid: "alice", created: 11 }));
    await assertFails(updateDoc(doc(alice, "videos/v1/likes/alice"), { uid: "bob" }));
    await assertSucceeds(deleteDoc(doc(alice, "videos/v1/likes/alice")));
  });

  it("rejects extra fields and forged updates on like edges", async () => {
    const alice = env.authenticatedContext("alice").firestore();
    await assertFails(setDoc(doc(alice, "videos/v1/likes/alice"), {
      uid: "alice", created: 10, likes: 999
    }));
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "videos/v1/likes/alice"), { uid: "alice", created: 10 });
    });
    await assertFails(updateDoc(doc(alice, "videos/v1/likes/alice"), { created: 20 }));
  });

  it("rejects non-zero engagement counters on client-created videos", async () => {
    const alice = env.authenticatedContext("alice").firestore();
    await assertFails(setDoc(doc(alice, "videos/v1"), {
      ownerUid: "alice", title: "Fake popularity", url: "https://example.com/v.mp4",
      type: "video", created: 1, likes: 9000, views: 50000
    }));
  });

  it("prevents both owners and viewers from changing server-owned engagement counters", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "videos/v1"), {
        ownerUid: "alice", title: "Video", url: "https://example.com/v.mp4",
        type: "video", created: 1, likes: 0, views: 0
      });
    });
    const alice = env.authenticatedContext("alice").firestore();
    const bob = env.authenticatedContext("bob").firestore();
    await assertFails(updateDoc(doc(alice, "videos/v1"), { likes: 100 }));
    await assertFails(updateDoc(doc(alice, "videos/v1"), { views: 100 }));
    await assertFails(updateDoc(doc(bob, "videos/v1"), { likes: 1 }));
  });

  it("accepts the exact public profile shape emitted by doSignup()", async () => {
    const alice = env.authenticatedContext("alice").firestore();
    // Mirrors the current app signup payload: it uses updatedAt and does not
    // require client-provided created/verified fields.
    await assertSucceeds(setDoc(doc(alice, "public_profiles/alice"), {
      uid: "alice", name: "Alice", username: "alice",
      pic: "https://example.com/a.png", bio: "Creator",
      isPrivate: false, updatedAt: 100
    }));
    await assertFails(setDoc(doc(alice, "public_profiles/alice"), {
      uid: "alice", name: "Alice", username: "alice",
      pic: "https://example.com/a.png", bio: "Creator",
      isPrivate: false, updatedAt: 100, email: "alice@example.com"
    }));
  });

  it("rejects client-created public profiles with a forged verified flag", async () => {
    const alice = env.authenticatedContext("alice").firestore();
    await assertFails(setDoc(doc(alice, "public_profiles/alice"), {
      uid: "alice", name: "Alice", username: "alice",
      isPrivate: false, verified: true, updatedAt: 100
    }));
  });

  it("allows signed-in creator discovery but prevents clients from self-verifying", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "public_profiles/alice"), {
        uid: "alice", name: "Alice", username: "alice", isPrivate: false,
        verified: false, created: 100
      });
    });
    const bob = env.authenticatedContext("bob").firestore();
    const alice = env.authenticatedContext("alice").firestore();
    await assertSucceeds(getDoc(doc(bob, "public_profiles/alice")));
    await assertFails(updateDoc(doc(alice, "public_profiles/alice"), { verified: true }));
    await assertFails(setDoc(doc(bob, "public_profiles/bob"), {
      uid: "bob", name: "Bob", isPrivate: false, verified: true, created: 101
    }));
  });

  it("allows only the profile owner to change account privacy", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "public_profiles/alice"), {
        uid: "alice", name: "Alice", username: "alice", isPrivate: false,
        verified: false, created: 100
      });
    });
    const alice = env.authenticatedContext("alice").firestore();
    const bob = env.authenticatedContext("bob").firestore();
    await assertSucceeds(updateDoc(doc(alice, "public_profiles/alice"), {
      isPrivate: true
    }));
    await assertFails(updateDoc(doc(bob, "public_profiles/alice"), {
      isPrivate: false
    }));
    await assertFails(updateDoc(doc(alice, "public_profiles/alice"), {
      uid: "bob"
    }));
  });

  it("does not allow a public profile to expose private email or Close Friends fields", async () => {
    const alice = env.authenticatedContext("alice").firestore();
    await assertFails(setDoc(doc(alice, "public_profiles/alice"), {
      uid: "alice", name: "Alice", username: "alice", isPrivate: false,
      verified: false, email: "alice@example.com", closeFriendsUids: ["bob"],
      created: 100
    }));
  });

  it("keeps private account fields and Close Friends membership owner-only", async () => {
    const alice = env.authenticatedContext("alice").firestore();
    const bob = env.authenticatedContext("bob").firestore();
    await assertSucceeds(setDoc(doc(alice, "private_users/alice"), {
      uid: "alice", email: "alice@example.com", closeFriendsUids: ["bob"], created: 100
    }));
    await assertSucceeds(getDoc(doc(alice, "private_users/alice")));
    await assertFails(getDoc(doc(bob, "private_users/alice")));
    await assertFails(setDoc(doc(alice, "private_users/oversized"), {
      uid: "alice", email: "alice@example.com",
      closeFriendsUids: Array.from({ length: 201 }, (_, index) => "user" + index),
      created: 100
    }));
    await assertSucceeds(updateDoc(doc(alice, "private_users/alice"), {
      closeFriendsUids: ["bob", "carol"]
    }));
    await assertFails(updateDoc(doc(bob, "private_users/alice"), {
      closeFriendsUids: ["bob"]
    }));
    await assertFails(updateDoc(doc(alice, "private_users/alice"), { email: "new@example.com" }));
    await assertFails(updateDoc(doc(alice, "private_users/alice"), {
      closeFriendsUids: Array.from({ length: 201 }, (_, index) => "user" + index)
    }));
  });
});

describe("Isolated candidate rules: video and story audiences", () => {
  it("hides videos owned by private profiles from non-owners", async () => {
    await env.withSecurityRulesDisabled(async ctx => { const db=ctx.firestore(); await setDoc(doc(db,"public_profiles/alice"),{uid:"alice",isPrivate:true}); await setDoc(doc(db,"videos/v1"),{ownerUid:"alice",title:"Private",url:"https://example.com/v.mp4",type:"video",created:1}); });
    await assertSucceeds(getDoc(doc(env.authenticatedContext("alice").firestore(),"videos/v1")));
    await assertFails(getDoc(doc(env.authenticatedContext("bob").firestore(),"videos/v1")));
  });
  it("allows signed-in viewers to read videos from public profiles", async () => {
    await env.withSecurityRulesDisabled(async ctx => { const db=ctx.firestore(); await setDoc(doc(db,"public_profiles/alice"),{uid:"alice",isPrivate:false}); await setDoc(doc(db,"videos/v1"),{ownerUid:"alice",title:"Public",url:"https://example.com/v.mp4",type:"video",created:1}); });
    await assertSucceeds(getDoc(doc(env.authenticatedContext("bob").firestore(),"videos/v1")));
  });
  it("checks Close Friends membership in private account data, not the story document", async () => {
    await env.withSecurityRulesDisabled(async ctx => { const db=ctx.firestore(); await setDoc(doc(db,"public_profiles/alice"),{uid:"alice",isPrivate:false}); await setDoc(doc(db,"private_users/alice"),{uid:"alice",email:"alice@example.com",closeFriendsUids:["bob"]}); await setDoc(doc(db,"stories/s1"),{ownerUid:"alice",owner:"Alice",url:"https://example.com/s.jpg",type:"image",created:1,visibility:"closeFriends"}); });
    await assertSucceeds(getDoc(doc(env.authenticatedContext("bob").firestore(),"stories/s1")));
    await assertFails(getDoc(doc(env.authenticatedContext("carol").firestore(),"stories/s1")));
    await assertSucceeds(getDoc(doc(env.authenticatedContext("alice").firestore(),"stories/s1")));
  });
  it("rejects stories that publish the Close Friends UID list", async () => {
    const alice=env.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(alice,"stories"),{ownerUid:"alice",owner:"Alice",url:"https://example.com/s.jpg",type:"image",created:1,visibility:"closeFriends",closeFriendsUids:["bob"]}));
  });
  it("keeps private-profile stories hidden until follower authorization is migrated", async () => {
    await env.withSecurityRulesDisabled(async ctx => { const db=ctx.firestore(); await setDoc(doc(db,"public_profiles/alice"),{uid:"alice",isPrivate:true}); await setDoc(doc(db,"private_users/alice"),{uid:"alice",email:"alice@example.com",closeFriendsUids:["bob"]}); await setDoc(doc(db,"stories/s1"),{ownerUid:"alice",url:"https://example.com/s.jpg",type:"image",created:1,visibility:"closeFriends"}); });
    await assertFails(getDoc(doc(env.authenticatedContext("bob").firestore(),"stories/s1")));
  });
  it("allows an approved follower to read private-profile videos but blocks strangers", async () => {
    await env.withSecurityRulesDisabled(async ctx => { const db=ctx.firestore(); await setDoc(doc(db,"public_profiles/alice"),{uid:"alice",isPrivate:true}); await setDoc(doc(db,"follows/bob_alice"),{follower:"bob",following:"alice",created:2}); await setDoc(doc(db,"videos/private"),{ownerUid:"alice",title:"Private",url:"https://example.com/v.mp4",type:"video",created:1}); });
    await assertSucceeds(getDoc(doc(env.authenticatedContext("bob").firestore(),"videos/private")));
    await assertFails(getDoc(doc(env.authenticatedContext("carol").firestore(),"videos/private")));
    await assertSucceeds(getDoc(doc(env.authenticatedContext("alice").firestore(),"videos/private")));
  });
  it("allows approved followers to read public-audience stories on private profiles", async () => {
    await env.withSecurityRulesDisabled(async ctx => { const db=ctx.firestore(); await setDoc(doc(db,"public_profiles/alice"),{uid:"alice",isPrivate:true}); await setDoc(doc(db,"follows/bob_alice"),{follower:"bob",following:"alice",created:2}); await setDoc(doc(db,"stories/public"),{ownerUid:"alice",url:"https://example.com/s.jpg",type:"image",created:1,visibility:"public"}); });
    await assertSucceeds(getDoc(doc(env.authenticatedContext("bob").firestore(),"stories/public")));
    await assertFails(getDoc(doc(env.authenticatedContext("carol").firestore(),"stories/public")));
  });
  it("requires both approved follow and Close Friends membership for private-profile Close Friends stories", async () => {
    await env.withSecurityRulesDisabled(async ctx => { const db=ctx.firestore(); await setDoc(doc(db,"public_profiles/alice"),{uid:"alice",isPrivate:true}); await setDoc(doc(db,"follows/bob_alice"),{follower:"bob",following:"alice",created:2}); await setDoc(doc(db,"follows/carol_alice"),{follower:"carol",following:"alice",created:3}); await setDoc(doc(db,"private_users/alice"),{uid:"alice",email:"alice@example.com",closeFriendsUids:["carol"]}); await setDoc(doc(db,"stories/close"),{ownerUid:"alice",url:"https://example.com/s.jpg",type:"image",created:1,visibility:"closeFriends"}); });
    await assertFails(getDoc(doc(env.authenticatedContext("bob").firestore(),"stories/close")));
    await assertSucceeds(getDoc(doc(env.authenticatedContext("carol").firestore(),"stories/close")));
    await assertFails(getDoc(doc(env.authenticatedContext("dave").firestore(),"stories/close")));
  });
});

describe("Isolated candidate rules: feed query compatibility", () => {
  it("allows creator-scoped public-audience story queries for approved followers but denies strangers", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore();
      await setDoc(doc(db, "public_profiles/alice"), { uid: "alice", isPrivate: true });
      await setDoc(doc(db, "follows/bob_alice"), { follower: "bob", following: "alice", created: 3 });
      await setDoc(doc(db, "stories/alice_story"), { ownerUid: "alice", url: "https://example.com/story.jpg", type: "image", created: 2, visibility: "public" });
    });
    const bob = env.authenticatedContext("bob").firestore();
    await assertSucceeds(getDoc(doc(bob, "stories/alice_story")));
    await assertSucceeds(getDocs(query(collection(bob, "stories"), where("ownerUid", "==", "alice"), where("visibility", "==", "public"))));
    const carol = env.authenticatedContext("carol").firestore();
    await assertFails(getDocs(query(collection(carol, "stories"), where("ownerUid", "==", "alice"), where("visibility", "==", "public"))));
  });

  it("allows a creator-scoped private feed query only for an approved follower", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore();
      await setDoc(doc(db, "public_profiles/alice"), { uid: "alice", isPrivate: true });
      await setDoc(doc(db, "follows/bob_alice"), { follower: "bob", following: "alice", created: 3 });
      await setDoc(doc(db, "videos/alice_private"), { ownerUid: "alice", title: "Private", url: "https://example.com/private.mp4", type: "video", created: 2 });
    });
    const bob = env.authenticatedContext("bob").firestore();
    const carol = env.authenticatedContext("carol").firestore();
    await assertSucceeds(getDocs(query(collection(bob, "videos"), where("ownerUid", "==", "alice"))));
    await assertFails(getDocs(query(collection(carol, "videos"), where("ownerUid", "==", "alice"))));
  });

  it("allows Close Friends story queries only for listed approved followers", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore();
      await setDoc(doc(db, "public_profiles/alice"), { uid: "alice", isPrivate: true });
      await setDoc(doc(db, "follows/bob_alice"), { follower: "bob", following: "alice", created: 3 });
      await setDoc(doc(db, "follows/carol_alice"), { follower: "carol", following: "alice", created: 4 });
      await setDoc(doc(db, "private_users/alice"), { uid: "alice", email: "alice@example.com", closeFriendsUids: ["bob"] });
      await setDoc(doc(db, "stories/alice_close"), { ownerUid: "alice", url: "https://example.com/close.jpg", type: "image", created: 2, visibility: "closeFriends" });
    });
    const bob = env.authenticatedContext("bob").firestore();
    const carol = env.authenticatedContext("carol").firestore();
    const dave = env.authenticatedContext("dave").firestore();
    const closeQuery = db => getDocs(query(collection(db, "stories"), where("ownerUid", "==", "alice"), where("visibility", "==", "closeFriends")));
    await assertSucceeds(closeQuery(bob));
    await assertFails(closeQuery(carol));
    await assertFails(closeQuery(dave));
  });

  it("allows a creator to query only their own archived stories", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore();
      await setDoc(doc(db, "stories/alice_archive"), { ownerUid: "alice", url: "https://example.com/archive.jpg", type: "image", created: 2, visibility: "public", archived: true });
      await setDoc(doc(db, "stories/bob_archive"), { ownerUid: "bob", url: "https://example.com/archive2.jpg", type: "image", created: 1, visibility: "public", archived: true });
    });
    const alice = env.authenticatedContext("alice").firestore();
    const bob = env.authenticatedContext("bob").firestore();
    const ownArchive = db => getDocs(query(collection(db, "stories"), where("ownerUid", "==", "alice"), where("archived", "==", true)));
    await assertSucceeds(ownArchive(alice));
    await assertFails(ownArchive(bob));
  });

  it("rejects an unscoped mixed feed query but permits a creator-scoped public query", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore();
      await setDoc(doc(db, "public_profiles/alice"), { uid: "alice", isPrivate: false });
      await setDoc(doc(db, "public_profiles/bob"), { uid: "bob", isPrivate: true });
      await setDoc(doc(db, "videos/alice_video"), { ownerUid: "alice", title: "Public", url: "https://example.com/a.mp4", type: "video", created: 2 });
      await setDoc(doc(db, "videos/bob_video"), { ownerUid: "bob", title: "Private", url: "https://example.com/b.mp4", type: "video", created: 1 });
    });
    const viewer = env.authenticatedContext("carol").firestore();
    await assertFails(getDocs(query(collection(viewer, "videos"))));
    await assertSucceeds(getDocs(query(collection(viewer, "videos"), where("ownerUid", "==", "alice"))));
  });
});

describe("Isolated candidate rules: follow request authorization", () => {
  it("limits follow-edge reads to the two relationship participants", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore();
      await setDoc(doc(db, "public_profiles/bob"), { uid: "bob", isPrivate: true });
      await setDoc(doc(db, "follows/alice_bob"), { follower: "alice", following: "bob", created: 1 });
    });
    const alice = env.authenticatedContext("alice").firestore();
    const bob = env.authenticatedContext("bob").firestore();
    const carol = env.authenticatedContext("carol").firestore();
    await assertSucceeds(getDoc(doc(alice, "follows/alice_bob")));
    await assertSucceeds(getDoc(doc(bob, "follows/alice_bob")));
    await assertFails(getDoc(doc(carol, "follows/alice_bob")));
  });

  it("allows public follow edges only at deterministic IDs and blocks random IDs", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "public_profiles/bob"), { uid: "bob", isPrivate: false });
    });
    const alice = env.authenticatedContext("alice").firestore();
    await assertSucceeds(setDoc(doc(alice, "follows/alice_bob"), {
      follower: "alice", following: "bob", created: 10
    }));
    await assertFails(setDoc(doc(alice, "follows/random-edge"), {
      follower: "alice", following: "bob", created: 11
    }));
  });

  it("requires a pending request before a private-profile owner can create the follow edge", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "public_profiles/bob"), { uid: "bob", isPrivate: true });
    });
    const alice = env.authenticatedContext("alice").firestore();
    const bob = env.authenticatedContext("bob").firestore();
    await assertFails(setDoc(doc(alice, "follows/alice_bob"), {
      follower: "alice", following: "bob", created: 10
    }));
    await assertSucceeds(setDoc(doc(alice, "follow_requests/alice_bob"), {
      from: "alice", to: "bob", status: "pending", created: 11
    }));
    await assertSucceeds(setDoc(doc(bob, "follows/alice_bob"), {
      follower: "alice", following: "bob", created: 12
    }));
    await assertFails(setDoc(doc(env.authenticatedContext("carol").firestore(), "follows/alice_bob"), {
      follower: "alice", following: "bob", created: 13
    }));
    await assertSucceeds(deleteDoc(doc(bob, "follow_requests/alice_bob")));
  });

  it("allows recipient to accept a pending private follow request atomically", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore();
      await setDoc(doc(db, "public_profiles/bob"), { uid: "bob", isPrivate: true });
      await setDoc(doc(db, "follow_requests/alice_bob"), {
        from: "alice", to: "bob", status: "pending", created: 10
      });
    });
    const bob = env.authenticatedContext("bob").firestore();
    const batch = writeBatch(bob);
    batch.set(doc(bob, "follows/alice_bob"), {
      follower: "alice", following: "bob", created: 11
    });
    batch.delete(doc(bob, "follow_requests/alice_bob"));
    await assertSucceeds(batch.commit());
    await assertSucceeds(getDoc(doc(bob, "follows/alice_bob")));
    await assertFails(getDoc(doc(bob, "follow_requests/alice_bob")));
  });

  it("does not allow atomic acceptance without the matching pending request", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "public_profiles/bob"), { uid: "bob", isPrivate: true });
    });
    const bob = env.authenticatedContext("bob").firestore();
    const batch = writeBatch(bob);
    batch.set(doc(bob, "follows/alice_bob"), {
      follower: "alice", following: "bob", created: 11
    });
    await assertFails(batch.commit());
  });

  it("rejects duplicate deterministic follow requests instead of overwriting the pending record", async () => {
    const alice = env.authenticatedContext("alice").firestore();
    const request = {
      from: "alice", to: "bob", status: "pending", created: 10
    };
    await assertSucceeds(setDoc(doc(alice, "follow_requests/alice_bob"), request));
    await assertFails(setDoc(doc(alice, "follow_requests/alice_bob"), {
      ...request, created: 11
    }));
  });

  it("rejects repeated acceptance after the pending request has been consumed", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore();
      await setDoc(doc(db, "public_profiles/bob"), { uid: "bob", isPrivate: true });
      await setDoc(doc(db, "follow_requests/alice_bob"), {
        from: "alice", to: "bob", status: "pending", created: 10
      });
    });
    const bob = env.authenticatedContext("bob").firestore();
    const accept = () => {
      const batch = writeBatch(bob);
      batch.set(doc(bob, "follows/alice_bob"), {
        follower: "alice", following: "bob", created: 11
      });
      batch.delete(doc(bob, "follow_requests/alice_bob"));
      return batch.commit();
    };
    await assertSucceeds(accept());
    await assertFails(accept());
  });

  it("allows only the follower to unfollow by deleting the deterministic edge", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "follows/alice_bob"), {
        follower: "alice", following: "bob", created: 10
      });
    });
    const alice = env.authenticatedContext("alice").firestore();
    const bob = env.authenticatedContext("bob").firestore();
    const carol = env.authenticatedContext("carol").firestore();
    await assertFails(deleteDoc(doc(carol, "follows/alice_bob")));
    await assertFails(deleteDoc(doc(bob, "follows/alice_bob")));
    await assertSucceeds(deleteDoc(doc(alice, "follows/alice_bob")));
  });

  it("limits follow-request reads and deletion to the requester or recipient", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "follow_requests/alice_bob"), {
        from: "alice", to: "bob", status: "pending", created: 10
      });
    });
    const alice = env.authenticatedContext("alice").firestore();
    const bob = env.authenticatedContext("bob").firestore();
    const carol = env.authenticatedContext("carol").firestore();
    await assertSucceeds(getDoc(doc(alice, "follow_requests/alice_bob")));
    await assertSucceeds(getDoc(doc(bob, "follow_requests/alice_bob")));
    await assertFails(getDoc(doc(carol, "follow_requests/alice_bob")));
    await assertFails(deleteDoc(doc(carol, "follow_requests/alice_bob")));
    await assertSucceeds(deleteDoc(doc(alice, "follow_requests/alice_bob")));
  });

  it("proves follow-request inbox queries are scoped to the authenticated recipient", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore();
      await setDoc(doc(db, "follow_requests/alice_bob"), {
        from: "alice", to: "bob", status: "pending", created: 10
      });
      await setDoc(doc(db, "follow_requests/carol_alice"), {
        from: "carol", to: "alice", status: "pending", created: 11
      });
    });
    const bob = env.authenticatedContext("bob").firestore();
    const alice = env.authenticatedContext("alice").firestore();
    const bobInbox = await getDocs(query(
      collection(bob, "follow_requests"), where("to", "==", "bob"),
      where("status", "==", "pending")
    ));
    const aliceInbox = await getDocs(query(
      collection(alice, "follow_requests"), where("to", "==", "alice"),
      where("status", "==", "pending")
    ));
    assert.equal(bobInbox.size, 1);
    assert.equal(aliceInbox.size, 1);
    await assertFails(getDocs(query(
      collection(bob, "follow_requests"), where("to", "==", "alice")
    )));
  });

  it("allows the recipient to dismiss a request but not rewrite its status", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "follow_requests/alice_bob"), {
        from: "alice", to: "bob", status: "pending", created: 10
      });
    });
    const bob = env.authenticatedContext("bob").firestore();
    await assertFails(updateDoc(doc(bob, "follow_requests/alice_bob"), {
      status: "accepted"
    }));
    await assertSucceeds(deleteDoc(doc(bob, "follow_requests/alice_bob")));
  });

  it("prevents a stranger from creating follow requests for another user", async () => {
    const carol = env.authenticatedContext("carol").firestore();
    await assertFails(setDoc(doc(carol, "follow_requests/alice_bob"), {
      from: "alice", to: "bob", status: "pending", created: 10
    }));
  });
});

describe("Isolated candidate rules: messages", () => {
  it("allows a normal text message", async () => {
    const db = env.authenticatedContext("alice").firestore();
    await assertSucceeds(addDoc(collection(db, "messages"), {
      from: "alice", to: "bob", type: "text", text: "Hi",
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
  });

  it("allows the app's accepted and ignored request markers", async () => {
    const db = env.authenticatedContext("alice").firestore();
    for (const type of ["request_accepted", "request_ignored"]) {
      await assertSucceeds(addDoc(collection(db, "messages"), {
        from: "alice", to: "bob", type, text: "",
        created: Date.now(), read: true, reaction: null, replyTo: null
      }));
    }
  });

  it("accepts the app's image and completed-call message payloads with correct initial read state", async () => {
    const db = env.authenticatedContext("alice").firestore();
    await assertSucceeds(addDoc(collection(db, "messages"), {
      from: "alice", to: "bob", type: "image",
      text: "https://example.invalid/photo.jpg",
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
    await assertSucceeds(addDoc(collection(db, "messages"), {
      from: "alice", to: "bob", type: "call",
      text: "📞 Audio call · 00:30",
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
    await assertFails(addDoc(collection(db, "messages"), {
      from: "alice", to: "bob", type: "image",
      text: "https://example.invalid/photo.jpg",
      created: Date.now(), read: true, reaction: null, replyTo: null
    }));
    await assertFails(addDoc(collection(db, "messages"), {
      from: "alice", to: "bob", type: "request_accepted",
      text: "", created: Date.now(), read: false,
      reaction: null, replyTo: null
    }));
  });

  it("rejects unknown message types", async () => {
    const db = env.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(db, "messages"), {
      from: "alice", to: "bob", type: "admin_event", text: "bad",
      created: Date.now(), read: false
    }));
  });

  it("allows voice messages only with a bounded duration", async () => {
    const db = env.authenticatedContext("alice").firestore();
    await assertSucceeds(addDoc(collection(db, "messages"), {
      from: "alice", to: "bob", type: "voice",
      text: "https://example.invalid/audio.webm", duration: 30,
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
    await assertFails(addDoc(collection(db, "messages"), {
      from: "alice", to: "bob", type: "voice",
      text: "https://example.invalid/audio.webm", duration: 9999,
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
  });

  it("validates video-share and story-reply payloads", async () => {
    const db = env.authenticatedContext("alice").firestore();
    await assertSucceeds(addDoc(collection(db, "messages"), {
      from: "alice", to: "bob", type: "video_share", text: "🎬 Clip",
      share: { id: "v1", title: "Clip", owner: "alice",
        url: "https://example.invalid/video.mp4", thumb: "https://example.invalid/thumb.jpg" },
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
    await assertSucceeds(addDoc(collection(db, "messages"), {
      from: "alice", to: "bob", type: "story_reply", text: "Nice story",
      share: { url: "https://example.invalid/story.jpg", type: "image" },
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
    await assertFails(addDoc(collection(db, "messages"), {
      from: "alice", to: "bob", type: "video_share", text: "Bad share",
      share: { id: "v2", title: "Clip", owner: "alice", url: "x", thumb: "y", admin: true },
      created: Date.now(), read: false
    }));
    await assertFails(addDoc(collection(db, "messages"), {
      from: "alice", to: "bob", type: "story_reply", text: "Bad story",
      share: { url: "x", type: "document" },
      created: Date.now(), read: false
    }));
  });

  it("allows recipient read receipts and participant reactions only", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "messages/m2"), {
        from: "alice", to: "bob", type: "text", text: "Hi",
        created: 124, read: false, reaction: null, replyTo: null
      });
    });
    const bob = env.authenticatedContext("bob").firestore();
    const alice = env.authenticatedContext("alice").firestore();
    await assertSucceeds(updateDoc(doc(bob, "messages/m2"), { read: true }));
    await assertFails(updateDoc(doc(alice, "messages/m2"), { read: false }));
    await assertSucceeds(updateDoc(doc(alice, "messages/m2"), { reaction: "❤️" }));
    await assertFails(updateDoc(doc(alice, "messages/m2"), { reaction: { admin: true } }));
  });

  it("restricts message reads to the two participants and deletion to the sender", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "messages/private"), {
        from: "alice", to: "bob", type: "text", text: "Private",
        created: 200, read: false, reaction: null, replyTo: null
      });
    });
    const alice = env.authenticatedContext("alice").firestore();
    const bob = env.authenticatedContext("bob").firestore();
    const mallory = env.authenticatedContext("mallory").firestore();
    await assertSucceeds(getDoc(doc(alice, "messages/private")));
    await assertSucceeds(getDoc(doc(bob, "messages/private")));
    await assertFails(getDoc(doc(mallory, "messages/private")));
    await assertFails(deleteDoc(doc(bob, "messages/private")));
    await assertFails(deleteDoc(doc(mallory, "messages/private")));
    await assertSucceeds(deleteDoc(doc(alice, "messages/private")));
  });

  it("prevents participants from changing message identity fields", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "messages/m1"), {
        from: "alice", to: "bob", type: "text", text: "Hi",
        created: 123, read: false, reaction: null, replyTo: null
      });
    });
    const db = env.authenticatedContext("alice").firestore();
    await assertFails(updateDoc(doc(db, "messages/m1"), { to: "mallory" }));
  });

  it("enforces bounded text, exact reply snapshots, and the supported reaction set", async () => {
    const db = env.authenticatedContext("alice").firestore();
    const base = {
      from: "alice", to: "bob", type: "text", text: "Hello",
      created: Date.now(), read: false, reaction: null, replyTo: null
    };
    await assertSucceeds(addDoc(collection(db, "messages"), {
      ...base, replyTo: { id: "m-old", text: "Earlier message", from: "bob" }
    }));
    await assertFails(addDoc(collection(db, "messages"), {
      ...base, text: "x".repeat(2001)
    }));
    await assertFails(addDoc(collection(db, "messages"), {
      ...base, replyTo: { id: "m-old", text: "Earlier", from: "bob", admin: true }
    }));
    await assertFails(addDoc(collection(db, "messages"), {
      ...base, replyTo: { id: "m-old", text: 123, from: "bob" }
    }));
    await assertFails(addDoc(collection(db, "messages"), {
      ...base, reaction: "not-an-approved-reaction"
    }));
    await assertSucceeds(addDoc(collection(db, "messages"), {
      ...base, reaction: "❤️"
    }));
  });

  it("rejects type-inappropriate duration and share fields", async () => {
    const db = env.authenticatedContext("alice").firestore();
    const base = {
      from: "alice", to: "bob", type: "text", text: "Hello",
      created: Date.now(), read: false, reaction: null, replyTo: null
    };
    await assertFails(addDoc(collection(db, "messages"), {
      ...base, duration: 12
    }));
    await assertFails(addDoc(collection(db, "messages"), {
      ...base, share: { url: "https://example.invalid/story.jpg", type: "image" }
    }));
    await assertFails(addDoc(collection(db, "messages"), {
      ...base, image: "https://example.invalid/photo.jpg"
    }));
  });
});

describe("Isolated candidate rules: calls", () => {
  const offer = { type: "offer", sdp: "v=0 candidate-offer" };
  const answer = { type: "answer", sdp: "v=0 candidate-answer" };

  it("allows a valid audio/video call invitation", async () => {
    const db = env.authenticatedContext("alice").firestore();
    await assertSucceeds(addDoc(collection(db, "calls"), {
      from: "alice", to: "bob", type: "video", status: "ringing",
      offer, created: Date.now()
    }));
  });

  it("rejects a call with an invalid type or malformed offer", async () => {
    const db = env.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(db, "calls"), {
      from: "alice", to: "bob", type: "chat", status: "ringing",
      offer, created: Date.now()
    }));
    await assertFails(addDoc(collection(db, "calls"), {
      from: "alice", to: "bob", type: "audio", status: "ringing",
      offer: { type: "answer", sdp: "" }, created: Date.now()
    }));
  });

  it("allows the recipient to accept only a ringing call", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "calls/ringing"), {
        from: "alice", to: "bob", type: "audio", status: "ringing",
        offer, created: 100
      });
      await setDoc(doc(ctx.firestore(), "calls/ended"), {
        from: "alice", to: "bob", type: "audio", status: "ended",
        offer, created: 101
      });
    });
    const db = env.authenticatedContext("bob").firestore();
    await assertSucceeds(updateDoc(doc(db, "calls/ringing"), {
      status: "accepted", answer
    }));
    await assertFails(updateDoc(doc(db, "calls/ended"), {
      status: "accepted", answer
    }));
  });

  it("supports recipient rejection and participant end/missed transitions only from active calls", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore();
      await setDoc(doc(db, "calls/reject"), {
        from: "alice", to: "bob", type: "audio", status: "ringing",
        offer, created: 100
      });
      await setDoc(doc(db, "calls/end"), {
        from: "alice", to: "bob", type: "video", status: "accepted",
        offer, answer, created: 101
      });
      await setDoc(doc(db, "calls/missed"), {
        from: "alice", to: "bob", type: "audio", status: "ringing",
        offer, created: 102
      });
      await setDoc(doc(db, "calls/closed"), {
        from: "alice", to: "bob", type: "audio", status: "ended",
        offer, created: 103
      });
    });
    const bob = env.authenticatedContext("bob").firestore();
    const alice = env.authenticatedContext("alice").firestore();
    const mallory = env.authenticatedContext("mallory").firestore();
    await assertSucceeds(updateDoc(doc(bob, "calls/reject"), { status: "rejected" }));
    await assertSucceeds(updateDoc(doc(bob, "calls/end"), { status: "ended" }));
    await assertSucceeds(updateDoc(doc(alice, "calls/missed"), { status: "missed" }));
    await assertFails(updateDoc(doc(bob, "calls/closed"), { status: "missed" }));
    await assertFails(updateDoc(doc(mallory, "calls/end"), { status: "ended" }));
  });

  it("restricts call reads to participants and call deletion to the caller", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "calls/private"), {
        from: "alice", to: "bob", type: "audio", status: "ringing",
        offer, created: 300
      });
    });
    const alice = env.authenticatedContext("alice").firestore();
    const bob = env.authenticatedContext("bob").firestore();
    const mallory = env.authenticatedContext("mallory").firestore();
    await assertSucceeds(getDoc(doc(alice, "calls/private")));
    await assertSucceeds(getDoc(doc(bob, "calls/private")));
    await assertFails(getDoc(doc(mallory, "calls/private")));
    await assertFails(deleteDoc(doc(bob, "calls/private")));
    await assertFails(deleteDoc(doc(mallory, "calls/private")));
    await assertSucceeds(deleteDoc(doc(alice, "calls/private")));
  });

  it("rejects malformed call answers and changes to the original offer", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "calls/answer"), {
        from: "alice", to: "bob", type: "video", status: "ringing",
        offer, created: 400
      });
    });
    const bob = env.authenticatedContext("bob").firestore();
    await assertFails(updateDoc(doc(bob, "calls/answer"), {
      status: "accepted", answer: { type: "answer", sdp: "" }
    }));
    await assertFails(updateDoc(doc(bob, "calls/answer"), {
      status: "accepted", answer, offer: { type: "offer", sdp: "changed" }
    }));
  });

  it("prevents call participants from changing caller, recipient, or call type", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "calls/c1"), {
        from: "alice", to: "bob", type: "audio", status: "ringing",
        offer, created: 100
      });
    });
    const db = env.authenticatedContext("bob").firestore();
    await assertFails(updateDoc(doc(db, "calls/c1"), {
      to: "mallory", status: "rejected"
    }));
  });

  it("denies client reads and writes to trusted relationship projections and summaries", async () => {
    const owner = env.authenticatedContext("alice").firestore();
    const follower = env.authenticatedContext("bob").firestore();
    await assertFails(getDoc(doc(owner, "relationship_views/alice/followers/bob")));
    await assertFails(getDoc(doc(follower, "relationship_views/alice/followers/bob")));
    await assertFails(setDoc(doc(owner, "relationship_views/alice/followers/bob"), {
      uid: "bob"
    }));
    await assertFails(setDoc(doc(owner, "relationship_views/alice/summaries/main"), {
      followers: 999999, following: 0
    }));
    await assertFails(updateDoc(doc(owner, "relationship_views/alice/summaries/main"), {
      followers: 999999
    }));
  });

});

describe("Isolated candidate rules: store order records", () => {
  const order = () => ({
    sellerUid: "seller", buyerUid: "buyer", enquiryId: "enquiry-1",
    productId: "product-1", productName: "Cotton shirt", sku: "SHIRT-M",
    quantity: 2, unitPrice: 499, currency: "INR",
    status: "pending_confirmation", trackingReference: "",
    createdAt: 100, updatedAt: 100
  });

  it("allows seller-created order records and limits reads to buyer and seller", async () => {
    const seller = env.authenticatedContext("seller").firestore();
    const buyer = env.authenticatedContext("buyer").firestore();
    const stranger = env.authenticatedContext("stranger").firestore();
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore();
      await setDoc(doc(db, "store_enquiries/enquiry-1"), {
        sellerUid: "seller", senderUid: "buyer", productId: "product-1",
        productName: "Cotton shirt", senderName: "Buyer", message: "Interested",
        status: "new", createdAt: 100, updatedAt: 100
      });
      await setDoc(doc(db, "products/product-1"), {
        ownerUid: "seller", storeUid: "seller", name: "Cotton shirt",
        price: 499, currency: "INR", sku: "SHIRT-M", stock: 10, available: true
      });
    });
    await assertSucceeds(setDoc(doc(seller, "store_orders/order-1"), order()));
    await assertSucceeds(getDoc(doc(seller, "store_orders/order-1")));
    await assertSucceeds(getDoc(doc(buyer, "store_orders/order-1")));
    await assertFails(getDoc(doc(stranger, "store_orders/order-1")));
  });

  it("allows buyers to query only their own order history", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore();
      await setDoc(doc(db, "store_orders/order-a"), order());
      await setDoc(doc(db, "store_orders/order-b"), { ...order(), buyerUid: "other-buyer" });
    });
    const buyer = env.authenticatedContext("buyer").firestore();
    const other = env.authenticatedContext("other-buyer").firestore();
    const stranger = env.authenticatedContext("stranger").firestore();
    await assertSucceeds(getDocs(query(collection(buyer, "store_orders"), where("buyerUid", "==", "buyer"))));
    await assertSucceeds(getDocs(query(collection(other, "store_orders"), where("buyerUid", "==", "other-buyer"))));
    await assertFails(getDocs(query(collection(stranger, "store_orders"), where("buyerUid", "==", "buyer"))));
  });

  it("allows seller status and tracking updates but blocks buyer edits and price tampering", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "store_orders/order-1"), order());
    });
    const seller = env.authenticatedContext("seller").firestore();
    const buyer = env.authenticatedContext("buyer").firestore();
    await assertFails(updateDoc(doc(buyer, "store_orders/order-1"), { status: "completed", updatedAt: 199 }));
    await assertSucceeds(updateDoc(doc(seller, "store_orders/order-1"), {
      status: "shipped", trackingReference: "TRACK-123", updatedAt: 200
    }));
    await assertFails(updateDoc(doc(buyer, "store_orders/order-1"), { status: "cancelled", updatedAt: 201 }));
    await assertFails(updateDoc(doc(seller, "store_orders/order-1"), { unitPrice: 1 }));
    await assertFails(deleteDoc(doc(seller, "store_orders/order-1")));
  });

  it("allows buyers to cancel only pending orders and confirm delivery only after shipping", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore();
      await setDoc(doc(db, "store_orders/pending"), order());
      await setDoc(doc(db, "store_orders/shipped"), { ...order(), status: "shipped", trackingReference: "TRACK-9" });
      await setDoc(doc(db, "store_orders/processing"), { ...order(), status: "processing" });
    });
    const buyer = env.authenticatedContext("buyer").firestore();
    await assertSucceeds(updateDoc(doc(buyer, "store_orders/pending"), { status: "cancelled", updatedAt: 300 }));
    await assertSucceeds(updateDoc(doc(buyer, "store_orders/shipped"), { status: "completed", updatedAt: 301 }));
    await assertFails(updateDoc(doc(buyer, "store_orders/processing"), { status: "completed", updatedAt: 302 }));
    await assertFails(updateDoc(doc(buyer, "store_orders/shipped"), { status: "completed", trackingReference: "FAKE", updatedAt: 303 }));
  });

  it("rejects forged ownership, invalid quantities, initial statuses and extra fields", async () => {
    const seller = env.authenticatedContext("seller").firestore();
    await assertFails(setDoc(doc(seller, "store_orders/wrong-buyer"), { ...order(), buyerUid: "someone-else" }));
    await assertFails(setDoc(doc(seller, "store_orders/wrong-product"), { ...order(), productId: "not-owned" }));
    await assertFails(setDoc(doc(seller, "store_orders/wrong-price"), { ...order(), unitPrice: 1 }));
    await assertFails(setDoc(doc(seller, "store_orders/forged"), { ...order(), buyerUid: "seller" }));
    await assertFails(setDoc(doc(seller, "store_orders/zero"), { ...order(), quantity: 0 }));
    await assertFails(setDoc(doc(seller, "store_orders/status"), { ...order(), status: "completed" }));
    await assertFails(setDoc(doc(seller, "store_orders/extra"), { ...order(), paid: true }));
  });
});

describe("Isolated candidate rules: follow-edge privacy", () => {
  it("allows only relationship participants to read a follow edge and supports participant-scoped queries", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      await setDoc(doc(ctx.firestore(), "follows/bob_alice"), {
        follower: "bob", following: "alice", created: 20
      });
    });

    const bob = env.authenticatedContext("bob").firestore();
    const alice = env.authenticatedContext("alice").firestore();
    const carol = env.authenticatedContext("carol").firestore();

    await assertSucceeds(getDoc(doc(bob, "follows/bob_alice")));
    await assertSucceeds(getDoc(doc(alice, "follows/bob_alice")));
    await assertFails(getDoc(doc(carol, "follows/bob_alice")));

    await assertSucceeds(getDocs(query(
      collection(bob, "follows"), where("follower", "==", "bob")
    )));
    await assertSucceeds(getDocs(query(
      collection(alice, "follows"), where("following", "==", "alice")
    )));
    await assertFails(getDocs(collection(carol, "follows")));
  });
});

describe("Isolated candidate rules: server-owned relationship projections", () => {
  it("allows signed-in visitors to read public profile lists but forbids client writes", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore();
      await setDoc(doc(db, "public_profiles/alice"), { uid: "alice", isPrivate: false });
      await setDoc(doc(db, "public_relationships/alice/followers/bob"), {
        uid: "bob", created: 30
      });
    });
    const carol = env.authenticatedContext("carol").firestore();
    await assertSucceeds(getDoc(doc(carol, "public_relationships/alice/followers/bob")));
    await assertFails(setDoc(doc(carol, "public_relationships/alice/followers/carol"), {
      uid: "carol", created: 31
    }));
  });

  it("restricts private profile list projections to owner and approved followers", async () => {
    await env.withSecurityRulesDisabled(async ctx => {
      const db = ctx.firestore();
      await setDoc(doc(db, "public_profiles/alice"), { uid: "alice", isPrivate: true });
      await setDoc(doc(db, "follows/bob_alice"), {
        follower: "bob", following: "alice", created: 32
      });
      await setDoc(doc(db, "public_relationships/alice/followers/bob"), {
        uid: "bob", created: 32
      });
    });
    const owner = env.authenticatedContext("alice").firestore();
    const follower = env.authenticatedContext("bob").firestore();
    const stranger = env.authenticatedContext("carol").firestore();
    await assertSucceeds(getDoc(doc(owner, "public_relationships/alice/followers/bob")));
    await assertSucceeds(getDoc(doc(follower, "public_relationships/alice/followers/bob")));
    await assertFails(getDoc(doc(stranger, "public_relationships/alice/followers/bob")));
  });
});
