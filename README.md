<div align="center">
    <h1 align="center">Artemis-Notifications</h1>
</div>

Notification Relay for Artemis Push Notifications.  
Allows secure and private push notifications from [Artemis](https://github.com/ls1intum/Artemis) to the mobile apps for [iOS](https://github.com/ls1intum/artemis-ios) and [Android](https://github.com/ls1intum/artemis-android).

![](hermes-system-decomposition.png)

### How to run:
1. Replace placeholder values `<...>` in Docker-Compose file
2. Adjust port if necessary
3. Run `docker-compose up`

### Further Information on Dockerfile

To run the services as an APNS relay the following Environment Variables are required (token-based authentication, as described [here](https://developer.apple.com/documentation/usernotifications/establishing-a-token-based-connection-to-apns)):
- APNS_TOKEN_KEY_PATH: String - Path to the APNs signing key (.p8 file) inside the container
- APNS_TEAM_ID: String - The Apple Developer Team ID that owns the key
- APNS_KEY_ID: String - The Key ID of the APNs signing key
- APNS_PROD_ENVIRONMENT: Bool - True if it should use the Production APNS Server (Default false)

Optionally, one relay can serve both TestFlight/App Store builds (production device tokens) and Xcode debug builds (sandbox device tokens):
- APNS_FALLBACK_ENVIRONMENT_ENABLED: Bool - If true, a notification that the APNS server selected by APNS_PROD_ENVIRONMENT rejects as `BadDeviceToken` is retried once on the other APNS server (Default false)

Leave it off for a relay that must only talk to the Production APNS Server. The fallback needs a signing key that Apple allows for both environments (Sandbox & Production). It never affects the health endpoint; if the key is not valid for the other environment, those tokens are simply rejected.

Furthermore the <APNS_Key>.p8 needs to be mounted into the Docker under the above specified path.
The provided docker-compose.yml does this for you: it sets APNS_TOKEN_KEY_PATH itself and mounts the key from the host path given in APNS_KEY_PATH (see example.env).


To run the services as a Firebase relay the following Environment Variable is required:
- GOOGLE_APPLICATION_CREDENTIALS: String - Path to the firebase.json
Furthermore the Firebase.json needs to be mounted into the Docker under the above specified path.

To run both APNS and Firebase configure the Environment Variables for both.

### Running as a non-root user (optional)

The image contains an unprivileged user `hermes` (uid/gid 10001) but starts as root by default, because the key files are usually only readable by root. To harden a deployment, make the mounted APNs signing key and Firebase credentials readable by uid 10001 **first**:

```bash
sudo chown 10001:10001 /opt/hermes/AuthKey_<apns_key_id>.p8 /opt/hermes/artemis.json
sudo chmod 400 /opt/hermes/AuthKey_<apns_key_id>.p8 /opt/hermes/artemis.json
```

then run the container with `user: "10001:10001"` (commented out in `docker-compose.yml`). If you switch before the files are readable, the relay starts but both providers are unavailable: the log shows `Permission denied`, `/api/health` reports `isApnsConnected` and `isFirebaseConnected` as `false`, and sends return 503. Note that the Docker `HEALTHCHECK` (`/api/push_notification/alive`) only proves that the process is up, so it stays healthy in that case; check `/api/health` instead.

### Image tags and rollback

Pushing a version tag such as `1.1.0` publishes the release image `ghcr.io/ls1intum/hermes:1.1.0`. Deploy a version tag instead of `latest`: `latest` moves with every build of `main`, so a restart or pull could pick up an unreleased change. To roll back, deploy the previous version tag again.

Builds of `main` are also published as `latest`, as `main` and as an immutable `sha-<short commit>` tag, which pins an exact build between releases. Only builds made after the `sha-` tag was introduced have one.

### Request limits

The relay endpoints are not authenticated, so requests are bounded to keep a single request from holding an arbitrary amount of memory:

- `initializationVector` at most 128 characters, `payloadCipherText` at most 4096, `token` at most 512 (APNs and FCM cap the whole payload at 4096 bytes, so no deliverable notification is rejected).
- `token` may only contain letters, digits and `- _ : .`, which covers both APNs (hexadecimal) and FCM tokens.
- A Firebase batch holds at most 500 notifications. An entry in a batch that breaks the rules above is dropped and the remaining entries are relayed, so one malformed device token cannot stop the others from being notified (a batch without any valid entry is answered with `400`). A single APNs request that breaks them is answered with `400`.
- The request body may be at most 4 MB, which fits the largest valid batch (about 2.5 MB); larger requests are answered with `413`. Set `hermes.max-request-size` (`HERMES_MAX_REQUEST_SIZE`, e.g. `8MB`) to change it.

### Optional APNs settings

All of these can also be set via environment variables (e.g. `apns.alert-priority` -> `APNS_ALERT_PRIORITY`, which `docker-compose.yml` passes through); defaults are in `hermes/src/main/resources/application.properties`:
- `apns.topic` - the app's bundle identifier (default `de.tum.cit.ase.artemis`)
- `apns.expiration-days` - how long APNs retries delivery to an offline device (default 7)
- `apns.alert-priority` - delivery priority of visible notifications, `10` (immediately) or `5` (may be delayed to save power); default 10. Background notifications always use 5.

Before Hermes defaulted to 10, visible iOS notifications were sent with priority 5. To keep that behaviour, set `APNS_ALERT_PRIORITY=5`.

### Optional Firebase settings

Like the APNs settings, this can also be set via an environment variable (`firebase.android-priority` -> `FIREBASE_ANDROID_PRIORITY`, passed through by `docker-compose.yml`):
- `firebase.android-priority` - delivery priority on Android, `high` (FCM attempts immediate delivery, also waking the device from Doze; default) or `normal` (may be delayed until the device leaves Doze). FCM may deprioritise high-priority messages of an app instance that do not result in a visible notification.

Before this setting existed, Hermes sent every Android notification with FCM's default priority for data messages, `normal`. To keep that behaviour, set `FIREBASE_ANDROID_PRIORITY=normal`.

### Metrics

Queue depth and active workers per provider (`executor_queued_tasks`, `executor_active_threads`) as well as the number of requests answered with 503 because the queue was full (`hermes_send_rejected_total`) or the response timeout fired (`hermes_send_timeouts_total`) are exposed in Prometheus format at `/actuator/prometheus` on the **management port 8081**. That port is not published by `docker-compose.yml`, so it is not reachable through the public relay port; change it with `MANAGEMENT_SERVER_PORT` (the relay does not start if the port is already in use; this matters for host networking only), and scrape it from the Docker network (e.g. a Prometheus container in the same compose network) or publish it to localhost only (`127.0.0.1:8081:8081`).

### Request validation

`send_apns` and `send_firebase` answer `400 Bad Request` when `initializationVector`, `payloadCipherText` or `token` is missing or empty (`apiType` is not validated).