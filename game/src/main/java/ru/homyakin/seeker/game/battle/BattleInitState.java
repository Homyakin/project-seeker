package ru.homyakin.seeker.game.battle;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@JsonIgnoreProperties("tempoVersion")
public record BattleInitState(
    List<BattleLineInitSnapshot> lines,
    Map<UUID, BattlePersonageInitSnapshot> personagesById
) {
}
