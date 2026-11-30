#!/usr/bin/env python3
"""Separate read-only Python audit of frozen Step 20 raid-income evidence.

Run from the repository root. Writes only the explicitly supplied new JSON path.
Does not invoke the JVM, game, database, original evidence reader, or shell tools.
"""
import collections
import gzip
import hashlib
import json
import math
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
EVIDENCE = ROOT / "documentation/raid-redesign-step-20-evidence"
INPUT = EVIDENCE / "raid-income"
FIRST = "documentation/raid-redesign-step-17-2-evidence/final"
ZOMBIE = "documentation/raid-redesign-step-17-2-evidence/zombie-retry"
RAIDS = ["WOLFPACK", "ZOMBIE_HORDE", "MYCONID_COLONY", "MAGGEESE_FLOCK"]
TIERS = ["BEGINNER", "MID", "STRONG"]
SIZES = [1, 2, 3, 7, 8, 10, 11, 13, 14, 15, 30]
CORRECTIONS = dict(zip(RAIDS, [.75, .76, .82, .725]))


def read_json(path):
    return json.loads(path.read_text())


def sha(path):
    result = hashlib.sha256()
    with path.open("rb") as stream:
        for part in iter(lambda: stream.read(1 << 20), b""):
            result.update(part)
    return result.hexdigest()


def canonical(value, key=""):
    if isinstance(value, list):
        values = [canonical(item) for item in value]
        return sorted(values, key=lambda item: json.dumps(item, sort_keys=True)) \
            if key in ["slots", "availableOnSlots"] else values
    if isinstance(value, dict):
        return {key: canonical(item, key) for key, item in value.items()}
    return value


def equal(left, right):
    assert canonical(left) == canonical(right)


def win_reward(damage):
    bonus = max(0, math.log(damage / 10) / math.log(1.1) - 43) if damage else 0
    return math.floor(10 + bonus + .5)


protocol = read_json(INPUT / "protocol.json")
completion = read_json(INPUT / "completion.json")
assert protocol["conditionCount"] == completion["conditionCount"] == 132
assert protocol["battleCount"] == completion["battleCount"] == 264
assert protocol["catalog"] == "SCALING_V5"
assert protocol["skills"] == "SCALING_SKILLS_V3"
assert protocol["tempo"] == "ACCELERATED_V1"
assert protocol["pair"] == 0 and protocol["reverseOrders"] == [False, True]
assert protocol["roundLimit"] == 2000
assert protocol["productionCorrections"] == CORRECTIONS
hashes = {name: sha(INPUT / name) for name in
          ["protocol.json", "completion.json", "battles.jsonl", "battles.jsonl.gz"]}
for field, name in [("protocolSha256", "protocol.json"), ("rawSha256", "battles.jsonl"),
                    ("compressedSha256", "battles.jsonl.gz")]:
    assert completion[field] == hashes[name]
with gzip.open(INPUT / "battles.jsonl.gz", "rb") as stream:
    assert hashlib.sha256(stream.read()).hexdigest() == hashes["battles.jsonl"]
assert len(protocol["sourceSha256"]) == 8
for path, expected in protocol["sourceSha256"].items():
    assert sha(ROOT / path) == expected

expected_samples = []
for raid in RAIDS:
    run = ZOMBIE if raid == "ZOMBIE_HORDE" else FIRST
    old_protocol = read_json(ROOT / run / "protocol.json")
    assert sha(ROOT / run / "protocol.json") == protocol["referenceRuns"][run]["protocolSha256"]
    assert sha(ROOT / run / "battles.jsonl.gz") == protocol["referenceRuns"][run]["rawSha256"]
    old_samples = [entry["sample"] for entry in old_protocol["cases"]
                   if entry["sample"]["family"] == "A_MAIN"
                   and entry["sample"]["cell"]["encounter"] == raid]
    assert len(old_samples) == 33
    for sample in old_samples:
        expected_samples.append(dict(caseId=len(expected_samples) + 1, cell=sample["cell"],
                                     members=sample["members"], referenceRun=run,
                                     referenceCaseId=sample["caseId"],
                                     generationSeed=old_protocol["generationRoot"] + 1000 * sample["seedGroup"],
                                     battleSeed=old_protocol["battleRoot"] + 1000 * sample["seedGroup"]))
