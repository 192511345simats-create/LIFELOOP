package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lifeloop.entity.Notification;
import com.lifeloop.entity.PushSubscription;
import com.lifeloop.enums.NotificationChannelType;
import com.lifeloop.enums.NotificationDeliveryStatus;
import com.lifeloop.notification.VapidKeyService;
import com.lifeloop.notification.VapidKeyService.GeneratedVapidKeys;
import com.lifeloop.notification.WebPushTransportClient;
import com.lifeloop.notification.WebPushTransportClient.PushSendResult;
import com.lifeloop.reminder.ReminderSchedulerService;
import com.lifeloop.repository.NotificationRepository;
import com.lifeloop.repository.PushSubscriptionRepository;
import jakarta.servlet.http.Cookie;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bouncycastle.jce.interfaces.ECPublicKey;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class WebPushIntegrationTest {

    private static final GeneratedVapidKeys TEST_VAPID = VapidKeyService.generateKeyPair();

    @DynamicPropertySource
    static void registerVapidProps(DynamicPropertyRegistry registry) {
        registry.add("lifeloop.notifications.vapid.public-key", TEST_VAPID::publicKeyBase64Url);
        registry.add("lifeloop.notifications.vapid.private-key", TEST_VAPID::privateKeyBase64Url);
        registry.add("lifeloop.notifications.vapid.subject", () -> "mailto:test@lifeloop.local");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PushSubscriptionRepository pushSubscriptionRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private ReminderSchedulerService schedulerService;

    @MockitoBean
    private WebPushTransportClient transportClient;

    @BeforeEach
    void resetMock() {
        reset(transportClient);
    }

    private Cookie registerAndLogin(String prefix) throws Exception {
        String email = prefix + "+" + UUID.randomUUID().toString().substring(0, 8) + "@lifeloop.local";
        String password = "PushUserPass#2026!";

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", prefix + " User",
                                "email", email,
                                "password", password
                        ))))
                .andExpect(status().isCreated());

        return mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", password,
                                "rememberMe", false
                        ))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("LIFELOOP_SESSION");
    }

    private Map<String, Object> sampleSubscriptionPayload(String endpoint) throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC", new BouncyCastleProvider());
        kpg.initialize(new ECGenParameterSpec("secp256r1"), new SecureRandom());
        KeyPair ua = kpg.generateKeyPair();
        byte[] pub = ((ECPublicKey) ua.getPublic()).getQ().getEncoded(false);
        byte[] auth = new byte[16];
        new SecureRandom().nextBytes(auth);
        Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
        return Map.of(
                "endpoint", endpoint,
                "keys", Map.of("p256dh", b64.encodeToString(pub), "auth", b64.encodeToString(auth)),
                "userAgent", "Chrome/131 TestBrowser"
        );
    }

    @Test
    void protectsEndpointsHidesPrivateKeyValidatesInputAndEnforcesUserIsolation() throws Exception {
        // Unauthenticated requests MUST return 401
        mockMvc.perform(get("/api/notifications/push/status")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/notifications/preferences")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/notifications/push/test").with(csrf())).andExpect(status().isUnauthorized());

        Cookie alice = registerAndLogin("push-iso-a");
        Cookie bob = registerAndLogin("push-iso-b");

        // Status returns public key and NEVER exposes private key
        MvcResult statusRes = mockMvc.perform(get("/api/notifications/push/status").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vapidConfigured").value(true))
                .andExpect(jsonPath("$.vapidPublicKey").value(TEST_VAPID.publicKeyBase64Url()))
                .andReturn();
        assertThat(statusRes.getResponse().getContentAsString()).doesNotContain(TEST_VAPID.privateKeyBase64Url());

        // Reject unsafe SSRF endpoint & malformed keys
        mockMvc.perform(post("/api/notifications/push/subscriptions")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sampleSubscriptionPayload("https://169.254.169.254/push"))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/notifications/push/subscriptions")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "endpoint", "https://fcm.googleapis.com/fcm/send/bad",
                                "keys", Map.of("p256dh", "short", "auth", "short")
                        ))))
                .andExpect(status().isBadRequest());

        // Alice saves subscription; sanitized summary exposes host only (not secret endpoint path)
        String secretEndpoint = "https://fcm.googleapis.com/fcm/send/alice-secret-device-token-123";
        MvcResult subRes = mockMvc.perform(post("/api/notifications/push/subscriptions")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sampleSubscriptionPayload(secretEndpoint))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeSubscriptionCount").value(1))
                .andExpect(jsonPath("$.subscriptions[0].endpointHost").value("fcm.googleapis.com"))
                .andReturn();
        assertThat(subRes.getResponse().getContentAsString()).doesNotContain("alice-secret-device-token-123");
        long aliceSubId = objectMapper.readTree(subRes.getResponse().getContentAsString())
                .path("subscriptions").get(0).path("id").asLong();

        // Bob cannot see or delete Alice's subscription
        mockMvc.perform(get("/api/notifications/push/status").cookie(bob))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeSubscriptionCount").value(0));
        mockMvc.perform(delete("/api/notifications/push/subscriptions/" + aliceSubId).with(csrf()).cookie(bob))
                .andExpect(status().isNotFound());

        // Alice can renew (upsert same endpoint) without duplicating rows
        mockMvc.perform(post("/api/notifications/push/subscriptions")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sampleSubscriptionPayload(secretEndpoint))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeSubscriptionCount").value(1));

        // Alice can delete her subscription cleanly
        mockMvc.perform(delete("/api/notifications/push/subscriptions/" + aliceSubId).with(csrf()).cookie(alice))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/notifications/push/status").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeSubscriptionCount").value(0));
    }

    @Test
    void deliversSchedulerPushDeduplicatesRespectsQuietHoursAndDeactivatesExpired410() throws Exception {
        Cookie alice = registerAndLogin("push-sched");
        String endpoint = "https://fcm.googleapis.com/fcm/send/sched-token-" + UUID.randomUUID();
        mockMvc.perform(post("/api/notifications/push/subscriptions")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sampleSubscriptionPayload(endpoint))))
                .andExpect(status().isOk());

        when(transportClient.send(anyString(), any(byte[].class), anyString(), anyInt()))
                .thenReturn(new PushSendResult(201, true, false, null));

        // Test push endpoint delivers immediately
        mockMvc.perform(post("/api/notifications/push/test").with(csrf()).cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delivered").value(true))
                .andExpect(jsonPath("$.deliveredCount").value(1));
        reset(transportClient);

        when(transportClient.send(anyString(), any(byte[].class), anyString(), anyInt()))
                .thenReturn(new PushSendResult(201, true, false, null));

        // Create a recurring reminder due right now
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        mockMvc.perform(post("/api/reminders")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Pay EB Bill",
                                "message", "Electricity bill due today",
                                "category", "BILL",
                                "recurrenceType", "MONTHLY",
                                "recurrenceInterval", 1,
                                "startDate", today.minusDays(1).toString(),
                                "dueTime", "09:00:00",
                                "timezone", "Asia/Kolkata",
                                "followUpEnabled", false
                        ))))
                .andExpect(status().isCreated());

        Instant sweepTime = Instant.now().plus(2, ChronoUnit.DAYS);
        schedulerService.processDueRemindersAt(sweepTime);
        // Re-running sweep MUST NOT duplicate push delivery
        schedulerService.processDueRemindersAt(sweepTime);

        ArgumentCaptor<String> authCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<byte[]> bodyCaptor = ArgumentCaptor.forClass(byte[].class);
        verify(transportClient, times(1)).send(anyString(), bodyCaptor.capture(), authCaptor.capture(), anyInt());
        assertThat(authCaptor.getValue()).startsWith("vapid t=").contains(", k=" + TEST_VAPID.publicKeyBase64Url());
        assertThat(bodyCaptor.getValue().length).isGreaterThan(86);

        MvcResult meRes = mockMvc.perform(get("/api/auth/me").cookie(alice)).andReturn();
        long aliceId = objectMapper.readTree(meRes.getResponse().getContentAsString()).path("user").path("id").asLong();

        List<Notification> pushRows = notificationRepository.findTop50ByOwnerIdOrderByCreatedAtDesc(aliceId).stream()
                .filter(n -> n.getChannel() == NotificationChannelType.WEB_PUSH)
                .toList();
        assertThat(pushRows).hasSize(1);
        assertThat(pushRows.get(0).getDeliveryStatus()).isEqualTo(NotificationDeliveryStatus.DELIVERED);

        // Enable quiet hours covering ALL day around now -> WEB_PUSH suppressed, IN_APP still delivered!
        LocalTime nowIst = Instant.now().atZone(ZoneId.of("Asia/Kolkata")).toLocalTime();
        mockMvc.perform(put("/api/notifications/preferences")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "inAppEnabled", true,
                                "pushEnabled", true,
                                "reminderPushEnabled", true,
                                "importantDayPushEnabled", true,
                                "quietHoursEnabled", true,
                                "quietHoursStart", nowIst.minusHours(1).withSecond(0).withNano(0).toString(),
                                "quietHoursEnd", nowIst.plusHours(2).withSecond(0).withNano(0).toString(),
                                "timezone", "Asia/Kolkata"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentlyInQuietHours").value(true));

        reset(transportClient);
        mockMvc.perform(post("/api/reminders")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Quiet Hours Check",
                                "category", "GENERAL",
                                "recurrenceType", "ONCE",
                                "recurrenceInterval", 1,
                                "startDate", today.minusDays(1).toString(),
                                "dueTime", "09:00:00",
                                "timezone", "Asia/Kolkata",
                                "followUpEnabled", false
                        ))))
                .andExpect(status().isCreated());
        schedulerService.processDueRemindersAt(Instant.now().plus(2, ChronoUnit.DAYS));

        verify(transportClient, times(0)).send(anyString(), any(byte[].class), anyString(), anyInt());
        Notification latestPush = notificationRepository.findTop50ByOwnerIdOrderByCreatedAtDesc(aliceId).stream()
                .filter(n -> n.getChannel() == NotificationChannelType.WEB_PUSH
                        && n.getTitle() != null && n.getTitle().contains("Quiet Hours Check"))
                .findFirst().orElseThrow();
        assertThat(latestPush.getDeliveryStatus()).isEqualTo(NotificationDeliveryStatus.SKIPPED);
        assertThat(latestPush.getDeliveryError()).containsIgnoringCase("quiet hours");

        // Expired subscription (HTTP 410 Gone) MUST deactivate subscription immediately
        when(transportClient.send(anyString(), any(byte[].class), anyString(), anyInt()))
                .thenReturn(new PushSendResult(410, false, true, "Subscription expired (HTTP 410)"));

        mockMvc.perform(post("/api/notifications/push/test").with(csrf()).cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delivered").value(false))
                .andExpect(jsonPath("$.deactivatedCount").value(1));

        List<PushSubscription> remainingActive = pushSubscriptionRepository.findByOwnerIdAndActiveTrue(aliceId);
        assertThat(remainingActive).isEmpty();
    }
}
