package ru.homyakin.seeker.game.battle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.toml.TomlMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import ru.homyakin.seeker.game.battle.Step123ReferenceTeams.Tier;
import ru.homyakin.seeker.game.battle.skill.scaling.SkillFormulaVersion;
import ru.homyakin.seeker.game.event.world_raid.entity.WorldRaidBattleGenerator;
import ru.homyakin.seeker.game.event.world_raid.entity.WorldRaidLaunchedBattleInfo;
import ru.homyakin.seeker.game.item.catalog.EquipmentCatalogRelease;
import ru.homyakin.seeker.game.item.catalog.EquipmentCatalogVersion;
import ru.homyakin.seeker.infrastructure.init.saving_models.WorldRaids;
import ru.homyakin.seeker.utils.RandomUtils;

/**
 * Temporary, explicitly bounded step 22.2 smoke runner. No Spring context, DB access,
 * Telegram registration, release activation or production command orchestration.
 * Each main invocation runs exactly one fixed battle. "repeat" only selects fresh
 * output filenames for a separately requested exact-reproduction check.
 */
public final class World222Smoke {
    private static final String RAID_RESOURCE = "game-data/prod/world_raids_v4.toml";
    private static final long SEED = 2026113001L;
    private static final int GROUP_COUNT = 6;
    private static final int GROUP_SIZE = 30;
    private static final BattleTempoVersion TEMPO = BattleTempoVersion.ACCELERATED_V1;
    private static final JsonMapper JSON = JsonMapper.builder()
        .addModule(new JavaTimeModule())
        .addModule(new Jdk8Module())
        .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
        .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
        .build();

