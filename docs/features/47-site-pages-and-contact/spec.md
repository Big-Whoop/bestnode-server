# F47: Site pages and contact form

- **Status:** draft
- **Repositories:** server only. The protocol and the client do not change.
- **Builds on:** F05 (accounts, mail, site settings), F13 (admins), F42 (closing accounts), the per-visitor limits
  behind a proxy (PR 180).

## Goal

Peter, 2026-12-17, before inviting the first real users: the site needs a privacy notice and a way to reach its
operator, without the operator's home address on the internet, and "for every operator the content will be
different", so it is content, not code. Afterwards an admin writes the site's own pages (privacy notice, legal notice,
about, rules) in Markdown on *Site settings*, starts the privacy notice from a template that already says what
BestNode stores, and publishes them; the header of every page links them, between *Play with your engines* and the theme selector. Visitors write to the operator through a
contact form; the message arrives by mail at an address only the admins see.

Why this is enough legally (research of 2026-12-17, not legal advice): the Swiss DSG (Art. 19) asks every
controller, private ones too, for its identity and contact details, the purposes, the recipients and the countries
data goes to, easily reachable (Art. 13 DSV); it names no postal address. The Swiss imprint duty (UWG Art. 3 para. 1
let. s) covers offers "in electronic commerce", which a free hobby site hardly is. The EU's GDPR (Art. 13) asks the
same as the DSG for users in the EU. A name, a contact form and a privacy notice therefore cover a site such as
play.bestnode.org; an operator who needs a postal address writes it into a page.

## Scope

In:

- **Site pages:** up to 20 pages, each with a title, a path name (`/p/<slug>`), Markdown text, published or not and
  a place in the header; created, changed, ordered and deleted by admins.
- **Privacy template:** a privacy notice in English that lists what this BestNode version stores and why, with
  marked gaps for what only the operator knows (who, hosting, backups, logs). A page with a gap left cannot be
  published.
- **Header links** on every page of the web UI (Peter, 2026-12-17: no footer, it takes room): the published pages in
  their order and *Contact* when the form is on, between *Play with your engines* and the theme selector.
- **Contact form** at `/contact`: for guests and signed-in users, sent by mail to the recipients set on *Site
  settings*, with the visitor's address as `Reply-To`; limited per visitor and per site, a hidden trap field against
  bots, no captcha.
- **Links where data is given:** registration, the client's approval page (F05 device authorization) and account
  closing (F42) link the privacy notice when one is published.

Not in:

- An inbox of contact messages on the server: they go out by mail only and are not stored.
- Pages per language, images or files in pages, raw HTML in pages, a page editor with preview beside the text (the
  preview is a tab, see below).
- A consent checkbox at registration: the DSG and the GDPR need information, not consent, for data that the service
  itself needs; the sentence with the link is enough.
- Cookie banners: the site sets only its own session and CSRF cookies, which need none.
- Pages and the form in the client's web UI.

## Behaviour

### Data

`site_page` (migration V30):

| Column | Type | |
|---|---|---|
| `id` | uuid | |
| `slug` | text, unique | `[a-z0-9-]{1,40}`, not `contact` |
| `title` | text | 1 to 80 characters |
| `body` | text | Markdown, at most 100 000 characters |
| `published` | boolean | |
| `position` | int | order in the header |
| `updated_by`, `updated_at` | uuid, timestamptz | |

Contact settings are site settings (`site_setting`, as `registrationOpen`): `contactRecipients` (e-mail addresses,
comma-separated, at most 5; empty: the form is off) and `contactGuests` (default true; false: only signed-in users
may write).

### Markdown

The server renders Markdown with commonmark-java (CommonMark plus tables and autolinks) and hands out HTML. Raw HTML
in the text is escaped, not passed through; links keep only `http`, `https`, `mailto` and paths of the site. The web
UI inserts the HTML into the page frame. Rendering on the server keeps the frontend free of a Markdown and sanitizer
library and makes the escaping one tested place (ADR 0063).

### HTTP

