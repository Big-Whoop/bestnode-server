# 0064: Languages are one file each, read by an own small translation layer

- **Status:** proposed (F48)
- **Date:** 2026-12-17
- **Decided by:** Peter (2026-12-17: universal languages, a new language only one more translation file, German
  now, browser first and settable in the account, Swiss "ss")

## Context

All texts are English and written inline in the React components, the server's errors and its mails. Peter wants
the product multilingual without fixing it to German and English: a language added later should be one translation
file and nothing else.

## Decision

- Each repository holds one JSON file per language in `src/main/resources/i18n/`, named by the language subtag
  (`en.json`, `de.json`). Both the frontend and the Java side find the files that exist; nothing lists languages.
- `en.json` is the source and the fallback; keys name places, not English sentences. Values have named
  placeholders, plural objects by the categories of `Intl.PluralRules`, and tags for rich text. Server-side texts
  (errors, mails) use placeholders only.
- The translation layer is our own, in each frontend and on the Java side, not i18next, Lingui or FormatJS: the
  format must be read by Java too, the needs are small, and no dependency is added.
- The server translates its own texts from its file, by the account's setting, else `Accept-Language`, else English;
  the error JSON keeps its shape.
- New convention in both repositories: no user-visible text outside the language files; a new text goes into every
  language file in the same pull request. `i18n.test.ts` checks it, with the completeness of every file.

## Consequences

- Every later feature writes its texts twice (English and German), roughly 10 to 15 % more UI work.
- A language file that is incomplete fails the build; a new language is only shipped complete.
- A new language touches two files for the whole product, one per repository.
- Logs, protocol, PGN and docs stay English.
