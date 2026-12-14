const fs = require("node:fs");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails
} = require("@firebase/rules-unit-testing");
const {
  doc,
  setDoc,
  updateDoc,
  deleteDoc,
  getDoc,
  addDoc,
  collection,
  runTransaction,
  increment
} = require("firebase/firestore");

let testEnv;

async function seedAcceptedDm(from, to) {
  await testEnv.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(), `dm_requests/${from}_${to}`), {
      from, to, status: "accepted", created: 100,
      resolvedBy: to, resolvedAt: 200
    });
  });
}

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: "demo-klyro",
    firestore: {
      rules: fs.readFileSync("firestore.rules", "utf8")
    }
  });
});

beforeEach(async () => {
  await testEnv.clearFirestore();
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

describe("Klyro Firestore baseline security rules", () => {
  it("allows an owner to update permitted profile fields", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "users/aliceDoc"), {
        uid: "alice",
        name: "Alice",
        coins: 1,
        isAdmin: false,
        isBlocked: false,
        verified: false
      });
    });

    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(
      updateDoc(doc(db, "users/aliceDoc"), { name: "Alice Creator" })
    );
  });

  it("allows an owner to save a bounded Close Friends UID list", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "users/aliceDoc"), {
        uid: "alice", name: "Alice", coins: 1,
        isAdmin: false, isBlocked: false, verified: false
      });
    });
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(updateDoc(doc(db, "users/aliceDoc"), {
      closeFriendsUids: ["bob", "carol"]
    }));
  });

  it("rejects an oversized Close Friends UID list", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "users/aliceDoc"), {
        uid: "alice", name: "Alice", coins: 1,
        isAdmin: false, isBlocked: false, verified: false
      });
    });
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(updateDoc(doc(db, "users/aliceDoc"), {
      closeFriendsUids: Array.from({length: 201}, (_, i) => "user" + i)
    }));
  });

  it("denies a user from changing their own coin balance", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "users/aliceDoc"), {
        uid: "alice",
        name: "Alice",
        coins: 1,
        isAdmin: false,
        isBlocked: false,
        verified: false
      });
    });

    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(
      updateDoc(doc(db, "users/aliceDoc"), { coins: 999999 })
    );
  });

  it("allows a follower to notify a creator about a new post", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(
      setDoc(doc(db, "notifications/post_1_bob"), {
        to: "bob", from: "Alice", fromUid: "alice",
        type: "following_post", postId: "post_1", postType: "text",
        read: false, created: Date.now()
      })
    );
  });

  it("allows a signed-in viewer to send a bounded Story reply notification", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(
      addDoc(collection(db, "notifications"), {
        to: "bob", from: "Alice", fromUid: "alice",
        type: "story_reply", message: "Great Story!",
        read: false, created: Date.now()
      })
    );
  });

  it("rejects Story reply notifications with post references or oversized text", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    const base = {
      to: "bob", from: "Alice", fromUid: "alice",
      type: "story_reply", read: false, created: Date.now()
    };
    await assertFails(addDoc(collection(db, "notifications"), {
      ...base, message: "x".repeat(1001)
    }));
    await assertFails(addDoc(collection(db, "notifications"), {
      ...base, message: "Reply", postId: "story-1"
    }));
  });

  it("rejects malformed notification identities and negative timestamps", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    const base = {
      from: "Alice", fromUid: "alice", type: "mention",
      read: false, created: Date.now()
    };
    await assertFails(setDoc(doc(db, "notifications/empty-recipient"), {
      ...base, to: ""
    }));
    await assertFails(setDoc(doc(db, "notifications/oversized-recipient"), {
      ...base, to: "b".repeat(129)
    }));
    await assertFails(setDoc(doc(db, "notifications/empty-sender-name"), {
      ...base, to: "bob", from: ""
    }));
    await assertFails(setDoc(doc(db, "notifications/negative-created"), {
      ...base, to: "bob", created: -1
    }));
  });

  it("denies a following-post notification without its post reference", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(
      setDoc(doc(db, "notifications/post_1_bob"), {
        to: "bob", from: "Alice", fromUid: "alice",
        type: "following_post", postType: "text",
        read: false, created: Date.now()
      })
    );
  });

  it("denies notification message payloads that are not short strings", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(
      addDoc(collection(db, "notifications"), {
        to: "bob", from: "Alice", fromUid: "alice",
        type: "mention", message: { html: "<script>" },
        read: false, created: Date.now()
      })
    );
  });

  it("restricts notification reads and read-state changes to the recipient", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "notifications/recipient-only"), {
        to: "bob", from: "Alice", fromUid: "alice",
        type: "mention", read: false, created: Date.now()
      });
    });
    const recipient = testEnv.authenticatedContext("bob").firestore();
    const sender = testEnv.authenticatedContext("alice").firestore();
    const stranger = testEnv.authenticatedContext("mallory").firestore();
    await assertSucceeds(getDoc(doc(recipient, "notifications/recipient-only")));
    await assertFails(getDoc(doc(sender, "notifications/recipient-only")));
    await assertFails(getDoc(doc(stranger, "notifications/recipient-only")));
    await assertSucceeds(updateDoc(doc(recipient, "notifications/recipient-only"), { read: true }));
    await assertFails(updateDoc(doc(sender, "notifications/recipient-only"), { read: true }));
    await assertFails(updateDoc(doc(stranger, "notifications/recipient-only"), { read: true }));
  });

  it("denies recipients from setting a non-boolean notification read state", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "notifications/n1"), {
        to: "bob", from: "Alice", fromUid: "alice",
        type: "mention", read: false, created: Date.now()
      });
    });
    const db = testEnv.authenticatedContext("bob").firestore();
    await assertFails(updateDoc(doc(db, "notifications/n1"), { read: "yes" }));
  });

  it("denies a user from creating a notification addressed to themselves", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(
      addDoc(collection(db, "notifications"), {
        to: "alice", from: "Alice", fromUid: "alice",
        type: "follow", read: false, created: Date.now()
      })
    );
  });

  it("allows an owner to create a story with supported caption and audience fields", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(
      addDoc(collection(db, "stories"), {
        url: "https://cdn.example/story.jpg", type: "image",
        owner: "Alice", ownerUid: "alice", ownerPic: "https://cdn.example/a.jpg",
        created: Date.now(), caption: "Hello", visibility: "closeFriends",
        archived: false, highlighted: false
      })
    );
  });

  it("blocks non-followers from reading a public-labelled story owned by a private account", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      const db = context.firestore();
      await setDoc(doc(db, "public_profiles/alice"), {
        uid: "alice", name: "Alice", username: "alice", isPrivate: true
      });
      await setDoc(doc(db, "stories/private_public_story"), {
        url: "https://cdn.example/story.jpg", type: "image",
        owner: "Alice", ownerUid: "alice", ownerPic: "",
        created: Date.now(), visibility: "public"
      });
    });
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(getDoc(doc(bobDb, "stories/private_public_story")));
  });

  it("allows an accepted follower to read a public-labelled story from a private account", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      const db = context.firestore();
      await setDoc(doc(db, "public_profiles/alice"), {
        uid: "alice", name: "Alice", username: "alice", isPrivate: true
      });
      await setDoc(doc(db, "follows/bob_alice"), {
        follower: "bob", following: "alice", created: Date.now()
      });
      await setDoc(doc(db, "stories/private_public_story"), {
        url: "https://cdn.example/story.jpg", type: "image",
        owner: "Alice", ownerUid: "alice", ownerPic: "",
        created: Date.now(), visibility: "public"
      });
    });
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertSucceeds(getDoc(doc(bobDb, "stories/private_public_story")));
  });

  it("requires private-account followers as well as close-friends membership", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      const db = context.firestore();
      await setDoc(doc(db, "public_profiles/alice"), {
        uid: "alice", name: "Alice", username: "alice", isPrivate: true
      });
      await setDoc(doc(db, "stories/private_close_story"), {
        url: "https://cdn.example/story.jpg", type: "image",
        owner: "Alice", ownerUid: "alice", ownerPic: "",
        created: Date.now(), visibility: "closeFriends"
      });
      await setDoc(doc(db, "close_friends/alice/members/bob"), {uid: "bob", created: Date.now()});
    });
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(getDoc(doc(bobDb, "stories/private_close_story")));
  });

  it("allows an eligible viewer to create one immutable Story view receipt", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      const db = context.firestore();
      await setDoc(doc(db, "stories/story_view_test"), {
        url: "https://cdn.example/story.jpg", type: "image",
        owner: "Alice", ownerUid: "alice", ownerPic: "",
        created: Date.now(), visibility: "public"
      });
    });
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertSucceeds(setDoc(doc(bobDb, "stories/story_view_test/views/bob"), {
      viewerUid: "bob", created: Date.now()
    }));
    await assertFails(setDoc(doc(bobDb, "stories/story_view_test/views/bob"), {
      viewerUid: "bob", created: Date.now()
    }));
  });

  it("allows a viewer one immutable like edge on a readable Story", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "stories/story_like_test"), {
        url: "https://cdn.example/story.jpg", type: "image",
        owner: "Alice", ownerUid: "alice", ownerPic: "",
        created: Date.now(), visibility: "public"
      });
    });
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    const likeRef = doc(bobDb, "stories/story_like_test/reactions/bob");
    await assertSucceeds(setDoc(likeRef, { viewerUid: "bob", created: Date.now() }));
    await assertFails(setDoc(likeRef, { viewerUid: "bob", created: Date.now() }));
    await assertFails(updateDoc(likeRef, { created: Date.now() + 1 }));
    await assertSucceeds(deleteDoc(likeRef));
  });

  it("prevents self-likes and forged Story reaction identities", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "stories/story_like_owner"), {
        url: "https://cdn.example/story.jpg", type: "image",
        owner: "Alice", ownerUid: "alice", ownerPic: "",
        created: Date.now(), visibility: "public"
      });
    });
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(setDoc(doc(aliceDb, "stories/story_like_owner/reactions/alice"), {
      viewerUid: "alice", created: Date.now()
    }));
    await assertFails(setDoc(doc(bobDb, "stories/story_like_owner/reactions/eve"), {
      viewerUid: "eve", created: Date.now()
    }));
  });

  it("rejects negative timestamps and mismatched Story view identities", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "stories/story_view_validation"), {
        url: "https://cdn.example/story.jpg", type: "image",
        owner: "Alice", ownerUid: "alice", ownerPic: "",
        created: Date.now(), visibility: "public"
      });
    });
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(setDoc(doc(bobDb, "stories/story_view_validation/views/bob"), {
      viewerUid: "bob", created: -1
    }));
    await assertFails(setDoc(doc(bobDb, "stories/story_view_validation/views/bob"), {
      viewerUid: "alice", created: 100
    }));
  });

  it("prevents another user from forging a Story view receipt", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      const db = context.firestore();
      await setDoc(doc(db, "stories/story_view_forge"), {
        url: "https://cdn.example/story.jpg", type: "image",
        owner: "Alice", ownerUid: "alice", ownerPic: "",
        created: Date.now(), visibility: "public"
      });
    });
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(setDoc(doc(bobDb, "stories/story_view_forge/views/eve"), {
      viewerUid: "eve", created: Date.now()
    }));
  });

  it("allows a story marked followers-only", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(addDoc(collection(aliceDb, "stories"), {
      url: "https://cdn.example/story.jpg", type: "image",
      owner: "Alice", ownerUid: "alice", ownerPic: "",
      created: Date.now(), visibility: "followers"
    }));
  });

  it("denies a story with an unsupported audience value", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(
      addDoc(collection(db, "stories"), {
        url: "https://cdn.example/story.jpg", type: "image",
        owner: "Alice", ownerUid: "alice", ownerPic: "https://cdn.example/a.jpg",
        created: Date.now(), visibility: "everyone-but-not-public"
      })
    );
  });

  it("denies an oversized story caption", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(
      addDoc(collection(db, "stories"), {
        url: "https://cdn.example/story.jpg", type: "image",
        owner: "Alice", ownerUid: "alice", ownerPic: "https://cdn.example/a.jpg",
        created: Date.now(), caption: "x".repeat(301)
      })
    );
  });

  it("does not let a legacy request_accepted marker authorize new messages", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "messages/legacy_accept_marker"), {
        from: "bob", to: "alice", type: "request_accepted",
        text: "", created: 100, read: true, reaction: null, replyTo: null
      });
    });
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(db, "messages"), {
      from: "alice", to: "bob", type: "text", text: "Legacy bypass attempt",
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
  });

  it("does not let a legacy request_ignored marker authorize new messages", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "messages/legacy_ignore_marker"), {
        from: "bob", to: "alice", type: "request_ignored",
        text: "", created: 100, read: true, reaction: null, replyTo: null
      });
    });
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(db, "messages"), {
      from: "alice", to: "bob", type: "text", text: "Ignored bypass attempt",
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
  });

  it("allows the first message only when its pending request is created atomically", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(runTransaction(db, async tx => {
      tx.set(doc(db, "dm_requests/alice_bob"), {
        from: "alice", to: "bob", status: "pending", created: Date.now()
      });
      tx.set(doc(collection(db, "messages")), {
        from: "alice", to: "bob", type: "text", text: "Hello",
        created: Date.now(), read: false, reaction: null, replyTo: null
      });
    }));
  });

  it("denies a message that bypasses DM request state", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(db, "messages"), {
      from: "alice", to: "bob", type: "text", text: "Bypass",
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
  });

  it("denies a second message while the first request is still pending", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(runTransaction(db, async tx => {
      tx.set(doc(db, "dm_requests/alice_bob"), {
        from: "alice", to: "bob", status: "pending", created: Date.now()
      });
      tx.set(doc(db, "messages/first_pending"), {
        from: "alice", to: "bob", type: "text", text: "First request",
        created: Date.now(), read: false, reaction: null, replyTo: null
      });
    }));
    await assertFails(addDoc(collection(db, "messages"), {
      from: "alice", to: "bob", type: "text", text: "Second before acceptance",
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
  });

  it("denies the recipient from replying before accepting the request", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "dm_requests/alice_bob"), {
        from: "alice", to: "bob", status: "pending", created: 100
      });
    });
    const db = testEnv.authenticatedContext("bob").firestore();
    await assertFails(addDoc(collection(db, "messages"), {
      from: "bob", to: "alice", type: "text", text: "Reply before accept",
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
  });

  it("denies a sender from reopening an ignored request with another first message", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "dm_requests/alice_bob"), {
        from: "alice", to: "bob", status: "ignored", created: 100,
        resolvedBy: "bob", resolvedAt: 200
      });
    });
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(runTransaction(db, async tx => {
      tx.set(doc(db, "messages/reopen_ignored"), {
        from: "alice", to: "bob", type: "text", text: "Try again",
        created: Date.now(), read: false, reaction: null, replyTo: null
      });
    }));
  });

  it("allows messages after either participant has an accepted request", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "dm_requests/alice_bob"), {
        from: "alice", to: "bob", status: "accepted", created: 100,
        resolvedBy: "bob", resolvedAt: 200
      });
    });
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(addDoc(collection(db, "messages"), {
      from: "alice", to: "bob", type: "text", text: "After accept",
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
  });

  it("allows a message recipient to read the message", async () => {
    let messageId;
    await testEnv.withSecurityRulesDisabled(async (context) => {
      const ref = doc(context.firestore(), "messages/testMessage");
      await setDoc(ref, {
        from: "alice",
        to: "bob",
        type: "text",
        text: "Hello",
        created: Date.now(),
        read: false,
        reaction: null,
        replyTo: null
      });
      messageId = ref.id;
    });

    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertSucceeds(getDoc(doc(bobDb, "messages", messageId)));
  });

  it("denies an unrelated user from reading a private message", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "messages/testMessage"), {
        from: "alice",
        to: "bob",
        type: "text",
        text: "Private",
        created: Date.now(),
        read: false,
        reaction: null,
        replyTo: null
      });
    });

    const malloryDb = testEnv.authenticatedContext("mallory").firestore();
    await assertFails(getDoc(doc(malloryDb, "messages/testMessage")));
  });

  it("allows legacy recipient read receipts without a timestamp", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "messages/legacyRead"), {
        from: "alice", to: "bob", type: "text", text: "Legacy",
        created: 100, read: false, reaction: null, replyTo: null
      });
    });
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertSucceeds(updateDoc(doc(bobDb, "messages/legacyRead"), { read: true }));
  });

  it("denies the sender from forging a recipient read receipt", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "messages/testMessage"), {
        from: "alice", to: "bob", type: "text", text: "Hello",
        created: 100, read: false, reaction: null, replyTo: null
      });
    });
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(updateDoc(doc(aliceDb, "messages/testMessage"), {
      read: true, readAt: Date.now()
    }));
  });

  it("denies a read receipt timestamp earlier than message creation", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "messages/testMessage"), {
        from: "alice", to: "bob", type: "text", text: "Hello",
        created: 200, read: false, reaction: null, replyTo: null
      });
    });
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(updateDoc(doc(bobDb, "messages/testMessage"), {
      read: true, readAt: 100
    }));
  });

  it("allows the recipient to mark a message as read", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "messages/testMessage"), {
        from: "alice",
        to: "bob",
        type: "text",
        text: "Hello",
        created: Date.now(),
        read: false,
        reaction: null,
        replyTo: null
      });
    });

    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertSucceeds(
      updateDoc(doc(bobDb, "messages/testMessage"), { read: true, readAt: Date.now() })
    );
  });
});

