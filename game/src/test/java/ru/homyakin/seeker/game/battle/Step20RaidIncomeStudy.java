package ru.homyakin.seeker.game.battle;

import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;
import ru.homyakin.seeker.game.battle.PveAdaptationStudy.Cell;
import ru.homyakin.seeker.game.battle.PveAdaptationStudy.InputMember;
import ru.homyakin.seeker.game.battle.result.PersonageBattleResult;
import ru.homyakin.seeker.game.event.raid.models.RaidType;
import ru.homyakin.seeker.game.event.raid.processing.RaidRewardGenerator;
import ru.homyakin.seeker.game.item.catalog.EquipmentCatalogVersion;
import ru.homyakin.seeker.utils.RandomUtils;

/** Repeats a fixed pair-zero subset of accepted raids to collect actual personal reward inputs, not tune combat. */
public final class Step20RaidIncomeStudy {
    static final String FIRST_FINAL = "documentation/raid-redesign-step-17-2-evidence/final";
    static final String ZOMBIE_FINAL = "documentation/raid-redesign-step-17-2-evidence/zombie-retry";
    private static final Map<String, Double> CORRECTIONS = Map.of(
        RaidType.WOLFPACK.name(), 0.75, RaidType.ZOMBIE_HORDE.name(), 0.76,
        RaidType.MYCONID_COLONY.name(), 0.82, RaidType.MAGGEESE_FLOCK.name(), 0.725);
    private static final int ROUND_LIMIT = 2000;

    private Step20RaidIncomeStudy() {
    }

