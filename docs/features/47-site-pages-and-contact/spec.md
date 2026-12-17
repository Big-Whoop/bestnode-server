# F47: Site pages and contact form

- **Status:** draft
- **Repositories:** server only. The protocol and the client do not change.
- **Builds on:** F05 (accounts, mail, site settings), F13 (admins), F42 (closing accounts), the per-visitor limits
  behind a proxy (PR 180).

## Goal

Peter, 2026-12-17, before inviting the first real users: the site needs a privacy notice and a way to reach its
operator, without the operator's home address on the internet, and "for every operator the content will be
different", so it is content, not code. Afterwards an admin writes the site's own pages (privacy notice, legal notice,
about, rules) in Markdown on *Site settings* and publishes them; the header of every page links them, between *Play with your engines* and the theme selector. Visitors write to the operator through a
contact form; the message arrives by mail at an address only the admins see.

What a site must publish is its operator's matter. BestNode ships no legal text and no template for one (Peter,
2026-12-17: that would be legal advice); it gives the operator the means to publish their own.

## Scope

In:

- **Site pages:** up to 20 pages, each with a title, a path name (`/p/<slug>`), Markdown text, published or not and
  a place in the header; created, changed, ordered and deleted by admins.
- **Header links** on every page of the web UI (Peter, 2026-12-17: no footer, it takes room): the published pages in
  their order and *Contact* when the form is on, between *Play with your engines* and the theme selector.
- **Contact form** at `/contact`: for guests and signed-in users, sent by mail to the recipients set on *Site
  settings*, with the visitor's address as `Reply-To`; limited per visitor and per site, a hidden trap field against
  bots, no captcha.
- **Links where data is given:** registration, the client's approval page (F05 device authorization) and account
  closing (F42) link one page that the admin marks as the privacy notice, when it is published.

Not in:

- An inbox of contact messages on the server: they go out by mail only and are not stored.
- Pages per language, images or files in pages, raw HTML in pages, a page editor with preview beside the text (the
  preview is a tab, see below).
- A consent checkbox at registration: the DSG and the GDPR need information, not consent, for data that the service
  itself needs; the sentence with the link is enough.
- Cookie banners: the site sets only its own session and CSRF cookies, which need none.
- A template or any legal text shipped with BestNode (Peter, 2026-12-17: that would be legal advice).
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
| `privacy` | boolean | at most one page: the one linked where data is given |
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
| `POST /api/admin/pages` | admin | create |
| `PUT /api/admin/pages/{id}` | admin | change title, slug, body, published, position, privacy |
| `DELETE /api/admin/pages/{id}` | admin | |
| `POST /api/admin/pages/preview` | admin | Markdown in, HTML out, nothing stored |
| `POST /api/contact` | everyone, or signed-in only | `name` (optional, ≤ 80), `email` (required, valid), `subject` (≤ 120), `message` (10 to 5000), `website` (trap) |

`GuestSpectating = false` (F05) does not hide the pages or the form: a closed site still owes its privacy notice.

Refusals: a slug in use answers `409`. More than 20 pages answers `400`.

### Pages in the web UI

- `/p/<slug>` shows the title and the HTML in the usual card; an unknown or unpublished slug shows the not-found page.
- *Site settings* gets a section **Pages**: the list (title, path, published, up/down), *New page*; editing in a textarea with an *Edit / Preview* tab switch; *Publish* and *Unpublish*;
  *Delete* with a confirmation; a switch *This is the privacy notice*.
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

## Acceptance criteria

1. An admin creates a page, previews it, publishes it; it appears at `/p/<slug>` and in the header of every page,
   for guests too and with guest spectating off.
2. Raw HTML and `javascript:` links in a page's Markdown come out escaped or removed (test with a list of attacks).
3. Marking a page as the privacy notice unmarks any other; the links of criterion 10 point to it.
4. Unpublished pages are not listed and answer `404` to everyone but admins; a non-admin gets `403` on every
   `/api/admin/pages` call.
5. With recipients set, a guest sends the form; one mail reaches the recipients with the visitor's address as
   `Reply-To`; the recipients appear in no answer to a non-admin.
6. The fourth message from one visitor within an hour answers `429`; a second visitor can still send.
7. A filled trap field, or a message sent within 3 seconds, answers like a sent message and sends nothing.
8. A line break in name, e-mail or subject is refused with `400`.
9. Without recipients, or without mail, `/contact` says that the form is off and `POST /api/contact` answers `503`;
   *Contact* is not in the header.
10. The registration form, the client approval page and account closing link the page marked as the privacy notice
    when it is published, and show no link otherwise.

## Decisions

- Markdown rendered and escaped on the server (ADR 0063), so that admin text never becomes script in a visitor's
  browser even if an admin account is taken over.
- Contact messages are mailed and not stored: no new place that holds personal data, nothing to delete at account
  closing.
- The recipients are a site setting, not configuration, so that an admin changes them without a restart; they are
  personal data seen only by admins.
- No consent checkbox and no cookie banner, as above.
- No template or legal text in BestNode: the operator writes their own (Peter, 2026-12-17).

## Open questions

None. Answered by Peter on 2026-12-17: free pages; guests may use the contact form; recipients on *Site settings*;
no template (that would be legal advice); contact messages by mail only, no inbox.
