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

const projectValidatorStart = html.indexOf('window.validateKlyroEditorProjectData=project=>{');
assert.notEqual(projectValidatorStart, -1, 'Saved editor project validator must exist in the app');
const projectValidatorEnd = html.indexOf('};', projectValidatorStart);
assert.notEqual(projectValidatorEnd, -1, 'Saved editor project validator must have a complete function body');
vm.runInNewContext(html.slice(projectValidatorStart, projectValidatorEnd + 2), { window });
const validateProject = window.validateKlyroEditorProjectData;
const validClip = (start = 0, end = 3) => ({
  file: { size: 1024, slice() {} },
  start,
  end
});

test('accepts a saved project with valid clip file metadata and timing', () => {
  assert.equal(validateProject({ items: [validClip()] }), true);
});

test('accepts an empty saved timeline', () => {
  assert.equal(validateProject({ items: [] }), true);
});

test('rejects missing project data and non-array timelines', () => {
  assert.throws(() => validateProject(null), /Saved project is damaged/);
  assert.throws(() => validateProject({ items: {} }), /Saved project is damaged/);
});

test('rejects more than eight clips', () => {
  assert.throws(() => validateProject({ items: Array.from({ length: 9 }, () => validClip()) }), /Saved project is damaged/);
});

test('rejects missing or non-Blob-like clip files', () => {
  assert.throws(() => validateProject({ items: [{ start: 0, end: 2 }] }), /Saved project is damaged/);
  assert.throws(() => validateProject({ items: [{ file: { size: 10 }, start: 0, end: 2 }] }), /Saved project is damaged/);
});

test('rejects negative, non-finite and reversed clip timing', () => {
  assert.throws(() => validateProject({ items: [validClip(-1, 2)] }), /Saved project is damaged/);
  assert.throws(() => validateProject({ items: [validClip(2, 2)] }), /Saved project is damaged/);
  assert.throws(() => validateProject({ items: [validClip(3, 2)] }), /Saved project is damaged/);
  assert.throws(() => validateProject({ items: [validClip(NaN, 4)] }), /Saved project is damaged/);
});

const splitCalculatorStart = html.indexOf('window.calculateKlyroClipSplit=(items,position)=>{');
assert.notEqual(splitCalculatorStart, -1, 'Timeline split calculator must exist in the app');
const splitCalculatorEnd = html.indexOf('\n};', splitCalculatorStart);
assert.notEqual(splitCalculatorEnd, -1, 'Timeline split calculator must have a complete function body');
vm.runInNewContext(html.slice(splitCalculatorStart, splitCalculatorEnd + 3), { window });
const calculateSplit = window.calculateKlyroClipSplit;
const clip = (start, end, speed = 1) => ({ file: { name: 'clip.mp4' }, start, end, speed });

test('calculates a split at the playhead and preserves clip metadata', () => {
  const item = clip(2, 12);
  item.filter = 'warm';
  const result = calculateSplit([item], 4);
  assert.equal(result.error, undefined);
  assert.equal(result.index, 0);
  assert.equal(result.nextPosition, 4);
  assert.equal(result.left.start, 2);
  assert.equal(result.left.end, 6);
  assert.equal(result.right.start, 6);
  assert.equal(result.right.end, 12);
  assert.equal(result.right.filter, 'warm');
});

test('accounts for clip playback speed when mapping timeline time to source time', () => {
  const result = calculateSplit([clip(0, 10, 2)], 2);
  assert.equal(result.left.end, 4);
  assert.equal(result.right.start, 4);
});

test('rejects split positions outside the timeline and near clip edges', () => {
  assert.equal(calculateSplit([clip(0, 5)], 6).error, 'outside');
  assert.equal(calculateSplit([clip(0, 5)], 0.01).error, 'edge');
  assert.equal(calculateSplit([clip(0, 5)], 4.99).error, 'edge');
});

test('does not exceed the eight-clip timeline limit', () => {
  const items = Array.from({ length: 8 }, () => clip(0, 10));
  assert.equal(calculateSplit(items, 5).error, 'limit');
});

test('rejects an empty timeline', () => {
  assert.equal(calculateSplit([], 0).error, 'empty');
});
