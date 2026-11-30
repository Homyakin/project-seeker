package ru.homyakin.seeker.game.event.pve;

import java.util.Map;

/** Ephemeral technical generation metadata, separate from displayed character power. */
public record PveScalingDiagnostics(
    double participantAssessment,
    Map<String, Double> parameters
) {
    public PveScalingDiagnostics {
        requireFiniteNonNegative(participantAssessment);
        parameters = Map.copyOf(parameters);
        parameters.values().forEach(PveScalingDiagnostics::requireFiniteNonNegative);
    }

    private static void requireFiniteNonNegative(double value) {
        if (!Double.isFinite(value) || value < 0) {
            throw new IllegalArgumentException("Scaling diagnostic values must be finite and nonnegative: " + value);
        }
    }
}
