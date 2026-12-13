# F13: Initial admin from the log

- **Status:** draft
- **Repositories:** server

## Goal

A new server can be used right after its first start, without a mail server and without any account
configuration: the server creates an admin account `admin` with a random initial password, writes that
password to its log, and asks for a new password and an e-mail address at the first sign-in. This replaces
F05's bootstrap account (`bestnode.account.bootstrap`), which needed a working mail server and a second
setting (`bestnode.account.admins`) before its user became an admin (Peter, 2026-12-13).

## Scope

In:

- The initial admin, created when the database has no users, with its password in the log.
- A setup page that the initial admin must pass at the first sign-in: new password, e-mail address and,
  optionally, another username.
- Admin as a flag of the account in the database, besides the configured `bestnode.account.admins`.
- `bestnode.account.bootstrap` removed.

Not in:

- Granting or taking admin rights in the UI (a later admin UI; until then a database update or
  `bestnode.account.admins`).
- Recovering a lost admin password without mail (later, with F07 operation; until then a database update,
  or a second admin through `bestnode.account.admins` who resets by mail).

## Behaviour

### At start-up

When accounts are on (not yolo mode) and the table `app_user` has **no rows**, the server creates the
initial admin:

- username `admin` (on the reserved list for registration, allowed here), no e-mail address, `admin = true`,
  `must_set_up = true`, confirmed, and a random password of 24 characters that meets the password rules
  (upper and lower case, digit, other character), stored as an Argon2id hash like every other password;
- and logs at `WARN`, once, a block that stands out:

  ```
  ================================================================
  BestNode initial admin: sign in at https://example.org/sign-in
    username: admin
    password: 7hQ-...
  You must choose a new password and give an e-mail address at the first sign-in.
  ================================================================
  ```

  The password appears only in this log entry, never in a file, the database or an HTTP answer.

While the initial admin still has `must_set_up = true`, **every start gives it a new random password**
and logs it again; the previous one stops working. So an operator who lost the log entry restarts the
server. Once the setup is done, nothing is created or logged any more.

In yolo mode nothing is created (yolo mode still refuses to start on a database with users, and the
initial admin is a user).

### First sign-in and setup

- The initial admin signs in as usual (`POST /api/session`, login `admin`). The session is restricted:
  `GET /api/account` returns `setupRequired: true`, and every other endpoint that needs an account answers
  `403` with the reason `setup` ("choose a new password and give an e-mail address first"). Spectating as a
  guest is unaffected.
- The UI then shows only the **Set up your account** page: username (prefilled `admin`, may be changed under
  the registration rules; `admin` itself stays allowed), e-mail address, new password twice, with the
  password rules ticked off as on Register.
- `PUT /api/account/setup` with `{username, email, password}`: checked as at registration (username unique,
  e-mail syntax and unique, password rules and Have I Been Pwned) and the password must differ from the
  initial one. Then the account gets the new username, address and password hash, `must_set_up = false`,
  all other sessions end, and the current session is no longer restricted.
- The e-mail address counts as confirmed without a confirmation link: the operator typed it, and admin rights
  do not hang on it. It is used for password reset; a typo is fixed with a database update (no address change
  in the UI yet, as in F05). If mail works, the server sends one "your admin account is set up" mail to it,
  so that a typo shows; a failure of that mail is only logged.

### Admins

A user is an admin when `app_user.admin` is true **or** their confirmed address is in
`bestnode.account.admins` (F05, unchanged). The initial admin needs no configuration.

### Configuration

- `bestnode.account.bootstrap` is gone. A configuration that still sets it fails at start-up with a message
  that points to the initial admin in the log, as `bestnode.link.open` does since F05.
- No new keys.

### Database

Migration `V8`: `app_user.email` becomes nullable (only the initial admin before its setup has none; the
unique constraint stays), and two columns `admin boolean not null default false` and
`must_set_up boolean not null default false`. A database with users (such as the dev server with its
bootstrap account `peter`) keeps its accounts; its admins stay admins through `bestnode.account.admins`.

## Acceptance criteria

1. On an empty database the first start creates `admin` and logs its password at `WARN` exactly once; the
   database holds only its Argon2id hash.
2. Signing in with it works; `GET /api/account` answers `setupRequired: true`, and creating a tournament or a
   client or opening the site settings answers `403` with the reason `setup`.
3. `PUT /api/account/setup` with a valid username, e-mail address and password ends the restriction; the
   account is an admin (site settings open) without `bestnode.account.admins`; signing in again needs the new
   password, and the initial one is refused.
4. A restart before the setup logs a new password and the previous one is refused. A restart after the setup
   creates and logs nothing.
5. A setup with the initial password, a weak password, a taken username or a taken e-mail address is refused
   with the rule it breaks.
6. A start on a database with users creates nothing; yolo mode on an empty database creates nothing.
7. A configuration with `bestnode.account.bootstrap` fails at start-up with a message about the initial admin.
8. Password reset by mail works for the admin after the setup, with the address it gave.
9. By hand on a local run: start on an empty database, take the password from the log, sign in, set up, open
   registration on the site settings page. Screenshots of the setup page in light and dark.

## Decisions

- **The initial password goes to the log** (Peter, 2026-12-13), as in Gitea, Jenkins and Grafana. The risk
  that logs are kept or shipped elsewhere is bounded: the password works only until the setup, only for the
  setup, and is replaced there.
- **A new password on every start until the setup**, instead of logging the same one again, so that the
  server never stores it in a readable form.
- **Admin is also a database flag**, so that the first admin needs no configuration.
  `bestnode.account.admins` stays, for operators who manage admins in configuration.
- **The bootstrap account is removed** rather than kept as a second way: one way to set up a server.

- **The e-mail address is required at the setup**, so that the admin can always reset the password by mail.
- **Log rather than an environment variable or a first-come registration** (Peter left the choice to the
  builder, 2026-12-13): an initial password from the environment stays in the deployment's configuration
  after the setup, and a first user who registers in the web UI makes whoever reaches a fresh public server
  first its admin. The log needs no configuration and its password dies at the setup.

## Open questions

None.
