# F50: Admin notifications

- **Status:** built
- **Repositories:** server only. The protocol and the client do not change.
- **Builds on:** F05 (accounts, registration, mail, site settings), F13 (admins), F42 (*Users* page).

## Goal

An admin enters one e-mail address on *Site settings*, and the server mails it when something happens that
admins should know about. The first and for now only such event is a new user registration: the operator
learns of every new account without looking at the *Users* page.

## Scope

In:

- One site setting, the **admin notification address**, edited on *Site settings*; empty means no
  notifications.
- One notification: **a new user registered**.
- A *Send test mail* button next to the field.

Not in:

- Further events (contact form messages are F47's own recipients; tournament or server events would be later
  features that reuse this address).
- Several addresses, per-event switches, digests. A later event that needs a switch adds it then.
- Notifications in the web UI (bell, inbox) or by any channel other than mail.

## Behaviour

### The setting

- A site setting in `site_setting`, like `registrationOpen` (F05): key `admin-notifications`, value the
  normalized address (`Usernames.normalEmail`), absent when empty. No migration is needed.
- `GET /api/site-settings` (admins only) gains `adminNotificationAddress` (string or `null`).
  `PUT /api/site-settings` accepts it: `null` leaves it unchanged, `""` clears it, anything else must be a
  valid address (`Usernames.validEmail`), otherwise `400` with field `adminNotificationAddress`. Each change is
  logged with the admin's username, as the registration switch is.
- The address is never shown to non-admins (`/api/site` does not carry it).
- `POST /api/site-settings/test-notification` (admins only) sends one test mail to the stored address and
  answers `204`; `409` when no address is set; `503` when mail cannot be sent, with the same message as every
  other mail (F05).

### Site settings page

A section **Admin notifications** below the existing switches:

- Field *Notification address* (e-mail input), with the hint "New confirmed registrations are mailed to this address.
  Leave empty for none."
- *Save* stores it, *Send test mail* sends the test mail to the saved address (disabled while the field differs
  from the saved value or is empty).
- With mail off (no `spring.mail.host`, F05) the section says that the server cannot send mail and the field
  stays editable; in yolo mode, where there is no registration, the section is not shown.
- Only existing palette colours are used.

### The registration notification

- Sent once per new account, **when its e-mail address is confirmed for the first time**: by the confirmation
  link, or by a password reset link that confirms an unconfirmed account (F05). An account that is never
  confirmed sends nothing. A registration with an address that already has an account creates nothing and sends
  no notification. The initial admin (F13), whose address counts as confirmed at setup, is no registration and
  sends none.
- Subject: `<site name>: new registration: <username>` (the `<site name>: ` prefix comes from `Mailer`).
- Body (plain text, the HTML part as for every mail):

  ```
  A new user registered:

  Username: <username>
  E-mail: <address>
  Registered: <time of registration, ISO-8601 in UTC>
  Confirmed: <time of confirmation, ISO-8601 in UTC>

  See the user:
  <site link>/admin/users/<username>
  ```

- The notification is a branch of the confirmation's stream after the account is stored as confirmed, and
  **never changes the confirmation's answer**: a failure to send it is logged at `WARN` and dropped
  (`onErrorResume`), and the user is signed in as without a notification address.
- No address set: nothing is sent and nothing is logged.
- Confirmations need a mailed link, so they are already throttled by F05's mail limits; the notification adds no
  throttle of its own.

### Language

Until F48 the mail is English, as every mail. Once F48 is built, it uses the language of the admin account whose
address it is, else English, by F48's rule for mails that no request of the recipient triggers; subject and body
come from translation keys (`mail.adminNotification.registration.*`).

## Acceptance criteria

1. An admin sets, changes and clears the notification address on *Site settings*; after a reload the page shows
   the stored value. An invalid address is refused with `400` and the field's message.
2. A non-admin gets `403` from `GET` and `PUT /api/site-settings` and from the test endpoint; `/api/site` does
   not contain the address.
3. With an address set, a registration sends no notification; confirming it produces exactly one notification
   mail, with username, e-mail address, both times and the *Users* link; with `bestnode.mail.log-only` it
   appears in the log.
4. A password reset that confirms an unconfirmed account sends the notification once; a later reset or a second
   use of a confirmation link sends none.
5. With no address set, a confirmation sends no notification. A registration with an already known e-mail
   address sends none either.
6. When the notification mail fails, the confirmation still succeeds and signs the user in; the failure is in
   the log at `WARN`.
7. *Send test mail* delivers one test mail to the stored address; without an address the endpoint answers
   `409`.
8. In yolo mode the section is not shown and `PUT /api/site-settings` keeps answering as today.
9. The ArchUnit rules, `palette.test.ts` and `DroppedSignalsExtension` stay green.

## Decisions

- **One address, not a list.** Peter asked for one field. A team that wants several readers uses a mailing
  list or alias.
- **Stored as a site setting, not configuration**, so that an admin changes it without a restart, as the
  registration switch and F47's contact recipients.
- **Separate from F47's contact recipients**, because contact messages go to whoever answers visitors, and
  notifications to whoever runs the site; they may be the same person, but need not be.
- **On confirmation, not on creation** (Peter, 2026-12-17): only real users, no mail for bots that never
  confirm.
- **Fire and forget.** A notification is informational; it must never make a confirmation fail or wait.
- No ADR: nothing here is hard to reverse.

## Open questions

None. Answered by Peter on 2026-12-17: notify only when the address is confirmed; keep the *Send test mail*
button.
