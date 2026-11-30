// Read-only, independent regression reader. Run from the repository root.
// node compare-confirm.mjs NEW_RUN --inputs-only NEW_REPORT
// node compare-confirm.mjs NEW_RUN NEW_REPLAY NEW_REPORT
// This is not a new independent balance sample, a service-path check, or a DB check.
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import readline from 'node:readline';
import zlib from 'node:zlib';

const [run, replay, output, ...extra] = process.argv.slice(2);
assert(run && replay && output && extra.length === 0, 'Expected NEW_RUN REPLAY_OR_--inputs-only NEW_REPORT');
assert(!fs.existsSync(output), 'Report must be new');
const inputsOnly = replay === '--inputs-only';
const frozen = 'documentation/raid-redesign-step-19-3-evidence/confirm';
const frozenReplay = 'documentation/raid-redesign-step-19-3-evidence/confirm-replay/battles.jsonl.gz';
assert.notEqual(path.resolve(run), path.resolve(frozen), 'Do not write into the historical run');
const hash = file => crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex');
const json = file => JSON.parse(fs.readFileSync(file, 'utf8'));
const stable = value => Array.isArray(value) ? value.map(stable) : value && typeof value === 'object'
  ? Object.fromEntries(Object.keys(value).sort().map(key => [key, stable(value[key])])) : value;
const same = (a, b, label) => assert.deepEqual(stable(a), stable(b), label);
const omit = (object, keys) => Object.fromEntries(Object.entries(object).filter(([key]) => !keys.includes(key)));
const frozenBindings = {
  'protocol.json': '9eaa31a6abbd09908bf54abf1ee22d5ed2a3feefdc93f7973bd974b2ab334bbe',
  'battles.jsonl.gz': '008ec116af5a34dd2cf45cfddaace47ecf3da6c69f91254771aef99ce428e363',
  'summary.json': '6a25f43a029ec306aa0a83197a19203688440e243b0760a468f5f4e6bb314454',
};
for (const [file, expected] of Object.entries(frozenBindings))
  assert.equal(hash(path.join(frozen, file)), expected, 'Immutable historical ' + file);
assert.equal(hash(frozenReplay), 'fb4d2fb9ef9c29f0be6f787c5e0fdb63ae93d07019b17988c8989d75c88350aa');
const oldProtocol = json(path.join(frozen, 'protocol.json'));
const protocol = json(path.join(run, 'protocol.json'));
const oldSummary = json(path.join(frozen, 'summary.json'));
assert.equal(oldSummary.protocolSha256, frozenBindings['protocol.json']);
assert.equal(oldSummary.rawSha256, frozenBindings['battles.jsonl.gz']);
same(omit(protocol, ['publicSourceSha256']), omit(oldProtocol, ['publicSourceSha256']),
  'Every protocol field except the explicitly disclosed source changes is preserved');
same(Object.keys(protocol.publicSourceSha256).sort(), Object.keys(oldProtocol.publicSourceSha256).sort(),
  'No missing or additional historical public input');
const permittedChangedSource = 'game/src/main/java/ru/homyakin/seeker/game/event/anomaly/action/AnomalyBattleService.java';
const sourceChanges = [];
for (const [file, expected] of Object.entries(protocol.publicSourceSha256)) {
  assert.equal(hash(file), expected, 'Current public source is frozen: ' + file);
  const old = oldProtocol.publicSourceSha256[file];
  if (old !== expected) sourceChanges.push({file, historicalSha256: old, currentSha256: expected});
}
same(sourceChanges, [{file: permittedChangedSource,
  historicalSha256: '1d2c46f156367ef8112b4eca134ca2a1bab2d7ee69e7724a03867b4fc9541362',
  currentSha256: '38492b1c33f7e9d53744a7e381fe31e386e80d294242d4bfeb44c23158981d67'}],
  'Only the accepted 19.4 transaction/guard service change is allowed');
for (const [file, expected] of Object.entries(protocol.currentClassSha256ByPath))
  assert.equal(hash(path.join('game/target/classes', file)), expected, 'Actual compiled generator family');
for (const [ratio, classes] of Object.entries(protocol.candidateClassSha256ByRatio))
  for (const [file, expected] of Object.entries(classes))
    assert.equal(hash(path.join(protocol.candidateRootPath, 'ratio-' + ratio, file)), expected, 'Frozen candidate class');
assert.equal(hash(protocol.selectionJsonPath), protocol.selectionJsonSha256);
assert.equal(hash(path.join(protocol.candidateRootPath, 'metadata.json')), protocol.candidateMetadataSha256);

