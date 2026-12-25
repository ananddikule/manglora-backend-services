package com.janmeterai.service.mangalora_services.model;

import com.janmeterai.service.shared.UserEntity;
import com.janmeterai.service.shared.UserRole;
import java.util.UUID;

public record Account(UUID id, String username, String fullName, String mobile, String email, UserRole role, boolean active) {
    public static Account of(UserEntity u) {
        return new Account(u.getId(),u.getUsername(),u.getFullName(),u.getMobile(),u.getEmail(),u.getRole(),u.isActive());
    }
}
