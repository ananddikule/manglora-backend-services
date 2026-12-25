package com.janmeterai.service.mangalora_services.model;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record AccommodationProfile(UUID id, Long version, boolean demo, Data data) {
    public record Data(Map<String,String> fields, Map<String,List<String>> albums,
                       List<String> services, List<String> images) {}
}
