package com.janmeterai.service.mangalora_services.model;

import java.time.Instant;
import java.util.UUID;

public record LoginHistoryEntry(UUID id, String event, String deviceName, boolean newDevice, String ip,
             Instant started, Instant lastSeen, Instant ended, String status,long durationSeconds,
             boolean current, boolean reported){}
