'use strict';

const assert = require('node:assert/strict');
const test = require('node:test');
const Module = require('node:module');
const languages = require('../languages.json');
const { PATTERNS } = require('../linePatterns');

class Range {
  constructor(start, end) { this.start = start; this.end = end; }
}
const load = Module._load;
let applyStep, createFileModel;
try {
  Module._load = function (name, ...args) {
    return name === 'vscode' ? { Range, Selection: Range, EndOfLine: { CRLF: 2 } } : load.call(this, name, ...args);
  };
  ({ createFileModel, applyStep } = require('../editor'));
} finally {
  Module._load = load;
}

function fixture(label, options = {}, crlf = false) {
  const language = languages.find(profile => profile.label === label);
  const file = createFileModel(language);
  let text = crlf ? file.initial.replaceAll('\n', '\r\n') : file.initial;
  const doc = {
    version: 1, eol: crlf ? 2 : 1,
    getText: () => text,
    positionAt(offset) {
      assert.ok(offset >= 0 && offset <= text.length);
      assert.ok(!crlf || text.slice(offset - 1, offset + 1) !== '\r\n', 'position splits a CRLF');
      return offset;
    },
    save: async () => true
  };
  const session = {
    behavior: 'typed', running: true, animated: false, pattern: PATTERNS.more,
    sequence: 0, edits: 0, additions: 0, deletions: 0, totalBytes: file.bytes, ...options
  };
  const editor = {
    document: doc, revealRange() {}, edits: 0,
    async edit(callback) {
      callback({ replace({ start, end }, value) {
        text = text.slice(0, start) + value + text.slice(end);
        doc.version++;
        editor.edits++;
      } });
      editor.afterEdit?.();
      return true;
    }
  };
  return {
    file, editor, session, doc, step: () => applyStep(session, file, language, editor),
    userEdit: () => { text += 'manual edit'; doc.version++; }
  };
}

test('automatic JSON alternates valid samples and the empty document', async () => {
  const f = fixture('JSON', { behavior: 'automatic' });
  for (const length of [1, 0, 1, 0]) {
    await f.step();
    assert.equal(JSON.parse(f.doc.getText()).entries.length, length);
  }
  assert.equal(f.editor.edits, 4);
  assert.equal(f.doc.getText(), f.file.initial);
  assert.deepEqual([f.session.additions, f.session.deletions], [2, 2]);
});

test('automatic text appears in chunks and clears on its next visit', async () => {
  const f = fixture('SQL', { behavior: 'automatic' }, true);
  await f.step();
  assert.ok(f.editor.edits > 1);
  assert.match(f.doc.getText(), /SELECT/);
  await f.step();
  assert.equal(f.doc.getText(), f.file.initial.replaceAll('\n', '\r\n'));
  assert.equal(f.session.edits, 2);
});

test('typed batches retain the correct number of lines with CRLF', async () => {
  for (const [pattern, expected] of [[PATTERNS.balanced, 4], [PATTERNS.more, 7], [PATTERNS.heavy, 15]]) {
    const f = fixture('Python', { pattern }, true);
    await f.step();
    await f.step();
    assert.equal(f.file.units, expected);
    assert.equal(f.session.totalBytes, Buffer.byteLength(f.doc.getText()));
    assert.doesNotMatch(f.doc.getText(), /(?<!\r)\n/);
  }
});

test('stopping midway through typing restores the last saved sample', async () => {
  const f = fixture('Python', { animated: true });
  f.editor.afterEdit = () => { f.session.running = false; };
  await f.step();
  assert.equal(f.doc.getText(), f.file.initial);
  assert.equal(f.session.edits, 0);
});

test('typing preserves a concurrent manual edit', async () => {
  const f = fixture('Python', { animated: true });
  f.editor.afterEdit = f.userEdit;
  await assert.rejects(f.step(), /outside Activity Lab/);
  assert.match(f.doc.getText(), /manual edit$/);
  assert.equal(f.session.edits, 0);
});

test('a save-time edit is kept and the batch is not counted', async () => {
  const f = fixture('Python');
  f.doc.save = async () => { f.userEdit(); return true; };
  await assert.rejects(f.step(), /outside Activity Lab/);
  assert.match(f.doc.getText(), /manual edit$/);
  assert.equal(f.session.edits, 0);
});

test('an edit between visits survives an automatic clear', async () => {
  const f = fixture('JSON', { behavior: 'automatic' });
  await f.step();
  f.userEdit();
  await assert.rejects(f.step(), /outside Activity Lab/);
  assert.match(f.doc.getText(), /manual edit$/);
  assert.equal(f.session.edits, 1);
});
