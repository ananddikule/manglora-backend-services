package com.janmeterai.service.mangalora_services.model;

import com.janmeterai.service.shared.UserEntity;
import java.time.Instant;
import java.util.UUID;

public record Grant(UUID id, UserEntity user, String refreshToken, Instant expiry) {}
