'use strict';

const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const Module = require('node:module');
const { pathToFileURL } = require('node:url');

const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'activity-lab-test-'));
const workspacePath = path.join(temp, 'workspace');
const homePath = path.join(temp, 'home');
const localOutput = path.join(homePath, '.vscode-activity-lab');
fs.mkdirSync(workspacePath);
fs.mkdirSync(homePath);

const commands = new Map();
const documents = new Map();
const memory = new Map();
const timers = new Set();
const messages = [];
const errors = [];
const saves = [];
const opened = [];
const prompts = [];
const state = {
  get: (key, fallback) => memory.get(key) ?? fallback,
  update: async (key, value) => { memory.set(key, value); }
};

const read = file => fs.readFileSync(file, 'utf8');
const uri = fsPath => ({ scheme: 'file', fsPath, path: fsPath, toString: () => pathToFileURL(fsPath).href });
const readEntries = file => JSON.parse(read(file)).entries.length;
function reports(folder) {
  return fs.readdirSync(folder).filter(name => /^activity-lab-.*-report\.json$/.test(name))
    .map(name => JSON.parse(read(path.join(folder, name))));
}
function contents(folder) {
  return Object.fromEntries(fs.readdirSync(folder).sort().map(name => [name, read(path.join(folder, name))]));
}
function sessionFolder(filename, root) {
  const folder = path.dirname(filename);
  assert.equal(path.dirname(folder), root);
  assert.match(path.basename(folder), /^ActivityLab_\d{8}_\d{6}_[A-Za-z0-9]+$/);
  return folder;
}
const tick = () => new Promise(resolve => setImmediate(resolve));
async function until(predicate, label) {
  const timeout = Date.now() + 5000;
  while (Date.now() < timeout) {
    if (predicate()) return;
    if (errors.length) throw new Error(errors.join('\n'));
    await tick();
  }
  assert.fail('Timed out waiting for ' + label);
}

class Range {
  constructor(start, end) { this.start = start; this.end = end; }
}
class Document {
  constructor(fileUri) {
    this.uri = fileUri;
    this.fileName = fileUri.fsPath;
    this.text = read(this.fileName);
    this.initial = this.text;
    this.languageId = 'plaintext';
    this.version = 1;
    this.eol = 1;
    this.isDirty = false;
  }
  getText() { return this.text; }
  positionAt(offset) {
    const lines = this.text.slice(0, offset).split('\n');
    return { line: lines.length - 1, character: lines.at(-1).length };
  }
  offsetAt({ line, character }) {
    return this.text.split('\n').slice(0, line).reduce((offset, row) => offset + row.length + 1, 0) + character;
  }
  change(text) { this.text = text; this.version++; this.isDirty = true; }
  async save() {
    fs.writeFileSync(this.fileName, this.text);
    this.isDirty = false;
    saves.push(this.fileName);
    return true;
  }
}
function editorFor(document) {
  return {
    document, revealRange() {},
    async edit(callback) {
      const edits = [];
      function replace(range, text) {
        edits.push({ start: document.offsetAt(range.start), end: document.offsetAt(range.end), text });
      }
      callback({
        replace,
        insert: (at, text) => replace(new Range(at, at), text),
        delete: range => replace(range, '')
      });
      let contents = document.text;
      for (const edit of edits.sort((a, b) => b.start - a.start)) {
        contents = contents.slice(0, edit.start) + edit.text + contents.slice(edit.end);
      }
      if (edits.length) document.change(contents);
      return true;
    }
  };
}

