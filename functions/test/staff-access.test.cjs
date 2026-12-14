const test = require("node:test");
const assert = require("node:assert/strict");
const {
  canHandleReports,
  canModerateAccounts,
  canUseSupportTools
} = require("../lib/staffAccess.js");

test("report queue is owner/moderator only", () => {
  assert.equal(canHandleReports("owner"), true);
  assert.equal(canHandleReports("moderator"), true);
  for (const role of ["admin", "support", "user", undefined, null, "OWNER"]) {
    assert.equal(canHandleReports(role), false, String(role));
  }
});

test("account moderation is owner/admin only", () => {
  assert.equal(canModerateAccounts("owner"), true);
  assert.equal(canModerateAccounts("admin"), true);
  for (const role of ["moderator", "support", "user", undefined, null]) {
    assert.equal(canModerateAccounts(role), false, String(role));
  }
});

test("support tools are owner/support only", () => {
  assert.equal(canUseSupportTools("owner"), true);
  assert.equal(canUseSupportTools("support"), true);
  for (const role of ["admin", "moderator", "user", undefined, null]) {
    assert.equal(canUseSupportTools(role), false, String(role));
  }
});
