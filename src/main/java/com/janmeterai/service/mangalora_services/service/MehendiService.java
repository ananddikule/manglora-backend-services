package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.MehendiProfile;
import com.janmeterai.service.mangalora_services.model.MehendiDelta;
import java.util.List;
import java.util.UUID;
import java.util.Map;

public interface MehendiService {
    List<MehendiProfile> list();
    MehendiDelta sync(Map<UUID,Long> known);
    MehendiProfile get(UUID id);
    MehendiProfile create(MehendiProfile profile);
    MehendiProfile update(UUID id, MehendiProfile profile);
    void delete(UUID id, long version);
}
