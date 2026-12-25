package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.TransportProfile;
import com.janmeterai.service.mangalora_services.model.TransportDelta;
import java.util.List;
import java.util.UUID;
import java.util.Map;

public interface TransportService {
    List<TransportProfile> list();
    TransportDelta sync(Map<UUID,Long> known);
    TransportProfile get(UUID id);
    TransportProfile create(TransportProfile profile);
    TransportProfile update(UUID id, TransportProfile profile);
    void delete(UUID id, long version);
}
