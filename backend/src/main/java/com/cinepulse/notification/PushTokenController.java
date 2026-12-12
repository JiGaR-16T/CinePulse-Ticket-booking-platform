package com.cinepulse.notification;

import com.cinepulse.common.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/notifications/push-tokens")
@Profile("!foundation-smoke")
public class PushTokenController {

    private final PushTokenService pushTokenService;
    private final FirebasePushDispatcher firebasePushDispatcher;

    public PushTokenController(
            PushTokenService pushTokenService,
            FirebasePushDispatcher firebasePushDispatcher
    ) {
        this.pushTokenService = pushTokenService;
        this.firebasePushDispatcher = firebasePushDispatcher;
    }

    @GetMapping
    public ResponseEntity<List<PushDtos.PushTokenResponse>> listMyDevices(
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ResponseEntity.ok(pushTokenService.listUserDevices(currentUser.uid()));
    }

    @PostMapping
    public ResponseEntity<PushDtos.PushTokenResponse> registerPushToken(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody PushDtos.RegisterPushTokenRequest request
    ) {
        PushDtos.PushTokenResponse response = pushTokenService.registerToken(
                currentUser.uid(),
                request.platform(),
                request.token(),
                request.deviceIdentifier()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @DeleteMapping
    public ResponseEntity<Void> deletePushToken(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(name = "token", required = false) String tokenParam,
            @RequestParam(name = "deviceIdentifier", required = false) String deviceIdentifierParam,
            @RequestBody(required = false) PushDtos.DeletePushTokenRequest body
    ) {
        String token = (body != null && body.token() != null && !body.token().isBlank())
                ? body.token()
                : tokenParam;
        pushTokenService.deactivateToken(currentUser.uid(), token, deviceIdentifierParam);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/test")
    public ResponseEntity<PushDtos.PushTestResponse> sendTestPush(
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ResponseEntity.ok(firebasePushDispatcher.sendTestNotification(currentUser.uid()));
    }
}
