# F05: Accounts

- **Status:** draft, approved when this pull request is merged
- **Repositories:** server (the spec lives here), protocol (one optional field), client (connects through a
  device authorization, shows the account it plays for).
- **Builds on:** F02 (client tokens in `hello`), F03 (spectating), F04 (tournaments, open and closed), F09
  (engines per client), F10 (the client's web UI holds the server's URL and token), F12 (no resume).
  Decided before: own registration with e-mail confirmation over SMTP, no Keycloak, PostgreSQL over R2DBC
  (ADR 0008).

## Goal

Until now every BestNode server is one open room: anyone who reaches the site may create, start and delete any
tournament and enter any client, and the clients' tokens are written into the server's configuration by hand.
Afterwards people **register** with an e-mail address they confirm, **sign in**, create their **clients** and
the clients' tokens themselves, and enter their own engines. A tournament has an **owner**, who alone (with
the site's admins) may change, start, cancel and delete it, and who decides who may **spectate** it. The site
operator decides whether guests may spectate at all and whether anyone may register.

## Scope

In:

- Registration with username, e-mail address and password; e-mail confirmation by link; sign-in and sign-out;
  password forgotten (reset by link); changing one's password.
- Sessions in the database, so that a restart or deployment signs nobody out (the "remember me" of this site).
- Clients and their tokens per user, stored only as a hash. A client gets its token by **Connect** in its own
  web UI, approved by the user in the browser on the server's site (device authorization, RFC 8628), or by
  hand from the account page. `bestnode.clients` in the configuration goes away.
- Tournament owners; **slots** instead of open/closed and max. entries (the owner's own engines, invited users,
  a number of open slots); spectating permission per tournament; the
  operator's switches for guests and for registration, admins from the configuration.
- The web UI pages for all of the above; the header shows who is signed in.
- Sending mail over SMTP (`spring-boot-starter-mail`), with a log-only mode for development.

Not in (later, or another feature):

- Passkeys (WebAuthn) and sign-in with GitHub or Google: Spring Security supports passkeys only for servlet
  applications so far; OAuth2 login works with WebFlux and can come later without changing the data model.
- Two-factor authentication, changing one's e-mail address or username, deleting one's account and what
  happens to its games (GDPR export and erasure): a later feature before going public (F08).
- Ratings, engine profiles with history across clients.
- Friend lists or groups whose members may always ask for a slot (Peter, 2026-12-12: maybe later).
- An admin UI beyond the site settings page (disabling a user is a database update until then).

## Behaviour

### What Spring gives us and what we write ourselves

Spring Security (7.x with Spring Boot 4.2) is used for everything it has for WebFlux, and only a thin layer is
our own:

| Need | From Spring Security | Our own |
|---|---|---|
| Storing passwords | `DelegatingPasswordEncoder` with `Argon2PasswordEncoder` (Argon2id) as the encoder for new hashes; the `{id}` prefix in each hash lets us raise the parameters or change the algorithm later and upgrade a hash at the next sign-in (`ReactiveUserDetailsPasswordService`) | the parameters, see "Passwords" |
| Checking a password | `UserDetailsRepositoryReactiveAuthenticationManager` over our `ReactiveUserDetailsService`; it already moves the slow hash off the event loop through a scheduler we hand it | the user lookup by R2DBC; the scheduler from a `@SchedulerWrapper` class |
| Who is signed in | `SecurityWebFilterChain`, `ServerSecurityContextRepository`, `ReactiveSecurityContextHolder` | a `ServerSecurityContextRepository` that keeps sessions in PostgreSQL (see "Sessions") |
| Authorization | `authorizeExchange` for coarse rules, `@EnableReactiveMethodSecurity` / `@PreAuthorize` for "owner or admin" | the owner and visibility checks in `tournament` |
| CSRF | `CookieServerCsrfTokenRepository` (cookie `XSRF-TOKEN`, header `X-XSRF-TOKEN`), which fits a React app | reading the cookie in the UI's fetch helper |
| Security headers | defaults (`X-Content-Type-Options`, `X-Frame-Options: DENY`, HSTS on HTTPS, `Referrer-Policy`) | a Content-Security-Policy for the bundled UI |
| Sign-out | `logout` with a handler that deletes the session row | — |
| Leaked passwords | `ReactiveCompromisedPasswordChecker` with Have I Been Pwned (k-anonymity: only 5 characters of a SHA-1 leave the server) | switch in configuration, see open question 5 |
| Registration, e-mail confirmation, password reset | **nothing**: Spring has no registration workflow | the flow below, about five endpoints and two tables |

