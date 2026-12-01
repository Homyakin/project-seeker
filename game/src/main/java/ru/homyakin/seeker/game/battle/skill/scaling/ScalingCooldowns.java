package ru.homyakin.seeker.game.battle.skill.scaling;

import java.util.Optional;

public final class ScalingCooldowns {
    private ScalingCooldowns() {
    }

    public static Optional<CooldownSchedule> hitAndRun(int points) {
        return ScalingSkillMath.effectivePoints(points) == 0 ? Optional.empty() : fixed(8);
    }

    public static Optional<CooldownSchedule> guardOrPenetration(int points) {
        return switch (ScalingSkillMath.effectivePoints(points)) {
            case 0 -> Optional.empty();
            case 1 -> fixed(7);
            case 2 -> fixed(6);
            case 3 -> alternating(5, 6);
            case 4 -> fixed(5);
            case 5 -> alternating(4, 5);
            case 6 -> fixed(4);
            case 7 -> alternating(3, 4);
            case 8 -> fixed(3);
            default -> throw new IllegalStateException("Unexpected effective points");
        };
    }

    private static Optional<CooldownSchedule> fixed(int cooldown) {
        return Optional.of(new CooldownSchedule(cooldown, cooldown));
    }

    private static Optional<CooldownSchedule> alternating(int firstCooldown, int secondCooldown) {
        return Optional.of(new CooldownSchedule(firstCooldown, secondCooldown));
    }

    public record CooldownSchedule(int firstCooldown, int secondCooldown) {
        public CooldownSchedule {
            if (firstCooldown < 0 || secondCooldown < firstCooldown) {
                throw new IllegalArgumentException("Invalid cooldown schedule");
            }
        }

        public boolean alternates() {
            return firstCooldown != secondCooldown;
        }
    }
}