describe("Klyro audience read enforcement", () => {
  it("denies unauthenticated reads of followers-only video documents", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "videos/privateVideo"), {
        ownerUid: "alice", visibility: "followers",
        title: "Private creator upload",
        url: "https://example.invalid/private.mp4",
        type: "video",
        created: Date.now()
      });
    });

    const anonymousDb = testEnv.unauthenticatedContext().firestore();
    await assertFails(getDoc(doc(anonymousDb, "videos/privateVideo")));
  });

  it("denies unauthenticated reads of followers-only story documents", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "stories/privateStory"), {
        ownerUid: "alice", visibility: "followers",
        owner: "Alice",
        url: "https://example.invalid/story.jpg",
        type: "image",
        created: Date.now()
      });
    });

    const anonymousDb = testEnv.unauthenticatedContext().firestore();
    await assertFails(getDoc(doc(anonymousDb, "stories/privateStory")));
  });

  it("allows only listed Close Friends to read a Close Friends story", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "stories/cfStory"), {
        ownerUid: "alice", visibility: "closeFriends",
        owner: "Alice", ownerPic: "", url: "https://example.invalid/cf.jpg",
        type: "image", created: Date.now()
      });
      await setDoc(doc(context.firestore(), "close_friends/alice/members/bob"), {uid: "bob", created: Date.now()});
    });
    const bob = testEnv.authenticatedContext("bob").firestore();
    const mallory = testEnv.authenticatedContext("mallory").firestore();
    await assertSucceeds(getDoc(doc(bob, "stories/cfStory")));
    await assertFails(getDoc(doc(mallory, "stories/cfStory")));
  });

  it("allows a follower to read followers-only videos but denies a non-follower", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "videos/followersVideo"), {
        ownerUid: "alice", visibility: "followers", title: "Followers",
        url: "https://example.invalid/followers.mp4", type: "video", created: Date.now()
      });
      await setDoc(doc(context.firestore(), "follows/bob_alice"), {
        follower: "bob", following: "alice", created: Date.now()
      });
    });
    const bob = testEnv.authenticatedContext("bob").firestore();
    const mallory = testEnv.authenticatedContext("mallory").firestore();
    await assertSucceeds(getDoc(doc(bob, "videos/followersVideo")));
    await assertFails(getDoc(doc(mallory, "videos/followersVideo")));
  });

  it("denies non-owner reads of legacy posts with no visibility field", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "videos/legacyVideo"), {
        ownerUid: "alice", title: "Legacy", url: "https://example.invalid/legacy.mp4",
        type: "video", created: Date.now()
      });
    });
    const mallory = testEnv.authenticatedContext("mallory").firestore();
    const alice = testEnv.authenticatedContext("alice").firestore();
    await assertFails(getDoc(doc(mallory, "videos/legacyVideo")));
    await assertSucceeds(getDoc(doc(alice, "videos/legacyVideo")));
  });

  it("denies another signed-in user from reading private account documents", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "users/aliceDoc"), {
        uid: "alice",
        name: "Alice",
        email: "alice@example.invalid",
        coins: 1,
        isAdmin: false,
        isBlocked: false,
        verified: false
      });
    });

    const malloryDb = testEnv.authenticatedContext("mallory").firestore();
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(getDoc(doc(malloryDb, "users/aliceDoc")));
    await assertSucceeds(getDoc(doc(aliceDb, "users/aliceDoc")));
  });

  it("restricts owner audit logs to the verified owner custom claim", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "owner_audit_logs/role-change-1"), {
        actorUid: "owner", targetUid: "staff", action: "staff_role_assigned",
        role: "moderator", createdAt: 123
      });
    });
    const ownerDb = testEnv.authenticatedContext("owner", {klyroRole: "owner", admin: true}).firestore();
    const adminDb = testEnv.authenticatedContext("staff", {klyroRole: "admin", admin: true}).firestore();
    const userDb = testEnv.authenticatedContext("ordinary-user").firestore();

    await assertSucceeds(getDoc(doc(ownerDb, "owner_audit_logs/role-change-1")));
    await assertFails(getDoc(doc(adminDb, "owner_audit_logs/role-change-1")));
    await assertFails(getDoc(doc(userDb, "owner_audit_logs/role-change-1")));
    await assertFails(setDoc(doc(ownerDb, "owner_audit_logs/forged"), {action: "forged"}));
    await assertFails(deleteDoc(doc(ownerDb, "owner_audit_logs/role-change-1")));
  });

  it("does not treat an admin claim or editable profile flag as owner authority", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "owner_audit_logs/private"), {action: "private"});
      await setDoc(doc(context.firestore(), "users/adminDoc"), {
        uid: "admin-user", name: "Admin", coins: 1,
        isAdmin: true, isBlocked: false, verified: false
      });
    });
    const adminDb = testEnv.authenticatedContext("admin-user", {admin: true}).firestore();
    await assertFails(getDoc(doc(adminDb, "owner_audit_logs/private")));
  });

  it("allows a trusted admin claim to read account documents", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "users/aliceDoc"), {
        uid: "alice", name: "Alice", coins: 1,
        isAdmin: false, isBlocked: false, verified: false
      });
    });
    const adminDb = testEnv.authenticatedContext("moderator", {admin: true}).firestore();
    await assertSucceeds(getDoc(doc(adminDb, "users/aliceDoc")));
  });

  it("allows owners to update safe presence in their public profile", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "public_profiles/alice"), {
        uid: "alice", name: "Alice", username: "alice", isPrivate: false
      });
    });
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(updateDoc(doc(aliceDb, "public_profiles/alice"), {
      lastActive: Date.now()
    }));
    await assertFails(updateDoc(doc(aliceDb, "public_profiles/alice"), {
      typingTo: "bob", typingAt: Date.now()
    }));
  });

  it("denies another user from changing public presence", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "public_profiles/alice"), {
        uid: "alice", name: "Alice", username: "alice", isPrivate: false
      });
    });
    const mallory = testEnv.authenticatedContext("mallory").firestore();
    await assertFails(updateDoc(doc(mallory, "public_profiles/alice"), {lastActive: Date.now()}));
  });

  it("allows the app's story creation payload with Close Friends audience fields", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(
      addDoc(collection(aliceDb, "stories"), {
        url: "https://example.invalid/story.jpg",
        type: "image",
        owner: "Alice",
        ownerUid: "alice",
        ownerPic: "https://example.invalid/alice.jpg",
        created: Date.now(),
        caption: "A story for close friends",
        visibility: "closeFriends"
      })
    );
  });

  it("allows the story owner to update the displayed owner name", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "stories/story1"), {
        url: "https://example.invalid/story.jpg",
        type: "image",
        owner: "Old name",
        ownerUid: "alice",
        ownerPic: "https://example.invalid/alice.jpg",
        created: Date.now()
      });
    });

    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(
      updateDoc(doc(aliceDb, "stories/story1"), { owner: "New name" })
    );
  });

  it("allows the app's Close Friends list update", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "users/aliceDoc"), {
        uid: "alice",
        name: "Alice",
        coins: 1,
        isAdmin: false,
        isBlocked: false,
        verified: false
      });
    });

    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(
      updateDoc(doc(aliceDb, "users/aliceDoc"), { closeFriendsUids: ["bob"] })
    );
  });

  it("allows numeric voice duration and rejects a non-numeric duration", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await seedAcceptedDm("alice", "bob");
    await assertSucceeds(
      addDoc(collection(aliceDb, "messages"), {
        from: "alice",
        to: "bob",
        type: "voice",
        text: "https://example.invalid/voice.webm",
        duration: 12,
        created: Date.now(),
        read: false,
        reaction: null,
        replyTo: null
      })
    );
    await assertFails(
      addDoc(collection(aliceDb, "messages"), {
        from: "alice",
        to: "bob",
        type: "voice",
        text: "https://example.invalid/voice.webm",
        duration: "twelve",
        created: Date.now(),
        read: false,
        reaction: null,
        replyTo: null
      })
    );
  });
});

  it("blocks arbitrary engagement counter changes by unrelated signed-in clients", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "videos/video1"), {
        ownerUid: "alice",
        title: "Creator video",
        url: "https://example.invalid/video.mp4",
        type: "video",
        created: Date.now(),
        likes: 2,
        views: 10
      });
    });

    const malloryDb = testEnv.authenticatedContext("mallory").firestore();
    await assertFails(
      updateDoc(doc(malloryDb, "videos/video1"), { likes: 999999, views: 999999 })
    );
  });

  it("allows a user to create a valid follow edge from their own account", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(setDoc(doc(aliceDb, "follows/alice_bob"), {
      follower: "alice", following: "bob", created: Date.now()
    }));
  });

  it("denies non-deterministic follow-edge document IDs", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(setDoc(doc(aliceDb, "follows/random-id"), {
      follower: "alice", following: "bob", created: Date.now()
    }));
  });

  it("denies a user from creating a self-follow edge", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(setDoc(doc(aliceDb, "follows/alice_alice"), {
      follower: "alice", following: "alice", created: Date.now()
    }));
  });

  it("allows a private-account owner to create a follow edge for a pending request", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "follow_requests/alice_bob"), {
        from: "alice", to: "bob", status: "pending", created: Date.now()
      });
    });
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertSucceeds(setDoc(doc(bobDb, "follows/alice_bob"), {
      follower: "alice", following: "bob", created: Date.now()
    }));
  });

  it("denies a recipient from creating a follow edge without a pending request", async () => {
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(setDoc(doc(bobDb, "follows/alice_bob"), {
      follower: "alice", following: "bob", created: Date.now()
    }));
  });

  it("requires deterministic follow-request IDs and valid pending request data", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(setDoc(doc(aliceDb, "follow_requests/alice_bob"), {
      from: "alice", to: "bob", status: "pending", created: Date.now()
    }));
    await assertFails(setDoc(doc(aliceDb, "follow_requests/random-id"), {
      from: "alice", to: "bob", status: "pending", created: Date.now()
    }));
  });

  it("denies an unrecognized message type", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(
      addDoc(collection(aliceDb, "messages"), {
        from: "alice",
        to: "bob",
        type: "unrecognized_privileged_event",
        text: "payload",
        created: Date.now(),
        read: false,
        reaction: null,
        replyTo: null
      })
    );
  });

  it("denies voice messages with durations outside the five-minute limit", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      from: "alice", to: "bob", type: "voice",
      text: "https://example.invalid/voice.webm", duration: 301,
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
  });

  it("allows voice messages at the exact five-minute duration limit", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await seedAcceptedDm("alice", "bob");
    await assertSucceeds(addDoc(collection(aliceDb, "messages"), {
      from: "alice", to: "bob", type: "voice",
      text: "https://example.invalid/voice.webm", duration: 300,
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
  });

  it("denies voice messages without a duration", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      from: "alice", to: "bob", type: "voice",
      text: "https://example.invalid/voice.webm",
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
  });

  it("rejects non-HTTPS voice and image attachment URLs", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await seedAcceptedDm("alice", "bob");
    const common = {
      from: "alice", to: "bob", created: Date.now(),
      read: false, reaction: null, replyTo: null
    };
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      ...common, type: "voice", text: "http://cdn.example/voice.webm", duration: 12
    }));
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      ...common, type: "image", text: "http://cdn.example/photo.jpg"
    }));
    await assertSucceeds(addDoc(collection(aliceDb, "messages"), {
      ...common, type: "image", text: "https://cdn.example/photo.jpg"
    }));
  });

  it("rejects empty voice URLs and non-HTTPS Story-reply URLs", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    const common = {
      from: "alice", to: "bob", created: Date.now(),
      read: false, reaction: null, replyTo: null
    };
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      ...common, type: "voice", text: "", duration: 1
    }));
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      ...common, type: "story_reply",
      text: "Reply", share: { url: "http://example.invalid/story.jpg", type: "image" }
    }));
  });

  it("denies duration metadata on non-voice messages", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      from: "alice", to: "bob", type: "text", text: "hello", duration: 12,
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
  });

  it("validates video-share and Story-reply payload shapes", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await seedAcceptedDm("alice", "bob");
    const common = {
      from: "alice", to: "bob", text: "Shared content",
      created: Date.now(), read: false, reaction: null, replyTo: null
    };
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      ...common, type: "video_share"
    }));
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      ...common, type: "video_share",
      share: { id: "v1", title: "Title", owner: "Alice", url: "", thumb: "", injected: true }
    }));
    await assertSucceeds(addDoc(collection(aliceDb, "messages"), {
      ...common, type: "video_share",
      share: { id: "v1", title: "Title", owner: "Alice", url: "https://cdn.example/v.mp4", thumb: "" }
    }));
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      ...common, type: "video_share",
      share: { id: "v2", title: "Title", owner: "Alice", url: "http://cdn.example/v.mp4", thumb: "" }
    }));
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      ...common, type: "video_share",
      share: { id: "v3", title: "Title", owner: "Alice", url: "", thumb: "javascript:alert(1)" }
    }));
    await assertSucceeds(addDoc(collection(aliceDb, "messages"), {
      ...common, type: "video_share",
      share: { id: "v4", title: "Text post", owner: "Alice", url: "", thumb: "" }
    }));
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      ...common, type: "story_reply",
      share: { url: "https://cdn.example/story.jpg", type: "image", extra: "bad" }
    }));
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      ...common, type: "story_reply",
      share: { url: "https://cdn.example/story.jpg", type: "audio" }
    }));
    await assertSucceeds(addDoc(collection(aliceDb, "messages"), {
      ...common, type: "story_reply",
      share: { url: "https://cdn.example/story.jpg", type: "image" }
    }));
  });

  it("rejects malformed DM read, reaction, and reply metadata", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await seedAcceptedDm("alice", "bob");
    const base = {
      from: "alice", to: "bob", type: "text", text: "hello",
      created: Date.now(), read: false, reaction: null, replyTo: null
    };
    await assertFails(addDoc(collection(aliceDb, "messages"), { ...base, read: "false" }));
    await assertFails(addDoc(collection(aliceDb, "messages"), { ...base, created: -1 }));
    await assertFails(addDoc(collection(aliceDb, "messages"), { ...base, reaction: { emoji: "❤️" } }));
    await assertFails(addDoc(collection(aliceDb, "messages"), { ...base, reaction: "this reaction is too long" }));
    await assertFails(addDoc(collection(aliceDb, "messages"), { ...base, reaction: "🔥" }));
    await assertSucceeds(addDoc(collection(aliceDb, "messages"), { ...base, reaction: "😂" }));
    await assertFails(addDoc(collection(aliceDb, "messages"), { ...base, replyTo: 42 }));
    await assertFails(addDoc(collection(aliceDb, "messages"), { ...base, replyTo: "x".repeat(129) }));
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      ...base, replyTo: { id: "m1", text: "quoted", from: "alice", extra: true }
    }));
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      ...base, replyTo: { id: "m1", text: "quoted", from: 42 }
    }));
    await assertSucceeds(addDoc(collection(aliceDb, "messages"), {
      ...base, replyTo: { id: "m1", text: "quoted", from: "bob" }
    }));
  });

  it("rejects invalid DM read and reaction updates", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "messages/update-validation"), {
        from: "alice", to: "bob", type: "text", text: "hello",
        created: Date.now(), read: false, reaction: null, replyTo: null
      });
    });
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    const message = (db) => doc(db, "messages/update-validation");
    await assertFails(updateDoc(message(bobDb), { read: "yes" }));
    await assertFails(updateDoc(message(aliceDb), { reaction: { emoji: "❤️" } }));
    await assertFails(updateDoc(message(bobDb), { reaction: "reaction-too-long" }));
    await assertFails(updateDoc(message(bobDb), { reaction: "🔥" }));
    await assertSucceeds(updateDoc(message(bobDb), { read: true }));
    await assertFails(updateDoc(message(bobDb), { read: false }));
    await assertSucceeds(updateDoc(message(aliceDb), { reaction: "❤️" }));
  });

  it("restricts internal DM request markers to empty read-only metadata", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    const common = {
      from: "alice", to: "bob", created: Date.now(),
      read: true, reaction: null, replyTo: null
    };
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      ...common, type: "request_accepted", text: ""
    }));
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      ...common, type: "request_ignored", text: ""
    }));
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      ...common, type: "request_accepted", text: "forged message"
    }));
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      ...common, type: "request_ignored", text: "", read: false
    }));
  });

  it("denies a message sent to the sender themself", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      from: "alice", to: "alice", type: "text", text: "self",
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
  });

  it("keeps an ended call from being claimed by the recipient transaction", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "calls/transaction-race"), {
        from: "alice", to: "bob", type: "audio", status: "ringing",
        offer: { type: "offer", sdp: "test-offer" }, created: Date.now()
      });
    });

    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    const callRef = doc(bobDb, "calls/transaction-race");
    await assertSucceeds(updateDoc(doc(aliceDb, "calls/transaction-race"), {
      status: "ended"
    }));

    const claimed = await runTransaction(bobDb, async tx => {
      const latest = await tx.get(callRef);
      if (!latest.exists() || latest.data().status !== "ringing") return false;
      tx.update(callRef, {
        status: "accepted",
        answer: { type: "answer", sdp: "test-answer" }
      });
      return true;
    });
    if (claimed !== false) throw new Error("Ended call must not be claimed");
    const finalCall = await getDoc(callRef);
    if (finalCall.data().status !== "ended") {
      throw new Error("Call status changed after the rejected claim");
    }
  });

  it("denies a recipient from accepting a call after it has ended", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "calls/call1"), {
        from: "alice",
        to: "bob",
        type: "video",
        status: "ended",
        offer: { type: "offer", sdp: "test-offer" },
        created: Date.now()
      });
    });

    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(
      updateDoc(doc(bobDb, "calls/call1"), {
        status: "accepted",
        answer: { type: "answer", sdp: "test-answer" }
      })
    );
  });

  it("rejects malformed or self-addressed call invitations", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    const base = {
      from: "alice", to: "bob", type: "video", status: "ringing",
      offer: { type: "offer", sdp: "valid-offer-sdp" }, created: Date.now()
    };
    await assertFails(addDoc(collection(aliceDb, "calls"), { ...base, to: "alice" }));
    await assertFails(addDoc(collection(aliceDb, "calls"), { ...base, to: "" }));
    await assertFails(addDoc(collection(aliceDb, "calls"), { ...base, to: "u".repeat(129) }));
    await assertFails(addDoc(collection(aliceDb, "calls"), { ...base, created: -1 }));
    await assertFails(addDoc(collection(aliceDb, "calls"), { ...base, type: "screen" }));
    await assertFails(addDoc(collection(aliceDb, "calls"), {
      ...base, offer: { type: "answer", sdp: "not-an-offer" }
    }));
    await assertFails(addDoc(collection(aliceDb, "calls"), {
      ...base, offer: { type: "offer", sdp: 123 }
    }));
    await assertFails(addDoc(collection(aliceDb, "calls"), {
      ...base, unexpected: true
    }));
  });

  it("restricts call document reads to the two participants", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "calls/private-read"), {
        from: "alice", to: "bob", type: "audio", status: "ringing",
        offer: { type: "offer", sdp: "test-offer" }, created: Date.now()
      });
    });
    const alice = testEnv.authenticatedContext("alice").firestore();
    const bob = testEnv.authenticatedContext("bob").firestore();
    const stranger = testEnv.authenticatedContext("mallory").firestore();
    await assertSucceeds(getDoc(doc(alice, "calls/private-read")));
    await assertSucceeds(getDoc(doc(bob, "calls/private-read")));
    await assertFails(getDoc(doc(stranger, "calls/private-read")));
  });

  it("allows a recipient to accept a call while it is ringing", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "calls/call1"), {
        from: "alice",
        to: "bob",
        type: "video",
        status: "ringing",
        offer: { type: "offer", sdp: "test-offer" },
        created: Date.now()
      });
    });

    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertSucceeds(
      updateDoc(doc(bobDb, "calls/call1"), {
        status: "accepted",
        answer: { type: "answer", sdp: "test-answer" }
      })
    );
  });

  it("rejects empty and oversized call answer SDP", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "calls/answer-size"), {
        from: "alice", to: "bob", type: "audio", status: "ringing",
        offer: { type: "offer", sdp: "test-offer" }, created: Date.now()
      });
    });
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    const call = doc(bobDb, "calls/answer-size");
    await assertFails(updateDoc(call, {
      status: "accepted", answer: { type: "answer", sdp: "" }
    }));
    await assertFails(updateDoc(call, {
      status: "accepted", answer: { type: "answer", sdp: "x".repeat(200001) }
    }));
    await assertSucceeds(updateDoc(call, {
      status: "accepted", answer: { type: "answer", sdp: "valid-answer-sdp" }
    }));
  });

  it("restricts call status transitions to the correct participant", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "calls/status-roles"), {
        from: "alice", to: "bob", type: "audio", status: "ringing",
        offer: { type: "offer", sdp: "test-offer" }, created: Date.now()
      });
    });
    const alice = testEnv.authenticatedContext("alice").firestore();
    const bob = testEnv.authenticatedContext("bob").firestore();
    const callerCall = doc(alice, "calls/status-roles");
    const receiverCall = doc(bob, "calls/status-roles");
    await assertFails(updateDoc(callerCall, { status: "rejected" }));
    await assertFails(updateDoc(receiverCall, { status: "missed" }));
    await assertSucceeds(updateDoc(receiverCall, { status: "rejected" }));
    // A rejected call is terminal; the caller cannot relabel it as missed.
    await assertFails(updateDoc(callerCall, { status: "missed" }));
    await assertFails(updateDoc(callerCall, { status: "ended" }));
    await assertFails(updateDoc(receiverCall, { status: "ended" }));

    // If the recipient accepted but WebRTC never connected, only the caller
    // may finish the unanswered attempt as missed after the ring timeout.
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "calls/accepted-timeout"), {
        from: "alice", to: "bob", type: "audio", status: "accepted",
        offer: { type: "offer", sdp: "test-offer" },
        answer: { type: "answer", sdp: "test-answer" }, created: Date.now()
      });
    });
    await assertSucceeds(updateDoc(doc(alice, "calls/accepted-timeout"), {
      status: "missed"
    }));
    await assertFails(updateDoc(doc(bob, "calls/accepted-timeout"), {
      status: "missed"
    }));
    // Once missed, neither participant may rewrite the terminal status.
    await assertFails(updateDoc(doc(alice, "calls/accepted-timeout"), { status: "ended" }));
    await assertFails(updateDoc(doc(bob, "calls/accepted-timeout"), { status: "ended" }));
  });

  it("allows either participant to end an active call but not revive it", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "calls/end-by-caller"), {
        from: "alice", to: "bob", type: "audio", status: "accepted",
        offer: { type: "offer", sdp: "test-offer" },
        answer: { type: "answer", sdp: "test-answer" }, created: Date.now()
      });
      await setDoc(doc(context.firestore(), "calls/end-by-recipient"), {
        from: "alice", to: "bob", type: "audio", status: "accepted",
        offer: { type: "offer", sdp: "test-offer" },
        answer: { type: "answer", sdp: "test-answer" }, created: Date.now()
      });
    });
    const alice = testEnv.authenticatedContext("alice").firestore();
    const bob = testEnv.authenticatedContext("bob").firestore();
    await assertSucceeds(updateDoc(doc(alice, "calls/end-by-caller"), { status: "ended" }));
    await assertSucceeds(updateDoc(doc(bob, "calls/end-by-recipient"), { status: "ended" }));
    await assertFails(updateDoc(doc(alice, "calls/end-by-caller"), { status: "accepted" }));
    await assertFails(updateDoc(doc(bob, "calls/end-by-recipient"), { status: "accepted" }));
  });

  it("prevents deleting active calls and permits caller cleanup after termination", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      const db = context.firestore();
      await setDoc(doc(db, "calls/active-delete"), {
        from: "alice", to: "bob", type: "audio", status: "accepted",
        offer: { type: "offer", sdp: "test-offer" },
        answer: { type: "answer", sdp: "test-answer" }, created: Date.now()
      });
      await setDoc(doc(db, "calls/ended-delete"), {
        from: "alice", to: "bob", type: "audio", status: "ended",
        offer: { type: "offer", sdp: "test-offer" }, created: Date.now()
      });
    });
    const alice = testEnv.authenticatedContext("alice").firestore();
    const bob = testEnv.authenticatedContext("bob").firestore();
    await assertFails(deleteDoc(doc(alice, "calls/active-delete")));
    await assertFails(deleteDoc(doc(bob, "calls/ended-delete")));
    await assertSucceeds(deleteDoc(doc(alice, "calls/ended-delete")));
  });

  it("prevents changing an accepted call answer after acceptance", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "calls/answer-immutable"), {
        from: "alice", to: "bob", type: "audio", status: "accepted",
        offer: { type: "offer", sdp: "test-offer" },
        answer: { type: "answer", sdp: "original-answer" }, created: Date.now()
      });
    });
    const bob = testEnv.authenticatedContext("bob").firestore();
    await assertFails(updateDoc(doc(bob, "calls/answer-immutable"), {
      answer: { type: "answer", sdp: "replacement-answer" }
    }));
  });

  it("denies a recipient from attaching an answer when rejecting a call", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "calls/call1"), {
        from: "alice", to: "bob", type: "video", status: "ringing",
        offer: { type: "offer", sdp: "test-offer" }, created: Date.now()
      });
    });
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(updateDoc(doc(bobDb, "calls/call1"), {
      status: "rejected", answer: { type: "answer", sdp: "unexpected" }
    }));
  });

  it("denies a recipient from accepting a call with a malformed answer", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "calls/call1"), {
        from: "alice", to: "bob", type: "video", status: "ringing",
        offer: { type: "offer", sdp: "test-offer" }, created: Date.now()
      });
    });
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(updateDoc(doc(bobDb, "calls/call1"), {
      status: "accepted", answer: { type: "offer", sdp: 42, unexpected: true }
    }));
  });

