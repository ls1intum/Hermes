# Security Policy

## Reporting a vulnerability

Please do not report security vulnerabilities in public issues or pull requests.

Use GitHub's private vulnerability reporting instead: open the
[Security tab](https://github.com/ls1intum/Hermes/security) of this repository and choose **Report a vulnerability**.
Include what you found, how to reproduce it and what you expect the impact to be. We will acknowledge your report and keep
you informed while we work on a fix.

## Supported versions

Hermes is deployed continuously from `main`; only the latest build (the `latest` image) receives security fixes.

## Scope notes

The relay endpoints (`/api/push_notification/send_apns` and `/send_firebase`) are intentionally unauthenticated, because a
shared secret cannot be distributed to every Artemis installation. Notification payloads are encrypted end to end between
the Artemis server and the app, so the relay never sees their content. Reports about the missing authentication alone are
therefore expected behaviour; reports about ways to bypass the request limits, read or tamper with payloads, or reach other
systems through the relay are very welcome.
