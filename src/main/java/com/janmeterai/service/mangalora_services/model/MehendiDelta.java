package com.janmeterai.service.mangalora_services.model;

import java.util.List;
import java.util.UUID;

public record MehendiDelta(List<MehendiProfile> changed, List<UUID> removed, boolean more) {}