describe("Release-blocking privacy tests — activate after secure schema migration", () => {
  it.skip("denies unrelated users from reading private user-account documents");
  it.skip("denies non-followers from reading private creator videos");
  it.skip("denies non-Close-Friends users from reading Close Friends stories");
  it.skip("denies client writes to video likes and views counters");
  it.skip("denies client writes to balances and referral rewards");
  it.skip("accepts follow requests only through a validated trusted operation");
  it.skip("validates voice message duration and all message type payloads");
});


describe("Klyro app payload compatibility", () => {
  it("allows a creator to publish a text post with caption metadata", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(addDoc(collection(db, "videos"), {
      title: "Hello Klyro", caption: "", mentions: "", hashtags: "",
      url: "", mediaKind: "text", thumb: "", type: "post",
      category: "General", owner: "Alice", ownerUid: "alice",
      ownerPic: "", likes: 0, views: 0, created: Date.now()
    }));
  });

  it("allows a private-account creator to mark a new post for followers", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(addDoc(collection(db, "videos"), {
      title: "Followers-only post", caption: "", url: "", thumb: "",
      mediaKind: "text", type: "post", category: "General",
      owner: "Alice", ownerUid: "alice", ownerPic: "",
      likes: 0, views: 0, created: Date.now(), visibility: "followers"
    }));
  });

  it("rejects unsupported video visibility values", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(db, "videos"), {
      title: "Bad visibility", url: "", mediaKind: "text", type: "post",
      owner: "Alice", ownerUid: "alice", ownerPic: "",
      created: Date.now(), visibility: "everyone"
    }));
  });

  it("allows a creator to publish a poll post", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(addDoc(collection(db, "videos"), {
      title: "Choose one", caption: "", url: "", thumb: "",
      mediaKind: "text", type: "post", category: "General",
      owner: "Alice", ownerUid: "alice", ownerPic: "",
      likes: 0, views: 0, created: Date.now(),
      poll: { options: ["A", "B"], votes: [] }
    }));
  });

  it("allows a creator to publish a repost with source attribution", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(addDoc(collection(db, "videos"), {
      title: "Original", caption: "", mentions: "", hashtags: "",
      url: "https://cdn.example/video.mp4", thumb: "",
      mediaKind: "video", type: "short", category: "General",
      owner: "Alice", ownerUid: "alice", ownerPic: "",
      likes: 0, views: 0, created: Date.now(),
      repostOf: "source123", repostOwner: "Bob", repostOwnerUid: "bob"
    }));
  });

  it("rejects poll creation with pre-seeded embedded votes", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(db, "videos"), {
      title: "Forged poll", url: "", mediaKind: "text", type: "post",
      owner: "Alice", ownerUid: "alice", ownerPic: "", created: Date.now(),
      poll: { options: ["A", "B"], votes: [{ uid: "fake", optionIndex: 0, created: 1 }] }
    }));
  });

  it("prevents a poll owner from changing poll options or embedded vote history", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "videos/locked-poll"), {
        ownerUid: "alice", visibility: "public", title: "Poll",
        poll: { options: ["A", "B"], votes: [] }
      });
    });
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(updateDoc(doc(db, "videos/locked-poll"), {
      poll: { options: ["Changed", "B"], votes: [] }
    }));
  });

  it("rejects poll options that are not bounded non-empty strings", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(db, "videos"), {
      title: "Invalid option", url: "", mediaKind: "text", type: "post",
      owner: "Alice", ownerUid: "alice", ownerPic: "", created: Date.now(),
      poll: { options: ["A", " ".repeat(81)], votes: [] }
    }));
  });

  it("rejects a poll with fewer than two options", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(db, "videos"), {
      title: "Bad poll", url: "", mediaKind: "text", type: "post",
      owner: "Alice", ownerUid: "alice", ownerPic: "",
      created: Date.now(), poll: { options: ["Only one"], votes: [] }
    }));
  });

  it("allows a creator to publish a reply comment on a readable post and matching parent", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      const db = context.firestore();
      await setDoc(doc(db, "videos/post1"), {
        ownerUid: "alice", visibility: "public"
      });
      await setDoc(doc(db, "comments/comment1"), {
        videoId: "post1", authorUid: "bob", name: "Bob",
        text: "Parent", created: 1
      });
    });
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(addDoc(collection(db, "comments"), {
      videoId: "post1", authorUid: "alice", name: "Alice",
      text: "A reply", created: Date.now(), parentId: "comment1"
    }));
  });

  it("rejects comments on private posts the author cannot read", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "videos/private_post"), {
        ownerUid: "bob", visibility: "followers"
      });
    });
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(db, "comments"), {
      videoId: "private_post", authorUid: "alice", name: "Alice",
      text: "Should be blocked", created: Date.now()
    }));
  });

  it("rejects replies whose parent comment belongs to another post", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      const db = context.firestore();
      await setDoc(doc(db, "videos/post_a"), { ownerUid: "alice", visibility: "public" });
      await setDoc(doc(db, "videos/post_b"), { ownerUid: "alice", visibility: "public" });
      await setDoc(doc(db, "comments/parent_b"), {
        videoId: "post_b", authorUid: "bob", name: "Bob", text: "Other post", created: 1
      });
    });
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(db, "comments"), {
      videoId: "post_a", authorUid: "alice", name: "Alice",
      text: "Cross-thread reply", created: Date.now(), parentId: "parent_b"
    }));
  });

  it("allows a user to update supported public profile links", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "users/aliceDoc"), {
        uid: "alice", name: "Alice", coins: 1,
        isAdmin: false, isBlocked: false, verified: false
      });
    });
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(updateDoc(doc(db, "users/aliceDoc"), {
      website: "https://example.com", instagram: "@alice",
      publicEmail: "", publicPhone: ""
    }));
  });

  it("allows an owner to create a public profile projection", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(setDoc(doc(db, "public_profiles/alice"), {
      uid: "alice", name: "Alice", username: "alice", pic: "",
      bio: "Creator", isPrivate: false, publicEmail: "", updatedAt: Date.now()
    }));
  });

  it("denies an owner from self-assigning the verified badge on profile creation", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(setDoc(doc(db, "public_profiles/alice"), {
      uid: "alice", name: "Alice", username: "alice",
      isPrivate: false, verified: true, updatedAt: Date.now()
    }));
  });

  it("denies another user from modifying a public profile projection", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "public_profiles/alice"), {
        uid: "alice", name: "Alice", username: "alice", isPrivate: false
      });
    });
    const mallory = testEnv.authenticatedContext("mallory").firestore();
    await assertFails(updateDoc(doc(mallory, "public_profiles/alice"), { name: "Mallory" }));
  });

  it("allows a user to store private contact fields in their own private profile", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(setDoc(doc(db, "private_profiles/alice"), {
      uid: "alice", contactEmail: "alice@example.com",
      contactPhone: "", dob: "1995-01-01", updatedAt: Date.now()
    }));
  });

  it("denies another user from reading a private profile", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "private_profiles/alice"), {
        uid: "alice", contactEmail: "alice@example.com", updatedAt: Date.now()
      });
    });
    const mallory = testEnv.authenticatedContext("mallory").firestore();
    await assertFails(getDoc(doc(mallory, "private_profiles/alice")));
  });

  it("authorizes Close Friends Stories through private per-member documents", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      const db = context.firestore();
      await setDoc(doc(db, "stories/close_story_private"), {
        url: "https://cdn.example/story.jpg", type: "image",
        owner: "Alice", ownerUid: "alice", ownerPic: "",
        created: Date.now(), visibility: "closeFriends"
      });
      await setDoc(doc(db, "close_friends/alice/members/bob"), {
        uid: "bob", created: Date.now()
      });
    });
    const bob = testEnv.authenticatedContext("bob").firestore();
    const mallory = testEnv.authenticatedContext("mallory").firestore();
    const alice = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(getDoc(doc(bob, "stories/close_story_private")));
    await assertFails(getDoc(doc(mallory, "stories/close_story_private")));
    await assertSucceeds(getDoc(doc(alice, "close_friends/alice/members/bob")));
    await assertSucceeds(getDoc(doc(bob, "close_friends/alice/members/bob")));
    await assertFails(getDoc(doc(mallory, "close_friends/alice/members/bob")));

    // Membership lists must never be copied onto Story documents: Firestore
    // cannot redact individual fields from a document returned to an eligible viewer.
    await assertFails(addDoc(collection(alice, "stories"), {
      url: "https://cdn.example/story.jpg", type: "image",
      owner: "Alice", ownerUid: "alice", ownerPic: "",
      created: Date.now(), visibility: "closeFriends",
      closeFriendsUids: ["bob"]
    }));
    await assertFails(updateDoc(doc(alice, "stories/close_story_private"), {
      closeFriendsUids: ["bob"]
    }));
  });

  it("allows a user to submit a report only under their own reporter UID", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(addDoc(collection(db, "reports"), {
      targetType: "comment", targetId: "comment1", targetOwnerUid: "bob",
      postId: "post1", reporterUid: "alice", reporterName: "Alice",
      reason: "Spam", status: "open", createdAt: Date.now()
    }));
    await assertFails(addDoc(collection(db, "reports"), {
      targetType: "comment", targetId: "comment2",
      reporterUid: "mallory", reporterName: "Mallory",
      reason: "Spam", status: "open", createdAt: Date.now()
    }));
  });
});


