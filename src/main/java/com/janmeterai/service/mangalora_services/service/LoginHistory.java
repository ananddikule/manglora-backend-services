package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.DeviceHistory;
import com.janmeterai.service.mangalora_services.model.LoginHistoryEntry;
import com.janmeterai.service.shared.UserEntity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface LoginHistory {
    void record(UUID id, UserEntity user, String event, String device, Instant start, Instant expiry);
    void seen(UUID id);
    void end(UUID user, UUID id, String reason);
    void endAll(UUID user, String reason);
    boolean report(UUID user, UUID id);
    UUID laterLogin(UUID user, UUID current);
    List<DeviceHistory> devices(UUID user, UUID current, int page);
    List<LoginHistoryEntry> page(UUID user, UUID current, int page, UUID anchor);
}
