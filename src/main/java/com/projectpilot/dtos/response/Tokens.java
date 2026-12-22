package com.projectpilot.dtos.response;

public record Tokens(String accessToken, String refreshToken, long expiresIn) {}
