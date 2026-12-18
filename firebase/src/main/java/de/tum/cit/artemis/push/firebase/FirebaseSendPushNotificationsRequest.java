package de.tum.cit.artemis.push.firebase;

import de.tum.cit.artemis.push.common.NotificationRequest;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * A batch of notifications for FCM. The maximum matches FCM's limit of 500 messages per {@code sendEach} batch, so an
 * oversized batch is rejected while the request is bound instead of after it has been fully processed.
 *
 * <p>The entries are deliberately not validated here: one malformed entry (for example a device token a user
 * registered with Artemis, which does not validate it) must not stop the other recipients of the batch from being
 * notified. The controller drops invalid entries and relays the rest.
 */
public record FirebaseSendPushNotificationsRequest(@NotNull @Size(max = 500) List<NotificationRequest> notificationRequest) {
}
