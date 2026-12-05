'use strict';

const vscode = require('vscode');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { randomUUID } = require('node:crypto');
const { PATTERNS } = require('./linePatterns');
const { buildFileName } = require('./fileNaming');
const { createFileModel, applyStep } = require('./editor');
const { pickLanguages, rememberSelection } = require('./languagePicker');

const { sketchFolder, installPreview } = require('./arduino');

let openPreview;
let active;
let statusBar;

async function pickDuration() {
  const choices = [5, 15, 30, 60, 120, 240, 360, 480].map(minutes => ({
    label: minutes < 60 ? `${minutes} minutes` : `${minutes / 60} hour${minutes === 60 ? '' : 's'}`, minutes
  }));
  choices.push({ label: 'Custom duration', custom: true }, { label: 'Until stopped', minutes: null });
  const selected = await vscode.window.showQuickPick(choices, { title: 'Session duration' });
  if (!selected?.custom) return selected?.minutes;
  const validate = value => /^\d+$/.test(value) && +value >= 1 && +value <= 480
    ? undefined : 'Enter a whole number from 1 to 480.';
  const value = await vscode.window.showInputBox({
    title: 'Custom duration', prompt: 'Enter the number of minutes', validateInput: validate
  });
  return value && !validate(value) ? Number(value) : undefined;
}

async function pickOptions() {
  const output = await vscode.window.showQuickPick([
    { label: '$(discard) Automatic Deleted', description: 'Write a sample, then clear it on the next visit', id: 'automatic' },
    { label: '$(edit) Typed', description: 'Keep generated code in each file', id: 'typed' }
  ], { title: 'Output behavior', placeHolder: 'Choose what happens to the generated code' });
  if (!output) return;
  let pattern;
  let animated = false;
  if (output.id === 'typed') {
    pattern = await vscode.window.showQuickPick(Object.values(PATTERNS), { title: 'Edit pattern' });
    if (!pattern) return;
    const typing = await vscode.window.showQuickPick([
      { label: '$(zap) Instant', description: 'Apply the whole edit at once', animated: false },
      { label: '$(pencil) Animated Writing', description: 'Type one character at a time', animated: true }
    ], { title: 'Typing style' });
    if (!typing) return;
    animated = typing.animated;
  }
  const minutes = await pickDuration();
  if (minutes === undefined) return;
  const interval = await vscode.window.showQuickPick([15, 30, 60, 120].map(seconds => ({
    label: `${seconds} seconds`, seconds
  })), { title: 'Edit interval', placeHolder: 'Time between editing steps' });
  if (interval) return { behavior: output.id, pattern, animated, minutes, seconds: interval.seconds };
}

async function pickDestination() {
  const sketch = await sketchFolder();
  const choices = [];
  if (sketch) choices.push({
    label: '$(root-folder) Current Sketch', description: sketch, folder: sketch
  });
  const folder = path.join(os.homedir(), '.vscode-activity-lab');
  choices.push({ label: '$(home) .vscode-activity-lab', description: folder, folder, home: true });
  return vscode.window.showQuickPick(choices, {
    title: 'Start session in…',
    placeHolder: 'Select a folder to create the sample files and start writing'
  });
}

function directoryGuard(folder) {
  const owned = fs.lstatSync(folder, { bigint: true });
  return () => {
    const stat = fs.lstatSync(folder, { bigint: true });
    if (!stat.isDirectory() || stat.dev !== owned.dev || stat.ino !== owned.ino || fs.realpathSync(folder) !== folder) {
      throw new Error('The session directory was moved or replaced.');
    }
  };
}

