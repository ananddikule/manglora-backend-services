package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.PhotographerProfile;
import com.janmeterai.service.mangalora_services.model.PhotographerDelta;
import java.util.List;
import java.util.UUID;
import java.util.Map;

public interface PhotographerService {
    List<PhotographerProfile> list();
    PhotographerDelta sync(Map<UUID,Long> known);
    PhotographerProfile get(UUID id);
    PhotographerProfile create(PhotographerProfile profile);
    PhotographerProfile update(UUID id, PhotographerProfile profile);
    void delete(UUID id, long version);
}
