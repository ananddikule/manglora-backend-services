package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.FurnitureProfile;
import com.janmeterai.service.mangalora_services.model.FurnitureDelta;
import java.util.List;
import java.util.UUID;
import java.util.Map;

public interface FurnitureService {
    List<FurnitureProfile> list();
    FurnitureDelta sync(Map<UUID,Long> known);
    FurnitureProfile get(UUID id);
    FurnitureProfile create(FurnitureProfile profile);
    FurnitureProfile update(UUID id, FurnitureProfile profile);
    void delete(UUID id, long version);
}
