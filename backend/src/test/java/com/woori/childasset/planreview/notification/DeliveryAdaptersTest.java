package com.woori.childasset.planreview.notification;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;

import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.http.*;
import java.time.YearMonth;
import java.util.*;

class DeliveryAdaptersTest {
    @Test
    void catchUpAcknowledgesOnlyAfterDetectionSucceeds() {
        var source = mock(MonthlySignalBatch.Source.class);
        var changes = mock(ChangeNotificationService.class);
        var job = new MonthlySignalBatch(provider(source), changes);
        var confirmed =
                new ChangeNotificationService.ConfirmedMonth(
                        UUID.randomUUID(),
                        "scope",
                        UUID.randomUUID(),
                        new MonthlyCapacityDetector.Baseline(YearMonth.of(2025, 12), 500000),
                        YearMonth.of(2026, 3),
                        true);
        when(source.pending(100))
                .thenReturn(List.of(new MonthlySignalBatch.Signal("sequence", confirmed)));
        when(changes.onMonthlyCapacityConfirmed(eq(confirmed), any()))
                .thenThrow(new IllegalStateException())
                .thenReturn(Optional.empty());
        assertThatThrownBy(job::catchUp).isInstanceOf(IllegalStateException.class);
        verify(source, never()).acknowledge(any());
        job.catchUp();
        verify(source).acknowledge("sequence");
    }

    @ParameterizedTest
    @CsvSource({
        "200,ACCEPTED",
        "429,TEMPORARILY_REJECTED",
        "503,TEMPORARILY_REJECTED",
        "400,REJECTED",
        "500,UNKNOWN"
    })
    void providerStatusHasExplicitRetryMeaning(int status, PushSender.Outcome expected)
            throws Exception {
        var fixture = new PushFixture();
        HttpResponse<Void> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        doReturn(response).when(fixture.client).send(any(), any());
        assertThat(fixture.sender.send(fixture.event, MonthlyCapacityDetector.Result.DECREASE))
                .isEqualTo(expected);
        var request = org.mockito.ArgumentCaptor.forClass(HttpRequest.class);
        verify(fixture.client).send(request.capture(), any());
        assertThat(request.getValue().uri().getHost()).isEqualTo("fcm.googleapis.com");
    }

    @Test
    void withdrawnDeviceAndTimeoutAreDifferentOutcomes() throws Exception {
        var fixture = new PushFixture();
        when(fixture.devices.authorizedToken(fixture.event, fixture.device))
                .thenReturn(Optional.empty());
        assertThat(fixture.sender.send(fixture.event, MonthlyCapacityDetector.Result.INCREASE))
                .isEqualTo(PushSender.Outcome.REJECTED);
        verifyNoInteractions(fixture.client);
        when(fixture.devices.authorizedToken(fixture.event, fixture.device))
                .thenReturn(Optional.of("test-device"));
        doThrow(new IOException()).when(fixture.client).send(any(), any());
        assertThat(fixture.sender.send(fixture.event, MonthlyCapacityDetector.Result.INCREASE))
                .isEqualTo(PushSender.Outcome.UNKNOWN);
    }

    @SuppressWarnings("unchecked")
    static <T> ObjectProvider<T> provider(T value) {
        ObjectProvider<T> bean = mock(ObjectProvider.class);
        when(bean.getIfAvailable()).thenReturn(value);
        return bean;
    }

    static class PushFixture {
        UUID event = UUID.randomUUID(), device = UUID.randomUUID();
        HttpClient client = mock(HttpClient.class);
        FcmPushSender.Devices devices = mock(FcmPushSender.Devices.class);
        JdbcTemplate db = mock(JdbcTemplate.class);
        FcmPushSender sender =
                new FcmPushSender(
                        provider(devices),
                        provider(() -> "test-credential"),
                        db,
                        new ObjectMapper(),
                        "test-project",
                        client);

        PushFixture() {
            when(db.queryForObject(anyString(), eq(String.class), eq(event.toString())))
                    .thenReturn(device.toString());
            when(devices.authorizedToken(event, device)).thenReturn(Optional.of("test-device"));
        }
    }
}
