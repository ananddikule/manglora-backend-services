package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.AnchorProfile;
import com.janmeterai.service.mangalora_services.model.AnchorDelta;
import java.util.List;
import java.util.UUID;
import java.util.Map;

public interface AnchorService {
    List<AnchorProfile> list();
    AnchorDelta sync(Map<UUID,Long> known);
    AnchorProfile get(UUID id);
    AnchorProfile create(AnchorProfile profile);
    AnchorProfile update(UUID id, AnchorProfile profile);
    void delete(UUID id, long version);
}
