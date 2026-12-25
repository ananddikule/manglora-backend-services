package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.AccommodationProfile;
import com.janmeterai.service.mangalora_services.model.AccommodationDelta;
import java.util.List;
import java.util.UUID;
import java.util.Map;

public interface AccommodationService {
    List<AccommodationProfile> list();
    AccommodationDelta sync(Map<UUID,Long> known);
    AccommodationProfile get(UUID id);
    AccommodationProfile create(AccommodationProfile profile);
    AccommodationProfile update(UUID id, AccommodationProfile profile);
    void delete(UUID id, long version);
}
