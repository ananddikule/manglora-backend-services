package com.janmeterai.service.mangalora_services.model;

import java.util.List;
import java.util.UUID;

public record FurnitureDelta(List<FurnitureProfile> changed, List<UUID> removed, boolean more) {}
