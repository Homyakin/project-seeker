import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.dataformat.toml.TomlMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import ru.homyakin.seeker.game.battle.Battle;
import ru.homyakin.seeker.game.battle.BattlePersonage;
import ru.homyakin.seeker.game.battle.Position;
import ru.homyakin.seeker.game.battle.skill.active_impl.ActiveEnum;
import ru.homyakin.seeker.game.battle.targeting.TargetingTactic;
import ru.homyakin.seeker.game.event.world_raid.entity.WorldRaidBattleGenerator;
import ru.homyakin.seeker.game.item.catalog.EquipmentCatalogLoader;
import ru.homyakin.seeker.game.item.models.Item;
import ru.homyakin.seeker.game.item.models.ItemRarity;
import ru.homyakin.seeker.infrastructure.init.saving_models.WorldRaids;
import ru.homyakin.seeker.utils.RandomUtils;

/** One fixed synthetic regression scene, using the pre-cleanup equipment manifest. No DB. */
public final class CleanupWorldCheck {
    public static void main(String[] args) throws Exception {
        final var json = JsonMapper.builder().addModule(new Jdk8Module()).addModule(new JavaTimeModule()).build();
        final var source = json.readTree(Path.of(args[0]).toFile());
        final var output = Path.of(args[1]);
        Files.createDirectory(output);
        final var byName = new HashMap<String, JsonNode>();
        source.get("personagesById").elements().forEachRemaining(personage -> {
            if (!personage.get("firstTeam").asBoolean()) {
                byName.putIfAbsent(personage.get("name").asText(), personage);
            }
        });
        final var catalog = EquipmentCatalogLoader.loadValidated();
        final var objects = catalog.itemObjects().stream().collect(Collectors.toMap(it -> it.code(), Function.identity()));
        final var modifiers = catalog.modifiers().stream().collect(Collectors.toMap(it -> it.activeEnum(), Function.identity()));
        final WorldRaids world;
        try (final var input = CleanupWorldCheck.class.getClassLoader()
            .getResourceAsStream("game-data/prod/world_raids_v4.toml")) {
            world = TomlMapper.builder().addModule(new Jdk8Module()).addModule(new JavaTimeModule())
                .build().readValue(input, WorldRaids.class);
        }
        final var dragon = world.raid().stream().filter(it -> it.isEnabled() && it.code().equals("dragon"))
            .findFirst().orElseThrow();
        RandomUtils.withSeed(2026113001L, () -> {
            final var generator = new WorldRaidBattleGenerator();
            final var initial = generator.launchedFromTemplate(dragon.info());
            final var enemies = generator.generate(initial);
            final var players = new ArrayList<BattlePersonage>();
            final var cycle = List.of("RANGER_PHYSICAL", "RANGER_MAGICAL", "BRUISER");
            for (int group = 0; group < 6; group++) {
                for (int index = 0; index < 30; index++) {
                    final var name = index == 0 ? "GUARDIAN" : cycle.get((index - 1) % 3);
                    final var template = byName.get(name);
                    final var items = new ArrayList<Item>();
                    for (final var item : template.get("items")) {
                        final var skill = item.get("skill");
                        items.add(new Item(objects.get(item.get("code").asText()),
                            skill.isNull() ? Optional.empty() : Optional.of(modifiers.get(ActiveEnum.valueOf(skill.asText()))),
                            ItemRarity.valueOf(item.get("rarity").asText()), 6));
                    }
                    final var position = switch (template.get("lineIndex").asInt()) {
                        case 3 -> Position.FRONT;
                        case 4 -> Position.MID;
                        default -> Position.BACK;
                    };
                    final var player = BattlePersonage.forCombat(items, position, Map.of(), Optional.of(name));
                    player.setTargetingTactic(TargetingTactic.valueOf(template.get("targetingTactic").asText()));
                    players.add(player);
                }
            }
            final var result = new Battle(2026113001L).process(enemies, players);
            final var remaining = generator.remainedInfo(initial, enemies, result.personageStats());
            try {
                json.writerWithDefaultPrettyPrinter().writeValue(output.resolve("battle-init.json").toFile(), result.initState());
                json.writerWithDefaultPrettyPrinter().writeValue(output.resolve("battle-action-log.json").toFile(), result.actionLog());
                json.writerWithDefaultPrettyPrinter().writeValue(output.resolve("remaining.json").toFile(),
                    Map.of("info", remaining, "stats", result.personageStats()));
                json.writerWithDefaultPrettyPrinter().writeValue(output.resolve("summary.json").toFile(),
                    Map.of("rounds", result.rounds(), "firstWin", result.firstWin(),
                        "remainingEnemies", remaining.enemiesCount(), "remainingEnemyHealth", remaining.totalHealth(),
                        "players", players.size(), "events", result.actionLog().events().size(),
                        "playerSurvivors", players.stream().filter(p -> !result.personageStats().get(p.id()).isDead()).count()));
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            }
            return result;
        });
    }
}
