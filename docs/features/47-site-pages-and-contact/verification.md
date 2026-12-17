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

Also checked: guests off on *Site settings* (`#withGuestsOffOnlySignedInUsersWrite`), the admin's test message
(`#anAdminSendsATestMessage`), at most 20 pages and unique paths (`#atMostTwentyPages`,
`#pagesKeepTheirOrderAndPathsStayUnique`). Only existing named palette colours are used (`palette.test.ts`
unchanged and green).

Screenshots in [`verification/`](verification/), taken with the web UI on Vite and mocked API answers: a privacy page
(light, phone), the contact form, the privacy link at registration, *Site settings* with the pages and contact cards
(dark).

## Deviations from the spec

- No transactions: creating, moving and marking a page are a few single statements, as elsewhere in the server; the
  unique indexes on `slug` and on the marked privacy page keep the table consistent if two admins race.
- The mail of the contact form is plain text; the subject is `[<site name>] Contact: <subject>`.
