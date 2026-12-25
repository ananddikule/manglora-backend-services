package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.HallProfile;
import com.janmeterai.service.mangalora_services.model.HallDelta;
import java.util.List;
import java.util.UUID;
import java.util.Map;

public interface HallService {
    List<HallProfile> list();
    HallDelta sync(Map<UUID,Long> known);
    HallProfile get(UUID id);
    HallProfile create(HallProfile profile);
    HallProfile update(UUID id, HallProfile profile);
    void delete(UUID id, long version);
}
