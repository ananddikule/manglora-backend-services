package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.Device;
import com.janmeterai.service.mangalora_services.model.Grant;
import com.janmeterai.service.shared.UserEntity;
import java.util.List;
import java.util.UUID;

public interface DeviceSessions {
    Grant open(UserEntity user, String device, String event);
    Grant rotate(String token);
    boolean live(UUID id, UserEntity user);
    List<Device> list(UserEntity user, UUID current);
    void logoutDevice(UserEntity user, UUID current, UUID selected);
    void revoke(UUID user, UUID id, String reason);
    void revokeAll(UUID user, String reason);
}
