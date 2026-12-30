package com.lifeloop.notification;

/**
 * Transport adapter for sending RFC 8291 encrypted Web Push messages.
 * Extracted as an interface so integration tests can verify delivery, expiration (404/410),
 * and failure retry logic deterministically without external internet calls.
 */
public interface WebPushTransportClient {

    record PushSendResult(
            int statusCode,
            boolean success,
            boolean expiredOrInvalid,
            String errorMessage
    ) {}

    PushSendResult send(String endpointUrl, byte[] encryptedBody, String authorizationHeader, int ttlSeconds);
}
