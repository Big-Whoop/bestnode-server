# F13: Verification

- **Pull request:** server, from branch `claude/project-thread-2qa05y` (link in the PR description).
- **Built by:** Claude (dev-server thread; started from the spec thread's unfinished patch).
- **Reviewed by:** a second Claude agent: no blockers. Fixed after the review: of two setups at the same time only
  one counts (the other answers `409` before ending sessions or mailing, and the mail goes to the stored address); a
  failure while creating the initial admin stops the server with the reason instead of silently ending the daily
  clean-up; the admin is left out of the username search until its setup.

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Empty database: `admin` created, password logged at `WARN` once, only an Argon2id hash stored | `InitialAdminTests#anEmptyDatabaseGetsTheInitialAdminWithItsPasswordOnlyInTheLog`; by hand: the banner in the log of the first start | pass |
| 2 | Sign-in works; `setupRequired: true`; tournament, client, site settings answer `403` with `setup` | `InitialAdminTests#beforeItsSetupTheInitialAdminMaySetItselfUpOnly` (spectating `GET`s still answer); by hand `GET /api/account/clients` answered `403` | pass |
| 3 | Setup ends the restriction; admin without `bestnode.account.admins`; new password works, initial one refused | `InitialAdminTests#theSetupEndsTheRestrictionAndMakesAnAdminWithoutConfiguration`, `#theSetupEndsTheAdminsOtherSessions`; by hand (02) | pass |
| 4 | Restart before setup: new password, old one refused; after setup nothing | `InitialAdminTests#aRestartBeforeTheSetupGivesANewPasswordAndAfterItNothing` | pass |
| 5 | Setup with the initial password, a weak password, a taken username or e-mail refused with its rule | `InitialAdminTests#aSetupThatBreaksARuleIsRefused` | pass |
| 6 | Database with users: nothing created; yolo on an empty database: nothing | `InitialAdminTests#aDatabaseWithUsersGetsNoInitialAdmin`, `#yoloModeOnAnEmptyDatabaseCreatesNoAdmin` | pass |
| 7 | `bestnode.account.bootstrap` fails the start with a message about the initial admin | `InitialAdminTests#theBootstrapSettingIsGone` | pass |
| 8 | Password reset by mail works after the setup | `InitialAdminTests#theAdminResetsItsPasswordByMailAfterTheSetup` | pass |
| 9 | By hand: empty database, password from the log, sign in, set up, site settings | Local run below; screenshots 01 (light, dark) and 02 | pass |

## By hand

Server jar from this branch on PostgreSQL 16 (empty database), `log-only` mail. The first start logged the banner
with `username: admin` and a 24-character password. Signing in with it showed only **Set up your account**, also
when opening `/tournaments`; the user menu has no Account entry yet. With an address and a new password the setup
went to the site settings, where registration can be opened.

- [01-setup-light.png](screenshots/01-setup-light.png), [01-setup-dark.png](screenshots/01-setup-dark.png): the
  setup page, with a mismatching repeat.
- [02-site-settings-after-setup-dark.png](screenshots/02-site-settings-after-setup-dark.png): right after the setup.

## Notes

- The setup gate runs before Spring Security's authorization, so admin-only endpoints also answer with `setup`.
  Allowed before the setup: `GET /api/account`, `/api/site`, the spectating `GET`s, `PUT /api/account/setup`,
  sign-in and sign-out.
- The setup page asks for the new password twice (only in the UI; the API takes it once).
- A database that already has users, such as the dev server's, keeps them and gets no initial admin.
