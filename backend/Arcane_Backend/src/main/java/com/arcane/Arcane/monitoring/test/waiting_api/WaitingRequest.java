package com.arcane.Arcane.monitoring.test.waiting_api;

import jakarta.validation.constraints.NotBlank;

public record WaitingRequest(@NotBlank String name, @NotBlank String phone) {}
