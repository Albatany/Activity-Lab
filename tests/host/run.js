'use strict';

const fs = require('node:fs/promises');
const os = require('node:os');
const path = require('node:path');
const { runTests } = require('@vscode/test-electron');

async function main() {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), 'activity-lab-vscode-'));
  const workspace = path.join(root, 'workspace');
  try {
    await fs.mkdir(workspace);
    await runTests({
      extensionDevelopmentPath: path.resolve(__dirname, '../..'),
      extensionTestsPath: path.join(__dirname, 'smoke.js'),
      launchArgs: [
        workspace, '--disable-extensions', '--disable-workspace-trust',
        '--skip-welcome', '--skip-release-notes',
        '--user-data-dir=' + path.join(root, 'profile'),
        '--extensions-dir=' + path.join(root, 'extensions')
      ]
    });
  } finally {
    await fs.rm(root, { recursive: true, force: true, maxRetries: 4 });
  }
}

main().catch(error => {
  console.error(error);
  process.exitCode = 1;
});