| Method and path | Who | |
|---|---|---|
| `GET /api/pages` | everyone | published pages: `slug`, `title`, in header order; plus `contact: true/false` |
| `GET /api/pages/{slug}` | everyone (admins also unpublished) | `slug`, `title`, `html`, `updatedAt` |
| `GET /api/admin/pages` | admin | every page with `body`, `published`, `position` |
| `POST /api/admin/pages` | admin | create; `template: "privacy"` fills the body from the template |
| `PUT /api/admin/pages/{id}` | admin | change title, slug, body, published, position |
| `DELETE /api/admin/pages/{id}` | admin | |
| `POST /api/admin/pages/preview` | admin | Markdown in, HTML out, nothing stored |
| `POST /api/contact` | everyone, or signed-in only | `name` (optional, ≤ 80), `email` (required, valid), `subject` (≤ 120), `message` (10 to 5000), `website` (trap) |

`GuestSpectating = false` (F05) does not hide the pages or the form: a closed site still owes its privacy notice.

Refusals: publishing a page whose body still holds a gap marker `[[fill in: ...]]` answers `400` with the field
`body` and the first gap's text. A slug in use answers `409`. More than 20 pages answers `400`.

### Pages in the web UI

- `/p/<slug>` shows the title and the HTML in the usual card; an unknown or unpublished slug shows the not-found page.
- *Site settings* gets a section **Pages**: the list (title, path, published, up/down), *New page*, *New privacy
  notice from template*; editing in a textarea with an *Edit / Preview* tab switch; *Publish* and *Unpublish*;
  *Delete* with a confirmation. A page with gaps shows them listed under the text.
- *Site settings* gets a section **Contact form**: recipients, guests may write (switch), and a *Send test message*
  button that sends one message to the recipients.
- The header: after *Play with your engines* (which stays the first item on the right of the navigation) come the
  published pages' titles in their order and then *Contact*, as links of the same kind as the others, before the
  theme selector and the user menu. On a phone they wrap with the rest of the navigation onto its own line. No new
  colour (ADR 0036). A short title keeps the header short: the form warns above 20 characters. No footer.

### Contact form

- `/contact`: name, e-mail address, subject, message, *Send*. Signed in: name and address come from the account and
  can be changed. After sending: "Your message was sent. The operator answers by mail." The recipients are never
  shown or sent to the browser.
- The mail: from `bestnode.mail.from`, to the recipients, `Reply-To` the visitor's address, subject
  `[<site name>] Contact: <subject>`, text with the name, address, username if signed in, time, and the message as
  plain text. Line breaks in name, address and subject are refused (no header injection).
- Limits (Throttle, per visitor as PR 180 resolves it): 3 messages per visitor (IP address) per hour, 3 per sender e-mail address
  per hour, 50 per site per day; beyond them `429` with `Retry-After`.
- Bots: a hidden field `website` that people leave empty; when filled, the server answers as if sent and sends
  nothing. A message sent less than 3 seconds after the form was opened is treated the same (the form sends the
  time it opened; it is not a secret, only a speed bump).
- With mail off (no `spring.mail.host`, F05) the form is off and *Site settings* says why. `bestnode.mail.log-only`
  writes it to the log, as every mail.

### Privacy template

The template is a resource of the server (`templates/privacy.md`), kept in step with what the code stores; a test
fails when a table that holds personal data is added without the template naming it (a list of such tables in the
test). Its text for this version is in the appendix. Gaps are `[[fill in: ...]]`.

## Acceptance criteria

1. An admin creates a page, previews it, publishes it; it appears at `/p/<slug>` and in the header of every page,
   for guests too and with guest spectating off.
2. Raw HTML and `javascript:` links in a page's Markdown come out escaped or removed (test with a list of attacks).
3. *New privacy notice from template* creates an unpublished page with the template text; publishing it is refused
   until every `[[fill in: ...]]` is replaced.
4. Unpublished pages are not listed and answer `404` to everyone but admins; a non-admin gets `403` on every
   `/api/admin/pages` call.
5. With recipients set, a guest sends the form; one mail reaches the recipients with the visitor's address as
   `Reply-To`; the recipients appear in no answer to a non-admin.
