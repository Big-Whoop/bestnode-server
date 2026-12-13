-- Accounts (F05, ADR 0023). Every secret is random and kept only as its SHA-256 (hex); passwords as Argon2id.
create table app_user (
    id            uuid primary key,
    username      text        not null,
    email         text        not null unique,
    password_hash text,
    confirmed_at  timestamptz,
    disabled      boolean     not null default false,
    created_at    timestamptz not null
);

create unique index app_user_username on app_user (lower(username));

-- Mail links: confirmation and password reset.
create table user_token (
    id         uuid primary key,
    user_id    uuid        not null references app_user (id) on delete cascade,
    purpose    text        not null check (purpose in ('confirm', 'reset')),
    token_hash text        not null unique,
    expires_at timestamptz not null,
    used_at    timestamptz
);

create table user_session (
    id             uuid primary key,
    user_id        uuid        not null references app_user (id) on delete cascade,
    token_hash     text        not null unique,
    stay_signed_in boolean     not null,
    created_at     timestamptz not null,
    last_used_at   timestamptz not null,
    expires_at     timestamptz not null
);

create index user_session_user on user_session (user_id);

create table site_setting (
    key        text primary key,
    value      text        not null,
    updated_by uuid references app_user (id) on delete set null,
    updated_at timestamptz not null
);

-- A user's clients; replaces bestnode.clients of F02.
create table client (
    id           uuid primary key,
    user_id      uuid        not null references app_user (id) on delete cascade,
    name         text        not null,
    token_hash   text        not null unique,
    token_hint   text        not null,
    created_at   timestamptz not null,
    last_seen_at timestamptz,
    last_engines jsonb,
    unique (user_id, name)
);

-- Device authorizations of clients (RFC 8628).
create table client_authorization (
    id               uuid primary key,
    device_code_hash text        not null unique,
    user_code        text        not null,
    proposed_name    text        not null,
    software         text,
    expires_at       timestamptz not null,
    approved_by      uuid references app_user (id) on delete cascade,
    client_id        uuid references client (id) on delete cascade,
    denied           boolean     not null default false,
    token_issued     boolean     not null default false,
    last_poll_at     timestamptz
);

create unique index client_authorization_user_code on client_authorization (user_code)
    where approved_by is null and not denied;

-- Tournament owners; tournaments from before have none, and only admins change them.
alter table tournament add column owner_id uuid references app_user (id) on delete set null;

-- Names are unique per owner, so that a name tells nothing about tournaments one may not see.
alter table tournament drop constraint tournament_name_key;
create unique index tournament_owner_name on tournament (coalesce(owner_id, '00000000-0000-0000-0000-000000000000'), lower(name));

-- Which slot an entry fills: a slot's id, 'open', or null for an entry from before F05.
alter table tournament_entry add column slot text;

-- Users who ask the owner for one more slot.
create table tournament_request (
    id            uuid primary key,
    tournament_id uuid        not null references tournament (id) on delete cascade,
    username      text        not null,
    client        text        not null,
    engine        text        not null,
    requested_at  timestamptz not null
);
