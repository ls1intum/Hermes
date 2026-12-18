package de.tum.cit.artemis.push.firebase;

import de.tum.cit.artemis.push.common.NotificationRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * A batch of notifications for FCM. The maximum matches FCM's limit of 500 messages per {@code sendEach} batch, so an
 * oversized batch is rejected while the request is bound instead of after it has been fully processed.
 */
public record FirebaseSendPushNotificationsRequest(@NotNull @Size(max = 500) List<@NotNull @Valid NotificationRequest> notificationRequest) {
}