equal(expected_samples, protocol["samples"])
conditions = {(sample["cell"]["encounter"], sample["cell"]["tier"], sample["cell"]["size"])
              for sample in expected_samples}
assert conditions == {(raid, tier, size) for raid in RAIDS for tier in TIERS for size in SIZES}

rows = [json.loads(line) for line in (INPUT / "battles.jsonl").read_text().splitlines()]
assert len(rows) == 264
contexts = {(row["caseId"], row["reverse"]) for row in rows}
assert len(contexts) == 264
assert contexts == {(sample["caseId"], reverse) for sample in expected_samples for reverse in [False, True]}
by_reference = {}
stats_fields = ["initialHealth", "remainHealth", "normalDamageDealt", "critDamageDealt",
                "skillDamageDealt", "damageBlocked", "damageDodged", "normalAttackCount", "turnsCount"]
for row in rows:
    sample = expected_samples[row["caseId"] - 1]
    equal(row["cell"], sample["cell"])
    for field in ["referenceRun", "referenceCaseId", "generationSeed", "battleSeed"]:
        equal(row[field], sample[field])
    assert row["cell"]["raidLevel"] == 10 and row["cell"]["style"] == "MAIN"
    assert row["cell"]["effects"] is False and row["cell"]["mode"] == "RAID"
    assert row["outcome"] in ["WIN", "LOSS"] and 0 < row["rounds"] <= 2000
    assert row["actualGoldBonusPercentSum"] == 0 and row["pair"] == 0
    assert len(row["personal"]) == sample["cell"]["size"]
    assert len({person["id"] for person in row["personal"]}) == len(row["personal"])
    for index, person in enumerate(row["personal"]):
        assert person["memberIndex"] == index and person["build"] == sample["members"][index]["build"]
        stats = person["stats"]
        assert all(isinstance(stats[field], int) and stats[field] >= 0 for field in stats_fields)
        initial = row["initState"]["personagesById"][person["id"]]
        assert initial["firstTeam"] == row["reverse"]
        assert stats["initialHealth"] == initial["health"] and stats["remainHealth"] <= stats["initialHealth"]
        dealt = stats["normalDamageDealt"] + stats["critDamageDealt"] + stats["skillDamageDealt"]
        taken = stats["damageBlocked"] + stats["damageDodged"]
        damage = dealt + taken
        assert person["damageDealt"] == dealt and person["damageTaken"] == taken
        assert person["damageDealtAndTaken"] == damage
        assert person["actualReward"] == (win_reward(damage) if row["outcome"] == "WIN" else 10)
        assert person["counterfactualSameStatsOnly"] == {"lossReward": 10, "winReward": win_reward(damage)}
        assert person["exhaustedReward"] == 0
    assert row["actualTeamMoney"] == sum(person["actualReward"] for person in row["personal"])
    by_reference[(row["referenceRun"], row["referenceCaseId"], row["reverse"])] = row
assert len(by_reference) == 264

shared = ["cell", "pair", "reverse", "generationSeed", "battleSeed", "postGenerationRandomDraw",
          "playerGenerationGauges", "enemyGenerationGauges", "calibration", "generationDiagnostics",
          "outcome", "rounds", "initState", "actionSha256", "traceSha256"]
references = []
for run, expected_total, expected_matches in [(FIRST, 23600, 198), (ZOMBIE, 5900, 66)]:
    seen = set()
    total = 0
    with gzip.open(ROOT / run / "battles.jsonl.gz", "rt") as stream:
        for total, line in enumerate(stream, 1):
            old = json.loads(line)
            key = (run, old["caseId"], old["reverse"])
            if old["pair"] != 0 or key not in by_reference:
                continue
            assert key not in seen
            seen.add(key)
            row = by_reference[key]
            assert old["family"] == "A_MAIN" and old["phase"] == "FINAL" and old["variant"] == "BASE"
            assert old["catalog"] == "SCALING_V5"
            assert old["playerSkills"] == old["npcSkills"] == "SCALING_SKILLS_V3"
            assert old["tempo"] == "ACCELERATED_V1" and old["roundLimit"] == 2000
            assert old["effectiveEncounterCorrection"] == CORRECTIONS[row["cell"]["encounter"]]
            for field in shared:
                equal(row[field], old[field])
            sums = {field: sum(person["stats"][field] for person in row["personal"]) for field in stats_fields}
            equal(old["playerTotals"], dict(survivors=sum(person["stats"]["remainHealth"] > 0
                                                       for person in row["personal"]),
                                            initialHealth=sums["initialHealth"], remainHealth=sums["remainHealth"],
                                            normalAttacksHit=sums["normalAttackCount"],
                                            normalDamage=sums["normalDamageDealt"], critDamage=sums["critDamageDealt"],
                                            skillDamage=sums["skillDamageDealt"], turns=sums["turnsCount"]))
            assert (old["enemyTotals"]["survivors"] > 0) == (row["outcome"] == "LOSS")
    assert total == expected_total and len(seen) == expected_matches
    references.append(dict(directory=run, streamedRows=total, selectedMatches=len(seen)))


