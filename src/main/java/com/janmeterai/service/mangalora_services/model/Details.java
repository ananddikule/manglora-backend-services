package com.janmeterai.service.mangalora_services.model;

import com.janmeterai.service.shared.UserRole;

public record Details(String username, String fullName, String mobile, String email, String password, UserRole role, Boolean active) {}
