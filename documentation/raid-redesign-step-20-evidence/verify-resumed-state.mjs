// Recheck saved bytes after resuming; does not rerun builds, battles or database tests.
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';

const directory = 'documentation/raid-redesign-step-20-evidence';
const sha = file => crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex');
const json = file => JSON.parse(fs.readFileSync(file, 'utf8'));
const saved = json(directory + '/integrity-validation.json');
assert.equal(saved.status, 'PASS');
let checked = 0;
const unique = new Set();
for (const {manifest, sha256} of saved.previous) {
  assert.equal(sha(manifest), sha256, 'Frozen manifest: ' + manifest);
  for (const line of fs.readFileSync(manifest, 'utf8').trim().split('\n')) {
    const [, expected, file] = /^([a-f0-9]{64})\s+\*?(.+)$/.exec(line);
    const resolved = /^(documentation|game)\//.test(file) ? file : path.join(path.dirname(manifest), file);
    assert.equal(sha(resolved), expected, 'Frozen artifact: ' + resolved);
    unique.add(resolved);
    checked++;
  }
}
assert.equal(saved.previous.length, 18);
assert.equal(unique.size, 939);
const inputs = fs.readFileSync(directory + '/inputs.sha256', 'utf8').trim().split('\n');
for (const line of inputs) {
  const [, expected, file] = /^([a-f0-9]{64})\s+(.+)$/.exec(line);
  assert.equal(sha(file), expected, 'Frozen current input: ' + file);
}
assert.equal(inputs.length, 1573);
assert.equal(sha(directory + '/input-sources.tar.gz'), saved.archiveSha256);
assert.equal(sha('game/src/test/java/ru/homyakin/seeker/infrastructure/lock/InMemoryLockServiceTest.java'),
  '735bf00bd5488b9e6742201941f3802078512fd708a71b553b44e72d172f7d0a');
assert.equal(sha(directory + '/economy.json'), sha(directory + '/economy-after-clean.json'));
assert.equal(json(directory + '/economy-after-clean-validation.json').status, 'PASS');
const suites = fs.readdirSync('game/target/surefire-reports').filter(file => /^TEST-.+\.xml$/.test(file));
const counts = {tests: 0, failures: 0, errors: 0, skipped: 0};
const skipReasons = {};
for (const file of suites) {
  const xml = fs.readFileSync(path.join('game/target/surefire-reports', file), 'utf8');
  const suite = /<testsuite\s[^>]+>/.exec(xml)?.[0];
  assert(suite, 'Surefire suite header');
  for (const key of Object.keys(counts)) {
    const value = new RegExp('\\b' + key + '="(\\d+)"').exec(suite)?.[1];
    assert(value !== undefined, 'Suite count: ' + key);
    counts[key] += Number(value);
  }
  for (const [, reason] of xml.matchAll(/<skipped message="([^"]*)"/g)) {
    skipReasons[reason] = (skipReasons[reason] ?? 0) + 1;
  }
}
assert.deepEqual(counts, {tests: 2203, failures: 0, errors: 0, skipped: 56});
const build = fs.readFileSync(directory + '/clean-package.log', 'utf8');
assert(build.includes('BUILD SUCCESS') && build.includes('You have 0 Checkstyle violations.'));
assert(build.includes('Finished at: 2026-11-22T14:24:14+03:00'));
const report = {
  status: 'PASS', checkedOnClientDate: '2026-11-30',
  scope: 'Revalidation of saved bytes and existing 2026-11-22 test results, not a new build or battle run',
  previousManifests: saved.previous.length, previousEntries: checked, previousUniqueFiles: unique.size,
  unchangedCurrentInputs: inputs.length, unchangedArchiveSha256: saved.archiveSha256,
  unrelatedTestUnchanged: true, economyReportsByteIdentical: true,
  economyReportSha256: sha(directory + '/economy.json'),
  sureFireXmlSuites: suites.length, savedCleanBuildCounts: counts, skipReasons,
};
fs.writeFileSync(directory + '/resumption-validation.json', JSON.stringify(report, null, 2) + '\n', {flag: 'wx'});
console.log(JSON.stringify(report, null, 2));
