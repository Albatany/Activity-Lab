'use strict';

const vscode = require('vscode');

function difference(before, after) {
  let start = 0;
  while (start < before.length && start < after.length && before[start] === after[start]) start++;
  // A Arduino IDE position cannot point between the two characters of a CRLF.
  if (start && before[start - 1] === '\r' && (before[start] === '\n' || after[start] === '\n')) start--;

  let end = before.length;
  let tail = after.length;
  while (end > start && tail > start && before[end - 1] === after[tail - 1]) {
    end--;
    tail--;
  }
  if (before[end] === '\n' && (before[end - 1] === '\r' || after[tail - 1] === '\r')) {
    end++;
    tail++;
  }
  return { start, end, text: after.slice(start, tail) };
}

const externalEdit = () => new Error('The sample changed outside Activity Lab. Your changes have been kept.');

async function editSequence(session, original, base, next, style, replace, reveal) {
  if (style === 'instant') {
    const change = difference(original, next);
    await replace(change.start, change.end, change.text, true);
  } else {
    const removal = difference(original, base);
    await replace(removal.start, removal.end, removal.text);
    const addition = difference(base, next);
    let offset = addition.start;
    let end = addition.end;
    const parts = style === 'chunk' ? /(?:\r\n|[\s\S]){1,8}/gu : /\r\n|[\s\S]/gu;
    for (const [part] of addition.text.matchAll(parts)) {
      if (!session.running) return;
      const last = offset + part.length === addition.start + addition.text.length;
      await replace(offset, end, part, last);
      offset += part.length;
      end = offset;
      reveal(offset, part.includes('\n') || last);
      if (!last) {
        const delay = style === 'chunk' ? 60 : 16 + Math.floor(Math.random() * 30);
        await new Promise(resolve => setTimeout(resolve, delay));
      }
    }
  }
}

async function editAndSave(session, editor, original, base, next, style) {
  const doc = editor.document;
  let version = doc.version;
  let changed = false;
  let saved = false;

  async function replace(start, end, text, final = false) {
    if (doc.version !== version) throw externalEdit();
    if (start === end && !text) return;
    const range = new vscode.Range(doc.positionAt(start), doc.positionAt(end));
    const applied = await editor.edit(builder => builder.replace(range, text), {
      undoStopBefore: !changed, undoStopAfter: final
    });
    if (!applied) throw new Error('Arduino IDE could not apply the edit. The document may have changed.');
    if (doc.version !== version + 1) throw externalEdit();
    version = doc.version;
    changed = true;
  }

  try {
    if (!session.running) return false;
    await editSequence(session, original, base, next, style, replace, (offset, scroll) => {
      const cursor = doc.positionAt(offset);
      editor.selection = new vscode.Selection(cursor, cursor);
      if (scroll) editor.revealRange(editor.selection);
    });
    if (!session.running) return false;
    if (doc.version !== version || doc.getText() !== next) throw externalEdit();
    if (!session.running) return false;
    if (!await doc.save()) throw new Error('Arduino IDE could not save the sample.');
    // Format-on-save and other save participants may have changed the buffer.
    if (doc.getText() !== next) throw externalEdit();
    saved = true;
    return true;
  } finally {
    // Undo only this incomplete edit, while it is still the latest change.
    if (!saved && changed && doc.version === version) {
      const restore = difference(doc.getText(), original);
      await replace(restore.start, restore.end, restore.text, true);
      if (!await doc.save()) throw new Error('Arduino IDE could not save the restored sample.');
    }
  }
}

module.exports = { editAndSave, editSequence, externalEdit };
