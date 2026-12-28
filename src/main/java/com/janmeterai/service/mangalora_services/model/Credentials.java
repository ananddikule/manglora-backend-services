package com.janmeterai.service.mangalora_services.model;

import com.fasterxml.jackson.annotation.JsonAlias;

public record Credentials(@JsonAlias("identifier") String username, String password) {}
