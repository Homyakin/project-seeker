// Exact saved snapshot comparison with explicit independent baseline-class bindings.
// The 19.3 confirmation used its ratio-0.92 candidate; 19.5 also checks the older
// pre-formation baseline from 19.2. Their class bytes differ, not their old-formula outputs.
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';

const output = process.argv[2];
assert(output && process.argv.length === 3 && !fs.existsSync(output));
const hash = file => crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex');
const json = file => JSON.parse(fs.readFileSync(file));
const previous = 'documentation/raid-redesign-step-19-3-evidence/historical-compatibility.json';
const current = 'documentation/raid-redesign-step-19-5-evidence/historical-compatibility.json';
const binding = json('documentation/raid-redesign-step-19-5-evidence/historical-baseline.json');
assert.equal(hash(binding.archivePath), '231753ee41f1b1a355e733ab5cbde5d4a17d99a94b6fabe037e8b454fc688a29');
assert.equal(hash(binding.archivePath), binding.archiveSha256);
const old = json(previous), now = json(current);
const classStem = 'ru/homyakin/seeker/game/event/anomaly/generator/AnomalySafePveGenerator';
const expectedBaseline = {
  [classStem + '.class']: '5684e14f91f33696f84e3cc10b01ec38f7c877f20f02b1ecd363157e7dfc4d33',
  [classStem + '$1.class']: '30952aff62ca91916671351a54e9d84051172e9531dd74efa686b36d3604ec56',
};
assert.deepEqual(now.baselineClassSha256ByPath, expectedBaseline);
assert.equal(now.baselineClassSha256, expectedBaseline[classStem + '.class']);
for (const [relative, expected] of Object.entries(expectedBaseline))
  assert.equal(hash(path.join(binding.freshExtractionDirectory, relative)), expected, 'Actual extracted baseline class');
for (const [relative, expected] of Object.entries(now.currentClassSha256ByPath))
  assert.equal(hash(path.join('game/target/classes', relative)), expected, 'Actual production class');
const omitBaselineMetadata = value => Object.fromEntries(Object.entries(value)
  .filter(([key]) => !['baselineClassSha256', 'baselineClassSha256ByPath'].includes(key)));
assert.deepEqual(omitBaselineMetadata(now), omitBaselineMetadata(old),
  'Every full snapshot/diagnostic/basis/hash and all metadata except explicitly bound baseline bytes');
assert.equal(now.checks, 192); assert.equal(now.legalInputChecks, 120); assert.equal(now.normalizationChecks, 72);
for (const row of now.comparisons) assert.equal(row.baselineSha256, row.currentSha256);
const report = {purpose: 'STEP_19_5_EXACT_HISTORICAL_GENERATION_REGRESSION', passes: true,
  checks: now.checks, legalInputChecks: now.legalInputChecks, normalizationChecks: now.normalizationChecks,
  historicalSnapshotSha256: hash(previous), currentSnapshotSha256: hash(current),
  baselineArchiveSha256: hash(binding.archivePath),
  historicalReferenceBaselineClassSha256ByPath: old.baselineClassSha256ByPath,
  actualBaselineClassSha256ByPath: now.baselineClassSha256ByPath,
  baselineDifference: '19.3 ratio-0.92 candidate versus independently extracted pre-formation 19.2 baseline; all 192 whole snapshots equal',
  caveat: 'Exact saved generation snapshot reproduction, not battles or a service/DB check'};
fs.writeFileSync(output, JSON.stringify(report, null, 2) + '\n', {flag: 'wx'});
console.log(JSON.stringify(report));
