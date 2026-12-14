package com.jobfinder.user;

public record UserDto(Long id, String username, String email, String firstName, String lastName, String role,
                      boolean mustChangePassword) {
    public static UserDto from(User u) {
        return new UserDto(u.getId(), u.getUsername(), u.getEmail(), u.getFirstName(), u.getLastName(),
                u.getRole().name(), u.isMustChangePassword());
    }
}