6. The fourth message from one visitor within an hour answers `429`; a second visitor can still send.
7. A filled trap field, or a message sent within 3 seconds, answers like a sent message and sends nothing.
8. A line break in name, e-mail or subject is refused with `400`.
9. Without recipients, or without mail, `/contact` says that the form is off and `POST /api/contact` answers `503`;
   *Contact* is not in the header.
10. The registration form, the client approval page and account closing link the privacy notice when one is
    published.
11. The template test fails when a table with personal data is added to its list without the template naming it.

## Decisions

- Markdown rendered and escaped on the server (ADR 0063), so that admin text never becomes script in a visitor's
  browser even if an admin account is taken over.
- Contact messages are mailed and not stored: no new place that holds personal data, nothing to delete at account
  closing.
- The recipients are a site setting, not configuration, so that an admin changes them without a restart; they are
  personal data seen only by admins.
- No consent checkbox and no cookie banner, as above.

## Appendix: privacy template (English)

```markdown
# Privacy notice

This site runs BestNode, an open source server for computer chess engine tournaments. This notice says which
personal data the site keeps, why, and what you can ask for.

## Who is responsible

[[fill in: your name, or the name of your club; country]]

Contact: use the [contact form](/contact). [[fill in: optionally an e-mail or postal address]]

## What the site keeps and why

- **Your account:** username, e-mail address, a hash of your password (Argon2id; the password itself is never
  stored), when you registered and whether your address is confirmed. To let you sign in, to send you the
  confirmation and password reset mails, and to show who plays.
- **Sign-in sessions:** a random cookie (`BESTNODE_SESSION`) with its hash on the server, kept until you sign out or
  for at most 30 days with "stay signed in". A second cookie protects forms against forgery. No tracking or
  advertising cookies, no analytics.
- **Your clients and engines:** the names of your clients, a hash of each client's token, when it was last seen,
  the machine description you enter or your client reports (processor), the engines it offers with their names,
  options, Threads and Hash. To pair games and to rank setups.
- **Games and tournaments:** every game with its moves, clocks, engine output and the setups that played it, your
  tournaments, entries and opening books. They are public on this site (or visible to whom the tournament's owner
  chose) and stay so: they are the site's history.
- **Your IP address:** held only in memory to limit sign-in attempts, mails and contact messages per visitor, and
  in the web server's access log. [[fill in: how long your web server keeps its log, e.g. "14 days"]]
- **Contact messages:** forwarded by mail to the operator and not stored on the site.

## Who else gets data

- **Mail:** confirmation, reset and contact mails go through [[fill in: your mail provider and its country]].
- **Hosting:** [[fill in: where the server runs, the provider and its country]].
- **Backups:** [[fill in: where database backups are kept, e.g. "encrypted at a cloud storage provider in the USA"]].
- **Password check:** when you choose a password, the first 5 characters of its SHA-1 hash are sent to the
  Have I Been Pwned service to warn about leaked passwords; your password and your address are never sent.

Nothing is sold or given to anyone else.

## Your rights

You may ask what the site keeps about you, have it corrected, or have it deleted. You can close your account
yourself on your account page; an admin changes your e-mail address on request. Closing an account deletes your e-mail address,
password, sessions and clients and withdraws your entries; your username stays on past games so that their history
remains readable. For anything else use the contact form. If you think your data is handled wrongly you may complain
to [[fill in: the data protection authority, e.g. "the Swiss FDPIC (edoeb.admin.ch)"]].

Last change: [[fill in: date]]
```

## Open questions

1. Free pages (any title and path, as above) or a fixed set (Privacy, Legal notice, About)? Proposed: free pages,
   with the template only for the privacy notice.
2. May guests use the contact form, or only signed-in users? Proposed: guests too (people who cannot register must
   reach you), with the limits and the trap; the switch turns it to signed-in only.
3. Recipients on *Site settings* (changeable without a restart, as proposed) or in the configuration like the
   admins' addresses?
4. Should the template also come in German? F48 (languages, German first) is specced now. Proposed: English now, a
   German template with F48's German; pages per language stay out (an operator writes the language of the site).
5. Contact messages only by mail (proposed), or also kept in an admin inbox on the site?