let choices;
let status;
const vscode = {
  Uri: { file: uri }, EndOfLine: { LF: 1, CRLF: 2 }, Range, Selection: Range,
  StatusBarAlignment: { Right: 2 }, QuickPickItemKind: { Separator: -1 },
  workspace: {
    workspaceFolders: [{ name: 'workspace', uri: uri(workspacePath), index: 0 }],
    async openTextDocument(fileUri) {
      if (!documents.has(fileUri.fsPath)) documents.set(fileUri.fsPath, new Document(fileUri));
      return documents.get(fileUri.fsPath);
    }
  },
  languages: {
    getLanguages: async () => ['plaintext', 'json', 'python', 'sql', 'html'],
    setTextDocumentLanguage: async (doc, id) => { doc.languageId = id; return doc; }
  },
  commands: {
    registerCommand(id, handler) { commands.set(id, handler); return { dispose() { commands.delete(id); } }; }
  },
  window: {
    createStatusBarItem() { status = { show() {}, dispose() {} }; return status; },
    async showTextDocument(document, options) {
      assert.equal(options?.preserveFocus, false);
      opened.push(document.fileName);
      const editor = editorFor(document);
      this.activeTextEditor = editor;
      return editor;
    },
    async showQuickPick(items, options) {
      const labels = items.map(item => (item.label ?? item).replace(/^\$\([\w~-]+\)\s*/, ''));
      const select = re => {
        const i = labels.findIndex(label => re.test(label));
        assert(i !== -1, `Missing option ${re} in ${labels.join(', ')}`);
        return items[i];
      };
      const has = re => labels.some(label => re.test(label));
      if (has(/^Pick Languages$/i)) {
        prompts.push('source');
        return select(choices.source || /^Pick Languages$/i);
      }
      if (has(/^Data Analyst$/)) { prompts.push('mode'); return select(/^Data Analyst$/); }
      if (options.canPickMany) {
        prompts.push('profiles');
        return items.filter(item => choices.names.includes(item.label));
      }
      if (has(/^Use Once$/i)) { prompts.push('remember'); return select(/^Use Once$/i); }
      if (has(/Automatic.*delet/i)) { prompts.push('behavior'); return select(choices.behavior); }
      if (has(/\(1:1\)/)) { prompts.push('ratio'); return select(choices.ratio || /4:1/); }
      if (has(/Instant/i)) { prompts.push('typing'); return select(choices.typing || /Instant/i); }
      if (has(/5 minutes/i)) { prompts.push('duration'); return select(choices.duration || /Until stopped/i); }
      if (has(/15 seconds/i)) { prompts.push('interval'); return select(/15 seconds/i); }
      if (has(/\.vscode-activity-lab/i)) {
        prompts.push('destination');
        if (choices.cancel) return undefined;
        return select(choices.destination || /workspace/i);
      }
      assert.fail('Unexpected picker: ' + options.title + ' / ' + labels.join(', '));
    },
    async showInputBox(options) { assert.fail('Unexpected text input: ' + options.title); },
    async showWarningMessage(message, options, action) { messages.push(message); return action; },
    async showInformationMessage(message) { messages.push(message); },
    async showErrorMessage(message) { errors.push(message); }
  }
};

const originalLoad = Module._load;
const originalHome = os.homedir;
const originalTimeout = global.setTimeout;
const originalClearTimeout = global.clearTimeout;
const deadlines = new Set();
const originalSetInterval = global.setInterval;
const originalClearInterval = global.clearInterval;
os.homedir = () => homePath;
Module._load = function(name, ...rest) {
  return name === 'vscode' ? vscode : originalLoad.call(this, name, ...rest);
};
global.setInterval = (fn, ms) => {
  const handle = { fn, ms };
  timers.add(handle);
  return handle;
};
global.clearInterval = handle => timers.delete(handle);
global.setTimeout = (callback, ms, ...args) => {
  if (ms < 1000) return setImmediate(callback, ...args);
  const deadline = { fn: callback, ms };
  deadlines.add(deadline);
  return deadline;
};
global.clearTimeout = handle => {
  if (!deadlines.delete(handle)) originalClearTimeout(handle);
};

const extension = require('../extension');
const run = command => commands.get('activityLab.' + command)();
async function start(options) {
  choices = options;
  prompts.length = 0;
  const count = saves.length;
  await run('start');
  if (!options.cancel) await until(() => saves.length > count, 'first saved editor step');
  assert.equal(prompts.at(-1), 'destination');
  await tick();
}
async function next() {
  const editTimer = [...timers].find(timer => timer.ms === 15_000);
  assert(editTimer, 'Running session must schedule editing steps');
  await editTimer.fn();
  await tick();
}

