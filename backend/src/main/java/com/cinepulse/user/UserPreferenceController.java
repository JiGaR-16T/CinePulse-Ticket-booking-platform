package com.cinepulse.user;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.user.UserPreferenceDtos.UpdatePreferencesRequest;
import com.cinepulse.user.UserPreferenceDtos.UserPreferencesDto;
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
 * Authenticated user preference endpoints (theme, preferred genres & languages).
 */
@RestController
@RequestMapping("/api/v1/users/me/preferences")
@Profile("!foundation-smoke")
public class UserPreferenceController {

    private final UserPreferenceService preferenceService;

    public UserPreferenceController(UserPreferenceService preferenceService) {
        this.preferenceService = preferenceService;
    }

    @GetMapping
    public ResponseEntity<UserPreferencesDto> getMyPreferences(
            @AuthenticationPrincipal AuthenticatedUser principal
    ) {
        return ResponseEntity.ok(preferenceService.getPreferences(principal.uid()));
    }

    @PutMapping
    public ResponseEntity<UserPreferencesDto> updateMyPreferences(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody(required = false) UpdatePreferencesRequest request
    ) {
        return ResponseEntity.ok(preferenceService.upsertPreferences(principal.uid(), request));
    }
}
