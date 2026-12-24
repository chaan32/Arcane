package com.arcane.Arcane.web.Guide.mongo;

import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;

import java.time.Instant;

@Document(collection = "guide_contents")
public record GuideContent(@MongoId(FieldType.STRING) String id, String body, Instant expiresAt) {}
