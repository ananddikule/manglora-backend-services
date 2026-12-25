package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.MakeupProfile;
import com.janmeterai.service.mangalora_services.model.MakeupDelta;
import java.util.List;
import java.util.UUID;
import java.util.Map;

public interface MakeupService {
    List<MakeupProfile> list();
    MakeupDelta sync(Map<UUID,Long> known);
    MakeupProfile get(UUID id);
    MakeupProfile create(MakeupProfile profile);
    MakeupProfile update(UUID id, MakeupProfile profile);
    void delete(UUID id, long version);
}
