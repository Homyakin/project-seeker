package ru.homyakin.seeker.game.battle.skill;

import org.springframework.stereotype.Component;

/** Provides the fixed skill availability of the equipment catalog. */
@Component
public final class ActiveSkillCatalogProvider {
    public ActiveSkillSlots.CatalogSnapshot snapshot() {
        return ActiveSkillSlots.snapshot();
    }
}
