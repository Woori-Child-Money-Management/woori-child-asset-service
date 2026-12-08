package com.woori.childasset.planreview;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.UUID;

/** 하락 안내 채팅. 기존 검토 API와 같은 인증·오류 형식을 쓴다. */
@RestController
@RequestMapping({"", "/api/v1"})
public class ReviewChatController {
    public record Chat(UUID childId, String message) {}

    private final ReviewChatService chat;

    public ReviewChatController(ReviewChatService chat) {
        this.chat = chat;
    }

    @PostMapping("/review-events/{eventId}/chat")
    public ReviewResponses.Data<ReviewChatService.ChatReply> chat(
            Principal principal, @PathVariable UUID eventId, @RequestBody Chat body) {
        return new ReviewResponses.Data<>(chat.chat(user(principal), eventId, body.childId(), body.message()));
    }

    private static UUID user(Principal principal) {
        try {
            return UUID.fromString(principal.getName());
        } catch (IllegalArgumentException | NullPointerException failure) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
    }
}
