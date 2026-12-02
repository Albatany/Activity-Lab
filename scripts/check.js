'use strict';

const fs = require('node:fs');
const path = require('node:path');
const { spawnSync } = require('node:child_process');

const root = path.resolve(__dirname, '..');
const syntax = process.argv[2] === 'syntax';
const dirs = syntax ? ['.', 'scripts', 'tests', 'tests/host'] : ['tests'];
let count = 0;
for (const dir of dirs) {
  const files = fs.readdirSync(path.join(root, dir))
    .filter(name => name.endsWith('.js') && (syntax || !name.startsWith('_')))
    .sort();
  for (const file of files) {
    const relative = path.join(dir, file);
    const args = syntax ? ['--check', relative] : [relative];
    const result = spawnSync(process.execPath, args, { cwd: root, stdio: 'inherit' });
    if (result.error) throw result.error;
    if (result.status !== 0) process.exit(result.status ?? 1);
    count++;
  }
}
if (!count) throw new Error('No files found.');
console.log(`${syntax ? 'Syntax checked' : 'Passed'}: ${count} files.`);
