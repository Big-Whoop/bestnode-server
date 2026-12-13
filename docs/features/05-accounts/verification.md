# F05: Verification

- **Pull requests:** server and client from branch `claude/project-thread-2qa05y` (links in the PR descriptions);
  protocol 0.7.0 (`hello` from the server names the account). The client stays on protocol 0.5.0, which already
  reads `hello.name`.
- **Built by:** Claude (F05 thread)
- **Reviewed by:** a second Claude agent: no blockers. Fixed after the review: a persistent session cookie is renewed
  with its session (30 days after the last use, not after sign-in); a failed sign-in costs one hash whatever the
  reason (a decoy hash for unknown, disabled and password-less logins) and registering a known address hashes too,
  so that timing does not tell which addresses have accounts; a password reset also works for an unconfirmed
  account and confirms it, so that whoever owns an address takes back an account someone else registered with it;
  user codes that match nothing are limited to 10 per user in 15 minutes; approving and denying are conditional
  on the code still waiting; a renamed client is closed with 1012 and comes back under its new name instead of
  being refused; tournament names are unique per owner, not across the site (they told whether a hidden
  tournament exists); a participants-only tournament cannot have open slots; e-mail addresses with `<>,;:"()[]` or a backslash
  are refused; wrong current passwords are throttled; `Referrer-Policy: strict-origin-when-cross-origin`. In the
  client: only `http`/`https` approval pages are opened, and the authorization calls time out with the server's
  connect timeout.

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | One confirmation mail; no sign-in before, sign-in after; token once, not after 24 h | `AccountApiTests#registersConfirmsOnceAndSignsIn`; by hand (screenshots 04 to 06) | pass |
| 2 | Known e-mail answers the same and mails "you already have an account"; taken username `409` | `AccountApiTests#registersConfirmsOnceAndSignsIn` | pass |
| 3 | `{argon2@v1}$argon2id$...`; an older id signs in and is replaced | `AccountApiTests#anOlderHashStillSignsInAndIsReplaced`, `PasswordsTests#hashesWithArgon2idUnderTheCurrentIdWithinAReasonableTime`; by hand: `{argon2@v1}$argon2id$v=19$m=19456,t=2,p=1$...` in `app_user` | pass |
| 4 | `HttpOnly`, `SameSite=Lax` cookie (`Secure`, `__Host-` under https); survives a restart; sign-out and sign-out everywhere end it; 30 days after the last use | `AccountApiTests#signsOutHereAndEverywhere`, `#aSessionWithoutStaySignedInEndsWithTheBrowserAndAfter12Hours` (expiry rows); by hand: `set-cookie: BESTNODE_SESSION=...; Max-Age=2592000; Path=/; HTTPOnly; SameSite=Lax`, and `GET /api/account` with that cookie answered carol before and after a server restart. `__Host-`/`Secure` come from `SiteProperties.secure()` (https site URL) | pass |
| 5 | Same `401` for wrong password, unknown login, disabled user; 11th failure `429` | `AccountApiTests#everyFailureIsTheSame401AndTheEleventhA429`; by hand: both answered `{"status":401,"reason":"wrong login or password"}`, then `429` with `Retry-After: 899` | pass |
| 6 | State change without CSRF header `403`; the UI passes | `AccountApiTests#aStateChangingRequestWithoutTheCsrfHeaderIsRefused`; by hand `403`; every UI step below made changes through the fetch helper | pass |
| 7 | Reset: same answer for any address; link once, within an hour; earlier sessions gone | `AccountApiTests#resetsAPasswordOnceWithinAnHourAndEndsEarlierSessions`; by hand: the bootstrap account set its password through its reset mail (01) | pass |
| 8 | Client with token signs in as `username/client`, `hello` carries it; a new token closes with 4001, old token refused | `AccountApiTests#aClientTokenSignsInAsUserSlashClientUntilANewOneReplacesIt`, `LinkTests`; by hand: client connected "as peter/box" (03, 07); "New token" on the account page closed it with 4001 and the client offers "Authorize again" (21) | pass |
| 9 | Device authorization end to end; deny, expiry, Cancel, `slow_down`; token once | server `AccountApiTests#aClientIsAuthorizedThroughTheBrowserAndGetsItsTokenOnce`, `#aDeniedOrExpiredAuthorizationTellsTheClient`; client `ConnectionsAuthorizationApplicationTests` (pending, slow_down adds 5 s, token stored in the settings file and used in `hello`, denied, expired, Cancel stops polling), `DeviceAuthorizationTests`; by hand (08 to 11): Connect showed the code, the approval page asked bob to sign in and kept the code, Approve, and the client connected "as bob/bobs-pc" without a restart; `token: bn_...` is in its settings file | pass |
| 10 | Owner or admin only (`403`, buttons hidden); one running tournament per owner (`409`); slots; requests; start drops empty slots and declines requests | `OwnersAndSlotsTests` (8 tests), `TournamentApiTests`; by hand (12 to 16): bob sees no Edit/Delete/Start, peter's engine slots were entries at once, bob filled his user slot, asked for sf-b, peter accepted, the four played | pass |
| 11 | No max. entries or open/closed field | `tournamentForm.test.ts`; form screenshot (12) | pass |
| 12 | `participants` tournament: missing from lists, `404` on page, PGN, REST, SSE for non-participants; visible to participants; guest without guest spectating sees only sign-in | `VisibilityApiTests`, `OwnersAndSlotsTests#participantsTournamentsAreSeenOnlyByOwnerAdminsAndParticipants`, `GuestSpectatingTests`, `LiveControllerTests`; by hand: carol got `404` on tournament, PGN, events, game and game events, a guest `404` too; carol's page says "Not found" (18) | pass |
| 13 | `bestnode.clients` set: start fails pointing to the account page | `StartupChecksTests#refusesTheSettingsThatAccountsReplaced` | pass |
| 14 | log-only mail logs the link; refused on a public https site | `MailerTests#refusesLogOnlyMailOnAPublicHttpsSite`; every mail of the run by hand came from the log | pass |
| 15 | Hashing on the `@SchedulerWrapper` scheduler, mail on virtual threads; architecture tests and `DroppedSignalsExtension` green | `reactive.BlockingEdge`; `ArchitectureTests` green, rules unchanged | pass |
| 16 | Password rules and HIBP refusals name the rule; without "Stay signed in" no expiry and 12 hours | `AccountApiTests#refusesPasswordsThatBreakARule`, `PasswordsTests`, `#aSessionWithoutStaySignedInEndsWithTheBrowserAndAfter12Hours`; by hand: the session cookie without stay has no `Max-Age` | pass |
| 17 | Yolo: everyone may create, start, delete; client by name; refused with users | `YoloTests`, `YoloLinkTests`, `AccountStartupTests#yoloModeOnADatabaseWithUsersStopsTheServer` | pass |
| 18 | The run by hand | below | pass |

