'use strict';

const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const Module = require('node:module');
const catalog = require('../languages.json');
const root = fs.mkdtempSync(path.join(os.tmpdir(), 'arduino-host-'));
let api;
let virtualProvider;
let onUpdate = () => {};
const open = [];
const nativeTabs = [];
function uri(filename, scheme = 'file') {
  return {
    scheme, fsPath: filename,
    with: ({ scheme: newScheme }) => uri(filename, newScheme),
    toString: () => scheme + '://' + filename
  };
}
const host = {
  EventEmitter: class { event = () => {}; fire(uri) { onUpdate(uri); } dispose() {} },
  workspace: {
    workspaceFolders: [{ name: 'Sketchbook', uri: uri(root) }],
    textDocuments: nativeTabs,
    registerTextDocumentContentProvider(scheme, p) {
      virtualProvider = p;
      assert.equal(scheme, 'activity-lab-sample');
      return { dispose() {} };
    },
    onDidCloseTextDocument() { return { dispose() {} }; },
    async openTextDocument(uri) { return { uri, languageId: 'plaintext' }; }
  },
  extensions: { getExtension: () => api },
  window: { async showTextDocument(doc) { open.push(doc.uri); } }
};
const original = Module._load;
Module._load = function(name, ...args) { return name === 'vscode' ? host : original.call(this, name, ...args); };
const { sketchFolder, installPreview, usePreview } = require('../arduino');
Module._load = original;

async function run() {
  const sketch = path.join(root, 'Demo');
  fs.mkdirSync(sketch);
  assert.equal(await sketchFolder(), undefined);
  api = { isActive: false, activate: async () => ({ sketchPath: sketch, userDirPath: root }) };
  assert.equal(await sketchFolder(), sketch);
  api = { isActive: true, exports: { currentSketch: { sketchPath: sketch }, userDirPath: root } };
  assert.equal(await sketchFolder(), sketch);
  api = undefined;
  host.window.activeTextEditor = { document: { uri: uri(path.join(sketch, 'Demo.ino')) } };
  assert.equal(await sketchFolder(), sketch);
  host.window.activeTextEditor.document.uri = uri(path.join(sketch, 'helper.ino'));
  assert.equal(await sketchFolder(), undefined);

  const show = installPreview({ subscriptions: [] });
  const read = file => fs.readFileSync(file.uri.fsPath, 'utf8');
  const model = filename => {
    const file = path.join(root, filename);
    fs.writeFileSync(file, 'start\n');
    return { uri: uri(file), identity: fs.statSync(file) };
  };
  const session = () => ({ running: true });
  for (const [i, profile] of catalog.entries()) {
    assert.equal(usePreview(true, profile.ext), true);
    const file = model('demo' + i + profile.ext);
    const preview = await show(file, profile, []);
    const value = 'local sample ' + i + '\n';
    assert.equal(await preview.write(session(), 'start\n', 'start\n', value, 'instant'), true);
    assert.equal(read(file), value);
    assert.equal(virtualProvider.provideTextDocumentContent(open.at(-1)), value);
  }
  assert.equal(usePreview(false, '.cpp'), false);
  assert.equal(usePreview(false, '.c'), false);
  assert.equal(usePreview(false, '.py'), true);
  const file = model('change.py');
  let preview = await show(file, catalog[0], []);
  const running = session();
  onUpdate = () => { running.running = false; };
  assert.equal(await preview.write(running, 'start\n', 'start\n', 'longer example\n', 'character'), false);
  assert.equal(read(file), 'start\n');
  assert.equal(virtualProvider.provideTextDocumentContent(open.at(-1)), 'start\n');

  onUpdate = () => { fs.writeFileSync(file.uri.fsPath, 'user edit\n'); onUpdate = () => {}; };
  await assert.rejects(preview.write(session(), 'start\n', 'start\n', 'next\n', 'instant'), /changed/);
  assert.equal(read(file), 'user edit\n');
  assert.equal(virtualProvider.provideTextDocumentContent(open.at(-1)), 'user edit\n');
  nativeTabs.push({ uri: file.uri, isDirty: true });
  await assert.rejects(show(file, catalog[0], []), /changed/);
  nativeTabs.length = 0;

  preview = await show(file, catalog[0], []);
  fs.renameSync(file.uri.fsPath, file.uri.fsPath + '.old');
  fs.writeFileSync(file.uri.fsPath, 'user edit\n');
  await assert.rejects(preview.write(session(), 'user edit\n', 'user edit\n', 'next\n', 'instant'), /changed/);
  assert.equal(read(file), 'user edit\n');
  console.log('PASS: Arduino sketch detection, all 141 home previews, interrupted typing, external edits and replaced files.');
}

run().catch(error => { console.error(error); process.exitCode = 1; })
  .finally(() => fs.rmSync(root, { recursive: true, force: true }));
