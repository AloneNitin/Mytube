const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
const start = html.indexOf('window.parseKlyroSubtitleFile=async file=>{');
assert.notEqual(start, -1, 'Klyro subtitle parser must exist in the app');
const end = html.indexOf('\n};', start);
assert.notEqual(end, -1, 'Klyro subtitle parser must have a complete function body');
const parserSource = html.slice(start, end + 3);
const window = {};
vm.runInNewContext(parserSource, { window });
const parse = window.parseKlyroSubtitleFile;
const subtitleFile = (content, size = Buffer.byteLength(content)) => ({
  size,
  text: async () => content
});

test('parses SRT cues, cue numbers and comma millisecond timestamps', async () => {
  const cues = await parse(subtitleFile(
    '1\n00:00:01,250 --> 00:00:02,500\nHello <i>there</i>\n\n2\n00:00:03,000 --> 00:00:04,125\nSecond cue'
  ));
  assert.deepEqual(JSON.parse(JSON.stringify(cues)), [
    { start: 1.25, end: 2.5, text: 'Hello there' },
    { start: 3, end: 4.125, text: 'Second cue' }
  ]);
});

test('parses WebVTT headers, cue identifiers and dot timestamps', async () => {
  const cues = await parse(subtitleFile(
    'WEBVTT\n\nintro\n00:00:00.500 --> 00:00:01.750 align:start\nWelcome &amp; enjoy'
  ));
  assert.deepEqual(JSON.parse(JSON.stringify(cues)), [
    { start: 0.5, end: 1.75, text: 'Welcome & enjoy' }
  ]);
});

test('sorts valid cues and ignores malformed or reversed timing blocks', async () => {
  const cues = await parse(subtitleFile(
    '00:00:05.000 --> 00:00:06.000\nLater\n\n00:00:02.000 --> 00:00:01.000\nReversed\n\n00:00:01.000 --> 00:00:02.000\nEarlier'
  ));
  assert.deepEqual(JSON.parse(JSON.stringify(cues)), [
    { start: 1, end: 2, text: 'Earlier' },
    { start: 5, end: 6, text: 'Later' }
  ]);
});

test('returns no cues for a missing subtitle file', async () => {
  assert.equal((await parse(null)).length, 0);
});

test('rejects subtitle files larger than 2 MB before reading them', async () => {
  let read = false;
  await assert.rejects(
    parse({ size: 2 * 1024 * 1024 + 1, text: async () => { read = true; return ''; } }),
    /under 2 MB/
  );
  assert.equal(read, false);
});

test('caps parsed cues at 500', async () => {
  const input = Array.from({ length: 505 }, (_, i) =>
    `${i + 1}\n00:00:${String(i % 60).padStart(2, '0')},000 --> 00:00:${String(i % 60).padStart(2, '0')},500\nCue ${i + 1}`
  ).join('\n\n');
  const cues = await parse(subtitleFile(input));
  assert.equal(cues.length, 500);
});
