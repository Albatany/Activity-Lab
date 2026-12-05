'use strict';

// Regenerate the offline IDEA catalog from a trusted Activity Lab 5.2.0 source tree.
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const { createRequire } = require('node:module');
const { createHash } = require('node:crypto');

if (!process.argv[2]) throw new Error('Usage: node tools/export-catalog.cjs /path/to/activity-lab-extension');
const source = path.resolve(process.argv[2]);
const load = createRequire(path.join(source, 'package.json'));
const languages = load('./languages.json');
const { MODES } = load('./modes');
let fraction = 0;
const math = Object.create(Math);
math.random = () => fraction;

function privateData(file, names) {
  const filename = path.join(source, file);
  const code = fs.readFileSync(filename, 'utf8');
  return vm.runInNewContext(code + '\n;({' + names.join(',') + '})', {
    module: { exports: {} }, require: createRequire(filename), Math: math
  }, { filename });
}

const samples = privateData('snippets.js', ['forms', 'aliases', 'nouns', 'measures', 'isJson', 'headerFor', 'frameFor', 'recordFor']);
const naming = privateData('fileNaming.js', ['STEMS', 'GENERIC']);
const xmlText = value => String(value).replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;').replaceAll('"', '&quot;');
const element = (name, value) => '<' + name + '>' + xmlText(value) + '</' + name + '>';
const attributes = data => Object.entries(data).map(([k, v]) => k + '="' + xmlText(v) + '"').join(' ');
const out = ['<?xml version="1.0" encoding="UTF-8"?>', '<catalog>'];
for (const name of samples.nouns) out.push('  ' + element('noun', name));
for (const name of samples.measures) out.push('  ' + element('measure', name));
const digest = createHash('sha256');
for (const profile of languages) {
  const [opening, footer] = samples.frameFor(profile);
  const header = samples.headerFor(profile) + opening;
  const json = samples.isJson(profile);
  const attrs = { label: profile.label, ext: profile.ext, category: profile.category, json };
  out.push('  <profile ' + attributes(attrs) + '>', '    ' + element('header', header), '    ' + element('footer', footer));
  for (const stem of naming.STEMS[profile.id] || naming.GENERIC) out.push('    ' + element('stem', stem));
  const key = Object.hasOwn(samples.forms, profile.label) ? profile.label : samples.aliases[profile.id] || profile.id;
  const variants = samples.forms[key];
  if (!json && !variants) throw new Error('Missing templates for ' + profile.label);
  for (const form of variants || []) out.push('    ' + element('form', form));
  out.push('  </profile>');

  // Compared byte-for-byte with the independent Java implementation by EngineTest.
  for (let i = 0; i < 16; i++) {
    fraction = (i + 0.5) / 16;
    const sample = samples.recordFor(profile, i + 1);
    const text = json ? JSON.stringify({
      _activity_lab: 'Activity Lab generated this sample for a local simulation.',
      entries: [{ index: 1, ...sample }]
    }, null, 2) + '\n' : header + sample + footer;
    digest.update(text).update('\0');
  }
}
for (const { title, icon, category, summary, languages: labels } of MODES) {
  out.push('  <mode ' + attributes({ title, icon, category, summary }) + '>');
  for (const label of labels) out.push('    ' + element('member', label));
  out.push('  </mode>');
}
out.push('</catalog>', '');
const target = path.resolve(__dirname, '../resources/lab/activity/catalog.xml');
fs.writeFileSync(target, out.join('\n'), 'utf8');
console.log('Profiles: ' + languages.length + ', modes: ' + MODES.length + ', sample parity SHA-256: ' + digest.digest('hex'));
