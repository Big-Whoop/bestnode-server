-- F47: the site's own pages (privacy notice, legal notice, about), written by admins in Markdown.
create table site_page (
    id         uuid primary key,
    slug       text        not null unique,
    title      text        not null,
    body       text        not null,
    published  boolean     not null default false,
    position   int         not null,
    privacy    boolean     not null default false,
    updated_by uuid references app_user (id) on delete set null,
    updated_at timestamptz not null
);

-- at most one page is the privacy notice, the one linked where people give their data
create unique index site_page_privacy on site_page (privacy) where privacy;
