package com.alphaz.orderflow.identity.dto;

import java.time.Instant;
import java.util.UUID;

import com.alphaz.orderflow.identity.entity.User;
import com.alphaz.orderflow.identity.entity.UserRole;

public record UserResponse(UUID id, String name, String email, UserRole role, Instant createdAt) {

    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getName(), user.getEmail(),
                user.getRole(), user.getCreatedAt());
    }
}
