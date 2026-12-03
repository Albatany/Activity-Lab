'use strict';

const vscode = require('vscode');
const { buildPlan } = require('./linePatterns');
const { recordFor, isJson, recordSize, frameFor, headerFor } = require('./snippets');
const { editAndSave, externalEdit } = require('./typing');

const MAX_FILE_BYTES = 2_000_000;
const MAX_SESSION_BYTES = 10_000_000;

function render(file, records) {
  if (file.json) {
    return JSON.stringify({
      _activity_lab: 'Activity Lab generated this sample for a local simulation.',
      entries: records.map((record, i) => ({ index: i + 1, ...record }))
    }, null, 2) + '\n';
  }
  return file.header + records.join('') + file.footer;
}

function createFileModel(language) {
  const [opening, footer] = frameFor(language);
  const file = {
    header: headerFor(language) + opening, footer, json: isJson(language), records: [], units: 0
  };
  file.initial = render(file, file.records);
  file.bytes = Buffer.byteLength(file.initial);
  return file;
}

function typedBatch(session, file, language) {
  const plan = buildPlan(session.pattern, file.units);
  const retained = file.records.slice();
  if (plan.remove === 1) {
    const index = retained.findIndex(record => recordSize(language, record) === 1);
    if (index < 0) throw new Error('The sample has no single line to replace.');
    retained.splice(index, 1);
  } else if (plan.remove) {
    retained.length = 0;
  }
  const records = retained.slice();
  let left = plan.add;
  while (left > 0) {
    // Keep one independent line available for the next growth step.
    const budget = session.pattern.deletions === 1 && left === plan.add ? 1 : left;
    const record = recordFor(language, ++session.sequence, budget);
    records.push(record);
    left -= recordSize(language, record);
  }
  return { retained, records, add: plan.add, remove: plan.remove };
}

function automaticBatch(session, file, language) {
  if (file.records.length) return { retained: [], records: [], add: 0, remove: file.units };
  const record = recordFor(language, ++session.sequence);
  return { retained: [], records: [record], add: recordSize(language, record), remove: 0 };
}

async function applyStep(session, file, language, editor, preview) {
  if (!session.running) return;
  const original = preview ? preview.text : editor.document.getText();
  const useCrlf = !preview && editor.document.eol === vscode.EndOfLine.CRLF;
  const withEol = text => useCrlf ? text.replaceAll('\n', '\r\n') : text;
  if (original !== withEol(render(file, file.records))) throw externalEdit();

  const automatic = session.behavior === 'automatic';
  const batch = automatic ? automaticBatch(session, file, language) : typedBatch(session, file, language);
  const next = withEol(render(file, batch.records));
  const bytes = Buffer.byteLength(next);
  const totalBytes = session.totalBytes - file.bytes + bytes;
  if (bytes > MAX_FILE_BYTES || totalBytes > MAX_SESSION_BYTES) {
    throw new Error('The session reached its size limit (2 MB per file or 10 MB per session).');
  }

  let style = 'instant';
  if (automatic && batch.add && !file.json) style = 'chunk';
  if (!automatic && session.animated) style = 'character';
  const base = style === 'instant' ? original : withEol(render(file, batch.retained));
  const saved = preview
    ? await preview.write(session, original, base, next, style)
    : await editAndSave(session, editor, original, base, next, style);
  if (!saved) return;
  file.records = batch.records;
  file.units += batch.add - batch.remove;
  file.bytes = bytes;
  session.totalBytes = totalBytes;
  session.additions += batch.add;
  session.deletions += batch.remove;
  session.edits++;
}

module.exports = { createFileModel, applyStep };