Not used, with reasons:

- **Spring's `formLogin`**: it posts a form and redirects; a React app wants JSON and status codes. We call
  the same `ReactiveAuthenticationManager` from our own `POST /api/session`.
- **Remember-me**: Spring Security has it only for servlet applications. Sessions in the database that last
  30 days do the same job.
- **Spring Session**: for WebFlux it stores sessions only in Redis or MongoDB, a second database for one
  table. Our own session repository on R2DBC is about one class.
- **One-time-token login** (magic links): exists for WebFlux, but stores tokens only in memory, and we do not
  want password-less sign-in now.
- **Keycloak, Spring Authorization Server**: rejected in ADR 0008; BestNode must stay one container plus
  PostgreSQL.

### Words

- **User**: a person with an account; has a **username** (public: shown on tournaments, games and PGN), an
  **e-mail address** (private: never shown to others) and a password.
- **Client**: one BestNode client of a user, with a name unique per user and a token. It is shown as
  `username/client`, e.g. `peter/laptop` (this is why F02 forbade `/` in client names).
- **Admin**: a user named in `bestnode.account.admins`; may do everything an owner may do on every
  tournament.
- **Guest**: someone who is not signed in.

### Registration and confirmation

1. `POST /api/account/registration` with `{username, email, password}`. Username: 3 to 32 characters of
   `a-z 0-9 _ -`, starting with a letter, unique ignoring case, not on a short reserved list (`admin`,
   `api`, `bestnode`, ...). E-mail: syntax checked, stored lower-case, unique. Password: see "Passwords".
2. Answer `202` with the same body whether or not the e-mail address is known, so that the form does not tell
   who has an account. If it is new, the account is created **unconfirmed** and a mail with a confirmation
   link is sent. If it is known, the mail says "you already have an account" and links to password reset.
   A taken username is reported (`409`), because usernames are public anyway.
3. The link is `{site-url}/confirm#token=...` (in the fragment, so that it does not land in proxy logs). The
   page posts the token to `POST /api/account/confirmation`; the account becomes confirmed, the token is used
   up and the user is signed in.
4. A confirmation token is 32 random bytes (Base64url), stored as SHA-256, valid 24 hours, usable once.
   `POST /api/account/confirmation/resend` with `{email}` sends a new one (same neutral answer); asking again
   makes the older token invalid.
5. An unconfirmed account cannot sign in; the sign-in answers that the address is not confirmed yet and offers
   to resend. Unconfirmed accounts older than 7 days are deleted at start-up and once a day, so that their
   usernames are free again.

**Registration is closed by default** (Peter, 2026-12-12); an admin opens and closes it on the site settings
page (see "Admins"). While it is closed the registration endpoints answer `403` and the UI hides the link, and
the first account comes from `bestnode.account.bootstrap`.

### Sign-in and sessions

- `POST /api/session` with `{login, password, staySignedIn}`, where login is the username or the e-mail address. Success:
  `204` and the session cookie. Failure: `401` with one message for every reason (unknown user, wrong password,
  disabled), except "not confirmed", which only a correct password reveals.
- The **session cookie** `BESTNODE_SESSION` holds 32 random bytes; the server keeps only their SHA-256 in
  `user_session` with the user, creation, last use and expiry. Cookie: `HttpOnly`, `SameSite=Lax`, `Secure`
  and the prefix `__Host-` when the site URL is `https`. With **Stay signed in** (checked by default; Peter,
  2026-12-12: a strict password is fine when one rarely types it) the cookie is persistent and the session
  expires 30 days after its last use; without it the cookie ends with the browser and the session after 12
  hours. Last use is written at most once an hour.
- `DELETE /api/session` signs out (deletes the row, clears the cookie). "Sign out everywhere" on the account
  page deletes all of the user's sessions. Changing or resetting the password does the same, except for the
  session in which the password was changed.
- `GET /api/account` returns `{username, email, admin}` for the signed-in user, `401` for a guest. The UI
  uses it at start.
