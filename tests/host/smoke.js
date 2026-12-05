'use strict';

const assert = require('node:assert/strict');
const fs = require('node:fs/promises');
const os = require('node:os');
const path = require('node:path');
const { execFile } = require('node:child_process');
const { promisify } = require('node:util');
const { setTimeout: sleep } = require('node:timers/promises');
const vscode = require('vscode');
const { createFileModel, applyStep } = require('../../editor');
const { PATTERNS } = require('../../linePatterns');
const languages = require('../../languages.json');
const manifest = require('../../package.json');

async function exerciseEditor(directory, behavior, animated, label) {
  const language = languages.find(item => item.label === label);
  const file = createFileModel(language);
  const initial = file.initial.replaceAll('\n', '\r\n');
  const uri = vscode.Uri.file(path.join(directory, behavior + '-' + (animated ? 'animated' : 'instant') + language.ext));
  await fs.writeFile(uri.fsPath, initial, { flag: 'wx' });
  const document = await vscode.workspace.openTextDocument(uri);
  const editor = await vscode.window.showTextDocument(document, { preview: false });
  assert.equal(document.eol, vscode.EndOfLine.CRLF);
  const session = {
    behavior, animated, running: true, sequence: 0, pattern: PATTERNS.balanced,
    totalBytes: file.bytes, edits: 0, additions: 0, deletions: 0
  };

  let changes = 0;
  const subscription = vscode.workspace.onDidChangeTextDocument(event => {
    if (event.document.uri.toString() === uri.toString() && event.contentChanges.length) changes++;
  });
  try {
    const step = () => applyStep(session, file, language, editor);
    await step();
    assert.notEqual(document.getText(), initial);
    assert.equal(await fs.readFile(uri.fsPath, 'utf8'), document.getText(), 'the file was saved');
    assert.equal(document.isDirty, false);
    assert(!/(?<!\r)\n|\r(?!\n)/.test(document.getText()), 'every newline remains CRLF');
    if (animated) assert(changes > 2, 'animated writing produced multiple real document changes');
    if (label === 'JSON') assert.equal(JSON.parse(document.getText()).entries.length, 4);

    await step();
    assert.equal(session.edits, 2);
    if (behavior === 'automatic') {
      assert.equal(document.getText(), initial, 'the second step removes the first sample');
      await step();
      assert.notEqual(document.getText(), initial, 'the third step writes again');
    } else {
      assert.equal(file.units, 4, 'balanced writing keeps four units after replacement');
      assert.equal(session.deletions, 4);
    }
    assert.equal(await fs.readFile(uri.fsPath, 'utf8'), document.getText());
  } finally {
    subscription.dispose();
  }
}

async function checkStartPicker() {
  let finished = false;
  const start = Promise.resolve(vscode.commands.executeCommand('activityLab.start'))
    .finally(() => { finished = true; });
  try {
    // Give the workbench time to paint its real Quick Pick before capturing the X11 display.
    await sleep(1000);
    assert(!finished, 'Start awaits a selection');
    const screenshot = process.env.ACTIVITY_LAB_SCREENSHOT;
    if (screenshot) await promisify(execFile)('import', ['-window', 'root', screenshot], { timeout: 15000 });
  } finally {
    for (let attempt = 0; attempt < 20 && !finished; attempt++) {
      await vscode.commands.executeCommand('quickInput.hide');
      await sleep(100);
    }
  }
  assert(finished, 'dismissing the picker cancels Start');
  await start;
}

async function run() {
  const extension = vscode.extensions.getExtension(manifest.publisher + '.' + manifest.name);
  assert(extension, 'VS Code discovered the development extension');
  await extension.activate();
  const commands = await vscode.commands.getCommands(true);
  for (const action of ['start', 'stop', 'status']) {
    assert(commands.includes('activityLab.' + action), 'registered command: ' + action);
  }
  const samples = await fs.mkdtemp(path.join(os.tmpdir(), 'activity-lab-crlf-'));
  try {
    await exerciseEditor(samples, 'typed', false, 'JSON');
    await exerciseEditor(samples, 'automatic', false, 'SQL');
    await exerciseEditor(samples, 'typed', true, 'Python');
    await checkStartPicker();
    console.log('Real editor checks passed for CRLF, both behaviors, animated writes, saves, and Start cancellation.');
  } finally {
    await fs.rm(samples, { recursive: true, force: true, maxRetries: 4 });
  }
}

module.exports = { run };
