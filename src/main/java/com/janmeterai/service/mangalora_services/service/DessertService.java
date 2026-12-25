package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.DessertProfile;
import com.janmeterai.service.mangalora_services.model.DessertDelta;
import java.util.List;
import java.util.UUID;
import java.util.Map;

public interface DessertService {
    List<DessertProfile> list();
    DessertDelta sync(Map<UUID,Long> known);
    DessertProfile get(UUID id);
    DessertProfile create(DessertProfile profile);
    DessertProfile update(UUID id, DessertProfile profile);
    void delete(UUID id, long version);
}
