package com.cinepulse.user;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.common.PageResponse;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administrative user management endpoints guarded by {@code ROLE_ADMIN}.
 * Actor identity comes exclusively from the authenticated {@link AuthenticatedUser} principal.
 */
@RestController
@RequestMapping("/api/v1/admin/users")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminUserController {

    private final UserService userService;
    private final AdminRoleService adminRoleService;

    public AdminUserController(UserService userService, AdminRoleService adminRoleService) {
        this.userService = userService;
        this.adminRoleService = adminRoleService;
    }

    @GetMapping
    public ResponseEntity<PageResponse<UserDtos.AdminUserSummaryDto>> listUsers(
            @RequestParam(name = "search", required = false) String search,
            @RequestParam(name = "role", required = false) String role,
            @RequestParam(name = "isActive", required = false) Boolean isActive,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "12") int size
    ) {
        return ResponseEntity.ok(userService.listUsers(search, role, isActive, page, size));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<UserDtos.UserStatusResponse> updateUserStatus(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id,
            @Valid @RequestBody UserDtos.UpdateUserStatusRequest request
    ) {
        return ResponseEntity.ok(
                userService.updateUserStatus(actor.uid(), id, Boolean.TRUE.equals(request.isActive()))
        );
    }

    @PatchMapping("/{id}/role")
    public ResponseEntity<UserDtos.UserRoleChangeResponse> changeUserRole(
            @AuthenticationPrincipal AuthenticatedUser actor,
            @PathVariable("id") long id,
            @Valid @RequestBody UserDtos.ChangeUserRoleRequest request
    ) {
        return ResponseEntity.ok(adminRoleService.changeUserRole(actor.uid(), id, request));
    }
}
