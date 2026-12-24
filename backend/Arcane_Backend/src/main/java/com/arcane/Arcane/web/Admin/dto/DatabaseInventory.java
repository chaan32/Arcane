package com.arcane.Arcane.web.Admin.dto;

import java.time.Instant;
import java.util.List;

public record DatabaseInventory(Instant checkedAt, Store mysql, Store mongodb) {
    public record Store(boolean available, List<Entry> entries) {}
    public record Entry(String name, Long count) {}
}
