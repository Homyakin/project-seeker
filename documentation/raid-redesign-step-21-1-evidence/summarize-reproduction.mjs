// Summarize the three targeted baseline tests; does not run any extra scenarios or database checks.
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';

const directory = 'documentation/raid-redesign-step-21-1-evidence';
const file = directory + '/reproduction-tests-v2.log';
const log = fs.readFileSync(file, 'utf8');
assert(log.includes('BUILD SUCCESS'));
assert(log.includes('Tests run: 3, Failures: 0, Errors: 0, Skipped: 0'));
assert(log.includes('You have 0 Checkstyle violations.'));
const observations = log.split('\n').filter(line => line.startsWith('raid-21.1 '))
  .map(line => JSON.parse(line.slice('raid-21.1 '.length)));
assert.equal(observations.length, 3);
const cases = new Map(observations.map(value => [value.scenario, value.snapshot]));
assert.equal(cases.size, 3);
for (const name of ['normal-completion', 'final-fresh-and-stale-replay-blocked']) {
  const value = cases.get(name);
  assert(value);
  assert.equal(value.status, 3);
  assert.deepEqual(value.money, [217, 217]);
  assert.equal(value.journal.length, 1);
  assert.equal(value.results.length, 2);
  assert.equal(value.raidLevel, 11);
  for (const row of value.results) assert.equal(JSON.parse(row).reward, 17);
}
const partial = cases.get('partial-completion-and-blocked-retry');
assert.equal(partial.status, 0);
assert.deepEqual([...partial.money].sort((a, b) => a - b), [200, 217]);
assert.equal(partial.journal.length, 1);
assert.deepEqual(partial.results, []);
assert.equal(partial.raidLevel, 10);
const result = {
  status: 'PASS', cases: observations,
  logSha256: crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex'),
  finding: 'Partial completion survives an exception; the existing journal PK blocks ordinary retry before any second payout.',
  limits: ['Three controlled service experiments, not a balance study or live incident',
    'Reward17, forced completion branch and no-drop fixture; persistence DAOs are real',
    'JUnit checks DuplicateKeyException and unchanged tracked snapshot fields after retry',
    'No overflow, new validation, concurrency, drop or notification scenarios executed'],
};
fs.writeFileSync(directory + '/observations.json', JSON.stringify(result, null, 2) + '\n', {flag: 'wx'});
console.log(JSON.stringify({status: 'PASS', scenarios: observations.map(value => value.scenario)}));
