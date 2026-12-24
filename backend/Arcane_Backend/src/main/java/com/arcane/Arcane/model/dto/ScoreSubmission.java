package com.arcane.Arcane.model.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.Map;

public record ScoreSubmission(
        @NotEmpty Map<@NotBlank String, @NotNull @Min(0) @Max(100) Integer> scores
) {
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public ScoreSubmission {}
}