const templates = ['ASH_WIND', 'SHADOW_NEEDLES', 'IRON_PHALANX', 'CRYSTAL_STORM'];
const tiers = ['BEGINNER', 'MID', 'STRONG'];
const samples = new Map();
for (let index = 0; index < 72; index++) {
  const caseId = index + 1, size = 3 + index % 3;
  const family = index < 36 ? 'A_MAIN' : index < 60 ? 'C_DIRECTIONS' : 'D_DEFAULTS';
  const template = templates[index < 36 ? Math.floor(index / 9)
    : index < 60 ? Math.floor((index - 36) / 6) : Math.floor((index - 60) / 3)];
  const style = index < 36 ? 'MAIN' : index < 60
    ? ['RITUAL', 'COMMAND_CUIRASS'][Math.floor((index - 36) % 6 / 3)] : 'FULL_DEFAULTS';
  const tier = index < 36 ? tiers[Math.floor(index % 9 / 3)] : index < 60 ? 'MID' : 'BEGINNER';
  const expected = {caseId, family, pairs: 80,
    cell: {effects: false, encounter: template, mode: 'ANOMALY_SAFE', raidLevel: 0, size, style, tier}};
  const actual = protocol.cases[index];
  same(omit(actual.sample, ['members']), expected, 'Independent 72-case definition ' + caseId);
  assert.equal(actual.sample.members.length, size);
  assert.equal(actual.seeds.length, 80);
  for (let pair = 0; pair < 80; pair++) same(actual.seeds[pair], {
    pair, generationSeed: 20261204000000 + caseId * 1000 + pair,
    battleSeed: 30261204000000 + caseId * 1000 + pair, expectedEnemyCount: size,
  }, 'Independent seed definition');
  samples.set(caseId, expected);
}
same(protocol.ratios, ['0.92', '1.10']);
assert.equal(protocol.attemptedBattles, 23040);
assert.equal(protocol.independentLogicalPairs, 5760);
assert.equal(protocol.productionCandidateFullSnapshotComparisons, 5760);
assert.equal(protocol.preBattleGenerationCount, 11520);
const report = {
  purpose: inputsOnly ? 'STEP_19_5_REGRESSION_INPUTS_NO_BATTLES' : 'STEP_19_5_EXACT_CONFIRMED_BATTLE_REGRESSION',
  interpretation: 'Reproduction on final code, not a new independent balance sample; no service or DB inference',
  passes: true, checkedPublicSources: Object.keys(protocol.publicSourceSha256).length,
  sourceChanges, protocolSha256: hash(path.join(run, 'protocol.json')),
  comparatorSha256: hash('documentation/raid-redesign-step-19-5-evidence/compare-confirm.mjs'),
  frozenBindings, plannedBattles: 23040, logicalCases: 72, plannedExactReplays: 144,
};

async function* rows(file) {
  const stream = fs.createReadStream(file).pipe(zlib.createGunzip());
  const lines = readline.createInterface({input: stream, crlfDelay: Infinity});
  for await (const line of lines) {
    assert(line.length > 0, 'No blank rows');
    yield JSON.parse(line);
  }
}
const key = row => `${row.caseId}:${row.ratio}:${row.pair}:${row.reverse}`;
const selectedForReplay = row => row.pair === 0 && (row.family === 'A_MAIN' && row.cell.tier === 'MID'
  || row.cell.style === 'COMMAND_CUIRASS' || row.family === 'D_DEFAULTS');
