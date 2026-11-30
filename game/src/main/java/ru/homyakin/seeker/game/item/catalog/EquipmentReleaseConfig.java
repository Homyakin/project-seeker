package ru.homyakin.seeker.game.item.catalog;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Explicit startup activation switch for the equipment catalog. */
@ConfigurationProperties(prefix = "homyakin.seeker.equipment-release")
public class EquipmentReleaseConfig {
    private boolean activateOnStartup;

    public boolean activateOnStartup() {
        return activateOnStartup;
    }

    public void setActivateOnStartup(boolean activateOnStartup) {
        this.activateOnStartup = activateOnStartup;
    }
}