def summary(selected):
    people = [person for row in selected for person in row["personal"]]
    win_people = [person for row in selected if row["outcome"] == "WIN" for person in row["personal"]]
    pairs = collections.defaultdict(list)
    for row in selected:
        pairs[row["caseId"]].append(row)
    assert all(len(pair) == 2 for pair in pairs.values())
    pair_outcomes = collections.Counter(sum(row["outcome"] == "WIN" for row in pair) for pair in pairs.values())
    gold = sum(person["actualReward"] for person in people)
    return dict(conditions=len(pairs), contexts=len(selected), personalAppearances=len(people),
                wins=sum(row["outcome"] == "WIN" for row in selected),
                losses=sum(row["outcome"] == "LOSS" for row in selected),
                pairOutcomes=dict(bothWin=pair_outcomes[2], split=pair_outcomes[1], bothLoss=pair_outcomes[0]),
                gold=gold, pooledPersonalMean=gold / len(people),
                equalContextPersonalMean=sum(row["actualTeamMoney"] / len(row["personal"])
                                             for row in selected) / len(selected),
                winningAppearances=len(win_people), winningGold=sum(person["actualReward"] for person in win_people),
                winningGoldMean=sum(person["actualReward"] for person in win_people) / len(win_people),
                winningGoldRange=[min(person["actualReward"] for person in win_people),
                                  max(person["actualReward"] for person in win_people)],
                rewardInputSum=sum(person["damageDealtAndTaken"] for person in people),
                exhaustedGold=sum(person["exhaustedReward"] for person in people),
                sameStatsConditionalWinGold=sum(person["counterfactualSameStatsOnly"]["winReward"] for person in people))


overall = summary(rows)
raid_summaries = {raid: summary([row for row in rows if row["cell"]["encounter"] == raid]) for raid in RAIDS}
original = read_json(EVIDENCE / "raid-income-validation.json")
for label, current in [("overall", overall)] + list(raid_summaries.items()):
    old = original["overall"] if label == "overall" else original["byRaid"][label]
    for new_key, old_key in [("conditions", "conditions"), ("contexts", "battleContexts"),
                             ("personalAppearances", "personalAppearances"), ("wins", "observedWins"),
                             ("losses", "observedLosses"), ("pairOutcomes", "pairOutcomes")]:
        equal(current[new_key], old[old_key])
    assert current["gold"] == old["actualPersonalGoldPooledAppearances"]["sum"]
    assert current["pooledPersonalMean"] == old["actualPersonalGoldPooledAppearances"]["mean"]
    assert math.isclose(current["equalContextPersonalMean"], old["equalContextMeanPersonalGold"]["mean"], abs_tol=1e-12)
    assert current["rewardInputSum"] == old["historicalDamageRewardInput"]["sum"]
assert overall["contexts"] == 264 and overall["personalAppearances"] == 2736
assert overall["gold"] == 49372 and overall["rewardInputSum"] == 9239572

result = dict(status="PASS", auditDate="2026-11-30", method="Independent Python stdlib reader; no original JS reader or Java execution",
              scope="Repeated accepted contexts, not independent new battles, live income, DB issuance, or release acceptance",
              inputHashes=hashes, boundedCurrentSourceCount=8, referenceChecks=references,
              sharedFieldsCompared=shared, all2736PersonalInputsAndRewardsRecomputed=True,
              overall=overall, byRaid=raid_summaries,
              formulaExamples={str(damage): win_reward(damage) for damage in [1000, 3000, 10000]})
output = Path(sys.argv[1])
with output.open("x") as stream:
    json.dump(result, stream, ensure_ascii=False, indent=2)
    stream.write("\n")
print(json.dumps(result, ensure_ascii=False, indent=2))
