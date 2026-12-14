package com.jobfinder.auth;

import jakarta.validation.constraints.NotBlank;

public record LoginRequest(
        @NotBlank(message = "Username o email obbligatori") String username,
        @NotBlank(message = "Password obbligatoria") String password) {}
