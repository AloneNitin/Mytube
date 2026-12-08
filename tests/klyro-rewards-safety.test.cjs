const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');

const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');

test('client coin helper cannot grant or flush balances', () => {
  assert.match(html, /function awardCoins\(_amount\)\s*\{[\s\S]*?return false;\s*\}/);
  assert.match(html, /async function flushCoinsToServer\(\)\s*\{\s*return false;\s*\}/);
  assert.doesNotMatch(html, /updateDoc\(doc\(db,\s*["']users["'][^;]*coins\s*:\s*increment\(/);
});

test('daily rewards do not claim a reward or mark it as claimed locally', () => {
  assert.match(html, /Daily rewards will return after secure server verification/);
  assert.match(html, /toast\(["']Daily rewards are temporarily unavailable\.["']\)/);
  assert.doesNotMatch(html, /mytube_last_reward_/);
  assert.match(html, /disabled aria-disabled="true" onclick="claimDailyReward\(\)"/);
});

test('uploads do not promise coins that were not credited', () => {
  assert.doesNotMatch(html, /Upload ho gaya! 🎉 \+10 Coins/);
  assert.match(html, /toast\(["']Upload ho gaya! 🎉["']\)/);
});

test('referral flow cannot directly credit either user', () => {
  assert.doesNotMatch(html, /coins\s*:\s*increment\(100\)/);
  assert.match(html, /Referral code recorded for future server-side reward processing/);
});

test('coin purchases and video boosts stay disabled pending trusted verification', () => {
  assert.match(html, /disabled aria-disabled="true" onclick="buyCoins\(10000, 100\)"/);
  assert.match(html, /disabled aria-disabled="true" onclick="buyCoins\(5000, 50\)"/);
  assert.match(html, /disabled aria-disabled="true" onclick="boostVideo\(20000, 30\)"/);
  assert.match(html, /disabled aria-disabled="true" onclick="boostVideo\(5000, 7\)"/);
  assert.match(html, /Coin purchases are not available until secure payment verification is enabled/);
  assert.match(html, /Video boosts are temporarily unavailable until server-side coin validation is enabled/);
});
