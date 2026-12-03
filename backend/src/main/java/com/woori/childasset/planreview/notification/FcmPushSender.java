package com.woori.childasset.planreview.notification;

import static com.woori.childasset.planreview.integration.ReviewPartners.connected;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Component
@ConditionalOnProperty(name = "be4.push.mode", havingValue = "fcm")
public class FcmPushSender implements PushSender {
    /** BE4가 BE1 수신 권한을 확인하고 활성 단말 한 대를 선택한다. */
    public interface Devices {
        Optional<UUID> recipient(UUID familyId, String scopeKey);

        Optional<String> authorizedToken(UUID eventId, UUID deviceId);
    }

    /** 배포 계층이 단기 FCM 권한 토큰을 제공한다. */
    public interface Credentials {
        String accessToken();
    }

    private final ObjectProvider<Devices> devices;
    private final ObjectProvider<Credentials> credentials;
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final URI endpoint;
    private final HttpClient client;

    @org.springframework.beans.factory.annotation.Autowired
    public FcmPushSender(
            ObjectProvider<Devices> devices,
            ObjectProvider<Credentials> credentials,
            JdbcTemplate db,
            ObjectMapper json,
            @Value("${be4.push.firebase-project}") String project) {
        this(
                devices,
                credentials,
                db,
                json,
                project,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
    }

    FcmPushSender(
            ObjectProvider<Devices> devices,
            ObjectProvider<Credentials> credentials,
            JdbcTemplate db,
            ObjectMapper json,
            String project,
            HttpClient client) {
        this.client = client;
        if (!project.matches("[a-zA-Z0-9-]+"))
            throw new IllegalArgumentException("Firebase 프로젝트 ID 오류");
        this.devices = devices;
        this.credentials = credentials;
        this.db = db;
        this.json = json;
        endpoint =
                URI.create("https://fcm.googleapis.com/v1/projects/" + project + "/messages:send");
    }

    @Override
    public Outcome send(UUID eventId, MonthlyCapacityDetector.Result direction) {
        String device =
                db.queryForObject(
                        "SELECT device_id FROM push_deliveries WHERE event_id=?",
                        String.class,
                        eventId.toString());
        if (device == null) return Outcome.REJECTED;
        var token = connected(devices).authorizedToken(eventId, UUID.fromString(device));
        if (token.isEmpty()) return Outcome.REJECTED;
        String body =
                json.writeValueAsString(
                        Map.of(
                                "message",
                                Map.of(
                                        "token",
                                        token.get(),
                                        "notification",
                                        Map.of("title", "우리아이첫WON", "body", "가족의 납입 계획 안내가 도착했어요."),
                                        "data",
                                        Map.of(
                                                "eventId",
                                                eventId.toString(),
                                                "path",
                                                "/review-events/" + eventId))));
        var request =
                HttpRequest.newBuilder(endpoint)
                        .timeout(Duration.ofSeconds(10))
                        .header("Authorization", "Bearer " + connected(credentials).accessToken())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();
        try {
            int code = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (code == 200) return Outcome.ACCEPTED;
            if (code == 429 || code == 503) return Outcome.TEMPORARILY_REJECTED;
            return code >= 500 ? Outcome.UNKNOWN : Outcome.REJECTED;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Outcome.UNKNOWN;
        } catch (IOException e) {
            return Outcome.UNKNOWN;
        }
    }
}
