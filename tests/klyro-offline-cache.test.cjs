const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');

const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
  assert.match(cacheCode, /function canViewerSeeOfflineVideo\(v\)[\s\S]*?allUsers\.some\(u=>String\(u\.uid\)===uid\)[\s\S]*?filter\(v=>v&&v\.id&&v\.url&&v\.ownerUid&&canViewerSeeOfflineVideo\(v\)\)[\s\S]*?return data\.items\.slice\(0,24\)\.filter\(v=>v&&typeof v==='object'&&v\.id&&v\.url&&v\.ownerUid&&canViewerSeeOfflineVideo\(v\)\)/);
  assert.match(cacheCode, /filter\(v=>v&&v\.id&&v\.url&&v\.ownerUid&&canViewerSeeOfflineVideo\(v\)\)/);
const end = html.indexOf('window.setKlyroOfflineMode=', start);
assert.notEqual(start, -1, 'offline feed save function must exist');
assert.notEqual(end, -1, 'offline feed load function must have a clear boundary');
const cacheCode = html.slice(start, end);

test('offline feed cache is never written for guest sessions', () => {
  assert.match(cacheCode, /function saveKlyroOfflineFeed\(items\)\s*\{\s*if\s*\(!currentUser\?\.uid\)\s*return;/);
});

test('offline cache records a version and the authenticated owner UID', () => {
  assert.match(cacheCode, /version\s*:\s*2/);
  assert.match(cacheCode, /ownerUid\s*:\s*String\(currentUser\.uid\)/);
});

test('offline cache rejects data belonging to another account or an unknown schema', () => {
  assert.match(cacheCode, /data\.version\s*===\s*2/);
  assert.match(cacheCode, /data\.ownerUid\s*===\s*String\(currentUser\.uid\)/);
  assert.match(cacheCode, /if\s*\(!currentUser\?\.uid\)\s*return\s*\[\]/);
});

test('expired, malformed and unreadable cache entries are removed from the current UID scope', () => {
  assert.match(cacheCode, /now-savedAt>=24\*60\*60\*1000/);
  assert.match(cacheCode, /localStorage\.removeItem\(key\)/);
  assert.match(cacheCode, /catch\(e\)\s*\{\s*try\s*\{localStorage\.removeItem\(key\)/);
});

test('cached posts are re-authorized against current visibility rules before display', () => {
  assert.match(cacheCode, /function canViewerSeeOfflineVideo\(v\)[\s\S]*?allUsers\.some\(u=>String\(u\.uid\)===uid\)/);\n  assert.match(cacheCode, /filter\(v=>v&&v\.id&&v\.url&&v\.ownerUid&&canViewerSeeOfflineVideo\(v\)\)/);
  assert.match(cacheCode, /return data\.items\.slice\(0,24\)\.filter\(v=>v&&typeof v==='object'&&v\.id&&v\.url&&v\.ownerUid&&canViewerSeeOfflineVideo\(v\)\)/);
});

test('offline fallback does not refresh the 24-hour cache timestamp', () => {
  const loadStart = html.indexOf('async function loadVideos()');
  const loadEnd = html.indexOf('function refreshPost(', loadStart);
  assert.notEqual(loadStart, -1, 'loadVideos must exist');
  assert.notEqual(loadEnd, -1, 'loadVideos boundary must exist');
  const loadCode = html.slice(loadStart, loadEnd);
  assert.match(loadCode, /let feedFetchSucceeded=false/);
  assert.match(loadCode, /feedFetchSucceeded=true/);
  assert.match(loadCode, /if\s*\(feedFetchSucceeded\)\s*saveKlyroOfflineFeed\(_fbVids\)/);
  assert.doesNotMatch(loadCode, /if\s*\(_fbVids\.length\)\s*saveKlyroOfflineFeed/);
});

test('offline cache rejects timestamps more than five minutes in the future', () => {
  assert.match(cacheCode, /savedAt<=now\+5\*60\*1000/);
  assert.match(cacheCode, /const now=Date\.now\(\)/);
});


test('offline cache reads are capped at 24 valid feed entries', () => {
  assert.match(cacheCode, /data\.items\.slice\(0,24\)\.filter\(v=>v&&typeof v==='object'&&v\.id&&v\.url/);
});
