package com.devflow.auth.web;

import com.devflow.auth.dto.AuthDtos.ChangePasswordRequest;
import com.devflow.auth.dto.AuthDtos.UpdateProfileRequest;
import com.devflow.auth.dto.AuthDtos.UserDto;
import com.devflow.auth.service.UserService;
import com.devflow.common.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/api/users/me")
    public UserDto me() {
        return userService.getProfile(CurrentUser.id());
    }

    @PatchMapping("/api/users/me")
    public UserDto updateMe(@Valid @RequestBody UpdateProfileRequest request) {
        return userService.updateProfile(CurrentUser.id(), request);
    }

    @PutMapping("/api/users/me/password")
    public ResponseEntity<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        userService.changePassword(CurrentUser.id(), request);
        return ResponseEntity.noContent().build();
    }

    /** Global-admin only (role-based access control at the application level). */
    @GetMapping("/api/admin/users")
    @PreAuthorize("hasRole('ADMIN')")
    public List<UserDto> listUsers() {
        return userService.listAll();
    }
}