- **Throttling** against guessing: at most 10 failed sign-ins per login and per IP address in 15 minutes,
  then `429` with `Retry-After`; registration, resend and password reset at most 5 per IP and per e-mail
  address an hour. The counters are kept in memory (one server instance), the client's address comes from
  `X-Forwarded-For` only when `server.forward-headers-strategy` says the proxy is trusted.

### Passwords

- 12 to 128 characters with at least one upper-case letter, one lower-case letter, one digit and one other
  character (Peter, 2026-12-12; Unicode categories, so `Ä` counts as upper-case). The form shows the four
  rules and ticks them off while typing. The password may not contain the username or the e-mail address,
  and is checked against Have I Been Pwned (see below).
- Hashed with Argon2id, salt 16 bytes, hash 32 bytes, memory 19 MiB, 2 iterations, parallelism 1 (OWASP's
  minimum recommendation), stored as `{argon2@v1}$argon2id$...` through `DelegatingPasswordEncoder`, so
  that changed parameters get a new id and old hashes are upgraded at the next sign-in. Needs BouncyCastle
  (`bcprov`), which Spring's `Argon2PasswordEncoder` uses.
- Hashing runs on a bounded scheduler with as many threads as cores (a `@SchedulerWrapper` class), so that
  a flood of sign-ins queues instead of eating memory. The parameters are configuration
  (`bestnode.account.argon2.*`) and the build's test measures one hash, which should take 50 to 500 ms on
  the target machine.
- **Password forgotten**: `POST /api/account/password-reset` with `{email}` answers `202` always and sends a
  reset link to a confirmed account (`{site-url}/reset#token=...`, token as for confirmation, valid 1 hour).
  The page posts `{token, password}` to `PUT /api/account/password-reset`; the password is set, all sessions
  are deleted, a new one is started.
- **Changing the password**: `PUT /api/account/password` with `{current, password}`.

### Clients and tokens

Replaces `bestnode.clients` (F02).

- The account page lists the user's clients: name, created, last connected, connected now, and the engines
  the client reported last (F09), with their capabilities. `POST /api/account/clients` with `{name}` creates
  a client and answers its token **once**; the UI shows it with a copy button and the line to put into the
  client's web UI (F10). The server stores the token's SHA-256 and its last four characters, to tell tokens
  apart. A token is `bn_` followed by 32 random bytes in Base64url (46 characters), so that secret scanners
  can recognize it.
- `POST /api/account/clients/{name}/token` makes a new token; the old one stops working and a connected
  client with it is closed with 4001. `PUT .../{name}` renames, `DELETE .../{name}` deletes (refused with
  `409` while one of its engines plays or has an entry in a tournament that is not finished).
- A user has at most 20 clients (`bestnode.account.max-clients`).
- `link` looks the token from `hello` up by its hash (one indexed query; a token with 256 random bits needs
  no slow hash). An unknown token: close 4001 as today. A client of a disabled user: 4001 too.
- In the protocol, `hello` from the server now carries `name` = `username/client` (protocol minor version
  bump, a field that was `null` before), so the client's web UI (F10) can show for which account it plays.
  The `name` a client sends is ignored when it sends a token.
- `bestnode.link.open` goes away; the **yolo mode** below takes its place.

### Yolo mode

Peter, 2026-12-12: a completely open mode stays for local runs, tests and trusted networks, but only when
configured: `bestnode.account.yolo: true` (default `false`).

- There is no sign-in, registration or mail. **Everyone who reaches the site, and every client that
  connects, acts as one built-in admin** (`yolo`): they may do everything, as before F05.
- Clients connect with only a name, no token (what `bestnode.link.open` did), shown as `yolo/name`. A client
  that sends a token is refused, because there are no tokens.
- Tournaments created in yolo mode have no owner (admins only, once accounts are on).
- **A server whose database has users refuses to start in yolo mode**, with a message saying so; a server that
  ran in yolo mode can later start with accounts, and its first account comes from `bootstrap`.
- The start-up log warns that the site is open to everyone, and the UI shows a "yolo mode" badge in the
  header.

### Connecting a client from its web UI (device authorization)

