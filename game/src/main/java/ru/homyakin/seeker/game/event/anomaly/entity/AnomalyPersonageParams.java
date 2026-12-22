package ru.homyakin.seeker.game.event.anomaly.entity;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDate;
import ru.homyakin.seeker.game.event.launched.EventPersonageParams;

// A GvG merge moves participants to an event that may have started on a different day.
public record AnomalyPersonageParams(
    @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate participationDate
) implements EventPersonageParams {
}
