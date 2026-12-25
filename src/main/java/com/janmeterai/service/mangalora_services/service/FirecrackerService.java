package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.FirecrackerProfile;
import com.janmeterai.service.mangalora_services.model.FirecrackerDelta;
import java.util.List;
import java.util.UUID;
import java.util.Map;

public interface FirecrackerService {
    List<FirecrackerProfile> list();
    FirecrackerDelta sync(Map<UUID,Long> known);
    FirecrackerProfile get(UUID id);
    FirecrackerProfile create(FirecrackerProfile profile);
    FirecrackerProfile update(UUID id, FirecrackerProfile profile);
    void delete(UUID id, long version);
}
