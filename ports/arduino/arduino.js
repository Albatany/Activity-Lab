'use strict';

const fs = require('node:fs');
const path = require('node:path');
const vscode = require('vscode');
const { editSequence, externalEdit } = require('./typing');

async function sketchFolder() {
  const extension = vscode.extensions.getExtension('dankeboy36.vscode-arduino-api');
  if (extension) {
    try {
      const context = extension.isActive ? extension.exports : await extension.activate();
      const folder = context?.currentSketch?.sketchPath ?? context?.sketchPath;
      if (typeof folder === 'string' && path.isAbsolute(folder) && fs.statSync(folder).isDirectory()) return folder;
    } catch { /* The provider can still be starting when the sketch window opens. */ }
  }
  const uri = vscode.window.activeTextEditor?.document.uri;
  if (uri?.scheme !== 'file') return;
  const file = path.parse(uri.fsPath);
  if (['.ino', '.pde'].includes(file.ext.toLowerCase()) && file.name === path.basename(file.dir)) return file.dir;
}

function usePreview(home, extension) {
  // Arduino's editor locks outside files. Other formats are not sketch source tabs.
  return home || !['.ino', '.pde', '.c', '.cpp', '.h', '.hpp', '.hh', '.tpp', '.ipp', '.S'].includes(extension);
}

function guardedContent(file, expected, next) {
  const filename = file.uri.fsPath;
  const open = vscode.workspace.textDocuments.find(doc => doc.uri.scheme === 'file' && doc.uri.fsPath === filename);
  if (open?.isDirty) throw externalEdit();
  const flags = (next === undefined ? fs.constants.O_RDONLY : fs.constants.O_RDWR) | (fs.constants.O_NOFOLLOW || 0);
  const fd = fs.openSync(filename, flags);
  try {
    const stat = fs.fstatSync(fd);
    const pathStat = fs.lstatSync(filename);
    if (!stat.isFile() || !pathStat.isFile() || stat.nlink !== 1 ||
        stat.dev !== file.identity.dev || stat.ino !== file.identity.ino ||
        pathStat.dev !== stat.dev || pathStat.ino !== stat.ino || stat.size > 2_000_000) throw externalEdit();
    const text = fs.readFileSync(fd, 'utf8');
    if (expected !== undefined && text !== expected) throw externalEdit();
    if (next !== undefined) {
      const bytes = Buffer.from(next, 'utf8');
      // Write through the verified descriptor rather than reopening a potentially replaced path.
      let offset = 0;
      while (offset < bytes.length) {
        const count = fs.writeSync(fd, bytes, offset, bytes.length - offset, offset);
        if (!count) throw new Error('Could not finish saving the sample.');
        offset += count;
      }
      fs.ftruncateSync(fd, bytes.length);
    }
    return text;
  } finally { fs.closeSync(fd); }
}

function installPreview(context) {
  const changed = new vscode.EventEmitter();
  const entries = new Map();
  const scheme = 'activity-lab-sample';
  const provider = vscode.workspace.registerTextDocumentContentProvider(scheme, {
    onDidChange: changed.event,
    provideTextDocumentContent(uri) { return entries.get(uri.toString())?.text ?? ''; }
  });
  context.subscriptions.push(changed, provider, vscode.workspace.onDidCloseTextDocument(doc => {
    if (doc.uri.scheme === scheme) entries.delete(doc.uri.toString());
  }));
  return async (file, language, grammars) => {
    const uri = file.uri.with({ scheme });
    const entry = { text: guardedContent(file) };
    entries.set(uri.toString(), entry);
    let doc = await vscode.workspace.openTextDocument(uri);
    if (doc.languageId !== language.id && grammars.includes(language.id)) {
      try { doc = await vscode.languages.setTextDocumentLanguage(doc, language.id); }
      catch { /* Reading a profile also works with plain text. */ }
    }
    // Changing the language may have closed and reopened the same document.
    entries.set(uri.toString(), entry);
    await vscode.window.showTextDocument(doc, { preview: false, preserveFocus: false });
    const update = text => {
      entry.text = text;
      changed.fire(uri);
    };
    update(entry.text);
    return {
      text: entry.text,
      async write(session, original, base, next, style) {
        let committed = false;
        try {
          await editSequence(session, original, base, next, style, (start, end, text) => {
            update(entry.text.slice(0, start) + text + entry.text.slice(end));
          }, () => {});
          if (!session.running) return false;
          guardedContent(file, original, next);
          committed = true;
          return true;
        } finally {
          if (!committed) {
            // On a manual edit the final preview should match the user's file, when still accessible.
            let restored = original;
            try { restored = guardedContent(file); } catch { /* Keep the last known content. */ }
            update(restored);
          }
        }
      }
    };
  };
}

module.exports = { sketchFolder, usePreview, installPreview };
