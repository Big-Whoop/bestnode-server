# F48: Languages, German first

- **Status:** draft
- **Repositories:** server, client
- **Builds on:** F05 (accounts, mails), F10 (client web UI), F25 (setup wizard), F29 (tray icon), F42 (Account page
  and user administration).
- **Decision record:** [ADR 0064](../../decisions/0064-languages-as-one-file-each.md).

## Goal

Today every text in BestNode is English. Afterwards (Peter, 2026-12-17) the web UI of the server, the client's web UI
and tray, and the mails and error messages of the server speak the user's language. Languages are **not fixed to
German and English**: a language is one translation file, and adding a language later means adding its file and
nothing else. This feature ships English (the source) and **German** (Swiss spelling, "ss" and never "ß"). The
language comes from the browser; a signed-in user can set it in their account.

## Scope

In:

- A small translation layer of our own in both frontends (no library): texts by key, placeholders, plurals by the
  language's plural rules, rich text (links and emphasis inside a sentence), dates, times and numbers through `Intl`.
- Every user-visible text of the server web UI and the client web UI moved into the language files, including
  page titles, `aria-label`s, `title`s and placeholders.
- The server's error messages that reach the browser (`Refusal`, the tournaments' failures, `ResponseStatusException`
  reasons shown to users) and its 6 mails, translated on the server from the same file.
- The client's tray menu and tooltip, and the error messages of the client's own API.
- The account's language setting; the language detected from the browser for everyone else.
- `en.json` and `de.json` in each repository, and a test that keeps every language file complete.
- A rule for later features: no user-visible text outside the language files.

Not in:

- Content that people write: tournament and series names, the site pages of F47, the contact form's mails, engine
  names. They stay as written. Site pages per language can be a later feature.
- Logs, the protocol, PGN files (tags and termination texts stay as the PGN standard and today's games have them),
  READMEs and the docs in both repositories: English only.
- A language switch in the header for visitors who are not signed in (see the open questions).
- Right-to-left languages. The layout is not checked for them; a later language that needs it brings that work.
- Installers' own dialogs (Windows MSI, macOS DMG, AppImage): they come from the packaging tools.

## Behaviour

### Language files

Each repository has one JSON file per language in `src/main/resources/i18n/` (server:
`server/src/main/resources/i18n/`), named by its BCP 47 language subtag: `en.json`, `de.json`, later `fr.json`.
The frontend imports them from there; the Java side reads them from the classpath. Nothing lists the languages:
both sides find the files that exist.

A file is a flat or nested JSON object of keys. Keys name the place, not the English wording:
`tournament.form.clock.title`, `game.result.whiteWins`, `server.refusal.usernameTaken`, `mail.confirm.subject`.
Two keys are reserved: `_language` holds the language's own name (`Deutsch`), `_locale` the locale used for
formatting when the browser does not give a more precise one of the same language (`de-CH`).

A value is

- a string with named placeholders: `"Round {round} of {rounds}"`;
- for counts, an object with one string per plural category of the language, as `Intl.PluralRules` names them:
  `{"one": "{count} game", "other": "{count} games"}`; German and English have `one` and `other`, a later
  Polish file has `one`, `few`, `many` and `other`;
- for rich text, a string with tags that the code maps to elements: `"Read the <link>privacy page</link>"`.

`en.json` is the source: its keys are the keys. The TypeScript type of the keys comes from `en.json`, so a key that
does not exist does not compile.

### Choosing the language

The **server web UI** uses, in this order:

1. the signed-in user's setting, if they chose one;
2. the browser's languages (`navigator.languages`), the first whose language subtag has a file (`de-CH` matches
   `de`);
3. English.