    private World222Smoke() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2 || !Set.of("smoke", "repeat").contains(args[1])) {
            throw new IllegalArgumentException(
                "Usage: World222Smoke <existing-private-output-directory> <smoke|repeat>"
            );
        }
        final var outputDirectory = Path.of(args[0]).toAbsolutePath().normalize();
        if (!Files.isDirectory(outputDirectory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("Output directory must already exist and must not be a symlink");
        }
        final var prefix = "world222-" + args[1] + "-";
        final var initPath = outputDirectory.resolve(prefix + "battle-init.json");
        final var actionPath = outputDirectory.resolve(prefix + "battle-action-log.json");
        final var remainingPath = outputDirectory.resolve(prefix + "remaining.json");
        final var summaryPath = outputDirectory.resolve(prefix + "summary.json");
        final var outputPaths = List.of(initPath, actionPath, remainingPath, summaryPath);
        for (final var output : outputPaths) {
            if (Files.exists(output, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalArgumentException("Refusing to overwrite existing output: " + output);
            }
        }

        final byte[] raidBytes;
        try (final var input = World222Smoke.class.getClassLoader().getResourceAsStream(RAID_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("Missing public NPC resource: " + RAID_RESOURCE);
            }
            raidBytes = input.readAllBytes();
        }
        final var document = TomlMapper.builder()
            .addModule(new JavaTimeModule())
            .addModule(new Jdk8Module())
            .build()
            .readValue(raidBytes, WorldRaids.class);
        final var enabledDragons = document.raid().stream()
            .filter(raid -> raid.isEnabled() && "dragon".equals(raid.code()))
            .toList();
        if (enabledDragons.size() != 1) {
            throw new IllegalStateException("Exactly one enabled production dragon is required");
        }
        final var raid = enabledDragons.getFirst();
        final var release = EquipmentCatalogRelease.forVersion(EquipmentCatalogVersion.SCALING_V5);
        if (release.skillFormulaVersion() != SkillFormulaVersion.SCALING_SKILLS_V3
            || TEMPO.damageMultiplier() != 1.75) {
            throw new IllegalStateException("Expected V5/V3 and accelerated 7/4 tempo");
        }

        // Scope all materialization as well as processing: UUIDs and legacy NPC rolls are seeded too.
        final var run = RandomUtils.withSeed(SEED, () -> {
            final var generator = new WorldRaidBattleGenerator();
            final var initialInfo = generator.launchedFromTemplate(raid.info());
            if (initialInfo.enemiesCount() != 9 || initialInfo.totalHealth() != 730000) {
                throw new IllegalStateException("Production dragon differs from the declared 9-NPC/730000-HP input");
            }
            final var enemies = generator.generate(initialInfo);
            final var players = new ArrayList<BattlePersonage>(GROUP_COUNT * GROUP_SIZE);
            for (int group = 0; group < GROUP_COUNT; group++) {
                final var reference = Step123ReferenceTeams.mainTeam(Tier.STRONG, GROUP_SIZE);
                if (reference.members().stream()
                    .anyMatch(member -> member.catalog() != EquipmentCatalogVersion.SCALING_V5)) {
                    throw new IllegalStateException("Every synthetic participant must use the V5 catalog");
                }
                players.addAll(reference.personages());
            }
            if (players.size() != 180 || players.stream().anyMatch(player -> !player.usesScalingCombatRules())
                || players.stream().flatMap(player -> player.skillSnapshots().stream())
                    .anyMatch(skill -> skill.formulaVersion() != SkillFormulaVersion.SCALING_SKILLS_V3)) {
                throw new IllegalStateException("Expected 180 fresh synthetic V5/V3 participants");
            }
            final var result = new Battle(SEED).process(enemies, players, TEMPO);
            final var remaining = generator.remainedInfo(initialInfo, enemies, result.personageStats());
            return new Run(initialInfo, enemies, List.copyOf(players), result, remaining);
        });
        if (run.result().initState().tempoVersion() != TEMPO) {
            throw new IllegalStateException("Battle snapshot lost the requested tempo");
        }

        // Fully serialize before opening an output. Object keys are recursively sorted;
        // ordered event and lineup arrays retain their combat semantics.
        final var initBytes = jsonBytes(run.result().initState());
        final var actionBytes = jsonBytes(run.result().actionLog());
        final var remainingBytes = jsonBytes(new Remaining(run.remaining(), run.result().personageStats()));
        final var eventCounts = new TreeMap<String, Long>();
        for (final var event : run.result().actionLog().events()) {
            eventCounts.merge(event.getClass().getSimpleName(), 1L, Long::sum);
        }
        final var playerBuildCounts = new TreeMap<String, Long>();
        for (final var player : run.players()) {
            playerBuildCounts.merge(player.name().orElseThrow(), 1L, Long::sum);
        }
        final var enemyTotals = totals(run.enemies(), run.result());
        final var playerTotals = totals(run.players(), run.result());
        final String outcome = enemyTotals.survivors() > 0 ? "DRAGON_WIN"
            : playerTotals.survivors() > 0 ? "PLAYERS_WIN" : "DRAW";
        if (run.remaining().enemiesCount() != enemyTotals.survivors()
            || run.remaining().totalHealth() != enemyTotals.remainingHealth()) {
            throw new IllegalStateException("World raid remaining state differs from battle statistics");
        }

        final var summary = new TreeMap<String, Object>();
        summary.put("scope", "One fixed production-NPC/synthetic-player battle smoke; not ProcessWorldRaidBattleCommand or winrate");
        summary.put("seed", SEED);
        summary.put("raidCode", raid.code());
        summary.put("raidResource", RAID_RESOURCE);
        summary.put("raidResourceSha256", sha256(raidBytes));
        summary.put("participantSource", "6 fresh Step123ReferenceTeams.mainTeam(STRONG,30).personages() fixture groups");
        summary.put("playerCatalog", release.catalogVersion());
        summary.put("playerSkillFormula", release.skillFormulaVersion());
        summary.put("playerEnhanceLevel", Tier.STRONG.level());
        summary.put("playerProfilePoints", Tier.STRONG.profilePoints());
        summary.put("playerBuildCounts", playerBuildCounts);
        summary.put("npcSkillFormulas", raid.info().personageTemplatesOrEmpty().stream()
            .flatMap(template -> template.toPersonage().skillsOrEmpty().stream())
            .map(skill -> skill.version().name()).distinct().sorted().toList());
        summary.put("tempo", TEMPO);
        summary.put("tempoNumerator", 7);
        summary.put("tempoDenominator", 4);
        summary.put("rounds", run.result().rounds());
        summary.put("outcome", outcome);
        summary.put("firstTeamDragonWin", run.result().firstWin());
        summary.put("enemies", enemyTotals);
        summary.put("players", playerTotals);
        summary.put("events", run.result().actionLog().events().size());
        summary.put("eventCounts", eventCounts);
        summary.put("artifacts", Map.of(
            "battleInit", artifact(initBytes),
            "battleActionLog", artifact(actionBytes),
            "remaining", artifact(remainingBytes)
        ));
        final var summaryBytes = jsonBytes(summary);

        writeNew(initPath, initBytes);
        writeNew(actionPath, actionBytes);
        writeNew(remainingPath, remainingBytes);
        writeNew(summaryPath, summaryBytes);
        System.out.println("Created four fresh smoke artifacts; seed=" + SEED
            + ", rounds=" + run.result().rounds() + ", outcome=" + outcome
            + ", playersAlive=" + playerTotals.survivors()
            + ", enemiesAlive=" + enemyTotals.survivors());
    }

    private static Totals totals(List<BattlePersonage> team, BattleResult result) {
        int survivors = 0;
        long initialHealth = 0;
        long remainingHealth = 0;
        long damageDealt = 0;
        for (final var personage : team) {
            final var stats = result.personageStats().get(personage.id());
            initialHealth += stats.initialHealth();
            if (!stats.isDead()) {
                survivors++;
                remainingHealth += stats.remainHealth();
            }
            damageDealt += stats.damageDealt();
        }
        return new Totals(team.size(), survivors, initialHealth, remainingHealth, damageDealt);
    }

    private static byte[] jsonBytes(Object value) throws IOException {
        return JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(sorted(JSON.valueToTree(value)));
    }

    private static JsonNode sorted(JsonNode node) {
        if (node.isObject()) {
            final var fields = new TreeMap<String, JsonNode>();
            node.fields().forEachRemaining(field -> fields.put(field.getKey(), sorted(field.getValue())));
            final ObjectNode output = JsonNodeFactory.instance.objectNode();
            fields.forEach(output::set);
            return output;
        }
        if (node.isArray()) {
            final ArrayNode output = JsonNodeFactory.instance.arrayNode();
            node.forEach(item -> output.add(sorted(item)));
            return output;
        }
        return node;
    }

    private static Map<String, Object> artifact(byte[] bytes) throws Exception {
        return Map.of("sha256", sha256(bytes), "bytes", bytes.length);
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static void writeNew(Path path, byte[] bytes) throws IOException {
        Files.write(path, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }

    private record Run(WorldRaidLaunchedBattleInfo initialInfo, List<BattlePersonage> enemies,
                       List<BattlePersonage> players, BattleResult result,
                       WorldRaidLaunchedBattleInfo remaining) {
    }

    private record Totals(int count, int survivors, long initialHealth, long remainingHealth, long damageDealt) {
    }

    private record Remaining(WorldRaidLaunchedBattleInfo worldRaid,
                             Map<UUID, BattlePersonageStats> personageStats) {
    }
}
