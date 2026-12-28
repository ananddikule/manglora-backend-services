package com.janmeterai.service.mangalora_services.model;

import java.time.Instant;
import java.util.UUID;

public record Device(UUID id, String deviceName, Instant createdAt, Instant lastUsedAt, Instant expiresAt,
                     boolean current, int sessionCount) {}
