package ru.homyakin.seeker.game.item.storm;

/** Cumulative item growth. */
public final class ItemProgression {
    private static final int GROWTH_DIVISOR = 60;
    private static final int HALF_DIVISOR = GROWTH_DIVISOR / 2;

    private ItemProgression() {
    }

    public static int valueAtLevel(int base, int level) {
        if (base < 0) {
            throw new IllegalArgumentException("Base value must be non-negative: " + base);
        }
        if (level < 0) {
            throw new IllegalArgumentException("Enhance level must be non-negative: " + level);
        }
        if (base == 0 || level == 0) {
            return base;
        }
        final var scaledNumerator = Math.addExact(Math.multiplyExact((long) level, base), HALF_DIVISOR);
        final var increase = scaledNumerator / GROWTH_DIVISOR;
        return Math.toIntExact(Math.addExact((long) base, increase));
    }

}
