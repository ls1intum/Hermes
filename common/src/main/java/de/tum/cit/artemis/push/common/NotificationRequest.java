package de.tum.cit.artemis.push.common;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * A single encrypted push notification to relay.
 *
 * <p>The relay is reachable without authentication, so every field is bounded: it keeps one request from holding an
 * arbitrary amount of memory while it waits for a worker. The limits sit well above what the providers accept
 * (APNs and FCM both cap the whole payload at about 4 KB), so they never reject a notification that could be
 * delivered. A real {@code iv} is 24 characters (16 bytes in Base64).
 *
 * <p>The device token is placed in the request path to APNs and in the FCM request body, so it is restricted to the
 * alphabet of both token formats (APNs: hexadecimal, FCM: letters, digits, {@code - _ : .}). That rules out
 * separators and control characters that could change what the relayed request addresses.
 *
 * <p>{@code apiType} is intentionally not validated: only the APNs relay uses it, and it is ignored for Firebase.
 */
public record NotificationRequest(
        @NotEmpty @Size(max = NotificationRequest.MAX_INITIALIZATION_VECTOR_LENGTH) String initializationVector,
        @NotEmpty @Size(max = NotificationRequest.MAX_PAYLOAD_LENGTH) String payloadCipherText,
        @NotEmpty @Size(max = NotificationRequest.MAX_TOKEN_LENGTH) @Pattern(regexp = NotificationRequest.TOKEN_PATTERN) String token,
        PushNotificationApiType apiType) {

    public static final int MAX_INITIALIZATION_VECTOR_LENGTH = 128;

    public static final int MAX_PAYLOAD_LENGTH = 8192;

    public static final int MAX_TOKEN_LENGTH = 512;

    public static final String TOKEN_PATTERN = "[A-Za-z0-9_:.\\-]+";
}
