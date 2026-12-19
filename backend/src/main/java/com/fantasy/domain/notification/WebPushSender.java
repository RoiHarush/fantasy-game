package com.fantasy.domain.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.PushService;
import org.apache.http.HttpResponse;
import org.apache.http.util.EntityUtils;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import java.security.GeneralSecurityException;
import java.net.URI;
import java.security.Security;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class WebPushSender {
    private static final Logger log = LoggerFactory.getLogger(WebPushSender.class);

    private final PushSubscriptionRepository repository;
    private final ObjectMapper objectMapper;
    private final PushService pushService;

    enum Outcome { PUSH, NO_SUBSCRIPTION, PUSH_REJECTED, PUSH_FAILED }

    @Autowired
    public WebPushSender(
            PushSubscriptionRepository repository,
            ObjectMapper objectMapper,
            @Value("${app.web-push.vapid.public-key:}") String publicKey,
            @Value("${app.web-push.vapid.private-key:}") String privateKey,
            @Value("${app.web-push.vapid.subject:mailto:admin@example.com}") String subject
    ) throws GeneralSecurityException {
        this(repository, objectMapper, configuredService(publicKey, privateKey, subject));
    }

    WebPushSender(PushSubscriptionRepository repository, ObjectMapper objectMapper, PushService pushService) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.pushService = pushService;
    }

    private static PushService configuredService(String publicKey, String privateKey, String subject)
            throws GeneralSecurityException {
        if (publicKey == null || publicKey.isBlank() || privateKey == null || privateKey.isBlank()) {
            return null;
        }
        registerBouncyCastleProvider();
        return new PushService(publicKey.trim(), privateKey.trim(), subject.trim());
    }

    private static void registerBouncyCastleProvider() {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    public boolean send(int userId, NotificationEvent event) {
        return deliver(userId, event) == Outcome.PUSH;
    }

    Outcome deliver(int userId, NotificationEvent event) {
        if (pushService == null) {
            log.debug("Push delivery skipped because VAPID is not configured: eventId={}", event.eventId());
            return Outcome.NO_SUBSCRIPTION;
        }

        String payload = payload(event);
        Outcome outcome = Outcome.NO_SUBSCRIPTION;
        List<PushSubscriptionEntity> changedSubscriptions = new ArrayList<>();
        for (PushSubscriptionEntity subscription : repository.findAllByUser_IdAndDisabledAtIsNull(userId)) {
            try {
                Notification notification = new Notification(
                        subscription.getEndpoint(),
                        subscription.getP256dh(),
                        subscription.getAuthSecret(),
                        payload
                );
                HttpResponse response = pushService.send(notification);
                int status = response.getStatusLine().getStatusCode();
                EntityUtils.consumeQuietly(response.getEntity());
                if (status >= 200 && status < 300) {
                    subscription.setLastSuccessAt(LocalDateTime.now());
                    changedSubscriptions.add(subscription);
                    outcome = Outcome.PUSH;
                } else if (status == 404 || status == 410) {
                    subscription.setDisabledAt(LocalDateTime.now());
                    changedSubscriptions.add(subscription);
                } else {
                    // A 403 can also be a server configuration problem. Keep the subscription
                    // usable and continue to other devices without retrying this event.
                    if (outcome != Outcome.PUSH) outcome = Outcome.PUSH_REJECTED;
                    log.warn("Push provider rejected event: eventId={}, subscriptionId={}, provider={}, status={}",
                            event.eventId(), subscription.getId(), provider(subscription.getEndpoint()), status);
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                if (outcome == Outcome.NO_SUBSCRIPTION) outcome = Outcome.PUSH_FAILED;
                log.warn("Push delivery was interrupted: eventId={}, subscriptionId={}",
                        event.eventId(), subscription.getId(), exception);
                break;
            } catch (Exception exception) {
                if (outcome == Outcome.NO_SUBSCRIPTION) outcome = Outcome.PUSH_FAILED;
                log.warn("Push delivery failed: eventId={}, subscriptionId={}, cause={}",
                        event.eventId(), subscription.getId(), exception.getClass().getSimpleName());
            }
        }
        if (!changedSubscriptions.isEmpty()) {
            repository.saveAll(changedSubscriptions);
        }
        return outcome;
    }

    private static String provider(String endpoint) {
        String host = URI.create(endpoint).getHost();
        if ("fcm.googleapis.com".equals(host)) return "FCM";
        if ("web.push.apple.com".equals(host)) return "Apple";
        if (host != null && host.endsWith(".push.services.mozilla.com")) return "Mozilla";
        return "other";
    }

    private String payload(NotificationEvent event) {
        try {
            return objectMapper.writeValueAsString(Map.of(
                    "eventId", event.eventId(),
                    "type", event.type(),
                    "title", event.title(),
                    "body", event.body(),
                    "url", event.url()
            ));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize push notification", exception);
        }
    }
}
