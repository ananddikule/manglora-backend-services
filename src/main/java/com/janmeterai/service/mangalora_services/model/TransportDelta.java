package com.janmeterai.service.mangalora_services.model;

import java.util.List;
import java.util.UUID;

public record TransportDelta(List<TransportProfile> changed, List<UUID> removed, boolean more) {}
