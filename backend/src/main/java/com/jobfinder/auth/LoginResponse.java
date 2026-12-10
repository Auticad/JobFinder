package com.jobfinder.auth;

import com.jobfinder.user.UserDto;

public record LoginResponse(String token, String tokenType, long expiresIn, UserDto user) {}
