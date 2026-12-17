# F48: Verification

- **Pull requests:** server (this pull request), client (the pull request of the same branch in bestnode-client)
- **Built by:** Claude (project thread "Add languages to BestNode, German first")
- **Reviewed by:** a second Claude agent before merging; Peter checks the German on the site afterwards

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | German browser, signed out: every guest page German | Server run with `de-CH` Chromium: start page, tournaments, rankings, registration, *Play with your engines* (screenshots `01`–`05`); every other page by the source scan of `i18n.test.ts` (no JSX text, `aria-label`, `title`, `placeholder` or `alt` with letters outside the language files) | pass |
| 2 | French browser: English | `fr-CH` Chromium on the start page (screenshot `06`); `MessagesTests#theSettingComesFirstThenTheRequestThenEnglish` | pass |
| 3 | *Deutsch* on the Account page switches at once and wins over an English browser; *Automatic* goes back | `LanguageApiTests#theAccountKeepsALanguageThereIsAFileFor`; the Account page sets the language without a reload (`chooseLanguage`, screenshot `11`) | pass |
| 4 | Admin pages German | Signed in as admin: Account, Site settings, new tournament (screenshots `11`–`13`); the rest by the source scan | pass |
| 5 | A refusal answers in the request's language | `LanguageApiTests#aRefusalIsInTheRequestsLanguage` (`de-CH` German, `en` English); client: `PUT /api/language` with `Accept-Language: de-CH` answers `für xx gibt es keine Sprachdatei`, with `en` `there is no language file for xx` | pass |
| 6 | Mails in the request's language, the setting, else the last sign-in | `LanguageApiTests#mailsGoInTheLanguageOfTheRequestTheSettingOrTheLastSignIn`; admin notifications in the language of the admin who set the address (`AdminNotificationsTests#theMailsAreInTheLanguageOfTheAdminWhoSetTheAddress`) | pass |
| 7 | Dates and numbers follow the browser's locale | `locale()` everywhere instead of `en-GB` and `[]`; `de-CH` shows `17.12.2026, 12:47` (screenshots `03`, `21`, `25`) | pass |
| 8 | Client UI and wizard German under *Automatic*, English after choosing *English*; tray follows the setting, else the OS | Client run with `de-CH` Chromium: wizard, Status, Engines, Play, Servers, General (screenshots `20`–`25`), *English* chosen (`26`); `SettingsFileTests#theLanguageIsWrittenOnlyWhenChosen`, `TrayMenuTests#theMenuIsInTheChosenLanguage` | pass |
| 9 | A new file is a new language with nothing else changed | `MessagesTests#aNewFileIsANewLanguageWithNothingElseChanged` in both repositories; the frontends list `LANGUAGES` from the files `import.meta.glob` finds | pass |
| 10 | `i18n.test.ts` fails for each fault | One case each: missing key, placeholder, plural category, `ß`, plural or tag in a server text, text written into a component | pass |
| 11 | No `ß`, glossary terms used | `i18n.test.ts` in both frontends; glossary in [`docs/i18n.md`](../../i18n.md) | pass |
| 12 | Logs, PGN and protocol unchanged | All existing tests pass; log lines keep their English wording | pass |

Screenshots in [`verification/`](verification/), taken with the server and the client built from these branches,
an empty database, the dark theme and Chromium set to `de-CH` (one to `fr-CH`).

## Also in this pull request

- The texts of the features merged meanwhile are translated: paging, F47 site pages and contact form, F49 follow the
  strongest, F50 admin notifications, F51 period rankings and the live boards grid of 5 × 3.
- Period names (`Dezember 2026`, `Winter 2026/27`) are built in the page's language from the period's key; the
  server's English `label` stays in the API.
- `CLAUDE.md` of both repositories gets the rule *Every text in every language*.

## Deviations from the spec

- **No ArchUnit rule** for "Refusal and the mail builder only with keys". Their constructors take a `Text`, which
  refuses a key that is not in `en.json`, and `MessagesTests` scans the sources for every `server.*`, `mail.*` and
  `client.*` key; an ArchUnit rule could not tell a key from a sentence in a `String` argument.
- **Texts that stay English**, passed on through `server.problem` / `client.problem` unchanged: an engine's own output
  and errors, failures of archives, downloads and the update check (the operating system's or Java's words), the
  reasons of self-update and of configuration checks that name `bestnode.*` properties (they are for whoever edits
  the configuration file), and the client's log lines shown on its Status tab. Catalogue descriptions of engines are
  data and stay English.
- The client's auto-join validation answers as before with the property path (`fake.auto-join.max-games: …`): the
  Play tab checks every field in the page's language before it saves, so the server's words only reach a hand-made
  request.
- The migration that adds the user's language is `V32`: F51 took `V31` meanwhile.