function createSketch(languages, base) {
  const stamp = new Date().toISOString().slice(0, 19).replace(/[-:]/g, '').replace('T', '_');
  const folder = fs.mkdtempSync(path.join(base, `ActivityLab_${stamp}_`));
  const checkFolder = directoryGuard(folder);
  const files = new Map();
  const reserved = new Set();
  const created = [];
  let data, checkData;
  const write = (name, content, verify) => {
    verify();
    const filePath = path.join(folder, name);
    const fd = fs.openSync(filePath, 'wx');
    try {
      const identity = fs.fstatSync(fd);
      created.push({ filePath, identity, content, verify });
      fs.writeFileSync(fd, content, 'utf8');
      return identity;
    } finally { fs.closeSync(fd); }
  };
  try {
    write(path.basename(folder) + '.ino', '// Activity Lab session sketch\nvoid setup() {}\nvoid loop() {}\n', checkFolder);
    for (const language of languages) {
      const inSketch = ['.c', '.cpp'].includes(language.ext);
      if (!inSketch && !data) {
        checkFolder();
        data = path.join(folder, 'data');
        fs.mkdirSync(data);
        checkData = directoryGuard(data);
      }
      const verify = inSketch ? checkFolder : () => { checkFolder(); checkData(); };
      const model = createFileModel(language);
      const fileName = (inSketch ? '' : 'data/') + buildFileName(language, reserved);
      const identity = write(fileName, model.initial, verify);
      files.set(language, { ...model, fileName, uri: vscode.Uri.file(path.join(folder, fileName)), identity, verify });
    }
  } catch (error) {
    // Preserve any files added or changed by the user while setup was in progress.
    for (const { filePath, identity, content, verify } of created.reverse()) {
      try {
        verify();
        const stat = fs.lstatSync(filePath);
        if (stat.isFile() && stat.nlink === 1 && stat.dev === identity.dev && stat.ino === identity.ino &&
            fs.readFileSync(filePath, 'utf8') === content) fs.unlinkSync(filePath);
      } catch { /* A replaced or inaccessible sample belongs to the user. */ }
    }
    try {
      checkFolder();
      if (checkData) { checkData(); fs.rmdirSync(data); }
      fs.rmdirSync(folder);
    } catch { /* Keep nonempty and replaced directories. */ }
    throw error;
  }
  return { files, folder, checkFolder };
}

function nextLanguage(session) {
  if (!session.shuffle) return session.languages[session.edits % session.languages.length];
  if (!session.round.length) {
    const round = session.languages.slice();
    for (let i = round.length - 1; i > 0; i--) {
      const j = Math.floor(Math.random() * (i + 1));
      [round[i], round[j]] = [round[j], round[i]];
    }
    const last = round.length - 1;
    if (last > 0 && round[last] === session.currentLanguage) [round[0], round[last]] = [round[last], round[0]];
    session.round = round;
  }
  return session.round.pop();
}

async function editNext(session) {
  const language = nextLanguage(session);
  const file = session.files.get(language);
  const preview = await openPreview(file, language, session.grammars);
  if (!session.running) return;
  session.currentLanguage = language;
  updateStatus();
  await applyStep(session, file, language, undefined, preview);
  updateStatus();
}

function scheduleStep(session) {
  if (!session.running || session.pending) return;
  if (session.endsAt !== null && Date.now() >= session.endsAt) {
    void stopSession('Time limit reached.');
    return;
  }
  session.pending = editNext(session).catch(error => {
    if (session.running) {
      void stopSession('Editing stopped.', true);
      void vscode.window.showErrorMessage(`Activity Lab stopped. ${error.message}`);
    }
  }).finally(() => { session.pending = null; });
}

function details(session) {
  const elapsed = Math.floor((Date.now() - session.startedAt) / 1000);
  const time = session.endsAt === null ? 'Until stopped' : `${Math.max(0, Math.ceil((session.endsAt - Date.now()) / 60000))} min left`;
  const behavior = session.behavior === 'typed'
    ? `Typed · ${session.pattern.label} · ${session.animated ? 'Animated Writing' : 'Instant'}`
    : 'Automatic Deleted';
  return [
    session.mode, behavior, `Language: ${session.currentLanguage?.label ?? session.languages[0].label}`,
    `Steps: ${session.edits}   +${session.additions} / −${session.deletions}`,
    `Elapsed: ${Math.floor(elapsed / 60)}m ${elapsed % 60}s · ${time}`,
    `Interval: ${session.seconds}s`, session.folder
  ].join('\n');
}

function updateStatus() {
  if (!statusBar) return;
  const label = active?.currentLanguage?.label ?? active?.languages[0].label;
  statusBar.text = active ? `$(${active.running ? 'pulse' : 'watch'}) Activity Lab · ${active.running ? label : 'Stopping'}` : '$(beaker) Activity Lab';
  statusBar.command = active ? 'activityLab.stop' : 'activityLab.start';
  statusBar.tooltip = active ? `${details(active)}\nClick to stop the session.` : 'Start a local editing session';
  statusBar.accessibilityInformation = { label: active ? `Stop Activity Lab session. ${label}` : 'Start Activity Lab session' };
  statusBar.show();
}