`./gradlew build` is green in both repositories: 266 server tests, 76 frontend tests (server), the client's tests
and 19 frontend tests (client). No rule was changed and no test disabled.

## The run by hand

Locally: server from this branch on PostgreSQL 16 with `log-only` mail, `bestnode.account.bootstrap` = peter (an
admin by `bestnode.account.admins`), Have I Been Pwned off (no outbound access from the container), two clients
from the client branch with two Stockfish 16 engines each.

1. The bootstrap mail's reset link set peter's password and signed him in
   ([01](screenshots/01-reset.png)); peter opened the registration on the site settings page
   ([02](screenshots/02-site-settings.png)) and created the client `box`; its token was shown once
   ([03](screenshots/03-account-token.png)).
2. bob registered; the rules tick off while typing ([04](screenshots/04-register-rules.png)); a password with
   the username was refused. Signing in before confirming offered a new mail
   ([05](screenshots/05-sign-in-unconfirmed.png)); the confirm link signed him in ([06](screenshots/06-user-menu.png)).
3. peter's client connected with the token "as peter/box" ([07](screenshots/07-client-token-connected.png)). bob's
   client had no token: Connect showed a code ([08](screenshots/08-client-authorizing.png)), the server page
   asked bob to sign in ([09](screenshots/09-connect-signed-out.png)) and to approve
   ([10](screenshots/10-connect-approve.png)); the client stored the token and connected "as bob/bobs-pc"
   ([11](screenshots/11-client-approved-connected.png)).
4. peter created "Private test cup": participants only, 15 s + 100 ms, his two engines and a user slot for bob, no
   open slot ([12](screenshots/12-tournament-form-slots.png)). bob saw it under Invitations
   ([13](screenshots/13-invitations.png)), entered `sf` into his slot and asked for `sf-b`
   ([14](screenshots/14-bob-entered-and-asked.png)); peter accepted under "Requested slots"
   ([15](screenshots/15-owner-requests.png)) and started it ([16](screenshots/16-tournament-running.png),
   [17](screenshots/17-game-page.png)). All six games were played; the PGN has six games
   ([20](screenshots/20-tournament-finished.png)).
5. carol, signed in but no participant, got `404` everywhere and the page says so
   ([18](screenshots/18-carol-not-found.png)); her tournament list is empty ([19](screenshots/19-carol-list.png)).
6. The server restarted; carol's session cookie still answered `GET /api/account`.
7. peter made a new token for `box`: the connected client was closed with 4001 and offers "Authorize again"
   ([21](screenshots/21-client-token-revoked.png)).

## Where the build differs from the spec

- The ADR is **0023**: F12 took 0022.
- Sign-out is Spring Security's logout on `DELETE /api/session` (204); "sign out everywhere" is
  `DELETE /api/account/sessions`; declining an invitation is `DELETE /api/tournaments/{id}/invitation`.
- Two columns beyond the spec's data section: `user_session.stay_signed_in` (to renew the right kind of cookie)
  and `client_authorization.token_issued` (a device code yields its token once).
- The bootstrap account has no password until its reset link is used, and that link also confirms it; a reset can
  be asked for an account without a password.
- Invited users see a `participants` tournament before they fill their slot (they must, to enter).
- The client polls with `Mono.delay` per answer rather than `Flux.interval`, because `slow_down` changes the
  interval; the poll is a branch of the connect stream and is cancelled with it.
- Without a token the client first asks the server for a device code; a server without accounts (yolo mode, or one
  before F05) answers `404` and the client connects by its name as before.
- Yolo mode skips the one-open-slot-per-user rule and every ownership check.
- The games list for admins includes games without a tournament; the PGN endpoint of a game moved from
  `GamesController` to `live` with the visibility check.
- Tournament names are unique per owner (the spec's F04 rule was site-wide), and a `participants` tournament
  cannot have open slots: nobody but participants could see them.
- A confirmation link still confirms whichever account it belongs to: someone who registers another person's
  address and gets them to click the link they did not ask for gets the account. The mail says to ignore it, and
  the owner of the address can take the account back with a password reset.
- Streams opened before a tournament's visibility changes keep running until they are reconnected.
- Open requests are part of the tournament view and its stream for everyone who may see the tournament; the UI
  shows them in full only to the owner and admins, and each user their own.
