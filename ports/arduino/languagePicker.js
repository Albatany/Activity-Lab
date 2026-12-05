'use strict';

const vscode = require('vscode');
const catalog = require('./languages.json');
const { MODES, resolveModes } = require('./modes');

const modes = resolveModes(MODES, catalog);
const byName = new Map(catalog.map(profile => [profile.label.toLowerCase(), profile]));
const presetsKey = 'languagePresets';
let lastSelection;

function rememberSelection(choice) {
  if (choice?.remember) lastSelection = choice.languages.slice();
}

function manualSelection(languages) {
  return {
    languages,
    mode: languages.length === 1 ? 'Single language' : 'Multiple languages',
    shuffle: languages.length > 1,
    remember: true
  };
}

function getPresets(state) {
  const stored = state.get(presetsKey, []);
  return Array.isArray(stored) ? stored : [];
}

async function pickManual(state) {
  const last = new Set(lastSelection);
  const options = catalog.map(profile => ({
    label: profile.label,
    description: profile.category,
    detail: profile.ext,
    picked: last.has(profile),
    profile
  }));
  let picked = await vscode.window.showQuickPick(options, {
    title: 'Pick Languages', placeHolder: 'Select one or more profiles, then press Enter',
    canPickMany: true, matchOnDescription: true, matchOnDetail: true
  });
  // Older plugin bridges may return one item even when canPickMany is set.
  if (picked && !Array.isArray(picked)) {
    const selected = new Set(last);
    const toggle = profile => selected.has(profile) ? selected.delete(profile) : selected.add(profile);
    toggle(picked.profile);
    for (;;) {
      const continueItem = { label: '$(check) Continue', description: `${selected.size} selected` };
      const item = await vscode.window.showQuickPick([continueItem, ...options.map(option => ({
        ...option, label: `${selected.has(option.profile) ? '$(check) ' : ''}${option.label}`
      }))], { title: 'Pick Languages', placeHolder: 'Toggle languages, then choose Continue' });
      if (!item) return null;
      if (!item.profile) break;
      toggle(item.profile);
    }
    picked = options.filter(item => selected.has(item.profile));
  }
  if (!picked?.length) return null;
  const languages = picked.map(item => item.profile);
  const saveChoice = await vscode.window.showQuickPick([
    { label: '$(play) Use Once', description: 'Keep this selection in this window', save: false },
    { label: '$(bookmark) Save Preset', description: 'Name this selection and keep it across restarts', save: true }
  ], { title: 'Language selection', placeHolder: 'Choose how to keep these languages' });
  if (!saveChoice) return null;
  if (saveChoice.save) {
    const validateName = value => {
      const name = value.trim();
      if (!name) return 'Enter a preset name.';
      if (getPresets(state).some(p => typeof p?.name === 'string' && p.name.trim().toLowerCase() === name.toLowerCase())) {
        return 'A preset already has that name.';
      }
    };
    const value = await vscode.window.showInputBox({
      title: 'Save Preset', prompt: 'Enter a name for this language selection', validateInput: validateName
    });
    if (!value || validateName(value)) return null;
    const preset = { name: value.trim(), languages: languages.map(profile => profile.label) };
    await state.update(presetsKey, [...getPresets(state), preset]);
  }
  return manualSelection(languages);
}

async function pickPreset(state) {
  const options = getPresets(state)
    .filter(p => typeof p?.name === 'string' && Array.isArray(p.languages))
    .map(preset => ({ label: preset.name, detail: preset.languages.join(', '), preset }));
  if (!options.length) {
    void vscode.window.showInformationMessage('Save a selection from Pick Languages to create your first preset.');
    return null;
  }
  const picked = await vscode.window.showQuickPick(options, {
    title: 'Saved Presets', placeHolder: 'Choose a named selection', matchOnDetail: true
  });
  if (!picked) return null;
  const action = await vscode.window.showQuickPick(['Use Preset', 'Delete Preset'], { title: picked.label });
  if (action === 'Delete Preset') {
    const confirm = await vscode.window.showWarningMessage(`Delete the preset “${picked.label}”?`, { modal: true }, 'Delete');
    if (confirm === 'Delete') await state.update(presetsKey, getPresets(state).filter(p => p?.name !== picked.label));
    return null;
  }
  if (action !== 'Use Preset') return null;
  const profiles = picked.preset.languages.map(label => typeof label === 'string' && byName.get(label.toLowerCase()));
  if (!profiles.length || profiles.some(profile => !profile)) {
    void vscode.window.showWarningMessage('This preset contains a profile that is no longer available. Pick Languages to create a new selection.');
    return null;
  }
  const languages = [...new Set(profiles)];
  return { languages, mode: picked.label, shuffle: languages.length > 1 };
}

async function pickMode() {
  const options = [];
  for (const category of new Set(modes.map(mode => mode.category))) {
    options.push({ label: category, kind: vscode.QuickPickItemKind.Separator });
    for (const mode of modes.filter(item => item.category === category)) {
      options.push({
        label: `$(${mode.icon}) ${mode.title}`, description: mode.profiles.map(p => p.label).join(', '),
        detail: mode.summary, mode
      });
    }
  }
  const picked = await vscode.window.showQuickPick(options, {
    title: 'Professional Modes', placeHolder: 'Find a role or language', matchOnDescription: true, matchOnDetail: true
  });
  return picked?.mode ? { languages: picked.mode.profiles, mode: picked.mode.title, shuffle: false } : null;
}

async function pickLanguages(state) {
  const sources = [
    { label: '$(list-selection) Pick Languages', description: `${catalog.length} local profiles`, source: 'manual' },
    { label: '$(bookmark) Saved Presets', description: 'Open a named language selection', source: 'saved' },
    { label: '$(briefcase) Professional Modes', description: `${modes.length} roles`, source: 'mode' }
  ];
  if (lastSelection) sources.unshift({
    label: '$(history) Use Last Selection', description: lastSelection.map(p => p.label).join(', '), source: 'last'
  });
  const source = await vscode.window.showQuickPick(sources, { title: 'Activity Lab', placeHolder: 'Choose your languages' });
  switch (source?.source) {
    case 'manual': return pickManual(state);
    case 'saved': return pickPreset(state);
    case 'mode': return pickMode();
    case 'last': return manualSelection(lastSelection.slice());
    default: return null;
  }
}

module.exports = { pickLanguages, rememberSelection };
