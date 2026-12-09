package com.woori.childasset.planreview.notification;

import java.security.Principal;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.beans.TypeMismatchException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/me/notification-devices")
public class NotificationDeviceController {
    public record Registration(String pushToken, String platform) {}
    private final NotificationDevices devices;

    NotificationDeviceController(NotificationDevices devices) {
        this.devices = devices;
    }

    private UUID guardian(Principal principal) {
        try {
            return UUID.fromString(principal.getName());
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
    }

    @PutMapping("/{deviceId}")
    public Map<String,NotificationDevices.Registered> register(Principal principal, @PathVariable UUID deviceId,
                                                              @RequestBody Registration body) {
        return Map.of("data", devices.register(guardian(principal), deviceId, body.pushToken(), body.platform()));
    }

    @DeleteMapping("/{deviceId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void disable(Principal principal, @PathVariable UUID deviceId) {
        devices.disable(guardian(principal), deviceId);
    }

    @ExceptionHandler({ResponseStatusException.class, TypeMismatchException.class, HttpMessageNotReadableException.class})
    ResponseEntity<?> error(Exception error) {
        int status = error instanceof ResponseStatusException ex ? ex.getStatusCode().value() : 400;
        String code = switch (status) {
            case 401 -> "UNAUTHENTICATED";
            case 403 -> "FORBIDDEN";
            case 404 -> "NOT_FOUND";
            case 409 -> "DEVICE_TOKEN_CONFLICT";
            case 503 -> "UPSTREAM_UNAVAILABLE";
            default -> "INVALID_INPUT";
        };
        return ResponseEntity.status(status).body(Map.of("code",code,"message",HttpStatus.valueOf(status).getReasonPhrase(),
                "traceId",UUID.randomUUID().toString()));
    }
}