describe("Klyro DM top-level attachment field allowlist", () => {
  const validMessage = () => ({
    from: "alice", to: "bob", type: "text", text: "Hello",
    created: Date.now(), read: false, reaction: null, replyTo: null
  });

  it("rejects an unused top-level image attachment field", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(db, "messages"), {
      ...validMessage(), image: "https://cdn.example/image.jpg"
    }));
  });

  it("rejects an unused top-level url attachment field", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(db, "messages"), {
      ...validMessage(), url: "https://cdn.example/file"
    }));
  });
});


describe("Klyro DM message deletion authorization", () => {
  async function seedMessage() {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "messages/delete_test"), {
        from: "alice", to: "bob", type: "text", text: "Private message",
        created: Date.now(), read: false, reaction: null, replyTo: null
      });
    });
  }

  it("allows only the original sender to unsend a DM", async () => {
    await seedMessage();
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(deleteDoc(doc(aliceDb, "messages/delete_test")));
  });

  it("does not allow the recipient to delete the sender's DM", async () => {
    await seedMessage();
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(deleteDoc(doc(bobDb, "messages/delete_test")));
  });

  it("does not allow an unrelated user to delete a DM", async () => {
    await seedMessage();
    const malloryDb = testEnv.authenticatedContext("mallory").firestore();
    await assertFails(deleteDoc(doc(malloryDb, "messages/delete_test")));
  });
});


