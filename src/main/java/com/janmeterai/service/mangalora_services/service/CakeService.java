package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.CakeProfile;
import com.janmeterai.service.mangalora_services.model.CakeDelta;
import java.util.List;
import java.util.UUID;
import java.util.Map;

public interface CakeService {
    List<CakeProfile> list();
    CakeDelta sync(Map<UUID,Long> known);
    CakeProfile get(UUID id);
    CakeProfile create(CakeProfile profile);
    CakeProfile update(UUID id, CakeProfile profile);
    void delete(UUID id, long version);
}
