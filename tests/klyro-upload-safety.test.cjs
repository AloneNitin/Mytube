const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');

const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
const start = html.indexOf('window.uploadToCloudinary=');
const end = html.indexOf('\nwindow.setUploadProgress=', start);
assert.ok(start >= 0 && end > start, 'central Cloudinary upload helper must exist');
const helper = html.slice(start, end);

test('Cloudinary uploads reject empty, unsupported and oversized media before sending', () => {
  assert.match(helper, /file\.size<=0/);
  assert.match(helper, /allowedResources=\['image','video','auto'\]/);
  assert.match(helper, /const imageTypes=new Set\(\['image\/jpeg','image\/png','image\/webp','image\/gif','image\/avif','image\/heic','image\/heif'\]\)/);
  assert.match(helper, /const videoTypes=new Set\(\['video\/mp4','video\/webm','video\/quicktime','video\/3gpp','video\/x-matroska'\]\)/);
  assert.match(helper, /const audioTypes=new Set\(\['audio\/mpeg','audio\/mp4','audio\/aac','audio\/wav','audio\/x-wav','audio\/ogg','audio\/webm'\]\)/);
  assert.doesNotMatch(helper, /image\/svg\+xml/);
  assert.match(helper, /const maxBytes=isImage\?20\*1024\*1024:isAudio\?30\*1024\*1024:150\*1024\*1024/);
  assert.match(helper, /if\(file\.size>maxBytes\)return reject/);
  assert.ok(helper.indexOf('if(file.size>maxBytes)') < helper.indexOf('const fd=new FormData()'), 'size check must run before request construction');
});

test('upload URL validation accepts only HTTPS Cloudinary delivery URLs', () => {
  assert.match(helper, /url\.protocol!=='https:'/);
  assert.match(helper, /url\.hostname!=='res\.cloudinary\.com'/);
  assert.match(helper, /const estimatedTransferMs=Math\.ceil\(file\.size\/\(256\*1024\)\*1000\)/);
  assert.match(helper, /xhr\.timeout=Math\.min\(15\*60\*1000,Math\.max\(2\*60\*1000,estimatedTransferMs\+2\*60\*1000\)\)/);
  assert.match(helper, /xhr\.withCredentials=false/);
  assert.match(helper, /xhr\.ontimeout=/);
  assert.match(helper, /url\.username\|\|url\.password\|\|url\.port\|\|url\.search\|\|url\.hash/);
});

test('Story publish retries reuse the Cloudinary URL only for the matching selected file', () => {
  const storyStart = html.indexOf('window.uploadStory=async()=>{');
  const storyEnd = html.indexOf('\n};', storyStart);
  assert.ok(storyStart >= 0 && storyEnd > storyStart, 'Story upload flow must exist');
  const story = html.slice(storyStart, storyEnd);
  assert.match(story, /pending\.fingerprint!==fingerprint/);
  assert.match(story, /const cachedStoryUrl=String\(pending\.mediaUrl\|\|''\)/);
  assert.match(story, /cachedUrl\.protocol==='https:'&&cachedUrl\.hostname==='res\.cloudinary\.com'/);
  assert.match(story, /pending=\{\.\.\.pending,fingerprint,mediaUrl:d\.secure_url\}/);
  assert.match(story, /localStorage\.getItem\(pendingKey\)!==serialized/);
  assert.ok(story.lastIndexOf('localStorage.removeItem(pendingKey)') > story.indexOf('await setDoc(storyRef'), 'retry cache must clear only after Firestore publish succeeds');
});

test('Post retries reuse only Cloudinary URLs tied to the exact selected media set', () => {
  const postStart = html.indexOf('window.uploadVideo=async()=>{');
  const postEnd = html.indexOf('\n};', postStart);
  assert.ok(postStart >= 0 && postEnd > postStart, 'Post upload flow must exist');
  const post = html.slice(postStart, postEnd);
  assert.match(post, /postFingerprint=\[postFileFingerprint\(file\),postFileFingerprint\(musicFile\),postFileFingerprint\(coverFile\)\]/);
  assert.match(post, /pendingPost\.fingerprint!==postFingerprint/);
  assert.match(post, /url\.protocol==='https:'&&url\.hostname==='res\.cloudinary\.com'/);
  assert.match(post, /pendingPost\.mediaUrl=d\.secure_url/);
  assert.match(post, /pendingPost\.musicUrl=musicUrl/);
  assert.match(post, /pendingPost\.coverUrl=coverUrl/);
  assert.match(post, /localStorage\.getItem\(pendingPostKey\)!==serialized/);
  assert.ok(post.lastIndexOf('localStorage.removeItem(pendingPostKey)') > post.indexOf('await setDoc(doc(db,"videos",postId)'), 'retry record must clear only after Firestore publish succeeds');
  assert.ok(post.indexOf('pendingPost.mediaUrl=d.secure_url') < post.indexOf("if(musicFile)"), 'primary media URL must persist before optional audio upload');
  assert.ok(post.indexOf('pendingPost.musicUrl=musicUrl') < post.indexOf('if(coverFile)'), 'audio URL must persist before optional cover upload');
  assert.ok(post.indexOf('pendingPost.coverUrl=coverUrl') < post.indexOf('await setDoc(doc(db,"videos",postId)'), 'cover URL must persist before Firestore publish');
  assert.ok(post.indexOf('const cachedPrimary=cachedPostUrl(pendingPost.mediaUrl)') < post.indexOf('await uploadToCloudinary(file,uploadResource'), 'primary cached URL must be checked before upload');
});
