package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.TentProfile;
import com.janmeterai.service.mangalora_services.model.TentDelta;
import java.util.List;
import java.util.UUID;
import java.util.Map;

public interface TentService {
    List<TentProfile> list();
    TentDelta sync(Map<UUID,Long> known);
    TentProfile get(UUID id);
    TentProfile create(TentProfile profile);
    TentProfile update(UUID id, TentProfile profile);
    void delete(UUID id, long version);
}
