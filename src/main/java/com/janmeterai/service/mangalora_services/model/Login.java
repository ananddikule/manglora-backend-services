package com.janmeterai.service.mangalora_services.model;

public record Login(String accessToken, long expiresAt, String refreshToken, long refreshExpiresAt, Account user) {}
