# F50: Verification

- **Pull requests:** server (this pull request). The protocol and the client do not change.
- **Built by:** Claude (project thread "Notify admins of new registrations")
- **Reviewed by:** a second Claude agent; fixed from its findings: a full buffer drops one notification with a
  warning instead of ending the stream, a disabled account's confirmation sends none, the failure test checks the
  WARN level

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | An admin sets, changes and clears the address; it is stored; an invalid one is refused with 400 | `AdminNotificationsTests#anAdminSetsChangesAndClearsTheAddress` (normalized, kept by another switch, 400 with field `adminNotificationAddress`, cleared with `""`) | pass |
| 2 | Non-admins get 403 from the settings and the test endpoint; `/api/site` does not carry the address | `AdminNotificationsTests#onlyAdminsSeeAndChangeTheAddress` | pass |
| 3 | No notification at registration; exactly one at confirmation with username, address, both times and the Users link | `AdminNotificationsTests#aConfirmedRegistrationIsMailedOnce` | pass |
| 4 | A reset that confirms an unconfirmed account notifies once; a later reset does not | `AdminNotificationsTests#aResetThatConfirmsAnAccountNotifiesOnce`, `#aConfirmedRegistrationIsMailedOnce` | pass |
| 5 | No address: nothing sent; a known address registers nothing and notifies nothing | `AdminNotificationsTests#withoutAnAddressNothingIsSent`, `#aConfirmedRegistrationIsMailedOnce` (`again`) | pass |
| 6 | A failed notification leaves the confirmation as it is, logged at WARN | `AdminNotificationsWithoutMailTests#aFailedNotificationLeavesTheConfirmationAsItIs` (no SMTP, not log-only) | pass |
| 7 | *Send test mail* mails the stored address; 409 without one | `AdminNotificationsTests#theTestMailGoesToTheStoredAddress`; 503 without mail in `AdminNotificationsWithoutMailTests` | pass |
| 8 | Yolo mode: no section, `PUT /api/site-settings` unchanged | the page renders the section only when `site.yolo` is false; `YoloTests` unchanged and green | pass |
| 9 | ArchUnit rules, `palette.test.ts`, `DroppedSignalsExtension` green | `./gradlew build` | pass |

Only existing named palette colours are used (`text-warning`, `text-muted-foreground`, the form's own classes).

## Deviations from the spec

- The notification is not sent inside the confirmation's own stream but handed to one stream that
  `AdminNotifications` (a `SmartLifecycle`) subscribes at the start, like the tablebase downloads. The confirmation
  therefore neither waits for nor fails with the mail, as the spec's decision "fire and forget" asks; a branch of the
  confirmation's stream would have made the user wait for SMTP. Up to 256 notifications wait in order.
- The link in the mail is `/admin/users/<user id>`, because the *Users* page (F42) addresses a user by id, not by
  username.
- `GET /api/site-settings` also answers `mailWorks`, so that the page can say when the server cannot send mail.
- An admin who confirms an account by hand on the *Users* page sends no notification: an admin did it.

## Screenshots

The *Admin notifications* section after *Send test mail*, light and dark (web UI against mocked answers):
[light](verification/notifications-light.png), [dark](verification/notifications-dark.png).