describe("Klyro deterministic DM request state", () => {
  it("allows a sender to create their own pending request", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(setDoc(doc(db, "dm_requests/alice_bob"), {
      from: "alice", to: "bob", status: "pending", created: Date.now()
    }));
  });


  it("rejects recipients creating accepted or ignored requests without a sender request", async () => {
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(setDoc(doc(bobDb, "dm_requests/alice_bob"), {
      from: "alice", to: "bob", status: "accepted", created: Date.now(),
      resolvedBy: "bob", resolvedAt: Date.now()
    }));
    await assertFails(setDoc(doc(bobDb, "dm_requests/alice_bob"), {
      from: "alice", to: "bob", status: "ignored", created: Date.now(),
      resolvedBy: "bob", resolvedAt: Date.now()
    }));
  });

  it("rejects a sender creating a request on behalf of another user", async () => {
    const db = testEnv.authenticatedContext("mallory").firestore();
    await assertFails(setDoc(doc(db, "dm_requests/alice_bob"), {
      from: "alice", to: "bob", status: "pending", created: Date.now()
    }));
  });

  it("allows only the recipient to accept a pending request", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "dm_requests/alice_bob"), {
        from: "alice", to: "bob", status: "pending", created: 100
      });
    });
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertSucceeds(updateDoc(doc(bobDb, "dm_requests/alice_bob"), {
      status: "accepted", resolvedBy: "bob", resolvedAt: Date.now()
    }));
  });

  it("rejects the sender from accepting their own request", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "dm_requests/alice_bob"), {
        from: "alice", to: "bob", status: "pending", created: 100
      });
    });
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(updateDoc(doc(aliceDb, "dm_requests/alice_bob"), {
      status: "accepted", resolvedBy: "alice", resolvedAt: Date.now()
    }));
  });

  it("rejects a second resolution after a request is accepted", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "dm_requests/alice_bob"), {
        from: "alice", to: "bob", status: "accepted", created: 100,
        resolvedBy: "bob", resolvedAt: 200
      });
    });
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(updateDoc(doc(bobDb, "dm_requests/alice_bob"), {
      status: "ignored", resolvedBy: "bob", resolvedAt: Date.now()
    }));
  });

  it("prevents deleting a DM request to erase its state", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "dm_requests/alice_bob"), {
        from: "alice", to: "bob", status: "pending", created: 100
      });
    });
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(deleteDoc(doc(bobDb, "dm_requests/alice_bob")));
  });
});


describe("Klyro retired legacy /dms collection", () => {
  it("denies creating legacy DM documents", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(setDoc(doc(aliceDb, "dms/legacy_new"), {
      from: "alice", to: "bob", text: "legacy path"
    }));
  });

  it("denies participants reading legacy DM documents", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "dms/legacy_read"), {
        from: "alice", to: "bob", text: "private legacy content"
      });
    });
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(getDoc(doc(aliceDb, "dms/legacy_read")));
  });

  it("denies participants updating or deleting legacy DM documents", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "dms/legacy_mutate"), {
        from: "alice", to: "bob", text: "private legacy content", read: false
      });
    });
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(updateDoc(doc(bobDb, "dms/legacy_mutate"), {read: true}));
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(deleteDoc(doc(aliceDb, "dms/legacy_mutate")));
  });
});


describe("Klyro Story update validation", () => {
  async function seedStory(id) {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), `stories/${id}`), {
        url: "https://cdn.example/story.jpg", type: "image",
        owner: "Alice", ownerUid: "alice", ownerPic: "",
        created: 100, visibility: "public", caption: "Original"
      });
    });
  }

  it("allows an owner to update Story caption and audience with valid values", async () => {
    await seedStory("story_update_valid");
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(updateDoc(doc(aliceDb, "stories/story_update_valid"), {
      caption: "Updated caption", visibility: "followers", archived: true
    }));
  });

  it("rejects unsupported Story type or audience during update", async () => {
    await seedStory("story_update_invalid_values");
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(updateDoc(doc(aliceDb, "stories/story_update_invalid_values"), {
      type: "audio"
    }));
    await assertFails(updateDoc(doc(aliceDb, "stories/story_update_invalid_values"), {
      visibility: "everyone"
    }));
  });

  it("rejects malformed and oversized Story update fields", async () => {
    await seedStory("story_update_bad_fields");
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(updateDoc(doc(aliceDb, "stories/story_update_bad_fields"), {
      caption: "x".repeat(301)
    }));
    await assertFails(updateDoc(doc(aliceDb, "stories/story_update_bad_fields"), {
      archived: "true"
    }));
    await assertFails(updateDoc(doc(aliceDb, "stories/story_update_bad_fields"), {
      url: "x".repeat(2001)
    }));
  });

  it("does not allow a non-owner to update a Story", async () => {
    await seedStory("story_update_non_owner");
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(updateDoc(doc(bobDb, "stories/story_update_non_owner"), {
      caption: "Hijack"
    }));
  });

  it("rejects empty Story media URLs and changes to immutable creation or expiry metadata", async () => {
    await seedStory("story_update_immutable");
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(updateDoc(doc(aliceDb, "stories/story_update_immutable"), { url: "" }));
    await assertFails(updateDoc(doc(aliceDb, "stories/story_update_immutable"), { created: 200 }));
    await assertFails(updateDoc(doc(aliceDb, "stories/story_update_immutable"), { expiresAt: 999999 }));
  });
});


