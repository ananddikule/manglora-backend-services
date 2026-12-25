package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.FloristProfile;
import com.janmeterai.service.mangalora_services.model.FloristDelta;
import java.util.List;
import java.util.UUID;
import java.util.Map;

public interface FloristService {
    List<FloristProfile> list();
    FloristDelta sync(Map<UUID,Long> known);
    FloristProfile get(UUID id);
    FloristProfile create(FloristProfile profile);
    FloristProfile update(UUID id, FloristProfile profile);
    void delete(UUID id, long version);
}
