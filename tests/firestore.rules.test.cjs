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
  getDoc,
  addDoc,
  collection
} = require("firebase/firestore");

let testEnv;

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
        created: Date.now(), visibility: "closeFriends", closeFriendsUids: ["bob"]
      });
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

  it("allows a sender to create a one-to-one message", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(
      addDoc(collection(db, "messages"), {
        from: "alice",
        to: "bob",
        type: "text",
        text: "Hello",
        created: Date.now(),
        read: false,
        reaction: null,
        replyTo: null
      })
    );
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
      updateDoc(doc(bobDb, "messages/testMessage"), { read: true })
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
      await setDoc(doc(context.firestore(), "close_friends/alice/members/bob"), {
        uid: "bob", created: Date.now()
      });
      await setDoc(doc(context.firestore(), "stories/cfStory"), {
        ownerUid: "alice", visibility: "closeFriends",
        owner: "Alice", ownerPic: "", url: "https://example.invalid/cf.jpg",
        type: "image", created: Date.now()
      });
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

  it("denies owners from writing presence into their public profile", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "public_profiles/alice"), {
        uid: "alice", name: "Alice", username: "alice", isPrivate: false
      });
    });
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(updateDoc(doc(aliceDb, "public_profiles/alice"), {
      lastActive: Date.now(), typingTo: "bob", typingAt: Date.now()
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

  it("allows the app's new Story creation payload without embedded Close Friends UIDs", async () => {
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

  it("documents that an unrelated signed-in client can currently alter video likes and views", async () => {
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
    await assertSucceeds(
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

  it("denies voice messages without a duration", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      from: "alice", to: "bob", type: "voice",
      text: "https://example.invalid/voice.webm",
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
  });

  it("denies duration metadata on non-voice messages", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      from: "alice", to: "bob", type: "text", text: "hello", duration: 12,
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
  });

  it("denies video shares without a share payload", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      from: "alice", to: "bob", type: "video_share", text: "A video",
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
  });

  it("denies a message sent to the sender themself", async () => {
    const aliceDb = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(aliceDb, "messages"), {
      from: "alice", to: "alice", type: "text", text: "self",
      created: Date.now(), read: false, reaction: null, replyTo: null
    }));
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

  it("rejects a poll with fewer than two options", async () => {
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(db, "videos"), {
      title: "Bad poll", url: "", mediaKind: "text", type: "post",
      owner: "Alice", ownerUid: "alice", ownerPic: "",
      created: Date.now(), poll: { options: ["Only one"], votes: [] }
    }));
  });

  it("allows a creator to publish a reply comment on an existing readable post", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "videos/post1"), {
        ownerUid: "alice", visibility: "public"
      });
    });
    const db = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(addDoc(collection(db, "comments"), {
      videoId: "post1", authorUid: "alice", name: "Alice",
      text: "A reply", created: Date.now(), parentId: "comment1"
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

  it("denies public profile creation with live presence fields", async () => {
    const alice = testEnv.authenticatedContext("alice").firestore();
    await assertFails(setDoc(doc(alice, "public_profiles/alice"), {
      uid: "alice", name: "Alice", username: "alice",
      isPrivate: false, lastActive: Date.now(), updatedAt: Date.now()
    }));
  });

  it("denies public profile updates that expose typing or presence", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "public_profiles/alice"), {
        uid: "alice", name: "Alice", username: "alice", isPrivate: false
      });
    });
    const alice = testEnv.authenticatedContext("alice").firestore();
    await assertFails(updateDoc(doc(alice, "public_profiles/alice"), {
      typingTo: "bob", typingAt: Date.now()
    }));
  });

  it("denies reading a comment when its parent post is private to the owner", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      const db = context.firestore();
      await setDoc(doc(db, "videos/private-post"), {
        ownerUid: "alice", visibility: "followers"
      });
      await setDoc(doc(db, "comments/private-comment"), {
        videoId: "private-post", authorUid: "alice",
        name: "Alice", text: "Private comment", created: Date.now()
      });
    });
    const bob = testEnv.authenticatedContext("bob").firestore();
    await assertFails(getDoc(doc(bob, "comments/private-comment")));
  });

  it("allows reading a comment when its parent post is public", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      const db = context.firestore();
      await setDoc(doc(db, "videos/public-post"), {
        ownerUid: "alice", visibility: "public"
      });
      await setDoc(doc(db, "comments/public-comment"), {
        videoId: "public-post", authorUid: "alice",
        name: "Alice", text: "Public comment", created: Date.now()
      });
    });
    const bob = testEnv.authenticatedContext("bob").firestore();
    await assertSucceeds(getDoc(doc(bob, "comments/public-comment")));
  });

  it("denies creating a comment on a post the user cannot read", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "videos/private-post"), {
        ownerUid: "alice", visibility: "followers"
      });
    });
    const bob = testEnv.authenticatedContext("bob").firestore();
    await assertFails(setDoc(doc(bob, "comments/forbidden-comment"), {
      videoId: "private-post", authorUid: "bob",
      name: "Bob", text: "Should not be allowed", created: Date.now()
    }));
  });

  it("denies creating a comment when the parent post does not exist", async () => {
    const bob = testEnv.authenticatedContext("bob").firestore();
    await assertFails(setDoc(doc(bob, "comments/orphan-comment"), {
      videoId: "missing-post", authorUid: "bob",
      name: "Bob", text: "Orphan", created: Date.now()
    }));
  });


  it("allows a Close Friends owner to create a membership edge", async () => {
    const alice = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(setDoc(doc(alice, "close_friends/alice/members/bob"), {
      uid: "bob", created: Date.now()
    }));
  });

  it("prevents a member from adding themselves to another owner's Close Friends list", async () => {
    const bob = testEnv.authenticatedContext("bob").firestore();
    await assertFails(setDoc(doc(bob, "close_friends/alice/members/bob"), {
      uid: "bob", created: Date.now()
    }));
  });

  it("allows a member to read only their own Close Friends membership edge", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "close_friends/alice/members/bob"), {
        uid: "bob", created: Date.now()
      });
    });
    const bob = testEnv.authenticatedContext("bob").firestore();
    await assertSucceeds(getDoc(doc(bob, "close_friends/alice/members/bob")));
    await assertFails(getDoc(doc(bob, "close_friends/alice/members/carol")));
  });

  it("denies Close Friends Story documents that embed member UID lists", async () => {
    const alice = testEnv.authenticatedContext("alice").firestore();
    await assertFails(addDoc(collection(alice, "stories"), {
      url: "https://cdn.example/story.jpg", type: "image",
      owner: "Alice", ownerUid: "alice", ownerPic: "",
      created: Date.now(), visibility: "closeFriends", closeFriendsUids: ["bob"]
    }));
  });

  it("allows a Close Friends member to read a Story without an embedded UID list", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      const db = context.firestore();
      await setDoc(doc(db, "close_friends/alice/members/bob"), {uid:"bob",created:Date.now()});
      await setDoc(doc(db, "stories/close_story_no_uid_list"), {
        url:"https://cdn.example/story.jpg",type:"image",owner:"Alice",
        ownerUid:"alice",ownerPic:"",created:Date.now(),visibility:"closeFriends"
      });
    });
    const bob = testEnv.authenticatedContext("bob").firestore();
    await assertSucceeds(getDoc(doc(bob, "stories/close_story_no_uid_list")));
  });

  it("denies a non-member from reading a Close Friends Story", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      const db = context.firestore();
      await setDoc(doc(db, "stories/close_story_private"), {
        url:"https://cdn.example/story.jpg",type:"image",owner:"Alice",
        ownerUid:"alice",ownerPic:"",created:Date.now(),visibility:"closeFriends"
      });
    });
    const eve = testEnv.authenticatedContext("eve").firestore();
    await assertFails(getDoc(doc(eve, "stories/close_story_private")));
  });


  it("denies members from reading legacy Stories that still expose UID snapshots", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      const db = context.firestore();
      await setDoc(doc(db, "close_friends/alice/members/bob"), {uid:"bob",created:Date.now()});
      await setDoc(doc(db, "stories/legacy_close_story"), {
        url:"https://cdn.example/story.jpg",type:"image",owner:"Alice",
        ownerUid:"alice",ownerPic:"",created:Date.now(),visibility:"closeFriends",
        closeFriendsUids:["bob","carol"]
      });
    });
    const bob = testEnv.authenticatedContext("bob").firestore();
    await assertFails(getDoc(doc(bob, "stories/legacy_close_story")));
  });

  it("allows a Story owner to remove a legacy embedded Close Friends UID snapshot", async () => {
    await testEnv.withSecurityRulesDisabled(async (context) => {
      await setDoc(doc(context.firestore(), "stories/legacy_owner_story"), {
        url:"https://cdn.example/story.jpg",type:"image",owner:"Alice",
        ownerUid:"alice",ownerPic:"",created:Date.now(),visibility:"closeFriends",
        closeFriendsUids:["bob"]
      });
    });
    const alice = testEnv.authenticatedContext("alice").firestore();
    await assertSucceeds(updateDoc(doc(alice, "stories/legacy_owner_story"), {
      closeFriendsUids: (await import("firebase/firestore")).deleteField()
    }));
  });

});
