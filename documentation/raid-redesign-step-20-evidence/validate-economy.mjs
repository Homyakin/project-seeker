#!/usr/bin/env node
// Independent, read-only validator. No Java calculator output is used as an input to the arithmetic.
// Usage: node validate-economy.mjs [economy.json] [new-validation.json]
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const directory = dirname(fileURLToPath(import.meta.url));
const root = resolve(directory, '../..');
const reportPath = resolve(process.argv[2] ?? resolve(directory, 'economy.json'));
const validationPath = resolve(process.argv[3] ?? resolve(directory, 'economy-validation.json'));
assert.notEqual(reportPath, validationPath, 'The input report must not be the output');
const publicPropertiesPath = resolve(root, 'game/src/main/resources/application.properties');
const publicPropertiesText = readFileSync(publicPropertiesPath, 'utf8');
const reportBytes = readFileSync(reportPath);
const report = JSON.parse(reportBytes);
const hash = bytes => createHash('sha256').update(bytes).digest('hex');
const STORM = 'homyakin.seeker.item.storm-enhance.';
const SHOP = 'homyakin.seeker.shop.';
const ANOMALY_REWARD = 'homyakin.seeker.event.anomaly.reward.';
const selected = {};
for (const line of publicPropertiesText.split(/\r?\n/)) {
    if (/^\s*[#!]/.test(line) || /^\s*$/.test(line)) continue;
    const match = /^\s*([^\s=:]+)\s*[=:]\s*(.*?)\s*$/.exec(line);
    if (!match) continue;
    const [, key, value] = match;
    if (![STORM, SHOP, ANOMALY_REWARD].some(prefix => key.startsWith(prefix))) continue;
    // The current selected repository properties are simple ASCII numeric entries.
    // Fail rather than silently applying an incomplete Java-properties escape/continuation parser.
    assert(!/[\\]/.test(key + value), `Unsupported escaped selected property: ${key}`);
    assert(/^[\x20-\x7e]*$/.test(key + value), `Non-ASCII selected property: ${key}`);
    selected[key] = value;
}
assert(Object.keys(selected).length > 20, 'Repository property selection is unexpectedly empty');
assert.deepEqual(report.repositoryProperties, selected, 'Selected repository properties differ');
assert.equal(report.purpose, 'STEP_20_UNCHANGED_PRICES_NOT_LIVE_ECONOMY_OR_CALENDAR_FORECAST');
const decimal = key => {
    assert(Object.hasOwn(selected, key), `Missing property ${key}`);
    const result = Number(selected[key]);
    assert(Number.isFinite(result), `Non-finite property ${key}`);
    return result;
};
const integer = key => {
    assert(/^-?\d+$/.test(selected[key] ?? ''), `Not an integer property ${key}`);
    const result = Number(selected[key]);
    assert(Number.isSafeInteger(result), `Unsafe integer property ${key}`);
    return result;
};

const singleQuarters = {
    MAIN_HAND: 16, OFF_HAND: 5, BODY: 10, PANTS: 7, SHOES: 4, HELMET: 4, GLOVES: 4,
};
const slotOrder = Object.keys(singleQuarters);
const coefficientsPath = resolve(root,
    'game/src/main/java/ru/homyakin/seeker/game/item/storm/StormEnhanceSlotCoefficients.java');
const coefficientsBytes = readFileSync(coefficientsPath);
const sourceQuarters = Object.fromEntries([...coefficientsBytes.toString('utf8')
    .matchAll(/PersonageSlot\.([A-Z_]+),\s*(\d+)/g)].map(match => [match[1], Number(match[2])]));
assert.deepEqual(sourceQuarters, singleQuarters, 'Independent slot constants no longer match source');
const slotEnumPath = resolve(root,
    'game/src/main/java/ru/homyakin/seeker/game/personage/models/PersonageSlot.java');
const slotEnumBytes = readFileSync(slotEnumPath);
const sourceSlotOrder = [...slotEnumBytes.toString('utf8').matchAll(/^\s+([A-Z_]+)\(\d+,/gm)]
    .map(match => match[1]);
assert.deepEqual(sourceSlotOrder, slotOrder, 'Fingerprint enum order changed');
const groups = {
    ...singleQuarters,
    TWO_HANDED: singleQuarters.MAIN_HAND + singleQuarters.OFF_HAND,
    SYNTHETIC_ALL_SLOTS_FOR_NUMERIC_GUARD_ONLY: Object.values(singleQuarters).reduce((a, b) => a + b, 0),
};
const groupNames = Object.keys(groups).sort();
assert.equal(groupNames.length, 9);
const targets = [3, 6, 8, 10, 20];
const base = BigInt(integer(STORM + 'base-cost'));
const numerator = BigInt(integer(STORM + 'cost-multiplier-numerator'));
const denominator = BigInt(integer(STORM + 'cost-multiplier-denominator'));
assert.equal(base, 10n, 'This is an unchanged-price acceptance, not price retuning');
assert.equal(numerator, 5n);
assert.equal(denominator, 4n);
assert(base > 0n && numerator > denominator && denominator > 0n);
const price = (level, quarters) => {
    const num = base * BigInt(quarters) * numerator ** BigInt(level);
    const den = 4n * denominator ** BigInt(level);
    // Exact half-up rounding is applied to each actual paid attempt, not the final expectation.
    const rounded = (num * 2n + den) / (den * 2n);
    return rounded < 1n ? 1n : rounded;
};
let maximum = 0;
while (price(maximum, groups.SYNTHETIC_ALL_SLOTS_FOR_NUMERIC_GUARD_ONLY) <= 2147483647n) {
    maximum++;
    assert(maximum < 1000, 'Unexpected numeric domain; inspect the protocol before extending it');
}
assert.equal(maximum, 75);
assert.equal(report.maxPriceSupportedStateLevel, maximum);
assert.equal(report.priceDomain.length, maximum);

const baseSuccess = integer(STORM + 'base-success-percent');
const successMultiplier = decimal(STORM + 'success-multiplier');
const failurePeak = integer(STORM + 'failure-peak-level');
const failureBase = decimal(STORM + 'failure-base-weight');
const failureGrow = decimal(STORM + 'failure-grow-multiplier');
const failureDecay = decimal(STORM + 'failure-decay-multiplier');
const rollbackFrom = integer(STORM + 'rollback-from-level');
const rollbackBase = decimal(STORM + 'rollback-base-weight');
const rollbackGrow = decimal(STORM + 'rollback-grow-multiplier');
function probabilities(level) {
    const sw = baseSuccess * Math.pow(successMultiplier, level);
    const fw = level === 0 ? 0 : level <= failurePeak
        ? failureBase * Math.pow(failureGrow, level - 1)
        : failureBase * Math.pow(failureGrow, failurePeak - 1) * Math.pow(failureDecay, level - failurePeak);
    const rw = level < rollbackFrom ? 0 : rollbackBase * Math.pow(rollbackGrow, level - rollbackFrom);
    const total = sw + fw + rw;
    if (total <= 0) return { successPercent: 100, failurePercent: 0, rollbackPercent: 0 };
    let success = Math.round(100 * sw / total);
    let failure = Math.round(100 * fw / total);
    let rollback = 100 - success - failure;
    if (rollback < 0) {
        const over = -rollback;
        const fromFailure = Math.min(failure, over);
        failure -= fromFailure;
        success -= over - fromFailure;
        rollback = 0;
    }
    if (success < 1) {
        const need = 1 - success;
        success = 1;
        if (failure >= need) failure -= need;
        else {
            const fromFailure = failure;
            failure = 0;
            rollback = Math.max(0, rollback - (need - fromFailure));
        }
        rollback = 100 - success - failure;
    }
    assert(success >= 1 && failure >= 0 && rollback >= 0);
    assert.equal(success + failure + rollback, 100);
    return { successPercent: success, failurePercent: failure, rollbackPercent: rollback };
}
let pricesVerified = 0;
for (let level = 0; level < maximum; level++) {
    const row = report.priceDomain[level];
    assert.equal(row.currentLevel, level);
    assert.deepEqual(row.probabilities, probabilities(level), `Probabilities at +${level}`);
    assert.deepEqual(Object.keys(row.costs).sort(), groupNames, `Cost groups at +${level}`);
    for (const group of groupNames) {
        assert.equal(row.costs[group], Number(price(level, groups[group])), `Price ${group} at +${level}`);
        pricesVerified++;
    }
}

// Rebuild the public observable transcript independently, including all 127 masks, not just 9 report groups.
let transcript = 'Step123ReferenceEconomy/v1\n';
for (const key of Object.keys(selected).filter(key => key.startsWith(STORM)).sort()) {
    transcript += `${key}=${selected[key]}\n`;
}
transcript += `maxPriceSupportedStateLevel=${maximum}\n`;
for (let level = 0; level < maximum; level++) {
    const p = probabilities(level);
    transcript += `${level}:${p.successPercent},${p.failurePercent},${p.rollbackPercent}\n`;
    for (let mask = 1; mask < 1 << slotOrder.length; mask++) {
        let quarters = 0;
        for (let index = 0; index < slotOrder.length; index++) {
            if (mask & (1 << index)) quarters += singleQuarters[slotOrder[index]];
        }
        transcript += `${mask}=${price(level, quarters)}\n`;
    }
}
const fingerprint = hash(transcript);
assert.equal(report.stormObservableFingerprint, fingerprint, 'Observable fingerprint differs');

function gcd(a, b) {
    while (b !== 0n) [a, b] = [b, a % b];
    return a < 0n ? -a : a;
}
function fraction(num, den = 1n) {
    assert(den > 0n);
    const factor = gcd(num, den);
    return { n: num / factor, d: den / factor };
}
const add = (a, b) => fraction(a.n * b.d + b.n * a.d, a.d * b.d);
const multiplyInteger = (a, b) => fraction(a.n * BigInt(b), a.d);
const divideInteger = (a, b) => fraction(a.n, a.d * BigInt(b));
const asNumber = a => Number(a.n) / Number(a.d);
const exact = a => `${a.n}/${a.d}`;
let floatingComparisons = 0;
let maximumRelativeError = 0;
function close(actual, expected, label) {
    assert.equal(typeof actual, 'number', `${label}: JSON value must be numeric`);
    assert(Number.isFinite(actual), `${label}: not finite`);
    const numericExpected = asNumber(expected);
    const error = Math.abs(actual - numericExpected) / Math.max(1, Math.abs(numericExpected));
    assert(error <= 1e-12, `${label}: ${actual} versus independent ${numericExpected}; relative error=${error}`);
    maximumRelativeError = Math.max(maximumRelativeError, error);
    floatingComparisons++;
}
const independentlyComputed = {};
assert.deepEqual(Object.keys(report.firstPassageExpectationsFromZero).sort(), groupNames);
for (const group of groupNames) {
    const rows = report.firstPassageExpectationsFromZero[group];
    assert.equal(rows.length, targets.length);
    assert.deepEqual(rows.map(row => row.target), targets, `Target selection for ${group}`);
    let attemptsDelta = fraction(0n);
    let costDelta = fraction(0n);
    let attempts = fraction(0n);
    let cost = fraction(0n);
    independentlyComputed[group] = {};
    for (let level = 0; level < targets.at(-1); level++) {
        const p = probabilities(level);
        // Integer percentages keep the independent recurrence rational without decimal approximations.
        attemptsDelta = divideInteger(add(fraction(100n), multiplyInteger(attemptsDelta, p.rollbackPercent)),
            p.successPercent);
        costDelta = divideInteger(add(fraction(100n * price(level, groups[group])),
            multiplyInteger(costDelta, p.rollbackPercent)), p.successPercent);
        attempts = add(attempts, attemptsDelta);
        cost = add(cost, costDelta);
        const target = level + 1;
        if (targets.includes(target)) {
            independentlyComputed[group][target] = { attempts, cost };
            const row = rows[targets.indexOf(target)];
            close(row.attempts, attempts, `${group} -> +${target} attempts`);
            close(row.stormShards, cost, `${group} -> +${target} shards`);
        }
    }
}
const wholeRows = report.wholeSetExpectationsNotSyntheticAllSlotItem;
assert.equal(wholeRows.length, targets.length);
assert.deepEqual(wholeRows.map(row => row.target), targets);
for (const row of wholeRows) {
    const target = row.target;
    const seven = slotOrder.reduce((sum, slot) => add(sum, independentlyComputed[slot][target].cost), fraction(0n));
    const six = slotOrder.filter(slot => slot !== 'MAIN_HAND' && slot !== 'OFF_HAND')
        .reduce((sum, slot) => add(sum, independentlyComputed[slot][target].cost),
            independentlyComputed.TWO_HANDED[target].cost);
    close(row.sevenIndependentItemsShards, seven, `7 actual items -> +${target}`);
    close(row.sixIndependentItemsWithTwoHandedShards, six, `6 actual items -> +${target}`);
    assert.notEqual(exact(seven), exact(independentlyComputed.SYNTHETIC_ALL_SLOTS_FOR_NUMERIC_GUARD_ONLY[target].cost),
        `Do not replace separate item prices with a synthetic all-slot item at +${target}`);
}

const rarities = ['COMMON', 'UNCOMMON', 'RARE', 'EPIC', 'LEGENDARY'];
const buying = {};
const selling = {};
const upgrading = {};
const sellDivider = integer(SHOP + 'sellDiscountDivider');
assert(sellDivider > 0);
for (const rarity of rarities) {
    buying[rarity] = integer(SHOP + rarity.toLowerCase() + 'Price');
    selling[rarity] = Math.trunc(buying[rarity] / sellDivider);
}
buying.RANDOM = integer(SHOP + 'randomPrice');
for (let index = 0; index < rarities.length - 1; index++) {
    upgrading[rarities[index]] = Math.trunc(buying[rarities[index + 1]] * 1.5);
}
assert.deepEqual(report.buyingPrices, buying);
assert.deepEqual(report.sellingPricesByConfiguredDivider, selling);
assert.deepEqual(report.upgradePricesByCurrentServiceFormula, upgrading);
assert.deepEqual(report.specificObjectPrices, { oneSlot: buying.COMMON * 2, twoSlots: buying.COMMON * 4 });
for (const rarity of rarities) assert(selling[rarity] < buying[rarity]);
for (let index = 0; index < rarities.length - 1; index++) {
    assert(selling[rarities[index + 1]] < buying[rarities[index]] + upgrading[rarities[index]],
        'Buying, upgrading and selling must not be a guaranteed-profit cycle');
}

const validation = {
    status: 'PASS',
    purpose: 'Independent read-only arithmetic validation; no prices, odds, rewards or live state changed',
    reportPath,
    reportSha256: hash(reportBytes),
    repositoryPropertiesPath: publicPropertiesPath,
    repositoryPropertiesSha256: hash(publicPropertiesText),
    slotCoefficientsSourceSha256: hash(coefficientsBytes),
    slotEnumSourceSha256: hash(slotEnumBytes),
    readerSha256: hash(readFileSync(fileURLToPath(import.meta.url))),
    priceLevels: maximum,
    groups: groupNames,
    pricesVerified,
    allMaskPricesInIndependentFingerprint: maximum * ((1 << slotOrder.length) - 1),
    independentObservableFingerprint: fingerprint,
    targets,
    independentlyVerifiedGroupExpectations: groupNames.length * targets.length,
    independentlyVerifiedActualWholeSetExpectations: targets.length * 2,
    floatingComparisons,
    permittedRelativeError: 1e-12,
    maximumRelativeError,
    exactRationalAttemptsFromZero: Object.fromEntries(targets.map(target =>
        [target, exact(independentlyComputed.SHOES[target].attempts)])),
    exactRationalShardsFromZero: Object.fromEntries(groupNames.map(group => [group,
        Object.fromEntries(targets.map(target => [target, exact(independentlyComputed[group][target].cost)]))])),
    buyingPrices: buying,
    sellingPrices: selling,
    upgradePrices: upgrading,
    limits: [
        'First-passage expectations, not percentiles, guaranteed budgets or calendar times',
        'Seven-item and six-item sets sum real item prices, not one synthetic all-slot item',
        'The all-slot mask is only the conservative price-domain guard',
        'No live database, active server overrides, player activity or desired growth horizon inspected',
        'Shop arithmetic does not by itself validate every reward flow or notification delivery',
    ],
};
writeFileSync(validationPath, JSON.stringify(validation, null, 2) + '\n', { flag: 'wx' });
console.log(JSON.stringify({ status: validation.status, validationPath, pricesVerified,
    groupExpectations: validation.independentlyVerifiedGroupExpectations, floatingComparisons,
    maximumRelativeError, fingerprint }));
