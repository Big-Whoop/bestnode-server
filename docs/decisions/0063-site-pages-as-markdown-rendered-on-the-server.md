# 0063: Site pages as Markdown rendered and escaped on the server

- **Status:** accepted (F47)
- **Date:** 2026-12-17

## Context

F47 lets admins write the site's own pages (privacy notice, legal notice, about) in Markdown. The text ends up in
every visitor's browser. The web UI has no Markdown or sanitizer library, and the Content-Security-Policy keeps
scripts to the site's own bundle.

## Decision

The server renders Markdown with commonmark-java and hands out HTML: raw HTML in the text is escaped, link and image
URLs are limited to `http`, `https`, `mailto` and paths of the site, images are not rendered. The web UI inserts that
HTML as it is. Rendering lives in one class with its own tests of known attacks.

## Consequences

- One escaping place on the server, tested; no Markdown library in the frontend bundle.
- Admin text never becomes script in a visitor's browser, also when an admin account is taken over.
- Pages cannot hold their own HTML, styles or images; an operator who needs them asks for a change of this decision.

## Amendment (2026-12-17): a text per language

With F48 a page holds its title and Markdown per language (`site_page_text`), plus one main language shown where the
visitor's language has no text. Every language's text is rendered by the same class, as above.