Peter, 2026-12-12: clicking **Connect** in the client's web UI for a server it has no token for should register
the client through the server, the way Claude Code signs in. This is the **device authorization grant**
(RFC 8628), the flow of TVs and command-line tools: the client never sees a password, the user signs in only in
their browser on the server's site, and it works whether the client's UI is on `localhost` or reached from
another machine (`bestnode.ui.address`, F10), where a redirect back to the client would not.

1. The user clicks **Connect** on a server without a token (or whose token the server refused with 4001). The
   client calls `POST {server}/api/client-authorizations` with `{name, software}`: `name` is the client's name
   from its settings (e.g. `peter-9950x`), a proposal. `{server}` is the `https` origin of the server's `wss`
   URL (`ws` → `http` for local runs).
2. The server answers `{deviceCode, userCode, verificationUri, verificationUriComplete, expiresIn, interval}`:
   `deviceCode` 32 random bytes (stored as SHA-256), `userCode` 8 letters without look-alikes shown as
   `ABCD-EFGH`, `verificationUriComplete` = `{site-url}/connect?code=ABCD-EFGH`, valid 15 minutes (enough to
   register and confirm the e-mail address), poll interval 5 s.
3. The client's UI shows "Approve this client in your browser", the code in large letters, and a button that
   opens `verificationUriComplete` in a new tab (it opens it by itself when the UI is on loopback). The
   server's state in the UI is `authorizing`; **Cancel** stops it.
4. On the server's `/connect` page the user signs in, or **registers** right there (the page keeps the code,
   also through the confirmation mail: the confirm link carries it back to `/connect`). The page then shows:
   client name (editable, unique per user; the proposal gets a suffix if taken), software and version, the
   code, and "Only approve if you started this yourself and the code matches the one your client shows".
   **Approve** or **Deny**.
5. Meanwhile the client polls `POST {server}/api/client-authorizations/token` with `{deviceCode}` every
   `interval` (a `Flux.interval` in the connect stream, cancelled by **Cancel** and by disconnect). Answers as
   in RFC 8628: `400 authorization_pending`, `slow_down` (the client adds 5 s), `access_denied`,
   `expired_token`; on approval `200 {token, name}` once, after which the device code is used up.
6. The client writes the token into its settings file for that server (as if typed in the form, F10), and
   connects over the WebSocket at once. The server list shows `as peter/peter-9950x`.

Rules:

- `POST /api/client-authorizations` is open to anyone, so it is throttled (10 per IP an hour) and at most 1000
  pending authorizations exist at a time; pending ones expire and are deleted.
