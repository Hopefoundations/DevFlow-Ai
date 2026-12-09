package com.devflow.auth.service;

import com.devflow.auth.domain.Role;
import com.devflow.auth.domain.User;
import com.devflow.auth.dto.AuthDtos.UserDto;
import com.devflow.auth.dto.AuthDtos.UserSummary;

public final class UserMapper {

    private UserMapper() {
    }

    public static UserDto toDto(User user) {
        return new UserDto(user.getId(), user.getEmail(), user.getDisplayName(),
                user.getRoles().stream().map(Role::getName).sorted().toList(), user.getCreatedAt());
    }

    public static UserSummary toSummary(User user) {
        return user == null ? null : new UserSummary(user.getId(), user.getEmail(), user.getDisplayName());
    }
}