function writeReport(session, reason) {
  session.checkFolder();
  const report = {
    type: 'LOCAL_SYNTHETIC_TEST_REPORT',
    simulated_mode: session.mode, behavior: session.behavior,
    ...(session.pattern && { pattern: session.pattern.label, typing_style: session.animated ? 'character' : 'instant' }),
    files: session.languages.map(language => ({ language: language.label, name: session.files.get(language).fileName })),
    interval_seconds: session.seconds,
    started_at: new Date(session.startedAt).toISOString(), stopped_at: new Date().toISOString(),
    elapsed_wall_clock_seconds: Math.floor((Date.now() - session.startedAt) / 1000),
    synthetic_steps: session.edits, synthetic_additions: session.additions, synthetic_deletions: session.deletions,
    reason
  };
  const file = path.join(session.folder, `activity-lab-${randomUUID()}-report.json`);
  fs.writeFileSync(file, JSON.stringify(report, null, 2) + '\n', { flag: 'wx' });
  return file;
}

function stopSession(reason = 'Session stopped.', quiet = false) {
  const session = active;
  if (!session?.running) return session?.closing;
  session.running = false;
  clearInterval(session.editTimer);
  clearTimeout(session.deadline);
  updateStatus();
  session.closing = Promise.resolve(session.pending).then(() => {
    active = null;
    updateStatus();
    let report;
    try { report = writeReport(session, reason); }
    catch (error) { void vscode.window.showWarningMessage(`Activity Lab could not save the session report. ${error.message}`); }
    if (quiet) return;
    const message = `${reason} ${session.edits} completed step${session.edits === 1 ? '' : 's'}.`;
    if (!report) { void vscode.window.showInformationMessage(message); return; }
    void Promise.resolve(vscode.window.showInformationMessage(message, 'Open Report')).then(async action => {
      if (action === 'Open Report') await vscode.window.showTextDocument(await vscode.workspace.openTextDocument(vscode.Uri.file(report)));
    }).catch(error => vscode.window.showErrorMessage(`Could not open the report. ${error.message}`));
  });
  return session.closing;
}

async function startSession(state) {
  if (active?.closing) await active.closing;
  if (active) {
    void vscode.window.showInformationMessage('A session is already running. Click Activity Lab in the status bar to stop it.');
    return;
  }
  const choice = await pickLanguages(state);
  if (!choice) return;
  const options = await pickOptions();
  if (!options) return;
  const destination = await pickDestination();
  if (!destination) return;
  if (destination.home) {
    fs.mkdirSync(destination.folder, { recursive: true });
    if (fs.lstatSync(destination.folder).isSymbolicLink()) throw new Error('The Activity Lab home folder is a symbolic link.');
  }
  const base = fs.realpathSync(destination.folder);
  const grammars = await vscode.languages.getLanguages();
  const { files, folder, checkFolder } = createSketch(choice.languages, base);
  const startedAt = Date.now();
  const session = {
    ...options, mode: choice.mode, languages: choice.languages, shuffle: choice.shuffle, round: [],
    folder, checkFolder, files, grammars, startedAt, endsAt: options.minutes === null ? null : startedAt + options.minutes * 60000,
    running: true, currentLanguage: null, additions: 0, deletions: 0, edits: 0, sequence: 0,
    totalBytes: [...files.values()].reduce((sum, file) => sum + file.bytes, 0)
  };
  active = session;
  rememberSelection(choice);
  session.editTimer = setInterval(() => scheduleStep(session), options.seconds * 1000);
  if (session.endsAt !== null) {
    session.deadline = setTimeout(() => { void stopSession('Time limit reached.'); }, Math.max(0, session.endsAt - Date.now()));
  }
  updateStatus();
  scheduleStep(session);
}

function showStatus() {
  if (!active) return vscode.window.showInformationMessage('Activity Lab is idle. Click Activity Lab in the status bar to start.');
  return vscode.window.showInformationMessage(details(active), { modal: true });
}

function activate(context) {
  openPreview = installPreview(context);
  statusBar = vscode.window.createStatusBarItem(vscode.StatusBarAlignment.Right, 100);
  statusBar.name = 'Activity Lab';
  let choosing = false;
  context.subscriptions.push(statusBar,
    vscode.commands.registerCommand('activityLab.start', async () => {
      if (choosing) return;
      choosing = true;
      try { await startSession(context.globalState); }
      catch (error) { void vscode.window.showErrorMessage(`Activity Lab could not start. ${error.message}`); }
      finally { choosing = false; }
    }),
    vscode.commands.registerCommand('activityLab.stop', () => active ? stopSession() : showStatus()),
    vscode.commands.registerCommand('activityLab.status', showStatus)
  );
  updateStatus();
}

function deactivate() { return stopSession('Extension closed.', true); }
module.exports = { activate, deactivate };
