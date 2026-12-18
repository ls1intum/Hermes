package de.tum.cit.artemis.push;

import de.tum.cit.artemis.push.apns.ApnsSendService;
import de.tum.cit.artemis.push.common.NotificationRequest;
import de.tum.cit.artemis.push.firebase.FirebaseSendPushNotificationsRequest;
import de.tum.cit.artemis.push.firebase.FirebaseSendService;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.DeferredResult;

import java.util.List;

@RestController
@RequestMapping("/api/push_notification")
public class RelayRestController {

    private static final Logger log = LoggerFactory.getLogger(RelayRestController.class);

    private final FirebaseSendService firebaseSendService;

    private final ApnsSendService apnsSendService;

    private final Validator validator;

    public RelayRestController(FirebaseSendService firebaseSendService, ApnsSendService apnsSendService, Validator validator) {
        this.firebaseSendService = firebaseSendService;
        this.apnsSendService = apnsSendService;
        this.validator = validator;
    }

    // Returns a DeferredResult so the Tomcat request thread is released immediately while the notification is
    // relayed on a bounded worker pool. The HTTP connection stays open until the send completes or the safety
    // timeout fires (then 503). This is what keeps a provider outage from starving the /api/health endpoint.
    @PostMapping("send_firebase")
    public DeferredResult<ResponseEntity<Void>> send(@Valid @RequestBody FirebaseSendPushNotificationsRequest notificationRequests) {
        List<NotificationRequest> submitted = notificationRequests.notificationRequest();
        // A batch fans out to many devices, so one malformed entry (e.g. a token a user registered with Artemis,
        // which does not validate it) must not cost the other recipients their notification: drop it, relay the rest.
        List<NotificationRequest> valid = submitted.stream().filter(this::isValid).toList();
        if (valid.size() < submitted.size()) {
            log.warn("Dropped {} of {} invalid entries from a Firebase batch", submitted.size() - valid.size(), submitted.size());
        }
        if (valid.isEmpty() && !submitted.isEmpty()) {
            DeferredResult<ResponseEntity<Void>> rejected = new DeferredResult<>();
            rejected.setResult(ResponseEntity.badRequest().build());
            return rejected;
        }
        return firebaseSendService.send(valid);
    }

    private boolean isValid(NotificationRequest request) {
        return request != null && validator.validate(request).isEmpty();
    }

    @PostMapping("send_apns")
    public DeferredResult<ResponseEntity<Void>> send(@Valid @RequestBody NotificationRequest notificationRequest) {
        return apnsSendService.send(notificationRequest);
    }

    @GetMapping("alive")
    public ResponseEntity<Void> alive() {
        return ResponseEntity.ok().build();
    }
}
