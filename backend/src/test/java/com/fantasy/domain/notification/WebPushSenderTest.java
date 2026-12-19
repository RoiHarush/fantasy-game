package com.fantasy.domain.notification;

import com.fasterxml.jackson.databind.ObjectMapper;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.PushService;
import org.apache.http.HttpVersion;
import org.apache.http.message.BasicHttpResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WebPushSenderTest {
    private final PushSubscriptionRepository repo = mock(PushSubscriptionRepository.class);
    private final PushService provider = mock(PushService.class);
    private final WebPushSender sender = new WebPushSender(repo, new ObjectMapper(), provider);
    private final NotificationEvent event = NotificationEvents.windowOpeningSoon(4L, 3);

    @Test
    void forbiddenDoesNotDisableSubscriptionOrRetry() throws Exception {
        var device = device("one");
        when(repo.findAllByUser_IdAndDisabledAtIsNull(7)).thenReturn(List.of(device));
        when(provider.send(any(Notification.class))).thenReturn(response(403));
        try (var ignored = mockConstruction(Notification.class)) {
            assertEquals(WebPushSender.Outcome.PUSH_REJECTED, sender.deliver(7, event));
        }
        verify(provider).send(any(Notification.class));
        assertNull(device.getDisabledAt());
        assertNull(device.getLastSuccessAt());
        verify(repo, never()).saveAll(any());
    }

    @Test
    void expiredAndRejectedDevicesDoNotBlockOtherDevices() throws Exception {
        var expired = device("expired");
        var working = device("working");
        var rejected = device("rejected");
        when(repo.findAllByUser_IdAndDisabledAtIsNull(7)).thenReturn(List.of(expired, working, rejected));
        when(provider.send(any(Notification.class))).thenReturn(response(410), response(201), response(403));
        try (var ignored = mockConstruction(Notification.class)) {
            assertTrue(sender.send(7, event));
        }
        assertNotNull(expired.getDisabledAt());
        assertNotNull(working.getLastSuccessAt());
        assertNull(rejected.getDisabledAt());
        verify(repo).saveAll(List.of(expired, working));
    }

    private PushSubscriptionEntity device(String id) {
        var device = new PushSubscriptionEntity();
        device.setEndpoint("https://fcm.googleapis.com/" + id);
        return device;
    }

    private BasicHttpResponse response(int status) {
        return new BasicHttpResponse(HttpVersion.HTTP_1_1, status, "test");
    }
}
