// Preserved first attempt: too-strict metadata equality across different saved baselines.
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';

const output = process.argv[2];
assert(output && process.argv.length === 3 && !fs.existsSync(output));
const hash = file => crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex');
const previous = 'documentation/raid-redesign-step-19-3-evidence/historical-compatibility.json';
const current = 'documentation/raid-redesign-step-19-5-evidence/historical-compatibility.json';
const archive = 'documentation/raid-redesign-step-19-2-evidence/baseline-classes-v2.tar.gz';
assert.equal(hash(archive), '231753ee41f1b1a355e733ab5cbde5d4a17d99a94b6fabe037e8b454fc688a29');
const old = JSON.parse(fs.readFileSync(previous)), now = JSON.parse(fs.readFileSync(current));
assert.deepEqual(now, old, 'Every full snapshot, diagnostic, basis and metadata field');
assert.equal(now.checks, 192); assert.equal(now.legalInputChecks, 120); assert.equal(now.normalizationChecks, 72);
for (const row of now.comparisons) assert.equal(row.baselineSha256, row.currentSha256);
const report = {purpose: 'STEP_19_5_EXACT_HISTORICAL_GENERATION_REGRESSION', passes: true,
  checks: now.checks, legalInputChecks: now.legalInputChecks, normalizationChecks: now.normalizationChecks,
  historicalSnapshotSha256: hash(previous), currentSnapshotSha256: hash(current),
  baselineArchiveSha256: hash(archive), caveat: 'Exact saved snapshot reproduction, not battles or a service/DB check'};
fs.writeFileSync(output, JSON.stringify(report, null, 2) + '\n', {flag: 'wx'});
console.log(JSON.stringify(report));
