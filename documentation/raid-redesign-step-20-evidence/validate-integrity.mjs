// Read-only public-input/archive and previous-evidence verification. Run at the repository root.
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';

const directory = 'documentation/raid-redesign-step-20-evidence';
const hash = bytes => crypto.createHash('sha256').update(bytes).digest('hex');
const sha = file => hash(fs.readFileSync(file));
const entries = file => fs.readFileSync(file, 'utf8').trim().split('\n').map(line => {
  const match = /^([a-f0-9]{64})\s+\*?(.+)$/.exec(line);
  assert(match, 'Manifest syntax');
  return {file: match[2], expected: match[1]};
});
const old = JSON.parse(fs.readFileSync('documentation/raid-redesign-step-19-4-evidence/previous-artifacts-validation.json'));
const manifests = [...old.manifests.map(value => value.manifest),
  'documentation/raid-redesign-step-19-4-evidence/artifacts.sha256',
  'documentation/raid-redesign-step-19-5-evidence/artifacts.sha256'];
assert.equal(new Set(manifests).size, 18);
const unique = new Map();
const previous = manifests.map(manifest => {
  const list = entries(manifest);
  for (const {file, expected} of list) {
    const resolved = /^(documentation|game)\//.test(file) ? file : path.join(path.dirname(manifest), file);
    assert.equal(sha(resolved), expected, 'Frozen artifact: ' + resolved);
    if (unique.has(resolved)) assert.equal(unique.get(resolved), expected);
    unique.set(resolved, expected);
  }
  return {manifest, entries: list.length, sha256: sha(manifest)};
});
assert.equal(unique.size, 939);
const inputs = entries(directory + '/inputs.sha256');
assert.equal(inputs.length, 1573);
const inputMap = new Map(inputs.map(value => [value.file, value.expected]));
assert.equal(inputMap.size, inputs.length);
for (const {file, expected} of inputs) assert.equal(sha(file), expected, 'Current input: ' + file);

// Parse regular GNU/ustar members without child processes, extraction or file-system writes.
const archive = directory + '/input-sources.tar.gz';
const bytes = zlib.gunzipSync(fs.readFileSync(archive));
const string = buffer => buffer.toString('utf8').replace(/\0.*$/s, '');
const members = new Map();
let offset = 0;
let longName;
while (offset + 512 <= bytes.length) {
  const header = bytes.subarray(offset, offset + 512);
  if (header.every(value => value === 0)) break;
  const expectedChecksum = Number.parseInt(string(header.subarray(148, 156)).trim(), 8);
  let checksum = 0;
  for (let index = 0; index < 512; index++) checksum += index >= 148 && index < 156 ? 32 : header[index];
  assert.equal(checksum, expectedChecksum, 'Valid tar header');
  const size = Number.parseInt(string(header.subarray(124, 136)).trim(), 8);
  assert(Number.isSafeInteger(size) && size >= 0);
  const content = bytes.subarray(offset + 512, offset + 512 + size);
  assert.equal(content.length, size);
  const type = String.fromCharCode(header[156]);
  let name = string(header.subarray(0, 100));
  if (string(header.subarray(257, 263)) === 'ustar') {
    const prefix = string(header.subarray(345, 500));
    if (prefix) name = prefix + '/' + name;
  }
  if (type === 'L') {
    longName = string(content);
  } else {
    assert(type === '0' || type === '\0', 'Only regular files and GNU long-name metadata');
    name = longName ?? name;
    longName = undefined;
    assert(!path.isAbsolute(name) && !name.split('/').includes('..'));
    assert(!members.has(name), 'Unique archive member');
    assert.equal(hash(content), inputMap.get(name), 'Exact archived input: ' + name);
    members.set(name, hash(content));
  }
  offset += 512 + Math.ceil(size / 512) * 512;
}
assert.equal(longName, undefined);
assert.deepEqual([...members.keys()].sort(), [...inputMap.keys()].sort());
const unrelated = 'game/src/test/java/ru/homyakin/seeker/infrastructure/lock/InMemoryLockServiceTest.java';
assert.equal(sha(unrelated), '735bf00bd5488b9e6742201941f3802078512fd708a71b553b44e72d172f7d0a');
const priorInputs = entries('documentation/raid-redesign-step-19-5-evidence/inputs.sha256');
for (const {file, expected} of priorInputs) assert.equal(sha(file), expected, 'Unchanged source from19.5: ' + file);
const report = {status: 'PASS', previousManifests: previous.length, previousUniqueFiles: unique.size,
  previous, currentInputs: inputs.length, unchangedPreviousInputs: priorInputs.length,
  archiveMembersAndBytesMatch: true, archiveSha256: sha(archive), unrelatedTestUnchanged: true,
  scope: 'Public repository files and frozen prior artifacts; not live DB or environment configuration'};
fs.writeFileSync(directory + '/integrity-validation.json', JSON.stringify(report, null, 2) + '\n', {flag: 'wx'});
console.log(JSON.stringify(report, null, 2));
