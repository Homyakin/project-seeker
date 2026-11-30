// Run from the repository root. Reads frozen public inputs and previous artifacts only.
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import {execFileSync, spawnSync} from 'node:child_process';

const root = process.cwd();
const directory = 'documentation/raid-redesign-step-19-5-evidence';
const sha = file => crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex');
const entries = file => fs.readFileSync(file, 'utf8').trim().split('\n').map(line => {
  const match = /^([a-f0-9]{64})\s+\*?(.+)$/.exec(line);
  assert(match, 'Valid manifest entry: ' + line);
  return {expected: match[1], file: match[2]};
});
const prior = JSON.parse(fs.readFileSync('documentation/raid-redesign-step-19-4-evidence/previous-artifacts-validation.json'));
const manifests = [...prior.manifests.map(value => value.manifest),
  'documentation/raid-redesign-step-19-4-evidence/artifacts.sha256'];
assert.equal(new Set(manifests).size, 17);
const unique = new Map();
const checked = manifests.map(manifest => {
  const list = entries(manifest);
  for (const {expected, file} of list) {
    // Older manifests use local names; newer ones explicitly start at documentation/.
    // Existence cannot choose the base: README.md also exists at the repository root.
    const resolved = file.startsWith('documentation/') ? path.resolve(file) : path.resolve(path.dirname(manifest), file);
    assert(resolved.startsWith(root + path.sep), 'Artifact is inside the repository');
    assert.equal(sha(resolved), expected, 'Unchanged frozen artifact: ' + resolved);
    const relative = path.relative(root, resolved);
    if (unique.has(relative)) assert.equal(unique.get(relative), expected);
    unique.set(relative, expected);
  }
  return {manifest, files: list.length, sha256: sha(manifest)};
});
assert.equal(unique.size, 887);
const inputs = entries(directory + '/inputs.sha256');
assert.equal(inputs.length, 1569);
assert.equal(new Set(inputs.map(value => value.file)).size, 1569);
for (const {expected, file} of inputs) assert.equal(sha(file), expected, 'Current frozen input: ' + file);
const archive = directory + '/input-sources.tar.gz';
const members = execFileSync('tar', ['-tzf', archive], {encoding: 'utf8'}).trim().split('\n');
assert.deepEqual([...members].sort(), inputs.map(value => value.file).sort(), 'Exactly the public input list');
for (const member of members) assert(!path.isAbsolute(member) && !member.split('/').includes('..'));
const extraction = fs.mkdtempSync(path.join(os.tmpdir(), 'seeker-anomaly-195-input-audit.'));
execFileSync('tar', ['-xzf', path.resolve(archive), '-C', extraction]);
for (const {expected, file} of inputs)
  assert.equal(sha(path.join(extraction, file)), expected, 'Frozen archived input: ' + file);
const sourceDiff = spawnSync('git', ['diff', '--quiet', '--', 'game/src/main']);
assert.equal(sourceDiff.status, 0, 'No production source/resource changes');
const unrelated = 'game/src/test/java/ru/homyakin/seeker/infrastructure/lock/InMemoryLockServiceTest.java';
assert.equal(sha(unrelated), '735bf00bd5488b9e6742201941f3802078512fd708a71b553b44e72d172f7d0a');
const report = {
  status: 'PASS',
  interpretation: 'Old artifact manifests bind old bytes; historical source manifests are not checked against current code.',
  previousArtifacts: {manifests: checked.length, uniqueFiles: unique.size,
    bytes: [...unique.keys()].reduce((total, file) => total + fs.statSync(file).size, 0), checked},
  currentInputs: {files: inputs.length, manifestSha256: sha(directory + '/inputs.sha256'),
    archiveSha256: sha(archive), exactArchiveMemberAndByteMatch: true, extraction},
  productionChanges: false,
  unrelatedTest: {file: unrelated, sha256: sha(unrelated), unchanged: true},
};
fs.writeFileSync(directory + '/integrity-validation.json', JSON.stringify(report, null, 2) + '\n', {flag: 'wx'});
process.stdout.write(JSON.stringify(report, null, 2) + '\n');
