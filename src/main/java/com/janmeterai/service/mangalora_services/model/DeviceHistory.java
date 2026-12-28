package com.janmeterai.service.mangalora_services.model;

import java.time.Instant;
import java.util.UUID;

/** The latest event identifies the group and anchors its detail pages. */
public record DeviceHistory(UUID id, String deviceName, boolean current, Instant started, String status,
                            long activityCount, long activeCount, long failedCount, long reportedCount,
                            long tokenReuseCount) {}
