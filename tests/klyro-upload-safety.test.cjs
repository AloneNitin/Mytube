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
  assert.match(helper, /const maxBytes=isImage\?20\*1024\*1024:isAudio\?30\*1024\*1024:150\*1024\*1024/);
  assert.match(helper, /if\(file\.size>maxBytes\)return reject/);
  assert.ok(helper.indexOf('if(file.size>maxBytes)') < helper.indexOf('const fd=new FormData()'), 'size check must run before request construction');
});

test('upload URL validation accepts only HTTPS Cloudinary delivery URLs', () => {
  assert.match(helper, /url\.protocol!=='https:'/);
  assert.match(helper, /url\.hostname!=='res\.cloudinary\.com'/);
});
