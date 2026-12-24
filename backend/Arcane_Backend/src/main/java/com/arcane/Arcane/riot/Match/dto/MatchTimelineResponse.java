package com.arcane.Arcane.riot.Match.dto;

import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

public record MatchTimelineResponse(@JsonValue Map<String, List<JsonNode>> eventsByPuuid) {}
