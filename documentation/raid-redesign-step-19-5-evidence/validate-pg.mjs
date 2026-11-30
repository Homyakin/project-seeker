import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import {fileURLToPath} from 'node:url';

const dir = path.dirname(fileURLToPath(import.meta.url));
const read = file => fs.readFileSync(path.join(dir, file), 'utf8').trim().split('\n').map(JSON.parse);
const counts = rows => Object.fromEntries([...new Set(rows.map(row => row.scenario))].sort()
  .map(scenario => [scenario, rows.filter(row => row.scenario === scenario).length]));
const hash = file => crypto.createHash('sha256').update(fs.readFileSync(path.join(dir, file))).digest('hex');
const templates = ['ASH_WIND', 'SHADOW_NEEDLES', 'IRON_PHALANX', 'CRYSTAL_STORM'];
const versions = ['LEGACY_SKILLS_V1', 'SCALING_SKILLS_V1', 'SCALING_SKILLS_V2', 'SCALING_SKILLS_V3'];
const compatibility = {};
for (const file of ['compatibility-v2.jsonl', 'compatibility-clean.jsonl']) {
  const rows = read(file);
  assert.equal(rows.length, 21);
  assert.deepEqual(counts(rows), {database: 1, 'current-lifecycle': 8, 'historical-formula': 8,
    'historical-json-defaults': 2, 'historical-json-source': 2});
  const seen = new Set();
  let wins = 0, losses = 0, maxRounds = 0;
  for (const {scenario, details: d} of rows) {
    if (scenario === 'database') {
      assert.equal(d.database, 'seeker_anomaly_195');
      continue;
    }
    if (scenario === 'historical-json-defaults') {
      assert.equal(d.unchanged, true);
      assert(!Object.hasOwn(d.init, 'tempoVersion'));
      for (const p of Object.values(d.init.personagesById))
        for (const skill of p.skills) assert(!Object.hasOwn(skill, 'formulaVersion'));
      continue;
    }
    const key = `${scenario}:${d.route}:${d.version}:${d.template}`;
    assert(!seen.has(key)); seen.add(key);
    assert(versions.includes(d.version)); assert(templates.includes(d.template));
    assert.equal(d.size, d.route === 'SAFE' ? 3 : 5);
    assert(d.rounds > 0 && d.rounds < 200);
    assert.equal(typeof d.victory, 'boolean');
    d.victory ? wins++ : losses++; maxRounds = Math.max(maxRounds, d.rounds);
    assert.equal(d.init.tempoVersion, versions.indexOf(d.version) >= 2 ? 'ACCELERATED_V1' : 'BASELINE_V1');
    const people = Object.values(d.init.personagesById), players = people.filter(p => !p.firstTeam);
    const enemies = people.filter(p => p.firstTeam);
    assert.equal(players.length, d.size); assert.equal(enemies.length, d.size);
    assert(d.log.events.length > 0);
    assert.equal(Object.keys(d.stats).length, people.length);
    for (const person of people) {
      assert.equal(d.stats[person.id].initialHealth, person.health);
      person.skills.forEach(skill => assert.equal(skill.formulaVersion, d.version));
    }
    const playersAlive = players.some(p => d.stats[p.id].remainHealth > 0);
    const enemiesAlive = enemies.some(p => d.stats[p.id].remainHealth > 0);
    assert.notEqual(playersAlive, enemiesAlive, 'Actual battle has exactly one surviving side');
    assert.equal(d.victory, playersAlive, 'Recorded victory agrees with real remaining health');
    for (const player of players) {
      assert.equal(d.init.lines[player.lineIndex].position, 'BACK');
      assert.equal(player.targetingTactic, 'EXECUTIONER');
      assert(!player.items.some(item => item.code === 'sword'));
      const bow = player.items.find(item => item.code === 'bow');
      assert(bow); assert.equal(bow.rarity, 'LEGENDARY'); assert.equal(bow.skill, 'BERSERK');
      assert.equal(player.skills.find(skill => skill.code === 'BERSERK').points, 8);
    }
    if (scenario === 'current-lifecycle') assert.equal(d.version, 'SCALING_SKILLS_V3');
  }
  for (const route of ['SAFE', 'FALLBACK']) {
    for (const template of templates) assert(seen.has(`current-lifecycle:${route}:SCALING_SKILLS_V3:${template}`));
    for (const version of versions) assert(seen.has(`historical-formula:${route}:${version}:ASH_WIND`));
  }
  assert.equal(wins + losses, 18);
  compatibility[file] = {rows: rows.length, actualBattles: 18, wins, losses, maxRounds, sha256: hash(file)};
}

const completion = read('completion-clean.jsonl');
assert.equal(completion.length, 89);
completion.forEach(row => assert.equal(row.stage, 'FINAL'));
const reference = JSON.parse(fs.readFileSync(path.join(dir, '../raid-redesign-step-19-4-evidence/validation-clean.json')));
assert.deepEqual(counts(completion), reference.finalScenarios);
const faults = completion.filter(row => row.scenario === 'fault-restart');
assert.equal(faults.length, 20);
assert.equal(new Set(faults.map(row => `${row.details.route}:${row.details.fault}`)).size, 20);
for (const {details: d} of faults) {
  assert.deepEqual(d.before, d.afterFailure);
  assert.equal(d.retry, 'PveBattleFinished');
  assert.equal(d.afterRetry.log.length, 1); assert.equal(d.afterRetry.results.length, 3);
  assert.equal(JSON.parse(d.afterRetry.event[0]).status_id, 3);
  const [money, shards] = d.route === 'SAFE' ? [10, 2] : [20, 5];
  for (const person of d.afterRetry.personages.map(JSON.parse)) {
    assert.equal(person.money, 200 + money); assert.equal(person.storm_shards, 7 + shards);
  }
}
for (const {scenario, details: d} of completion) {
  if (['phase-rollback', 'mid-transition-fault', 'ready-mid-transition-fault'].includes(scenario))
    assert.deepEqual(d.before, d.afterFailure);
  if (['stale-final', 'stale-deadline', 'empty-filtered-fallback'].includes(scenario))
    assert.deepEqual(d.before, d.after);
  if (scenario === 'stale-phase') assert.deepEqual(d.afterFirst, d.afterSecond);
  if (['concurrent', 'accepted-expiry-concurrency'].includes(scenario))
    assert.equal(d.secondWaitedOnDatabaseRowLock, true);
}
const result = {status: 'PASS', compatibility,
  repeatedCompletion: {rows: completion.length, scenarios: counts(completion),
    fullRollbackAndRestartCases: faults.length, sha256: hash('completion-clean.jsonl')},
  limits: ['The 18 authentic service battles are functional checks, not a population win-rate sample.',
    'Wallet and stored-JSON round-trip assertions run through real DAOs in JUnit; JSONL is supplementary.',
    'Historical JSON is a representative old shape, not a production-database copy.']};
fs.writeFileSync(path.join(dir, 'postgres-validation.json'), JSON.stringify(result, null, 2) + '\n');
console.log(JSON.stringify(result, null, 2));