The **server's own texts** (error messages and mails) use the same order, with the request's `Accept-Language` in
place of `navigator.languages`. Mails that no request triggers (for example an admin's action on another user, F42)
use the user's setting, else the language last detected for them, which the server stores at registration and at
every sign-in; else English.

**Formatting** of dates, times, numbers and durations uses the browser's full locale when its language is the chosen
one (a Swiss browser shows `1'024` and `17.12.2026 14:05`), else the file's `_locale`. The hard-coded `en-GB` and
`[]` locales in today's code go.

`<html lang>` is set to the chosen language, so that screen readers and hyphenation follow it.

The **client** has no account. Its web UI uses its own setting *Language* on the General tab (stored in the client's
settings file), default *Automatic*, which means the browser's languages as above. The tray menu and tooltip use the
setting, and under *Automatic* the operating system's locale. The setup wizard (F25) asks no question about it; it
follows the browser.

### The account setting

The Account page gets *Language* with *Automatic (from the browser)* and one entry per file, each in its own language
(`English`, `Deutsch`), sorted by that name. It is stored on the user (a nullable `language` column; null means
automatic). Changing it switches the page at once, without a reload. An admin's user editing (F42) does not show or
change it.

### Server texts

`Refusal` and the other user-visible errors take a key and arguments instead of an English sentence; the response
keeps today's JSON shape and carries the translated text, so the frontends do not change how they show errors.
Server-side texts use placeholders only, no plurals and no rich text (the Java side does not implement plural rules);
the test below enforces it. Mails are built from keys as well (subject, body lines; links stay as they are).

Log messages stay English and keep their wording.

### Stored and protocol texts

Results and terminations are enums and are translated where they are shown. The free `reason` of a game's end
(`End.reason`, for example an engine's crash message) is shown as recorded. PGN export stays English.

Chess notation stays in English letters (`Nf3`, `O-O`) in every language.

### German

`de.json` in both repositories is written in Swiss Standard German: "ss" for "ß", the informal "du" in the web UI as
is usual for hobby sites, and the terms of a glossary in `docs/i18n.md` (server repository): for example *Engine*,
*Elo*, *Buchholz*, *Sonneborn-Berger* stay; *Swiss* is *Schweizer System*, *knockout* *K.-o.-System*,
*round robin* *Jeder gegen jeden*, *encounter* *Begegnung*, *setup* *Setup*, *auto-join* *Auto-Join*. The glossary
also says how to add a language.

### Keeping it complete

A test in each frontend (`i18n.test.ts`, next to `palette.test.ts`) fails when

- a language file lacks a key of `en.json` or has a key `en.json` does not have;
- a value's placeholders or tags differ from the English value's;
- a plural object does not have exactly the categories `Intl.PluralRules` gives for the file's language;
- a `server.*` or `mail.*` key uses plurals or tags;
- `de.json` contains `ß`;
- a `.tsx` file outside the translation layer contains JSX text with letters, or a string literal in `aria-label`,
  `title`, `placeholder` or `alt` with letters (the same kind of source scan as `palette.test.ts`).

On the Java side a test checks that every key the code uses exists in `en.json`, and an ArchUnit rule that
`Refusal` and the mail builder are only constructed with keys (no constructor takes an English sentence).

`CLAUDE.md` of both repositories gets the convention: no user-visible text outside the language files; a new text is
added to every language file in the same pull request.

## Acceptance criteria

1. With the browser set to German (`de-CH`) and signed out, every page of the server web UI is German; no English
   text is left on any page reachable by a guest (checked page by page, screenshots in `verification/`).
2. With the browser set to French, the same pages are English.
3. A signed-in user who sets *Deutsch* on the Account page sees German at once and after signing in from an
   English browser; *Automatic* goes back to the browser's language.
4. Signed in as admin with *Deutsch*, every admin page (Site settings, Users, Online, Books, series) is German.
5. A refused registration (username taken) from a German browser answers in German; the same request with
   `Accept-Language: en` answers in English.
6. The confirmation mail of a registration from a German browser is German; a password reset of a user whose
   setting is *English* is English; an admin's block notice to a user without a setting goes in the language of the
   user's last sign-in.
7. Dates, times and numbers on the tournament and game pages follow the browser's locale (`de-CH`: `17.12.2026`,
   `14:05`, `1'024`).
8. The client web UI and the setup wizard are German in a German browser under *Automatic*, and English after
   choosing *English* on the General tab; the tray menu follows the setting, and the OS locale under *Automatic*.
9. Adding a file `xx.json` (a copy of `en.json` with `_language` changed) to the server makes it appear on the
   Account page and be chosen for a browser in that language, with no other change (test).
10. `i18n.test.ts` fails for each of: a missing key in `de.json`, a mismatched placeholder, a wrong plural
    category, a `ß` in `de.json`, a JSX text left in a component (one test case each).
11. `de.json` contains no `ß`, and the glossary terms are used as listed.
12. Logs, PGN export and the protocol are unchanged (existing tests pass unchanged).

## Decisions

- One file per language and repository, found by the code, no list of languages anywhere (ADR 0064).
- Our own translation layer instead of i18next, Lingui or FormatJS: the needs are small (placeholders, plurals,
  tags), the format must be readable by the Java side too, and it adds no dependency (ADR 0064).
- The server translates its own texts from the same file instead of sending codes to the browser, so that mails and
  errors share one source and the error JSON keeps its shape.
- Server-side texts have no plurals: Java has no public plural rules, and ICU4J is not worth its size for a handful
  of sentences.
- English stays the fallback and the source; keys are semantic, not English sentences.
- Swiss spelling ("ss") for German (Peter, 2026-12-17: "Wir stehen zum Sitz in der Schweiz").

## Open questions

1. Should visitors who are not signed in get a language switch in the header (stored in the browser), or is the
   browser's language enough for them? The spec has none.
2. A new language is one file **per repository**, so two files for the whole product (server site and client). Is
   that what you meant by "only one extra file", or should the client take its texts from the server's file at build
   time (the client's build then depends on the server repository)?
3. German web UI with "du" (informal) or "Sie"? The spec says "du".
4. Do you want to read `de.json` before the build pull requests merge, or does the second agent's review suffice as
   usual?
