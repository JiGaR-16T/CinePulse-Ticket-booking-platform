package com.cinepulse.user;

import com.cinepulse.common.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authenticated self-service profile and password management endpoints.
 */
@RestController
@RequestMapping("/api/v1/users/me")
@Profile("!foundation-smoke")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping
    public ResponseEntity<UserDtos.UserProfileDto> getMyProfile(
            @AuthenticationPrincipal AuthenticatedUser principal
    ) {
        return ResponseEntity.ok(userService.getProfile(principal.uid()));
    }

    @PutMapping
    public ResponseEntity<UserDtos.UserProfileDto> updateMyProfile(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody UserDtos.UpdateProfileRequest request
    ) {
        return ResponseEntity.ok(userService.updateProfile(principal.uid(), request));
    }

    @PutMapping("/password")
    public ResponseEntity<Void> changeMyPassword(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody UserDtos.ChangePasswordRequest request
    ) {
        userService.changePassword(principal.uid(), request);
        return ResponseEntity.noContent().build();
    }
}
