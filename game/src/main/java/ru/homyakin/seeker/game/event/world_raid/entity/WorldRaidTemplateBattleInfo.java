package ru.homyakin.seeker.game.event.world_raid.entity;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record WorldRaidTemplateBattleInfo(
    List<PersonageTemplate> personageTemplates
) {
    public List<PersonageTemplate> personageTemplatesOrEmpty() {
        return personageTemplates == null ? List.of() : personageTemplates;
    }

    public boolean hasPersonageTemplates() {
        return !personageTemplatesOrEmpty().isEmpty();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PersonageTemplate(
        int count,
        WorldRaidPersonage personage
    ) {
    }
}
