package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.CatererProfile;
import com.janmeterai.service.mangalora_services.model.CatererDelta;
import java.util.List;
import java.util.UUID;
import java.util.Map;

public interface CatererService {
    List<CatererProfile> list();
    CatererDelta sync(Map<UUID,Long> known);
    CatererProfile get(UUID id);
    CatererProfile create(CatererProfile profile);
    CatererProfile update(UUID id, CatererProfile profile);
    void delete(UUID id, long version);
}