- Polling faster than `interval` gives `slow_down`; a device code gives a token only once.
- The user code is only a check for the human (against someone who sends a stranger a link to approve the
  attacker's client): approving requires a signed-in user who confirms the code, and the approval page says
  what is being approved. A denied or expired code tells the client so, and the UI offers to start again.
- The account page still lets a user create a client and copy its token by hand, for clients without a browser
  nearby that are set up through the settings file; both ways create the same `client` row.
- These are HTTP endpoints of the server's site, not WebSocket messages: the protocol does not change for them.
  In the client, the HTTP calls live in `link` ("only `link` talks to the server").

### Tournaments, owners and permissions

- A tournament gets an **owner**: the user who created it. Only signed-in, confirmed users may create one
  as many as they like, but **runs only one at a time** (Peter, 2026-12-12): starting a tournament while
  another of the same owner is running answers `409` and the Start button says why. Admins too, for their own
  tournaments. Changing settings, starting, cancelling, deleting, cloning into one's own new
  tournament and withdrawing any entry: owner or admin; everyone else gets `403` and the UI hides the
  buttons.
- **Slots** replace `access` (open/closed), `allowedClients` and `maxEntrants` (Peter, 2026-12-12). The owner
  fills a list of slots; each slot is one entry, that is one engine:

  | Slot | Set by the owner to | Filled by |
  |---|---|---|
  | **engine** | one of the owner's own engines (client and engine, F09) | itself: the slot is the entry |
  | **user** | a username, picked in a field with autocomplete (`GET /api/users?prefix=pe`, signed-in only, at most 10 usernames) | that user, with one of their engines, on the tournament page |
  | **open** | the number of open slots, `openSlots`, default 0 | any confirmed user, first come first served, with one of their engines |

  - `openSlots` is what makes a tournament public or private for players: with 0 only the listed engines and
    users play. Without user slots and open slots, only the owner's selected engines play (at least two).
  - The same user may be listed in several user slots, to bring several engines. An open slot takes at most
    one engine per user (Peter, 2026-12-12).
  - **Requests** (Peter, 2026-12-12): a user who already has a slot in the tournament (a user slot they were
    invited to, or an open slot they took) and wants to bring another engine gets **Ask** instead of
    **Enter**. A user without a slot can only take a free open slot; when none is free, they cannot enter or
    ask. The request (user, engine) appears on the tournament page for the owner in a list
    "Requested slots" with **Accept** and **Decline**. Accepting adds a slot for that user filled with that
    engine (the capability check runs again, and the total stays within 64); declining removes the request.
    The user sees their request as pending and may take it back. **At the start every request still open is
    declined.** API: `POST /api/tournaments/{id}/requests` with `{client, engine}`, `GET` for the owner,
    `POST .../requests/{requestId}/accept`, `.../decline`, `DELETE .../requests/{requestId}` by the user.
  - Filling a slot runs the capability check of F04 (MultiPV, Ponder) on the chosen engine. A user empties
    their own slot by withdrawing; a user slot then waits for them again, an open slot is free for anyone.
  - The owner may change the slots until the start: add, remove, change a user, change `openSlots`. Removing
    a filled slot withdraws its entry.
  - **At the start, empty slots are dropped** and open requests declined: the tournament is paired with the filled slots only, and the
    start needs at least two. The total of slots is at most `bestnode.tournament.max-entrants` (64).
  - A user who is listed in a user slot sees the tournament under "Invitations" on the tournament list until
    they fill or decline the slot.
  - The API: `slots: [{engine: {client, engine}} | {user: "name"}]` and `openSlots` in the settings; filling is
    `POST /api/tournaments/{id}/entries` with `{slot, client, engine}` (`slot` the index of a user slot, or
    `open`), withdrawing as today. In yolo mode every client may fill every slot.
- **Visibility** (new setting `visibility`), who may see the tournament, its games and their streams:

  | Value | Who may watch |
  |---|---|
  | `public` | everyone, guests too if the operator allows guests (`bestnode.access.guest-spectating`) |
  | `users` | every signed-in user |
  | `participants` | the owner, admins, and the users whose engines are entered |

  Default for a new tournament: `public`. The tournament list, the game list, the PGN downloads, the REST
  reads and the SSE streams of F03/F04 all apply the same check; a tournament a viewer may not see does not
  appear in lists and answers `404` (not `403`, so that its existence stays private).
- `bestnode.access.guest-spectating: true` (default): guests see `public` tournaments. With `false` a guest
  sees only the sign-in page.
- Who may **play** (slots) and who may **watch** (visibility) are separate settings: a tournament of one's own
  engines can still be worth watching for everyone (open question 11).

### Tournament form

**Max. entries** and **Entries (open/closed)** go away in favour of the slots section. The time control in
seconds and milliseconds and the removal of "Absence allowed" (Peter, 2026-12-12) come with F12 (server PR 29),
not here.

### Admins

`bestnode.account.admins` is a list of e-mail addresses. A user whose confirmed address is on it is an admin.
With registration closed, the operator creates the first account with `bestnode.account.bootstrap` (username
and e-mail, from environment variables): at start-up the server creates it unconfirmed if missing and sends a
password-reset mail; nothing else is ever created from configuration.

Admins get a **site settings** page (`GET`/`PUT /api/site-settings`, admins only) with one switch for now:
**Registration open**. It is stored in a table `site_setting` (key, value), so it survives restarts; its
initial value is `closed`. The guest-spectating switch stays in the configuration, as an operator's choice.

### Mail

- `spring-boot-starter-mail`; host, port, user, password and TLS through the standard `spring.mail.*`
  properties, sender and site URL through `bestnode.mail.from` and `bestnode.site-url` (the latter is needed
  for links and must not be guessed from the request's `Host` header, which an attacker controls).
- `JavaMailSender` blocks; sending runs on the virtual-thread scheduler (`@SchedulerWrapper`) inside the
  request's stream. If SMTP fails, the request answers `503` and the account (or token) stays, so the user
  can ask to resend.
- Mails are plain text plus a simple HTML part, in English, with the site name (`bestnode.site-name`).
- `bestnode.mail.log-only: true` writes the mail with its link to the log instead of sending it, for local
  runs and the dev server without SMTP. It is refused at start-up when the site URL is `https` and not
  `localhost`, so that it cannot slip into production.

### Data

A Flyway migration adds:

| Table | Columns |
|---|---|
| `app_user` | `id`, `username` (unique, lower-case index), `email` (unique), `password_hash`, `confirmed_at`, `disabled`, `created_at` |
| `user_token` | `id`, `user_id`, `purpose` (`confirm`, `reset`), `token_hash` (unique), `expires_at`, `used_at` |
| `user_session` | `id`, `user_id`, `token_hash` (unique), `created_at`, `last_used_at`, `expires_at` |
| `site_setting` | `key`, `value`, `updated_by`, `updated_at` |
| `client_authorization` | `id`, `device_code_hash` (unique), `user_code` (unique among pending), `proposed_name`, `software`, `expires_at`, `approved_by`, `client_id`, `denied`, `last_poll_at` |
| `client` | `id`, `user_id`, `name` (unique per user), `token_hash` (unique), `token_hint`, `created_at`, `last_seen_at`, `last_engines` (JSON) |

and `tournament.owner_id`. Tournaments that exist before the migration get no owner, and only admins may
change them. Stored games keep the client names they were played under. Settings stored with `access`,
`allowedClients` and `maxEntrants` are read and dropped: a tournament that was not started gets no slots
(its owner, an admin, sets them again); a started one keeps its entries, which are what pairing uses.

### Web UI

New pages: Register, Confirm, Sign in, Password forgotten, Reset password, Account (username, e-mail,
change password, sign out everywhere, clients with their tokens). The header shows "Sign in" or the username
with a menu (Account, Sign out). Buttons a user may not use are hidden. The tournament form gets visibility
and the slots section (add one of my engines, add a user with autocomplete, number of open slots); the entry dialog lists
only the user's own clients and engines.

### Client

- **Connect** on a server without a token runs the device authorization above, with the new server state
  `authorizing` (code, link, Cancel); a token refused with 4001 offers **Authorize again**, which runs it anew
  and replaces the stored token.
- The server list shows the account it plays for (`as peter/peter-9950x`), from the server's `hello`.
- The server form's token field becomes optional and says where a token comes from otherwise; the client name
  is the proposal for new authorizations.
- The client already keeps tokens in its settings file and never shows them back (F10); that stays.

## Acceptance criteria

1. Registering sends exactly one mail with a confirmation link; the account cannot sign in before
   confirmation and can after it; the token works once and not after 24 hours.
2. Registering with a known e-mail address answers the same as with a new one and sends the "you already have
   an account" mail; a taken username answers `409`.
3. A password is stored as `{argon2@v1}$argon2id$...`; a hash with an older id still signs in and is replaced
   by a new one afterwards.
4. Signing in sets an `HttpOnly`, `SameSite=Lax` cookie (`Secure` and `__Host-` under `https`); the session
   survives a server restart; signing out and "sign out everywhere" end it; it expires 30 days after the last
   use.
5. A wrong password, an unknown login and a disabled user give the same `401`; the 11th failed sign-in within
   15 minutes gives `429`.
6. A state-changing request without the CSRF header is refused with `403`; the UI's requests pass.
7. Password reset: the answer is the same for known and unknown addresses; the link works once, within an
   hour; after the reset all earlier sessions are gone.
8. A user creates a client, sees its token once, and a client with that token signs in as `username/client`;
   the server's `hello` carries that name. A new token closes a connected client with 4001 and the old token
   is refused.
9. Device authorization: Connect in the client's UI on a server without a token shows a code and a link; on
   the server's `/connect` page a new user registers, confirms, approves, and the client receives a token,
   stores it in its settings file and connects as `username/client`, without a restart. Deny, expiry, Cancel
   and polling too fast (`slow_down`) behave as specified; a device code yields a token only once.
10. Only the owner or an admin can change, start, cancel and delete a tournament (`403` for others, the
   buttons are hidden). An owner whose tournament is running cannot start a second one (`409`). Slots: the owner's engine slots are entries at once; a user slot can be filled only by
   its user, with their own engine; open slots by any confirmed user, one engine each; with no user and open
   slots only the owner's engines play; at the start empty slots are dropped and the pairings use only the
   filled ones. A user who has a slot asks for another engine (a user without one only takes free open slots); the owner accepts (a filled slot appears) or declines, and
   requests still open at the start are declined.
11. The tournament form has no max. entries or open/closed field.
12. Visibility: a `participants` tournament is missing from lists and answers `404` on its page, PGN, REST
    and SSE for a user who is not a participant, and is visible to participants; with
    `guest-spectating: false` a guest sees only the sign-in page.
13. `bestnode.clients` is gone; a configuration that still sets it fails at start-up with a message that
    points to the account page.
14. `log-only` mail writes the link to the log, and the server refuses to start with it on a public `https`
    site URL.
15. No main code blocks: password hashing runs on the `@SchedulerWrapper` scheduler and mail on the
    virtual-thread scheduler; the architecture tests and `DroppedSignalsExtension` stay green.
16. A password shorter than 12 characters, or missing an upper-case letter, a lower-case letter, a digit or
    another character, or found in Have I Been Pwned, is refused with the rule it breaks; without "Stay
    signed in" the cookie has no expiry and the session ends after 12 hours.
17. Yolo mode: without sign-in every browser may create, start and delete tournaments and a client connects
    with only a name; the server refuses to start in yolo mode when the database has users.
18. By hand on a local run with `log-only` mail: register, confirm, sign in, create a client, connect a
    Stockfish client with its token, create a `participants` tournament, enter, play, and check as a second
    user and as a guest what each sees; described in `verification.md` with screenshots.

## Decisions

- Spring Security for WebFlux carries password hashing, authentication, CSRF, headers and authorization;
  registration, confirmation, reset and sessions in PostgreSQL are our own, small and tested. An ADR (0022,
  "Accounts on Spring Security with sessions in PostgreSQL") records this with the build, because the hash
  format and the session model are hard to change later.
- Argon2id through `DelegatingPasswordEncoder` rather than bcrypt: it is OWASP's first choice, and the
  delegating format keeps the door open. Tokens with 256 random bits (sessions, client tokens, mail links)
  are stored as SHA-256, which is enough for random secrets and allows an indexed lookup.
- Sessions in our own table rather than the WebFlux in-memory `WebSession`: deployments of the dev server
  must not sign everyone out, and the table gives "sign out everywhere" for free.
- Clients get their token through the device authorization grant (RFC 8628, Peter 2026-12-12), not through a
  redirect back to the client: the client's UI may run on another machine than the browser, and the client
  never handles the user's password.
- Usernames are public, e-mail addresses private; nothing reveals whether an e-mail address has an account.

## Open questions

Each with a recommendation; Peter's answers go here before the merge.

1. ~~Who may register?~~ Registration **closed by default**; an admin opens it in the UI (Peter,
   2026-12-12).
2. ~~Sign-in with username or e-mail?~~ **Both** (Peter, 2026-12-12).
3. ~~Who may create tournaments?~~ **Every confirmed user, as many as they like, one running at a time**
   (Peter, 2026-12-12); no switch.
4. ~~Minimum password length?~~ **12, with at least one upper-case and one lower-case letter, one digit and one
   other character; one can stay signed in** (Peter, 2026-12-12).
5. ~~Check against Have I Been Pwned?~~ **Yes** (Peter, 2026-12-12), switchable, default on.
6. ~~Existing static clients?~~ No import; instead a configured **yolo mode** in which everyone is the one
   admin, refused on a server that has users (Peter, 2026-12-12).
7. **Default visibility of a new tournament.** Peter, 2026-12-12: "sets itself automatically to the ..."
   (message cut off). Until he finishes it: `public`.
8. ~~Keep `bestnode.link.open`?~~ Replaced by the yolo mode (Peter, 2026-12-12).
9. ~~Keep creating tokens by hand on the account page?~~ **Yes** (Peter, 2026-12-12).
10. ~~Several open slots per user?~~ **No**, one open slot per user; more engines through a request the owner
    accepts or declines, open requests declined at the start (Peter, 2026-12-12).
11. ~~"Anonymous slots" as open slots for registered users, spectating visibility separate?~~ **Yes** (Peter,
    2026-12-12): whoever makes a tournament publicly visible without guest players means it so.