describe("Klyro Story creation metadata validation", () => {
  const validStory = () => ({
    url: "https://cdn.example/story.jpg", type: "image",
    owner: "Alice", ownerUid: "alice", ownerPic: "",
    created: Date.now(), visibility: "public"
  });

  it("accepts valid optional Story metadata", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(addDoc(collection(db, "stories"), {
      ...validStory(), title: "Weekend", archived: false, highlighted: true
    }));
  });

  it("rejects malformed optional Story metadata", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    for (const patch of [
      { title: 123 }, { archived: "false" }, { highlighted: 1 },
      { url: "" }, { url: "x".repeat(2001) }, { owner: "x".repeat(121) },
      { ownerPic: "x".repeat(2001) }, { created: -1 }
    ]) {
      await assertFails(addDoc(collection(db, "stories"), {
        ...validStory(), ...patch
      }));
    }
  });
});


describe("Klyro notification schema hardening", () => {
  const base = (overrides = {}) => ({
    to: "bob", from: "Alice", fromUid: "alice",
    type: "like", read: false, created: Date.now(), ...overrides
  });

  it("accepts the app's supported mention and like notification types", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(addDoc(collection(db, "notifications"), base()));
    await assertSucceeds(addDoc(collection(db, "notifications"), base({
      type: "mention", message: "mentioned you in a post"
    })));
  });

  it("rejects unsupported notification types and oversized sender labels", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(db, "notifications"), base({ type: "admin_grant" })));
    await assertFails(addDoc(collection(db, "notifications"), base({ from: "x".repeat(121) })));
  });

  it("rejects oversized following-post references", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(setDoc(doc(db, "notifications/oversized_post_ref"), base({
      type: "following_post", postId: "p".repeat(161), postType: "post"
    })));
  });
});


describe("Klyro comment and reply notification compatibility", () => {
  it("accepts comment and reply notifications with a bounded post reference", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    for (const type of ["comment", "reply"]) {
      await assertSucceeds(addDoc(collection(db, "notifications"), {
        to: "bob", from: "Alice", fromUid: "alice", type,
        postId: "video_123", read: false, created: Date.now()
      }));
    }
  });

  it("rejects comment notifications without a valid post reference", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(db, "notifications"), {
      to: "bob", from: "Alice", fromUid: "alice", type: "comment",
      read: false, created: Date.now()
    }));
    await assertFails(addDoc(collection(db, "notifications"), {
      to: "bob", from: "Alice", fromUid: "alice", type: "reply",
      postId: "x".repeat(161), read: false, created: Date.now()
    }));
  });

  it("rejects malformed comment metadata", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(db, "comments"), {
      videoId: "v1", authorUid: "alice", name: "x".repeat(121),
      text: "Hello", created: Date.now()
    }));
    await assertFails(addDoc(collection(db, "comments"), {
      videoId: "", authorUid: "alice", name: "Alice",
      text: "Hello", created: -1
    }));
  });
});


describe("Klyro comment reads inherit parent post audience", () => {
  async function seedPostAndComment(id, visibility = "public", privateOwner = false) {
    await testEnv.withSecurityRulesDisabled(async context => {
      const db = context.firestore();
      if (privateOwner) {
        await setDoc(doc(db, "public_profiles/alice"), {
          uid: "alice", name: "Alice", username: "alice", isPrivate: true
        });
      }
      await setDoc(doc(db, `videos/${id}`), {
        title: "Post", url: "", type: "post", ownerUid: "alice",
        created: Date.now(), visibility
      });
      await setDoc(doc(db, `comments/${id}_comment`), {
        videoId: id, authorUid: "alice", name: "Alice",
        text: "Private discussion", created: Date.now()
      });
    });
  }

  it("denies outsiders from reading comments on follower-only posts", async () => {
    await seedPostAndComment("followers_post", "followers");
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(getDoc(doc(bobDb, "comments/followers_post_comment")));
  });

  it("denies outsiders from reading comments on private-account posts", async () => {
    await seedPostAndComment("private_creator_post", "public", true);
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(getDoc(doc(bobDb, "comments/private_creator_post_comment")));
  });

  it("allows the post owner and an accepted follower to read comments", async () => {
    await seedPostAndComment("private_creator_followed", "public", true);
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "follows/bob_alice"), {
        follower: "bob", following: "alice", created: Date.now()
      });
    });
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertSucceeds(getDoc(doc(aliceDb, "comments/private_creator_followed_comment")));
    await assertSucceeds(getDoc(doc(bobDb, "comments/private_creator_followed_comment")));
  });
});


describe("Klyro post engagement counter validation", () => {
  async function seedCounterPost() {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "videos/counter_post"), {
        title: "Counter test", url: "", type: "post",
        ownerUid: "alice", created: Date.now(), likes: 2, views: 5,
        visibility: "public"
      });
    });
  }

  it("allows a signed-in viewer to increment a valid like counter", async () => {
    await seedCounterPost();
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertSucceeds(updateDoc(doc(bobDb, "videos/counter_post"), { likes: increment(1) }));
  });

  it("rejects negative engagement counters", async () => {
    await seedCounterPost();
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(updateDoc(doc(bobDb, "videos/counter_post"), { likes: -1 }));
    await assertFails(updateDoc(doc(bobDb, "videos/counter_post"), { views: -1 }));
  });

  it("rejects non-numeric and excessive engagement counters", async () => {
    await seedCounterPost();
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(updateDoc(doc(bobDb, "videos/counter_post"), { likes: "many" }));
    await assertFails(updateDoc(doc(bobDb, "videos/counter_post"), { views: 1000000000001 }));
  });
});


describe("Klyro public profile field validation", () => {
  async function seedPublicProfile() {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "public_profiles/alice"), {
        uid: "alice", name: "Alice", username: "alice",
        pic: "", bio: "Creator", isPrivate: false, updatedAt: 100
      });
    });
  }

  it("allows bounded profile edits and private-account toggles", async () => {
    await seedPublicProfile();
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(updateDoc(doc(db, "public_profiles/alice"), {
      bio: "Updated bio", isPrivate: true, updatedAt: 200
    }));
  });

  it("prevents clients from changing usernames outside the trusted claim callable", async () => {
    await seedPublicProfile();
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(updateDoc(doc(db, "public_profiles/alice"), {
      username: "someone_else"
    }));
  });

  it("rejects oversized profile text and invalid privacy flags", async () => {
    await seedPublicProfile();
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(updateDoc(doc(db, "public_profiles/alice"), {
      bio: "x".repeat(501)
    }));
    await assertFails(updateDoc(doc(db, "public_profiles/alice"), {
      isPrivate: "yes"
    }));
  });

  it("rejects malformed public contact and activity fields", async () => {
    await seedPublicProfile();
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(updateDoc(doc(db, "public_profiles/alice"), {
      publicEmail: 123
    }));
    await assertFails(updateDoc(doc(db, "public_profiles/alice"), {
      lastActive: -1
    }));
  });
});


describe("Klyro private profile field validation", () => {
  async function seedPrivateProfile() {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "private_profiles/alice"), {
        uid: "alice", contactEmail: "alice@example.com",
        contactPhone: "", dob: "1990-01-01", updatedAt: 100
      });
    });
  }

  it("allows the owner to update bounded private contact details", async () => {
    await seedPrivateProfile();
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(updateDoc(doc(db, "private_profiles/alice"), {
      contactEmail: "new@example.com", contactPhone: "+1 555 0100", updatedAt: 200
    }));
  });

  it("rejects oversized and non-string private contact fields", async () => {
    await seedPrivateProfile();
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(updateDoc(doc(db, "private_profiles/alice"), {
      contactEmail: "e".repeat(255) + "@example.com"
    }));
    await assertFails(updateDoc(doc(db, "private_profiles/alice"), {
      contactPhone: 123456
    }));
    await assertFails(updateDoc(doc(db, "private_profiles/alice"), {
      dob: "x".repeat(21)
    }));
  });

  it("rejects invalid private profile timestamps and non-owner writes", async () => {
    await seedPrivateProfile();
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(updateDoc(doc(aliceDb, "private_profiles/alice"), {
      updatedAt: -1
    }));
    await assertFails(updateDoc(doc(bobDb, "private_profiles/alice"), {
      contactEmail: "attacker@example.com"
    }));
  });
});


describe("Klyro engagement counters allow only real interaction deltas", () => {
  async function seedPost(id, likes = 2, views = 5) {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), `videos/${id}`), {
        title: "Counter delta test", url: "", type: "post",
        ownerUid: "alice", created: Date.now(), likes, views,
        visibility: "public"
      });
    });
  }

  it("allows a like increment and unlike decrement of exactly one", async () => {
    await seedPost("like_delta");
    const db = testEnv.authenticatedContext("bob").firestore();
    const ref = doc(db, "videos/like_delta");
    await assertSucceeds(updateDoc(ref, { likes: increment(1) }));
    await assertSucceeds(updateDoc(ref, { likes: increment(-1) }));
  });

  it("allows only one-step view increments", async () => {
    await seedPost("view_delta");
    const db = testEnv.authenticatedContext("bob").firestore();
    const ref = doc(db, "videos/view_delta");
    await assertSucceeds(updateDoc(ref, { views: increment(1) }));
    await assertFails(updateDoc(ref, { views: increment(-1) }));
    await assertFails(updateDoc(ref, { views: 50 }));
  });

  it("rejects arbitrary jumps in likes and likes below zero", async () => {
    await seedPost("like_jump", 2, 0);
    const db = testEnv.authenticatedContext("bob").firestore();
    const ref = doc(db, "videos/like_jump");
    await assertFails(updateDoc(ref, { likes: 500 }));
    await assertSucceeds(updateDoc(ref, { likes: increment(-1) }));
    await assertSucceeds(updateDoc(ref, { likes: increment(-1) }));
    await assertFails(updateDoc(ref, { likes: increment(-1) }));
  });
});


describe("Klyro follow request lifecycle restrictions", () => {
  async function seedPendingRequest() {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "follow_requests/alice_bob"), {
        from: "alice", to: "bob", status: "pending", created: 100
      });
    });
  }

  it("prevents either participant from editing request status directly", async () => {
    await seedPendingRequest();
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(updateDoc(doc(aliceDb, "follow_requests/alice_bob"), { status: "accepted" }));
    await assertFails(updateDoc(doc(bobDb, "follow_requests/alice_bob"), { status: "accepted" }));
  });

  it("allows only the recipient to delete a pending request", async () => {
    await seedPendingRequest();
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    await assertFails(deleteDoc(doc(aliceDb, "follow_requests/alice_bob")));
    await assertSucceeds(deleteDoc(doc(bobDb, "follow_requests/alice_bob")));
  });

  it("rejects malformed or self-directed follow requests", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(setDoc(doc(aliceDb, "follow_requests/alice_alice"), {
      from: "alice", to: "alice", status: "pending", created: 100
    }));
    await assertFails(setDoc(doc(aliceDb, "follow_requests/alice_bob"), {
      from: "alice", to: "bob", status: "accepted", created: 100
    }));
  });
});

