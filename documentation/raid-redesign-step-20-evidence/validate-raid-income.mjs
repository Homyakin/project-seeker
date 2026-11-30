#!/usr/bin/env node
// Independent reader: no game classes, battle execution, database, or source edits.
// Run from any directory: node validate-raid-income.mjs [INPUT_DIR] [NEW_REPORT_JSON]
import assert from 'node:assert/strict';
import { createReadStream } from 'node:fs';
import { readFile, writeFile } from 'node:fs/promises';
import { createHash } from 'node:crypto';
import { createGunzip } from 'node:zlib';
import { createInterface } from 'node:readline';
import { dirname, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const repo = resolve(dirname(fileURLToPath(import.meta.url)), '../..');
const evidence = resolve(repo, 'documentation/raid-redesign-step-20-evidence');
const input = resolve(repo, process.argv[2] ?? relative(repo, resolve(evidence, 'raid-income')));
const output = resolve(repo, process.argv[3] ?? relative(repo, resolve(evidence, 'raid-income-validation.json')));
assert(process.argv.length <= 4, 'Expected [INPUT_DIR] [NEW_REPORT_JSON]');
const first = 'documentation/raid-redesign-step-17-2-evidence/final';
const zombie = 'documentation/raid-redesign-step-17-2-evidence/zombie-retry';
const raids = ['WOLFPACK', 'ZOMBIE_HORDE', 'MYCONID_COLONY', 'MAGGEESE_FLOCK'];
const tiers = ['BEGINNER', 'MID', 'STRONG'];
const sizes = [1, 2, 3, 7, 8, 10, 11, 13, 14, 15, 30];
const corrections = { WOLFPACK: .75, ZOMBIE_HORDE: .76, MYCONID_COLONY: .82, MAGGEESE_FLOCK: .725 };
const files = ['protocol.json', 'completion.json', 'battles.jsonl', 'battles.jsonl.gz'];
const readJson = async path => JSON.parse(await readFile(path, 'utf8'));
const display = path => relative(repo, path);
const serial = value => JSON.stringify(canonical(value));
function canonical(value, key = '') {
  if (Array.isArray(value)) {
    const result = value.map(item => canonical(item));
    // The frozen studies explicitly treat these two arrays as semantic sets.
    return ['slots', 'availableOnSlots'].includes(key)
      ? result.sort((a, b) => serial(a).localeCompare(serial(b))) : result;
  }
  if (value && typeof value === 'object') return Object.fromEntries(
    Object.keys(value).sort().map(k => [k, canonical(value[k], k)]));
  return value;
}
function same(actual, expected, label) {
  assert.equal(serial(actual), serial(expected), label);
}
function integer(value, label, minimum = 0) {
  assert(Number.isSafeInteger(value) && value >= minimum, `${label}: expected safe integer >= ${minimum}`);
  return value;
}
async function digest(stream) {
  const hash = createHash('sha256');
  for await (const part of stream) hash.update(part);
  return hash.digest('hex');
}
const sha = path => digest(createReadStream(path));
async function* rows(path, compressed = path.endsWith('.gz')) {
  const source = createReadStream(path);
  const stream = compressed ? source.pipe(createGunzip()) : source;
  if (compressed) source.on('error', error => stream.destroy(error));
  const lines = createInterface({ input: stream, crlfDelay: Infinity });
  let number = 0;
  for await (const line of lines) {
    ++number;
    assert(line.trim(), `${display(path)}:${number}: blank row`);
    let row;
    try { row = JSON.parse(line); } catch (error) {
      throw new Error(`${display(path)}:${number}: invalid JSON`, { cause: error });
    }
    yield { row, number };
  }
}
const cellKey = cell => `${cell.encounter}/${cell.tier}/${cell.size}`;
const referenceKey = (run, caseId, reverse) => `${run}/${caseId}/${reverse}`;
const rowKey = row => `${row.caseId}/${row.reverse}`;
function validateCell(cell, label) {
  assert.equal(cell.mode, 'RAID', `${label}: mode`);
  assert.equal(cell.style, 'MAIN', `${label}: style`);
  assert.equal(cell.raidLevel, 10, `${label}: level`);
  assert.equal(cell.effects, false, `${label}: effects`);
  assert(raids.includes(cell.encounter) && tiers.includes(cell.tier) && sizes.includes(cell.size), `${label}: matrix`);
}
function reward(win, damage) {
  // Java Math.round is floor(x + .5) here because all tested rewards are nonnegative.
  const bonus = Math.max(0, Math.log(damage / 10) / Math.log(1.1) - 43);
  return win ? Math.floor(10 + bonus + .5) : 10;
}
function statistics(values) {
  if (!values.length) return { count: 0, sum: 0, mean: null, min: null, median: null, p95: null, max: null };
  const sorted = [...values].sort((a, b) => a - b);
  const sum = values.reduce((a, b) => a + b, 0);
  return { count: values.length, sum, mean: sum / values.length, min: sorted[0],
    median: sorted.length % 2 ? sorted[(sorted.length - 1) / 2]
      : (sorted[sorted.length / 2 - 1] + sorted[sorted.length / 2]) / 2,
    p95: sorted[Math.ceil(sorted.length * .95) - 1], max: sorted.at(-1) };
}

const protocol = await readJson(resolve(input, files[0]));
const completion = await readJson(resolve(input, files[1]));
assert.equal(protocol.purpose, 'PERSONAL_REWARD_ACCOUNTING_NOT_COMBAT_OR_PRICE_CALIBRATION');
assert.equal(completion.purpose, 'ACTUAL_PERSONAL_REWARD_INPUTS_FROM_REPEATED_ACCEPTED_BATTLES_NOT_NEW_WINRATE_SAMPLE');
for (const meta of [protocol, completion]) {
  assert.equal(meta.conditionCount, 132);
  assert.equal(meta.battleCount, 264);
}
assert.equal(protocol.catalog, 'SCALING_V5');
assert.equal(protocol.skills, 'SCALING_SKILLS_V3');
assert.equal(protocol.tempo, 'ACCELERATED_V1');
assert.equal(protocol.roundLimit, 2000);
assert.equal(protocol.pair, 0);
same(protocol.reverseOrders, [false, true], 'Protocol reverse orders');
same(protocol.productionCorrections, corrections, 'Protocol production corrections');
same(Object.keys(protocol.referenceRuns).sort(), [first, zombie].sort(), 'Frozen reference directories');
const hashes = Object.fromEntries(await Promise.all(files.map(async file => [file, await sha(resolve(input, file))])));
assert.equal(completion.protocolSha256, hashes['protocol.json'], 'Completion protocol binding');
assert.equal(completion.rawSha256, hashes['battles.jsonl'], 'Completion raw binding');
assert.equal(completion.compressedSha256, hashes['battles.jsonl.gz'], 'Completion compressed binding');
const uncompressedDigest = await digest(createReadStream(resolve(input, 'battles.jsonl.gz')).pipe(createGunzip()));
assert.equal(uncompressedDigest, hashes['battles.jsonl'], 'Plain and compressed raw data must be byte-identical');

// Bind only the new explicitly declared sources to the current tree. Historical
// source fingerprints belong to their archived inputs, not to today's files.
const expectedSourcePaths = [
  'game/src/test/java/ru/homyakin/seeker/game/battle/Step20RaidIncomeStudy.java',
  'game/src/test/java/ru/homyakin/seeker/game/battle/Step20RaidIncomeStudyTest.java',
  'game/src/test/java/ru/homyakin/seeker/game/battle/PveAdaptationStudy.java',
  'game/src/test/java/ru/homyakin/seeker/game/battle/Step172RaidCalibrationStudy.java',
  'game/src/test/java/ru/homyakin/seeker/game/battle/Step172ZombieConfirmationStudy.java',
  'game/src/main/java/ru/homyakin/seeker/game/battle/Battle.java',
  'game/src/main/java/ru/homyakin/seeker/game/battle/BattlePersonageStats.java',
  'game/src/main/java/ru/homyakin/seeker/game/event/raid/processing/RaidRewardGenerator.java',
];
same(Object.keys(protocol.sourceSha256).sort(), [...expectedSourcePaths].sort(), 'Bounded new source list');
for (const path of expectedSourcePaths) assert.equal(await sha(resolve(repo, path)), protocol.sourceSha256[path], path);

const oldProtocols = new Map();
for (const run of [first, zombie]) {
  const bound = protocol.referenceRuns[run];
  assert.equal(await sha(resolve(repo, run, 'protocol.json')), bound.protocolSha256, `${run}: protocol hash`);
  assert.equal(await sha(resolve(repo, run, 'battles.jsonl.gz')), bound.rawSha256, `${run}: raw hash`);
  oldProtocols.set(run, await readJson(resolve(repo, run, 'protocol.json')));
}

const expectedSamples = [];
for (const raid of raids) {
  const run = raid === 'ZOMBIE_HORDE' ? zombie : first;
  const old = oldProtocols.get(run);
  const source = old.cases.map(entry => entry.sample)
    .filter(sample => sample.family === 'A_MAIN' && sample.cell.encounter === raid);
  assert.equal(source.length, 33, `${raid}: frozen MAIN conditions`);
  for (const sample of source) expectedSamples.push({
    caseId: expectedSamples.length + 1, cell: sample.cell, members: sample.members,
    generationSeed: old.generationRoot + sample.seedGroup * 1000,
    battleSeed: old.battleRoot + sample.seedGroup * 1000,
    referenceCaseId: sample.caseId, referenceRun: run,
  });
}
same(protocol.samples, expectedSamples, 'All and only the frozen accepted MAIN pair-zero conditions');
const conditions = new Map();
for (const sample of protocol.samples) {
  validateCell(sample.cell, `Sample ${sample.caseId}`);
  assert.equal(sample.members.length, sample.cell.size);
  const key = cellKey(sample.cell);
  assert(!conditions.has(key), `Duplicate condition ${key}`);
  conditions.set(key, sample);
}
for (const raid of raids) for (const tier of tiers) for (const size of sizes) {
  assert(conditions.has(`${raid}/${tier}/${size}`), 'Missing Cartesian matrix condition');
}

const newRows = new Map();
const byReference = new Map();
const personalFields = ['initialHealth', 'remainHealth', 'normalDamageDealt', 'critDamageDealt',
  'skillDamageDealt', 'damageBlocked', 'damageDodged', 'normalAttackCount', 'turnsCount'];
let personalCount = 0;
for await (const { row, number } of rows(resolve(input, 'battles.jsonl'))) {
  const label = `New row ${number}`;
  const sample = protocol.samples[row.caseId - 1];
  assert(sample, `${label}: unknown case`);
  assert.equal(row.caseId, sample.caseId);
  validateCell(row.cell, label);
  same(row.cell, sample.cell, `${label}: saved cell`);
  for (const field of ['referenceRun', 'referenceCaseId', 'generationSeed', 'battleSeed']) {
    same(row[field], sample[field], `${label}: ${field}`);
  }
  assert.equal(row.pair, 0);
  assert.equal(typeof row.reverse, 'boolean');
  assert.equal(row.actualGoldBonusPercentSum, 0);
  assert(['WIN', 'LOSS'].includes(row.outcome), `${label}: completed battle outcome`);
  integer(row.rounds, `${label}: rounds`, 1);
  assert(row.rounds <= 2000);
  assert.equal(row.initState.tempoVersion, 'ACCELERATED_V1');
  assert.equal(row.generationDiagnostics.assessmentVersion, 'EQUIPMENT_POWER_SUM_V1');
  assert.equal(row.generationDiagnostics.parameters.encounterCorrection, corrections[row.cell.encounter]);
  assert.equal(row.generationDiagnostics.parameters.powerBonus, 1 + .14);
  for (const field of ['actionSha256', 'traceSha256']) assert.match(row[field], /^[a-f0-9]{64}$/);
  assert.equal(row.personal.length, sample.cell.size);
  const ids = new Set();
  let teamMoney = 0;
  for (const [index, person] of row.personal.entries()) {
    const memberLabel = `${label}: person ${index}`;
    assert.equal(person.memberIndex, index, memberLabel);
    assert.equal(person.build, sample.members[index].build, `${memberLabel}: build`);
    assert(!ids.has(person.id), `${memberLabel}: duplicate actor`);
    ids.add(person.id);
    const init = row.initState.personagesById[person.id];
    assert(init, `${memberLabel}: missing initial actor`);
    assert.equal(init.firstTeam, row.reverse, `${memberLabel}: player side`);
    for (const field of personalFields) integer(person.stats[field], `${memberLabel}: ${field}`);
    assert.equal(person.stats.initialHealth, init.health, `${memberLabel}: initial health`);
    assert(person.stats.remainHealth <= person.stats.initialHealth, `${memberLabel}: remaining health`);
    const dealt = person.stats.normalDamageDealt + person.stats.critDamageDealt + person.stats.skillDamageDealt;
    const taken = person.stats.damageBlocked + person.stats.damageDodged;
    const damage = dealt + taken;
    integer(damage, `${memberLabel}: computed reward input`);
    assert.equal(person.damageDealt, dealt, `${memberLabel}: dealt`);
    assert.equal(person.damageTaken, taken, `${memberLabel}: historical taken metric`);
    assert.equal(person.damageDealtAndTaken, damage, `${memberLabel}: reward input`);
    assert.equal(person.actualReward, reward(row.outcome === 'WIN', damage), `${memberLabel}: actual gold`);
    assert.equal(person.exhaustedReward, 0, `${memberLabel}: exhausted gold`);
    assert.equal(person.counterfactualSameStatsOnly.winReward, reward(true, damage), `${memberLabel}: conditional win`);
    assert.equal(person.counterfactualSameStatsOnly.lossReward, 10, `${memberLabel}: conditional loss`);
    assert(person.counterfactualSameStatsOnly.winReward >= 10, `${memberLabel}: same-stats dominance`);
    teamMoney += person.actualReward;
    ++personalCount;
  }
  const playerIds = Object.values(row.initState.personagesById)
    .filter(person => person.firstTeam === row.reverse).map(person => person.id).sort();
  same([...ids].sort(), playerIds, `${label}: every actual player accounted for`);
  const survivors = row.personal.filter(person => person.stats.remainHealth > 0).length;
  assert.equal(survivors > 0, row.outcome === 'WIN', `${label}: actual player survival and outcome`);
  assert.equal(row.actualTeamMoney, teamMoney, `${label}: actual team gold`);
  assert(!newRows.has(rowKey(row)), `${label}: duplicate new context`);
  newRows.set(rowKey(row), row);
  const oldKey = referenceKey(row.referenceRun, row.referenceCaseId, row.reverse);
  assert(!byReference.has(oldKey), `${label}: duplicate old context`);
  byReference.set(oldKey, row);
}
assert.equal(newRows.size, 264);
assert.equal(personalCount, 2736);
for (const sample of protocol.samples) for (const reverse of [false, true]) {
  assert(newRows.has(`${sample.caseId}/${reverse}`), 'Missing paired order');
}

const referenceChecks = [];
const sharedFields = ['cell', 'pair', 'reverse', 'generationSeed', 'battleSeed', 'postGenerationRandomDraw',
  'playerGenerationGauges', 'enemyGenerationGauges', 'calibration', 'generationDiagnostics',
  'outcome', 'rounds', 'initState', 'actionSha256', 'traceSha256'];
for (const run of [first, zombie]) {
  let total = 0;
  let matched = 0;
  const seen = new Set();
  for await (const { row: old, number } of rows(resolve(repo, run, 'battles.jsonl.gz'))) {
    ++total;
    const key = referenceKey(run, old.caseId, old.reverse);
    const current = byReference.get(key);
    if (old.pair !== 0 || !current) continue;
    assert(!seen.has(key), `${run}:${number}: duplicate selected old context`);
    seen.add(key);
    assert.equal(old.family, 'A_MAIN');
    assert.equal(old.phase, 'FINAL');
    assert.equal(old.variant, 'BASE');
    assert.equal(old.catalog, 'SCALING_V5');
    assert.equal(old.playerSkills, 'SCALING_SKILLS_V3');
    assert.equal(old.npcSkills, 'SCALING_SKILLS_V3');
    assert.equal(old.tempo, 'ACCELERATED_V1');
    assert.equal(old.roundLimit, 2000);
    assert.equal(old.effectiveEncounterCorrection, corrections[current.cell.encounter]);
    for (const field of sharedFields) same(current[field], old[field], `${run}:${number}: ${field}`);
    const statsSum = field => current.personal.reduce((sum, person) => sum + person.stats[field], 0);
    same(old.playerTotals, {
      survivors: current.personal.filter(person => person.stats.remainHealth > 0).length,
      initialHealth: statsSum('initialHealth'), remainHealth: statsSum('remainHealth'),
      normalAttacksHit: statsSum('normalAttackCount'), normalDamage: statsSum('normalDamageDealt'),
      critDamage: statsSum('critDamageDealt'), skillDamage: statsSum('skillDamageDealt'), turns: statsSum('turnsCount'),
    }, `${run}:${number}: full saved player aggregate from newly collected personal stats`);
    assert.equal(old.enemyTotals.survivors > 0, current.outcome === 'LOSS', `${run}:${number}: enemy survival`);
    ++matched;
  }
  assert.equal(total, run === first ? 23600 : 5900, `${run}: complete frozen raw row count`);
  assert.equal(matched, run === first ? 198 : 66, `${run}: selected matches`);
  referenceChecks.push({ directory: run, streamedRows: total, matchedRows: matched,
    protocolSha256: protocol.referenceRuns[run].protocolSha256, rawSha256: protocol.referenceRuns[run].rawSha256 });
}

function summarize(selected) {
  const people = selected.flatMap(row => row.personal.map(person => ({ ...person, outcome: row.outcome })));
  const pairs = new Map();
  for (const row of selected) {
    if (!pairs.has(row.caseId)) pairs.set(row.caseId, []);
    pairs.get(row.caseId).push(row);
  }
  const pairOutcomes = { bothWin: 0, split: 0, bothLoss: 0 };
  for (const pair of pairs.values()) {
    assert.equal(pair.length, 2);
    const wins = pair.filter(row => row.outcome === 'WIN').length;
    ++pairOutcomes[wins === 2 ? 'bothWin' : wins === 1 ? 'split' : 'bothLoss'];
  }
  const wins = selected.filter(row => row.outcome === 'WIN').length;
  return {
    conditions: pairs.size, dependentMirrorPairs: pairs.size, battleContexts: selected.length,
    personalAppearances: people.length, observedWins: wins, observedLosses: selected.length - wins,
    descriptiveWinShare: wins / selected.length, pairOutcomes,
    actualTeamGoldPerBattle: statistics(selected.map(row => row.actualTeamMoney)),
    actualPersonalGoldPooledAppearances: statistics(people.map(person => person.actualReward)),
    equalContextMeanPersonalGold: statistics(selected.map(row => row.actualTeamMoney / row.personal.length)),
    actualGoldAmongWinningPersonalAppearances: statistics(people.filter(person => person.outcome === 'WIN')
      .map(person => person.actualReward)),
    actualGoldAmongLosingPersonalAppearances: statistics(people.filter(person => person.outcome === 'LOSS')
      .map(person => person.actualReward)),
    historicalDamageRewardInput: statistics(people.map(person => person.damageDealtAndTaken)),
    exhaustedGold: statistics(people.map(person => person.exhaustedReward)),
    conditionalSameStatsWinGoldNotAlternativeBattles: statistics(people
      .map(person => person.counterfactualSameStatsOnly.winReward)),
  };
}
const all = [...newRows.values()];
const byRaid = Object.fromEntries(raids.map(raid => [raid,
  summarize(all.filter(row => row.cell.encounter === raid))]));
const byRaidAndTier = Object.fromEntries(raids.flatMap(raid => tiers.map(tier => [`${raid}/${tier}`,
  summarize(all.filter(row => row.cell.encounter === raid && row.cell.tier === tier))])));
const byRaidAndSize = Object.fromEntries(raids.flatMap(raid => sizes.map(size => [`${raid}/${size}`,
  summarize(all.filter(row => row.cell.encounter === raid && row.cell.size === size))])));
const byCell = Object.fromEntries([...conditions.keys()].map(key => [key,
  summarize(all.filter(row => cellKey(row.cell) === key))]));
const report = {
  status: 'PASS', purpose: 'INDEPENDENT_PERSONAL_REWARD_READER_NOT_NEW_BALANCE_ACCEPTANCE',
  inputs: { directory: display(input), hashes, compressedUnpackedSha256: uncompressedDigest,
    boundedCurrentSourceCount: expectedSourcePaths.length },
  checks: { conditions: conditions.size, actualBattlesMatchedToFrozenReferences: newRows.size,
    independentNewWinrateSamples: 0, dependentMirrorPairs: 132, personalAppearances: personalCount,
    rawAndCompressedIdentical: true, completeCartesianMatrix: true, sourceFilesBound: true,
    allPersonalRewardInputsRecomputed: true, actualAndConditionalRewardsRecomputed: true,
    exhaustedRewardsAllZero: true, oldAggregateStatsMatchNewPersonalStats: true,
    referenceChecks, sharedFieldsCompared: sharedFields },
  formula: { loss: '10', exhausted: '0', bonusPercent: 0,
    win: 'floor(10 + max(0, log(D/10)/log(1.1) - 43) + 0.5)',
    D: 'normalDamageDealt + critDamageDealt + skillDamageDealt + damageBlocked + damageDodged',
    takenMetric: 'Historical pre-mitigation incoming attack accounting, not actual health lost.' },
  scope: [
    'All 132 accepted MAIN L10 conditions, first pair zero, both team orders; Zombie uses accepted retry.',
    '264 repeated contexts in 132 dependent mirror pairs are not fresh independent winrate observations.',
    'No random selection over the live population, no confidence interval or population income estimate.',
    'Every tier and size has equal context count; pooled personal means weight larger teams more heavily.',
    'Conditional WIN and LOSS reuse the same stats to check the formula, not simulate alternative outcomes.',
    'No database reward issuance, item or contraband generation, seasonal writes, prices, or calendar play model.',
    'Old source fingerprints are not checked against current source files; reference artifacts are hash-bound.',
    'Current source binding is only the eight protocol-declared files, not a full transitive environment proof.',
  ],
  overall: summarize(all), byRaid, byRaidAndTier, byRaidAndSize, byCell,
};
await writeFile(output, `${JSON.stringify(report, null, 2)}\n`, { flag: 'wx' });
console.log(JSON.stringify({ status: report.status, report: display(output), checks: report.checks,
  byRaid: Object.fromEntries(raids.map(raid => [raid, {
    battleContexts: byRaid[raid].battleContexts, actualPersonalGoldPooledAppearances:
      byRaid[raid].actualPersonalGoldPooledAppearances,
    equalContextMeanPersonalGold: byRaid[raid].equalContextMeanPersonalGold,
  }])) }, null, 2));