async function main() {
  extension.activate({ subscriptions: [], globalState: state });
  assert.equal(status.command, 'activityLab.start');
  const originalFiles = { 'session-report.json': '{"owner":"user"}', 'source.py': 'answer = 42\n' };
  for (const [name, value] of Object.entries(originalFiles)) fs.writeFileSync(path.join(workspacePath, name), value);

  await start({ names: ['JSON'], behavior: /automatic/i, cancel: true });
  assert.equal(opened.length, 0);
  assert.equal(timers.size, 0);
  assert.deepEqual(fs.readdirSync(workspacePath).sort(), Object.keys(originalFiles).sort());

  await start({ names: ['JSON'], behavior: /automatic/i });
  assert(!prompts.includes('typing') && !prompts.includes('ratio'));
  assert.equal(status.command, 'activityLab.stop');
  const file = opened.at(-1);
  const firstFolder = sessionFolder(file, workspacePath);
  assert.equal(readEntries(file), 1);
  await next();
  assert.equal(read(file), documents.get(file).initial);
  await next();
  assert.equal(readEntries(file), 1);
  await run('status');
  await run('stop');
  assert.equal(status.command, 'activityLab.start');
  assert.equal(timers.size, 0);
  assert.equal(readEntries(file), 1);
  assert.equal(memory.size, 0);
  const [automatic] = reports(firstFolder);
  const firstFiles = contents(firstFolder);
  assert.equal(automatic.behavior, 'automatic');
  assert.equal(automatic.synthetic_steps, 3);
  assert.equal(automatic.synthetic_additions, 2);
  assert.equal(automatic.synthetic_deletions, 1);
  assert.deepEqual(automatic.files, [{ name: path.basename(file), language: 'JSON' }]);
  assert(!('pattern' in automatic));
  assert(!('typing_style' in automatic));

  await start({ source: /^Use Last Selection$/i, behavior: /automatic/i });
  const secondFolder = sessionFolder(opened.at(-1), workspacePath);
  await run('stop');
  assert.notEqual(secondFolder, firstFolder);
  assert.deepEqual(contents(firstFolder), firstFiles);
  assert.equal(reports(secondFolder).length, 1);
  assert.equal(Object.keys(contents(secondFolder)).length, 2);
  fs.mkdirSync(localOutput);
  fs.writeFileSync(path.join(localOutput, 'keep.txt'), 'keep');
  const previous = new Map();
  for (const [ratio, expected] of [[/1:1/, 4], [/4:1/, 7], [/8:1/, 15]]) {
    await start({ source: /^Use Last Selection$/i, behavior: /typed/i, ratio, destination: /\.vscode-activity-lab/i });
    assert(prompts.includes('typing') && prompts.includes('ratio'));
    const typed = opened.at(-1);
    const folder = sessionFolder(typed, localOutput);
    assert(!previous.has(folder));
    await next();
    await run('stop');
    assert.equal(readEntries(typed), expected);
    const [report] = reports(folder);
    assert.equal(report.files[0].name, path.basename(typed));
    assert.equal(Object.keys(contents(folder)).length, 2);
    previous.set(folder, contents(folder));
    assert.equal(report.synthetic_steps, 2);
    assert.equal(report.behavior, 'typed');
    assert.equal(report.typing_style, 'instant');
    assert.match(report.pattern, ratio);
  }

  await start({ names: ['Python'], behavior: /typed/i, typing: /character|animat/i });
  const edited = documents.get(opened.at(-1));
  const changed = edited.text + '# handwritten\n';
  edited.change(changed);
  await next();
  await run('stop');
  assert.equal(edited.text, changed);
  assert.equal(errors.length, 1);
  assert.match(errors[0], /changed|edited/i);
  errors.length = 0;
  assert.equal(timers.size, 0);
  for (const [name, value] of Object.entries(originalFiles)) assert.equal(read(path.join(workspacePath, name)), value);

  assert.deepEqual(contents(firstFolder), firstFiles);
  assert.notEqual(sessionFolder(edited.fileName, workspacePath), firstFolder);
  assert.deepEqual(fs.readdirSync(workspacePath).sort(), [...Object.keys(originalFiles), path.basename(firstFolder), path.basename(secondFolder),
    path.basename(path.dirname(edited.fileName))].sort());
  assert.deepEqual(fs.readdirSync(localOutput).sort(), ['keep.txt', ...Array.from(previous.keys(), folder => path.basename(folder))].sort());
  for (const [folder, snapshot] of previous) assert.deepEqual(contents(folder), snapshot);
  assert.equal(read(path.join(localOutput, 'keep.txt')), 'keep');
  const secondRoot = path.join(temp, 'second-project');
  fs.mkdirSync(secondRoot);
  vscode.workspace.workspaceFolders.push({ name: 'second-project', index: 1, uri: uri(secondRoot) });
  await start({ names: ['JSON'], behavior: /automatic/i, destination: /second-project/, duration: /5 minutes/ });
  const timedFolder = sessionFolder(opened.at(-1), secondRoot);
  const deadline = [...deadlines].find(timer => timer.ms > 299_000 && timer.ms <= 300_000);
  assert(deadline, 'Timed sessions should schedule an automatic stop');
  await deadline.fn();
  await until(() => reports(timedFolder).length === 1, 'time limit to stop the session');
  assert.equal(timers.size, 0);

  const roundStart = opened.length;
  await start({ names: ['JSON', 'SQL'], behavior: /automatic/i });
  async function completedTick() {
    const count = saves.length;
    await next();
    await until(() => saves.length > count, 'next completed step');
    await tick();
  }
  for (let visit = 0; visit < 3; visit++) await completedTick();
  const rotation = opened.slice(roundStart);
  assert.equal(new Set(rotation.slice(0, 2)).size, 2);
  assert.deepEqual(new Set(rotation.slice(0, 2)), new Set(rotation.slice(2)));
  for (const name of new Set(rotation)) assert.equal(read(name), documents.get(name).initial);
  await run('stop');

  const modeStart = opened.length;
  await start({ source: /^Professional Modes$/i, behavior: /typed/i });
  for (let visit = 1; visit < 6; visit++) await completedTick();
  assert.deepEqual(opened.slice(modeStart).map(name => path.extname(name)), ['.py', '.sql', '.r', '.csv', '.json', '.md']);
  await run('stop');

  await start({ names: ['JSON'], behavior: /automatic/i });
  const replacement = opened.at(-1);
  fs.renameSync(replacement, replacement + '.moved');
  fs.copyFileSync(replacement + '.moved', replacement);
  const beforeReplacement = read(replacement);
  await next();
  await run('stop');
  assert.equal(read(replacement), beforeReplacement);
  assert.match(errors.shift(), /replaced/);

  await start({ names: ['JSON'], behavior: /automatic/i });
  const external = opened.at(-1);
  fs.writeFileSync(external, 'external editor wrote this');
  await next();
  await run('stop');
  assert.equal(read(external), 'external editor wrote this');
  assert.match(errors.shift(), /changed outside/);

  await start({ names: ['JSON'], behavior: /automatic/i });
  const moved = path.dirname(opened.at(-1));
  fs.renameSync(moved, moved + '_relocated');
  fs.mkdirSync(moved);
  fs.writeFileSync(path.join(moved, 'keep'), 'mine');
  await next();
  await run('stop');
  assert.deepEqual(contents(moved), { keep: 'mine' });
  assert.match(errors.shift(), /moved or replaced/);

  fs.writeFileSync(path.join(workspacePath, 'Existing.csproj'), '<Project Sdk="Microsoft.NET.Sdk"/>');
  await start({ names: ['C#'], behavior: /typed/i });
  const csharp = opened.at(-1);
  assert.equal(path.dirname(path.dirname(csharp)), workspacePath);
  assert.match(path.basename(path.dirname(csharp)), /^\.activity-lab-/);
  await run('stop');

  vscode.workspace.workspaceFolders = undefined;
  await start({ names: ['JSON'], behavior: /automatic/i, destination: /\.vscode-activity-lab/i });
  sessionFolder(opened.at(-1), localOutput);
  await run('stop');
  assert.equal(timers.size, 0);
  assert.deepEqual(errors, []);

  console.log('PASS: isolated workspace and home sessions, grouped files/reports, immutable earlier output, cancellation, C# destination, rotation, manual/replaced files, ratios and timer cleanup.');
}

main().catch(error => { console.error(error); process.exitCode = 1; }).finally(async () => {
  try { await extension.deactivate(); } finally {
    Module._load = originalLoad;
    os.homedir = originalHome;
    global.setTimeout = originalTimeout;
    global.clearTimeout = originalClearTimeout;
    global.setInterval = originalSetInterval;
    global.clearInterval = originalClearInterval;
    fs.rmSync(temp, { recursive: true, force: true });
  }
});
