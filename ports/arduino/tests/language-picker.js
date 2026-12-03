'use strict';

const assert = require('node:assert/strict');
const Module = require('node:module');
const catalog = require('../languages.json');
const { MODES } = require('../modes');

const answers = [];
const notices = [];
const window = {
  async showQuickPick(items, options) {
    assert.ok(answers.length, `Unexpected picker: ${options.title}`);
    return answers.shift()(items, options);
  },
  async showInputBox(options) {
    assert.ok(answers.length, `Unexpected input: ${options.title}`);
    return answers.shift()(options);
  },
  async showWarningMessage(message, ...options) {
    notices.push(message);
    if (options.length) return answers.shift()(message, options);
  },
  async showInformationMessage(message) { notices.push(message); }
};

function loadPicker() {
  const original = Module._load;
  Module._load = function (name, ...args) {
    return name === 'vscode' ? { window, QuickPickItemKind: { Separator: -1 } } : original.call(this, name, ...args);
  };
  try {
    delete require.cache[require.resolve('../languagePicker')];
    return require('../languagePicker');
  } finally {
    Module._load = original;
  }
}

function choose(label) {
  return items => {
    const item = items.find(value => (value.label || value).replace(/^\$\([^)]+\) /, '') === label);
    assert.ok(item, `Missing option: ${label}`);
    return item;
  };
}

async function run() {
  const state = new Map([['languagePresets', [{ name: 'Web', languages: ['HTML', 'CSS'] }]]]);
  state.update = async (key, value) => state.set(key, value);
  let picker = loadPicker();

  answers.push(choose('Professional Modes'), items => {
    assert.equal(items.filter(item => item.mode).length, MODES.length);
    assert.ok(items.filter(item => item.mode).every(item => item.label.startsWith('$(')));
    return choose('Frontend Engineer')(items);
  });
  const role = await picker.pickLanguages(state);
  assert.equal(role.shuffle, false);
  assert.deepEqual(role.languages.map(p => p.label), MODES.find(m => m.title === role.mode).languages);

  answers.push(choose('Pick Languages'), (items, options) => {
    assert.equal(options.canPickMany, true);
    assert.equal(items.length, catalog.length);
    return [choose('Python')(items), choose('JavaScript')(items)];
  }, choose('Use Once'));
  const once = await picker.pickLanguages(state);
  assert.equal(once.shuffle, true);
  assert.equal(state.get('languagePresets').length, 1);
  answers.push(items => {
    assert.ok(items.every(item => item.source !== 'last'));
    return undefined;
  });
  assert.equal(await picker.pickLanguages(state), null);
  picker.rememberSelection(once);

  answers.push(choose('Use Last Selection'));
  assert.deepEqual(await picker.pickLanguages(state), once);
  answers.push(choose('Pick Languages'), items => {
    assert.deepEqual(items.filter(item => item.picked).map(item => item.label).sort(), ['JavaScript', 'Python']);
    return [choose('Go')(items)];
  }, choose('Save Preset'), input => {
    assert.ok(input.validateInput('   '));
    assert.ok(input.validateInput('  weB '));
    assert.equal(input.validateInput('Solo'), undefined);
    return ' Solo ';
  });
  const solo = await picker.pickLanguages(state);
  assert.equal(solo.shuffle, false);
  assert.deepEqual(state.get('languagePresets')[1], { name: 'Solo', languages: ['Go'] });
  picker.rememberSelection(solo);

  picker = loadPicker();
  answers.push(items => {
    assert.ok(items.every(item => item.source !== 'last'));
    return choose('Saved Presets')(items);
  }, choose('Web'), choose('Use Preset'));
  const migrated = await picker.pickLanguages(state);
  assert.deepEqual(migrated.languages.map(p => p.label), ['HTML', 'CSS']);
  assert.equal(migrated.shuffle, true);
  answers.push(choose('Saved Presets'), choose('Solo'), choose('Use Preset'));
  assert.deepEqual((await picker.pickLanguages(state)).languages.map(p => p.label), ['Go']);

  for (const confirm of [undefined, 'Delete']) {
    answers.push(choose('Saved Presets'), choose('Solo'), choose('Delete Preset'), () => confirm);
    assert.equal(await picker.pickLanguages(state), null);
    assert.equal(state.get('languagePresets').some(preset => preset.name === 'Solo'), confirm !== 'Delete');
  }
  state.set('languagePresets', [{ name: 'Legacy', languages: ['Unknown profile'] }]);
  answers.push(choose('Saved Presets'), choose('Legacy'), choose('Use Preset'));
  assert.equal(await picker.pickLanguages(state), null);
  assert.match(notices.at(-1), /no longer available/);

  answers.push(choose('Pick Languages'), () => []);
  assert.equal(await picker.pickLanguages(state), null);
  answers.push(choose('Pick Languages'), choose('C++'), choose('Python'), choose('Continue'), choose('Use Once'));
  const singleItemBridge = await picker.pickLanguages(state);
  assert.deepEqual(singleItemBridge.languages.map(p => p.label).sort(), ['C++', 'Python']);
  assert.equal(answers.length, 0);
  console.log('Language picker passed.');
}

run().catch(error => { console.error(error); process.exitCode = 1; });
