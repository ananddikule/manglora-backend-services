package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.DjSoundProfile;
import com.janmeterai.service.mangalora_services.model.DjSoundDelta;
import java.util.List;
import java.util.UUID;
import java.util.Map;

public interface DjSoundService {
    List<DjSoundProfile> list();
    DjSoundDelta sync(Map<UUID,Long> known);
    DjSoundProfile get(UUID id);
    DjSoundProfile create(DjSoundProfile profile);
    DjSoundProfile update(UUID id, DjSoundProfile profile);
    void delete(UUID id, long version);
}