const counts = new Map(), seen = new Set(), selected = new Map();
const count = (key, row) => {
  const value = counts.get(key) ?? {battles: 0, wins: 0, losses: 0, draws: 0, timeouts: 0, rounds: 0, maxRounds: 0};
  value.battles++;
  value[{WIN: 'wins', LOSS: 'losses', DRAW: 'draws', TIMEOUT: 'timeouts'}[row.outcome]]++;
  if (row.outcome !== 'TIMEOUT') { value.rounds += row.rounds; value.maxRounds = Math.max(value.maxRounds, row.rounds); }
  counts.set(key, value);
};
if (!inputsOnly) {
  const oldRows = rows(path.join(frozen, 'battles.jsonl.gz'))[Symbol.asyncIterator]();
  let index = 0;
  for await (const row of rows(path.join(run, 'battles.jsonl.gz'))) {
    const previous = await oldRows.next();
    assert(!previous.done, 'No extra current row');
    same(row, previous.value, 'Every JSON field of historical/current battle ' + index);
    const caseId = Math.floor(index / 320) + 1, pair = Math.floor(index % 320 / 4);
    const ratio = index % 4 < 2 ? '0.92' : '1.10', reverse = index % 2 === 1;
    const sample = samples.get(caseId);
    assert(sample, 'Only registered cases');
    same({caseId: row.caseId, logicalCaseId: row.logicalCaseId, family: row.family, cell: row.cell,
      phase: row.phase, pair: row.pair, ratio: row.ratio, reverse: row.reverse},
    {caseId, logicalCaseId: caseId, family: sample.family, cell: sample.cell,
      phase: 'CONFIRM', pair, ratio, reverse}, 'Independent row ordering/matrix');
    assert.equal(row.generationSeed, 20261204000000 + caseId * 1000 + pair);
    assert.equal(row.battleSeed, 30261204000000 + caseId * 1000 + pair);
    assert.equal(row.enemyCount, sample.cell.size);
    same([row.catalog, row.playerSkills, row.npcSkills, row.tempo, row.roundLimit, row.calibrationMetric],
      ['SCALING_V5', 'SCALING_SKILLS_V3', 'SCALING_SKILLS_V3', 'ACCELERATED_V1', 2000, 'LEGACY_SUM_V1']);
    assert(['WIN', 'LOSS', 'DRAW', 'TIMEOUT'].includes(row.outcome));
    assert(!seen.has(key(row)), 'Unique complete battle context'); seen.add(key(row));
    const hasLogs = Object.hasOwn(row, 'actionLog') && Object.hasOwn(row, 'traceEvents');
    assert.equal(hasLogs, selectedForReplay(row), 'Predetermined full-log selection');
    if (hasLogs) selected.set(key(row), row);
    for (const cut of ['family:' + row.family, 'template:' + row.cell.encounter, 'size:' + row.cell.size,
      'family-template:' + row.family + ':' + row.cell.encounter, 'all']) count(row.ratio + ':' + cut, row);
    index++;
  }
  assert((await oldRows.next()).done, 'No missing historical row');
  assert.equal(index, 23040); assert.equal(seen.size, 23040); assert.equal(selected.size, 144);
  const replaySeen = new Set(), oldReplays = rows(frozenReplay)[Symbol.asyncIterator]();
  for await (const row of rows(path.join(replay, 'battles.jsonl.gz'))) {
    const previous = await oldReplays.next();
    assert(!previous.done);
    same(row, previous.value, 'Every JSON field of historical/current full replay');
    assert(selected.has(key(row)), 'Replay belongs to preselected current full log');
    assert(!replaySeen.has(key(row)), 'No duplicate replay'); replaySeen.add(key(row));
    same(row, selected.get(key(row)), 'Every current original/replay JSON field, including full action and trace logs');
  }
  assert((await oldReplays.next()).done); assert.equal(replaySeen.size, 144);
  const summary = json(path.join(run, 'summary.json'));
  assert.equal(summary.protocolSha256, report.protocolSha256);
  assert.equal(summary.rawSha256, hash(path.join(run, 'battles.jsonl.gz')));
  same(omit(summary, ['protocolSha256', 'rawSha256']), omit(oldSummary, ['protocolSha256', 'rawSha256']),
    'Entire summary except independently verified new artifact bindings');
  Object.assign(report, {exactWholeJsonBattleRows: index, exactWholeJsonReplays: replaySeen.size,
    exactSummaryCases: summary.cases.length, exactSummaryComparisons: summary.comparisons.length,
    rawSha256: summary.rawSha256, summarySha256: hash(path.join(run, 'summary.json')),
    replaySha256: hash(path.join(replay, 'battles.jsonl.gz')),
    independentlyRecountedCuts: Object.fromEntries([...counts].map(([cut, value]) => [cut, {...value,
      winFraction: value.wins / value.battles, meanRounds: value.rounds / (value.battles - value.timeouts)}])),
  });
  for (const ratio of protocol.ratios) {
    assert.equal(counts.get(ratio + ':all').timeouts, 0); assert.equal(counts.get(ratio + ':all').draws, 0);
    assert.equal(counts.get(ratio + ':family:A_MAIN').battles, 5760);
  }
  assert.equal(counts.get('1.10:family:A_MAIN').wins, 4544);
  assert.equal(counts.get('0.92:family:A_MAIN').wins, 5531);
}
fs.writeFileSync(output, JSON.stringify(report, null, 2) + '\n', {flag: 'wx'});
console.log(JSON.stringify({output, purpose: report.purpose, passes: true,
  exactWholeJsonBattleRows: report.exactWholeJsonBattleRows, exactWholeJsonReplays: report.exactWholeJsonReplays}));
