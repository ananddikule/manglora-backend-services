package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.DecoratorProfile;
import com.janmeterai.service.mangalora_services.model.DecoratorDelta;
import java.util.List;
import java.util.UUID;
import java.util.Map;

public interface DecoratorService {
    List<DecoratorProfile> list();
    DecoratorDelta sync(Map<UUID,Long> known);
    DecoratorProfile get(UUID id);
    DecoratorProfile create(DecoratorProfile profile);
    DecoratorProfile update(UUID id, DecoratorProfile profile);
    void delete(UUID id, long version);
}