    /** Invoke from the repository root. Plan is persisted before run; all output files are create-new only. */
    public static void main(String[] args) throws Exception {
        if (args.length != 2 || !List.of("plan", "run").contains(args[0])) {
            throw new IllegalArgumentException("Expected plan|run NEW_OUTPUT_DIR");
        }
        final var output = Path.of(args[1]);
        final var samples = cases();
        final var protocol = protocol(samples);
        final var protocolPath = output.resolve("protocol.json");
        if (args[0].equals("plan")) {
            Files.createDirectory(output);
            writeJson(protocolPath, protocol);
            System.out.println("planned conditions=" + samples.size() + " battles=" + samples.size() * 2
                + " protocolSha256=" + sha256(protocolPath));
            return;
        }
        if (!Step172RaidCalibrationStudy.canonicalTree(PveAdaptationStudy.JSON.readTree(protocolPath.toFile()))
            .equals(Step172RaidCalibrationStudy.canonicalTree(protocol))) {
            throw new IllegalStateException("The saved selection, sources or inputs changed after plan");
        }
        final var rawPath = output.resolve("battles.jsonl");
        final var compressedPath = output.resolve("battles.jsonl.gz");
        int battles = 0;
        try (var raw = Files.newBufferedWriter(rawPath, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
             var compressed = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(
                 compressedPath, StandardOpenOption.CREATE_NEW)), StandardCharsets.UTF_8))) {
            for (final var sample : samples) {
                for (final boolean reverse : List.of(false, true)) {
                    final var line = PveAdaptationStudy.JSON.writeValueAsString(
                        Step172RaidCalibrationStudy.canonicalTree(runBattle(sample, reverse)));
                    raw.write(line);
                    raw.newLine();
                    compressed.write(line);
                    compressed.newLine();
                    ++battles;
                }
                if (sample.caseId() % 11 == 0) {
                    raw.flush();
                    compressed.flush();
                    System.out.println("completed conditions=" + sample.caseId() + "/" + samples.size());
                }
            }
        }
        writeJson(output.resolve("completion.json"), Map.of(
            "purpose", "ACTUAL_PERSONAL_REWARD_INPUTS_FROM_REPEATED_ACCEPTED_BATTLES_NOT_NEW_WINRATE_SAMPLE",
            "conditionCount", samples.size(), "battleCount", battles,
            "protocolSha256", sha256(protocolPath), "rawSha256", sha256(rawPath),
            "compressedSha256", sha256(compressedPath)));
        System.out.println("complete conditions=" + samples.size() + " battles=" + battles);
    }

    static List<Sample> cases() {
        final var first = Step172RaidCalibrationStudy.cases(Step172RaidCalibrationStudy.Phase.FINAL);
        final var zombie = Step172ZombieConfirmationStudy.cases(Step172ZombieConfirmationStudy.Phase.FINAL);
        final var result = new ArrayList<Sample>();
        for (final var raid : Step172RaidCalibrationStudy.RAIDS) {
            if (raid == RaidType.ZOMBIE_HORDE) {
                for (final var source : zombie) {
                    if (source.family().equals("A_MAIN")) {
                        result.add(new Sample(result.size() + 1, source.cell(), source.members(),
                            Step172ZombieConfirmationStudy.generationSeed(source, 0),
                            Step172ZombieConfirmationStudy.battleSeed(source, 0), source.caseId(), ZOMBIE_FINAL));
                    }
                }
            } else {
                for (final var source : first) {
                    if (source.family().equals("A_MAIN") && source.cell().encounter().equals(raid.name())) {
                        result.add(new Sample(result.size() + 1, source.cell(), source.members(),
                            Step172RaidCalibrationStudy.generationSeed(source, 0),
                            Step172RaidCalibrationStudy.battleSeed(source, 0), source.caseId(), FIRST_FINAL));
                    }
                }
            }
        }
        if (result.size() != 132 || result.stream().anyMatch(sample -> !sample.cell().style().equals("MAIN")
            || sample.cell().raidLevel() != 10 || sample.cell().effects())) {
            throw new IllegalStateException("Expected exactly 132 accepted MAIN L10 conditions without temporary effects");
        }
        return List.copyOf(result);
    }

    private static Map<String, Object> protocol(List<Sample> samples) throws Exception {
        final var result = new LinkedHashMap<String, Object>();
        result.put("purpose", "PERSONAL_REWARD_ACCOUNTING_NOT_COMBAT_OR_PRICE_CALIBRATION");
        result.put("selection", "All A_MAIN L10 conditions, pair zero, both orders; Zombie uses its accepted retry");
        result.put("statisticalScope", "132 fixed conditions / 264 dependent mirror contexts; repeated old seeds,"
            + " not a fresh independent winrate sample and not a calendar income model");
        result.put("rewardPolicy", "Actual battle outcome, original RaidRewardGenerator, gold bonus zero;"
            + " exhausted=true must be zero. Hypothetical WIN/LOSS reuse identical personal stats only"
            + " to expose the formula, not to represent alternative battle outcomes or exploitable strategies.");
        result.put("sourcesPolicy", "Bounded provenance below; not a complete transitive source fingerprint");
        result.put("catalog", EquipmentCatalogVersion.SCALING_V5);
        result.put("skills", PveAdaptationStudy.FORMULA);
        result.put("tempo", PveAdaptationStudy.TEMPO);
        result.put("roundLimit", ROUND_LIMIT);
        result.put("productionCorrections", CORRECTIONS);
        result.put("pair", 0);
        result.put("reverseOrders", List.of(false, true));
        result.put("conditionCount", samples.size());
        result.put("battleCount", samples.size() * 2);
        result.put("samples", samples);
        final var references = new TreeMap<String, Object>();
        for (final var directory : List.of(FIRST_FINAL, ZOMBIE_FINAL)) {
            references.put(directory, Map.of("protocolSha256", sha256(Path.of(directory, "protocol.json")),
                "rawSha256", sha256(Path.of(directory, "battles.jsonl.gz"))));
        }
        result.put("referenceRuns", references);
        final var sources = new TreeMap<String, String>();
        for (final var path : List.of(
            "game/src/test/java/ru/homyakin/seeker/game/battle/Step20RaidIncomeStudy.java",
            "game/src/test/java/ru/homyakin/seeker/game/battle/Step20RaidIncomeStudyTest.java",
            "game/src/test/java/ru/homyakin/seeker/game/battle/PveAdaptationStudy.java",
            "game/src/test/java/ru/homyakin/seeker/game/battle/Step172RaidCalibrationStudy.java",
            "game/src/test/java/ru/homyakin/seeker/game/battle/Step172ZombieConfirmationStudy.java",
            "game/src/main/java/ru/homyakin/seeker/game/battle/Battle.java",
            "game/src/main/java/ru/homyakin/seeker/game/battle/BattlePersonageStats.java",
            "game/src/main/java/ru/homyakin/seeker/game/event/raid/processing/RaidRewardGenerator.java")) {
            sources.put(path, sha256(Path.of(path)));
        }
        result.put("sourceSha256", sources);
        return result;
    }

    private static Map<String, Object> runBattle(Sample sample, boolean reverse) throws Exception {
        final var state = RandomUtils.withSeed(sample.generationSeed(), () -> new PreparedState(
            PveAdaptationStudy.prepareMembers(sample.cell(), sample.members()), RandomUtils.getWithMax(1_000_000)));
        final var prepared = state.prepared();
        final var players = prepared.players();
        final var enemies = prepared.generated().enemies();
        final var diagnostics = prepared.generated().diagnostics().orElseThrow();
        if (!diagnostics.assessmentVersion().equals("EQUIPMENT_POWER_SUM_V1")
            || Double.compare(diagnostics.parameters().get("encounterCorrection"),
                CORRECTIONS.get(sample.cell().encounter())) != 0
            || Double.compare(diagnostics.parameters().get("powerBonus"),
                1.0 + ((sample.cell().raidLevel() - 10) * 0.06 + 0.14)) != 0) {
            throw new IllegalStateException("The accepted production generation path changed");
        }
        final var playerGauges = players.stream().map(BattlePersonage::initiativeGauge).toList();
        final var enemyGauges = enemies.stream().map(BattlePersonage::initiativeGauge).toList();
        final var battle = RandomUtils.withSeed(sample.battleSeed(), () -> new Battle(sample.battleSeed()).process(
            reverse ? players : enemies, reverse ? enemies : players, ROUND_LIMIT, PveAdaptationStudy.TEMPO));
        final long alivePlayers = players.stream().filter(BattlePersonage::isAlive).count();
        final long aliveEnemies = enemies.stream().filter(BattlePersonage::isAlive).count();
        final boolean win = alivePlayers > 0;
        if (alivePlayers > 0 && aliveEnemies > 0 || alivePlayers + aliveEnemies == 0
            || win != (reverse == battle.firstWin())) {
            throw new IllegalStateException("Expected a completed, non-drawn battle with a consistent player outcome");
        }
        final var rewardGenerator = new RaidRewardGenerator();
        final var personal = new ArrayList<Map<String, Object>>();
        for (int index = 0; index < players.size(); index++) {
            final var actor = players.get(index);
            final var stats = battle.personageStats().get(actor.id());
            if (stats == null) {
                throw new IllegalStateException("Battle result omitted a participant's actual stats");
            }
            final var result = new PersonageBattleResult(null, stats);
            final int actual = rewardGenerator.calculateReward(win, result, false, 0);
            final int exhausted = rewardGenerator.calculateReward(win, result, true, 0);
            if (exhausted != 0) {
                throw new IllegalStateException("An exhausted participant received a reward");
            }
            final var entry = new LinkedHashMap<String, Object>();
            entry.put("memberIndex", index);
            entry.put("id", actor.id());
            entry.put("build", sample.members().get(index).build());
            entry.put("stats", stats);
            entry.put("damageDealt", stats.damageDealt());
            entry.put("damageTaken", stats.damageTaken());
            entry.put("damageDealtAndTaken", stats.damageDealtAndTaken());
            entry.put("actualReward", actual);
            entry.put("exhaustedReward", exhausted);
            entry.put("counterfactualSameStatsOnly", Map.of(
                "winReward", rewardGenerator.calculateReward(true, result, false, 0),
                "lossReward", rewardGenerator.calculateReward(false, result, false, 0)));
            personal.add(entry);
        }
        final var row = new LinkedHashMap<String, Object>();
        row.put("caseId", sample.caseId());
        row.put("referenceRun", sample.referenceRun());
        row.put("referenceCaseId", sample.referenceCaseId());
        row.put("cell", sample.cell());
        row.put("pair", 0);
        row.put("reverse", reverse);
        row.put("generationSeed", sample.generationSeed());
        row.put("battleSeed", sample.battleSeed());
        row.put("postGenerationRandomDraw", state.nextDraw());
        row.put("playerGenerationGauges", playerGauges);
        row.put("enemyGenerationGauges", enemyGauges);
        row.put("calibration", prepared.generated().calibration());
        row.put("generationDiagnostics", prepared.generated().diagnostics());
        row.put("outcome", win ? "WIN" : "LOSS");
        row.put("rounds", battle.rounds());
        row.put("initState", battle.initState());
        row.put("actionSha256", digest(battle.actionLog()));
        row.put("traceSha256", digest(battle.actionLog().traceEvents()));
        row.put("actualGoldBonusPercentSum", 0);
        row.put("personal", personal);
        row.put("actualTeamMoney", personal.stream().mapToLong(entry -> (Integer) entry.get("actualReward")).sum());
        return row;
    }

    private static String digest(Object value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(PveAdaptationStudy.JSON.writeValueAsBytes(
            Step172RaidCalibrationStudy.canonicalTree(value))));
    }

    private static String sha256(Path path) throws Exception {
        final var digest = MessageDigest.getInstance("SHA-256");
        try (var input = Files.newInputStream(path)) {
            final var buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                digest.update(buffer, 0, count);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void writeJson(Path path, Object value) throws Exception {
        Files.writeString(path, PveAdaptationStudy.JSON.writerWithDefaultPrettyPrinter().writeValueAsString(
            Step172RaidCalibrationStudy.canonicalTree(value)), StandardOpenOption.CREATE_NEW);
    }

    record Sample(int caseId, Cell cell, List<InputMember> members, long generationSeed, long battleSeed,
                  int referenceCaseId, String referenceRun) {
        Sample {
            members = List.copyOf(members);
            if (members.size() != cell.size()) {
                throw new IllegalArgumentException("Member count does not match the selected condition");
            }
        }
    }

    private record PreparedState(PveAdaptationStudy.Prepared prepared, int nextDraw) { }
}
