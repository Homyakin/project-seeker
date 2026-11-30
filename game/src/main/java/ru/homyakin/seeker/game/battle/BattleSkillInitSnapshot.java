package ru.homyakin.seeker.game.battle;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import ru.homyakin.seeker.game.battle.skill.SkillType;
import ru.homyakin.seeker.game.battle.skill.active_impl.ActiveEnum;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BattleSkillInitSnapshot(
    ActiveEnum code,
    int points,
    SkillType type
) {
    public BattleSkillInitSnapshot {
        type = type == null ? SkillType.FIXED : type;
    }

    public BattleSkillInitSnapshot(ActiveEnum code, int points) {
        this(code, points, SkillType.FIXED);
    }

    /** Reads the old log label without retaining or selecting any old combat implementation. */
    @JsonCreator
    public static BattleSkillInitSnapshot fromJson(
        @JsonProperty("code") ActiveEnum code,
        @JsonProperty("points") int points,
        @JsonProperty("type") SkillType type,
        @JsonProperty("formulaVersion") String oldLabel
    ) {
        final var decodedType = type != null
            ? type
            : oldLabel != null && oldLabel.startsWith("SCALING_") ? SkillType.PROPORTIONAL : SkillType.FIXED;
        return new BattleSkillInitSnapshot(code, points, decodedType);
    }
}