describe("Klyro follow request privacy and document integrity", () => {
  async function seedRequest() {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "follow_requests/alice_bob"), {
        from: "alice", to: "bob", status: "pending", created: 100
      });
    });
  }

  it("allows only the sender and recipient to read a follow request", async () => {
    await seedRequest();
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    const malloryDb = testEnv.authenticatedContext("mallory").firestore();
    await assertSucceeds(getDoc(doc(aliceDb, "follow_requests/alice_bob")));
    await assertSucceeds(getDoc(doc(bobDb, "follow_requests/alice_bob")));
    await assertFails(getDoc(doc(malloryDb, "follow_requests/alice_bob")));
  });

  it("requires deterministic IDs and rejects unexpected request fields", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    const valid = { from: "alice", to: "bob", status: "pending", created: 100 };
    await assertFails(setDoc(doc(db, "follow_requests/not_the_pair"), valid));
    await assertFails(setDoc(doc(db, "follow_requests/alice_bob"), {
      ...valid, privateNote: "unexpected"
    }));
    await assertFails(setDoc(doc(db, "follow_requests/alice_bob"), {
      ...valid, created: -1
    }));
    await assertFails(setDoc(doc(db, "follow_requests/alice_"), {
      ...valid, to: ""
    }));
    const oversizedTarget = "b".repeat(129);
    await assertFails(setDoc(doc(db, "follow_requests/alice_" + oversizedTarget), {
      ...valid, to: oversizedTarget
    }));
  });
});

describe("Klyro chat typing presence privacy", () => {
  it("allows only the sender and intended chat partner to read typing presence", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "chat_presence/alice/peers/bob"), {
        senderUid: "alice", recipientUid: "bob", typing: true, typingAt: Date.now()
      });
    });
    const alice = testEnv.authenticatedContext("alice").firestore();
    const bob = testEnv.authenticatedContext("bob").firestore();
    const mallory = testEnv.authenticatedContext("mallory").firestore();
    await assertSucceeds(getDoc(doc(alice, "chat_presence/alice/peers/bob")));
    await assertSucceeds(getDoc(doc(bob, "chat_presence/alice/peers/bob")));
    await assertFails(getDoc(doc(mallory, "chat_presence/alice/peers/bob")));
  });

  it("allows only the sender to create or update their typing state", async () => {
    const alice = testEnv.authenticatedContext("alice").firestore();
    const bob = testEnv.authenticatedContext("bob").firestore();
    await assertSucceeds(setDoc(doc(alice, "chat_presence/alice/peers/bob"), {
      senderUid: "alice", recipientUid: "bob", typing: true, typingAt: Date.now()
    }));
    await assertFails(setDoc(doc(bob, "chat_presence/alice/peers/bob"), {
      senderUid: "alice", recipientUid: "bob", typing: false, typingAt: 0
    }));
  });
});

describe("Klyro private-profile follow edge authorization", () => {
  async function seedProfilesAndRequest() {
    await testEnv.withSecurityRulesDisabled(async context => {
      const db = context.firestore();
      await setDoc(doc(db, "public_profiles/private_owner"), {
        uid: "private_owner", name: "Private", username: "private",
        isPrivate: true
      });
      await setDoc(doc(db, "public_profiles/public_owner"), {
        uid: "public_owner", name: "Public", username: "public",
        isPrivate: false
      });
      await setDoc(doc(db, "follow_requests/follower_private_owner"), {
        from: "follower", to: "private_owner", status: "pending", created: 100
      });
    });
  }

  it("allows direct follows of public profiles but blocks bypassing private requests", async () => {
    await seedProfilesAndRequest();
    const db = testEnv.authenticatedContext("follower").firestore();
    await assertSucceeds(setDoc(doc(db, "follows/follower_public_owner"), {
      follower: "follower", following: "public_owner", created: 200
    }));
    await assertFails(setDoc(doc(db, "follows/follower_private_owner"), {
      follower: "follower", following: "private_owner", created: 200
    }));
  });

  it("blocks direct follow edges for legacy private users without a public profile document", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "users/legacy_private"), {
        uid: "legacy_private", isPrivate: true
      });
    });
    const db = testEnv.authenticatedContext("follower").firestore();
    await assertFails(setDoc(doc(db, "follows/follower_legacy_private"), {
      follower: "follower", following: "legacy_private", created: 200
    }));
  });

  it("allows a private owner to create the edge for an actual pending request", async () => {
    await seedProfilesAndRequest();
    const db = testEnv.authenticatedContext("private_owner").firestore();
    await assertSucceeds(setDoc(doc(db, "follows/follower_private_owner"), {
      follower: "follower", following: "private_owner", created: 200
    }));
  });
});


describe("Klyro immutable poll vote records", () => {
  async function seedPoll() {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "videos/poll-post"), {
        ownerUid: "creator", visibility: "public",
        poll: { options: ["Tea", "Coffee"], votes: [] }
      });
    });
  }

  it("allows one authenticated user to create a vote for a valid option", async () => {
    await seedPoll();
    const db = testEnv.authenticatedContext("voter").firestore();
    await assertSucceeds(setDoc(doc(db, "videos/poll-post/poll_votes/voter"), {
      uid: "voter", optionIndex: 1, created: 123
    }));
  });

  it("rejects duplicate votes because vote documents cannot be overwritten", async () => {
    await seedPoll();
    const db = testEnv.authenticatedContext("voter").firestore();
    const vote = doc(db, "videos/poll-post/poll_votes/voter");
    await assertSucceeds(setDoc(vote, { uid: "voter", optionIndex: 0, created: 123 }));
    await assertFails(setDoc(vote, { uid: "voter", optionIndex: 1, created: 124 }));
  });

  it("rejects out-of-range options and votes written for another UID", async () => {
    await seedPoll();
    const db = testEnv.authenticatedContext("voter").firestore();
    await assertFails(setDoc(doc(db, "videos/poll-post/poll_votes/voter"), {
      uid: "voter", optionIndex: 2, created: 123
    }));
    await assertFails(setDoc(doc(db, "videos/poll-post/poll_votes/other"), {
      uid: "voter", optionIndex: 0, created: 123
    }));
  });

  it("denies votes on follower-only posts to non-followers", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "videos/private-poll"), {
        ownerUid: "creator", visibility: "followers",
        poll: { options: ["A", "B"], votes: [] }
      });
    });
    const db = testEnv.authenticatedContext("outsider").firestore();
    await assertFails(setDoc(doc(db, "videos/private-poll/poll_votes/outsider"), {
      uid: "outsider", optionIndex: 0, created: 123
    }));
  });

  it("denies vote updates and deletes", async () => {
    await seedPoll();
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "videos/poll-post/poll_votes/voter"), {
        uid: "voter", optionIndex: 0, created: 123
      });
    });
    const db = testEnv.authenticatedContext("voter").firestore();
    const vote = doc(db, "videos/poll-post/poll_votes/voter");
    await assertFails(updateDoc(vote, { optionIndex: 1 }));
    await assertFails(deleteDoc(vote));
  });
});


describe("Klyro notification read receipts are one-way", () => {
  async function seedNotification() {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "notifications/n1"), {
        to: "bob", from: "Alice", fromUid: "alice",
        type: "like", read: false, created: 100
      });
    });
  }

  it("allows the recipient to mark a notification read exactly once", async () => {
    await seedNotification();
    const bobDb = testEnv.authenticatedContext("bob").firestore();
    const notification = doc(bobDb, "notifications/n1");
    await assertSucceeds(updateDoc(notification, { read: true }));
    await assertFails(updateDoc(notification, { read: false }));
    await assertFails(updateDoc(notification, { read: true }));
  });

  it("does not allow the sender or an unrelated user to change read status", async () => {
    await seedNotification();
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    const malloryDb = testEnv.authenticatedContext("mallory").firestore();
    await assertFails(updateDoc(doc(aliceDb, "notifications/n1"), { read: true }));
    await assertFails(updateDoc(doc(malloryDb, "notifications/n1"), { read: true }));
  });
});


describe("Klyro report moderation access controls", () => {
  async function seedReport() {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "reports/report_1"), {
        targetType: "post", targetId: "post_1", reporterUid: "alice",
        reporterName: "Alice", reason: "Spam", status: "open",
        createdAt: 100
      });
    });
  }

  it("keeps report evidence inaccessible to every client role", async () => {
    await seedReport();
    const ordinaryDb = testEnv.authenticatedContext("alice").firestore();
    const adminDb = testEnv.authenticatedContext("admin", { admin: true }).firestore();
    const moderatorDb = testEnv.authenticatedContext("moderator", { klyroRole: "moderator" }).firestore();
    const ownerDb = testEnv.authenticatedContext("owner", { klyroRole: "owner" }).firestore();
    for (const db of [ordinaryDb, adminDb, moderatorDb, ownerDb]) {
      await assertFails(getDoc(doc(db, "reports/report_1")));
      await assertFails(updateDoc(doc(db, "reports/report_1"), {
        status: "resolved", reviewedAt: 200, reviewedBy: "admin"
      }));
    }
  });

  it("requires all report decisions to pass through audited server callables", async () => {
    await seedReport();
    const adminDb = testEnv.authenticatedContext("admin", { admin: true }).firestore();
    const moderatorDb = testEnv.authenticatedContext("moderator", { klyroRole: "moderator" }).firestore();
    const report = "reports/report_1";
    for (const db of [adminDb, moderatorDb]) {
      await assertFails(updateDoc(doc(db, report), {
        status: "reviewed", reviewedAt: 200, reviewedBy: db === adminDb ? "admin" : "moderator"
      }));
      await assertFails(updateDoc(doc(db, report), {
        reason: "Changed evidence"
      }));
    }
    await assertFails(updateDoc(doc(adminDb, report), {
      status: "deleted", reviewedAt: 200, reviewedBy: "admin"
    }));
    await assertFails(updateDoc(doc(adminDb, report), {
      status: "resolved", reviewedAt: 99, reviewedBy: "admin"
    }));
    await assertFails(updateDoc(doc(adminDb, report), {
      status: "resolved", reviewedAt: 200, reviewedBy: "someone_else"
    }));
  });

  it("accepts a well-formed report only from its authenticated reporter", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(setDoc(doc(aliceDb, "reports/new_report"), {
      targetType: "comment", targetId: "comment_9", reporterUid: "alice",
      reporterName: "Alice", reason: "Harassment", status: "open", createdAt: 123
    }));
    await assertFails(setDoc(doc(aliceDb, "reports/forged_report"), {
      targetType: "post", targetId: "post_9", reporterUid: "bob",
      reporterName: "Alice", reason: "Spam", status: "open", createdAt: 123
    }));
  });

  it("rejects invalid report categories, empty reasons, and client-selected review state", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    const base = {
      targetType: "post", targetId: "post_9", reporterUid: "alice",
      reporterName: "Alice", reason: "Spam", status: "open", createdAt: 123
    };
    await assertFails(setDoc(doc(db, "reports/bad_type"), {
      ...base, targetType: "payment"
    }));
    await assertFails(setDoc(doc(db, "reports/empty_reason"), {
      ...base, reason: ""
    }));
    await assertFails(setDoc(doc(db, "reports/forged_state"), {
      ...base, status: "resolved"
    }));
  });
});

describe("Klyro close-friends membership validation", () => {
  it("allows an owner to add a bounded member record", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(setDoc(doc(db, "close_friends/alice/members/bob"), {
      uid: "bob", created: 100
    }));
  });

  it("rejects mismatched, empty, oversized member IDs and negative timestamps", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(setDoc(doc(db, "close_friends/alice/members/bob"), {
      uid: "mallory", created: 100
    }));
    const oversizedUid = "b".repeat(129);
    await assertFails(setDoc(doc(db, "close_friends/alice/members/" + oversizedUid), {
      uid: oversizedUid, created: 100
    }));
    await assertFails(setDoc(doc(db, "close_friends/alice/members/bob"), {
      uid: "bob", created: -1
    }));
  });

  it("prevents another user from managing the owner's close-friends list", async () => {
    const db = testEnv.authenticatedContext("mallory").firestore();
    await assertFails(setDoc(doc(db, "close_friends/alice/members/mallory"), {
      uid: "mallory", created: 100
    }));
  });
});


