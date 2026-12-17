# F47: Verification

- **Pull requests:** server (this pull request)
- **Built by:** Claude (project thread "Check readiness for first real users")
- **Reviewed by:** a second Claude agent before merging

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | An admin creates, previews and publishes a page; it is at `/p/<slug>` and in the header for everyone, guest spectating off too | `SitePagesApiTests#anAdminWritesPreviewsAndPublishesAPageThatEveryoneThenSees`; `GuestSpectatingTests` (`/api/pages` open to guests with spectating off); `router.test.ts` (`/p/<slug>`); screenshots `01`, `05` | pass |
| 2 | Raw HTML and `javascript:` links come out escaped or removed | `PageMarkdownTests` (a list of attacks: raw HTML, `javascript:`, `vbscript:`, `data:`, encoded and protocol-relative URLs, images; every such `href` is empty) | pass |
| 3 | Marking a page as the privacy notice unmarks any other | `SitePagesApiTests#onePageIsThePrivacyNoticeAndItIsLinkedOnlyWhenPublished`; a partial unique index in V30 allows one marked page | pass |
| 4 | Unpublished pages are not listed and answer `404` except to admins; non-admins get `403` on `/api/admin/pages` | `SitePagesApiTests#anAdminWritesPreviews…`, `#onlyAdminsChangePages` | pass |
| 5 | A guest sends the form; one mail to the recipients, `Reply-To` the visitor; recipients in no non-admin answer | `SitePagesApiTests#aGuestWritesToTheRecipientsWhoStayHidden` (log-only mailer output) | pass |
| 6 | The fourth message of a visitor within an hour answers `429`; another visitor still sends | `SitePagesApiTests#theFourthMessageOfAVisitorWithinAnHourIsRefused` (visitors told apart by `X-Forwarded-For` from the trusted proxy) | pass |
| 7 | Trap field or a message within 3 seconds: answered as sent, nothing sent | `SitePagesApiTests#botsAreAnsweredButNothingIsSent` | pass |
| 8 | A line break in name, e-mail or subject answers `400` | `SitePagesApiTests#lineBreaksInTheHeaderFieldsAreRefused` | pass |
| 9 | Without recipients or mail the form is off, `POST /api/contact` answers `503`, no *Contact* in the header | `SitePagesApiTests#aGuestWritesToTheRecipientsWhoStayHidden` (`open` false and `503` before recipients are set, `contact` true after); the header shows *Contact* only when `contact` is true (`App.tsx`) | pass |
| 10 | Registration, client approval and account closing link the published privacy page, otherwise no link | `SitePagesApiTests#onePageIsThePrivacyNotice…` (`privacy` only once published); `PrivacyLink` renders nothing without it; screenshot `03` | pass |

Also checked: guests off on *Site settings* (`#withGuestsOffOnlySignedInUsersWrite`), the limit per sender address (`#theFourthMessageFromOneAddressWithinAnHourIsRefusedFromAnyVisitor`), a taken path answering `409` (`#twoPagesCannotTakeOnePath`), the admin's test message
(`#anAdminSendsATestMessage`), at most 20 pages and unique paths (`#atMostTwentyPages`,
`#pagesKeepTheirOrderAndPathsStayUnique`). Only existing named palette colours are used (`palette.test.ts`
unchanged and green).

Screenshots in [`verification/`](verification/), taken with the web UI on Vite and mocked API answers: a privacy page
(light, phone), the contact form, the privacy link at registration, *Site settings* with the pages and contact cards
(dark).

## Deviations from the spec

- No transactions, as elsewhere in the server: marking the privacy page is one statement, and a path taken by another
  admin between check and write is refused by the unique index and answered `409`.
- The mail of the contact form is plain text; the subject is `[<site name>] Contact: <subject>`.
- The contact settings have their own endpoints (`GET`/`PUT /api/admin/contact`, `POST /api/admin/contact/test`
  for a test message) and are stored as the site settings `contact.recipients` and `contact.guests`; visitors read
  only whether the form is open (`GET /api/contact`). `GET /api/pages` also names the privacy page, for the links of
  criterion 10.
- The subject of a contact message is required (1 to 120 characters), like the message itself.
- A message counts towards the limits once it passed the checks, even if the mail then fails.

## Addendum: a text per language (F48)

Asked by Peter after F48 (2026-12-17): an admin writes a page's title and text per language, one tab per language
in the page editor. Visitors see the page in their language (the one the web UI shows them in); where it has no text
in theirs, in the page's main language. Path, publishing, the privacy mark and the position stay once per page. A new
page's main language is the admin's own; another language with a text can be made the main one, and a language
emptied again is removed (never the main one). Migration `V33__site_page_languages.sql` copies the texts into
`site_page_text`; pages written before become English. Only expanding (ADR 0047): `site_page.title` and `body` stay
as a copy of the main language's text, so the release before still works after an undone update.

Checked: `SitePagesApiTests.aPageHasATextPerLanguageAndVisitorsReadTheirsElseTheMainOne` (German, English, a
language without a file, changing and removing languages, refusals) and, on a local server in the dark theme, the
editor's tabs and the page seen from a German and an English browser:

![Editor with a tab per language](verification/02-editor-language-tabs-dark.png)
![The page in German](verification/03-page-in-german-dark.png)
![The page in English](verification/04-page-in-english-dark.png)

Found on the way: opening `/p/<slug>`, `/contact`, `/admin/users` or a period ranking straight from a link (or
reloading it) answered 404, as the server did not hand those paths to the web UI. Fixed in `UiRoutes`, tested in
`SitePagesApiTests.aLinkStraightToAPageOrTheFormOpensTheApp`.
