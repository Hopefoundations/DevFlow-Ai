package com.devflow.auth.service;

import com.devflow.auth.domain.User;
import com.devflow.auth.dto.AuthDtos.ChangePasswordRequest;
import com.devflow.auth.dto.AuthDtos.UpdateProfileRequest;
import com.devflow.auth.dto.AuthDtos.UserDto;
import com.devflow.auth.repository.UserRepository;
import com.devflow.common.error.ApiException;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class UserService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AuthService authService;

    public UserService(UserRepository users, PasswordEncoder passwordEncoder, AuthService authService) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.authService = authService;
    }

    @Transactional(readOnly = true)
    public UserDto getProfile(UUID userId) {
        return UserMapper.toDto(load(userId));
    }

    @Transactional
    public UserDto updateProfile(UUID userId, UpdateProfileRequest request) {
        User user = load(userId);
        user.setDisplayName(request.displayName().trim());
        return UserMapper.toDto(user);
    }

    /** Changing the password also signs the user out everywhere else (revokes all refresh tokens). */
    @Transactional
    public void changePassword(UUID userId, ChangePasswordRequest request) {
        User user = load(userId);
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw ApiException.badRequest("Current password is incorrect");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        authService.revokeAllSessions(userId);
    }

    @Transactional(readOnly = true)
    public List<UserDto> listAll() {
        return users.findAll(Sort.by("createdAt")).stream().map(UserMapper::toDto).toList();
    }

    public User load(UUID userId) {
        return users.findById(userId).orElseThrow(() -> ApiException.notFound("User"));
    }
}
