'use strict';
const assert = require('node:assert/strict');
const languages = require('../languages.json');
const { MODES, resolveModes } = require('../modes');
const { buildFileName } = require('../fileNaming');

assert.equal(languages.length, 141);
assert.equal(new Set(languages.map(l => l.label)).size, languages.length);
const modes = resolveModes(MODES, languages);
assert.equal(modes.length, 44);
for (const mode of modes) assert(mode.profiles.length >= 5, mode.title);
const reserved = new Set();
for (const profile of languages) assert(buildFileName(profile, reserved).endsWith(profile.ext));
assert.equal(reserved.size, languages.length);
assert.throws(() => buildFileName({ ext: '../file' }, reserved));

const { recordFor, recordSize, isJson } = require('../snippets');
const { Script } = require('node:vm');
const originalRandom = Math.random;
try {
  for (const language of languages) {
    const variants = [];
    for (const fraction of [0, 0.45, 0.96]) {
      Math.random = () => fraction;
      const record = recordFor(language, 7);
      variants.push(JSON.stringify(record));
      if (isJson(language)) assert.equal(typeof record.label, 'string');
      else {
        assert(!record.startsWith('# ') || !record.includes(' sample 7 ('), language.label);
        if (language.id === 'javascript') new Script(record);
      }
      for (const budget of [1, 2, 3, 4, 8]) {
        const sample = recordFor(language, 7, budget);
        if (!isJson(language) && language.label !== 'Whitespace') assert.ok(sample.trim(), language.label);
        const rows = recordSize(language, sample);
        assert(rows >= 1 && rows <= budget, language.label);
      }
    }
    assert(new Set(variants).size > 1, language.label);
  }
} finally {
  Math.random = originalRandom;
}
console.log('PASS: native sample variants and edit budgets for every built-in profile.');
