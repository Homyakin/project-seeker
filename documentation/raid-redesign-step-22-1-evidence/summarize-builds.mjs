// Read existing build outputs/configuration only; does not start the application or change settings.
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';

const directory = 'documentation/raid-redesign-step-22-1-evidence';
const sha = file => crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex');
const gameLog = fs.readFileSync(directory + '/game-clean-package.log', 'utf8');
const backendLog = fs.readFileSync(directory + '/backend-clean-package.log', 'utf8');
assert(gameLog.includes('BUILD SUCCESS') && gameLog.includes('You have 0 Checkstyle violations.'));
assert(backendLog.includes('BUILD SUCCESS') && backendLog.includes('No tests to run.'));
const counts = {tests: 0, failures: 0, errors: 0, skipped: 0};
const suites = [];
const reasons = {};
for (const file of fs.readdirSync('game/target/surefire-reports').filter(file => /^TEST-.+\.xml$/.test(file))) {
  const xml = fs.readFileSync('game/target/surefire-reports/' + file, 'utf8');
  const header = /<testsuite\s[^>]+>/.exec(xml)?.[0];
  assert(header);
  const suite = {file};
  for (const key of Object.keys(counts)) {
    const value = new RegExp('\\b' + key + '="(\\d+)"').exec(header)?.[1];
    assert(value !== undefined);
    suite[key] = Number(value);
    counts[key] += Number(value);
  }
  suites.push(suite);
  for (const [, reason] of xml.matchAll(/<skipped message="([^"]*)"/g)) reasons[reason] = (reasons[reason] ?? 0) + 1;
}
assert.deepEqual(counts, {tests: 2206, failures: 0, errors: 0, skipped: 59});
assert(gameLog.includes('Tests run: 2206, Failures: 0, Errors: 0, Skipped: 59'));
const propertiesFile = 'game/src/main/resources/application.properties';
const text = fs.readFileSync(propertiesFile, 'utf8');
const property = name => {
  const prefix = 'homyakin.seeker.' + name + '=';
  const line = text.split(/\r?\n/).find(line => line.startsWith(prefix));
  return line?.slice(prefix.length);
};
const defaults = Object.fromEntries(['equipment-release.catalog-version', 'equipment-release.activate-on-startup',
  'player-combat.version', 'player-combat.tempo-version', 'init-game-data.type'].map(name => [name, property(name)]));
assert.equal(defaults['equipment-release.catalog-version'], 'SCALING_V1');
assert.equal(defaults['equipment-release.activate-on-startup'], 'false');
assert.equal(defaults['player-combat.version'], 'LEGACY_SKILLS_V1');
assert.equal(defaults['player-combat.tempo-version'], 'BASELINE_V1');
assert.equal(defaults['init-game-data.type'], 'TEST');
assert.equal(property('power-display.version'), undefined);
const displayFile = 'game/src/main/java/ru/homyakin/seeker/game/personage/power/PowerDisplayService.java';
assert(fs.readFileSync(displayFile, 'utf8').includes('${homyakin.seeker.power-display.version:LEGACY_V1}'));
defaults['power-display.version'] = 'LEGACY_V1 (Java default; property absent)';
const artifactFiles = ['game/target/project-seeker-1.2.jar',
  'website-backend/target/project-seeker-website-backend-1.0.jar'];
const compatibilitySuites = ['WorldRaidPersonageSkillCompatibilityTest', 'VersionedSkillIntegrationTest',
  'BattleTempoTest', 'PlayerCombatConfigTest', 'WorldRaidBattleSimulatorTest'];
const report = {
  status: 'PASS', scope: 'Builds and existing coverage only; no live activation or new balance sample',
  game: {counts, successful: counts.tests - counts.skipped, suites: suites.length, skipReasons: reasons,
    selectedExistingCompatibilitySuites: suites.filter(suite => compatibilitySuites.some(name =>
      suite.file.endsWith('.' + name + '.xml'))), logSha256: sha(directory + '/game-clean-package.log')},
  backend: {buildSuccess: true, testsPresent: false, logSha256: sha(directory + '/backend-clean-package.log')},
  repositoryDefaults: defaults, publicPropertiesSha256: sha(propertiesFile), displaySourceSha256: sha(displayFile),
  artifacts: artifactFiles.map(file => ({file, bytes: fs.statSync(file).size, sha256: sha(file)})),
  limits: ['Database-conditional suites skipped without test DB settings',
    'World-raid simulator remains disabled; generic mixed-version coverage is not a full V5/V3 world-command run',
    'Repository defaults do not establish actual live environment overrides or active DB catalog'],
};
fs.writeFileSync(directory + '/build-summary.json', JSON.stringify(report, null, 2) + '\n', {flag: 'wx'});
console.log(JSON.stringify({status: report.status, game: counts, backendBuild: 'SUCCESS', defaults}));
