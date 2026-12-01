package ru.homyakin.seeker.infrastructure.migration;

import com.fasterxml.jackson.dataformat.toml.TomlMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.sql.SQLException;
import java.util.List;
import liquibase.change.custom.CustomTaskChange;
import liquibase.database.Database;
import liquibase.database.jvm.JdbcConnection;
import liquibase.exception.CustomChangeException;
import liquibase.exception.DatabaseException;
import liquibase.exception.ValidationErrors;
import liquibase.resource.ResourceAccessor;
import ru.homyakin.seeker.game.event.world_raid.entity.WorldRaidBattleGenerator;
import ru.homyakin.seeker.infrastructure.init.saving_models.SavingWorldRaid;
import ru.homyakin.seeker.infrastructure.init.saving_models.WorldRaids;
import ru.homyakin.seeker.utils.JsonUtils;

public final class RefreshActiveWorldRaid implements CustomTaskChange {
    private static final String PRODUCTION_RAIDS_PATH = "game-data/prod/world_raids_v4.toml";
    private ResourceAccessor resourceAccessor;

    @Override
    public void execute(Database database) throws CustomChangeException {
        final var connection = (JdbcConnection) database.getConnection();
        try (
            var select = connection.prepareStatement("""
                SELECT world.id, event.code
                FROM world_raid_launched world
                INNER JOIN event ON event.id = world.event_id
                WHERE world.status_id IN (1, 2)
                """);
            var activeRaids = select.executeQuery()
        ) {
            if (!activeRaids.next()) {
                return;
            }
            final var templates = loadProductionRaids();
            final var generator = new WorldRaidBattleGenerator();
            final var jsonUtils = new JsonUtils();
            try (var update = connection.prepareStatement("UPDATE world_raid_launched SET info = ? WHERE id = ?")) {
                do {
                    final var code = activeRaids.getString("code");
                    final var template = templates.stream()
                        .filter(raid -> raid.code().equals(code))
                        .findFirst()
                        .orElseThrow(() -> new CustomChangeException("No production world raid template for " + code));
                    final var info = generator.launchedFromTemplate(template.info());
                    update.setObject(1, jsonUtils.mapToPostgresJson(info));
                    update.setLong(2, activeRaids.getLong("id"));
                    update.executeUpdate();
                } while (activeRaids.next());
            }
        } catch (IOException | SQLException | DatabaseException e) {
            throw new CustomChangeException("Cannot refresh active world raid opponents", e);
        }
    }

    private List<SavingWorldRaid> loadProductionRaids() throws IOException {
        final var mapper = TomlMapper.builder()
            .addModule(new JavaTimeModule())
            .addModule(new Jdk8Module())
            .build();
        try (var stream = resourceAccessor.getExisting(PRODUCTION_RAIDS_PATH).openInputStream()) {
            return mapper.readValue(stream, WorldRaids.class).raid();
        }
    }

    @Override
    public String getConfirmationMessage() {
        return "Refreshed active world raid opponents from the production template";
    }

    @Override
    public void setUp() {
    }

    @Override
    public void setFileOpener(ResourceAccessor resourceAccessor) {
        this.resourceAccessor = resourceAccessor;
    }

    @Override
    public ValidationErrors validate(Database database) {
        return new ValidationErrors();
    }
}