describe("Klyro DM request timestamp validation", () => {
  it("rejects negative creation timestamps and accepts zero", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(setDoc(doc(db, "dm_requests/alice_bob"), {
      from: "alice", to: "bob", status: "pending", created: -1
    }));
    await assertSucceeds(setDoc(doc(db, "dm_requests/alice_bob"), {
      from: "alice", to: "bob", status: "pending", created: 0
    }));
  });

  it("rejects a negative resolution timestamp", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "dm_requests/alice_bob"), {
        from: "alice", to: "bob", status: "pending", created: 100
      });
    });
    const db = testEnv.authenticatedContext("bob").firestore();
    await assertFails(updateDoc(doc(db, "dm_requests/alice_bob"), {
      status: "accepted", resolvedBy: "bob", resolvedAt: -1
    }));
    await assertFails(updateDoc(doc(db, "dm_requests/alice_bob"), {
      status: "accepted", resolvedBy: "bob", resolvedAt: 99
    }));
    await assertSucceeds(updateDoc(doc(db, "dm_requests/alice_bob"), {
      status: "accepted", resolvedBy: "bob", resolvedAt: 100
    }));
  });
});


describe("Klyro Story media URL validation", () => {
  it("rejects non-HTTPS Story media on create", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(setDoc(doc(db, "stories/insecure_story"), {
      url: "http://cdn.example/story.jpg", type: "image",
      owner: "Alice", ownerUid: "alice", ownerPic: "",
      created: 100, visibility: "public"
    }));
  });

  it("rejects changing an existing Story media URL to non-HTTPS", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "stories/secure_story"), {
        url: "https://cdn.example/story.jpg", type: "image",
        owner: "Alice", ownerUid: "alice", ownerPic: "",
        created: 100, visibility: "public"
      });
    });
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(updateDoc(doc(db, "stories/secure_story"), {
      url: "http://cdn.example/replaced.jpg"
    }));
  });
});


describe("Klyro video media URL validation", () => {
  it("rejects insecure or oversized video media URLs", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    const base = {
      title: "Test upload", type: "video", ownerUid: "alice",
      created: Date.now()
    };
    await assertFails(addDoc(collection(db, "videos"), {
      ...base, url: "http://cdn.example/video.mp4"
    }));
    await assertFails(addDoc(collection(db, "videos"), {
      ...base, url: "https://cdn.example/" + "x".repeat(2001)
    }));
  });

  it("rejects insecure music URLs attached to a video", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(db, "videos"), {
      title: "Test upload", type: "video", ownerUid: "alice",
      url: "https://cdn.example/video.mp4", musicUrl: "http://cdn.example/music.mp3",
      created: Date.now()
    }));
  });
});


describe("Klyro video presentation media URL validation", () => {
  it("rejects insecure thumbnail and owner avatar URLs on create", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    const base = {
      title: "Test", type: "video", ownerUid: "alice",
      url: "https://cdn.example/video.mp4", created: Date.now()
    };
    await assertFails(addDoc(collection(db, "videos"), {
      ...base, thumb: "http://cdn.example/thumb.jpg"
    }));
    await assertFails(addDoc(collection(db, "videos"), {
      ...base, ownerPic: "http://cdn.example/avatar.jpg"
    }));
  });

  it("rejects insecure media presentation URLs during owner edits", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "videos/media-edit"), {
        title: "Test", type: "video", ownerUid: "alice",
        url: "https://cdn.example/video.mp4", thumb: "",
        ownerPic: "", musicUrl: "", created: Date.now()
      });
    });
    const db = testEnv.authenticatedContext("alice").firestore();
    const post = doc(db, "videos/media-edit");
    await assertFails(updateDoc(post, { thumb: "http://cdn.example/thumb.jpg" }));
    await assertFails(updateDoc(post, { ownerPic: "http://cdn.example/avatar.jpg" }));
    await assertFails(updateDoc(post, { musicUrl: "http://cdn.example/music.mp3" }));
    await assertSucceeds(updateDoc(post, { thumb: "https://cdn.example/thumb.jpg" }));
  });
});


describe("Klyro server-authoritative creator monetization", () => {
  it("prevents clients from forging subscription entitlements", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(setDoc(doc(db, "creator_subscriptions/sub_1"), {
      subscriberUid: "alice", creatorUid: "bob", status: "active",
      createdAt: Date.now(), expiresAt: Date.now() + 86400000
    }));
    await assertFails(getDoc(doc(db, "creator_subscriptions/sub_1")));
  });

  it("prevents clients from issuing gifts or changing creator balances", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(setDoc(doc(db, "creator_gifts/gift_1"), {
      senderUid: "alice", creatorUid: "bob", amount: 100, status: "completed"
    }));
    await assertFails(setDoc(doc(db, "creator_balances/bob"), {
      available: 10000, pending: 0
    }));
    await assertFails(getDoc(doc(db, "creator_balances/bob")));
  });
});


describe("Klyro server-authoritative reward accounting", () => {
  it("denies client reads and writes to reward ledger, claims, and payouts", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    const records = [
      ["coin_ledger/event_1", { uid: "alice", type: "daily_reward", amount: 10 }],
      ["reward_claims/daily_alice_2026-12-08", { uid: "alice", status: "claimed" }],
      ["payouts/payout_1", { creatorUid: "alice", amount: 500 }]
    ];

    for (const [path, payload] of records) {
      const record = doc(db, path);
      await assertFails(getDoc(record));
      await assertFails(setDoc(record, payload));
      await assertFails(updateDoc(record, { status: "approved" }));
      await assertFails(deleteDoc(record));
    }

    // Unauthenticated clients must be denied the same operations.
    const anonymousDb = testEnv.unauthenticatedContext().firestore();
    for (const [path, payload] of records) {
      const record = doc(anonymousDb, path);
      await assertFails(getDoc(record));
      await assertFails(setDoc(record, payload));
      await assertFails(updateDoc(record, { status: "approved" }));
      await assertFails(deleteDoc(record));
    }
  });
});

describe("Klyro private-account audience hardening", () => {
  it("does not expose a public-labelled video from a private account to non-followers", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      const db = context.firestore();
      await setDoc(doc(db, "public_profiles/alice"), {
        uid: "alice", name: "Alice", isPrivate: true
      });
      await setDoc(doc(db, "videos/privateOwnerPublicLabel"), {
        ownerUid: "alice", visibility: "public", title: "Private creator post",
        url: "https://example.invalid/post.mp4", type: "video", created: Date.now()
      });
    });

    const bob = testEnv.authenticatedContext("bob").firestore();
    await assertFails(getDoc(doc(bob, "videos/privateOwnerPublicLabel")));

    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "follows/bob_alice"), {
        follower: "bob", following: "alice", created: Date.now()
      });
    });
    await assertSucceeds(getDoc(doc(bob, "videos/privateOwnerPublicLabel")));
  });

  it("requires both Close Friends membership and follower approval for a private account story", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      const db = context.firestore();
      await setDoc(doc(db, "public_profiles/alice"), {
        uid: "alice", name: "Alice", isPrivate: true
      });
      await setDoc(doc(db, "stories/privateCloseFriends"), {
        ownerUid: "alice", visibility: "closeFriends", owner: "Alice",
        ownerPic: "", url: "https://example.invalid/close.jpg",
        type: "image", created: Date.now()
      });
      await setDoc(doc(db, "close_friends/alice/members/bob"), {
        uid: "bob", created: Date.now()
      });
    });

    const bob = testEnv.authenticatedContext("bob").firestore();
    await assertFails(getDoc(doc(bob, "stories/privateCloseFriends")));

    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "follows/bob_alice"), {
        follower: "bob", following: "alice", created: Date.now()
      });
    });
    await assertSucceeds(getDoc(doc(bob, "stories/privateCloseFriends")));
  });
});


describe("Klyro owner-managed public configuration", () => {
  it("allows signed-in clients to read public platform flags but never write them", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "platform_config/public"), {
        reelsEnabled: true, maintenanceMode: false
      });
      await setDoc(doc(context.firestore(), "platform_config/owner"), {
        ownerUid: "founder_uid"
      });
    });
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(getDoc(doc(db, "platform_config/public")));
    await assertFails(updateDoc(doc(db, "platform_config/public"), { reelsEnabled: false }));
    await assertFails(getDoc(doc(db, "platform_config/owner")));
    const anonymousDb = testEnv.unauthenticatedContext().firestore();
    await assertFails(getDoc(doc(anonymousDb, "platform_config/public")));
  });

  it("allows users to read published announcements but denies drafts and client writes", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      const db = context.firestore();
      await setDoc(doc(db, "announcements/live"), {
        title: "Welcome", body: "Welcome to Klyro.", audience: "all", published: true
      });
      await setDoc(doc(db, "announcements/draft"), {
        title: "Internal", body: "Not published.", audience: "all", published: false
      });
    });
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(getDoc(doc(db, "announcements/live")));
    await assertFails(getDoc(doc(db, "announcements/draft")));
    await assertFails(setDoc(doc(db, "announcements/forged"), {
      title: "Fake", body: "Client-created", audience: "all", published: true
    }));
  });
});

describe("Klyro relationship projection access", () => {
  it("allows signed-in users to read public creator relationship projections", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "public_profiles/alice"), {
        uid: "alice", name: "Alice", isPrivate: false
      });
      await setDoc(doc(context.firestore(), "public_relationships/alice/followers/bob"), {
        uid: "bob", created: 100
      });
      await setDoc(doc(context.firestore(), "public_relationships/alice/following/carol"), {
        uid: "carol", created: 101
      });
    });
    const stranger = testEnv.authenticatedContext("mallory").firestore();
    await assertSucceeds(getDoc(doc(stranger, "public_relationships/alice/followers/bob")));
    await assertSucceeds(getDoc(doc(stranger, "public_relationships/alice/following/carol")));
    const anonymous = testEnv.unauthenticatedContext().firestore();
    await assertFails(getDoc(doc(anonymous, "public_relationships/alice/followers/bob")));
  });

  it("restricts private creator relationship projections to owner and approved followers", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      const db = context.firestore();
      await setDoc(doc(db, "public_profiles/alice"), {
        uid: "alice", name: "Alice", isPrivate: true
      });
      await setDoc(doc(db, "follows/bob_alice"), {
        follower: "bob", following: "alice", created: 100
      });
      await setDoc(doc(db, "public_relationships/alice/followers/bob"), {
        uid: "bob", created: 100
      });
      await setDoc(doc(db, "public_relationships/alice/following/carol"), {
        uid: "carol", created: 101
      });
    });
    const owner = testEnv.authenticatedContext("alice").firestore();
    const approvedFollower = testEnv.authenticatedContext("bob").firestore();
    const stranger = testEnv.authenticatedContext("mallory").firestore();
    await assertSucceeds(getDoc(doc(owner, "public_relationships/alice/followers/bob")));
    await assertSucceeds(getDoc(doc(approvedFollower, "public_relationships/alice/followers/bob")));
    await assertSucceeds(getDoc(doc(approvedFollower, "public_relationships/alice/following/carol")));
    await assertFails(getDoc(doc(stranger, "public_relationships/alice/followers/bob")));
    await assertFails(getDoc(doc(stranger, "public_relationships/alice/following/carol")));
  });

  it("denies clients from forging or editing relationship projections", async () => {
    const alice = testEnv.authenticatedContext("alice").firestore();
    const ref = doc(alice, "public_relationships/alice/followers/bob");
    await assertFails(setDoc(ref, { uid: "bob", created: 100 }));
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "public_relationships/alice/followers/bob"), {
        uid: "bob", created: 100
      });
    });
    await assertFails(updateDoc(ref, { uid: "mallory" }));
    await assertFails(deleteDoc(ref));
  });
});


describe("Klyro canonical follow-edge transitional access", () => {
  it("blocks anonymous follow-graph scraping while preserving signed-in legacy queries", async () => {
    await testEnv.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), "follows/alice_bob"), {
        follower: "alice", following: "bob", created: 100
      });
    });
    const anonymous = testEnv.unauthenticatedContext().firestore();
    const signedInStranger = testEnv.authenticatedContext("mallory").firestore();
    await assertFails(getDoc(doc(anonymous, "follows/alice_bob")));
    await assertSucceeds(getDoc(doc(signedInStranger, "follows/alice_bob")));
  });
});
