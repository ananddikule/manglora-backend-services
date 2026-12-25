package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.BrideGroomProfile;
import com.janmeterai.service.mangalora_services.model.BrideGroomDelta;
import java.util.List;
import java.util.UUID;
import java.util.Map;

public interface BrideGroomService {
    List<BrideGroomProfile> list();
    BrideGroomDelta sync(Map<UUID,Long> known);
    BrideGroomProfile get(UUID id);
    BrideGroomProfile create(BrideGroomProfile profile);
    BrideGroomProfile update(UUID id, BrideGroomProfile profile);
    void delete(UUID id, long version);
}
